package me.K1nse_.litematica.printer.handler.handlers.print;

import fi.dy.masa.litematica.world.WorldSchematic;
import me.K1nse_.litematica.printer.config.Configs;
import me.K1nse_.litematica.printer.printer.PrinterBox;
import me.K1nse_.litematica.printer.printer.SchematicBlockContext;
import me.K1nse_.litematica.printer.printer.action.Action;
import me.K1nse_.litematica.printer.printer.action.EntityInteractAction;
import me.K1nse_.litematica.printer.utils.ConfigUtils;
import me.K1nse_.litematica.printer.utils.InventoryUtils;
import me.K1nse_.litematica.printer.utils.minecraft.BlockStateUtils;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.GlowItemFrame;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.Item;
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
 * 展示框（含荧光展示框）自动打印任务：按朝向贴面放置、填入内部物品、旋转至目标格数。
 */
public class ItemFramePrintTask implements PrintTask {
    private enum PendingKind {
        NONE,
        PLACE_FRAME,
        INSERT_ITEM,
        ROTATE_ITEM
    }

    private static final int WAIT_TIMEOUT_TICKS = 16;
    private static final int MAX_STEP_RETRIES = 2;
    private static final int FAILED_COOLDOWN_TICKS = 40;
    private static final Map<BlockPos, Long> FAILED_COOLDOWNS = new HashMap<>();

    private final BlockPos pos;
    private boolean complete;
    private boolean aborted;

    private PendingKind pendingKind = PendingKind.NONE;
    @Nullable
    private Direction pendingFacing;
    private boolean pendingGlow;
    private int pendingLastRotation = -1;
    private long waitStartTick;
    private int stepRetryCount;
    private int itemFailureCount;

    private ItemFramePrintTask(BlockPos pos) {
        this.pos = pos.immutable();
    }

    public static void clearRuntimeState() {
        FAILED_COOLDOWNS.clear();
    }

    @Nullable
    public static ItemFramePrintTask tryCreate(SchematicBlockContext context) {
        if (context.client.player == null || !Configs.Print.PRINT_ITEM_FRAME.getBooleanValue()) {
            return null;
        }
        if (!hasActionableWork(context.level, context.schematic, context.client.player, context.blockPos)) {
            return null;
        }
        return new ItemFramePrintTask(context.blockPos);
    }

    /** 扫描交互盒内需要放置、放物品或调旋转的展示框坐标。 */
    public static List<BlockPos> collectCandidatePositions(
            ClientLevel level,
            WorldSchematic schematic,
            LocalPlayer player,
            PrinterBox box,
            Predicate<BlockPos> extraFilter
    ) {
        if (!Configs.Print.PRINT_ITEM_FRAME.getBooleanValue()) {
            return List.of();
        }
        AABB queryBox = new AABB(
                box.minX, box.minY, box.minZ,
                box.maxX + 1.0D, box.maxY + 1.0D, box.maxZ + 1.0D
        );
        List<ItemFrame> frames = schematic.getEntitiesOfClass(ItemFrame.class, queryBox);
        if (frames.isEmpty()) {
            return List.of();
        }
        Set<BlockPos> seen = new LinkedHashSet<>();
        for (ItemFrame frame : frames) {
            seen.add(frame.blockPosition().immutable());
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
        List<ItemFrame> reqFrames = getSchematicFramesAt(schematic, pos);
        if (reqFrames.isEmpty()) {
            return false;
        }
        List<ItemFrame> worldFrames = getWorldFramesAt(level, pos);
        for (ItemFrame req : reqFrames) {
            ItemFrame existing = findMatchingFrame(worldFrames, req);
            if (existing == null) {
                if (canPlaceFrame(level, schematic, player, pos, req)) {
                    return true;
                }
                continue;
            }
            if (!player.isWithinEntityInteractionRange(existing, 0.5D)) {
                continue;
            }
            ItemStack reqStack = req.getItem();
            if (reqStack.isEmpty()) {
                continue;
            }
            ItemStack curStack = existing.getItem();
            if (curStack.isEmpty()) {
                if (InventoryUtils.playerHasAccessToItem(player, reqStack.getItem())) {
                    return true;
                }
            } else if (curStack.is(reqStack.getItem()) && existing.getRotation() != req.getRotation()) {
                return true;
            }
        }
        return false;
    }

    private static List<ItemFrame> getSchematicFramesAt(WorldSchematic schematic, BlockPos pos) {
        AABB box = new AABB(pos.getX(), pos.getY(), pos.getZ(), pos.getX() + 1.0D, pos.getY() + 1.0D, pos.getZ() + 1.0D);
        List<ItemFrame> list = schematic.getEntitiesOfClass(ItemFrame.class, box, f -> f.blockPosition().equals(pos));
        if (list.size() > 1) {
            list = new ArrayList<>(list);
            list.sort(Comparator
                    .comparingInt((ItemFrame f) -> f.getDirection().ordinal())
                    .thenComparing(f -> f instanceof GlowItemFrame));
        }
        return list;
    }

    private static List<ItemFrame> getWorldFramesAt(ClientLevel level, BlockPos pos) {
        AABB box = new AABB(pos.getX(), pos.getY(), pos.getZ(), pos.getX() + 1.0D, pos.getY() + 1.0D, pos.getZ() + 1.0D);
        return level.getEntitiesOfClass(ItemFrame.class, box, f -> !f.isRemoved() && f.blockPosition().equals(pos));
    }

    @Nullable
    private static ItemFrame findMatchingFrame(List<ItemFrame> candidates, ItemFrame target) {
        boolean glow = target instanceof GlowItemFrame;
        Direction facing = target.getDirection();
        for (ItemFrame candidate : candidates) {
            if ((candidate instanceof GlowItemFrame) == glow && candidate.getDirection() == facing) {
                return candidate;
            }
        }
        return null;
    }

    private static boolean canPlaceFrame(
            ClientLevel level,
            WorldSchematic schematic,
            LocalPlayer player,
            BlockPos pos,
            ItemFrame reqFrame
    ) {
        Direction facing = reqFrame.getDirection();
        BlockPos supportPos = pos.relative(facing.getOpposite());
        if (level.getBlockState(supportPos).getShape(level, supportPos).isEmpty()) {
            return false;
        }
        BlockState reqSupport = schematic.getBlockState(supportPos);
        if (!reqSupport.isAir() && level.getBlockState(supportPos).getBlock() != reqSupport.getBlock()) {
            return false;
        }
        BlockState reqHere = schematic.getBlockState(pos);
        BlockState curHere = level.getBlockState(pos);
        if (reqHere.isAir()) {
            if (!BlockStateUtils.isReplaceable(curHere)) {
                return false;
            }
        } else if (curHere.getBlock() != reqHere.getBlock()) {
            return false;
        }
        Item frameItem = reqFrame instanceof GlowItemFrame ? Items.GLOW_ITEM_FRAME : Items.ITEM_FRAME;
        return InventoryUtils.playerHasAccessToItem(player, frameItem);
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
        if (this.complete || this.aborted || !Configs.Print.PRINT_ITEM_FRAME.getBooleanValue()) {
            return false;
        }
        return ConfigUtils.canInteracted(this.pos);
    }

    @Override
    public PrintTaskBuildResult buildAction(SchematicBlockContext context) {
        if (this.complete || this.aborted || context.client.player == null) {
            return PrintTaskBuildResult.PASS;
        }
        LocalPlayer player = context.client.player;
        List<ItemFrame> reqFrames = getSchematicFramesAt(context.schematic, this.pos);
        if (reqFrames.isEmpty()) {
            this.complete = true;
            return PrintTaskBuildResult.SKIP;
        }

        List<ItemFrame> worldFrames = getWorldFramesAt(context.level, this.pos);
        if (this.pendingKind != PendingKind.NONE) {
            if (!this.isPendingResolved(worldFrames)) {
                if (context.level.getGameTime() - this.waitStartTick < WAIT_TIMEOUT_TICKS) {
                    return PrintTaskBuildResult.SKIP;
                }
                if (++this.stepRetryCount > MAX_STEP_RETRIES) {
                    this.recordFailedCooldown(context.level);
                    this.aborted = true;
                    return PrintTaskBuildResult.SKIP;
                }
            } else {
                this.stepRetryCount = 0;
            }
            this.pendingKind = PendingKind.NONE;
        }

        for (ItemFrame req : reqFrames) {
            ItemFrame existing = findMatchingFrame(worldFrames, req);
            if (existing == null) {
                if (!canPlaceFrame(context.level, context.schematic, player, this.pos, req)) {
                    continue;
                }
                Item frameItem = req instanceof GlowItemFrame ? Items.GLOW_ITEM_FRAME : Items.ITEM_FRAME;
                Action action = new Action()
                        .setItem(frameItem)
                        .setSides(req.getDirection().getOpposite())
                        .setRequiresSupport();
                return PrintTaskBuildResult.action(action, new FrameTaskAction(PendingKind.PLACE_FRAME, req.getDirection(), req instanceof GlowItemFrame, -1));
            }
            if (!player.isWithinEntityInteractionRange(existing, 0.5D)) {
                continue;
            }
            ItemStack reqStack = req.getItem();
            if (reqStack.isEmpty()) {
                continue;
            }
            ItemStack curStack = existing.getItem();
            if (curStack.isEmpty()) {
                if (!InventoryUtils.playerHasAccessToItem(player, reqStack.getItem())) {
                    continue;
                }
                Action action = new EntityInteractAction(existing, reqStack.getItem());
                return PrintTaskBuildResult.action(action, new FrameTaskAction(PendingKind.INSERT_ITEM, req.getDirection(), req instanceof GlowItemFrame, -1));
            }
            if (curStack.is(reqStack.getItem()) && existing.getRotation() != req.getRotation()) {
                Action action = new EntityInteractAction(existing, null)
                        .setCooldownTicksOverride(0);
                return PrintTaskBuildResult.action(action, new FrameTaskAction(PendingKind.ROTATE_ITEM, req.getDirection(), req instanceof GlowItemFrame, existing.getRotation()));
            }
        }

        this.complete = true;
        return PrintTaskBuildResult.SKIP;
    }

    private boolean isPendingResolved(List<ItemFrame> worldFrames) {
        if (this.pendingFacing == null) {
            return true;
        }
        ItemFrame matched = null;
        for (ItemFrame candidate : worldFrames) {
            if ((candidate instanceof GlowItemFrame) == this.pendingGlow && candidate.getDirection() == this.pendingFacing) {
                matched = candidate;
                break;
            }
        }
        return switch (this.pendingKind) {
            case PLACE_FRAME -> matched != null;
            case INSERT_ITEM -> matched != null && !matched.getItem().isEmpty();
            case ROTATE_ITEM -> matched != null && matched.getRotation() != this.pendingLastRotation;
            case NONE -> true;
        };
    }

    @Override
    public @Nullable PrintTaskAction createActionHandle(SchematicBlockContext context, Action action) {
        return null;
    }

    private class FrameTaskAction implements PrintTaskAction {
        private final PendingKind kind;
        private final Direction facing;
        private final boolean glow;
        private final int lastRotation;

        private FrameTaskAction(PendingKind kind, Direction facing, boolean glow, int lastRotation) {
            this.kind = kind;
            this.facing = facing;
            this.glow = glow;
            this.lastRotation = lastRotation;
        }

        @Override
        public void onQueued(SchematicBlockContext context, Action action) {
            pendingKind = this.kind;
            pendingFacing = this.facing;
            pendingGlow = this.glow;
            pendingLastRotation = this.lastRotation;
            waitStartTick = context.level.getGameTime();
            itemFailureCount = 0;
        }

        @Override
        public void onSuccess(SchematicBlockContext context, Action action) {
            this.onQueued(context, action);
        }

        @Override
        public void onFailure(SchematicBlockContext context, Action action) {
            if (++itemFailureCount >= 3) {
                recordFailedCooldown(context.level);
                aborted = true;
            }
        }
    }
}
