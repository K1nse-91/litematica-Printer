package me.aleksilassila.litematica.printer.go;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import me.aleksilassila.litematica.printer.config.Configs;
import me.aleksilassila.litematica.printer.handler.ClientPlayerTickManager;
import me.aleksilassila.litematica.printer.handler.handlers.MineHandler;
import me.aleksilassila.litematica.printer.printer.ActionManager;
import me.aleksilassila.litematica.printer.printer.PlayerLook;
import me.aleksilassila.litematica.printer.printer.PrinterBox;
import me.aleksilassila.litematica.printer.utils.BlockStateUtils;
import me.aleksilassila.litematica.printer.utils.BlockUtils;
import me.aleksilassila.litematica.printer.utils.BreakUtils;
import me.aleksilassila.litematica.printer.utils.ConfigUtils;
import me.aleksilassila.litematica.printer.utils.InventoryUtils;
import me.aleksilassila.litematica.printer.utils.LitematicaUtils;
import me.aleksilassila.litematica.printer.utils.MessageUtils;
import me.aleksilassila.litematica.printer.utils.PlayerUtils;
import me.aleksilassila.litematica.printer.utils.ShamakUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.BlockPos.MutableBlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CactusBlock;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.HoneyBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.MagmaBlock;
import net.minecraft.world.level.block.PowderSnowBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.SlimeBlock;
import net.minecraft.world.level.block.TntBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 自动挖沟控制器（基于 Litematica 两点选区）：
 * 打开工作开关且处于挖掘或挖沟模式时，始终在当前工作层最底层（y = curMinY）沿两点往返自动寻路向前推进，
 * 不往上爬、不追高处残留；当前层可挖方块清完后自动将工作层 Y 值向下推进步长（默认 -6 格），
 * 遇到脚下悬空/断层无法走过时自动从背包拿取实心方块搭桥通过，直到抵达世界底部。
 */
public final class AutoTrenchController {
    public static final AutoTrenchController INSTANCE = new AutoTrenchController();

    private static final int LANE_STEP = 5;
    private static final int LOCAL_PAUSE_RADIUS_XZ = 4;
    private static final double BRIDGE_PLACE_REACH_SQ = 20.25;
    private static final long TARGET_FAIL_COOLDOWN_TICKS = 40L;
    private static final int MAX_COLUMN_FAILS_PER_LAYER = 2;
    private static final int SLICE_RESCAN_INTERVAL_TICKS = 8;
    private static final int CLEAR_CONFIRM_REQUIRED = 5;
    private static final long NO_BLOCK_WARN_COOLDOWN_TICKS = 100L;

    private final Minecraft mc = Minecraft.getInstance();
    private final LongOpenHashSet protectedBridgeBlocks = new LongOpenHashSet();
    private final LongOpenHashSet layerSkippedColumns = new LongOpenHashSet();
    private final Long2IntOpenHashMap columnFailCounts = new Long2IntOpenHashMap();
    private final Long2LongOpenHashMap targetCooldown = new Long2LongOpenHashMap();

    private boolean active;
    private boolean placingBridge;
    private boolean reachedBottom;
    private boolean forwardPass = true;
    private boolean longAlongX = true;

    private List<PrinterBox> baseSelectionBoxes = List.of();
    private List<PrinterBox> trenchSelectionBoxes = List.of();
    private int selMinX;
    private int selMaxX;
    private int selMinZ;
    private int selMaxZ;
    private int curMinY;
    private int curMaxY;
    private int stepY = 6;
    private int laneIndex;
    private int laneCount = 1;
    private long selectionSignature = Long.MIN_VALUE;

    private int clearConfirmTicks;
    private long nextSliceScanTick = Long.MIN_VALUE;
    private long lastNoBlockWarnTick = Long.MIN_VALUE;
    private long lastBridgePlaceTick = Long.MIN_VALUE;

    @Nullable
    private BlockPos activeTarget;
    @Nullable
    private BlockPos pendingTargetCandidate;
    @Nullable
    private BlockPos pendingUnloadedTarget;
    private boolean sliceHasRemaining;
    private boolean sliceHasUnloaded;

    private AutoTrenchController() {
        this.columnFailCounts.defaultReturnValue(0);
        this.targetCooldown.defaultReturnValue(Long.MIN_VALUE);
    }

    public boolean isActive() {
        return this.active && !this.reachedBottom;
    }

    public boolean isPlacingBridge() {
        return this.placingBridge;
    }

    @Nullable
    public BlockPos getActiveTarget() {
        return this.activeTarget;
    }

    @Nullable
    public PrinterBox getCurrentSliceRenderBox() {
        if (!this.active || this.reachedBottom) {
            return null;
        }
        return new PrinterBox(this.selMinX, this.curMinY, this.selMinZ, this.selMaxX, this.curMaxY, this.selMaxZ);
    }

    public boolean isProtectedBridgeBlock(@Nullable BlockPos pos) {
        if (!this.active || pos == null || this.protectedBridgeBlocks.isEmpty()) {
            return false;
        }
        return this.protectedBridgeBlocks.contains(pos.asLong());
    }

    public boolean isInActiveSlice(@Nullable BlockPos pos) {
        if (!this.active || this.reachedBottom || pos == null) {
            return false;
        }
        if (pos.getY() < this.curMinY || pos.getY() > this.curMaxY) {
            return false;
        }
        if (ConfigUtils.isTrenchMode()) return LitematicaUtils.isWithinSelectionBoxes(this.trenchSelectionBoxes,pos);
        for (int i = 0; i < this.baseSelectionBoxes.size(); i++) {
            PrinterBox b = this.baseSelectionBoxes.get(i);
            if (pos.getX() >= b.minX && pos.getX() <= b.maxX && pos.getZ() >= b.minZ && pos.getZ() <= b.maxZ) {
                return true;
            }
        }
        return false;
    }

    public List<PrinterBox> getTrenchSelectionBoxes() {
        return this.trenchSelectionBoxes;
    }

    public List<PrinterBox> getActiveSliceBoxes(@Nullable PrinterBox playerInteractionBox) {
        if (!this.active || this.reachedBottom || playerInteractionBox == null) {
            return List.of();
        }
        ArrayList<PrinterBox> out = new ArrayList<>(this.baseSelectionBoxes.size());
        for (int i = 0; i < this.baseSelectionBoxes.size(); i++) {
            PrinterBox base = this.baseSelectionBoxes.get(i);
            int minX = Math.max(playerInteractionBox.minX, base.minX);
            int minY = Math.max(playerInteractionBox.minY, this.curMinY);
            int minZ = Math.max(playerInteractionBox.minZ, base.minZ);
            int maxX = Math.min(playerInteractionBox.maxX, base.maxX);
            int maxY = Math.min(playerInteractionBox.maxY, this.curMaxY);
            if (ConfigUtils.isTrenchMode()) maxY = Math.min(maxY, base.maxY);
            int maxZ = Math.min(playerInteractionBox.maxZ, base.maxZ);
            if (minX <= maxX && minY <= maxY && minZ <= maxZ) {
                out.add(new PrinterBox(minX, minY, minZ, maxX, maxY, maxZ));
            }
        }
        return out;
    }

    public void resetRuntime() {
        this.deactivate(null);
    }

    public void tick() {
        this.placingBridge = false;
        if (!this.conditionsMet()) {
            this.deactivate(null);
            return;
        }

        LocalPlayer player = this.mc.player;
        ClientLevel level = this.mc.level;
        List<PrinterBox> boxes = LitematicaUtils.createSelection1Boxes();
        if (boxes.isEmpty()) {
            this.deactivate(this.active ? "§e[自动挖沟] 未检测到 Litematica 两点选区，已停止" : null);
            return;
        }

        long sig = computeSelectionSignature(boxes);
        if (!this.active || sig != this.selectionSignature) {
            this.initializeFromSelection(level, player, boxes, sig);
        }

        if (this.reachedBottom) {
            GoManager.INSTANCE.stopTrenchWalk();
            return;
        }

        long now = ClientPlayerTickManager.getCurrentHandlerTime();
        if (GoManager.INSTANCE.isManualActive() || GoManager.INSTANCE.isAutoWalkActive()) {
            return;
        }

        // 1. 先检查手边真实可交互距离内是否还有待挖方块；有则先暂停移动让 MineHandler 挖干净
        boolean localWork = ClientPlayerTickManager.MINE.hasPendingIterationWork() || this.hasLocalDiggableWork(level, player);
        GoManager.INSTANCE.setTrenchMovementPaused(localWork);
        if (localWork) {
            if (!ConfigUtils.isTrenchMode() && Configs.Go.AUTO_TRENCH_BRIDGE.getBooleanValue()
                    && player.isInWater()
                    && player.getBlockY() >= this.curMinY - 1) {
                BlockPos selfFloor = player.blockPosition().below();
                if (isWaterFloor(level, selfFloor) && isWithinBridgeReach(player, selfFloor)) {
                    boolean placedOrWaiting = this.tryPlaceBridgeBlock(level, player, selfFloor, now);
                    GoManager.INSTANCE.setTrenchBridgeHold(placedOrWaiting);
                    this.clearConfirmTicks = 0;
                    return;
                }
            }
            GoManager.INSTANCE.setTrenchBridgeHold(false);
            this.clearConfirmTicks = 0;
            return;
        }

        // 若此前刚发起巡逻目标但寻路已停止且该列仍未清理完毕，累计失败次数以防死磕同一格
        if (this.activeTarget != null && !GoManager.INSTANCE.isTrenchWalkActive()) {
            BlockPos prev = this.activeTarget;
            long colKey = columnKey(prev.getX(), prev.getZ());
            if (this.columnHasFloorReachableWork(level, player, prev.getX(), prev.getZ())) {
                int fails = this.columnFailCounts.get(colKey) + 1;
                this.columnFailCounts.put(colKey, fails);
                if (fails >= MAX_COLUMN_FAILS_PER_LAYER && !ConfigUtils.isTrenchMode()) {
                    this.layerSkippedColumns.add(colKey);
                } else {
                    this.targetCooldown.put(colKey, now + TARGET_FAIL_COOLDOWN_TICKS);
                }
            }
            this.activeTarget = null;
        }

        // 2. 搭桥执行：仅在需要平铺/台阶往下走且脚下缺方块时从背包取块放置
        if (Configs.Go.AUTO_TRENCH_BRIDGE.getBooleanValue() && GoManager.INSTANCE.isTrenchWalkActive()) {
            if (this.tickBridgePlacement(level, player, now)) {
                return;
            }
        } else {
            GoManager.INSTANCE.setTrenchBridgeHold(false);
        }

        // 3. 定时或空闲时扫描当前工作层，驱动最底层往返推进或 Y 值向下 -stepY
        if (now >= this.nextSliceScanTick || !GoManager.INSTANCE.isTrenchWalkActive()) {
            this.scanActiveSlice(level, player, now);
            this.nextSliceScanTick = now + SLICE_RESCAN_INTERVAL_TICKS;
        }

        if (!this.sliceHasRemaining && !this.sliceHasUnloaded && !ClientPlayerTickManager.MINE.hasPendingIterationWork()) {
            if (++this.clearConfirmTicks >= CLEAR_CONFIRM_REQUIRED) {
                this.advanceLayerDownward(level, player, now);
            }
            return;
        }
        this.clearConfirmTicks = 0;

        if (!GoManager.INSTANCE.isTrenchWalkActive()) {
            this.dispatchNextPatrolStep(level, player);
        }
    }

    private boolean conditionsMet() {
        LocalPlayer player = this.mc.player;
        return player != null
                && this.mc.level != null
                && !player.isDeadOrDying()
                && Configs.Go.AUTO_TRENCH_WALK.getBooleanValue()
                && ConfigUtils.isPrinterEnable()
                && (ConfigUtils.isMineMode() || ConfigUtils.isTrenchMode())
                && !ConfigUtils.isPrintModeActive();
    }

    private void deactivate(@Nullable String msg) {
        GoManager.INSTANCE.stopTrenchWalk();
        if (this.active && msg != null) {
            MessageUtils.addMessage(msg);
        }
        this.active = false;
        this.placingBridge = false;
        this.reachedBottom = false;
        this.baseSelectionBoxes = List.of();
        this.trenchSelectionBoxes = List.of();
        this.selectionSignature = Long.MIN_VALUE;
        this.activeTarget = null;
        this.pendingTargetCandidate = null;
        this.pendingUnloadedTarget = null;
        this.protectedBridgeBlocks.clear();
        this.layerSkippedColumns.clear();
        this.columnFailCounts.clear();
        this.targetCooldown.clear();
        this.clearConfirmTicks = 0;
        this.nextSliceScanTick = Long.MIN_VALUE;
    }

    private void initializeFromSelection(ClientLevel level, LocalPlayer player, List<PrinterBox> boxes, long sig) {
        int minX = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxZ = Integer.MIN_VALUE;
        int topY = Integer.MIN_VALUE;
        for (int i = 0; i < boxes.size(); i++) {
            PrinterBox b = boxes.get(i);
            minX = Math.min(minX, b.minX);
            maxX = Math.max(maxX, b.maxX);
            minZ = Math.min(minZ, b.minZ);
            maxZ = Math.max(maxZ, b.maxZ);
            topY = Math.max(topY, b.maxY);
        }

        this.baseSelectionBoxes = List.copyOf(boxes);
        this.trenchSelectionBoxes = boxes.stream().map(box -> new PrinterBox(
                box.minX,level.getMinY(),box.minZ,box.maxX,box.maxY,box.maxZ)).toList();
        this.selMinX = minX;
        this.selMaxX = maxX;
        this.selMinZ = minZ;
        this.selMaxZ = maxZ;
        this.stepY = Math.max(1, Configs.Go.AUTO_TRENCH_STEP_Y.getIntegerValue());
        this.curMaxY = topY;
        this.curMinY = Math.max(level.getMinY(), this.curMaxY - (this.stepY - 1));
        this.longAlongX = (maxX - minX) >= (maxZ - minZ);
        int width = this.longAlongX ? (maxZ - minZ + 1) : (maxX - minX + 1);
        this.laneCount = Math.max(1, (width + LANE_STEP - 1) / LANE_STEP);
        this.laneIndex = 0;

        double playerMain = this.longAlongX ? player.getX() : player.getZ();
        int mainMin = this.longAlongX ? minX : minZ;
        int mainMax = this.longAlongX ? maxX : maxZ;
        this.forwardPass = Math.abs(playerMain - mainMin) <= Math.abs(playerMain - mainMax);

        this.selectionSignature = sig;
        this.active = true;
        this.reachedBottom = false;
        this.activeTarget = null;
        this.pendingTargetCandidate = null;
        this.pendingUnloadedTarget = null;
        this.clearConfirmTicks = 0;
        this.nextSliceScanTick = Long.MIN_VALUE;
        this.protectedBridgeBlocks.clear();
        this.layerSkippedColumns.clear();
        this.columnFailCounts.clear();
        this.targetCooldown.clear();
        GoManager.INSTANCE.stopTrenchWalk();

        this.skipInitialEmptyLayers(level, player, ClientPlayerTickManager.getCurrentHandlerTime());
        if (!this.reachedBottom) {
            MessageUtils.addMessage("§a[自动挖沟] 已启动，工作层 Y: " + this.curMinY + " ~ " + this.curMaxY);
        }
    }

    private void skipInitialEmptyLayers(ClientLevel level, LocalPlayer player, long now) {
        while (this.curMaxY >= level.getMinY()) {
            this.scanActiveSlice(level, player, now);
            if (this.sliceHasRemaining || this.sliceHasUnloaded) {
                return;
            }
            int nextMax = this.curMinY - 1;
            if (nextMax < level.getMinY()) {
                this.finishAllLayers();
                return;
            }
            this.curMaxY = nextMax;
            this.curMinY = Math.max(level.getMinY(), this.curMaxY - (this.stepY - 1));
        }
        this.finishAllLayers();
    }

    private void advanceLayerDownward(ClientLevel level, LocalPlayer player, long now) {
        if (ConfigUtils.isTrenchMode()) {
            this.scanActiveSlice(level,player,now);
            if (this.sliceHasRemaining || this.sliceHasUnloaded || ClientPlayerTickManager.MINE.hasTrenchPendingConfirmation()) {
                this.clearConfirmTicks = 0; return;
            }
        }
        this.clearConfirmTicks = 0;
        this.protectedBridgeBlocks.clear();
        this.layerSkippedColumns.clear();
        this.columnFailCounts.clear();
        this.targetCooldown.clear();
        this.activeTarget = null;
        GoManager.INSTANCE.stopTrenchWalk();

        while (true) {
            int nextMax = this.curMinY - 1;
            if (nextMax < level.getMinY()) {
                this.finishAllLayers();
                return;
            }
            this.curMaxY = nextMax;
            this.curMinY = Math.max(level.getMinY(), this.curMaxY - (this.stepY - 1));
            this.laneIndex = 0;
            this.forwardPass = !this.forwardPass;

            this.scanActiveSlice(level, player, now);
            if (this.sliceHasRemaining || this.sliceHasUnloaded) {
                MessageUtils.addMessage("§b[自动挖沟] 上层已挖空，Y 向下推进至 " + this.curMinY + " ~ " + this.curMaxY);
                this.dispatchNextPatrolStep(level, player);
                return;
            }
        }
    }

    private void finishAllLayers() {
        this.reachedBottom = true;
        GoManager.INSTANCE.stopTrenchWalk();
        MessageUtils.addMessage("§a[自动挖沟] 全部 Y 层已挖掘完成！");
    }

    private boolean tickBridgePlacement(ClientLevel level, LocalPlayer player, long now) {
        BlockPos wp = GoManager.INSTANCE.getWaypoint();
        if (wp == null) {
            GoManager.INSTANCE.setTrenchBridgeHold(false);
            return false;
        }

        boolean inWater = player.isInWater();
        if (wp.getY() > player.getBlockY()
                && !(inWater && wp.getY() <= this.curMinY + 1 && wp.getY() <= player.getBlockY() + 1)) {
            GoManager.INSTANCE.setTrenchBridgeHold(false);
            return false;
        }

        // 1. 优先加固玩家当前脚下
        BlockPos selfFloor = player.blockPosition().below();
        if (wp.getY() >= player.getBlockY()
                && (inWater || isWaterFloor(level, selfFloor) || (!isSolidFloor(level, selfFloor) && isHorizontallyNear(player, wp, 1.35)))
                && needsBridgePlacement(level, selfFloor)
                && isWithinBridgeReach(player, selfFloor)) {
            boolean placedOrWaiting = this.tryPlaceBridgeBlock(level, player, selfFloor, now);
            GoManager.INSTANCE.setTrenchBridgeHold(placedOrWaiting);
            return placedOrWaiting;
        }

        // 2. 当前路点脚下是水或悬空时停步搭路
        BlockPos floorPos = wp.below();
        if (needsBridgePlacement(level, floorPos)) {
            if (!isWithinBridgeReach(player, floorPos)) {
                GoManager.INSTANCE.setTrenchBridgeHold(false);
                return false;
            }
            boolean placedOrWaiting = this.tryPlaceBridgeBlock(level, player, floorPos, now);
            GoManager.INSTANCE.setTrenchBridgeHold(placedOrWaiting);
            return placedOrWaiting;
        }

        // 3. 当前路点已稳固时，提前预铺下一个路点脚下的水或断层
        GoManager.INSTANCE.setTrenchBridgeHold(false);
        if (wp.getY() <= player.getBlockY()) {
            List<BlockPos> path = GoManager.INSTANCE.getPath();
            int nextIdx = GoManager.INSTANCE.getWaypointIndex() + 1;
            if (nextIdx < path.size()) {
                BlockPos nextWp = path.get(nextIdx);
                if (nextWp.getY() <= wp.getY()) {
                    BlockPos nextFloor = nextWp.below();
                    if (needsBridgePlacement(level, nextFloor) && isWithinBridgeReach(player, nextFloor)) {
                        this.tryPlaceBridgeBlock(level, player, nextFloor, now);
                    }
                }
            }
        }
        return false;
    }

    private static boolean needsBridgePlacement(ClientLevel level, BlockPos floorPos) {
        return !isSolidFloor(level, floorPos) && BlockUtils.isReplaceable(level.getBlockState(floorPos));
    }

    private static boolean isWaterFloor(ClientLevel level, BlockPos floorPos) {
        BlockState state = level.getBlockState(floorPos);
        return state.getCollisionShape(level, floorPos).isEmpty()
                && state.getFluidState().is(FluidTags.WATER)
                && BlockUtils.isReplaceable(state);
    }

    private static boolean isWithinBridgeReach(LocalPlayer player, BlockPos pos) {
        double ex = pos.getX() + 0.5 - player.getX();
        double ey = pos.getY() + 0.5 - player.getEyeY();
        double ez = pos.getZ() + 0.5 - player.getZ();
        return ex * ex + ey * ey + ez * ez <= BRIDGE_PLACE_REACH_SQ;
    }

    private boolean tryPlaceBridgeBlock(ClientLevel level, LocalPlayer player, BlockPos placePos, long now) {
        if (BlockStateUtils.intersectsPlayer(player, placePos)) {
            this.placingBridge = false;
            return false;
        }
        if (this.lastBridgePlaceTick == now) {
            this.placingBridge = true;
            return true;
        }
        int placementInterval = Configs.Place.PLACE_INTERVAL.getIntegerValue();
        if (placementInterval > 0 && this.lastBridgePlaceTick != Long.MIN_VALUE && now - this.lastBridgePlaceTick < placementInterval) {
            this.placingBridge = true;
            return true;
        }

        Direction supportDir = this.findBridgeSupport(level, placePos);
        BlockPos clickTarget;
        Direction clickSide;
        if (supportDir != null) {
            clickTarget = placePos.relative(supportDir);
            clickSide = supportDir.getOpposite();
        } else if (Configs.Place.PLACE_IN_AIR.getBooleanValue()) {
            clickTarget = placePos;
            clickSide = Direction.DOWN;
        } else {
            return false;
        }

        Item blockItem = this.selectSolidBuildingBlock(level, player, placePos);
        if (blockItem == null) {
            if (this.lastNoBlockWarnTick == Long.MIN_VALUE || now - this.lastNoBlockWarnTick >= NO_BLOCK_WARN_COOLDOWN_TICKS) {
                this.lastNoBlockWarnTick = now;
                MessageUtils.addMessage("§c[自动挖沟] 背包内缺少可用于搭桥的实心方块！");
            }
            return false;
        }

        this.placingBridge = true;
        ActionManager.INSTANCE.clearQueue();
        PlayerLook look = lookAtFace(player, clickTarget, clickSide);
        ActionManager.INSTANCE.setLook(look);
        ActionManager.INSTANCE.setWaitForHorizontalLook(false);
        ActionManager.INSTANCE.setNeedWaitModifyLookFromAction(false);
        ActionManager.INSTANCE.queueClick(
                clickTarget,
                clickSide,
                Vec3.ZERO,
                true,
                1,
                new Item[]{blockItem},
                ActionManager.ActionSource.FILL,
                supportDir == null
        );
        ActionManager.INSTANCE.sendQueue(player);
        this.protectedBridgeBlocks.add(placePos.asLong());
        this.lastBridgePlaceTick = now;
        return true;
    }

    private static PlayerLook lookAtFace(LocalPlayer player, BlockPos clickTarget, Direction clickSide) {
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

    @Nullable
    private Direction findBridgeSupport(ClientLevel level, BlockPos placePos) {
        Direction[] order = {Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST, Direction.DOWN, Direction.UP};
        for (Direction dir : order) {
            BlockPos support = placePos.relative(dir);
            BlockState state = level.getBlockState(support);
            if (!BlockUtils.isReplaceable(state) && BlockUtils.canBeClicked(level, support)) {
                return dir;
            }
        }
        return null;
    }

    @Nullable
    private Item selectSolidBuildingBlock(ClientLevel level, LocalPlayer player, BlockPos targetPos) {
        ItemStack mainHand = player.getMainHandItem();
        if (isSafeBuildingBlockStack(level, mainHand, targetPos)) {
            return mainHand.getItem();
        }

        Inventory inv = player.getInventory();
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = inv.getItem(slot);
            if (isSafeBuildingBlockStack(level, stack, targetPos)
                    && InventoryUtils.setPickedItemToHand(slot, stack, this.mc)) {
                return player.getMainHandItem().getItem();
            }
        }

        for (int slot = 9; slot < inv.getContainerSize(); slot++) {
            ItemStack stack = inv.getItem(slot);
            if (isSafeBuildingBlockStack(level, stack, targetPos)
                    && InventoryUtils.setPickedItemToHand(slot, stack, this.mc)) {
                return player.getMainHandItem().getItem();
            }
        }
        return null;
    }

    private static boolean isSafeBuildingBlockStack(ClientLevel level, @Nullable ItemStack stack, BlockPos pos) {
        if (stack == null || stack.isEmpty() || !(stack.getItem() instanceof BlockItem blockItem)) {
            return false;
        }
        Block block = blockItem.getBlock();
        if (block instanceof FallingBlock
                || block instanceof ShulkerBoxBlock
                || block instanceof EntityBlock
                || block instanceof BaseEntityBlock
                || block instanceof TntBlock
                || block instanceof SlimeBlock
                || block instanceof HoneyBlock
                || block instanceof CactusBlock
                || block instanceof MagmaBlock
                || block instanceof CampfireBlock
                || block instanceof PowderSnowBlock) {
            return false;
        }
        BlockState state = block.defaultBlockState();
        return Block.isShapeFullBlock(state.getCollisionShape(level, pos));
    }

    private boolean hasLocalDiggableWork(ClientLevel level, LocalPlayer player) {
        int px = player.getBlockX();
        int pz = player.getBlockZ();
        int minX = Math.max(this.selMinX, px - LOCAL_PAUSE_RADIUS_XZ);
        int maxX = Math.min(this.selMaxX, px + LOCAL_PAUSE_RADIUS_XZ);
        int minZ = Math.max(this.selMinZ, pz - LOCAL_PAUSE_RADIUS_XZ);
        int maxZ = Math.min(this.selMaxZ, pz + LOCAL_PAUSE_RADIUS_XZ);
        if (minX > maxX || minZ > maxZ) {
            return false;
        }
        if (ConfigUtils.isTrenchMode() && ClientPlayerTickManager.MINE.hasTrenchFillWork()) return true;
        MutableBlockPos mpos = new MutableBlockPos();
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (!BlockStateUtils.isColumnLoaded(level, x >> 4, z >> 4)) {
                    continue;
                }
                for (int y = this.curMinY; y <= this.curMaxY; y++) {
                    mpos.set(x, y, z);
                    if (this.isActivelyMineableNow(level, player, mpos)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private boolean isActivelyMineableNow(ClientLevel level, LocalPlayer player, BlockPos pos) {
        if (!PlayerUtils.canInteracted(pos)) {
            return false;
        }
        if (ConfigUtils.isTrenchMode() && this.hasReachableTrenchPrep(level,pos)) return true;
        if (ClientPlayerTickManager.MINE.isOnCooldown(pos)
                || BreakUtils.INSTANCE.isRecentlyBroken(pos)
                || BreakUtils.INSTANCE.isPendingDelayedDestroy(pos)) {
            return false;
        }
        return this.isDiggableSliceBlock(level, player, pos);
    }

    private void scanActiveSlice(ClientLevel level, LocalPlayer player, long now) {
        this.sliceHasRemaining = false;
        this.sliceHasUnloaded = false;
        this.pendingTargetCandidate = null;
        this.pendingUnloadedTarget = null;

        int laneMinor = this.currentLaneMinorCoord();
        double bestScore = Double.MAX_VALUE;
        double bestUnloadedScore = Double.MAX_VALUE;
        MutableBlockPos mpos = new MutableBlockPos();
        int playerMain = this.longAlongX ? player.getBlockX() : player.getBlockZ();
        int maxFloorReachY = ConfigUtils.isTrenchMode() ? this.curMaxY : this.maxFloorReachableY();

        for (int i = 0; i < this.baseSelectionBoxes.size(); i++) {
            PrinterBox box = this.baseSelectionBoxes.get(i);
            int minCx = box.minX >> 4;
            int maxCx = box.maxX >> 4;
            int minCz = box.minZ >> 4;
            int maxCz = box.maxZ >> 4;

            for (int cx = minCx; cx <= maxCx; cx++) {
                int x0 = Math.max(box.minX, cx << 4);
                int x1 = Math.min(box.maxX, (cx << 4) + 15);
                for (int cz = minCz; cz <= maxCz; cz++) {
                    int z0 = Math.max(box.minZ, cz << 4);
                    int z1 = Math.min(box.maxZ, (cz << 4) + 15);

                    if (!BlockStateUtils.isColumnLoaded(level, cx, cz)) {
                        this.sliceHasUnloaded = true;
                        int ux = (x0 + x1) >> 1;
                        int uz = (z0 + z1) >> 1;
                        double dSq = sq(ux + 0.5 - player.getX()) + sq(uz + 0.5 - player.getZ());
                        if (dSq < bestUnloadedScore) {
                            bestUnloadedScore = dSq;
                            this.pendingUnloadedTarget = new BlockPos(ux, this.curMinY, uz);
                        }
                        continue;
                    }

                    LevelChunk chunk = level.getChunk(cx, cz);
                    if (!ConfigUtils.isTrenchMode() && this.chunkSliceHasOnlyAir(chunk, this.curMinY, maxFloorReachY)) {
                        continue;
                    }

                    for (int x = x0; x <= x1; x++) {
                        for (int z = z0; z <= z1; z++) {
                            long colKey = columnKey(x, z);
                            if (!ConfigUtils.isTrenchMode() && this.layerSkippedColumns.contains(colKey)) {
                                continue;
                            }

                            int colLowestY = Integer.MIN_VALUE;
                            for (int y = this.curMinY; y <= maxFloorReachY; y++) {
                                mpos.set(x, y, z);
                                if (this.isDiggableSliceBlock(level, player, mpos)) {
                                    colLowestY = y;
                                    this.sliceHasRemaining = true;
                                    break;
                                }
                            }

                            if (colLowestY != Integer.MIN_VALUE && this.targetCooldown.get(colKey) <= now) {
                                int mainCoord = this.longAlongX ? x : z;
                                int minorCoord = this.longAlongX ? z : x;
                                boolean sameLane = Math.abs(minorCoord - laneMinor) <= 2;
                                boolean aheadInPass = this.forwardPass ? mainCoord >= playerMain - 2 : mainCoord <= playerMain + 2;

                                double score = sq(x + 0.5 - player.getX()) + sq(z + 0.5 - player.getZ());
                                if (!sameLane) {
                                    score += 10000.0;
                                } else if (!aheadInPass) {
                                    score += 2000.0;
                                }

                                if (score < bestScore) {
                                    bestScore = score;
                                    this.pendingTargetCandidate = new BlockPos(x, colLowestY, z);
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private boolean chunkSliceHasOnlyAir(LevelChunk chunk, int minY, int maxY) {
        LevelChunkSection[] sections = chunk.getSections();
        int chunkMinY = chunk.getMinY();
        int startIdx = Math.max(0, (minY - chunkMinY) >> 4);
        int endIdx = Math.min(sections.length - 1, (maxY - chunkMinY) >> 4);
        for (int idx = startIdx; idx <= endIdx; idx++) {
            LevelChunkSection sec = sections[idx];
            if (sec != null && !sec.hasOnlyAir()) {
                return false;
            }
        }
        return true;
    }

    private int maxFloorReachableY() {
        double workRange = Configs.Core.CHECK_PLAYER_INTERACTION_RANGE.getBooleanValue()
                ? Math.min(4.5, Math.max(2.0, ConfigUtils.getWorkRange()))
                : Math.max(2.0, ConfigUtils.getWorkRange());
        int maxDelta = Math.max(2, (int) Math.floor(workRange + 1.3));
        return Math.min(this.curMaxY, this.curMinY + maxDelta);
    }

    private boolean columnHasFloorReachableWork(ClientLevel level, LocalPlayer player, int x, int z) {
        if (!BlockStateUtils.isColumnLoaded(level, x >> 4, z >> 4)) {
            return false;
        }
        MutableBlockPos mpos = new MutableBlockPos();
        int maxReachY = this.maxFloorReachableY();
        for (int y = this.curMinY; y <= maxReachY; y++) {
            mpos.set(x, y, z);
            if (this.isDiggableSliceBlock(level, player, mpos)) {
                return true;
            }
        }
        return false;
    }

    private void dispatchNextPatrolStep(ClientLevel level, LocalPlayer player) {
        BlockPos target = this.pendingTargetCandidate;
        if (target == null && this.sliceHasUnloaded) {
            target = this.pendingUnloadedTarget;
        }

        double horizTol = ConfigUtils.isTrenchMode() ? 1.0 : Math.max(1.5, Math.min(3.0, ConfigUtils.getWorkRange() - 0.8));

        if (target == null) {
            BlockPos endpoint = this.currentPatrolEndpoint();
            if (isHorizontallyNear(player, endpoint, 2.0)) {
                this.advancePatrolLaneOrFlip();
                endpoint = this.currentPatrolEndpoint();
            }
            this.activeTarget = endpoint;
            GoManager.INSTANCE.dispatchTrenchGoal(
                    endpoint,
                    GoPathfinder.trenchFloorGoal(endpoint.getX(), endpoint.getY(), endpoint.getZ(), horizTol, endpoint.getY() + 1),
                    true
            );
            return;
        }

        int playerMain = this.longAlongX ? player.getBlockX() : player.getBlockZ();
        int targetMain = this.longAlongX ? target.getX() : target.getZ();
        if (this.forwardPass && targetMain < playerMain - 4) {
            this.forwardPass = false;
        } else if (!this.forwardPass && targetMain > playerMain + 4) {
            this.forwardPass = true;
        }

        this.activeTarget = target;
        GoManager.INSTANCE.dispatchTrenchGoal(
                target,
                GoPathfinder.trenchFloorGoal(target.getX(), target.getY(), target.getZ(), horizTol, target.getY() + 1),
                true
        );
    }

    private BlockPos currentPatrolEndpoint() {
        int minor = this.currentLaneMinorCoord();
        int major = this.longAlongX
                ? (this.forwardPass ? this.selMaxX : this.selMinX)
                : (this.forwardPass ? this.selMaxZ : this.selMinZ);
        return this.longAlongX
                ? new BlockPos(major, this.curMinY, minor)
                : new BlockPos(minor, this.curMinY, major);
    }

    private int currentLaneMinorCoord() {
        int minorMin = this.longAlongX ? this.selMinZ : this.selMinX;
        int minorMax = this.longAlongX ? this.selMaxZ : this.selMaxX;
        int span = minorMax - minorMin + 1;
        if (this.laneCount <= 1 || span <= LANE_STEP) {
            return (minorMin + minorMax) >> 1;
        }
        int offset = Math.min(span - 1, this.laneIndex * LANE_STEP + (LANE_STEP >> 1));
        return minorMin + offset;
    }

    private void advancePatrolLaneOrFlip() {
        this.forwardPass = !this.forwardPass;
        if (this.laneCount > 1) {
            this.laneIndex = (this.laneIndex + 1) % this.laneCount;
        }
    }

    private boolean hasReachableTrenchPrep(ClientLevel level, BlockPos anchor) {
        return this.isInActiveSlice(anchor) && this.hasTrenchPrepAt(level,anchor,true);
    }

    private boolean hasTrenchPrepAt(ClientLevel level, BlockPos anchor, boolean reachable) {
        if (this.isTrenchPrepCell(level,anchor,reachable)) return true;
        for (Direction side : Direction.values()) {
            BlockPos outside = anchor.relative(side);
            if (LitematicaUtils.isOutsideSelectionTouching(this.trenchSelectionBoxes,outside, true)
                    && this.isTrenchPrepCell(level,outside,reachable)) return true;
        }
        return false;
    }

    private boolean isTrenchPrepCell(ClientLevel level, BlockPos pos, boolean reachable) {
        if (reachable && (!PlayerUtils.canInteracted(pos) || BlockStateUtils.intersectsPlayer(this.mc.player, pos))) return false;
        if (!BlockStateUtils.isColumnLoaded(level,pos.getX()>>4,pos.getZ()>>4)) {
            this.sliceHasUnloaded = true; return true;
        }
        BlockState state = level.getBlockState(pos);
        boolean candlePrep = BlockStateUtils.isClearableCandle(state)
                && (!state.getFluidState().isEmpty() || BlockStateUtils.hasAdjacentFluid(level, pos));
        return !state.getFluidState().isEmpty() || BlockStateUtils.isClearableAquaticPlant(state)
                || candlePrep || ClientPlayerTickManager.MINE.isTrenchPrepPendingAt(pos);
    }

    private boolean isDiggableSliceBlock(ClientLevel level, LocalPlayer player, BlockPos pos) {
        if (ConfigUtils.isTrenchMode() && this.isInActiveSlice(pos) && this.hasTrenchPrepAt(level,pos,false)) return true;
        if (!this.isInActiveSlice(pos) || (this.protectedBridgeBlocks.contains(pos.asLong())
                && !ClientPlayerTickManager.MINE.isTrenchDrainPlug(pos))
                || (ConfigUtils.isTrenchMode() && ClientPlayerTickManager.MINE.isProtectedWalkSupport(pos))) {
            return false;
        }
        BlockState state = level.getBlockState(pos);
        if (state.isAir() || state.getBlock() instanceof LiquidBlock) {
            return false;
        }
        if (Configs.Break.BREAK_CHECK_HARDNESS.getBooleanValue()
                && state.getBlock().defaultDestroyTime() < 0.0F
                && !ShamakUtils.isInstantMineTarget(player, state)) {
            return false;
        }
        if (this.mc.gameMode != null && player.blockActionRestricted(level, pos, this.mc.gameMode.getPlayerMode())) {
            return false;
        }
        return MineHandler.mineRestriction(pos, state)
                && BreakUtils.canBreakBlock(pos, ClientPlayerTickManager.MINE.isTrenchDrainPlug(pos));
    }

    private static boolean isSolidFloor(ClientLevel level, BlockPos floorPos) {
        return !level.getBlockState(floorPos).getCollisionShape(level, floorPos).isEmpty();
    }

    private static boolean isHorizontallyNear(LocalPlayer player, BlockPos pos, double dist) {
        double dx = pos.getX() + 0.5 - player.getX();
        double dz = pos.getZ() + 0.5 - player.getZ();
        return dx * dx + dz * dz <= dist * dist;
    }

    private static long columnKey(int x, int z) {
        return (long) x << 32 | (z & 0xFFFFFFFFL);
    }

    private static long computeSelectionSignature(List<PrinterBox> boxes) {
        long h = 1469598103934665603L;
        h = (h ^ Configs.Go.AUTO_TRENCH_STEP_Y.getIntegerValue()) * 1099511628211L;
        for (int i = 0; i < boxes.size(); i++) {
            PrinterBox b = boxes.get(i);
            h = (h ^ b.minX) * 1099511628211L;
            h = (h ^ b.minY) * 1099511628211L;
            h = (h ^ b.minZ) * 1099511628211L;
            h = (h ^ b.maxX) * 1099511628211L;
            h = (h ^ b.maxY) * 1099511628211L;
            h = (h ^ b.maxZ) * 1099511628211L;
        }
        return h;
    }

    private static double sq(double v) {
        return v * v;
    }
}
