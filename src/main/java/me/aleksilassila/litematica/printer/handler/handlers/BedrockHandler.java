package me.aleksilassila.litematica.printer.handler.handlers;

import me.aleksilassila.litematica.printer.I18n;
import me.aleksilassila.litematica.printer.InitHandler;
import me.aleksilassila.litematica.printer.bedrock.ExternalMiner;
import me.aleksilassila.litematica.printer.bedrock.EngineConfig;
import me.aleksilassila.litematica.printer.bedrock.task.TaskManager;
import me.aleksilassila.litematica.printer.config.Configs;
import me.aleksilassila.litematica.printer.enums.PrintModeType;
import me.aleksilassila.litematica.printer.handler.ClientPlayerTickHandler;
import me.aleksilassila.litematica.printer.printer.BlockPosCooldownManager;
import me.aleksilassila.litematica.printer.utils.LitematicaUtils;
import me.aleksilassila.litematica.printer.utils.MessageUtils;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.Map;

import java.util.concurrent.atomic.AtomicReference;

/**
 * 破基岩处理器：驱动内置破基岩引擎（bedrock.task 包，缝合自 bunnyi116/fabric-bedrock-miner）。
 * 坐标来源 = 选区 ∪ 投影涉及的位置；入队后短暂冷却以避免重复提交
 * （防重复喂入由 addBlockTask 去重承担，不再靠长冷却），名单预筛。
 */
public class BedrockHandler extends ClientPlayerTickHandler {
    /** 入队冷却（gt）：原为 400gt——冷却期内喂队完全静默，引擎队列排空即全停
     * （实测 29 秒引擎时间约 15-18 秒任务行为零，玩家体感即"卡死"） */
    private static final int QUEUE_COOLDOWN_TICKS = 20;
    private static final int EXTERNAL_QUEUE_LIMIT = 8;
    private static final int EXTERNAL_TASK_TIMEOUT = 120;
    private final Map<BlockPos, Submission> submitted = new HashMap<>();
    private long completed;
    private long sessionStart = Long.MIN_VALUE;
    private boolean externalWarningShown;

    private record Submission(Block block, long expiresAt) {
    }

    public record Progress(long completed, long total, long elapsedTicks) {
    }

    public Progress getProgress(long tick) {
        long elapsed = sessionStart == Long.MIN_VALUE ? 0 : Math.max(0, tick - sessionStart);
        return new Progress(this.completed, this.completed + this.submitted.size(), elapsed);
    }

    public void resetSession() {
        this.submitted.clear();
        this.completed = 0;
        this.sessionStart = Long.MIN_VALUE;
        this.lastStarveCleanupMs = 0;
        this.starvedNotified = false;
        this.externalWarningShown = false;
    }

    public BedrockHandler() {
        super("bedrock", PrintModeType.BEDROCK, Configs.Hotkeys.BEDROCK, null, true);
        // 任务放弃（目标未破）→ 先清掉可能存在的长拒绝冷却，再挂 20gt 快速重试冷却
        //（原为完整 400gt：失败位置要空等 20 秒才重喂，实测表现为"卡住不肯破，重启打印机才恢复"；
        //  先清后挂：拒绝路径的 100gt 冷却晚于钩子写入时会把短冷却覆盖掉）
        TaskManager.onTaskGiveUp = pos -> {
            submitted.remove(pos);
            ClientLevel engineLevel = me.aleksilassila.litematica.printer.bedrock.BedrockEngine.level;
            if (engineLevel != null) {
                BlockPosCooldownManager.INSTANCE.removeCooldown(engineLevel, "bedrock", pos);
                BlockPosCooldownManager.INSTANCE.setCooldown(engineLevel, "bedrock", pos, GIVE_UP_RETRY_COOLDOWN_TICKS);
            }
        };
        // 任务完成（目标已破）→ 解除该位及其相邻格的喂队冷却（缝合改动，事件驱动解锁）：
        // 方案的活塞/火把落点在相邻格，内部格在边缘格破掉前必然"初始化即死"（无方案可找，
        // 实测 5 次 null→FAIL、单格等 28 秒）。边缘格破掉的下一拍立即解锁依赖它的邻位重喂，
        // 消除盲重试空转，不引入任何固定等待。
        TaskManager.onTaskComplete = pos -> {
            if (submitted.remove(pos) != null) {
                completed++;
            }
            ClientLevel engineLevel = me.aleksilassila.litematica.printer.bedrock.BedrockEngine.level;
            if (engineLevel != null) {
                BlockPosCooldownManager.INSTANCE.removeCooldown(engineLevel, "bedrock", pos);
                for (Direction d : Direction.values()) {
                    BlockPosCooldownManager.INSTANCE.removeCooldown(engineLevel, "bedrock", pos.relative(d));
                }
            }
        };
    }

    @Override
    protected boolean canExecute() {
        if (!gameType.isSurvival()) {
            if (sessionStart != Long.MIN_VALUE) {
                InitHandler.stopBedrockEngine();
            }
            MessageUtils.setOverlayMessage(I18n.BEDROCK_CREATIVE_MODE.getName());
            return false;
        }
        if (sessionStart == Long.MIN_VALUE) {
            sessionStart = level.getGameTime();
        }
        if (Configs.Bedrock.BEDROCK_EXTERNAL_MINER.getBooleanValue()) {
            InitHandler.stopBundledBedrockEngine();
            if (!ExternalMiner.start()) {
                if (!externalWarningShown) {
                    externalWarningShown = true;
                    MessageUtils.addMessage(MessageUtils.translatable("litematica_printer.bedrock.external_unavailable"));
                }
                return false;
            }
            externalWarningShown = false;
            return true;
        }
        TaskManager engine = TaskManager.getInstance();
        if (!engine.isRunning()) {
            engine.setRunning(true, false);   // 静默启动（模式启停提示由打印机开关自己负责）
        }
        // 限制引擎的"手动点击"入口（空手右键开关、点击加任务），避免与打印机链路互相干扰
        if (engine.isBedrockMinerFeatureEnable()) {
            engine.setBedrockMinerFeatureEnable(false);
        }
        return true;
    }

    @Override
    protected int getTickInterval() {
        return Configs.Bedrock.BEDROCK_INTERVAL.getIntegerValue();
    }

    @Override
    protected int getMaxExecutions() {
        return Configs.Bedrock.BEDROCK_BLOCKS_PER_TICK.getIntegerValue();
    }

    @Override
    protected void preprocess() {
        long now = level.getGameTime();
        var iterator = submitted.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            Submission request = entry.getValue();
            if (!me.aleksilassila.litematica.printer.utils.BlockStateUtils.isColumnLoaded(
                    level, entry.getKey().getX() >> 4, entry.getKey().getZ() >> 4)) {
                if (now >= request.expiresAt()) {
                    iterator.remove();
                }
            } else if (!level.getBlockState(entry.getKey()).is(request.block())) {
                completed++;
                iterator.remove();
            } else if (now >= request.expiresAt()) {
                iterator.remove();
            }
        }
    }

    /**
     * 目标来源：选区 ∪ 投影。原按第一代"投影队列驱动"（isSchematicHandler=true）实现，
     * 实机反馈清的是"选区内的挡路基岩"——投影没盖住的位置根本不喂。改为选区模式
     * （isSchematicHandler=false），并在范围判定里并入投影涉及的位置，两种用法都成立。
     */
    @Override
    protected boolean isSchematicHandler() {
        return false;
    }

    /** 范围判定：选区内 或 投影涉及的位置（非投影模式由框架调用本方法） */
    @Override
    protected boolean isWithinSelectionRange(BlockPos pos) {
        return super.isWithinSelectionRange(pos) || LitematicaUtils.isSchematicBlock(pos);
    }

    /** 拒绝格位的短冷却（gt）：破坏后期大量"已破坏变空气但投影仍要求方块"的格位每轮重扫全链，挂冷却衰减 */
    private static final int REJECT_COOLDOWN_TICKS = 100;

    /** 任务放弃后该格位的重试冷却（gt）：失败位快速自动重试 */
    private static final int GIVE_UP_RETRY_COOLDOWN_TICKS = 20;

    /** 名单预筛：客户端方块在「破基岩方块名单」内才入队 */
    @Override
    public boolean canProcessPos(BlockPos pos) {
        if (level == null) {
            return false;
        }
        BlockState state = level.getBlockState(pos);
        if (EngineConfig.getInstance().isAllowState(state)) {
            return true;
        }
        // 拒绝（名单外/已破坏变空气）挂短冷却：冷却查表 O(1) 且先于本判定执行，
        // 避免这些格位每轮扫描都走完整判定链（原实现拒绝路径无冷却、永不衰减）。
        // 缝合改动（不延长语义）：组合拳运行期间目标位被活塞头等名单外方块临时占据，
        // 扫描路过即写长冷却会把 give-up 钩子刚挂的短重试冷却覆盖掉（实测重喂间隔恰 100gt）
        setCooldownIfShorter(pos, REJECT_COOLDOWN_TICKS);
        return false;
    }

    /**
     * 判定缓存（缝合改动）：已破坏变空气的格位直接出册——不再每轮被 canProcessPos 拒绝
     * 并自续 100gt 拒绝冷却（无效扫描循环与"待办=480"汇总数字污染的来源）。
     * 逐拍实时读取该格方块状态，天然自失效（新暴露的基岩是不同坐标，不受影响）。
     */
    @Override
    protected boolean isVerifiedNoWork(BlockPos pos) {
        return level != null && level.getBlockState(pos).isAir();
    }

    /** 材料饥饿状态标记：进入时发一次聊天栏提醒（行动栏的"缺少资源"一闪而过容易漏看） */
    private boolean starvedNotified;
    /** 上次饥饿自动回收残料的时间戳（节流 2 秒） */
    private long lastStarveCleanupMs;

    @Override
    protected void executeIteration(BlockPos blockPos, AtomicReference<Boolean> skipIteration) {
        setExecuteConsumedQuota(false);
        Block expected = level.getBlockState(blockPos).getBlock();
        if (submitted.containsKey(blockPos)) {
            setCooldown(blockPos, QUEUE_COOLDOWN_TICKS);
            return;
        }
        if (Configs.Bedrock.BEDROCK_EXTERNAL_MINER.getBooleanValue()) {
            if (submitted.size() >= EXTERNAL_QUEUE_LIMIT) {
                skipIteration.set(true);
                return;
            }
            boolean accepted = ExternalMiner.submit(level, blockPos, expected);
            if (accepted) {
                trackSubmission(blockPos, expected, EXTERNAL_TASK_TIMEOUT);
            } else {
                setCooldown(blockPos, QUEUE_COOLDOWN_TICKS);
            }
            return;
        }
        // 缝合改动（喂队限流）：引擎队列深度达到上限时不再喂——队列保持小而滚动，
        // 消化后下一轮扫描立刻补料，前沿平滑推进。
        if (TaskManager.getInstance().getQueueDepth() >= feedQueueLimit()) {
            setCooldown(blockPos, 20);
            return;
        }
        boolean accepted = TaskManager.getInstance().addBlockTask(level, blockPos, expected);
        if (accepted) {
            starvedNotified = false;
            trackSubmission(blockPos, expected, 220);
            return;
        }
        // 被拒（缺活塞/红石火把/秒破镐，队列已放行才会走到这）：20gt 短冷却，
        // 补给到位后尽快重喂；进入饥饿状态时聊天栏提醒一次（恢复时不再重复）
        if (!starvedNotified) {
            starvedNotified = true;
            MessageUtils.addMessage(I18n.BEDROCK_MATERIAL_MISSING.getName());
        }
        // 缝合改动（自动回收残料换补给）：材料饥饿时把场上残留的引擎部件打掉——
        // 掉落物被玩家拾取即恢复库存，等价于此前"手动重开打印机"的效果，自动化之。
        // 节流：至多 2 秒一次，避免连续重击。
        // 缝合改动（只拆无主残件）：活跃/缓存任务登记的方案部件不动——否则拆掉正推进任务的
        // 活塞/火把，任务重摆再耗料，形成"摆了拆、拆了摆"的缺料循环。
        long now = System.currentTimeMillis();
        if (now - lastStarveCleanupMs >= 2000) {
            lastStarveCleanupMs = now;
            TaskManager.cleanupDroppedPieces(false);
        }
        setCooldown(blockPos, 20);
    }

    private void trackSubmission(BlockPos pos, Block expected, int timeout) {
        submitted.put(pos.immutable(), new Submission(expected, level.getGameTime() + timeout));
        setExecuteConsumedQuota(true);
        setCooldown(pos, QUEUE_COOLDOWN_TICKS);
    }

    /** 队列深度上限：并行任务数 × 4（默认并行 2 → 上限 8），保证引擎始终有活干又不积压 */
    private int feedQueueLimit() {
        return Math.max(8, Configs.Bedrock.BEDROCK_LIMIT_MAX.getIntegerValue() * 4);
    }
}
