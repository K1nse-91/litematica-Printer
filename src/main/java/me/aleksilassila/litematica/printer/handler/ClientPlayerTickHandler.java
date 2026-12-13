package me.aleksilassila.litematica.printer.handler;

import fi.dy.masa.malilib.config.options.ConfigBoolean;
import fi.dy.masa.malilib.config.options.ConfigOptionList;
import lombok.Getter;
import me.aleksilassila.litematica.printer.Reference;
import me.aleksilassila.litematica.printer.config.Configs;
import me.aleksilassila.litematica.printer.enums.*;
import me.aleksilassila.litematica.printer.printer.*;
import me.aleksilassila.litematica.printer.printer.ActionManager;
import me.aleksilassila.litematica.printer.utils.BlockStateUtils;
import me.aleksilassila.litematica.printer.utils.ConfigUtils;
import me.aleksilassila.litematica.printer.utils.LitematicaUtils;
import me.aleksilassila.litematica.printer.utils.PlayerUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 打印机客户端玩家Tick抽象处理器
 */
public abstract class ClientPlayerTickHandler extends ConfigUtils {
    // 交互盒引用：存储迭代范围，null表示不使用迭代功能
    @Getter
    @Nullable
    public final AtomicReference<PrinterBox> boxRef;

    @Getter
    private final String id;

    @Getter
    @Nullable
    private final PrintModeType printMode;

    @Getter
    @Nullable
    private final ConfigBoolean enableConfig;

    @Getter
    @Nullable
    private final ConfigOptionList selectionType;

    // 跳过迭代标志
    private final AtomicReference<Boolean> skipIteration = new AtomicReference<>(false);

    // 迭代状态缓存（性能优化关键）
    private Iterator<BlockPos> cachedIterator = null;
    /**
     * 构建 cachedIterator 时所用的盒子。盒边界变化（updateBox 重建）时必须重建迭代器，
     * 否则迭代器会一直按旧盒范围扫，新盒内新进入范围/已掉出范围的格位都拿不到。
     */
    @Nullable
    private PrinterBox cachedIteratorBox = null;
    // 方案二：记录当前正在扫描的Y层，时间预算仅在层边界截断（保证整层Y扫完）
    private int lastSweptY = Integer.MIN_VALUE;
    private int expandRange = -1;

    // 方案六：空闲退避。完整扫完一轮且零待处理格位时按 1→2→4→…→MAX 递增扫描间隔；
    // 任何失效信号（缓存修订号变化 / 盒子重建）立即恢复逐 tick 扫描
    private static final int MAX_IDLE_BACKOFF_TICKS = 10;
    // 盒子重建阈值：玩家偏离盒子中心 0.4 格即重建（固定值，不依赖工作范围）
    private static final double REBUILD_MOVE_DISTANCE = 0.4D;
    // 玩家本 tick 是否在移动（眼位与上一 tick 不同）：移动中禁止进入空闲退避
    private boolean playerMovedThisTick;
    private int idleBackoffTicks = 1;
    private long nextScanAllowedAt = -1L;
    private long lastSeenCacheRevision = -1L;

    // 命名冷却的类型字符串缓存（避免每次 id + "_" + name 分配）
    private final Map<String, String> cooldownTypeCache = new HashMap<>();

    protected Minecraft mc;
    protected ClientLevel level;
    protected LocalPlayer player;
    protected ClientPacketListener connection;
    protected MultiPlayerGameMode gameMode;
    protected GameType gameType;
    @Nullable
    protected HitResult hitResult;
    @Nullable
    protected BlockHitResult blockHitResult;
    @Nullable
    private PrinterBox lastBox;
    @Nullable
    private BlockPos lastPos;

    // 运动感知：上一观测的玩家方块位置，用于推算主导移动轴
    @Nullable
    private BlockPos prevPlayerBlockPos = null;

    /** 最近一次 executeIteration 是否消耗放置额度：失败/暂缓尝试不消耗（打印处理器覆写标记） */
    private boolean lastExecuteConsumedQuota = true;

    private long lastTickTime = -1L;

    // ===== 调试输出（Configs.Core.DEBUG_OUTPUT）=====
    // 每 DEBUG_SUMMARY_INTERVAL 个 handler tick 输出一次扫描/执行统计汇总
    private static final int DEBUG_SUMMARY_INTERVAL = 20;
    private int debugSummaryTicks;
    private long debugScanCount;
    private long debugWorkCount;
    private long debugExecCount;

    protected ClientPlayerTickHandler(String id, @Nullable PrintModeType printMode, @Nullable ConfigBoolean enableConfig, @Nullable ConfigOptionList selectionType, boolean useBox) {
        this.id = id;
        this.printMode = printMode;
        this.enableConfig = enableConfig;
        this.selectionType = selectionType;
        this.boxRef = useBox ? new AtomicReference<>() : null;
        updateVariables();
    }

    protected void updateVariables() {
        mc = Minecraft.getInstance();
        level = mc.level;
        player = mc.player;
        connection = mc.getConnection();
        gameMode = mc.gameMode;
        gameType = gameMode == null ? null : gameMode.getPlayerMode();
        hitResult = mc.hitResult;
        blockHitResult = (hitResult != null && hitResult.getType() == HitResult.Type.BLOCK)
                ? (BlockHitResult) hitResult : null;
    }

    /**
     * 核心Tick方法：间隔控制、迭代范围更新和方块迭代
     */
    public void tick() {
        // 执行间隔控制
        int tickInterval = getTickInterval();
        if (tickInterval > 0) {
            long currentTickTime = ClientPlayerTickManager.getCurrentHandlerTime();
            if (lastTickTime != -1L && currentTickTime - lastTickTime < tickInterval) {
                return;
            }
            lastTickTime = currentTickTime;
        }

        // 基础检查
        if (!isPrinterEnable()) {
            lastPos = null;
            return;
        }

        if (!isConfigAllowed()) {
            lastPos = null;
            return;
        }

        // 调试输出：按固定间隔输出一次统计汇总
        if (Configs.Core.DEBUG_OUTPUT.getBooleanValue() && ++debugSummaryTicks >= DEBUG_SUMMARY_INTERVAL) {
            debugSummaryTicks = 0;
            logDebugSummary();
        }

        // 二档脱困进行中（乐魂正被有意开进"原理图预留空间"逃出结构内部腔体）：
        // 暂停放置/破坏，避免对着正在逃离的乐魂堆方块
        if (me.aleksilassila.litematica.printer.go.GhastFlyer.isEscapingTier2()) {
            lastPos = null;
            return;
        }

        updateVariables();
        if (mc == null || level == null || player == null || connection == null || gameMode == null || gameType == null) {
            lastPos = null;
            return;
        }

        updateBox();

        // 方案六：空闲退避门槛（盒子重建已在 updateBox 内重置退避）
        if (idleBackoffEnabled() && shouldSkipForIdleBackoff()) {
            return;
        }

        // 例如填充和拍流体等需要额外方块的模式，需要提前处理好转换
        preprocess();

        // 执行方块迭代
        if (!iterateBlocks()) {
            lastPos = null;
        }
    }

    /**
     * 更新交互盒：根据玩家位置和配置动态调整迭代范围
     */
    private void updateBox() {
        if (boxRef == null) return;

        //#if MC >= 260300
        //$$ BlockPos eyePos = new BlockPos((int) Math.round(player.getX()), (int) Math.round(player.getEyeY()), (int) Math.round(player.getZ()));
        //#else
        BlockPos eyePos = new BlockPos(new Vec3i((int) Math.round(player.getX()), (int) Math.round(player.getEyeY()), (int) Math.round(player.getZ())));
        //#endif
        PrinterBox box = boxRef.get();

        int currentRange = Configs.Core.CHECK_PLAYER_INTERACTION_RANGE.getBooleanValue()
                ? (int) PlayerUtils.getInteractionRange(5)
                : getWorkRange();

        // 运动感知：按玩家移动主导轴优先扫描新进入的层，减少高速移动漏扫
        // 该配置仅作用于并行破坏（MINE）模式，不影响放置等其他模式
        boolean fastDirectionalPrint = Configs.Place.PRINT_FAST_DIRECTIONAL_PLACEMENT.getBooleanValue()
                && getPrintMode() == PrintModeType.PRINTER;
        boolean adaptive = (Configs.Core.MOVE_ADAPTIVE_ITERATION.getBooleanValue()
                && getPrintMode() == PrintModeType.MINE) || fastDirectionalPrint;
        if (fastDirectionalPrint && player.getDeltaMovement().length() * 20.0D < 14.0D) {
            adaptive = false;
        }
        int dominantAxis = -1;
        int dominantSign = 1;
        if (adaptive && this.prevPlayerBlockPos != null) {
            int dx = eyePos.getX() - this.prevPlayerBlockPos.getX();
            int dy = eyePos.getY() - this.prevPlayerBlockPos.getY();
            int dz = eyePos.getZ() - this.prevPlayerBlockPos.getZ();
            int adx = Math.abs(dx);
            int ady = Math.abs(dy);
            int adz = Math.abs(dz);
            if (adx >= ady && adx >= adz) {
                dominantAxis = 0;
                dominantSign = dx >= 0 ? 1 : -1;
            } else if (ady >= adz) {
                dominantAxis = 1;
                dominantSign = dy >= 0 ? 1 : -1;
            } else {
                dominantAxis = 2;
                dominantSign = dz >= 0 ? 1 : -1;
            }
            if (adx == 0 && ady == 0 && adz == 0) {
                dominantAxis = -1;
            }
        }
        if (fastDirectionalPrint && adaptive && dominantAxis < 0) {
            double dxMotion = player.getDeltaMovement().x;
            double dyMotion = player.getDeltaMovement().y;
            double dzMotion = player.getDeltaMovement().z;
            double axMotion = Math.abs(dxMotion);
            double ayMotion = Math.abs(dyMotion);
            double azMotion = Math.abs(dzMotion);
            if (axMotion >= ayMotion && axMotion >= azMotion) {
                dominantAxis = 0;
                dominantSign = dxMotion >= 0.0D ? 1 : -1;
            } else if (ayMotion >= azMotion) {
                dominantAxis = 1;
                dominantSign = dyMotion >= 0.0D ? 1 : -1;
            } else {
                dominantAxis = 2;
                dominantSign = dzMotion >= 0.0D ? 1 : -1;
            }
        }
        // 玩家是否正在移动（本 tick 眼位与上一 tick 不同）
        this.playerMovedThisTick = this.prevPlayerBlockPos != null && !this.prevPlayerBlockPos.equals(eyePos);
        this.prevPlayerBlockPos = eyePos;

        // 检查是否需要重建交互盒
        boolean needRebuild = box == null
                || !box.equals(lastBox)
                || lastPos == null
                || expandRange != currentRange
                || !lastPos.closerThan(eyePos, REBUILD_MOVE_DISTANCE);
        if (adaptive && dominantAxis >= 0 && lastPos != null) {
            // 主导轴移动超过半个范围时也提前重建，让盒子跟上运动方向
            int moved = dominantAxis == 0 ? eyePos.getX() - lastPos.getX()
                    : dominantAxis == 1 ? eyePos.getY() - lastPos.getY()
                    : eyePos.getZ() - lastPos.getZ();
            if (Math.abs(moved) > currentRange * 0.5) {
                needRebuild = true;
            }
        }

        if (needRebuild) {
            lastPos = eyePos;
            expandRange = currentRange;

            if (adaptive && dominantAxis >= 0 && Configs.Core.MOTION_AHEAD.getIntegerValue() > 0) {
                box = buildMotionBox(eyePos, expandRange, dominantAxis, dominantSign, Configs.Core.MOTION_AHEAD.getIntegerValue());
            } else {
                box = new PrinterBox(eyePos).expand(expandRange, expandRange, expandRange);
            }
            lastBox = box;
            boxRef.set(box);

            box.iterationMode = (IterationOrderType) Configs.Core.ITERATION_ORDER.getOptionListValue();
            // 先全部按用户反转配置设置，再覆盖主导轴
            box.xIncrement = !Configs.Core.X_REVERSE.getBooleanValue();
            box.yIncrement = !Configs.Core.Y_REVERSE.getBooleanValue();
            box.zIncrement = !Configs.Core.Z_REVERSE.getBooleanValue();
            if (adaptive && dominantAxis >= 0) {
                // 把移动主导轴放到最外层，优先扫描运动前方的新层
                IterationOrderType.Axis primary = dominantAxis == 0 ? IterationOrderType.Axis.X
                        : dominantAxis == 1 ? IterationOrderType.Axis.Y : IterationOrderType.Axis.Z;
                box.iterationMode = IterationOrderType.primaryFirst(box.iterationMode, primary);
                // 主导轴从运动方向一侧开始扫（运动前方即 buildMotionBox 延伸的"前方新层"），
                // 其余两轴沿用用户反转配置。
                boolean fromFront = !(dominantSign > 0);
                if (dominantAxis == 0) {
                    box.xIncrement = fromFront;
                } else if (dominantAxis == 1) {
                    box.yIncrement = fromFront;
                } else {
                    box.zIncrement = fromFront;
                }
            }

            // 这里刻意不丢弃正在进行的遍历（不置 cachedIterator = null）：
            // 玩家每跨 1 格就会重建盒子，若每次重建都从头重扫，受「工作时长预算」截断的长遍历
            // 会永远只扫到顺序表前段，后半段方块（含待挖方块）永远轮不到，
            // 表现为"玩家一移动就完全不挖"。让当前遍历跑完再换盒子即可：
            // 新盒子在下一次创建迭代器时生效，仍按「运动前方优先」的顺序起扫。
            // 新盒子可能覆盖未扫过的区域，立即恢复逐 tick 扫描
            idleBackoffTicks = 1;
            nextScanAllowedAt = -1L;
        }
    }

    /**
     * 构建带运动方向预扫的交互盒：主导轴沿运动方向多延伸 ahead 格
     */
    private PrinterBox buildMotionBox(BlockPos eye, int range, int dominantAxis, int sign, int ahead) {
        int xe = eye.getX();
        int ye = eye.getY();
        int ze = eye.getZ();
        int minX = xe - range;
        int maxX = xe + range;
        int minY = ye - range;
        int maxY = ye + range;
        int minZ = ze - range;
        int maxZ = ze + range;
        if (dominantAxis == 0) {
            if (sign > 0) maxX += ahead; else minX -= ahead;
        } else if (dominantAxis == 1) {
            if (sign > 0) maxY += ahead; else minY -= ahead;
        } else {
            if (sign > 0) maxZ += ahead; else minZ -= ahead;
        }
        return new PrinterBox(minX, minY, minZ, maxX, maxY, maxZ);
    }

    /**
     * 整盒遍历保底间隔（gt）：快速重试/同种方块优先连续吃满"每刻放置方块数"额度时，
     * 整盒遍历会被整 tick 跳过（迭代器保留、推进不了）。而掉出待办清单（判定缓存被清扫）
     * 的格位只能靠整盒遍历重新入册，被无限饿死就会"那个位置长时间不打印"。
     * 因此最多饿这么久，超时就本 tick 把额度全让给整盒遍历。
     */
    private static final int TRAVERSAL_STARVE_LIMIT_TICKS = 10;

    /** 连续因快速路径吃满额度而跳过整盒遍历的 tick 数（整盒遍历能跑即清零） */
    private int traversalStarveTicks = 0;

    /**
     * 执行方块迭代
     * @return 是否被中断
     */
    private boolean iterateBlocks() {
        if (boxRef == null || !canExecute()) return false;
    
        PrinterBox box = boxRef.get();
        if (box == null || !canIterate()) return false;

        Iterable<BlockPos> customPositions = getCustomIterationPositions(box);
        Iterator<BlockPos> activeIterator;
        if (customPositions != null) {
            activeIterator = customPositions.iterator();
        } else {
            if (cachedIterator == null || cachedIteratorBox == null || !cachedIteratorBox.equals(box)) {
                cachedIterator = box.iterator();
                cachedIteratorBox = box;
                // 新盒：重置Y层切片追踪
                lastSweptY = Integer.MIN_VALUE;
            }
            activeIterator = cachedIterator;
        }
    
        int maxExecs = getMaxExecutions();
        int timeLimit = getIterationTimeLimit();

        boolean debugMode = Configs.Core.DEBUG_OUTPUT.getBooleanValue();
        boolean needRangeCheck = needsRangeCheck();
        boolean isSchematic = isSchematicHandler();
    
        long startTime = timeLimit > 0 ? System.nanoTime() : 0;
        long timeLimitNanos = timeLimit * 1_000_000L;
        int checkInterval = 10;
        int iterCount = 0;
    
        skipIteration.set(false);

        int execCount = 0;
        int workCandidates = 0;

        // 整盒遍历保底：快速路径（失败重试/同种方块优先）连续把额度吃满时，下面会把整盒遍历
        // 整 tick 跳过，迭代器长期推进不了 → 掉出待办清单（判定缓存被清扫）的格位再也回不来。
        // 饿够 TRAVERSAL_STARVE_LIMIT_TICKS 刻就本 tick 把额度全让给整盒遍历。
        boolean yieldToTraversal = maxExecs > 0 && traversalStarveTicks >= TRAVERSAL_STARVE_LIMIT_TICKS;

        if (!yieldToTraversal) {
            // 快速重试路径：放置失败表中的到期方块优先比较放置（消耗本轮执行额度）
            execCount = processFastRetry(maxExecs, skipIteration);
            if (skipIteration.get()) {
                stopIteration(true);
                return true;
            }
            // 快速重试/定向扫描也算待办工作，避免随后误判"空轮"进入空闲退避
            workCandidates = execCount;

            // 优先同种定向扫描：按活跃物品的待办清单直取格位（消耗剩余执行额度）
            if (maxExecs <= 0 || execCount < maxExecs) {
                int targeted = processTargetedScan(maxExecs <= 0 ? -1 : maxExecs - execCount, skipIteration);
                if (targeted > 0) {
                    execCount += targeted;
                    workCandidates += targeted;
                }
                if (skipIteration.get()) {
                    stopIteration(true);
                    return true;
                }
            }

            // 额度已被快速路径用满：本 tick 跳过整盒遍历（迭代器保留，下 tick 续扫）
            if (maxExecs > 0 && execCount >= maxExecs) {
                traversalStarveTicks++;
                stopIteration(true);
                return true;
            }
        }

        // 本 tick 整盒遍历能跑，清零饿死计数
        traversalStarveTicks = 0;
        while (activeIterator.hasNext()) {
            if (skipIteration.get() || ActionManager.INSTANCE.needWaitModifyLook) {
                stopIteration(true);
                return true;
            }

            BlockPos pos = activeIterator.next();
            if (pos == null) continue;

            // 方案二（分层续扫）：仅在进入新的一层Y时检查时间预算，
            // 保证一整层Y（Y平面）被扫完才可能截断，避免高速移动时中间层被半截丢弃。
            if (timeLimit > 0 && pos.getY() != lastSweptY && lastSweptY != Integer.MIN_VALUE
                    && System.nanoTime() - startTime >= timeLimitNanos) {
                stopIteration(true);
                return true;
            }
            lastSweptY = pos.getY();

            // 兜底：防止单层过大导致预算无限拖长（仅截断同一层，不影响Y层完整性）
            if (timeLimit > 0 && ++iterCount % checkInterval == 0
                    && System.nanoTime() - startTime >= timeLimitNanos) {
                stopIteration(true);
                return true;
            }

            if (!PlayerUtils.canInteracted(pos)) continue;
            if (debugMode) debugScanCount++;
    
            if (needRangeCheck) {
                if (isSchematic ? !LitematicaUtils.isSchematicBlock(pos)
                        : !isWithinSelectionRange(pos)) {
                    continue;
                }

                if (!isAllowedBySelectionType(pos)) {
                    continue;
                }
            }

            // 模式级扫描过滤（如打印的扫描白名单）：命中即跳过，不进入判定缓存/冷却/上下文构建
            if (shouldSkipFromScan(pos)) {
                if (debugMode && debugNeedsWork(pos)) logDebugSkip(pos, "扫描白名单");
                continue;
            }
    
            // 方案一：判定缓存命中 CORRECT 的格位直接跳过整条昂贵链路（冷却/上下文/指南构建）
            if (isVerifiedNoWork(pos)) {
                if (debugMode && debugNeedsWork(pos)) logDebugSkip(pos, "判定缓存=正确");
                continue;
            }
            workCandidates++;
            if (debugMode) debugWorkCount++;

            boolean onCooldown = isOnCooldown(pos);
            if (!onCooldown && canProcessPos(pos)) {
                // 默认本次尝试消耗额度；打印处理器按实际放置结果覆写
                lastExecuteConsumedQuota = true;
                executeIteration(pos, skipIteration);
                if (debugMode) {
                    debugExecCount++;
                    logDebugOutput(pos);
                }

                // 失败/暂缓尝试不消耗放置额度，本 gt 可继续跳过并寻找可打印方块
                if (skipIteration.get() || (maxExecs > 0 && lastExecuteConsumedQuota && ++execCount >= maxExecs)) {
                    stopIteration(true);
                    return true;
                }
            } else if (debugMode && debugNeedsWork(pos)) {
                logDebugSkip(pos, onCooldown
                        ? "冷却中(剩余" + getCooldownRemaining(pos) + "gt)"
                        : "canProcessPos:" + (debugRejectReason() == null ? "未说明" : debugRejectReason()));
            }
        }

        if (customPositions == null) {
            cachedIterator = null;
            cachedIteratorBox = null;
        }
        stopIteration(false);

        // 方案六：完整一轮结束——零待处理则指数退避，有工作则恢复逐 tick；
        // 玩家移动中禁止进入空闲，保持逐 tick 扫描
        if (idleBackoffEnabled()) {
            if (playerMovedThisTick) {
                idleBackoffTicks = 1;
                nextScanAllowedAt = -1L;
            } else {
                idleBackoffTicks = workCandidates == 0
                        ? Math.min(idleBackoffTicks * 2, MAX_IDLE_BACKOFF_TICKS)
                        : 1;
                nextScanAllowedAt = ClientPlayerTickManager.getCurrentHandlerTime() + idleBackoffTicks;
            }
        }
        return false;
    }

    protected void stopIteration(boolean interrupt) {
        // 如果被打断，保留迭代器状态以便下次继续
        // 如果完成迭代，cachedIterator 会在 iterateBlocks 中被置 null
    }

    protected boolean isSchematicHandler() {
        return false;
    }

    /**
     * 方案一：判定缓存是否已确认该格位无需处理（CORRECT）。
     * 默认不启用；打印处理器覆写后 consult {@code SchematicStateCache}。
     */
    protected boolean isVerifiedNoWork(BlockPos pos) {
        return false;
    }

    /**
     * 模式级扫描过滤钩子（如打印的扫描白名单）：命中返回 true 时该格位在扫描早期被直接跳过，
     * 不进入判定缓存/冷却/上下文构建，扫描时长预算留给目标方块。默认不过滤。
     */
    protected boolean shouldSkipFromScan(BlockPos pos) {
        return false;
    }

    /**
     * 方案六：是否启用空闲退避（完整空轮后拉长扫描间隔，失效信号立即恢复）。
     */
    protected boolean idleBackoffEnabled() {
        return false;
    }

    /**
     * 快速重试路径：在盒子遍历前处理"放置失败重试表"等优先位置。
     *
     * @return 本轮已消耗的执行额度（计入每 tick 执行上限）
     */
    protected int processFastRetry(int maxExecs, AtomicReference<Boolean> skipIteration) {
        return 0;
    }

    /**
     * 是否存在需要立即处理的重试项（存在时不应进入空闲退避跳过）。
     */
    protected boolean hasUrgentRetries() {
        return false;
    }

    /**
     * 定向扫描：按"活跃物品待办清单"直取格位（优先同种方块），
     * 免去整盒遍历中"路过"寻找同种方块的成本。
     *
     * @param remainingExecs 本轮剩余执行额度（-1 表示不限）
     * @return 实际执行次数（消耗额度）；额度耗尽时外层跳过本 tick 整盒遍历
     */
    protected int processTargetedScan(int remainingExecs, AtomicReference<Boolean> skipIteration) {
        return 0;
    }

    private boolean shouldSkipForIdleBackoff() {
        // 存在待快速重试的失败方块，或玩家正在移动：不进入空闲跳过
        if (hasUrgentRetries() || playerMovedThisTick) {
            return false;
        }
        long revision = SchematicStateCache.INSTANCE.getRevision();
        if (revision != lastSeenCacheRevision) {
            // 有任何失效信号（世界方块变化/原理图变化/换维度）→ 立即恢复逐 tick 扫描
            lastSeenCacheRevision = revision;
            idleBackoffTicks = 1;
            nextScanAllowedAt = -1L;
            return false;
        }
        return nextScanAllowedAt > ClientPlayerTickManager.getCurrentHandlerTime();
    }

    // ===== 调试逐格日志限流（缝合改动）=====
    // GUI handler 实测对大量空气格逐格输出 2.6 万行/秒（74MB 日志的主体），
    // 磁盘 IO 挤占 tick。改为每秒每 handler 最多 20 条，超限折叠为一条省略计数。
    private long debugLogWindowStart;
    private int debugLogBudget = DEBUG_LOG_PER_SECOND;
    private long debugLogSuppressed;
    private static final int DEBUG_LOG_PER_SECOND = 20;

    /** 调试逐格日志限流：返回 true 表示允许输出；窗口切换时输出折叠计数 */
    private boolean debugLogAllowed() {
        long now = System.currentTimeMillis();
        if (now - debugLogWindowStart >= 1000) {
            if (debugLogSuppressed > 0) {
                Reference.LOGGER.info("[调试输出] {} …过去1秒折叠省略 {} 条逐格日志", id, debugLogSuppressed);
                debugLogSuppressed = 0;
            }
            debugLogWindowStart = now;
            debugLogBudget = DEBUG_LOG_PER_SECOND;
        }
        if (debugLogBudget <= 0) {
            debugLogSuppressed++;
            return false;
        }
        debugLogBudget--;
        return true;
    }

    /**
     * 调试输出：每次实际尝试处理的方块写入一行（在 executeIteration 之后调用，故能带上处理结果）。
     * 字段：处理类型 / 位置 / 判定档位 / 当前与投影方块 / 动作类型 / 处理结果 / 是否消耗放置额度。
     */
    private void logDebugOutput(BlockPos pos) {
        if (!debugLogAllowed()) {
            return;
        }
        BlockState current = level.getBlockState(pos);
        BlockState required = LitematicaUtils.getSchematicBlockState(pos);
        String verdict;
        if (required == null) {
            verdict = "无";
        } else {
            verdict = switch (BlockPrintState.get(required, current)) {
                case MISSING_BLOCK -> "缺失";
                case ERROR_BLOCK -> "类型错";
                case ERROR_BLOCK_STATE -> "状态错";
                case CORRECT -> "正确";
            };
        }
        String actionDesc = debugActionDescription();
        String result = debugResultDescription();
        Reference.LOGGER.info("[调试输出] {} 位置={} 判定={} 当前={} 投影={} 动作={} 结果={} 额度={}",
                id, pos.toShortString(), verdict,
                current.getBlock().getName().getString(),
                required == null ? "无" : required.getBlock().getName().getString(),
                actionDesc == null ? "-" : actionDesc,
                result == null ? "-" : result,
                lastExecuteConsumedQuota ? "消耗" : "不消耗");
    }

    /**
     * 调试输出：按固定间隔汇总本 handler 的扫描/执行统计（避免逐格日志刷屏时看不出整体状态）。
     */
    private void logDebugSummary() {
        if (debugScanCount == 0 && debugWorkCount == 0 && debugExecCount == 0) return;
        long cooldownSkip = Math.max(0, debugWorkCount - debugExecCount);
        Reference.LOGGER.info("[调试输出] {} 汇总 扫描={} 待办={} 执行={} 冷却跳过={} 退避档位={}",
                id, debugScanCount, debugWorkCount, debugExecCount, cooldownSkip, idleBackoffTicks);
        debugScanCount = 0;
        debugWorkCount = 0;
        debugExecCount = 0;
    }

    /**
     * 调试输出：该格位是否"确实需要工作"（投影要求非空气方块，且与世界状态不一致）。
     * 只对这类格位输出"被扫描阶段拒绝"的日志，避免把海量本来就正确的格位也刷进日志。
     */
    private boolean debugNeedsWork(BlockPos pos) {
        if (!isSchematicHandler() || level == null) return false;
        BlockState required = LitematicaUtils.getSchematicBlockState(pos);
        if (required == null || required.isAir()) return false;
        return !BlockStateUtils.statesEqualIgnoreProperties(level.getBlockState(pos), required);
    }

    /** 调试输出：记录扫描阶段被拒的格位及原因（不消耗执行额度、不设冷却） */
    private void logDebugSkip(BlockPos pos, String reason) {
        if (!debugLogAllowed()) {
            return;
        }
        BlockState current = level.getBlockState(pos);
        BlockState required = LitematicaUtils.getSchematicBlockState(pos);
        Reference.LOGGER.info("[调试输出] {} 位置={} 被拒={} 当前={} 投影={}",
                id, pos.toShortString(), reason,
                current.getBlock().getName().getString(),
                required == null ? "无" : required.getBlock().getName().getString());
    }

    /** 调试输出：当前冷却剩余 tick（无冷却返回 0） */
    private int getCooldownRemaining(BlockPos pos) {
        if (level == null || pos == null) return 0;
        return BlockPosCooldownManager.INSTANCE.getRemainingCooldown(level, id, pos);
    }

    /** 供调试输出：子类返回最近一次 canProcessPos 拒绝的原因；默认不提供。 */
    @Nullable
    protected String debugRejectReason() {
        return null;
    }

    /**
     * 供调试输出：子类返回最近一次处理结果的简短描述（如 "已放置" / "失败(缺料)"）；默认不提供。
     */
    @Nullable
    protected String debugResultDescription() {
        return null;
    }

    /**
     * 供调试输出：子类返回最近一次动作类型（如 "放置" / "右键切换"）；默认不提供。
     */
    @Nullable
    protected String debugActionDescription() {
        return null;
    }

    /**
     * 配置层面的执行权限校验
     */
    protected boolean isConfigAllowed() {
        if (!ConfigUtils.isPrinterEnable()) return false;

        if (printMode != null && enableConfig != null) {
            WorkingModeType mode = (WorkingModeType) Configs.Core.WORK_MODE.getOptionListValue();
            return switch (mode) {
                case SINGLE -> Configs.Core.WORK_MODE_TYPE.getOptionListValue().equals(printMode);
                case MULTI -> enableConfig.getBooleanValue();
            };
        }

        return enableConfig == null || enableConfig.getBooleanValue();
    }

    protected int getTickInterval() {
        return -1;
    }

    protected int getMaxExecutions() {
        return -1;
    }

    /**
     * 获取工作时长预算（毫秒），0表示禁用
     */
    protected int getIterationTimeLimit() {
        return Configs.Core.ITERATION_TIME_LIMIT.getIntegerValue();
    }

    protected void preprocess() {
    }

    protected boolean canExecute() {
        return true;
    }

    protected boolean canIterate() {
        return true;
    }

    public boolean canProcessPos(BlockPos pos) {
        return true;
    }

    /**
     * 子类在 executeIteration 内标记本次尝试是否实际产生了放置动作。
     * 放置额度只统计成功放置，失败/暂缓尝试不消耗额度，
     * 使同一 gt 内可连续跳过多个缺料/暂缓方块直到找到可打印的。
     */
    protected void setExecuteConsumedQuota(boolean consumed) {
        this.lastExecuteConsumedQuota = consumed;
    }

    /**
     * 单次方块迭代的核心执行方法，子类重写实现具体逻辑
     */
    protected void executeIteration(BlockPos pos, AtomicReference<Boolean> skipIteration) {
    }

    /**
     * 判断方块是否处于冷却中
     */
    public boolean isOnCooldown(@Nullable BlockPos pos) {
        if (level == null || pos == null) return true;
        return BlockPosCooldownManager.INSTANCE.isOnCooldown(level, id, pos);
    }

    public boolean isOnCooldown(String name, @Nullable BlockPos pos) {
        if (level == null || pos == null) return true;
        return BlockPosCooldownManager.INSTANCE.isOnCooldown(level, cachedCooldownType(name), pos);
    }

    /**
     * 设置方块冷却时间
     */
    public void setCooldown(@Nullable BlockPos pos, int ticks) {
        if (level == null || pos == null || ticks < 1) return;
        BlockPosCooldownManager.INSTANCE.setCooldown(level, id, pos, ticks);
    }

    public void setCooldown(String name, @Nullable BlockPos pos, int ticks) {
        if (level == null || pos == null || ticks < 1) return;
        BlockPosCooldownManager.INSTANCE.setCooldown(level, cachedCooldownType(name), pos, ticks);
    }

    /**
     * 设置方块冷却时间（不延长语义，缝合改动）：仅当新冷却比现存更短时生效。
     * 用于拒绝路径，防止覆盖更短的快速重试冷却。
     */
    public void setCooldownIfShorter(@Nullable BlockPos pos, int ticks) {
        if (level == null || pos == null || ticks < 1) return;
        BlockPosCooldownManager.INSTANCE.setCooldownIfShorter(level, id, pos, ticks);
    }

    /** 命名冷却类型字符串缓存：避免热路径上反复 id + "_" + name 拼接分配 */
    private String cachedCooldownType(String name) {
        return cooldownTypeCache.computeIfAbsent(name, n -> id + "_" + n);
    }


    protected Direction[] getPlayerOrderedByNearest() {
        return Direction.orderedByNearest(player);
    }

    protected Direction getPlayerPlacementDirection() {
        return Direction.orderedByNearest(player)[0].getOpposite();
    }

    protected boolean needsRangeCheck() {
        return true;
    }

    /**
     * 非原理图模式的选区范围判定钩子：默认仅选区内生效，
     * 子类可覆写扩展（如排流体开启「选区接触方块计入范围」后允许选区外相邻方块）
     */
    @Nullable
    protected Iterable<BlockPos> getCustomIterationPositions(PrinterBox box) {
        return null;
    }

    protected boolean isAllowedBySelectionType(BlockPos pos) {
        return selectionType == null || PlayerUtils.isPositionInSelectionRange(player, pos, selectionType);
    }

    protected boolean isWithinSelectionRange(BlockPos pos) {
        return LitematicaUtils.isWithinSelection1ModeRange(pos);
    }
}