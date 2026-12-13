package me.aleksilassila.litematica.printer.bedrock.task;

import me.aleksilassila.litematica.printer.bedrock.EngineConfig;
import me.aleksilassila.litematica.printer.bedrock.util.*;
import lombok.Getter;
import lombok.Setter;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import static me.aleksilassila.litematica.printer.bedrock.BedrockEngine.*;
import static me.aleksilassila.litematica.printer.bedrock.I18n.*;;

@SuppressWarnings("BooleanMethodIsAlwaysInverted")
public class TaskManager {

    /**
     * 任务放弃钩子（缝合改动）：任务 COMPLETE 而目标方块仍在时回调，参数为放弃的格位。
     * 打印机喂队侧借此把该格位的入队冷却缩短（如 400gt→20gt），使失败位置自动快速重试。
     * 主线程回调；可为 null（未注册时无行为）。
     */
    public static volatile @Nullable java.util.function.Consumer<BlockPos> onTaskGiveUp;

    /**
     * 任务完成钩子（缝合改动）：任务的目标方块已被破坏时回调，参数为已破坏的格位。
     * 打印机喂队侧借此解除该位及其相邻格的喂队冷却（事件驱动解锁几何依赖的邻位）。
     * 主线程回调；可为 null（未注册时无行为）。
     */
    public static volatile @Nullable java.util.function.Consumer<BlockPos> onTaskComplete;

    private static volatile @Nullable TaskManager INSTANCE;
    private final ArrayList<Task> pendingBlockTasks = new ArrayList<>();
    @Getter
    private final ArrayList<Task> activeBlockTasks = new ArrayList<>();
    @Getter
    private final List<TaskRegion> pendingRegionTasks = new ArrayList<>();
    @Getter
    private boolean running;
    @Getter
    private boolean processing;
    @Setter
    @Getter
    private boolean bedrockMinerFeatureEnable = true;
    private int sortCount;

    @Getter
    private long ticks;

    public void tick() {
        this.ticks++;
        // 缝合改动（2026-11-14）：每拍重置包纪律计数（含转头一拍一次标记）
        newTickDiscipline();
        // 缝合改动：驱动视角自动复位计时（原版 TaskLookManager.tick() 没有任何调用方，20gt 自动复位是死代码）。
        // 不复位时 isModify() 永真，TaskManager 里"转头被占用 → 其他任务全部 continue"会把
        // 多任务并行整个饿死——多基岩场景"放置活塞后卡住"的主因。须在一切提前 return 之前调用。
        if (!gameVariableIsValid()) {
            return;
        }
        TaskLookManager.INSTANCE.tick();
        if (EngineConfig.getInstance().isDisabled() || !this.isRunning()) {
            return;
        }
        if (this.pendingBlockTasks.isEmpty() && this.pendingRegionTasks.isEmpty() && EngineConfig.getInstance().ranges.isEmpty()) {
            // 缝合改动（整批清除收紧）：仅当活跃任务也全空（引擎真正没活干）才整批清除。
            // 原版在 pending 排空但任务刚晋升到 active 时无差别杀掉活跃任务，
            // 绕过 give-up 钩子——失败位拿不到短重试冷却、全额入队冷却生效（实测 03:42:09
            // 喂 15 个只完成 4 个，其余无完成无放弃痕迹地消失）。
            if (this.activeBlockTasks.isEmpty()) {
                this.removeBlockTaskAll();
                return;
            }
        }
        if (activeBlockTasks.isEmpty() && !isAllowExecutionEnvironment(true)) {
            return;
        }
        // 每40TICK进行排序一次
        if (!this.pendingBlockTasks.isEmpty() || !this.activeBlockTasks.isEmpty()) {
            if (sortCount > 0) {
                sortCount--;
            } else {
                sortCount = 40;
                if (this.pendingBlockTasks.size() > 1) {
                    this.pendingBlockTasks.sort((a1, a2) -> {
                        // 首先按Y坐标降序排列（高的优先）
                        int dy = a2.pos.getY() - a1.pos.getY();
                        // 如果Y坐标不同，直接返回比较结果
                        if (dy != 0) {
                            return dy;
                        }
                        // 如果Y坐标相同，按水平距离升序排列（近的优先）
                        double dist1 = PlayerUtils.getHorizontalDistanceToPlayer(a1.pos);
                        double dist2 = PlayerUtils.getHorizontalDistanceToPlayer(a2.pos);
                        return Double.compare(dist1, dist2);
                    });
                }
                if (this.activeBlockTasks.size() > 1) {
                    this.activeBlockTasks.sort((a1, a2) -> Boolean.compare(a1.isNeedModify(), a2.isNeedModify()));
                }
            }
        }
        boolean requestPickaxe = false;
        // 缝合改动（阶段 2）：execute 门 / comboBusy / 视角占用门整体移除。
        // 依据：旋转与主手切换都是"包序约束"而非"拍约束"——每个放置/破坏包自带前置
        // 显式 Rot / SetCarriedItem（阶段 1 后引擎所有动作均为同拍"转向+交互"），
        // 服务端按包序处理，同拍多任务交错发包互不干扰；组合拳"断电→拆→重摆"的包序
        // 在任务内部由同步调用顺序保证，跨任务交错无影响。
        // 唯一保留的硬互斥是 requestPickaxe 门：慢破写 MultiPlayerGameMode 破坏状态单例
        // （destroying/destroyBlockPos/destroyProgress），多在途互相 ABORT，且慢破期间
        // 主手必须保持镐（他人切槽会改变服务端每拍计算破坏速度）。
        for (Task entry : this.activeBlockTasks) {
            if (entry != null && entry.isRequestPickaxe()) {
                requestPickaxe = true;
                break;
            }
        }

        if (!this.activeBlockTasks.isEmpty()) {
            Iterator<Task> iterator = this.activeBlockTasks.iterator();
            while (iterator.hasNext()) {
                Task currentTask = iterator.next();
                if (currentTask == null) continue;

                // 缝合改动：超出交互范围的目标直接丢弃（缓存轮换已移除：任务不再有休眠去处，
                // 留在活跃队列只会与已摆部件一起滞留无人管理）。丢弃后该位由喂队在
                // 回到范围内时自动重建（give-up 钩子挂 20gt 重试冷却；不记失败记忆——
                // 方案本身没失败，只是玩家走开了）。残件由新任务的激活清扫兜底。
                if (currentTask.world != level || !currentTask.canInteractWithBlockAt()) {
                    iterator.remove();
                    currentTask.resetRequestPickaxe();
                    if (TaskManager.onTaskGiveUp != null) {
                        TaskManager.onTaskGiveUp.accept(currentTask.pos);
                    }
                    continue;
                }
                processing = true;
                if (TaskLookManager.INSTANCE.getTask() != null && !activeBlockTasks.contains(TaskLookManager.INSTANCE.getTask())) {
                    TaskLookManager.INSTANCE.reset();
                }
                if (requestPickaxe && !currentTask.isRequestPickaxe()) {
                    continue;
                }
                // 缝合改动（2026-11-14 每拍包纪律）：分派处不再限流——多个任务同拍可各自
                // 推进，包种类互斥由 InteractionUtils 的 trySendInteraction 在发包处强制：
                // 同拍只发一种包（要么放置、要么破坏），放置一拍只放一个槽位。
                currentTask.tick();
                processing = false;
                if (currentTask.isComplete()) {
                    iterator.remove();
                    this.pendingBlockTasks.remove(currentTask);
                    continue;
                }
            }
            if (this.activeBlockTasks.size() >= EngineConfig.getInstance().getLimitMax()) {
                return;
            }
        }

        // （缓存轮换已移除：任务不再在 pending → active → cache 三级队列间流转，
        // 生命周期只经 pending 晋升 → active 推进 → 完成/丢弃）

        double playerBlockInteractionRange = PlayerUtils.getBlockInteractionRange();
        int radius = (int) Math.ceil(playerBlockInteractionRange);

        // 没有正在处理的任务, 准备选择一个新的任务
        // 缝合改动（阶段 3 调度卫生）：卫生清扫与晋升解耦——清扫无条件每拍跑。
        // 原实现两者共用"active 有空槽"条件，且超范围/名单外/换维度任务只 continue 不移除：
        // 玩家移动后留下的"已喂入未处理"尾迹任务永久滞留 pending，虚增队列深度
        // （getQueueDepth 计入）→ 喂队限流（feedQueueLimit）被僵尸占满 → 新区域喂不进、
        // 引擎怠速；换维度分支还有 remove 后缺 continue 又被加回 active 的笔误。
        // 现统一：超范围/换维度静默丢弃（give-up 钩子挂 20gt 冷却，回到范围由喂队自动重喂，
        // 与活跃侧"超范围直接丢弃"策略一致）；名单外移除不挂冷却（本就不该破）。
        Iterator<Task> iterator = this.pendingBlockTasks.iterator();
        while (iterator.hasNext()) {
            Task task = iterator.next();
            if (task == null) continue;
            BlockState blockState = level.getBlockState(task.pos);
            if (blockState.isAir() || BlockUtils.isReplaceable(blockState)) {
                // 缝合改动：目标已消失的任务出队——原版 continue 永久滞留 pending，
                // 不激活不移除、不触发 give-up，且虚增队列深度
                iterator.remove();
                continue;
            }
            if (EngineConfig.getInstance().isFloorsBlacklist(task.pos)) {
                iterator.remove();
                continue;
            }
            if (task.world != level
                    || !EngineConfig.getInstance().isAllowState(blockState)
                    || !task.canInteractWithBlockAt()) {
                iterator.remove();
                if (TaskManager.onTaskGiveUp != null) {
                    TaskManager.onTaskGiveUp.accept(task.pos);
                }
                continue;
            }
            if (this.activeBlockTasks.contains(task)) {
                continue;
            }
            if (this.activeBlockTasks.size() >= EngineConfig.getInstance().getLimitMax()) {
                continue;   // 无空槽：不再晋升，但卫生清扫照常
            }
            this.activeBlockTasks.add(task);
        }

        // 没有正在处理的任务, 准备选择一个新的任务
        if (this.activeBlockTasks.size() < EngineConfig.getInstance().getLimitMax()) {
            // 组合迭代器(避免创建新的数组, 浪费内存)
            final CombinedIterator<TaskRegion> iterator2 = new CombinedIterator<>(EngineConfig.getInstance().ranges, pendingRegionTasks);
            while (iterator2.hasNext()) {
                TaskRegion range = iterator2.next();
                if (!range.isForWorld(level)) continue;
                BoundingBox rangeBox = BoundingBox.fromCorners(range.pos1, range.pos2);
                BoundingBox playerBox = new BoundingBox(player.blockPosition());
                BoundingBox playerExpandBox = playerBox.inflatedBy(radius);
                // 提前判断：如果完全不相交，直接跳过整个循环
                if (!rangeBox.intersects(playerExpandBox)) {
                    continue;
                }
                for (int y = rangeBox.maxY(); y >= rangeBox.minY(); y--) {
                    for (int z = rangeBox.minZ(); z <= rangeBox.maxZ(); z++) {
                        for (int x = rangeBox.minX(); x <= rangeBox.maxX(); x++) {
                            BlockPos blockPos = new BlockPos(x, y, z);
                            if (!PlayerUtils.isWithinBlockInteractionRange(blockPos, 1.0F)) {
                                continue;
                            }
                            final BlockState blockState = level.getBlockState(blockPos);
                            final Block block = blockState.getBlock();
                            if (blockState.isAir() || BlockUtils.isReplaceable(blockState)) {
                                continue;
                            }
                            if (!EngineConfig.getInstance().isAllowState(blockState)) {
                                continue;
                            }
                            if (EngineConfig.getInstance().isFloorsBlacklist(blockPos)) {
                                continue;
                            }
                            final Task task = new Task(level, block, blockPos);
                            if (!task.canInteractWithBlockAt()) {
                                continue;
                            }
                            if (TaskLookManager.INSTANCE.isModify() && TaskLookManager.INSTANCE.getTask() != task) {
                                continue;
                            }
                            if (task.world != level) {
                                iterator2.remove();
                                continue;
                            }
                            if (!this.activeBlockTasks.contains(task)) {
                                this.activeBlockTasks.add(task);
                            }
                            if (this.activeBlockTasks.size() >= EngineConfig.getInstance().getLimitMax()) {
                                return;
                            }
                        }
                    }
                }
            }
        }
    }

    private boolean isAllowExecutionEnvironment(boolean setOverlayMessage) {
        if (!gameVariableIsValid()) return false;
        if (gameType.isCreative() || (gameMode != null && !gameMode.getPlayerMode().isSurvival())) {
            if (setOverlayMessage) {
                MessageUtils.setOverlayMessage(FAIL_MISSING_SURVIVAL);
            }
            return false;
        }

        List<Component> missingList = new ArrayList<>();

        // 缝合改动：活塞门槛降为 1——单任务同时只占用 1 个活塞，原值 2 会导致
        // 背包只剩最后 1 个活塞时整个喂队被拒、引擎怠速到补货
        int pistonCount = InventoryUtils.getInventoryItemCount(Items.PISTON);
        int pistonMax = 1;
        if (pistonCount < pistonMax) {
            missingList.add(Component.literal("§c" + (pistonMax - pistonCount) + "x §e").append(Component.translatable(Items.PISTON.getDescriptionId())));
        }

        int torchCount = InventoryUtils.getInventoryItemCount(Items.REDSTONE_TORCH);
        if (torchCount < 1) {
            missingList.add(Component.literal("§c1x §e").append(Component.translatable(Items.REDSTONE_TORCH.getDescriptionId())));
        }

        boolean hasPickaxe = InventoryUtils.canInstantlyMinePiston();
        if (!hasPickaxe) {
            missingList.add(FAIL_MISSING_PICKAXE);
        }

        if (!missingList.isEmpty()) {
            if (setOverlayMessage) {
                net.minecraft.network.chat.MutableComponent msg = Component.empty().append(FAIL_MISSING_PREFIX);
                for (int i = 0; i < missingList.size(); i++) {
                    msg.append(missingList.get(i));
                    if (i < missingList.size() - 1) {
                        msg.append("§7, ");
                    }
                }
                MessageUtils.setOverlayMessage(msg);
            }
            return false;
        }

        return true;
    }

    /**
     * 入队一个破坏任务。
     * @return true = 已受理（新入队或已在队列中）；false = 被拒（引擎停转/材料不足/名单外等）。
     *         缝合改动：原版为 void，打印机喂队侧无法区分"已排队"与"被拒"，
     *         导致缺料时也吃 400gt 长冷却、补给到位后还要空等。
     */
    /** 引擎队列深度 = 待处理 + 激活中的任务总数（喂队限流用，缝合改动） */
    public int getQueueDepth() {
        return pendingBlockTasks.size() + activeBlockTasks.size();
    }

    //region 每拍包纪律（缝合改动 2026-11-14，硬编码无配置）
    /**
     * 单个游戏刻只允许发一种包：要么放置、要么破坏，两类互斥；放置一拍只放一个槽位；
     * 转头一拍至多一次（TaskLookManager 自管）。真实玩家一拍内不会在多个目标间
     * 交错转头并放置/破坏——同拍混发两类包是可识别的非人类模式。
     * 慢破中的任务由 requestPickaxe 分派门天然独占一拍，不会被放置包挤掉。
     */
    private static final int PACKET_KIND_NONE = 0;
    private static final int PACKET_KIND_PLACE = 1;
    private static final int PACKET_KIND_BREAK = 2;

    /** 本拍已发出的包种类（tick() 开头重置） */
    private static int tickPacketKind = PACKET_KIND_NONE;
    /** 本拍已发出的放置数（放置一拍只放一个槽位） */
    private static int tickPlacements;

    /** tick() 开头重置本拍纪律计数 */
    public static void newTickDiscipline() {
        tickPacketKind = PACKET_KIND_NONE;
        tickPlacements = 0;
        TaskLookManager.newTick();
    }

    /** 本拍发这种包是否会被拒（放置/破坏互斥；放置每拍一个槽位）。步骤入口据此延后，保方案不丢 */
    public static boolean isPacketKindBlocked(boolean isPlace) {
        int kind = isPlace ? PACKET_KIND_PLACE : PACKET_KIND_BREAK;
        return tickPacketKind != PACKET_KIND_NONE && tickPacketKind != kind;
    }

    /** 本拍放置槽位是否已用（一拍只放一个槽位） */
    public static boolean isPlaceSlotUsed() {
        return tickPlacements >= 1;
    }

    /** 标记本拍已发出放置包（调用方须先过 isPacketKindBlocked/isPlaceSlotUsed 检查） */
    public static void markPlaceSent() {
        tickPacketKind = PACKET_KIND_PLACE;
        tickPlacements++;
    }

    /** 标记本拍已发出破坏包（调用方须先过 isPacketKindBlocked(false) 检查） */
    public static void markBreakSent() {
        tickPacketKind = PACKET_KIND_BREAK;
    }
    //endregion

    public boolean addBlockTask(ClientLevel world, BlockPos pos, Block block) {
        if (!gameVariableIsValid() || world == null || world != level || pos == null || block == null) return false;
        if (EngineConfig.getInstance().isDisabled() || !isRunning()) {
            return false;
        }
        if (!isAllowExecutionEnvironment(true)) {
            return false;
        }
        if (!gameType.isSurvival()) {
            return false;
        }
        if (!EngineConfig.getInstance().isAllowState(world.getBlockState(pos))) {
            return false;
        }
        if (EngineConfig.getInstance().isFloorsBlacklist(pos)) {  // 楼层限制
            String msg = FLOOR_BLACK_LIST_WARN.getString().replace("(#floor#)", String.valueOf(pos.getY()));
            MessageUtils.setOverlayMessage(Component.literal(msg));
            return false;
        }
        for (Task targetBlock : pendingBlockTasks) {
            if (targetBlock.pos.equals(pos)) {
                return true;   // 已在队列：视为已受理
            }
        }
        // 缝合改动（入队冷却缩至 20gt 的配套去重）：任务在活跃期间同样视为已受理——
        // 原版只查 pending，靠 400gt 长冷却挡住重复喂入；冷却缩短后须查全队列防重复任务
        for (Task targetBlock : activeBlockTasks) {
            if (targetBlock.pos.equals(pos)) {
                return true;
            }
        }
        pendingBlockTasks.add(new Task(world, block, pos));
        sortCount = 0;   // 缝合改动：新任务参与下一轮排序（原版最多等 40gt 才按距离归位）
        return true;
    }

    /**
     * 查找把该位置登记为自己方案部件的其他活跃任务（缝合改动）。
     * 任务方案只在"选方案时"互查冲突，之后一方重新找方案时不再复核，
     * 会形成两个任务共享同一活塞/火把位置的拉锯（一方回收拆掉、另一方当成自己的重摆），
     * 双方都永不结束。返回 null 表示无争用。
     */
    public static @Nullable Task findClaimant(Task self, BlockPos pos) {
        TaskManager manager = getInstance();
        for (Task task : manager.activeBlockTasks) {
            if (task == self || task.planItem == null) {
                continue;
            }
            if (task.planItem.piston.pos.equals(pos)
                    || task.planItem.redstoneTorch.pos.equals(pos)
                    || task.planItem.slimeBlock.pos.equals(pos)) {
                return task;
            }
        }
        return null;
    }

    /**
     * 近期失败方案（活塞位+朝向）→ 失败时的引擎 tick（缝合改动：失败记忆）。
     * H3 重构：记忆从"硬排除"改为"排序降权"——find() 不再跳过记忆中的方案，只把它排到队尾。
     * 硬排除的缺陷：记忆期 200gt ≫ 任务重喂冷却，且粒度是活塞位（同位异朝向的可行方案一并被杀），
     * 单方案基岩陷入"重喂→全被排除→初始化即死"的空转（实测 5 次 null→FAIL、单格 28 秒无方案）。
     * 降权后任何时候都有方案可试，硬等待归零；换摆法提速的设计意图保留。
     */
    private record FailedPlanKey(long pistonPos, int facingOrdinal) {}

    private static final java.util.HashMap<FailedPlanKey, Long> FAILED_PISTON_PLANS = new java.util.HashMap<>();
    /** 失败记忆的有效期（gt）：过期后该方案不再降权（环境可能已变化） */
    private static final long FAILED_PLAN_MEMORY_TICKS = 200;

    /** 记录一次方案失败（活塞位+朝向级别）。由 Task 在放弃且目标未破时调用。 */
    public static void rememberFailedPlan(@Nullable BlockPos pistonPos, @Nullable Direction pistonFacing) {
        if (pistonPos == null || pistonFacing == null) {
            return;
        }
        long now = getInstance().ticks;
        FAILED_PISTON_PLANS.entrySet().removeIf(e -> now - e.getValue() > FAILED_PLAN_MEMORY_TICKS);
        FAILED_PISTON_PLANS.put(new FailedPlanKey(pistonPos.asLong(), pistonFacing.ordinal()), now);
    }

    /** 该方案（活塞位+朝向）是否处于失败记忆降权期内。 */
    public static boolean isRecentlyFailedPlan(BlockPos pistonPos, Direction pistonFacing) {
        FailedPlanKey key = new FailedPlanKey(pistonPos.asLong(), pistonFacing.ordinal());
        Long tick = FAILED_PISTON_PLANS.get(key);
        if (tick == null) {
            return false;
        }
        if (getInstance().ticks - tick > FAILED_PLAN_MEMORY_TICKS) {
            FAILED_PISTON_PLANS.remove(key);
            return false;
        }
        return true;
    }

    /**
     * 收尾清理（缝合改动）：引擎停止/清空任务前，把所有任务登记的部件（回收队列 +
     * 现行方案的活塞/火把/黏液块）打掉——否则"目标已破、部件残留"的活塞会一直留在场上
     * （即"破完基岩后某些活塞不会挖掉"）。须在主线程、removeAll 之前调用。
     */
    public static void cleanupDroppedPieces() {
        cleanupDroppedPieces(true);
    }

    /**
     * @param includeClaimed true = 引擎停止收尾：连活跃任务的方案部件一起打掉；
     *                       false = 材料饥饿回收（缝合改动 H8）：只拆无主残件，
     *                       活跃任务登记的方案部件不动——否则拆掉正推进任务的活塞/火把，
     *                       任务重摆再耗料，形成"摆了拆、拆了摆"的缺料循环。
     *                       （均为任务簿记查询，不涉及世界内活塞/火把统计。）
     */
    public static void cleanupDroppedPieces(boolean includeClaimed) {
        if (level == null || !gameVariableIsValid()) {
            return;
        }
        TaskManager manager = getInstance();
        java.util.HashSet<Long> protectedPieces = null;
        if (!includeClaimed) {
            protectedPieces = new java.util.HashSet<>();
            for (Task task : manager.activeBlockTasks) {
                addPlanPieces(task, protectedPieces);
            }
        }
        java.util.ArrayList<Task> all = new java.util.ArrayList<>(manager.activeBlockTasks);
        all.addAll(manager.pendingBlockTasks);
        for (Task task : all) {
            if (task == null) {
                continue;
            }
            for (BlockPos pos : task.recycledQueue) {
                if (protectedPieces == null || !protectedPieces.contains(pos.asLong())) {
                    breakPieceIfOurs(level, pos);
                }
            }
            if (task.planItem != null) {
                breakPlanPiece(level, task.planItem.piston.pos, protectedPieces);
                breakPlanPiece(level, task.planItem.redstoneTorch.pos, protectedPieces);
                breakPlanPiece(level, task.planItem.slimeBlock.pos, protectedPieces);
            }
        }
    }

    private static void addPlanPieces(@Nullable Task task, java.util.HashSet<Long> out) {
        if (task == null || task.planItem == null) {
            return;
        }
        out.add(task.planItem.piston.pos.asLong());
        out.add(task.planItem.redstoneTorch.pos.asLong());
        out.add(task.planItem.slimeBlock.pos.asLong());
    }

    private static void breakPlanPiece(ClientLevel level, BlockPos pos, @Nullable java.util.HashSet<Long> protectedPieces) {
        if (protectedPieces == null || !protectedPieces.contains(pos.asLong())) {
            breakPieceIfOurs(level, pos);
        }
    }

    /**
     * 激活即扫（缝合改动）：任务每次（重新）认领目标时（find() 入口调用），扫描目标
     * 周围 ±3 立方体的"无主"引擎残件（活塞/活塞头/红石火把/黏液块）并秒破。
     * 替换原"每 20gt 轮询'尝试>3'任务"的闲时巡逻：尝试次数只是残件的代理信号，
     * find 失败不计数使堵死场景自锁、放弃→重喂清零计数造成清理占空比；
     * 改为在"目标刚被认领"这一相关性最强的时刻即时清理，无阈值无占空比。
     *
     * 扫描范围 ±3：方案枚举（TaskPlanTools.findAllPossible）的部件落点距目标最大 3 格
     * ——活塞 1、活塞头/火把 2（同向延伸与火把上方分支）、黏液块底座 3（火把同向延伸
     * 方案的支撑块）。只碰引擎部件类型、且非其他活跃任务簿记登记（现行方案 + 回收队列）
     * 的位置——本任务自己的部件由其回收队列自行管理，不在此扫。
     * 残件破坏走服务器确认，调用拍的世界状态可能仍是残件，下拍生效；
     * 慢破路径（无秒破镐）尽力发包，清不掉留待下次认领再试。
     */
    public static void sweepStrayPieces(Task task) {
        if (level == null || !gameVariableIsValid() || task.world != level) {
            return;
        }
        BlockPos center = task.pos;
        for (int dy = -3; dy <= 3; dy++) {
            for (int dz = -3; dz <= 3; dz++) {
                for (int dx = -3; dx <= 3; dx++) {
                    if (dx == 0 && dy == 0 && dz == 0) {
                        continue;
                    }
                    BlockPos pos = center.offset(dx, dy, dz);
                    if (isPieceClaimedByOther(task, pos)) {
                        continue;
                    }
                    // 缝合改动（2026-11-14 语义修正）：清扫整体算一个动作（同组合拳，
                    // 任务步内不打断），不再按块截断——否则每拍动作数为 1 时一次
                    // 只能清一块残件，需要多次认领才能清完 ±3 立方体
                    Block block = level.getBlockState(pos).getBlock();
                    if (block instanceof net.minecraft.world.level.block.piston.PistonBaseBlock
                            || block instanceof net.minecraft.world.level.block.piston.PistonHeadBlock
                            || block instanceof net.minecraft.world.level.block.RedstoneTorchBlock
                            || block instanceof net.minecraft.world.level.block.RedstoneWallTorchBlock
                            || block == Blocks.SLIME_BLOCK) {
                        breakPieceIfOurs(level, pos);
                    }
                }
            }
        }
    }

    /** 该位置是否被其他活跃任务登记为方案部件或待回收部件（激活清扫的归属判定） */
    private static boolean isPieceClaimedByOther(Task self, BlockPos pos) {
        for (Task task : getInstance().activeBlockTasks) {
            if (task == null || task == self) {
                continue;
            }
            if (task.planItem != null
                    && (task.planItem.piston.pos.equals(pos)
                    || task.planItem.redstoneTorch.pos.equals(pos)
                    || task.planItem.slimeBlock.pos.equals(pos))) {
                return true;
            }
            for (BlockPos p : task.recycledQueue) {
                if (p.equals(pos)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 仅当该位置是引擎部件（活塞/活塞头/红石火把/黏液块）时立即秒破 */
    private static void breakPieceIfOurs(ClientLevel level, BlockPos pos) {        Block block = level.getBlockState(pos).getBlock();
        if (block.defaultDestroyTime() < 0) {
            return;
        }
        if (block instanceof net.minecraft.world.level.block.piston.PistonBaseBlock
                || block instanceof net.minecraft.world.level.block.piston.PistonHeadBlock
                || block instanceof net.minecraft.world.level.block.RedstoneTorchBlock
                || block == Blocks.SLIME_BLOCK) {
            // 缝合改动：收尾清理时引擎已停转，慢破路径没人推进——先切到能秒破的工具再打，
            // 否则手里不是镐时清理发包走到慢破状态机就断了，留下"不肯破坏的活塞"
            BlockState state = level.getBlockState(pos);
            if (!BlockUtils.canInstantlyMineBlock(state)) {
                InventoryUtils.autoSwitch(state);
            }
            InteractionUtils.updateBlockBreakingProgress(pos);
        }
    }

    public void removeBlockTask(ClientLevel world, BlockPos pos) {
        final Iterator<Task> iterator = pendingBlockTasks.iterator();
        while (iterator.hasNext()) {
            Task task = iterator.next();
            if (task.pos.equals(pos)) {
                iterator.remove();
                return;
            }
        }
    }

    public void removeBlockTaskAll() {
        this.activeBlockTasks.clear();
        this.pendingBlockTasks.clear();
    }

    public void addRegionTask(String name, ClientLevel world, BlockPos pos1, BlockPos pos2) {
        for (TaskRegion range : this.pendingRegionTasks) {
            if (range.name.equals(name)) {
                return;
            }
        }
        this.pendingRegionTasks.add(new TaskRegion(name, world, pos1, pos2));
    }

    public void removeRegionTaskAll(String name) {
        final Iterator<TaskRegion> iterator = pendingRegionTasks.iterator();
        while (iterator.hasNext()) {
            TaskRegion range = iterator.next();
            if (range.name.equals(name)) {
                iterator.remove();
                return;
            }
        }
    }

    public void removeRegionTaskAll() {
        pendingRegionTasks.clear();
    }

    public void removeAll() {
        removeAll(true);
    }

    public void removeAll(boolean showMessage) {
        removeBlockTaskAll();
        removeRegionTaskAll();
        if (showMessage) {
            MessageUtils.addMessage(COMMAND_TASK_CLEAR);
        }
    }

    public void switchToggle(@Nullable Block block) {
        if (EngineConfig.getInstance().isDisabled() || block == null || !EngineConfig.getInstance().isAllowState(block.defaultBlockState()))
            return;
        this.switchToggle();
    }

    public void switchToggle() {
        if (this.isRunning()) {
            this.removeAll();
            this.setRunning(false);
        } else {
            if (gameType.isCreative()) { // 仅生存模式开启
                MessageUtils.addMessage(FAIL_MISSING_SURVIVAL);
                return;
            }
            this.setRunning(true);
            if (!minecraft.isLocalServer()) {   // 服务器开启时发送警告提示
                MessageUtils.addMessage(WARN_MULTIPLAYER);
            }
        }
    }

    public void setRunning(boolean running) {
        this.setRunning(running, true);
    }

    public void setRunning(boolean running, boolean showMessage) {
        if (showMessage) {
            if (running) {
                MessageUtils.addMessage(TOGGLE_ON);
            } else {
                MessageUtils.addMessage(TOGGLE_OFF);
            }
        }
        this.running = running;
    }

    public boolean isInTasks(ClientLevel world, BlockPos pos) {
        for (Task targetBlock : pendingBlockTasks) {
            if (targetBlock.pos.equals(pos)) {
                return true;
            }
        }
        return false;
    }

    public List<Task> getPendingBlockTasks() {
        return pendingBlockTasks;
    }

    public static TaskManager getInstance() {
        if (INSTANCE == null) {
            synchronized (TaskManager.class) {
                if (INSTANCE == null) {
                    INSTANCE = new TaskManager();
                }
            }
        }
        return INSTANCE;
    }

    //region 为 BiliXWhite/litematica-printer 提供兼容方法 (作者更新不及时)
    public static void addTask(Block block, BlockPos pos, ClientLevel world) {
        TaskManager.getInstance().addBlockTask(world, pos, block);
    }

    public static boolean isWorking() {
        return TaskManager.getInstance().isRunning();
    }

    public static void setWorking(boolean working) {
        TaskManager.getInstance().setRunning(working);
    }

    public static void clearTask() {
        TaskManager.getInstance().removeAll();
    }
    //endregion

}