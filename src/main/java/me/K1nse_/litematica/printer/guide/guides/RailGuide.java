package me.K1nse_.litematica.printer.guide.guides;

import me.K1nse_.litematica.printer.config.Configs;
import me.K1nse_.litematica.printer.enums.BlockMatchResult;
import me.K1nse_.litematica.printer.guide.Guide;
import me.K1nse_.litematica.printer.guide.Result;
import me.K1nse_.litematica.printer.printer.SchematicBlockContext;
import me.K1nse_.litematica.printer.printer.action.Action;
import me.K1nse_.litematica.printer.printer.action.ClickAction;
import me.K1nse_.litematica.printer.utils.ConfigUtils;
import me.K1nse_.litematica.printer.utils.InteractionUtils;
import me.K1nse_.litematica.printer.utils.InventoryUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.vehicle.minecart.Minecart;
import net.minecraft.world.entity.vehicle.minecart.MinecartChest;
import net.minecraft.world.entity.vehicle.minecart.MinecartCommandBlock;
import net.minecraft.world.entity.vehicle.minecart.MinecartFurnace;
import net.minecraft.world.entity.vehicle.minecart.MinecartHopper;
import net.minecraft.world.entity.vehicle.minecart.MinecartTNT;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 铁轨与轨道矿车。
 */
public class RailGuide extends Guide {
    private static final int MAX_REPAIR_ATTEMPTS = 3;
    private static final int PENDING_REPAIR_TICKS = 40;
    private static final int MINECART_SPAWN_COOLDOWN_TICKS = 14;
    private static final Map<RailRepairKey, Integer> repairAttempts = new HashMap<>();
    private static final Map<RailRepairKey, Long> pendingRepairs = new HashMap<>();

    public RailGuide(SchematicBlockContext context) {
        super(context);
    }

    public static void clearRepairState() {
        repairAttempts.clear();
        pendingRepairs.clear();
    }

    @Override
    protected Result onBuildActionMissingBlock(BlockMatchResult state) {
        clearPendingRepairState(blockPos);

        Optional<RailShape> railShape = getRailShape(requiredState);

        if (railShape.isEmpty()) return Result.PASS;

        Action action = new Action();
        switch (railShape.get()) {
            case EAST_WEST, ASCENDING_EAST -> action.setLookDirection(Direction.EAST);
            case NORTH_SOUTH, ASCENDING_NORTH -> action.setLookDirection(Direction.NORTH);
            case ASCENDING_WEST -> action.setLookDirection(Direction.WEST);
            case ASCENDING_SOUTH -> action.setLookDirection(Direction.SOUTH);
            default -> {
            }
        }
        return Result.success(action);
    }

    @Override
    protected Result onBuildActionWrongState(BlockMatchResult state) {
        if (!Configs.Print.REPAIR_RAIL_SHAPE.getBooleanValue()) {
            return tryPlaceMinecartOnRail();
        }

        Optional<RailShape> requiredShape = getRailShape(requiredState);
        Optional<RailShape> currentShape = getRailShape(currentState);
        if (requiredShape.isEmpty() || currentShape.isEmpty() || requiredShape.equals(currentShape)) {
            return tryPlaceMinecartOnRail();
        }

        RailRepairKey key = repairKey(requiredShape.get());
        if (!railConnectionsReady(requiredShape.get())
                || isRepairPending(key)
                || repairAttempts.getOrDefault(key, 0) >= MAX_REPAIR_ATTEMPTS
                || !InteractionUtils.canBreakBlock(blockPos)
                || !InteractionUtils.breakRestriction(currentState)) {
            return tryPlaceMinecartOnRail();
        }

        repairAttempts.put(key, repairAttempts.getOrDefault(key, 0) + 1);
        pendingRepairs.put(key, level.getGameTime());
        InteractionUtils.INSTANCE.add(key.pos());
        return Result.SKIP;
    }

    @Override
    protected Result onBuildActionCorrect(BlockMatchResult state) {
        clearPendingRepairState(blockPos);
        return tryPlaceMinecartOnRail();
    }

    private Result tryPlaceMinecartOnRail() {
        if (!Configs.Print.PRINT_MINECART.getBooleanValue()
                || client.player == null
                || !currentState.is(BlockTags.RAILS)) {
            return Result.SKIP;
        }
        boolean allowCreative = client.player.getAbilities().instabuild;
        AABB railBox = new AABB(
                blockPos.getX(), blockPos.getY(), blockPos.getZ(),
                blockPos.getX() + 1.0D, blockPos.getY() + 1.2D, blockPos.getZ() + 1.0D
        );
        List<Entity> schematicEntities = schematic.getEntities(
                (Entity) null,
                railBox,
                entity -> isMinecartOnRail(entity, blockPos, allowCreative)
        );
        if (schematicEntities.isEmpty()) {
            return Result.SKIP;
        }

        Map<Item, Integer> requiredCounts = new LinkedHashMap<>();
        for (Entity entity : schematicEntities) {
            Item item = minecartItemFor(entity, allowCreative);
            if (item != null) {
                requiredCounts.merge(item, 1, Integer::sum);
            }
        }
        if (requiredCounts.isEmpty()) {
            return Result.SKIP;
        }

        List<Entity> worldEntities = level.getEntities(
                (Entity) null,
                railBox,
                entity -> isMinecartOnRail(entity, blockPos, true)
        );
        Map<Item, Integer> existingCounts = new HashMap<>();
        for (Entity entity : worldEntities) {
            Item item = minecartItemFor(entity, true);
            if (item != null) {
                existingCounts.merge(item, 1, Integer::sum);
            }
        }

        for (Map.Entry<Item, Integer> entry : requiredCounts.entrySet()) {
            Item item = entry.getKey();
            if (existingCounts.getOrDefault(item, 0) >= entry.getValue()) {
                continue;
            }
            if (!InventoryUtils.playerHasAccessToItem(client.player, item)) {
                continue;
            }
            Action action = new ClickAction()
                    .setItem(item)
                    .setSides(buildRailClickSides())
                    .setShift(false)
                    .setCooldownTicksOverride(Math.max(MINECART_SPAWN_COOLDOWN_TICKS, ConfigUtils.getPlaceCooldown()));
            return Result.success(action);
        }
        return Result.SKIP;
    }

    private Map<Direction, Vec3> buildRailClickSides() {
        Map<Direction, Vec3> sides = new LinkedHashMap<>();
        if (level.getBlockState(blockPos.above()).getCollisionShape(level, blockPos.above()).isEmpty()) {
            sides.put(Direction.UP, new Vec3(0.0D, -0.875D, 0.0D));
        }
        for (Direction horizontal : Direction.Plane.HORIZONTAL) {
            sides.put(horizontal, new Vec3(0.0D, -0.4375D, 0.0D));
        }
        if (!sides.containsKey(Direction.UP)) {
            sides.put(Direction.UP, new Vec3(0.0D, -0.875D, 0.0D));
        }
        return sides;
    }

    private static boolean isMinecartOnRail(Entity entity, BlockPos railPos, boolean allowCreative) {
        if (minecartItemFor(entity, allowCreative) == null) {
            return false;
        }
        return entity.getBlockX() == railPos.getX()
                && entity.getBlockZ() == railPos.getZ()
                && entity.getY() >= railPos.getY() - 0.15D
                && entity.getY() <= railPos.getY() + 1.1D;
    }

    private static Item minecartItemFor(Entity entity, boolean allowCreative) {
        if (entity instanceof Minecart) {
            return Items.MINECART;
        }
        if (entity instanceof MinecartHopper) {
            return Items.HOPPER_MINECART;
        }
        if (entity instanceof MinecartChest) {
            return Items.CHEST_MINECART;
        }
        if (entity instanceof MinecartFurnace) {
            return Items.FURNACE_MINECART;
        }
        if (entity instanceof MinecartTNT) {
            return Items.TNT_MINECART;
        }
        if (allowCreative && entity instanceof MinecartCommandBlock) {
            return Items.COMMAND_BLOCK_MINECART;
        }
        return null;
    }

    private Optional<RailShape> getRailShape(BlockState state) {
        return getProperty(state, BlockStateProperties.RAIL_SHAPE)
                .or(() -> getProperty(state, BlockStateProperties.RAIL_SHAPE_STRAIGHT));
    }

    private boolean isRepairPending(RailRepairKey key) {
        Long startedAt = pendingRepairs.get(key);
        if (startedAt == null) {
            return false;
        }
        if (level.getGameTime() - startedAt < PENDING_REPAIR_TICKS) {
            return true;
        }
        pendingRepairs.remove(key);
        return false;
    }

    private void clearRepairState(BlockPos pos) {
        ResourceKey<Level> dimension = level.dimension();
        repairAttempts.keySet().removeIf(key -> key.matches(dimension, pos));
        pendingRepairs.keySet().removeIf(key -> key.matches(dimension, pos));
    }

    private void clearPendingRepairState(BlockPos pos) {
        ResourceKey<Level> dimension = level.dimension();
        pendingRepairs.keySet().removeIf(key -> key.matches(dimension, pos));
    }

    private RailRepairKey repairKey(RailShape shape) {
        return new RailRepairKey(level.dimension(), blockPos.immutable(), shape);
    }

    private boolean railConnectionsReady(RailShape shape) {
        return switch (shape) {
            case NORTH_SOUTH -> connectionReady(blockPos.north()) && connectionReady(blockPos.south());
            case EAST_WEST -> connectionReady(blockPos.west()) && connectionReady(blockPos.east());
            case ASCENDING_EAST -> connectionReady(blockPos.west()) && connectionReady(blockPos.east().above());
            case ASCENDING_WEST -> connectionReady(blockPos.west().above()) && connectionReady(blockPos.east());
            case ASCENDING_NORTH -> connectionReady(blockPos.north().above()) && connectionReady(blockPos.south());
            case ASCENDING_SOUTH -> connectionReady(blockPos.north()) && connectionReady(blockPos.south().above());
            case SOUTH_EAST -> connectionReady(blockPos.south()) && connectionReady(blockPos.east());
            case SOUTH_WEST -> connectionReady(blockPos.south()) && connectionReady(blockPos.west());
            case NORTH_WEST -> connectionReady(blockPos.north()) && connectionReady(blockPos.west());
            case NORTH_EAST -> connectionReady(blockPos.north()) && connectionReady(blockPos.east());
        };
    }

    private boolean connectionReady(BlockPos pos) {
        BlockState schematicState = schematic.getBlockState(pos);
        return !BaseRailBlock.isRail(schematicState) || BaseRailBlock.isRail(level.getBlockState(pos));
    }

    private record RailRepairKey(ResourceKey<Level> dimension, BlockPos pos, RailShape requiredShape) {
        private boolean matches(ResourceKey<Level> dimension, BlockPos pos) {
            return this.dimension.equals(dimension) && this.pos.equals(pos);
        }
    }
}
