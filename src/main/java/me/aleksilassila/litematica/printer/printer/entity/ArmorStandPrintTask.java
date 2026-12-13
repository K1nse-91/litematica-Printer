package me.aleksilassila.litematica.printer.printer.entity;

import fi.dy.masa.litematica.world.WorldSchematic;
import me.aleksilassila.litematica.printer.config.Configs;
import me.aleksilassila.litematica.printer.printer.PrinterBox;
import me.aleksilassila.litematica.printer.printer.SchematicBlockContext;
import me.aleksilassila.litematica.printer.printer.action.Action;
import me.aleksilassila.litematica.printer.printer.action.EntityInteractAction;
import me.aleksilassila.litematica.printer.utils.InventoryUtils;
import me.aleksilassila.litematica.printer.utils.PlayerUtils;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * 盔甲架自动打印任务：按原理图 45° 朝向摆放盔甲架（发包转向不拉扯视角），并自动穿戴四件套防具。
 */
public class ArmorStandPrintTask implements EntityPrintTask {
    private static final EquipmentSlot[] ARMOR_SLOTS = {
            EquipmentSlot.HEAD,
            EquipmentSlot.CHEST,
            EquipmentSlot.LEGS,
            EquipmentSlot.FEET
    };
    private static final int WAIT_TIMEOUT_TICKS = 20;
    private static final int MAX_STEP_RETRIES = 2;
    private static final int FAILED_COOLDOWN_TICKS = 40;
    private static final Map<BlockPos, Long> FAILED_COOLDOWNS = new HashMap<>();

    private final BlockPos pos;
    private boolean complete;
    private boolean aborted;

    private boolean waitingStandSpawn;
    @Nullable
    private EquipmentSlot waitingArmorSlot;
    private long waitStartTick;
    private int stepRetryCount;
    private int itemFailureCount;

    private ArmorStandPrintTask(BlockPos pos) {
        this.pos = pos.immutable();
    }

    public static void clearRuntimeState() {
        FAILED_COOLDOWNS.clear();
    }

    @Nullable
    public static ArmorStandPrintTask tryCreate(ClientLevel level, WorldSchematic schematic, LocalPlayer player, BlockPos pos) {
        if (player == null || !Configs.Print.PRINT_ARMOR_STAND.getBooleanValue()) {
            return null;
        }
        if (!hasActionableWork(level, schematic, player, pos)) {
            return null;
        }
        return new ArmorStandPrintTask(pos);
    }

    /** 扫描交互盒内需要放置或穿戴防具的盔甲架坐标。 */
    public static List<BlockPos> collectCandidatePositions(
            ClientLevel level,
            WorldSchematic schematic,
            LocalPlayer player,
            PrinterBox box,
            Predicate<BlockPos> extraFilter
    ) {
        if (!Configs.Print.PRINT_ARMOR_STAND.getBooleanValue()) {
            return List.of();
        }
        AABB queryBox = new AABB(
                box.minX, box.minY, box.minZ,
                box.maxX + 1.0D, box.maxY + 1.0D, box.maxZ + 1.0D
        );
        List<ArmorStand> stands = schematic.getEntitiesOfClass(ArmorStand.class, queryBox);
        if (stands.isEmpty()) {
            return List.of();
        }
        Set<BlockPos> seen = new LinkedHashSet<>();
        for (ArmorStand stand : stands) {
            seen.add(stand.blockPosition().immutable());
        }
        long now = level.getGameTime();
        List<BlockPos> candidates = new ArrayList<>();
        for (BlockPos candidate : seen) {
            if (isOnFailedCooldown(now, candidate) || !extraFilter.test(candidate)) {
                continue;
            }
            if (hasActionableWork(level, schematic, player, candidate)) {
                candidates.add(candidate);
            }
        }
        if (candidates.size() > 1) {
            Vec3 eyePos = player.getEyePosition();
            candidates.sort(Comparator.comparingDouble(pos -> eyePos.distanceToSqr(Vec3.atCenterOf(pos))));
        }
        return candidates;
    }

    private static boolean hasActionableWork(ClientLevel level, WorldSchematic schematic, LocalPlayer player, BlockPos pos) {
        ArmorStand reqStand = findSchematicStandAt(schematic, pos);
        if (reqStand == null) {
            return false;
        }
        ArmorStand worldStand = findWorldStandAt(level, pos, reqStand);
        if (worldStand == null) {
            return canPlaceStand(level, schematic, player, pos);
        }
        return matchesOrientation(worldStand, reqStand) && findNextMissingArmorSlot(worldStand, reqStand, player) != null;
    }

    @Nullable
    private static ArmorStand findSchematicStandAt(WorldSchematic schematic, BlockPos pos) {
        AABB box = new AABB(pos.getX(), pos.getY(), pos.getZ(), pos.getX() + 1.0D, pos.getY() + 1.0D, pos.getZ() + 1.0D);
        List<ArmorStand> list = schematic.getEntitiesOfClass(ArmorStand.class, box, s -> s.blockPosition().equals(pos));
        return list.isEmpty() ? null : list.get(0);
    }

    @Nullable
    private static ArmorStand findWorldStandAt(ClientLevel level, BlockPos pos, ArmorStand wanted) {
        AABB box = new AABB(pos.getX() - 0.1D, pos.getY() - 0.1D, pos.getZ() - 0.1D, pos.getX() + 1.1D, pos.getY() + 1.1D, pos.getZ() + 1.1D);
        List<ArmorStand> list = level.getEntitiesOfClass(ArmorStand.class, box, s -> !s.isRemoved() && s.blockPosition().equals(pos));
        for (ArmorStand candidate : list) {
            if (matchesOrientation(candidate, wanted)) {
                return candidate;
            }
        }
        return list.isEmpty() ? null : list.getFirst();
    }

    private static boolean matchesOrientation(ArmorStand placed, ArmorStand wanted) {
        float angle = Mth.wrapDegrees(wanted.getYRot());
        float snapped = Mth.floor((angle + 22.5F) / 45.0F) * 45.0F;
        return Math.abs(Mth.wrapDegrees(placed.getYRot() - angle)) < 1.0F
                || Math.abs(Mth.wrapDegrees(placed.getYRot() - snapped)) < 1.0F;
    }

    private static boolean canPlaceStand(ClientLevel level, WorldSchematic schematic, LocalPlayer player, BlockPos pos) {
        if (!InventoryUtils.playerHasAccessToItem(player, Items.ARMOR_STAND)) {
            return false;
        }
        BlockPos belowPos = pos.below();
        if (level.getBlockState(belowPos).getCollisionShape(level, belowPos).isEmpty()) {
            return false;
        }
        BlockState reqBelow = schematic.getBlockState(belowPos);
        if (!reqBelow.isAir() && level.getBlockState(belowPos).getBlock() != reqBelow.getBlock()) {
            return false;
        }
        BlockPos abovePos = pos.above();
        if (!level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()
                || !level.getBlockState(abovePos).getCollisionShape(level, abovePos).isEmpty()) {
            return false;
        }
        AABB standSpace = new AABB(pos.getX(), pos.getY(), pos.getZ(), pos.getX() + 1.0D, pos.getY() + 2.0D, pos.getZ() + 1.0D);
        List<Entity> blockers = level.getEntities((Entity) null, standSpace, Entity::isPickable);
        return blockers.isEmpty();
    }

    @Nullable
    private static EquipmentSlot findNextMissingArmorSlot(ArmorStand worldStand, ArmorStand reqStand, LocalPlayer player) {
        if (!player.isWithinEntityInteractionRange(worldStand, 0.5D)) {
            return null;
        }
        for (EquipmentSlot slot : ARMOR_SLOTS) {
            ItemStack reqStack = reqStand.getItemBySlot(slot);
            if (reqStack.isEmpty() || !worldStand.getItemBySlot(slot).isEmpty()) {
                continue;
            }
            if (worldStand.getEquipmentSlotForItem(reqStack) != slot) {
                continue;
            }
            if (InventoryUtils.playerHasAccessToItem(player, reqStack.getItem())) {
                return slot;
            }
        }
        return null;
    }

    private static boolean isOnFailedCooldown(long now, BlockPos pos) {
        Long until = FAILED_COOLDOWNS.get(pos);
        if (until == null) {
            return false;
        }
        if (now >= until) {
            FAILED_COOLDOWNS.remove(pos);
            return false;
        }
        return true;
    }

    private void recordFailedCooldown(ClientLevel level) {
        if (FAILED_COOLDOWNS.size() > 256) {
            FAILED_COOLDOWNS.clear();
        }
        FAILED_COOLDOWNS.put(this.pos, level.getGameTime() + FAILED_COOLDOWN_TICKS);
    }

    @Override
    public BlockPos pos() {
        return this.pos;
    }

    @Override
    public boolean shouldKeep(ClientLevel level, WorldSchematic schematic) {
        if (this.complete || this.aborted || !Configs.Print.PRINT_ARMOR_STAND.getBooleanValue()) {
            return false;
        }
        return PlayerUtils.canInteracted(this.pos);
    }

    @Override
    public @Nullable EntityTaskActionStep buildStep(SchematicBlockContext context) {
        if (this.complete || this.aborted || context.client.player == null) {
            return null;
        }
        LocalPlayer player = context.client.player;
        ArmorStand reqStand = findSchematicStandAt(context.schematic, this.pos);
        if (reqStand == null) {
            this.complete = true;
            return null;
        }

        ArmorStand worldStand = findWorldStandAt(context.level, this.pos, reqStand);
        if (worldStand != null && !matchesOrientation(worldStand, reqStand)) {
            this.recordFailedCooldown(context.level);
            this.aborted = true;
            return null;
        }
        if (this.waitingStandSpawn || this.waitingArmorSlot != null) {
            boolean resolved = this.waitingStandSpawn
                    ? worldStand != null
                    : (worldStand != null && !worldStand.getItemBySlot(this.waitingArmorSlot).isEmpty());
            if (!resolved) {
                if (context.level.getGameTime() - this.waitStartTick < WAIT_TIMEOUT_TICKS) {
                    return null;
                }
                if (++this.stepRetryCount > MAX_STEP_RETRIES) {
                    this.recordFailedCooldown(context.level);
                    this.aborted = true;
                    return null;
                }
            } else {
                this.stepRetryCount = 0;
            }
            this.waitingStandSpawn = false;
            this.waitingArmorSlot = null;
        }

        if (worldStand == null) {
            if (!canPlaceStand(context.level, context.schematic, player, this.pos)) {
                this.recordFailedCooldown(context.level);
                this.aborted = true;
                return null;
            }
            // ArmorStandItem snaps the opposite of the player's yaw to the nearest 45-degree sector.
            float requiredPlayerYaw = Mth.wrapDegrees(reqStand.getYRot() + 180.0F);
            Action action = new Action()
                    .setItem(Items.ARMOR_STAND)
                    .setSides(Direction.DOWN)
                    .setRequiresSupport()
                    .setPlayerLook(requiredPlayerYaw, player.getXRot())
                    .setRestoreLookAfterAction(true);
            return stepFor(context, action, true, null);
        }

        EquipmentSlot nextSlot = findNextMissingArmorSlot(worldStand, reqStand, player);
        if (nextSlot != null) {
            ItemStack wanted = reqStand.getItemBySlot(nextSlot);
            Action action = new EntityInteractAction(worldStand, wanted.getItem());
            return stepFor(context, action, false, nextSlot);
        }

        this.complete = true;
        return null;
    }

    private EntityTaskActionStep stepFor(
            SchematicBlockContext context,
            Action action,
            boolean spawnStand,
            @Nullable EquipmentSlot equipSlot
    ) {
        return new EntityTaskActionStep(
                action,
                () -> {
                    this.waitingStandSpawn = spawnStand;
                    this.waitingArmorSlot = equipSlot;
                    this.waitStartTick = context.level.getGameTime();
                    this.itemFailureCount = 0;
                },
                () -> {
                    if (++this.itemFailureCount >= 3) {
                        this.recordFailedCooldown(context.level);
                        this.aborted = true;
                    }
                }
        );
    }

}
