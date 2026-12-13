package me.aleksilassila.litematica.printer.guide.guides;

import fi.dy.masa.litematica.world.WorldSchematic;
import me.aleksilassila.litematica.printer.config.Configs;
import me.aleksilassila.litematica.printer.enums.BlockMatchResult;
import me.aleksilassila.litematica.printer.guide.Guide;
import me.aleksilassila.litematica.printer.guide.Result;
import me.aleksilassila.litematica.printer.printer.SchematicBlockContext;
import me.aleksilassila.litematica.printer.printer.action.Action;
import me.aleksilassila.litematica.printer.printer.action.ClickAction;
import me.aleksilassila.litematica.printer.utils.BreakUtils;
import me.aleksilassila.litematica.printer.utils.ConfigUtils;
import me.aleksilassila.litematica.printer.utils.InventoryUtils;
import me.aleksilassila.litematica.printer.utils.LitematicaUtils;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
//#if MC >= 12111
import net.minecraft.world.entity.vehicle.minecart.Minecart;
import net.minecraft.world.entity.vehicle.minecart.MinecartChest;
import net.minecraft.world.entity.vehicle.minecart.MinecartCommandBlock;
import net.minecraft.world.entity.vehicle.minecart.MinecartFurnace;
import net.minecraft.world.entity.vehicle.minecart.MinecartHopper;
import net.minecraft.world.entity.vehicle.minecart.MinecartTNT;
//#else
//$$ import net.minecraft.world.entity.vehicle.Minecart;
//$$ import net.minecraft.world.entity.vehicle.MinecartChest;
//$$ import net.minecraft.world.entity.vehicle.MinecartCommandBlock;
//$$ import net.minecraft.world.entity.vehicle.MinecartFurnace;
//$$ import net.minecraft.world.entity.vehicle.MinecartHopper;
//$$ import net.minecraft.world.entity.vehicle.MinecartTNT;
//#endif
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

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
                || !BreakUtils.canBreakBlock(blockPos)
                || !BreakUtils.breakRestriction(level, blockPos, currentState)) {
            return tryPlaceMinecartOnRail();
        }

        repairAttempts.put(key, repairAttempts.getOrDefault(key, 0) + 1);
        pendingRepairs.put(key, level.getGameTime());
        BreakUtils.INSTANCE.add(key.pos());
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
        Map<Item, Integer> missingCounts = findMissingMinecartCounts(level, schematic, blockPos, allowCreative, false);
        for (Item item : missingCounts.keySet()) {
            if (!InventoryUtils.playerHasAccessToItem(client.player, item)) {
                continue;
            }
            Action action = new ClickAction()
                    .setItem(item)
                    .setSides(buildRailClickSides(level, blockPos))
                    .setShift(false)
                    .setCooldownTicksOverride(Math.max(MINECART_SPAWN_COOLDOWN_TICKS, ConfigUtils.getPlaceCooldown()));
            return Result.success(action);
        }
        return Result.SKIP;
    }

    /** 计算指定轨道/落地目标格中，原理图还缺少哪些矿车及对应数量。 */
    public static Map<Item, Integer> findMissingMinecartCounts(
            ClientLevel level,
            WorldSchematic schematic,
            BlockPos slotPos,
            boolean allowCreative,
            boolean raillessMode
    ) {
        double lowerMargin = raillessMode ? 0.35D : 0.15D;
        double upperMargin = raillessMode ? 1.15D : 1.1D;
        AABB scanBox = new AABB(
                slotPos.getX(), slotPos.getY() - lowerMargin, slotPos.getZ(),
                slotPos.getX() + 1.0D, slotPos.getY() + upperMargin, slotPos.getZ() + 1.0D
        );
        List<Entity> schematicEntities = schematic.getEntities(
                (Entity) null,
                scanBox,
                entity -> raillessMode
                        ? slotPos.equals(canonicalRaillessTargetPos(entity, schematic, allowCreative))
                        : isMinecartInSlot(entity, slotPos, allowCreative, lowerMargin, upperMargin)
        );
        if (schematicEntities.isEmpty()) {
            return Map.of();
        }

        Map<Item, Integer> requiredCounts = new LinkedHashMap<>();
        for (Entity entity : schematicEntities) {
            Item item = minecartItemFor(entity, allowCreative);
            if (item != null) {
                requiredCounts.merge(item, 1, Integer::sum);
            }
        }
        if (requiredCounts.isEmpty()) {
            return Map.of();
        }

        Map<Item, Integer> existingCounts = countWorldMinecarts(level, slotPos, lowerMargin, upperMargin);
        Map<Item, Integer> missing = new LinkedHashMap<>();
        for (Map.Entry<Item, Integer> entry : requiredCounts.entrySet()) {
            int deficit = entry.getValue() - existingCounts.getOrDefault(entry.getKey(), 0);
            if (deficit > 0) {
                missing.put(entry.getKey(), deficit);
            }
        }
        return missing;
    }

    public static Map<Item, Integer> countWorldMinecarts(
            ClientLevel level,
            BlockPos slotPos,
            double lowerMargin,
            double upperMargin
    ) {
        AABB worldBox = new AABB(
                slotPos.getX(), slotPos.getY() - lowerMargin, slotPos.getZ(),
                slotPos.getX() + 1.0D, slotPos.getY() + upperMargin, slotPos.getZ() + 1.0D
        );
        List<Entity> worldEntities = level.getEntities(
                (Entity) null,
                worldBox,
                entity -> isMinecartInSlot(entity, slotPos, true, lowerMargin, upperMargin)
        );
        Map<Item, Integer> counts = new HashMap<>();
        for (Entity entity : worldEntities) {
            Item item = minecartItemFor(entity, true);
            if (item != null) {
                counts.merge(item, 1, Integer::sum);
            }
        }
        return counts;
    }

    public static @Nullable BlockPos canonicalRaillessTargetPos(Entity entity, WorldSchematic schematic, boolean allowCreative) {
        if (minecartItemFor(entity, allowCreative) == null) {
            return null;
        }
        BlockPos entityPos = entity.blockPosition();
        BlockState stateAtEntity = schematic.getBlockState(entityPos);
        if (stateAtEntity.is(BlockTags.RAILS)) {
            return null;
        }
        if (stateAtEntity.isAir()) {
            if (schematic.getBlockState(entityPos.below()).is(BlockTags.RAILS)) {
                return null;
            }
            return entityPos.immutable();
        }
        // 矿车放在箱子、灵魂沙等顶部略低于 1.0 的方块上时，blockPosition 落在下方方块内，临时铁轨需放在上方空气格
        BlockPos abovePos = entityPos.above();
        if (entity.getY() - entityPos.getY() >= 0.7D && schematic.getBlockState(abovePos).isAir()) {
            return abovePos.immutable();
        }
        return null;
    }

    public static Map<Direction, Vec3> buildRailClickSides(ClientLevel level, BlockPos pos) {
        Map<Direction, Vec3> sides = new LinkedHashMap<>();
        if (level.getBlockState(pos.above()).getCollisionShape(level, pos.above()).isEmpty()) {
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

    public static boolean isMinecartInSlot(
            Entity entity,
            BlockPos railPos,
            boolean allowCreative,
            double lowerMargin,
            double upperMargin
    ) {
        if (minecartItemFor(entity, allowCreative) == null) {
            return false;
        }
        return entity.getBlockX() == railPos.getX()
                && entity.getBlockZ() == railPos.getZ()
                && entity.getY() >= railPos.getY() - lowerMargin
                && entity.getY() <= railPos.getY() + upperMargin;
    }

    public static @Nullable Item minecartItemFor(Entity entity, boolean allowCreative) {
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
        BlockState schematicState = LitematicaUtils.getSchematicBlockState(pos);
        return schematicState == null || !BaseRailBlock.isRail(schematicState)
                || BaseRailBlock.isRail(level.getBlockState(pos));
    }

    private record RailRepairKey(ResourceKey<Level> dimension, BlockPos pos, RailShape requiredShape) {
        private boolean matches(ResourceKey<Level> dimension, BlockPos pos) {
            return this.dimension.equals(dimension) && this.pos.equals(pos);
        }
    }
}
