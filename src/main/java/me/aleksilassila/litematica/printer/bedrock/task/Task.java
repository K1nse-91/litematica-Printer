package me.aleksilassila.litematica.printer.bedrock.task;

import me.aleksilassila.litematica.printer.bedrock.BedrockEngine;
import me.aleksilassila.litematica.printer.bedrock.Debug;
import me.aleksilassila.litematica.printer.bedrock.I18n;
import me.aleksilassila.litematica.printer.bedrock.EngineConfig;
import me.aleksilassila.litematica.printer.bedrock.util.*;
import com.google.common.collect.Queues;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RedstoneTorchBlock;
import net.minecraft.world.level.block.RedstoneWallTorchBlock;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.piston.PistonHeadBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;
import java.util.List;
import java.util.Queue;

import static me.aleksilassila.litematica.printer.bedrock.BedrockEngine.player;

public class Task {
    private static final java.util.concurrent.atomic.AtomicLong TASK_SEQ = new java.util.concurrent.atomic.AtomicLong();
    /** 任务创建序号：跨任务位置争用时的确定性仲裁（年长者让路） */
    public final long taskId = TASK_SEQ.incrementAndGet();

    public final ClientLevel world;
    public final Block block;
    public final BlockPos pos;

    private TaskState currentState;
    private TaskState lastState;
    private @Nullable TaskState nextState;

    public final List<TaskPlan> planItems;
    public @Nullable TaskPlan planItem;
    public final Queue<BlockPos> recycledQueue;

    public boolean executeModify;
    private int tickTotalCount;
    private int tickInternalCount;
    private int ticksTotalMax;
    private int ticksTimeoutMax;
    private int tickWaitMax;
    public int retryCount;
    public int retryCountMax;
    public boolean retry;
    public boolean executed;
    /** 组合拳执行时的 tickTotalCount（快速重试用） */
    private int executeTick = -1;
    private int confirmationDelay;
    private int comboRetries;
    /** 组合拳后目标仍在 → 多少 tick 后立即重试（原版干等 25gt 超时） */
    private static final int COMBO_RETRY_TICKS = 6;
    /** 总限到期后回收收尾的宽限（gt）（缝合改动 H12：到期不再连未回收部件一起抛弃） */
    private static final int RECYCLE_GRACE_TICKS = 40;
    /** 回收队列队头连续多少拍秒破无效 → 判定幽灵方块并客户端强制清除 */
    private static final int GHOST_CLEAR_TICKS = 8;
    private @Nullable BlockPos lastRecyclePeek;
    private int recycleStuckTicks;
    public boolean recycled;
    public boolean timeout;
    /** 心跳超时（缝合改动 H7）：最近一次发生状态迁移的任务 tick（原为启动后 25gt 绝对超时） */
    private int lastProgressTick;
    /** 目标已破坏回调是否已发（缝合改动 P4：只发一次） */
    private boolean targetBrokenNotified;
    private boolean tickOccupied;   // 当前TICK已被占用
    private boolean requestPickaxe;

    public Task(ClientLevel world, Block block, BlockPos pos) {
        this.world = world;
        this.block = block;
        this.pos = pos;
        this.planItems = TaskPlanTools.findAllPossible(pos);
        this.recycledQueue = Queues.newConcurrentLinkedQueue();
        // 缝合改动（H10）：find() 推迟到首次 tick（任务激活）时执行——原在构造函数里同步跑
        // 全方案扫描（≈8000 次方块读），喂队线程每喂一格付一次扫描成本。
        // 但字段默认值必须就地初始化（与 init() 一致）：tick() 开头的总限/超时预检查
        // 在状态机跑到 INITIALIZE 之前就会读这些字段——未初始化时 ticksTimeoutMax=0，
        // 首拍即"0-0 >= 0"判超时 → RETRY（retryCountMax 也是 0）→ 直接 COMPLETE，
        // 实测表现即"喂入受理但一块基岩都不破"。
        this.retryCountMax = 1;
        this.confirmationDelay = EngineConfig.getInstance().extraConfirmationTicks();
        this.ticksTotalMax = 100 + this.confirmationDelay * 3;
        this.ticksTimeoutMax = 25 + this.confirmationDelay;
        this.currentState = TaskState.WAIT_GAME_UPDATE;
    }

    private void tickOccupied() {
        this.tickOccupied = true;
    }

    public boolean canInteractWithBlockAt() {
        if (this.world == BedrockEngine.level) {
            if (PlayerUtils.isWithinBlockInteractionRange(pos, 1F)) {
                if (planItem != null) {
                    return planItem.canInteractWithBlockAt();
                }
                return true;
            }
        }
        return false;
    }

    private void setWait(@Nullable TaskState nextState, int tickWaitMax) {
        this.nextState = nextState;
        this.tickWaitMax = Math.max(tickWaitMax, 1);
        this.currentState = TaskState.WAIT_CUSTOM;
        this.tickOccupied();
    }

    private boolean setModifyLook(TaskPlanItem blockInfo) {
        if (blockInfo != null) {
            debug("修改视角");
            boolean sent = setModifyLook(blockInfo.facing);
            if (!sent) {
                return false;   // 本拍转头配额已用完：不置 modify 标记，整步延后
            }
            blockInfo.modify = true;
            this.tickOccupied();
        }
        return true;
    }

    /** 伪装置位（转头一拍一次纪律）：转头包被拒时返回 false，调用方延后整步 */
    private boolean setModifyLook(Direction facing) {
        boolean sent = TaskLookManager.INSTANCE.trySet(facing, this);
        this.tickOccupied();
        return sent;
    }

    private void resetModifyLook() {
        if (TaskLookManager.INSTANCE.isModify()) {
            TaskLookManager.INSTANCE.reset();
        }
    }

    public void tick() {
        if (!BedrockEngine.gameVariableIsValid() || this.world != BedrockEngine.level) return;
        debug("开始");
        this.tickOccupied = false;  // 重置状态
        TaskState stateBefore = this.currentState;
        if (this.currentState == TaskState.COMPLETE) {
            debug("任务已完成");
        } else {
            this.lastState = this.currentState; // 先将现有状态记录（debug输出）
            if (this.tickTotalCount >= this.ticksTotalMax) {
                // 缝合改动（H12）：总限到期先清完回收队列再 COMPLETE——原版把未回收部件连任务
                // 一起抛弃（材料流失，加速缺料循环）。回收有幽灵清除与总限+宽限兜底，不会拖死
                if (!this.recycledQueue.isEmpty()) {
                    this.currentState = TaskState.RECYCLED_ITEMS;
                    this.tickOccupied();
                } else {
                    this.currentState = TaskState.COMPLETE;
                    notifyGiveUpIfTargetIntact();
                    this.tickOccupied();
                }
            }
            if (!this.timeout && this.tickTotalCount - this.lastProgressTick >= this.ticksTimeoutMax) {
                this.timeout = true;
                this.currentState = TaskState.TIMEOUT;
                // 缝合改动（H7）：超时从"启动后 25gt 绝对超时"改为"连续无状态迁移"心跳判定——
                // 等待服务端确认期间有进度不计时，减少无辜方案被误杀拉黑（高延迟环境不再反复推倒重来）
                // 缝合改动：超时即记录失败方案（不必等重试耗尽才记录），使引擎内重试
                // （INITIALIZE→find）立刻换一种摆法，方案轮换速度翻倍
                TaskManager.rememberFailedPlan(
                        this.planItem != null ? this.planItem.piston.pos : null,
                        this.planItem != null ? this.planItem.piston.facing : null);
            }
            this.tickInternalCount = 0;
            while (tickInternalCount < 10) {
                this.lastState = this.currentState;
                switch (this.currentState) {
                    case INITIALIZE:
                        this.init();
                        break;
                    case WAIT_GAME_UPDATE:
                        this.updateStates();
                        break;
                    case WAIT_CUSTOM:
                        this.waitCustom();
                        break;
                    case FIND:
                        this.find();
                        break;
                    case PLACE_PISTON:
                        this.placePiston();
                        break;
                    case PLACE_REDSTONE_TORCH:
                        this.placeRedstoneTorch();
                        break;
                    case PLACE_SLIME_BLOCK:
                        this.placeSlimeBlock();
                        break;
                    case EXECUTE:
                        this.execute();
                        break;
                    case RETRY:
                        retry = true;
                        if (!this.recycledQueue.isEmpty()) {
                            this.currentState = TaskState.RECYCLED_ITEMS;
                            return;
                        }
                        if (this.retryCount < this.retryCountMax) {
                            this.retryCount++;
                            this.debug("任务物品回收已完成, 超时重试: %s", retryCount);
                            this.currentState = TaskState.INITIALIZE;
                        } else {
                            this.currentState = TaskState.COMPLETE;
                            notifyGiveUpIfTargetIntact();
                            this.tickOccupied();
                        }
                        break;
                    case TIMEOUT:
                        debug("任务已超时");
                        currentState = TaskState.RETRY;
                        break;
                    case FAIL:
                        debug("任务已失败");
                        currentState = TaskState.RETRY;
                        break;
                    case RECYCLED_ITEMS:
                        this.recycledItems();
                        break;
                    case COMPLETE:
                        debug("任务已完成");
                        break;
                }
                if (this.lastState == this.currentState) {  // 开始状态与结束状态一致, 避免无意义的内循环
                    debug("状态一致，无需内部循环");
                    break;
                }
                if (this.tickOccupied) {
                    debug("独占TICK运行");
                    break;
                }
                ++tickInternalCount;
            }
            // 缝合改动（H7 心跳）：本拍发生过状态迁移即视为有进度，重置超时计时
            if (this.currentState != stateBefore) {
                this.lastProgressTick = this.tickTotalCount;
            }
        }
        debug("结束\r\n");
        ++tickTotalCount;
    }

    private void placeSlimeBlock() {
        if (planItem == null) {
            this.currentState = TaskState.FIND;
            return;
        }
        // 缝合改动（2026-11-14 每拍包纪律）：本拍已有破坏包发出 → 放置延后一拍，方案保留
        if (TaskManager.isPacketKindBlocked(false)) {
            return;
        }
        // 缝合改动（L7）：放置未发出（范围外/不可替换等静默 no-op）时换方案，
        // 不再原地干等（状态不变每拍重试至 25gt 超时）
        if (!InteractionUtils.placement(planItem.slimeBlock.pos, planItem.slimeBlock.facing, Items.SLIME_BLOCK)) {
            this.resetModifyLook();
            this.planItem = null;
            this.currentState = TaskState.FIND;
            return;
        }
        this.addRecycled(planItem.slimeBlock.pos);
        this.resetModifyLook();
        this.currentState = TaskState.WAIT_GAME_UPDATE;
    }

    private void placeRedstoneTorch() {
        if (planItem == null) {
            this.currentState = TaskState.FIND;
            return;
        }
        debug("红石火把");
        BlockState placeBlockState;
        if (planItem.redstoneTorch.facing.getAxis().isVertical()) {
            placeBlockState = Blocks.REDSTONE_TORCH.defaultBlockState();
        } else {
            placeBlockState = Blocks.REDSTONE_WALL_TORCH.defaultBlockState().setValue(RedstoneWallTorchBlock.FACING, planItem.redstoneTorch.facing);
        }
        if (BlockUtils.canPlace(planItem.redstoneTorch.pos, placeBlockState)) {
            // 缝合改动（2026-11-14 每拍包纪律）：本拍已有破坏包发出 → 放置延后一拍，方案保留
            if (TaskManager.isPacketKindBlocked(false)) {
                return;
            }
            if (planItem.redstoneTorch.isNeedModify() && !planItem.redstoneTorch.modify) {
                // 缝合改动（2026-11-14 回退阶段 1）：转头与放置分两拍——同拍会有两个转头包
                //（伪装置位包 + placement 自带包），违反"转头一拍至多一次"纪律；
                // 转头包被拒时同样延后整步
                if (!setModifyLook(planItem.redstoneTorch)) {
                    return;
                }
                return;   // 转头拍到此为止，下拍放置
            }
            // 缝合改动（L7）：放置未发出时换方案（原版无出口，死磕到 25gt 超时）
            if (!InteractionUtils.placement(planItem.redstoneTorch.pos, planItem.redstoneTorch.facing, Items.REDSTONE_TORCH)) {
                this.resetModifyLook();
                this.planItem = null;
                this.currentState = TaskState.FIND;
                return;
            }

            BlockState blockState = world.getBlockState(planItem.redstoneTorch.pos);
            if (planItem.redstoneTorch.facing.getAxis().isHorizontal() && blockState.getBlock() instanceof RedstoneWallTorchBlock) {
                world.setBlock(planItem.redstoneTorch.pos,
                        blockState.setValue(RedstoneWallTorchBlock.FACING, planItem.redstoneTorch.facing),
                        Block.UPDATE_ALL
                );
            }
            this.addRecycled(planItem.redstoneTorch.pos);
            if (EngineConfig.getInstance().fast) {
                this.currentState = TaskState.WAIT_GAME_UPDATE;
                this.tickOccupied();
            } else {
                this.setWait(TaskState.WAIT_GAME_UPDATE, 3);
            }
            this.resetModifyLook();
        } else {
            // 缝合改动（L6/H1a）：火把位不可放置时清除视角伪装（防 20gt 全局互锁）并换方案
            //（原版无出口，状态不变每拍重试至超时）
            this.resetModifyLook();
            this.planItem = null;
            this.currentState = TaskState.FIND;
        }
    }

    private void placePiston() {
        if (planItem == null) {
            this.currentState = TaskState.FIND;
            return;
        }
        // 打掉附近红石火把(范围处理时候, 不打掉可能会卡主任务失败一直尝试)
        // 缝合改动（所有权仲裁）：被其他活跃任务登记为方案部件的火把不拆——
        // 密集平面下多任务相邻，无差别清场会互删火把（A摆→B拆→A重摆→…），
        // 全员卡在"红石火把未放置"循环直到超时，整片推进停滞
        // 缝合改动（2026-11-14 每拍包纪律）：本拍已被放置包占用 → 破坏延后，方案保留
        if (TaskManager.isPacketKindBlocked(false)) {
            return;
        }
        final BlockPos[] nearbyRedstoneTorch = TaskPlanTools.findPistonNearbyRedstoneTorch(planItem.piston.pos, world);
        for (final BlockPos pos : nearbyRedstoneTorch) {
            if (world.getBlockState(pos).getBlock() instanceof RedstoneTorchBlock
                    && TaskManager.findClaimant(this, pos) == null) {
                InteractionUtils.updateBlockBreakingProgress(pos);
            }
        }
        // 缝合改动（2026-11-14 每拍包纪律）：本拍已发出破坏包（清了火把）→ 放置延后一拍
        if (TaskManager.isPacketKindBlocked(false)) {
            return;
        }
        debug("放置活塞");
        BlockState placeBlockState = Blocks.PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, planItem.piston.facing);
        if (BlockUtils.canPlace(planItem.piston.pos, placeBlockState)) {
            if (planItem.piston.isNeedModify() && !planItem.piston.modify) {
                // 缝合改动（2026-11-14 回退阶段 1）：转头与放置分两拍——同拍会有两个转头包
                //（伪装置位包 + placement 自带包），违反"转头一拍至多一次"纪律；
                // 转头包被拒时同样延后整步
                if (!setModifyLook(planItem.piston)) {
                    return;
                }
                return;   // 转头拍到此为止，下拍放置
            }
            // 缝合改动（L7）：放置未发出时换方案（范围外静默 no-op 不再干等到超时）
            if (!InteractionUtils.placement(planItem.piston.pos, planItem.piston.facing, Items.PISTON, Items.STICKY_PISTON)) {
                this.resetModifyLook();
                this.planItem = null;
                this.currentState = TaskState.FIND;
                return;
            }
            BlockState blockState = world.getBlockState(planItem.piston.pos);
            if (blockState.getBlock() instanceof PistonBaseBlock) {
                world.setBlock(planItem.piston.pos, blockState.setValue(PistonBaseBlock.FACING, planItem.piston.facing), Block.UPDATE_ALL);
            }
            this.addRecycled(planItem.piston.pos);
            if (EngineConfig.getInstance().fast) {
                this.currentState = TaskState.WAIT_GAME_UPDATE;
                this.tickOccupied();
            } else {
                this.setWait(TaskState.WAIT_GAME_UPDATE, 3);
            }
            this.resetModifyLook();
        } else {
            // 缝合改动（H1a）：失败路径清除视角伪装——原版只在放置成功分支复位，
            // canPlace 失败走 FIND 时伪装一直挂着（最长 20gt 自动复位），期间全引擎转头互锁停摆
            this.resetModifyLook();
            this.planItem = null;
            this.currentState = TaskState.FIND;
        }
    }

    private void find() {
        if (this.planItem == null) {
            debug("查找方案");
            // 缝合改动（激活即扫）：每次（重新）认领目标时扫描周围 ±3 的无主引擎残件并清理，
            // 替换原"尝试>3 触发闲时巡逻"的轮询信号——残件与目标的相关性以"刚被认领"为准，
            // 不依赖任务烧尝试次数（find 失败不计数时轮询永不触发，构成自锁）。残件破坏走
            // 服务器确认，本拍方案扫描可能仍看到残件，下拍生效。
            TaskManager.sweepStrayPieces(this);
            // 缝合改动（H10）：背包计数提到方案循环外——原版每方案查 1-2 次全背包
            final int slimeCount = InventoryUtils.getInventoryItemCount(Items.SLIME_BLOCK);
            for (TaskPlan item : planItems) {
                BlockState slimeBlockState = world.getBlockState(item.slimeBlock.pos);
                boolean slimeNeeded = BlockUtils.isReplaceable(slimeBlockState);
                // 缝合改动（材料检查）：需要放置黏液块底座而背包没有 → 方案直接不考虑。
                // 原为 +1000 罚分——缺料时唯一通过几何校验的方案照样被选中，任务空烧
                // 25gt 死循环才轮换（实测 -11980 格因此卡死 36 秒，用户被迫手挖残件）
                if (slimeNeeded && slimeCount < 1) {
                    continue;
                }
                if (item.canInteractWithBlockAt()) {
                    item.slimeBlock.level -= 1;
                } else {
                    item.slimeBlock.level += 1000;
                }
                if (slimeCount < 1) {
                    item.slimeBlock.level += 1000;
                } else if (slimeNeeded) {
                    item.slimeBlock.level += 1;
                } else if (BlockUtils.canSupportCenter(item.slimeBlock.pos, item.slimeBlock.facing)) {
                    item.slimeBlock.level -= 1;
                } else {
                    item.slimeBlock.level += 1000;
                }
                // 缝合改动（H3）：失败记忆降权——记忆中的方案排到队尾而非跳过，优先尝试
                // 其他摆法；全部处于记忆期时仍可重试（消除"初始化即死"空转）。
                // failPenalty 防止 find 每拍重入时重复累计。
                if (TaskManager.isRecentlyFailedPlan(item.piston.pos, item.piston.facing) && !item.piston.failPenalty) {
                    item.piston.level += 50;
                    item.piston.failPenalty = true;
                }
            }
            planItems.sort(Comparator
                    .comparingInt((TaskPlan scheme) -> scheme.level + scheme.piston.level + scheme.redstoneTorch.level + scheme.slimeBlock.level)
            );
            for (TaskPlan item : planItems) {
                if (!item.isWorldValid()) {
                    continue;
                }
                final BlockPos pistonPos = item.piston.pos;
                final Direction pistonFacing = item.piston.facing;
                final BlockPos pistonHeadPos = pistonPos.relative(pistonFacing);
                final BlockState pistonState = world.getBlockState(pistonPos);
                final BlockState pistonHeadState = world.getBlockState(pistonHeadPos);
                // 缝合改动：部件落点在世界高度之外（方块状态为虚空空气，如平面下方的虚空）时否决整个方案——
                // 客户端 canPlace 对虚空空气误判可行，而服务器必然拒绝世界外放置，
                // 任务会陷入"活塞未放置→放置→仍是未放置"的无限重试直到超时，且放弃重喂后
                // 依旧选中同一方案，表现为该基岩永久卡死。
                if (pistonState.getBlock() == Blocks.VOID_AIR
                        || pistonHeadState.getBlock() == Blocks.VOID_AIR
                        || world.getBlockState(item.redstoneTorch.pos).getBlock() == Blocks.VOID_AIR
                        || world.getBlockState(item.slimeBlock.pos).getBlock() == Blocks.VOID_AIR) {
                    continue;
                }
                // 缝合改动（H3）：失败记忆已改为排序降权（见上方方案循环），此处不再硬跳过——
                // 原实现跳过记忆中的方案，配合"记忆期 200gt ≫ 重喂冷却"使单方案基岩
                // 陷入"重喂→全被排除→初始化即死"的空转；降权后换摆法意图保留、硬等待归零
                final BlockState pistonDefaultState = Blocks.PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, pistonFacing);
                final BlockState pistonHeadDefaultState = Blocks.PISTON_HEAD.defaultBlockState().setValue(PistonHeadBlock.FACING, pistonFacing);
                if (!BlockUtils.canPlace(pistonPos, pistonDefaultState) || !BlockUtils.canPlace(pistonHeadPos, pistonHeadDefaultState)) {
                    if (!(pistonState.is(Blocks.PISTON) && pistonHeadState.is(Blocks.PISTON_HEAD))) {
                        continue;
                    }
                }
                final BlockState redstoneTorchState = world.getBlockState(item.redstoneTorch.pos);
                if (!BlockUtils.isReplaceable(redstoneTorchState)) {  // 如果该位置已存在方块
                    // 当前位置方块类型
                    if (!(redstoneTorchState.getBlock() instanceof RedstoneTorchBlock
                            || redstoneTorchState.getBlock() instanceof RedstoneWallTorchBlock
                    )) {
                        continue;
                    }
                }
                if (world.getFluidState(item.redstoneTorch.pos).is(FluidTags.WATER)) {
                    continue;
                }
                if (BlockUtils.canPlace(item.slimeBlock.pos, Blocks.SLIME_BLOCK.defaultBlockState())
                        || BlockUtils.canSupportCenter(item.slimeBlock.pos, item.slimeBlock.facing)) {// 特殊放置方案类型1, 需要检查目标方块是否能能被……充
                    if (item.redstoneTorch.type == 1 && !world.getBlockState(pos).isRedstoneConductor(world, pos)) {
                        continue;
                    }
                    // 如果需要放置底座, 检查粘液块是否充足
                    if (BlockUtils.isReplaceable(world.getBlockState(item.slimeBlock.pos))
                            && slimeCount < 1) {
//                        MessageUtils.setOverlayMessage(FAIL_MISSING_SLIME);
                        continue;
                    }
                    boolean b = true;
                    if (!TaskManager.getInstance().getActiveBlockTasks().isEmpty()) {
                        for (Task task : TaskManager.getInstance().getActiveBlockTasks()) {
                            if (task == null) continue;
                            if (task.planItem == null) continue;
                            if (pos.equals(task.planItem.piston.pos)) {
                                b = false;
                                break;
                            }
                            if (item.piston.pos.equals(task.planItem.piston.pos)) {
                                b = false;
                                break;
                            }
                            if (item.piston.pos.equals(task.planItem.redstoneTorch.pos)) {
                                b = false;
                                break;
                            }
                            // 缝合改动（阶段 0）：对方火把正下方激活我方活塞位的唯一真实向量
                            //（火把强充能其上方一格）。原全向 ±1 拒绝中的横向/上方相邻是安全摆位
                            //（火把不横向激活活塞、QC 不向下触发），不再误杀。
                            if (item.piston.pos.equals(task.planItem.redstoneTorch.pos.relative(Direction.UP))) {
                                b = false;
                                break;
                            }
                            if (item.piston.pos.equals(task.planItem.slimeBlock.pos)) {
                                b = false;
                                break;
                            }

                            if (item.redstoneTorch.pos.equals(task.planItem.piston.pos)) {
                                b = false;
                                break;
                            }
                            // 缝合改动（阶段 0）：我方火把正下方激活对方活塞位的唯一真实向量。
                            // 同上，横向/上方相邻不再误杀。
                            if (item.redstoneTorch.pos.equals(task.planItem.piston.pos.relative(Direction.DOWN))) {
                                b = false;
                                break;
                            }
                            if (item.redstoneTorch.pos.equals(task.planItem.redstoneTorch.pos)) {
                                b = false;
                                break;
                            }
                            if (item.redstoneTorch.pos.equals(task.planItem.slimeBlock.pos)) {
                                b = false;
                                break;
                            }


                            if (item.slimeBlock.pos.equals(task.planItem.piston.pos)) {
                                b = false;
                                break;
                            }
                            if (item.slimeBlock.pos.equals(task.planItem.redstoneTorch.pos)) {
                                b = false;
                                break;
                            }

                            if (item.piston.pos.relative(item.piston.facing).equals(task.planItem.piston.pos)) {
                                b = false;
                                break;
                            }
                            if (item.piston.pos.relative(item.piston.facing).equals(task.planItem.redstoneTorch.pos)) {
                                b = false;
                                break;
                            }
                            if (item.piston.pos.relative(item.piston.facing).equals(task.planItem.slimeBlock.pos)) {
                                b = false;
                                break;
                            }
                            // 缝合改动（阶段 0）：传导查——我方火把强充能其上方一格的红石导体
                            //（基岩/黏液块/石头，按 Block 缓存判定），导体会：
                            //   ① 激活与其面相邻的对方活塞（距离 2 传导，原矩阵 ±1 直查漏防）；
                            //   ② 熄灭附着其上的对方火把（对方火把底座被充能=火把必灭）。
                            // 一条规则覆盖"火把上方=对方黏液底座 / 对方目标基岩 / 地形"三个向量。
                            // 只查对方任务（task），我方活塞贴我方目标/导体是设计意图不受影响。
                            final BlockPos conductorPos = item.redstoneTorch.pos.above();
                            if (BlockUtils.isRedstoneConductor(world.getBlockState(conductorPos), conductorPos)) {
                                for (Direction direction : Direction.values()) {
                                    if (task.planItem.piston.pos.equals(conductorPos.relative(direction))) {
                                        b = false;
                                        break;
                                    }
                                }
                                if (b && task.planItem.slimeBlock.pos.equals(conductorPos)) {
                                    b = false;
                                }
                            }
                            if (!b) {
                                break;
                            }
                        }
                    }
                    if (TaskManager.getInstance().isBedrockMinerFeatureEnable() && item.redstoneTorch.type == 1) {
                        continue;
                    }
                    if (b) {
                        this.planItem = item;
                        break;
                    }
                }
            }
        }
        if (this.planItem == null) {
            this.currentState = TaskState.FAIL;
            MessageUtils.setOverlayMessage(Component.literal(I18n.HANDLE_SEEK.getString().replace("%BlockPos%", pos.toShortString())));
        } else {
            this.debug("目标: %s", pos);
            this.debug("方案: %s", this.planItem.direction);
            this.debug("活塞: %s", this.planItem.piston);
            this.debug("底座: %s", this.planItem.slimeBlock);
            this.debug("红石火把: %s", this.planItem.redstoneTorch);
            this.currentState = TaskState.WAIT_GAME_UPDATE;
        }
    }

    private void recycledItems() {
        // 缝合改动（2026-11-14 每拍包纪律）：回收全是破坏类包——本拍已被放置包占用时整拍延后
        if (TaskManager.isPacketKindBlocked(false)) {
            return;
        }
        // 缝合改动（提速）：原版每拍只回收队头 1 个元素，3 个部件要 5-6 拍（每部件"发包→服务器
        // 确认变可替换→移除"2 拍），占任务生命周期约 65%。秒破回收走 START+STOP 独立包、
        // 不写 gameMode 破坏状态（execute() 同拍连拆多个火把已验证该模式），故单拍最多连发
        // 3 个秒破回收；慢破/移动活塞即停，保持原版节奏与互扰面。
        int batchLimit = 3;
        while (!recycledQueue.isEmpty() && batchLimit-- > 0) {
            BlockPos blockPos = recycledQueue.peek();
            if (blockPos == null) {
                recycledQueue.remove();
                return;
            }
            BlockState blockState = world.getBlockState(blockPos);
            if (blockState.is(Blocks.MOVING_PISTON)) {
                return;   // 活塞动画等待（原版语义：队头是移动活塞则本拍停）
            }
            // 缝合改动（所有权仲裁）：该位置被其他活跃任务的方案登记时不得拆毁，
            // 否则与对方"保持/重摆自己的部件"形成永久拉锯（实测卡死根因）。
            // 仲裁：年长任务让路（本拍停、元素留在队首等对方了结）；对方更年轻则照常拆。
            // 等待有界：对方要么持续推进到 COMPLETE 被逐出活跃队列，要么超范围被直接丢弃
            //（缓存轮换已移除，原 H9"失联 20gt 兜底"随之失去载体）
            Task claimant = TaskManager.findClaimant(this, blockPos);
            if (claimant != null && claimant.taskId < this.taskId) {
                return;
            }
            debug("任务物品正在回收: (%s) --> %s", blockPos.toShortString(), blockState.getBlock().getName().getString());
            if (blockState.getBlock().defaultDestroyTime() < 0) {
                recycledQueue.remove();
                continue;
            }
            boolean instant = BlockUtils.canInstantlyMineBlock(blockState);
            if (!instant) {
                this.requestPickaxe = true;
                InventoryUtils.autoSwitch(blockState);
            } else {
                this.requestPickaxe = false;
            }
            InteractionUtils.updateBlockBreakingProgress(blockPos, false);
            if (BlockUtils.isReplaceable(blockState)) {
                recycledQueue.remove();
                if (blockPos.equals(lastRecyclePeek)) {
                    lastRecyclePeek = null;
                    recycleStuckTicks = 0;
                }
            } else if (instant) {
                // 缝合改动（幽灵方块清理）：秒破发包后连续多拍仍是部件本体 = 客户端幽灵方块
                // （本地 setBlock 预测与服务端不一致，服务器无此方块，START+STOP 永远无效）。
                // 不处理会堵死 FIFO 队列，身后所有部件都无法回收——即"破完基岩后某些活塞不挖掉"。
                // 连续 GHOST_CLEAR_TICKS 拍未消失则客户端强制置空气（部件是我们自己刚摆的，
                // 服务端若真有也早该被秒破包打掉了）。
                if (blockPos.equals(lastRecyclePeek)) {
                    if (++recycleStuckTicks >= GHOST_CLEAR_TICKS + confirmationDelay) {
                        debug("回收疑似幽灵方块, 客户端强制清除: (%s)", blockPos.toShortString());
                        world.removeBlock(blockPos, false);
                        recycledQueue.remove();
                        lastRecyclePeek = null;
                        recycleStuckTicks = 0;
                        continue;
                    }
                } else {
                    lastRecyclePeek = blockPos;
                    recycleStuckTicks = 1;
                }
            }
            if (!instant) {
                // 非秒破：保持原版单元素慢破节奏，本拍到此为止
                if (!recycledQueue.isEmpty()) {
                    this.tickOccupied();
                }
                return;
            }
            // 秒破：不立即移除（等服务器确认变可替换再删，避免部件丢失），批内继续下一个
        }
        if (recycledQueue.isEmpty()) {
            debug("任务物品回收已完成");
            // 缝合改动（H12）：回收收尾后目标仍在（如总限强制收尾、失败重试路径）也要登记放弃——
            // 原版此路径不发 give-up，失败位拿不到短重试冷却与失败记忆
            notifyGiveUpIfTargetIntact();
            if (retry) {
                currentState = TaskState.RETRY;
            } else {
                currentState = TaskState.COMPLETE;
            }
            this.tickOccupied();
        }
    }

    private void execute() {
        if (executed || player == null || planItem == null) {
            return;
        }
        this.updateStates();    // 执行前强制再确认一下条件是否充足了
        if (this.currentState != TaskState.EXECUTE) {
            debug("条件不充足，等待更新");
            this.currentState = TaskState.WAIT_GAME_UPDATE;
            this.tickOccupied();
            return;
        }
        if (!executeModify && planItem.direction.getAxis().isHorizontal()) {
            // 缝合改动（2026-11-14 回退阶段 1 保留）：转头一拍一次纪律——转头包被拒延后整步
            if (!this.setModifyLook(planItem.direction.getOpposite())) {
                return;
            }
            this.executeModify = true;
            return;
        } else {
            // 切换到工具
            if (!BlockUtils.canInstantlyMineBlock(world.getBlockState(planItem.piston.pos))) {
                InventoryUtils.autoSwitch(world.getBlockState(planItem.piston.pos));
                this.requestPickaxe = true;
                this.setWait(TaskState.EXECUTE, 1);
                return;
            } else {
                this.requestPickaxe = false;
            }
            // 缝合改动（2026-11-19 回滚 11-14 组合拳两拍拆分）：断电→拆活塞→重摆活塞恢复
            // 上游原版同拍连续发出。破基岩 glitch 依赖"拆活塞+重摆"在服务器同一 tick 的
            // 方块更新竞态（同 tick 移除→放置）；拆成两拍后竞态窗口消失，活塞照摆照收、
            // 状态机每步"正常"，但基岩永不破坏（实测整场零破坏）。"上游非快速模式即为
            // 跨拍组合拳"系误判——上游 setWait 从不在组合拳内部。
            // 组合拳整体豁免每拍包纪律（同拍破坏+放置 = 上游原行为）；其余路径
            //（放置步/回收/清扫）保留一拍一种纪律，其被拒仅慢一拍无伤害。
            // 打掉附近红石火把（所有权仲裁：不拆其他任务的方案火把）
            final BlockPos[] nearbyRedstoneTorch = TaskPlanTools.findPistonNearbyRedstoneTorch(planItem.piston.pos, world);
            for (final BlockPos pos : nearbyRedstoneTorch) {
                if (world.getBlockState(pos).getBlock() instanceof RedstoneTorchBlock
                        && TaskManager.findClaimant(this, pos) == null) {
                    InteractionUtils.updateBlockBreakingProgressCombo(pos);
                }
            }
            if (world.getBlockState(planItem.redstoneTorch.pos).getBlock() instanceof RedstoneTorchBlock) {
                InteractionUtils.updateBlockBreakingProgressCombo(planItem.redstoneTorch.pos);
            }
            InteractionUtils.updateBlockBreakingProgressCombo(planItem.piston.pos);
            InteractionUtils.placement2Combo(planItem.piston.pos, planItem.direction.getOpposite(), Items.PISTON, Items.STICKY_PISTON);
            this.addRecycled(planItem.piston.pos);
            if (this.executeModify) {
                this.resetModifyLook();
            }
            this.requestPickaxe = false;
            this.executed = true;
            this.executeTick = this.tickTotalCount;
            this.tickOccupied();
        }
        this.currentState = TaskState.WAIT_GAME_UPDATE;
    }

    private void waitCustom() {
        if (--this.tickWaitMax <= 0) {
            this.currentState = this.nextState == null ? TaskState.WAIT_GAME_UPDATE : this.nextState;
            this.tickWaitMax = 0;
            this.debug("等待已结束, 状态设置为: %s", this.currentState);
        } else {
            ++this.ticksTotalMax;
            ++this.ticksTimeoutMax;
            this.tickOccupied();
            this.debug("剩余等待TICK: %s", tickWaitMax);
        }
    }

    private void updateStates() {
        BlockState target = world.getBlockState(pos);
        if (!target.is(block)) {
            this.currentState = TaskState.RECYCLED_ITEMS;
            this.debugUpdateStates("目标不存在");
            // 缝合改动（P4）：目标已破回调（只发一次）——打印机喂队侧借此解除该位及邻位冷却
            if (!this.targetBrokenNotified) {
                this.targetBrokenNotified = true;
                if (TaskManager.onTaskComplete != null) {
                    TaskManager.onTaskComplete.accept(this.pos);
                }
            }
            this.tickOccupied();
            return;
        }
        if (!EngineConfig.getInstance().isAllowState(target)) {
            this.retry = false;
            this.currentState = TaskState.RECYCLED_ITEMS;
            this.tickOccupied();
            return;
        }
        if (this.planItem == null) {
            this.currentState = TaskState.FIND;
            this.debugUpdateStates("没有正在执行的放置方案, 准备查找可执行方案");
            return;
        }
        if (world.getBlockState(planItem.piston.pos).is(Blocks.MOVING_PISTON)) {
            this.debugUpdateStates("活塞正在移动");
            this.tickOccupied();
            return;
        }
        if (!this.executed) {
            debugUpdateStates("任务未执行过");

            if (!canInteractWithBlockAt()) {
                this.debugUpdateStates("当前放置方案不在交互范围内, 准备重新选择任务");
                this.currentState = TaskState.FIND;
                this.tickOccupied();
                return;
            }

            // 活塞
            if (BlockUtils.isReplaceable(world.getBlockState(this.planItem.piston.pos))) {
                this.debugUpdateStates("[%s] [%s] 活塞未放置且该位置可放置物品,设置放置状态", this.planItem.piston.pos.toShortString(), this.planItem.piston.facing);
                this.currentState = TaskState.PLACE_PISTON;
                return;
            }

            BlockPos pistonHeadPos = planItem.piston.pos.relative(planItem.piston.facing);
            if (world.getBlockState(planItem.piston.pos).getBlock() instanceof PistonBaseBlock) {
                // 缝合改动（所有权仲裁）：活塞位被其他活跃任务登记为自己的部件时本方案已过期，
                // 重新找方案——否则会把对方的活塞当自己的去执行/回收（与回收逻辑互相拉锯）
                Task claimant = TaskManager.findClaimant(this, this.planItem.piston.pos);
                if (claimant != null) {
                    this.debugUpdateStates("[%s] 活塞位被任务%s占用, 本方案过期, 重新查找方案",
                            this.planItem.piston.pos.toShortString(), Long.toUnsignedString(claimant.taskId));
                    this.planItem = null;
                    this.currentState = TaskState.FIND;
                    return;
                }
                if (!world.getBlockState(this.planItem.piston.pos).hasProperty(PistonBaseBlock.EXTENDED)
                        && world.getBlockState(pistonHeadPos).getBlock() instanceof PistonHeadBlock) {
                    return;
                }
            }


//            if (world.getBlockState(this.planItem.piston.pos).getBlock() instanceof PistonBaseBlock) {
//                if (world.getBlockState(this.planItem.piston.pos).get(PistonBaseBlock.FACING) != this.planItem.piston.facing) {
//                    this.debugUpdateStates("[%s] [%s] 活塞已放置, 但放置方向不正确", this.planItem.piston.pos.toShortString(), this.planItem.piston.facing);
//                    this.currentState = TaskState.FAIL;
//                    return;
//                }
//            }
            // 底座
            if (BlockUtils.isReplaceable(world.getBlockState(this.planItem.slimeBlock.pos))) {
                this.debugUpdateStates("[%s] [%s] 底座未放置且该位置可放置物品,设置放置状态", this.planItem.slimeBlock.pos.toShortString(), this.planItem.slimeBlock.facing);
                this.currentState = TaskState.PLACE_SLIME_BLOCK;
                return;
            }
            if (!BlockUtils.canSupportCenter(this.planItem.slimeBlock.pos, this.planItem.slimeBlock.facing)) {
                this.debugUpdateStates("[%s] [%s] 底座已放置, 但不是完整的方块", this.planItem.slimeBlock.pos.toShortString(), this.planItem.slimeBlock.facing);
                this.currentState = TaskState.FAIL;
                return;
            }
            // 红石火把
            if (BlockUtils.isReplaceable(world.getBlockState(this.planItem.redstoneTorch.pos))) {
                this.debugUpdateStates("[%s] [%s] 红石火把未放置且该位置可放置物品,设置放置状态", this.planItem.redstoneTorch.pos.toShortString(), this.planItem.redstoneTorch.facing);
                this.currentState = TaskState.PLACE_REDSTONE_TORCH;
                return;
            }
//            if (world.getBlockState(this.planItem.redstoneTorch.pos).getBlock() instanceof RedstoneTorchBlock) {
//                boolean b = false;
//                if (world.getBlockState(this.planItem.redstoneTorch.pos).getBlock() instanceof WallRedstoneTorchBlock) {
//                    if (world.getBlockState(this.planItem.redstoneTorch.pos).get(WallRedstoneTorchBlock.FACING) != this.planItem.redstoneTorch.facing) {
//                        b = true;
//                    }
//                } else if (this.planItem.redstoneTorch.facing != Direction.UP) {
//                    b = true;
//                }
//                if (b) {
//                    this.debugUpdateStates("[%s] [%s] 红石火把已放置, 但放置状态与方案不一致", this.planItem.redstoneTorch.pos.toShortString(), this.planItem.redstoneTorch.facing);
//                    this.currentState = TaskState.FAIL;
//                }
//            }
            if (world.getBlockState(this.planItem.piston.pos).getBlock() instanceof PistonBaseBlock) {
                if (world.getBlockState(this.planItem.piston.pos).hasProperty(PistonBaseBlock.EXTENDED)) {
                    this.debugUpdateStates("[%s] [%s] 条件已充足, 准备开始尝试", this.planItem.piston.pos.toShortString(), this.planItem.piston.facing);
                    this.currentState = TaskState.EXECUTE;
                    return;
                }
            }
            // 无法确认状态, 独占等待更新
            this.debugUpdateStates("？？？");
            this.tickOccupied();
        } else if (this.tickTotalCount - this.executeTick >= comboConfirmationTicks()) {
            // 缝合改动：组合拳已执行但目标仍在 → 不等 25gt 超时，6gt 后立即重试组合
            // （重置 executed 并重新找方案；旧方案部件在回收队列里，重新执行时按位复用）
            this.debugUpdateStates("组合拳后目标仍在, 快速重试");
            this.comboRetries++;
            this.executed = false;
            this.executeModify = false;
            this.executeTick = -1;
            this.planItem = null;
            this.currentState = TaskState.FIND;
            this.tickOccupied();
        }
    }

    private int comboConfirmationTicks() {
        return COMBO_RETRY_TICKS + confirmationDelay
                + (confirmationDelay > 0 ? Math.min(8, comboRetries * 2) : 0);
    }

    private void init() {
        // 缝合改动：原"逐邻位清活塞"循环删除——残件清理统一由 find() 入口的
        // sweepStrayPieces 承担（±3 全部件类型、归属判定更保守：连其他任务的回收队列一起
        // 保护；且原循环在邻位被其他任务占用时会整体早退、阻塞整个 init，清扫只跳过该位置）
        // 缝合改动：手动/打印机接管两种模式都给 1 次引擎内重试。
        // 原版仅手动模式（featureEnable=true）重试；打印机接管（featureEnable=false）下
        // 任务一次失败即 COMPLETE，只能等打印机 400gt 冷却后重喂——
        // 多基岩平面场景表现为"放置活塞后卡住、反复拆装不推进"。
        this.retryCountMax = 1;
        this.nextState = null;
        this.tickTotalCount = 0;
        this.confirmationDelay = EngineConfig.getInstance().extraConfirmationTicks();
        this.ticksTotalMax = 100 + this.confirmationDelay * 3;
        this.ticksTimeoutMax = 25 + this.confirmationDelay;
        this.tickWaitMax = 0;
        this.lastProgressTick = 0;
        this.comboRetries = 0;
        this.targetBrokenNotified = false;
        this.planItem = null;
        this.recycledQueue.clear();
        this.lastRecyclePeek = null;
        this.recycleStuckTicks = 0;
        this.executed = false;
        this.requestPickaxe = false;
        this.recycled = false;
        this.timeout = false;
        this.currentState = TaskState.WAIT_GAME_UPDATE;
        this.retry = false;
        this.find();
    }

    private void debug(String var1, Object... var2) {
        // 缝合改动（L3）：开关关闭时跳过格式化（原版 String.format 在参数求值时无条件执行）
        if (!Debug.isEnabled()) {
            return;
        }
        Debug.write("[{}/{}] [{}:{}/{}] [{} -> {}] {}",
                retryCount, retryCountMax,
                tickTotalCount, tickInternalCount, ticksTotalMax,
                lastState, currentState,
                String.format(var1, var2));
    }

    private void debugUpdateStates(String var1, Object... var2) {
        // 缝合改动（L3）：同上
        if (!Debug.isEnabled()) {
            return;
        }
        Debug.write("[{}/{}] [{}:{}/{}] [{} -> {}] [状态更新] {}",
                retryCount, retryCountMax,
                tickTotalCount, tickInternalCount, ticksTotalMax,
                lastState, currentState,
                String.format(var1, var2));
    }

    private void addRecycled(BlockPos pos) {
        if (!recycledQueue.contains(pos)) {
            recycledQueue.add(pos);
        }
    }

    public boolean isRequestPickaxe() {
        return requestPickaxe;
    }

    /**
     * 任务放弃（COMPLETE）但目标基岩仍在时通知外部（缝合改动）：
     * 打印机喂队侧把该格位的入队冷却缩短，避免"失败→长冷却→再失败"的
     * 20 秒级僵局（此前用户实测表现为"卡住不肯破，重启打印机才恢复"）。
     * 缝合改动（P2）：公开——TaskManager 整批清除残留 pending 任务前也须登记放弃。
     */
    public void notifyGiveUpIfTargetIntact() {
        if (this.world != null && this.world.getBlockState(this.pos).is(this.block)) {
            // 失败记忆：记下本次方案的活塞位+朝向，让后续任务（含重喂的新任务）轮换摆法
            TaskManager.rememberFailedPlan(
                    this.planItem != null ? this.planItem.piston.pos : null,
                    this.planItem != null ? this.planItem.piston.facing : null);
            if (TaskManager.onTaskGiveUp != null) {
                TaskManager.onTaskGiveUp.accept(this.pos);
            }
        }
    }

    public boolean isComplete() {
        // 缝合改动（H12）：总限到期后给回收收尾留宽限（原版到期即判完成，未回收部件连任务一起弃）
        return currentState == TaskState.COMPLETE || tickTotalCount >= ticksTotalMax + RECYCLE_GRACE_TICKS;
    }

    public TaskState getCurrentState() {
        return currentState;
    }

    /** 清除切镐请求（缝合改动：任务走远被丢弃时必须清——否则 RP 门把其他任务永久跳过） */
    public void resetRequestPickaxe() {
        this.requestPickaxe = false;
    }

    public boolean isNeedModify() {
        if (this.planItem != null) {
            return this.planItem.piston.isNeedModify() || this.planItem.redstoneTorch.isNeedModify();
        }
        return false;
    }
}