package me.aleksilassila.litematica.printer.handler.handlers;

import fi.dy.masa.malilib.config.IConfigOptionListEntry;
import fi.dy.masa.malilib.util.restrictions.UsageRestriction;
import fi.dy.masa.tweakeroo.tweaks.PlacementTweaks;
import me.aleksilassila.litematica.printer.config.Configs;
import me.aleksilassila.litematica.printer.enums.ExcavateListMode;
import me.aleksilassila.litematica.printer.enums.PrintModeType;
import me.aleksilassila.litematica.printer.go.AutoTrenchController;
import me.aleksilassila.litematica.printer.go.GoManager;
import me.aleksilassila.litematica.printer.handler.ClientPlayerTickHandler;
import me.aleksilassila.litematica.printer.handler.ClientPlayerTickManager;
import me.aleksilassila.litematica.printer.printer.ActionManager;
import me.aleksilassila.litematica.printer.printer.BlockPosCooldownManager;
import me.aleksilassila.litematica.printer.printer.PlayerLook;
import me.aleksilassila.litematica.printer.printer.PrinterBox;
import me.aleksilassila.litematica.printer.mixin_extension.BlockBreakResult;
import me.aleksilassila.litematica.printer.utils.BlockUtils;
import me.aleksilassila.litematica.printer.utils.BlockStateUtils;
import me.aleksilassila.litematica.printer.utils.BreakUtils;
import me.aleksilassila.litematica.printer.utils.ConfigUtils;
import me.aleksilassila.litematica.printer.utils.InventoryUtils;
import me.aleksilassila.litematica.printer.utils.LitematicaUtils;
import me.aleksilassila.litematica.printer.utils.ModUtils;
import me.aleksilassila.litematica.printer.utils.PlayerUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.client.multiplayer.ClientLevel;
import me.aleksilassila.litematica.printer.printer.TrenchFillTracker;
import me.aleksilassila.litematica.printer.utils.MessageUtils;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

public class MineHandler extends ClientPlayerTickHandler {
    public final static String NAME = "mine";

    private final MineBreakExecutor analyzer = new MineBreakExecutor();
    private final MineToolSession toolSession = new MineToolSession();
    private final List<MineBreakExecutor.Target> candidates = new ArrayList<>();
    private final Set<BlockPos> trenchFillTargets = new LinkedHashSet<>();
    private final Set<BlockPos> trenchWaterloggedTargets = new LinkedHashSet<>();
    private final Set<BlockPos> trenchWalkSupportPlugs = new LinkedHashSet<>();
    private final Map<BlockPos, Long> trenchStepFloorPending = new HashMap<>();
    private final TrenchFillTracker<BlockPos, Block> trenchFills = new TrenchFillTracker<>();
    private final Map<BlockPos, Long> trenchRetryAfter = new HashMap<>();
    private List<PrinterBox> trenchSelectionBoxes = List.of();
    private Item trenchHandMaterial;
    private boolean trenchHasUnloaded;
    private long trenchWarningTick = Long.MIN_VALUE;
    private int trenchFillSentThisTick;
    private long lastTrenchFillTick = Long.MIN_VALUE;
    private long lastTrenchStepFloorTick = Long.MIN_VALUE;
    private long lastTrenchPrepScanTick = Long.MIN_VALUE;
    @Nullable
    private BlockPos activeMinePos;

    public MineHandler() {
        super(NAME, PrintModeType.MINE, Configs.Core.MINE, Configs.Mine.MINE_SELECTION_TYPE, true);
    }

    @Override
    protected boolean isConfigAllowed() {
        return ConfigUtils.isPrinterEnable() && (ConfigUtils.isMineMode() || ConfigUtils.isTrenchMode());
    }

    @Override
    public void tick() {
        if (!ConfigUtils.isTrenchMode()) this.resetTrenchRuntime();
        if (!ConfigUtils.isPrinterEnable() || (!ConfigUtils.isMineMode() && !ConfigUtils.isTrenchMode())) {
            this.analyzer.reset();
            this.activeMinePos = null;
            this.toolSession.reset();
            this.trenchFillTargets.clear();
            this.trenchWaterloggedTargets.clear();
            this.resetTrenchRuntime();
            this.lastTrenchFillTick = Long.MIN_VALUE;
        }
        super.tick();
        if (ConfigUtils.isPrinterEnable() && ConfigUtils.isTrenchMode()
                && this.level != null && this.player != null
                && !ActionManager.INSTANCE.needWaitModifyLook
                && !BreakUtils.INSTANCE.isNeedHandle()
                && !AutoTrenchController.INSTANCE.isPlacingBridge()) {
            this.tryStepForwardAirFloor();
        }
    }

    public boolean hasPendingIterationWork() {
        return this.hasTrenchFillWork() || !this.candidates.isEmpty() || this.activeMinePos != null;
    }

    private boolean isParallelMode() {
        return Configs.Mine.BREAK_PARALLEL.getBooleanValue();
    }

    public static boolean mineRestriction(BlockState blockState) {
        return mineRestriction(null, blockState);
    }

    public static boolean mineRestriction(@Nullable BlockPos pos, BlockState blockState) {
        if (pos != null && ConfigUtils.isTrenchMode() && ClientPlayerTickManager.MINE.isTrenchDrainPlug(pos))
            return trenchBlacklistsAllow(pos, blockState);
        if (!BreakUtils.breakRestriction(Minecraft.getInstance().level, pos, blockState)) {
            return false;
        }
        if (Configs.Mine.EXCAVATE_LIMITER.getOptionListValue().equals(ExcavateListMode.TWEAKEROO)) {
            if (!ModUtils.isTweakerooLoaded()) return true;
            UsageRestriction.ListType listType = PlacementTweaks.BLOCK_TYPE_BREAK_RESTRICTION.getListType();
            if (listType == UsageRestriction.ListType.BLACKLIST) {
                return fi.dy.masa.tweakeroo.config.Configs.Lists.BLOCK_TYPE_BREAK_RESTRICTION_BLACKLIST.getStrings().stream()
                        .noneMatch(string -> BreakUtils.matchesRule(string, Minecraft.getInstance().level, pos, blockState));
            } else if (listType == UsageRestriction.ListType.WHITELIST) {
                return fi.dy.masa.tweakeroo.config.Configs.Lists.BLOCK_TYPE_BREAK_RESTRICTION_WHITELIST.getStrings().stream()
                        .anyMatch(string -> BreakUtils.matchesRule(string, Minecraft.getInstance().level, pos, blockState));
            } else {
                return true;
            }
        } else {
            IConfigOptionListEntry optionListValue = Configs.Mine.EXCAVATE_LIMIT.getOptionListValue();
            if (optionListValue == UsageRestriction.ListType.BLACKLIST) {
                return Configs.Mine.EXCAVATE_BLACKLIST.getStrings().stream()
                        .noneMatch(string -> BreakUtils.matchesRule(string, Minecraft.getInstance().level, pos, blockState));
            } else if (optionListValue == UsageRestriction.ListType.WHITELIST) {
                return Configs.Mine.EXCAVATE_WHITELIST.getStrings().stream()
                        .anyMatch(string -> BreakUtils.matchesRule(string, Minecraft.getInstance().level, pos, blockState));
            } else {
                return true;
            }
        }
    }

    private static boolean trenchBlacklistsAllow(BlockPos pos, BlockState state) {
        boolean tweak = Configs.Break.BREAK_LIMITER.getOptionListValue() == ExcavateListMode.TWEAKEROO
                || Configs.Mine.EXCAVATE_LIMITER.getOptionListValue() == ExcavateListMode.TWEAKEROO;
        if (tweak && ModUtils.isTweakerooLoaded()
                && PlacementTweaks.BLOCK_TYPE_BREAK_RESTRICTION.getListType() == UsageRestriction.ListType.BLACKLIST
                && fi.dy.masa.tweakeroo.config.Configs.Lists.BLOCK_TYPE_BREAK_RESTRICTION_BLACKLIST.getStrings().stream()
                    .anyMatch(rule -> BreakUtils.matchesRule(rule,Minecraft.getInstance().level,pos,state))) return false;
        if (Configs.Break.BREAK_LIMITER.getOptionListValue() != ExcavateListMode.TWEAKEROO
                && Configs.Break.BREAK_LIMIT.getOptionListValue() == UsageRestriction.ListType.BLACKLIST
                && Configs.Break.BREAK_BLACKLIST.getStrings().stream()
                    .anyMatch(rule -> BreakUtils.matchesRule(rule,Minecraft.getInstance().level,pos,state))) return false;
        return Configs.Mine.EXCAVATE_LIMITER.getOptionListValue() == ExcavateListMode.TWEAKEROO
                || Configs.Mine.EXCAVATE_LIMIT.getOptionListValue() != UsageRestriction.ListType.BLACKLIST
                || Configs.Mine.EXCAVATE_BLACKLIST.getStrings().stream()
                    .noneMatch(rule -> BreakUtils.matchesRule(rule,Minecraft.getInstance().level,pos,state));
    }

    @Override
    protected int getTickInterval() {
        return Configs.Mine.BREAK_INTERVAL.getIntegerValue();
    }

    @Override
    protected int getMaxExecutions() {
        return isParallelMode() ? 0 : Configs.Mine.BREAK_BLOCKS_PER_TICK.getIntegerValue();
    }

    @Override
    protected boolean canIterate() {
        if (AutoTrenchController.INSTANCE.isPlacingBridge() || GoManager.INSTANCE.isBridgeHold()) {
            return false;
        }
        // 非阻塞型挖掘：玩家手动挖掘时暂停整个挖掘迭代
        if (Configs.Break.BREAK_NON_BLOCKING.getBooleanValue() && BreakUtils.isPlayerMining()) {
            return false;
        }
        if (this.hasTrenchFillWork()) return true;
        if (!isParallelMode()) return !ConfigUtils.isTrenchMode() || this.activeMinePos == null;
        return this.activeMinePos == null && !BreakUtils.INSTANCE.hasActiveDestroyTarget();
    }

    @Override
    protected void preprocess() {
        this.trenchFillSentThisTick = 0;
        this.refreshTrenchFillTargets();
        if (this.hasTrenchFillWork()) {
            this.candidates.clear();
            if (this.activeMinePos != null && !this.trenchWaterloggedTargets.contains(this.activeMinePos)) {
                if (this.gameMode != null) this.gameMode.stopDestroyBlock();
                this.activeMinePos = null;
            }
            return;
        }
        if (!isParallelMode()) {
            if (ConfigUtils.isTrenchMode()) this.continueActiveMineTarget();
            return;
        }
        this.candidates.clear();
        this.analyzer.beginTick();
        this.toolSession.beginTick();
        this.continueActiveMineTarget();
    }

    @Override
    @Nullable
    protected Iterable<BlockPos> getCustomIterationPositions(PrinterBox box) {
        if (this.hasTrenchFillWork()) {
            List<BlockPos> prep = new ArrayList<>(this.trenchFillTargets);
            prep.addAll(this.trenchWaterloggedTargets);
            // Outer seals first; bottom-up placement also supports safe sand/gravel columns.
            prep.sort(java.util.Comparator.<BlockPos>comparingInt(pos -> isInsideTrenchVolume(pos) ? 1 : 0)
                    .thenComparingInt(BlockPos::getY));
            return prep; // Never append the ordinary digging iterator while preparing.
        }
        if (AutoTrenchController.INSTANCE.isActive()) {
            return this.buildSliceIterable(box);
        }
        return null;
    }

    @Override
    protected boolean isWithinSelectionRange(BlockPos pos) {
        if (this.hasTrenchFillWork()
                && (this.trenchFillTargets.contains(pos) || this.trenchWaterloggedTargets.contains(pos))) {
            return true;
        }
        if (AutoTrenchController.INSTANCE.isActive()) {
            return AutoTrenchController.INSTANCE.isInActiveSlice(pos);
        }
        return super.isWithinSelectionRange(pos);
    }

    @Override
    protected boolean isAllowedBySelectionType(BlockPos pos) {
        if (this.hasTrenchFillWork()
                && (this.trenchFillTargets.contains(pos) || this.trenchWaterloggedTargets.contains(pos))) {
            return true;
        }
        if (AutoTrenchController.INSTANCE.isActive()) {
            return AutoTrenchController.INSTANCE.isInActiveSlice(pos);
        }
        return super.isAllowedBySelectionType(pos);
    }

    @Override
    public boolean canProcessPos(BlockPos pos) {
        if (ConfigUtils.isTrenchMode()) {
            if (this.hasTrenchFillWork()) {
                if (this.level == null || this.trenchFills.isPending(pos)
                        || this.level.getGameTime() < this.trenchRetryAfter.getOrDefault(pos, Long.MIN_VALUE)) return false;
                if (this.trenchWaterloggedTargets.contains(pos)) return !this.level.getBlockState(pos).isAir()
                        && !(this.level.getBlockState(pos).getBlock() instanceof LiquidBlock);
                return this.trenchFillTargets.contains(pos) && BlockUtils.isReplaceable(this.level.getBlockState(pos));
            }
            if (!this.isInsideTrenchSelection(pos)) return false;
        }
        // 非阻塞型挖掘：玩家手动挖掘时停止收集新候选
        if (Configs.Break.BREAK_NON_BLOCKING.getBooleanValue() && BreakUtils.isPlayerMining()) {
            return false;
        }
        if (AutoTrenchController.INSTANCE.isProtectedBridgeBlock(pos) && !this.isTrenchDrainPlug(pos)) {
            return false;
        }
        if (ConfigUtils.isTrenchMode() && this.isProtectedWalkSupport(pos)) {
            return false;
        }
        if (!this.isTrenchDrainPlug(pos)
                && (isOnCooldown(pos) || BlockPosCooldownManager.INSTANCE.isOnCooldown(level, FluidHandler.NAME, pos))) {
            return false;
        }
        return BreakUtils.canBreakBlock(pos, this.isTrenchDrainPlug(pos)) && mineRestriction(pos, level.getBlockState(pos));
    }

    @Override
    protected void executeIteration(BlockPos blockPos, AtomicReference<Boolean> skipIteration) {
        if (ConfigUtils.isTrenchMode() && !hasTrenchFillWork() && !isInsideTrenchSelection(blockPos)) return;
        if (this.hasTrenchFillWork() && this.trenchFillTargets.contains(blockPos)) {
            this.executeTrenchFill(blockPos, skipIteration);
            return;
        }
        if (this.hasTrenchFillWork() && this.trenchWaterloggedTargets.contains(blockPos)) {
            this.executeTrenchWaterloggedBreak(blockPos, skipIteration);
            return;
        }
        if (!isParallelMode()) {
            // Trench owns its continuation so a generic global break queue cannot bypass preparation next tick.
            BlockBreakResult result = ConfigUtils.isTrenchMode()
                    ? BreakUtils.INSTANCE.continueDestroyBlockForMine(blockPos,Direction.DOWN,true)
                    : BreakUtils.INSTANCE.continueDestroyBlock(blockPos);
            if (ConfigUtils.isTrenchMode()) this.activeMinePos = result == BlockBreakResult.IN_PROGRESS ? blockPos.immutable() : null;
            if (result == BlockBreakResult.IN_PROGRESS || result == BlockBreakResult.COMPLETED_WAIT) {
                skipIteration.set(true);
            }
            this.setCooldown(blockPos, ConfigUtils.getBreakCooldown());
            return;
        }

        if (BreakUtils.INSTANCE.isRecentlyBroken(blockPos)
                || BreakUtils.INSTANCE.isPendingDelayedDestroy(blockPos)) {
            return;
        }
        MineBreakExecutor.Target target = this.analyzer.analyze(blockPos);
        if (target == null) {
            return;
        }
        this.candidates.add(target);
    }

    @Override
    protected void stopIteration(boolean interrupt) {
        if (this.hasTrenchFillWork() || !isParallelMode() || interrupt) {
            return;
        }
        if (ActionManager.INSTANCE.needWaitModifyLook
                || this.activeMinePos != null
                || this.candidates.isEmpty()) {
            return;
        }
        this.candidates.sort(this.toolSession.comparator(player));
        MineBreakExecutor.Target nearest = this.candidates.get(0);
        MineBreakExecutor.Target selected = this.toolSession.selectTarget(this.candidates, this.analyzer, player);
        this.executeToolSession(selected, MineToolSession.distanceScore(player, nearest));
    }

    private void continueActiveMineTarget() {
        BlockPos pos = this.activeMinePos;
        if (pos == null) {
            return;
        }
        if (!this.canContinueActiveMineTarget(pos)) {
            this.activeMinePos = null;
            return;
        }
        BlockBreakResult result = BreakUtils.INSTANCE.continueDestroyBlockForMine(pos, Direction.DOWN, true);
        if (result == BlockBreakResult.IN_PROGRESS
                || result == BlockBreakResult.COMPLETED
                || result == BlockBreakResult.COMPLETED_WAIT) {
            if (isParallelMode()) this.toolSession.consumeAction();
        }
        if (isParallelMode()) this.toolSession.onTargetResolved(result, pos);
        if (result != BlockBreakResult.IN_PROGRESS) {
            this.activeMinePos = null;
            this.setCooldown(pos, ConfigUtils.getBreakCooldown());
        }
    }

    private boolean canContinueActiveMineTarget(BlockPos pos) {
        return pos != null
                && (!ConfigUtils.isTrenchMode() || (!this.hasTrenchFillWork() && this.isInsideTrenchSelection(pos)
                    && !this.isProtectedWalkSupport(pos)))
                && (!AutoTrenchController.INSTANCE.isProtectedBridgeBlock(pos) || this.isTrenchDrainPlug(pos))
                && PlayerUtils.canInteracted(pos)
                && BreakUtils.canBreakBlock(pos, this.isTrenchDrainPlug(pos))
                && mineRestriction(pos, level.getBlockState(pos));
    }

    private void executeToolSession(MineBreakExecutor.Target firstTarget, double nearestDistance) {
        this.toolSession.startSession(firstTarget);
        if (!this.toolSession.ensureHandToolProtected(player, firstTarget)) {
            return;
        }
        BlockBreakResult result = this.executeSessionTarget(firstTarget, !this.analyzer.isCurrentToolEffective(firstTarget));
        if (this.toolSession.shouldStop(result, this.activeMinePos != null)) {
            return;
        }
        for (MineBreakExecutor.Target target : this.candidates) {
            if (target == firstTarget) {
                continue;
            }
            if (!this.toolSession.hasInstantBudget()) {
                break;
            }
            if (!this.toolSession.matchesSessionTool(this.analyzer, target)) {
                continue;
            }
            if (!this.toolSession.isInsideFrontier(player, target, nearestDistance)) {
                break;
            }
            if (!this.toolSession.ensureHandToolProtected(player, target)) {
                break;
            }
            result = this.executeSessionTarget(target, false);
            if (this.toolSession.shouldStop(result, this.activeMinePos != null)) {
                break;
            }
        }
    }

    private BlockBreakResult executeSessionTarget(MineBreakExecutor.Target target, boolean allowToolSwitch) {
        boolean switchForRecovery = player != null
                && target.shouldSwitchToRecoveryTool(player.getMainHandItem());
        BlockBreakResult result = this.executeMineTarget(target, allowToolSwitch || switchForRecovery);
        if (result != BlockBreakResult.FAILED) {
            this.setCooldown(target.pos(), ConfigUtils.getBreakCooldown());
        }
        if (result == BlockBreakResult.COMPLETED || result == BlockBreakResult.COMPLETED_WAIT) {
            this.toolSession.consumeInstantBudget();
        }
        if (result == BlockBreakResult.IN_PROGRESS
                || result == BlockBreakResult.COMPLETED
                || result == BlockBreakResult.COMPLETED_WAIT) {
            this.toolSession.consumeAction();
        }
        this.toolSession.onTargetResolved(result, target.pos());
        return result;
    }

    private BlockBreakResult executeMineTarget(MineBreakExecutor.Target target, boolean allowToolSwitch) {
        BlockBreakResult result = BreakUtils.INSTANCE.continueDestroyBlockForMine(target.pos(), Direction.DOWN, allowToolSwitch);
        if (result == BlockBreakResult.IN_PROGRESS) {
            this.activeMinePos = target.pos();
        }
        return result;
    }

    // ==================== 挖沟模式 ====================

    private Iterable<BlockPos> buildSliceIterable(PrinterBox playerInteractionBox) {
        if (!AutoTrenchController.INSTANCE.isActive()) {
            return playerInteractionBox;
        }
        List<PrinterBox> slices = AutoTrenchController.INSTANCE.getActiveSliceBoxes(playerInteractionBox);
        if (slices.isEmpty()) {
            return List.of();
        }
        return () -> new Iterator<>() {
            private int boxIdx = 0;
            private Iterator<BlockPos> currentIt = slices.get(0).iterator();

            @Override
            public boolean hasNext() {
                while (!this.currentIt.hasNext()) {
                    if (++this.boxIdx >= slices.size()) {
                        return false;
                    }
                    this.currentIt = slices.get(this.boxIdx).iterator();
                }
                return true;
            }

            @Override
            public BlockPos next() {
                return this.currentIt.next();
            }
        };
    }

    @Override
    public boolean isOnCooldown(@Nullable BlockPos pos) {
        if (ConfigUtils.isTrenchMode() && pos != null && (this.trenchFillTargets.contains(pos)
                || this.trenchWaterloggedTargets.contains(pos) || this.isTrenchDrainPlug(pos))) return false;
        return super.isOnCooldown(pos);
    }

    public void resetTrenchRuntime() {
        this.trenchFills.clear(); this.trenchSelectionBoxes = List.of(); this.trenchHandMaterial = null;
        this.trenchFillTargets.clear(); this.trenchWaterloggedTargets.clear(); this.trenchRetryAfter.clear();
        this.trenchWalkSupportPlugs.clear(); this.trenchStepFloorPending.clear();
        this.trenchHasUnloaded = false; this.lastTrenchFillTick = Long.MIN_VALUE;
        this.lastTrenchStepFloorTick = Long.MIN_VALUE;
        this.lastTrenchPrepScanTick = Long.MIN_VALUE;
        this.trenchWarningTick = Long.MIN_VALUE;
    }

    /** 最近铺好的底板在玩家脚边时保持短期支撑记录。 */
    public boolean isProtectedWalkSupport(@Nullable BlockPos pos) {
        if (pos == null || this.player == null || this.level == null
                || !this.trenchWalkSupportPlugs.contains(pos)) {
            return false;
        }
        if (this.level.getBlockState(pos).isAir()) {
            return false;
        }
        int dx = Math.abs(this.player.getBlockX() - pos.getX());
        int dz = Math.abs(this.player.getBlockZ() - pos.getZ());
        return dx <= 2 && dz <= 2 && Math.abs(this.player.getBlockY() - (pos.getY() + 1)) <= 1;
    }

    public boolean hasTrenchFillWork() {
        return ConfigUtils.isTrenchMode() && (this.trenchHasUnloaded || !this.trenchFillTargets.isEmpty()
                || !this.trenchWaterloggedTargets.isEmpty() || this.trenchFills.hasPending());
    }

    public boolean isTrenchDrainPlug(@Nullable BlockPos pos) {
        ClientLevel current = Minecraft.getInstance().level;
        return ConfigUtils.isTrenchMode() && current != null && pos != null && this.trenchFills.isWorld(current)
                && this.trenchFills.isPlug(pos, current.getBlockState(pos).getBlock())
                && isInsideTrenchVolume(pos) && isSealed(current, pos, current.getBlockState(pos));
    }

    public boolean isTrenchPrepPendingAt(BlockPos pos) {
        return ConfigUtils.isTrenchMode() && this.trenchFills.isWorld(Minecraft.getInstance().level)
                && this.trenchFills.isRequired(pos);
    }

    public boolean hasTrenchPendingConfirmation() {
        return ConfigUtils.isTrenchMode() && this.trenchFills.hasPending();
    }

    public void onTrenchServerBlockUpdate(ClientLevel world, BlockPos pos, BlockState state) {
        if (world == null || !ConfigUtils.isTrenchMode() || !this.trenchFills.isWorld(world)) return;
        this.trenchFills.confirm(pos, state.getBlock(), isSealed(world, pos, state));
        if (this.isTrenchDrainPlug(pos)) {
            BlockPosCooldownManager.INSTANCE.removeCooldown(world, NAME, pos);
            BlockPosCooldownManager.INSTANCE.removeCooldown(world, FluidHandler.NAME, pos);
        }
    }

    public void onTrenchServerChunk(ClientLevel world, int chunkX, int chunkZ) {
        if (world == null || !ConfigUtils.isTrenchMode() || !this.trenchFills.isWorld(world)) return;
        for (BlockPos pos : this.trenchFills.requiredPositions()) {
            if ((pos.getX() >> 4) == chunkX && (pos.getZ() >> 4) == chunkZ)
                this.onTrenchServerBlockUpdate(world,pos,world.getBlockState(pos));
        }
    }

    private static boolean isSealed(ClientLevel world, BlockPos pos, BlockState state) {
        return state.getFluidState().isEmpty() && !BlockUtils.isReplaceable(state)
                && Block.isShapeFullBlock(state.getCollisionShape(world, pos));
    }

    private List<PrinterBox> trenchVolume() {
        return AutoTrenchController.INSTANCE.isActive() ? AutoTrenchController.INSTANCE.getTrenchSelectionBoxes()
                : LitematicaUtils.createSelection1Boxes();
    }

    private boolean isInsideTrenchVolume(BlockPos pos) {
        return LitematicaUtils.isWithinSelectionBoxes(this.trenchSelectionBoxes, pos);
    }

    private void warnTrench(String key) {
        long now = this.level.getGameTime();
        if (this.trenchWarningTick == Long.MIN_VALUE || now - this.trenchWarningTick >= 100L) {
            this.trenchWarningTick = now;
            MessageUtils.setOverlayMessage(MessageUtils.translatable("litematica_printer.trench." + key));
        }
    }

    private static boolean hasAnyFillItem(LocalPlayer player, Item[] fillItems) {
        if (player == null || fillItems == null || fillItems.length == 0) {
            return false;
        }
        if (player.getAbilities().instabuild) {
            return true;
        }
        for (Item item : fillItems) {
            if (InventoryUtils.countAvailableIncludingShulkers(player, item) > 0) {
                return true;
            }
        }
        return false;
    }

    private void refreshTrenchFillTargets() {
        if (!ConfigUtils.isTrenchMode() || this.level == null || this.boxRef == null) {
            this.resetTrenchRuntime(); return;
        }
        List<PrinterBox> selection = List.copyOf(this.trenchVolume());
        if (!selection.equals(this.trenchSelectionBoxes)) {
            this.trenchRetryAfter.clear(); this.trenchHandMaterial = null;
        }
        this.trenchSelectionBoxes = selection;
        this.trenchFills.bind(this.level, this.trenchSelectionBoxes);
        this.trenchFillTargets.clear(); this.trenchWaterloggedTargets.clear(); this.trenchHasUnloaded = false;
        long now = this.level.getGameTime();
        this.trenchStepFloorPending.entrySet().removeIf(entry ->
                isSealed(this.level, entry.getKey(), this.level.getBlockState(entry.getKey()))
                        || now - entry.getValue() > 40L);
        this.trenchWalkSupportPlugs.removeIf(pos -> !this.isProtectedWalkSupport(pos));
        PrinterBox interactionBox = this.boxRef.get();
        if (interactionBox == null) return;
        this.lastTrenchPrepScanTick = ClientPlayerTickManager.getCurrentHandlerTime();
        this.trenchFills.expire(now, pos -> isSealed(this.level,pos,this.level.getBlockState(pos)));
        // Scan a halo too, including reachable roof/wall cells whose inner neighbor is just out of reach.
        for (BlockPos pos : interactionBox.expand(1)) {
            if (!PlayerUtils.canInteracted(pos) || !isTrenchPrepPosition(pos)) continue;
            if (!me.aleksilassila.litematica.printer.utils.BlockStateUtils.isColumnLoaded(this.level,pos.getX()>>4,pos.getZ()>>4)) {
                this.trenchHasUnloaded = true; continue;
            }
            BlockState state = this.level.getBlockState(pos);
            boolean prepNeed = this.isFluid(state) || this.isWaterlogged(state)
                    || BlockStateUtils.isClearableAquaticPlant(state)
                    || (BlockStateUtils.isClearableCandle(state)
                        && (!state.getFluidState().isEmpty() || BlockStateUtils.hasAdjacentFluid(this.level, pos)));
            if (prepNeed) this.trenchFills.require(pos.immutable());
        }
        for (BlockPos pos : this.trenchFills.requiredPositions()) {
            if (!PlayerUtils.canInteracted(pos) || !isTrenchPrepPosition(pos)) continue;
            // 玩家身体碰撞箱占着的位置绝对不强放，等玩家离开该格后再自动回头填实
            if (BlockStateUtils.intersectsPlayer(this.player, pos)) continue;
            BlockState state = this.level.getBlockState(pos);
            boolean candlePrep = BlockStateUtils.isClearableCandle(state)
                    && (!state.getFluidState().isEmpty() || BlockStateUtils.hasAdjacentFluid(this.level, pos));
            if (BlockStateUtils.isClearableAquaticPlant(state) || candlePrep || this.isWaterlogged(state)
                    || (!this.trenchFills.isPending(pos)
                    && !BlockUtils.isReplaceable(state) && !isSealed(this.level,pos,state))) {
                this.trenchWaterloggedTargets.add(pos);
            } else {
                this.trenchFillTargets.add(pos); // Includes air left behind by a broken waterlogged/plant/candle block.
            }
        }
        if (!this.hasTrenchFillWork()) this.trenchHandMaterial = null;
        if (this.trenchHasUnloaded) warnTrench("waitingChunks");
        else if (this.trenchFills.hasTimedOut(this.level.getGameTime())) warnTrench("waitingConfirmation");
    }

    private boolean isTrenchPrepPosition(BlockPos pos) {
        if (this.isInsideTrenchSelection(pos)) return true;
        if (!LitematicaUtils.isOutsideSelectionTouching(this.trenchSelectionBoxes, pos, true)) return false;
        for (Direction side : Direction.values()) {
            if (this.isInsideTrenchSelection(pos.relative(side.getOpposite()))) return true;
        }
        return false;
    }

    private boolean isInsideTrenchSelection(BlockPos pos) {
        if (!this.isInsideTrenchVolume(pos)) return false;
        if (AutoTrenchController.INSTANCE.isActive()) {
            return AutoTrenchController.INSTANCE.isInActiveSlice(pos);
        }
        return this.getSelectionType() == null
                || PlayerUtils.isPositionInSelectionRange(this.player, pos, this.getSelectionType());
    }

    private void executeTrenchFill(BlockPos pos, AtomicReference<Boolean> skipIteration) {
        this.setExecuteConsumedQuota(false);
        if (this.level == null || this.player == null || this.trenchFills.isPending(pos)) return;
        if (BlockStateUtils.intersectsPlayer(this.player, pos)) return;
        if (!BlockUtils.isReplaceable(this.level.getBlockState(pos))) {warnTrench("waitingConfirmation");return;}
        int placementLimit = Configs.Place.PLACE_BLOCKS_PER_TICK.getIntegerValue();
        if (placementLimit > 0 && this.trenchFillSentThisTick >= placementLimit) {
            skipIteration.set(true);
            return;
        }
        long now = this.level.getGameTime();
        int placementInterval = Configs.Place.PLACE_INTERVAL.getIntegerValue();
        if (placementInterval > 0 && this.lastTrenchFillTick != Long.MIN_VALUE
                && now - this.lastTrenchFillTick < placementInterval) {
            skipIteration.set(true);
            return;
        }
        Item[] fillItems = this.trenchMaterials();
        fillItems = java.util.Arrays.stream(fillItems).filter(item -> this.safeTrenchFillItem(item,pos)).toArray(Item[]::new);
        if (!hasAnyFillItem(this.player, fillItems)) {
            warnTrench("missingFill"); skipIteration.set(true); return;
        }
        if (!InventoryUtils.switchToItems(this.player, fillItems)) {
            warnTrench("unavailableFill"); skipIteration.set(true); return;
        }
        var heldStack = this.player.getMainHandItem();
        if (heldStack.isEmpty() || !(heldStack.getItem() instanceof BlockItem blockItem)
                || !java.util.Arrays.asList(fillItems).contains(blockItem)
                || !this.safeTrenchFillItem(blockItem, pos)) {
            ActionManager.INSTANCE.clearQueue();
            skipIteration.set(true);
            return;
        }
        Direction supportDirection = this.findTrenchSupport(pos);
        BlockPos clickTarget;
        Direction clickSide;
        if (supportDirection != null) {
            clickTarget = pos.relative(supportDirection);
            clickSide = supportDirection.getOpposite();
        } else if (Configs.Place.PLACE_IN_AIR.getBooleanValue()) {
            clickTarget = pos;
            clickSide = this.getPlayerPlacementDirection().getOpposite();
        } else {
            warnTrench("missingSupport"); return;
        }
        ActionManager.INSTANCE.clearQueue();
        ActionManager.INSTANCE.setLook(lookAtTrenchFace(this.player, clickTarget, clickSide));
        ActionManager.INSTANCE.setWaitForHorizontalLook(false);
        ActionManager.INSTANCE.setNeedWaitModifyLookFromAction(false);
        ActionManager.INSTANCE.queueClick(
                clickTarget,
                clickSide,
                Vec3.ZERO,
                true,
                1,
                fillItems,
                ActionManager.ActionSource.FILL,
                supportDirection == null
        );
        BlockPos target = pos.immutable();
        ClientLevel sentWorld = this.level;
        List<PrinterBox> sentScope = this.trenchSelectionBoxes;
        Block expected = blockItem.getBlock();
        long window = Math.max(40L, ConfigUtils.getPlaceCooldown());
        var info = this.player.connection.getPlayerInfo(this.player.getUUID());
        if (info != null) window = Math.max(window, 20L + 2L * ((Math.max(0,info.getLatency())+49L)/50L));
        this.trenchFills.reserve(target, expected, this.isInsideTrenchVolume(target), now + window);
        ActionManager.INSTANCE.setExpectedStackPredicate(stack -> stack.getItem() instanceof BlockItem item
                && item.getBlock() == expected && ConfigUtils.isTrenchMode()
                && this.trenchFills.isRequired(target) && BlockUtils.isReplaceable(sentWorld.getBlockState(target))
                && (supportDirection == null || (!BlockUtils.isReplaceable(sentWorld.getBlockState(clickTarget))
                    && BlockUtils.canBeClicked(sentWorld,clickTarget)))
                && this.trenchFills.isWorld(sentWorld) && this.trenchVolume().equals(sentScope));
        ActionManager.INSTANCE.setQueueCompletionListener(result -> {
            if (!this.trenchFills.isWorld(sentWorld)) return;
            if (result.isSent()) {
                this.trenchFillSentThisTick++; this.lastTrenchFillTick = sentWorld.getGameTime();
            } else {
                this.trenchFills.cancel(target); this.trenchRetryAfter.put(target,sentWorld.getGameTime()+10L);
            }
        });
        ActionManager.SendResult sendResult = ActionManager.INSTANCE.sendQueue(this.player);
        if (!sendResult.isSent()) skipIteration.set(true);
    }

    private Item[] trenchMaterials() {
        java.util.LinkedHashSet<Item> items = new java.util.LinkedHashSet<>(java.util.Arrays.asList(
                ClientPlayerTickManager.FILL.resolveFluidFillItemsForTrench(this.player)));
        // Preserve the user's handheld fallback while waterlogged cleanup temporarily switches to a tool.
        if (trenchHandMaterial != null) items.add(trenchHandMaterial);
        return items.toArray(new Item[0]);
    }

    private boolean safeTrenchFillItem(Item item, BlockPos pos) {
        if (!(item instanceof BlockItem blockItem)) return false;
        BlockState state = blockItem.getBlock().defaultBlockState();
        if (state.hasProperty(BlockStateProperties.WATERLOGGED) || !isSealed(this.level,pos,state)) return false;
        return !(blockItem.getBlock() instanceof FallingBlock)
                || ((!LitematicaUtils.isOutsideSelectionTouching(this.trenchSelectionBoxes,pos, true)
                        || !isInsideTrenchVolume(pos.below()))
                    && isSealed(this.level,pos.below(),this.level.getBlockState(pos.below())));
    }

    private static PlayerLook lookAtTrenchFace(LocalPlayer player, BlockPos clickTarget, Direction clickSide) {
        double hx = clickTarget.getX() + 0.5 + clickSide.getStepX() * 0.5;
        double hy = clickTarget.getY() + 0.5 + clickSide.getStepY() * 0.5;
        double hz = clickTarget.getZ() + 0.5 + clickSide.getStepZ() * 0.5;
        double dx = hx - player.getX();
        double dy = hy - player.getEyeY();
        double dz = hz - player.getZ();
        double horiz = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) Mth.clamp(-Math.toDegrees(Math.atan2(dy, Math.max(1.0E-4, horiz))), -90.0, 90.0);
        return new PlayerLook(yaw, pitch);
    }

    private void executeTrenchWaterloggedBreak(BlockPos pos, AtomicReference<Boolean> skipIteration) {
        if (this.level == null || this.level.getBlockState(pos).isAir() || this.isFluid(this.level.getBlockState(pos))) {
            this.trenchWaterloggedTargets.remove(pos);
            return;
        }
        Item[] materials = java.util.Arrays.stream(this.trenchMaterials())
                .filter(item -> this.safeTrenchFillItem(item,pos)).toArray(Item[]::new);
        if (!hasAnyFillItem(this.player,materials)) {
            warnTrench("missingFill"); skipIteration.set(true); return;
        }
        if (!InventoryUtils.playerHasAccessToItems(this.player,materials)) {
            warnTrench("unavailableFill"); skipIteration.set(true); return;
        }
        if (this.player.getMainHandItem().getItem() instanceof BlockItem)
            this.trenchHandMaterial = this.player.getMainHandItem().getItem();
        // Recheck the live state each tick: breaking lower kelp/tall seagrass can clear other targets too.
        BlockState current = this.level.getBlockState(pos);
        boolean aquaticPlant = BlockStateUtils.isClearableAquaticPlant(current);
        boolean candle = BlockStateUtils.isClearableCandle(current);
        boolean waterObstacle = aquaticPlant || candle;
        if (waterObstacle ? !BreakUtils.canClearWaterObstacle(pos)
                : !trenchBlacklistsAllow(pos, current) || !BreakUtils.canBreakBlock(pos)) {
            warnTrench("blockedWaterlogged"); skipIteration.set(true); return;
        }
        // Keep the fill block in hand for zero-hardness plants; candles and regular waterlogged blocks retain tool selection.
        BlockBreakResult result = BreakUtils.INSTANCE.continueDestroyBlockForMine(pos, Direction.DOWN, !aquaticPlant);
        if (aquaticPlant && result != BlockBreakResult.IN_PROGRESS) {
            this.trenchRetryAfter.put(pos.immutable(), this.level.getGameTime() + 1L);
        }
        if (result == BlockBreakResult.IN_PROGRESS) this.activeMinePos = pos.immutable();
        else this.activeMinePos = null;
        skipIteration.set(true);
    }

    private record WalkFloorTarget(BlockPos pos, boolean supported, double distanceSquared) {}

    /** 只铺选区底面外侧、当前工作范围内且在玩家前方的空气格。 */
    private void tryStepForwardAirFloor() {
        ActionManager actions = ActionManager.INSTANCE;
        Minecraft client = Minecraft.getInstance();
        if (this.level == null || this.level != client.level || this.player == null || this.player != client.player
                || !this.player.isAlive() || this.player.isSpectator()
                || this.hasTrenchFillWork() || this.activeMinePos != null
                || AutoTrenchController.INSTANCE.isPlacingBridge() || GoManager.INSTANCE.isBridgeHold()
                || actions.hasQueuedClick() || actions.isPrinterInteractionActive()) {
            return;
        }
        long now = this.level.getGameTime();
        long lastPlacement = Math.max(this.lastTrenchStepFloorTick, this.lastTrenchFillTick);
        int interval = Configs.Place.PLACE_INTERVAL.getIntegerValue();
        if (lastPlacement == now || (lastPlacement != Long.MIN_VALUE && now - lastPlacement < interval)) {
            return;
        }

        PrinterBox interactionBox = this.boxRef.get();
        if (interactionBox == null || this.trenchSelectionBoxes.isEmpty()) {
            return;
        }
        Direction forward = resolveTrenchForwardDirection(this.player);
        List<WalkFloorTarget> targets = this.collectWalkFloorTargets(interactionBox, forward);
        if (targets.isEmpty()) {
            return;
        }

        // 挖掘间隔可能跳过 super.tick() 的流体扫描。铺路前确认本刻没有新的填堵工作。
        List<PrinterBox> scope = this.trenchSelectionBoxes;
        if (this.lastTrenchPrepScanTick != ClientPlayerTickManager.getCurrentHandlerTime()) {
            this.refreshTrenchFillTargets();
            if (this.hasTrenchFillWork() || !this.trenchSelectionBoxes.equals(scope)) {
                return;
            }
        }

        Item[] materials = this.trenchMaterials();
        int limit = Configs.Place.PLACE_BLOCKS_PER_TICK.getIntegerValue();
        boolean packetPlacement = Configs.Place.PRINT_USE_PACKET.getBooleanValue()
                && !this.player.getAbilities().instabuild;
        int attempts = 0;
        for (WalkFloorTarget target : targets) {
            if ((limit > 0 && attempts >= limit) || actions.hasQueuedClick()) {
                break;
            }
            BlockPos pos = target.pos();
            if (!this.canPlaceWalkFloor(pos, forward)) {
                continue;
            }
            // 本地预测成功的上一格可能刚成为支撑。只采用世界中已经可点击的邻格。
            Direction support = this.findTrenchSupport(pos);
            if (support == null && !Configs.Place.PLACE_IN_AIR.getBooleanValue()) {
                continue;
            }

            Item[] walkItems = Arrays.stream(materials)
                    .filter(item -> this.isSafeWalkFloorItem(item, pos))
                    .toArray(Item[]::new);
            if (walkItems.length == 0) {
                continue;
            }
            var held = this.player.getMainHandItem();
            if (held.isEmpty() || !Arrays.asList(walkItems).contains(held.getItem())
                    || InventoryUtils.isShulkerItem(held.getItem())) {
                if (!hasAnyFillItem(this.player, walkItems) || !InventoryUtils.switchToItems(this.player, walkItems)) {
                    break;
                }
                held = this.player.getMainHandItem();
            }
            if (held.isEmpty() || !(held.getItem() instanceof BlockItem item)
                    || !Arrays.asList(walkItems).contains(item)) {
                break;
            }
            if (packetPlacement && attempts == 0) {
                // 纯发包模式本刻的主手数量不会随发送减少，按这组材料的实际数量限制批次。
                limit = limit == 0 ? held.getCount() : Math.min(limit, held.getCount());
            }
            attempts++;
            if (this.sendWalkFloorPlacement(pos, forward, support, item, scope, now).isWaiting()) {
                break;
            }
        }
    }

    private List<WalkFloorTarget> collectWalkFloorTargets(PrinterBox box, Direction forward) {
        List<WalkFloorTarget> targets = new ArrayList<>();
        Set<BlockPos> visited = new HashSet<>();
        int minY = Math.max(this.level.getMinY(), box.minY - 1);
        int maxY = Math.min(box.maxY, Mth.floor(this.player.getY()));

        // 每个子选区只可能在 minY - 1 产生底板。先截取相交的底面，避免扫描整座交互盒。
        for (PrinterBox selection : this.trenchSelectionBoxes) {
            int y = selection.minY - 1;
            if (y < minY || y > maxY) {
                continue;
            }
            int maxX = Math.min(box.maxX, selection.maxX);
            int maxZ = Math.min(box.maxZ, selection.maxZ);
            for (int x = Math.max(box.minX, selection.minX); x <= maxX; x++) {
                for (int z = Math.max(box.minZ, selection.minZ); z <= maxZ; z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (!visited.add(pos) || !this.canPlaceWalkFloor(pos, forward)) {
                        continue;
                    }
                    double dx = x + 0.5 - this.player.getX();
                    double dz = z + 0.5 - this.player.getZ();
                    targets.add(new WalkFloorTarget(pos, this.findTrenchSupport(pos) != null, dx * dx + dz * dz));
                }
            }
        }
        targets.sort(Comparator.comparing((WalkFloorTarget target) -> !target.supported())
                .thenComparingDouble(WalkFloorTarget::distanceSquared));
        return targets;
    }

    private boolean canPlaceWalkFloor(BlockPos pos, Direction forward) {
        int dx = pos.getX() - this.player.getBlockX();
        int dz = pos.getZ() - this.player.getBlockZ();
        return dx * forward.getStepX() + dz * forward.getStepZ() > 0
                && pos.getY() <= Mth.floor(this.player.getY())
                && !this.isInsideTrenchVolume(pos) && this.isInsideTrenchVolume(pos.above())
                && !this.trenchStepFloorPending.containsKey(pos) && !this.trenchFills.isPending(pos)
                && PlayerUtils.canInteracted(pos) && !BlockStateUtils.intersectsPlayer(this.player, pos)
                && BlockStateUtils.isColumnLoaded(this.level, pos.getX() >> 4, pos.getZ() >> 4)
                && this.level.getBlockState(pos).isAir();
    }

    private ActionManager.SendResult sendWalkFloorPlacement(BlockPos target, Direction forward,
                                                            @Nullable Direction support, BlockItem item,
                                                            List<PrinterBox> scope, long now) {
        ClientLevel world = this.level;
        LocalPlayer player = this.player;
        BlockPos clickTarget = support == null ? target : target.relative(support);
        Direction clickSide = support == null ? Direction.DOWN : support.getOpposite();
        ActionManager actions = ActionManager.INSTANCE;
        actions.clearQueue();
        actions.setLook(lookAtTrenchFace(player, clickTarget, clickSide));
        actions.setWaitForHorizontalLook(false);
        actions.setNeedWaitModifyLookFromAction(false);
        if (!actions.queueClick(clickTarget, clickSide, Vec3.ZERO, true, 1,
                new Item[]{item}, ActionManager.ActionSource.FILL, support == null)) {
            return ActionManager.SendResult.NO_QUEUED_ACTION;
        }
        actions.setExpectedStackPredicate(stack -> !stack.isEmpty() && stack.is(item)
                && Minecraft.getInstance().level == world && Minecraft.getInstance().player == player
                && this.level == world && this.player == player && player.isAlive() && !player.isSpectator()
                && ConfigUtils.isPrinterEnable() && ConfigUtils.isTrenchMode()
                && !this.hasTrenchFillWork() && this.activeMinePos == null
                && !AutoTrenchController.INSTANCE.isPlacingBridge() && !GoManager.INSTANCE.isBridgeHold()
                && this.trenchVolume().equals(scope) && this.canPlaceWalkFloor(target, forward)
                && this.isSafeWalkFloorItem(item, target)
                && (support == null ? Configs.Place.PLACE_IN_AIR.getBooleanValue()
                    : !BlockUtils.isReplaceable(world.getBlockState(clickTarget))
                        && BlockUtils.canBeClicked(world, clickTarget)));
        actions.setQueueCompletionListener(result -> {
            if (result.isSent() && Minecraft.getInstance().level == world) {
                long sentTick = world.getGameTime();
                this.trenchStepFloorPending.put(target, sentTick);
                this.trenchWalkSupportPlugs.add(target);
                this.lastTrenchStepFloorTick = sentTick;
            }
        });
        this.lastTrenchStepFloorTick = now;
        return actions.sendQueue(player);
    }

    private boolean isSafeWalkFloorItem(Item item, BlockPos pos) {
        if (!(item instanceof BlockItem blockItem)) {
            return false;
        }
        Block block = blockItem.getBlock();
        if (block instanceof FallingBlock) {
            return false;
        }
        return this.safeTrenchFillItem(item, pos);
    }

    private static Direction resolveTrenchForwardDirection(LocalPlayer player) {
        if (GoManager.INSTANCE.isTrenchWalkActive()) {
            BlockPos wp = GoManager.INSTANCE.getWaypoint();
            if (wp != null) {
                double dx = wp.getX() + 0.5 - player.getX();
                double dz = wp.getZ() + 0.5 - player.getZ();
                if (dx * dx + dz * dz > 0.04) {
                    return Math.abs(dx) >= Math.abs(dz)
                            ? (dx >= 0 ? Direction.EAST : Direction.WEST)
                            : (dz >= 0 ? Direction.SOUTH : Direction.NORTH);
                }
            }
        }
        Vec3 vel = player.getDeltaMovement();
        if (vel.x * vel.x + vel.z * vel.z > 1.0E-4) {
            return Math.abs(vel.x) >= Math.abs(vel.z)
                    ? (vel.x >= 0 ? Direction.EAST : Direction.WEST)
                    : (vel.z >= 0 ? Direction.SOUTH : Direction.NORTH);
        }
        return player.getDirection();
    }

    @Nullable
    private Direction findTrenchSupport(BlockPos pos) {
        Direction[] order = {Direction.DOWN, Direction.NORTH, Direction.SOUTH,
                Direction.EAST, Direction.WEST, Direction.UP};
        for (Direction direction : order) {
            BlockPos support = pos.relative(direction);
            BlockState state = this.level.getBlockState(support);
            if (!BlockUtils.isReplaceable(state) && BlockUtils.canBeClicked(this.level, support)) {
                return direction;
            }
        }
        return null;
    }

    private boolean isFluid(@Nullable BlockState state) {
        return state != null && state.getBlock() instanceof LiquidBlock;
    }

    private boolean isWaterlogged(@Nullable BlockState state) {
        return state != null
                && !(state.getBlock() instanceof LiquidBlock)
                && !state.getFluidState().isEmpty();
    }

}
