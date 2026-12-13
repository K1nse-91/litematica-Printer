package me.aleksilassila.litematica.printer.printer.entity;

import fi.dy.masa.litematica.world.WorldSchematic;
import me.aleksilassila.litematica.printer.mixin_extension.BlockBreakResult;
import me.aleksilassila.litematica.printer.config.Configs;
import me.aleksilassila.litematica.printer.guide.guides.RailGuide;
import me.aleksilassila.litematica.printer.handler.ClientPlayerTickManager;
import me.aleksilassila.litematica.printer.printer.PrinterBox;
import me.aleksilassila.litematica.printer.printer.SchematicBlockContext;
import me.aleksilassila.litematica.printer.printer.action.Action;
import me.aleksilassila.litematica.printer.printer.action.ClickAction;
import me.aleksilassila.litematica.printer.utils.BlockUtils;
import me.aleksilassila.litematica.printer.utils.BreakUtils;
import me.aleksilassila.litematica.printer.utils.ConfigUtils;
import me.aleksilassila.litematica.printer.utils.InventoryUtils;
import me.aleksilassila.litematica.printer.utils.PlayerUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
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
 * 无轨矿车三步打印任务：放置临时铁轨 -> 放置所需矿车 -> 挖掉临时铁轨。
 */
public class RaillessMinecartPrintTask implements EntityPrintTask {
    private enum Phase {
        PLACE_TEMP_RAIL,
        WAIT_TEMP_RAIL,
        PLACE_MINECART,
        WAIT_MINECART,
        BREAK_TEMP_RAIL
    }

    private static final int MINECART_SPAWN_COOLDOWN_TICKS = 14;
    private static final int MINECART_WAIT_TIMEOUT_TICKS = 20;
    private static final int MAX_CART_RETRIES = 1;
    private static final int MAX_ITEM_ACTION_RETRIES = 3;
    private static final int STALL_PADDING_TICKS = 10;
    private static final int MIN_STALL_TICKS = 16;
    private static final int MAX_STALL_TICKS = 48;
    private static final int FAILED_COOLDOWN_TICKS = 40;
    private static final Map<BlockPos, Long> FAILED_COOLDOWNS = new HashMap<>();

    private final BlockPos pos;
    private Phase phase;
    private boolean railPlacedByUs;
    private boolean abortAfterCleanup;
    private boolean complete;
    private boolean aborted;

    @Nullable
    private BlockState lastState;
    private int stateTicks;
    private long stateTickTime = Long.MIN_VALUE;

    @Nullable
    private Item awaitingCartItem;
    private int awaitingPreviousCount;
    private long cartSentTick;
    private int cartRetryCount;
    private int itemFailureCount;

    private RaillessMinecartPrintTask(BlockPos pos, boolean railAlreadyPresent) {
        this.pos = pos.immutable();
        this.phase = railAlreadyPresent ? Phase.PLACE_MINECART : Phase.PLACE_TEMP_RAIL;
    }

    public static void clearRuntimeState() {
        FAILED_COOLDOWNS.clear();
    }

    @Nullable
    public static RaillessMinecartPrintTask tryCreate(ClientLevel level, WorldSchematic schematic, LocalPlayer player, BlockPos pos) {
        if (player == null) {
            return null;
        }
        boolean allowCreative = player.getAbilities().instabuild;
        if (!canStartWorkflow(level, schematic, player, pos, allowCreative)) {
            return null;
        }
        boolean railPresent = level.getBlockState(pos).is(BlockTags.RAILS);
        return new RaillessMinecartPrintTask(pos, railPresent);
    }

    /** 扫描交互盒内原理图无轨矿车实体，返回可处理的目标格（按玩家眼部距离由近到远排序）。 */
    public static List<BlockPos> collectCandidatePositions(
            ClientLevel level,
            WorldSchematic schematic,
            LocalPlayer player,
            PrinterBox box,
            Predicate<BlockPos> extraFilter
    ) {
        if (!Configs.Print.PRINT_RAILLESS_MINECART.getBooleanValue()) {
            return List.of();
        }
        boolean allowCreative = player.getAbilities().instabuild;
        AABB queryBox = new AABB(
                box.minX, box.minY - 0.5D, box.minZ,
                box.maxX + 1.0D, box.maxY + 1.5D, box.maxZ + 1.0D
        );
        List<Entity> entities = schematic.getEntities(
                (Entity) null,
                queryBox,
                entity -> RailGuide.minecartItemFor(entity, allowCreative) != null
        );
        if (entities.isEmpty()) {
            return List.of();
        }

        Set<BlockPos> seen = new LinkedHashSet<>();
        for (Entity entity : entities) {
            BlockPos targetPos = RailGuide.canonicalRaillessTargetPos(entity, schematic, allowCreative);
            if (targetPos != null) {
                seen.add(targetPos);
            }
        }
        if (seen.isEmpty()) {
            return List.of();
        }

        long now = level.getGameTime();
        List<BlockPos> candidates = new ArrayList<>();
        for (BlockPos candidate : seen) {
            if (isOnFailedCooldown(now, candidate) || !extraFilter.test(candidate)) {
                continue;
            }
            if (canStartWorkflow(level, schematic, player, candidate, allowCreative)) {
                candidates.add(candidate);
            }
        }
        if (candidates.size() > 1) {
            Vec3 eyePos = player.getEyePosition();
            candidates.sort(Comparator.comparingDouble(pos -> eyePos.distanceToSqr(Vec3.atCenterOf(pos))));
        }
        return candidates;
    }

    private static boolean canStartWorkflow(
            ClientLevel level,
            WorldSchematic schematic,
            LocalPlayer player,
            BlockPos pos,
            boolean allowCreative
    ) {
        if (!Configs.Print.PRINT_RAILLESS_MINECART.getBooleanValue()) {
            return false;
        }
        if (!schematic.getBlockState(pos).isAir()) {
            return false;
        }
        BlockState currentState = level.getBlockState(pos);
        boolean railPresent = currentState.is(BlockTags.RAILS);
        if (!railPresent && !BlockUtils.isReplaceable(currentState)) {
            return false;
        }
        if (!isSupportBelowReady(level, schematic, pos)) {
            return false;
        }
        Map<Item, Integer> missing = RailGuide.findMissingMinecartCounts(level, schematic, pos, allowCreative, true);
        if (missing.isEmpty()) {
            return false;
        }
        boolean hasAnyCartItem = false;
        for (Item item : missing.keySet()) {
            if (InventoryUtils.playerHasAccessToItem(player, item)) {
                hasAnyCartItem = true;
                break;
            }
        }
        if (!hasAnyCartItem) {
            return false;
        }
        return railPresent || InventoryUtils.playerHasAccessToItem(player, Items.RAIL);
    }

    private static boolean isSupportBelowReady(ClientLevel level, WorldSchematic schematic, BlockPos pos) {
        if (!Blocks.RAIL.defaultBlockState().canSurvive(level, pos)) {
            return false;
        }
        BlockPos belowPos = pos.below();
        BlockState requiredBelow = schematic.getBlockState(belowPos);
        if (requiredBelow.isAir()) {
            return true;
        }
        return level.getBlockState(belowPos).getBlock() == requiredBelow.getBlock();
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
        if (this.complete || this.aborted || !Configs.Print.PRINT_RAILLESS_MINECART.getBooleanValue()) {
            return false;
        }
        if (!PlayerUtils.canInteracted(this.pos) || !schematic.getBlockState(this.pos).isAir()) {
            return false;
        }
        BlockState currentState = level.getBlockState(this.pos);
        if (this.phase == Phase.BREAK_TEMP_RAIL && !currentState.is(BlockTags.RAILS)) {
            if (this.abortAfterCleanup) {
                this.recordFailedCooldown(level);
            }
            this.complete = true;
            return false;
        }
        return true;
    }

    @Override
    public @Nullable EntityTaskActionStep buildStep(SchematicBlockContext context) {
        if (this.complete || this.aborted || context.client.player == null) {
            return null;
        }
        if (!context.requiredState.isAir()) {
            this.aborted = true;
            return null;
        }

        if (this.phase == Phase.WAIT_TEMP_RAIL) {
            if (context.currentState.is(BlockTags.RAILS)) {
                this.railPlacedByUs = context.currentState.is(Blocks.RAIL);
                this.itemFailureCount = 0;
                this.phase = Phase.PLACE_MINECART;
                this.refreshState(context.currentState);
            } else if (!this.isStateStalled(context.level, context.currentState)) {
                return null;
            } else {
                this.abortWithCooldown(context.level);
                return null;
            }
        }

        if (this.phase == Phase.WAIT_MINECART) {
            if (!context.currentState.is(BlockTags.RAILS)) {
                this.awaitingCartItem = null;
                this.phase = Phase.PLACE_TEMP_RAIL;
            } else {
                int currentCount = RailGuide.countWorldMinecarts(context.level, this.pos, 0.35D, 1.15D)
                        .getOrDefault(this.awaitingCartItem, 0);
                if (currentCount > this.awaitingPreviousCount) {
                    this.awaitingCartItem = null;
                    this.cartRetryCount = 0;
                    this.itemFailureCount = 0;
                    this.phase = Phase.PLACE_MINECART;
                } else if (context.level.getGameTime() - this.cartSentTick < MINECART_WAIT_TIMEOUT_TICKS) {
                    return null;
                } else if (this.cartRetryCount < MAX_CART_RETRIES) {
                    this.cartRetryCount++;
                    this.awaitingCartItem = null;
                    this.phase = Phase.PLACE_MINECART;
                } else {
                    this.cleanupOrAbort(context.level, context.currentState);
                    if (this.aborted) {
                        return null;
                    }
                }
            }
        }

        if (this.phase == Phase.PLACE_TEMP_RAIL) {
            if (context.currentState.is(BlockTags.RAILS)) {
                this.phase = Phase.PLACE_MINECART;
            } else {
                return this.handlePlaceTempRail(context);
            }
        }

        if (this.phase == Phase.PLACE_MINECART) {
            if (!context.currentState.is(BlockTags.RAILS)) {
                this.phase = Phase.PLACE_TEMP_RAIL;
                return this.handlePlaceTempRail(context);
            }
            return this.handlePlaceMinecart(context);
        }

        return this.handleBreakTempRail(context);
    }

    private EntityTaskActionStep handlePlaceTempRail(SchematicBlockContext context) {
        LocalPlayer player = context.client.player;
        if (player == null
                || !BlockUtils.isReplaceable(context.currentState)
                || !isSupportBelowReady(context.level, context.schematic, this.pos)
                || !InventoryUtils.playerHasAccessToItem(player, Items.RAIL)) {
            this.abortWithCooldown(context.level);
            return null;
        }
        Action action = new Action()
                .setItem(Items.RAIL)
                .setSides(Direction.DOWN)
                .setRequiresSupport();
        return new EntityTaskActionStep(
                action,
                () -> {
                    this.railPlacedByUs = true;
                    this.phase = Phase.WAIT_TEMP_RAIL;
                    this.itemFailureCount = 0;
                    this.refreshState(context.currentState);
                },
                () -> {
                    if (++this.itemFailureCount >= MAX_ITEM_ACTION_RETRIES) {
                        this.abortWithCooldown(context.level);
                    }
                }
        );
    }

    private EntityTaskActionStep handlePlaceMinecart(SchematicBlockContext context) {
        LocalPlayer player = context.client.player;
        if (player == null) {
            this.cleanupOrAbort(context.level, context.currentState);
            return null;
        }
        boolean allowCreative = player.getAbilities().instabuild;
        Map<Item, Integer> missingCounts = RailGuide.findMissingMinecartCounts(
                context.level, context.schematic, this.pos, allowCreative, true
        );
        if (missingCounts.isEmpty()) {
            this.phase = Phase.BREAK_TEMP_RAIL;
            this.refreshState(context.currentState);
            return this.handleBreakTempRail(context);
        }

        for (Item item : missingCounts.keySet()) {
            if (!InventoryUtils.playerHasAccessToItem(player, item)) {
                continue;
            }
            int existingCount = RailGuide.countWorldMinecarts(context.level, this.pos, 0.35D, 1.15D)
                    .getOrDefault(item, 0);
            Action action = new ClickAction()
                    .setItem(item)
                    .setSides(RailGuide.buildRailClickSides(context.level, this.pos))
                    .setShift(false)
                    .setCooldownTicksOverride(Math.max(MINECART_SPAWN_COOLDOWN_TICKS, ConfigUtils.getPlaceCooldown()));
            return new EntityTaskActionStep(
                    action,
                    () -> {
                        this.awaitingCartItem = item;
                        this.awaitingPreviousCount = existingCount;
                        this.cartSentTick = context.level.getGameTime();
                        this.phase = Phase.WAIT_MINECART;
                        this.itemFailureCount = 0;
                        this.refreshState(context.currentState);
                    },
                    () -> {
                        if (++this.itemFailureCount >= MAX_ITEM_ACTION_RETRIES) {
                            this.cleanupOrAbort(context.level, context.currentState);
                        }
                    }
            );
        }

        // 缺对应矿车物品时，先清理自己铺的临时铁轨再退出
        this.cleanupOrAbort(context.level, context.currentState);
        return this.aborted ? null : this.handleBreakTempRail(context);
    }

    private @Nullable EntityTaskActionStep handleBreakTempRail(SchematicBlockContext context) {
        if (!this.railPlacedByUs || !context.currentState.is(Blocks.RAIL)) {
            if (this.abortAfterCleanup) {
                this.recordFailedCooldown(context.level);
            }
            this.complete = true;
            return null;
        }
        if (!BreakUtils.canBreakBlock(this.pos) || this.isStateStalled(context.level, context.currentState)) {
            this.abortWithCooldown(context.level);
            return null;
        }

        BreakUtils.INSTANCE.suppressQueuedBreaks(2);
        BlockBreakResult result = BreakUtils.INSTANCE.continueDestroyBlockWithoutTracking(this.pos, Direction.DOWN);
        if (result == BlockBreakResult.COMPLETED || result == BlockBreakResult.COMPLETED_WAIT || result == BlockBreakResult.IN_PROGRESS) {
            this.refreshState(context.currentState);
            return null;
        }

        this.abortWithCooldown(context.level);
        return null;
    }

    private void cleanupOrAbort(ClientLevel level, BlockState currentState) {
        if (this.railPlacedByUs && currentState.is(Blocks.RAIL)) {
            this.abortAfterCleanup = true;
            this.phase = Phase.BREAK_TEMP_RAIL;
            this.refreshState(currentState);
            return;
        }
        this.abortWithCooldown(level);
    }

    private void abortWithCooldown(ClientLevel level) {
        this.recordFailedCooldown(level);
        this.aborted = true;
    }

    private void refreshState(BlockState currentState) {
        long currentTick = ClientPlayerTickManager.getCurrentHandlerTime();
        if (currentTick == this.stateTickTime) {
            return;
        }
        this.stateTickTime = currentTick;
        if (currentState.equals(this.lastState)) {
            this.stateTicks++;
        } else {
            this.lastState = currentState;
            this.stateTicks = 0;
        }
    }

    private boolean isStateStalled(ClientLevel level, BlockState currentState) {
        this.refreshState(currentState);
        return this.stateTicks > getStallLimit(level, currentState);
    }

    private int getStallLimit(ClientLevel level, BlockState currentState) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return MIN_STALL_TICKS;
        }
        float progressPerTick = currentState.getDestroyProgress(player, level, this.pos);
        if (progressPerTick <= 0.0F) {
            return MIN_STALL_TICKS;
        }
        int estimatedTicks = (int) Math.ceil(1.0F / progressPerTick);
        return Math.max(MIN_STALL_TICKS, Math.min(MAX_STALL_TICKS, estimatedTicks + STALL_PADDING_TICKS));
    }
}
