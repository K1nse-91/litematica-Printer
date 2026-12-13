package me.aleksilassila.litematica.printer.printer.zxy.utils;

import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.selection.AreaSelection;
import fi.dy.masa.litematica.selection.Box;
import me.aleksilassila.litematica.printer.I18n;
import me.aleksilassila.litematica.printer.config.Configs;
import me.aleksilassila.litematica.printer.printer.PrinterBox;
import me.aleksilassila.litematica.printer.printer.zxy.inventory.InventoryUtils;
import me.aleksilassila.litematica.printer.utils.MessageUtils;
import me.aleksilassila.litematica.printer.utils.ModUtils;
import me.aleksilassila.litematica.printer.utils.PinYinSearchUtils;
import me.aleksilassila.litematica.printer.utils.PlayerUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundContainerSlotStateChangedPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.monster.Shulker;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.CrafterMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.*;

//#if MC >= 12102
import net.minecraft.world.level.chunk.status.ChunkStatus;
//#else
//$$ import net.minecraft.world.level.chunk.ChunkStatus;
//#endif

import static net.minecraft.world.level.block.ShulkerBoxBlock.FACING;

public class ZxyUtils {
    private static final Minecraft client = Minecraft.getInstance();

    public static String syncInventoryId = "syncInventory";

    public static LinkedHashSet<BlockPos> syncPosList = new LinkedHashSet<>();
    public static ArrayList<ItemStack> targetBlockInv;
    /** 源为合成器时记录其禁用槽位（9 格，isSlotDisabled 快照）；非合成器为 null */
    public static boolean[] targetDisabledSlots;
    /**
     * case 1/3 挂起标记：两者都在「容器内容包」到达时被触发，而菜单的 dataSlots
     * （合成器禁用位）随同一批包到达且排在内容包之后——立即读会拿到全 0 的禁用位。
     * 挂起一 tick 由 {@link #tick()} 补跑，届时 dataSlots 已全部生效。
     */
    static boolean syncDeferred = false;
    /**
     * 一次性内容包触发标志：case 1 起手与 case 2 每次开箱时置位，由
     * {@link #consumeContentTrigger()} 在第一个匹配 containerId 的容器内容包到达时消费。
     * 1.21.11 容器点击带 stateId：背包被捡拾等被动过时服务端会整箱全量重发（SetContent），
     * 若全量包反复再入 {@link #syncInv()} 会形成「点击 → 重发 → 再入 → 再点击」的风暴
     * （向容器丢出的多余物品被玩家捡回时正是这种自续风暴）。case 1/3 的实际执行
     * 本来就由 {@link #tick()} 的 syncDeferred 心跳驱动，只认每个箱子的第一个内容包即可，
     * 之后的全量重发包一律忽略——stateId 由原版 SetSlot/SetContent 处理自动追平，
     * 背包安静下来后点击照常满速匹配。
     */
    static boolean awaitingContent = false;
    public static int num = 0;
    static BlockPos blockPos = null;
    //同步失败的容器计数，连续失败达到上限后放弃该容器
    static final Map<BlockPos, Integer> syncFailCount = new HashMap<>();
    //num==3 等待容器内容超时计数（游戏刻）
    static int syncFailNumTime = 0;
    /**
     * 本游戏刻剩余的点击包预算，见 {@link Configs.Special#SYNC_PACKET_LIMIT}。
     * 原版「一次点击 = 一个包」且不做节流，整箱同步会在一刻内集中发出上百个包，
     * 每个包还带全槽位快照，集中发出既卡客户端又可能触发服务端全量重发。
     */
    static int packetBudget = 0;
    /** packetBudget 所属的游戏刻号：网络包回调可能早于/晚于玩家 tick，用刻号判定才能保证每刻只发一份额度 */
    static long packetBudgetTick = Long.MIN_VALUE;
    static Set<BlockPos> highlightPosList = new LinkedHashSet<>();
    static Map<ItemStack, Integer> targetItemsCount = new HashMap<>();
    static Map<ItemStack, Integer> playerItemsCount = new HashMap<>();

    private static void getReadyColor() {
        HighlightBlockRenderer.createHighlightBlockList(syncInventoryId, Configs.Special.SYNC_INVENTORY_COLOR);
        highlightPosList = HighlightBlockRenderer.getHighlightBlockPosList(syncInventoryId);
    }

    public static void startOrOffSyncInventory() {
        getReadyColor();
        if (client.hitResult != null && client.hitResult.getType() == HitResult.Type.BLOCK && syncPosList.isEmpty()) {
            BlockPos pos = ((BlockHitResult) client.hitResult).getBlockPos();
            BlockState blockState = client.level.getBlockState(pos);
            Block block = null;
            if (client.level != null) {
                block = client.level.getBlockState(pos).getBlock();
                BlockEntity blockEntity = client.level.getBlockEntity(pos);
                boolean isInventory = InventoryUtils.isInventory(client.level, pos);
                try {
                    if ((isInventory && blockState.getMenuProvider(client.level, pos) == null) ||
                            (blockEntity instanceof ShulkerBoxBlockEntity entity &&
                                    //#if MC > 12103
                                    !client.level.noCollision(Shulker.getProgressDeltaAabb(1.0F, blockState.getValue(FACING), 0.0F, 0.5F, Vec3.atBottomCenterOf(pos)).move(pos).deflate(1.0E-6)) &&
                                    //#elseif MC <= 12103 && MC > 12004
                                    //$$ !client.level.noCollision(Shulker.getProgressDeltaAabb(1.0F, blockState.getValue(FACING), 0.0F, 0.5F).move(pos).deflate(1.0E-6)) &&
                                    //#elseif MC <= 12004
                                    //$$ !client.level.noCollision(Shulker.getProgressDeltaAabb(blockState.getValue(FACING), 0.0f, 0.5f).move(pos).deflate(1.0E-6)) &&
                                    //#endif
                                    entity.getAnimationStatus() == ShulkerBoxBlockEntity.AnimationStatus.CLOSED)) {
                        MessageUtils.setOverlayMessage(I18n.INVENTORY_SYNC_CONTAINER_CANNOT_OPEN.getName());
                    } else if (!isInventory) {
                        MessageUtils.setOverlayMessage(I18n.INVENTORY_SYNC_NOT_CONTAINER.getName());
                        return;
                    }
                } catch (Exception e) {
                    MessageUtils.setOverlayMessage(I18n.INVENTORY_SYNC_NOT_CONTAINER.getName());
                    return;
                }
            }
            String blockName = BuiltInRegistries.BLOCK.getKey(block).toString();
            syncPosList.addAll(filterBlocksByName(blockName));
            if (!syncPosList.isEmpty()) {
                if (client.player == null) return;
                client.player.closeContainer();
                if (!openInv(pos, false)) {
                    syncPosList = new LinkedHashSet<>();
                    return;
                }
                highlightPosList.addAll(syncPosList);
                ModUtils.closeScreen++;
                num = 1;
                awaitingContent = true;
            }
        } else if (!syncPosList.isEmpty()) {
            syncPosList.forEach(highlightPosList::remove);
            syncPosList = new LinkedHashSet<>();
            if (client.player != null) client.player.clientSideCloseContainer();
            num = 0;
            awaitingContent = false;
            MessageUtils.setOverlayMessage(I18n.INVENTORY_SYNC_CANCELLED.getName());
        }
    }

    public static boolean openInv(BlockPos pos, boolean ignoreThePrompt) {
        if (client.player != null && !PlayerUtils.canInteracted(pos)) {
            if (!ignoreThePrompt)
                MessageUtils.setOverlayMessage(I18n.INVENTORY_SYNC_TOO_FAR.getName());
            return false;
        }
        if (client.gameMode != null) {
            //#if MC < 11904
            //$$ client.gameMode.useItemOn(client.player, client.level, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(pos), Direction. DOWN, pos, false));
            //#else
            client.gameMode.useItemOn(client.player, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(pos), Direction.DOWN, pos, false));
            //#endif
            return true;
        } else return false;
    }

    public static void itemsCount(Map<ItemStack, Integer> itemsCount, ItemStack itemStack) {
        // 判断是否存在可合并的键
        Optional<Map.Entry<ItemStack, Integer>> entry = itemsCount.entrySet().stream()
                .filter(e -> ItemStack.isSameItemSameComponents(e.getKey(), itemStack))
                .findFirst();

        if (entry.isPresent()) {
            // 更新已有键对应的值
            Integer count = entry.get().getValue();
            count += itemStack.getCount();
            itemsCount.put(entry.get().getKey(), count);
        } else {
            // 添加新键值对
            itemsCount.put(itemStack, itemStack.getCount());
        }
    }

    public static void syncInv() {
        ensurePacketBudget();
        switch (num) {
            case 1 -> {
                if (!syncDeferred) {
                    syncDeferred = true; // 挂起一 tick 等 dataSlots 到齐，见 tick() 补跑
                    return;
                }
                syncDeferred = false;
                //按下热键后记录看向的容器 开始同步容器 只会触发一次
                targetBlockInv = new ArrayList<>();
                targetItemsCount = new HashMap<>();
                targetDisabledSlots = null;
                if (client.player != null && !client.player.containerMenu.equals(client.player.inventoryMenu)) {
                    // 合成器：记录源禁用槽位。原版约束"只有空槽可禁用"→ 禁用槽必为空，目标端可复现；
                    // dataSlots 已随上一批包生效，此刻读取即为服务端当前值。
                    // 「同步合成器」关闭时不读禁用位（目标端也就不会做状态对齐）
                    if (client.player.containerMenu instanceof CrafterMenu crafterMenu
                            && Configs.Special.SYNC_INVENTORY_CRAFTER.getBooleanValue()) {
                        boolean[] disabled = new boolean[9];
                        for (int i = 0; i < disabled.length; i++) {
                            disabled[i] = crafterMenu.isSlotDisabled(i);
                        }
                        targetDisabledSlots = disabled;
                    }
                    for (int i = 0; i < client.player.containerMenu.slots.get(0).container.getContainerSize(); i++) {
                        ItemStack copy = client.player.containerMenu.slots.get(i).getItem().copy();
                        itemsCount(targetItemsCount, copy);
                        targetBlockInv.add(copy);
                    }
                    //上面如果不使用copy()在关闭容器后会使第一个元素号变该物品成总数 非常有趣...
                    client.player.closeContainer();
//                    System.out.println("!!!1 "+targetBlockInv.get(0).getCount());
                    num = 2;
                } else {
                    // 源容器在挂起期间被关闭：放弃本次同步（避免 num 卡在 1）
                    syncPosList.forEach(highlightPosList::remove);
                    syncPosList = new LinkedHashSet<>();
                    num = 0;
                    awaitingContent = false;
                }
            }
            case 2 -> {
                //打开列表中的容器 只要容器同步列表不为空 就会一直执行此处
                if (client.player == null) return;
                playerItemsCount = new HashMap<>();
                MessageUtils.setOverlayMessage(I18n.INVENTORY_SYNC_REMAINING.getName(syncPosList.size()));
                if (!client.player.containerMenu.equals(client.player.inventoryMenu)) return;
                NonNullList<Slot> slots = client.player.inventoryMenu.slots;
                slots.forEach(slot -> itemsCount(playerItemsCount, slot.getItem()));

                // 快捷潜影盒适配：目标容器要填的物品背包不够、潜影盒里有 → 先开盒取货，本刻暂停同步
                if (tryQuickShulkerRefill(client.player)) {
                    return;
                }

                if (Configs.Special.SYNC_INVENTORY_CHECK.getBooleanValue() && !targetItemsCount.entrySet().stream()
                        .allMatch(target -> playerItemsCount.entrySet().stream()
                                .anyMatch(player ->
                                        ItemStack.isSameItemSameComponents(player.getKey(), target.getKey()) && target.getValue() <= player.getValue())))
                    return;

                // 失败重试容器暂存，循环结束后统一加回，避免迭代中修改 syncPosList 触发 CME
                List<BlockPos> retryPositions = new ArrayList<>();
                Iterator<BlockPos> iterator = syncPosList.iterator();
                while (iterator.hasNext()) {
                    BlockPos pos = iterator.next();
                    if (!openInv(pos, true)) {
                        iterator.remove();
                        // 超距容器：无法打开但不应放弃，保留等待玩家靠近（避免误报同步完成）
                        if (client.player != null && !PlayerUtils.canInteracted(pos)) {
                            retryPositions.add(pos);
                            continue;
                        }
                        //打开失败（如距离过远），移到队尾稍后再试，连续失败则放弃该容器
                        int failCount = syncFailCount.getOrDefault(pos, 0) + 1;
                        if (failCount >= 5) {
                            syncFailCount.remove(pos);
                            highlightPosList.remove(pos);
                            MessageUtils.setOverlayMessage(I18n.INVENTORY_SYNC_CONTAINER_CANNOT_OPEN.getName());
                        } else {
                            syncFailCount.put(pos, failCount);
                            retryPositions.add(pos);
                        }
                        continue;
                    }
                    syncFailCount.remove(pos);
                    ModUtils.closeScreen++;
                    blockPos = pos;
                    num = 3;
                    awaitingContent = true; // 等这个箱子的第一个内容包再触发 case 3
                    break;
                }
                syncPosList.addAll(retryPositions);
                if (syncPosList.isEmpty()) {
                    num = 0;
                    MessageUtils.setOverlayMessage(I18n.INVENTORY_SYNC_COMPLETE.getName());
                }
            }
            case 3 -> {
                // 快捷潜影盒取货中：此时打开的菜单可能是潜影盒而不是目标容器，暂停等取货完成
                if (InventoryUtils.isOpenHandler) {
                    return;
                }
                if (!syncDeferred) {
                    syncDeferred = true; // 挂起一 tick：目标的合成器禁用位 dataSlots 尚未到齐
                    return;
                }
                syncDeferred = false;
                //开始同步 在打开容器后触发
                AbstractContainerMenu sc = client.player.containerMenu;
                if (sc.equals(client.player.inventoryMenu)) return;
                int size = Math.min(targetBlockInv.size(), sc.slots.get(0).container.getContainerSize());

                // 合成器：先同步禁用槽位状态，再同步物品。原版约束"只有空槽可切换状态"（禁用/启用皆是）：
                // ① 快照要求启用的禁用槽 → 直接解禁（禁用槽必为空，恒合法）；
                // ② 快照要求禁用的启用槽 → 槽内非空则先整组 THROW 清空（同步口径：对不上就扔），再禁用。
                // 状态对齐后物品对齐才不会撞上 CrafterSlot.mayPlace（禁用槽拒绝放置）
                CrafterMenu crafterMenu = sc instanceof CrafterMenu m && targetDisabledSlots != null ? m : null;
                // 预算用尽：合成器阶段整段留到下一刻重跑（该阶段靠 isSlotDisabled/槽内容重判，幂等）
                if (crafterMenu != null && packetBudget <= 0) {
                    deferRestOfPass();
                    return;
                }
                if (crafterMenu != null) {
                    for (int i = 0; i < 9; i++) {
                        boolean wantDisabled = targetDisabledSlots[i];
                        if (!wantDisabled && crafterMenu.isSlotDisabled(i)) {
                            setCrafterSlotState(crafterMenu, i, true); // 解禁（槽必空，恒合法）
                        } else if (wantDisabled && !crafterMenu.isSlotDisabled(i)
                                && !sc.slots.get(i).getItem().isEmpty()) {
                            // 清空待禁用槽（整组扔出，与物品对齐的"不同直接扔出"同口径）
                            syncClick(sc.containerId, i, 1, ClickType.THROW);
                        }
                    }
                    for (int i = 0; i < 9; i++) {
                        if (targetDisabledSlots[i] && !crafterMenu.isSlotDisabled(i)) {
                            setCrafterSlotState(crafterMenu, i, false); // 禁用（此槽此刻必为空）
                        }
                    }
                }

                int times = 0;
                for (int i = 0; i < size; i++) {
                    // 预算用尽：本刻到此为止，下一刻从头重跑本趟。已对齐的槽位走下面的 continue 免费跳过，
                    // 所以重跑不会重复发包、也不会漏同步
                    if (packetBudget <= 0) {
                        deferRestOfPass();
                        return;
                    }
                    ItemStack item1 = sc.slots.get(i).getItem();
                    ItemStack item2 = targetBlockInv.get(i).copy();
                    int currNum = item1.getCount();
                    int tarNum = item2.getCount();
                    boolean same = ItemStack.isSameItemSameComponents(item1, item2.copy()) && !item1.isEmpty();
                    if (ItemStack.isSameItemSameComponents(item1, item2) && currNum == tarNum) continue;
                    //不和背包交互
                    if (same) {
                        //有多
                        while (currNum > tarNum) {
                            if (packetBudget <= 0) {
                                deferRestOfPass();
                                return;
                            }
                            syncClick(sc.containerId, i, 0, ClickType.THROW);
                            currNum--;
                        }
                    } else {
                        //不同直接扔出
                        if (packetBudget <= 0) {
                            deferRestOfPass();
                            return;
                        }
                        syncClick(sc.containerId, i, 1, ClickType.THROW);
                        times++;
                    }
                    boolean thereAreItems = false;
                    //背包交互
                    for (int i1 = size; i1 < sc.slots.size(); i1++) {
                        ItemStack stack = sc.slots.get(i1).getItem();
                        ItemStack currStack = sc.slots.get(i).getItem();
                        currNum = currStack.getCount();
                        boolean same2 = thereAreItems = ItemStack.isSameItemSameComponents(item2, stack);
                        if (same2 && !stack.isEmpty()) {
                            //「取一叠 → 逐格放入 → 还余」是一段原子序列，中途停下会把物品留在鼠标上，
                            // 而原版 THROW 要求手持为空（否则后续扔出全部静默失效），
                            // 所以只在段首查预算，段内照发并逐包记账，允许单次轻微超出预算
                            if (packetBudget <= 0) {
                                deferRestOfPass();
                                return;
                            }
                            int i2 = stack.getCount();
                            syncClick(sc.containerId, i1, 0, ClickType.PICKUP);
                            for (; currNum < tarNum && i2 > 0; i2--) {
                                syncClick(sc.containerId, i, 1, ClickType.PICKUP);
                                currNum++;
                            }
                            syncClick(sc.containerId, i1, 0, ClickType.PICKUP);
                        }
                        //这里判断没啥用，因为一个游戏刻操作背包太多次.getStack().getCount()获取的数量不准确 下次一定优化，
                        if (currNum != tarNum) times++;
                    }
                    if (!thereAreItems) times++;
                }
                if (blockPos != null) {
                    if (times == 0) {
                        syncPosList.remove(blockPos);
                        highlightPosList.remove(blockPos);
                        syncFailCount.remove(blockPos);
                    } else {
                        //物品不匹配（如容器已满），移到队尾稍后再试，连续失败则放弃该容器
                        int failCount = syncFailCount.getOrDefault(blockPos, 0) + 1;
                        if (failCount >= 5) {
                            syncFailCount.remove(blockPos);
                            syncPosList.remove(blockPos);
                            highlightPosList.remove(blockPos);
                            MessageUtils.setOverlayMessage(I18n.INVENTORY_SYNC_CONTAINER_CANNOT_OPEN.getName());
                        } else {
                            syncFailCount.put(blockPos, failCount);
                            syncPosList.remove(blockPos);
                            syncPosList.add(blockPos);
                        }
                    }
                    blockPos = null;
                }
                syncFailNumTime = 0;
                client.player.closeContainer();
                num = 2;
            }
        }
    }

    /**
     * 合成器槽位禁用状态切换：本地预测（{@link CrafterMenu#setSlotState} 写客户端 dataSlots，
     * 使后续 mayPlace/对齐逻辑立即看到新状态）+ 发送 ServerboundContainerSlotStateChangedPacket
     * （服务端校验菜单是 CrafterMenu、方块实体是 CrafterBlockEntity，且仅空槽可禁用）。
     * 注意包构造器参数序为 (slotId, containerId, newState)，slotId 在前——传反会被服务端
     * 「containerId 不匹配当前打开菜单」静默丢弃。
     */
    private static void setCrafterSlotState(CrafterMenu menu, int slot, boolean enabled) {
        if (client.player == null) return;
        menu.setSlotState(slot, enabled);
        client.player.connection.send(new ServerboundContainerSlotStateChangedPacket(
                slot, menu.containerId, enabled));
    }

    /**
     * {@code MixinClientPacketListener} 调用：这个匹配 containerId 的容器内容包要不要触发同步。
     * 一次性——开箱后第一个内容包返回 true 并清零，之后到达的全量重发包一律返回 false，
     * 掐掉「服务端 stateId 失配全量重发 → 再入 syncInv → 再点击」的回音。
     */
    public static boolean consumeContentTrigger() {
        if (!awaitingContent) {
            return false;
        }
        awaitingContent = false;
        return true;
    }

    /**
     * 按需重置本刻发包预算。{@link #syncInv()} 是唯一的发包路径，故在它入口处调用即可全覆盖。
     * 用游戏刻号而非「tick 里重置」是因为网络包回调（容器内容包 → syncInv）与玩家 tick
     * 在同一刻内的先后顺序不固定，只有刻号能保证每刻只发一份额度。
     */
    private static void ensurePacketBudget() {
        long tick = client.level == null ? 0L : client.level.getGameTime();
        if (tick != packetBudgetTick) {
            packetBudgetTick = tick;
            // 配置被手改成 0/负数时退化到 1，而不是变成「不限流」
            packetBudget = Math.max(1, Configs.Special.SYNC_PACKET_LIMIT.getIntegerValue());
        }
    }

    /**
     * 容器同步点击发包：发一个包并记 1 个预算（调用方须先确认 {@link #packetBudget} > 0）。
     * 走原版 {@code handleInventoryMouseClick}——即玩家 Ctrl+Q / 鼠标点击的同一条路径，
     * 每个包都带全槽位快照，所以才有必要按刻限流。
     */
    private static void syncClick(int containerId, int slot, int button, ClickType type) {
        client.gameMode.handleInventoryMouseClick(containerId, slot, button, type, client.player);
        packetBudget--;
    }

    /**
     * 本刻预算用尽：挂起本趟剩余工作交给下一游戏刻继续（不关容器、不推进状态机、不结算成败）。
     * 借 {@code syncDeferred} 让 {@link #tick()} 下一刻补跑 case 3；同时清掉打开超时计数——
     * 此刻是「有进展但额度用完」，不是「等不到容器内容」。
     */
    private static void deferRestOfPass() {
        syncDeferred = true;
        syncFailNumTime = 0;
    }

    /**
     * 容器同步-快捷潜影盒适配：目标容器要填的物品背包不够、但背包里的潜影盒有 → 请求取货，
     * 本刻暂停同步，等取货完成后下一轮继续。查找条件与快捷潜影盒的开盒条件一致
     * （未堆叠的单个潜影盒、内含该物品），避免「盒里有但开不了」造成空转。
     *
     * @return true 表示本刻应暂停同步（要么已经开始取货，要么请求已发出等冷却）
     */
    private static boolean tryQuickShulkerRefill(LocalPlayer player) {
        if (!Configs.Core.QUICK_SHULKER.getBooleanValue()) {
            return false;
        }
        // 取货进行中：菜单是潜影盒，必须等它结束
        if (InventoryUtils.isOpenHandler) {
            return true;
        }
        boolean demanded = false;
        for (Map.Entry<ItemStack, Integer> entry : targetItemsCount.entrySet()) {
            ItemStack required = entry.getKey();
            if (required.isEmpty()) {
                continue;
            }
            // 每个目标容器都要填同样的量：背包够一次就不用取
            if (countInInventoryMenu(player, required) >= entry.getValue()) {
                continue;
            }
            // 盒里也没有：只能按现有行为继续（该容器会同步失败并重试）
            if (!hasItemInSingleShulker(player, required.getItem())) {
                continue;
            }
            InventoryUtils.addQuickShulkerDemand(required.getItem());
            demanded = true;
        }
        if (!demanded) {
            return false;
        }
        // 可能因开盒冷却没开成：本刻照样暂停，下一 tick 菜单仍是背包时会重试
        InventoryUtils.switchItem();
        return true;
    }

    /** 当前背包菜单里（槽 9 起：主背包 / 快捷栏 / 副手）某物品的总数 */
    private static int countInInventoryMenu(LocalPlayer player, ItemStack target) {
        AbstractContainerMenu menu = player.inventoryMenu;
        int total = 0;
        for (int i = 9; i < menu.slots.size(); i++) {
            ItemStack stack = menu.slots.get(i).getItem();
            if (!stack.isEmpty() && ItemStack.isSameItemSameComponents(stack, target)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    /** 背包里是否存在「未堆叠、且内含该物品」的潜影盒（与 openShulker 的查找条件一致） */
    private static boolean hasItemInSingleShulker(LocalPlayer player, Item item) {
        AbstractContainerMenu menu = player.inventoryMenu;
        for (int i = 9; i < menu.slots.size(); i++) {
            ItemStack stack = menu.slots.get(i).getItem();
            if (stack.getCount() != 1
                    || !me.aleksilassila.litematica.printer.utils.InventoryUtils.isShulkerItem(stack.getItem())) {
                continue;
            }
            NonNullList<ItemStack> stored = fi.dy.masa.malilib.util.InventoryUtils.getStoredItems(stack, -1);
            if (stored.stream().anyMatch(inner -> inner.getItem().equals(item))) {
                return true;
            }
        }
        return false;
    }

    /**
     * 断线重进/换维度复位：syncPosList/targetBlockInv 全是按旧世界坐标记账的静态状态，
     * 不清的话 num==2 会对新世界同坐标右键开箱、num==3 把旧快照（含"对不上就整组扔出"）
     * 同步进新世界的容器里。由 {@code ClientPlayerTickManager#resetRuntimeState} 统一调用
     * （其检测在 LocalPlayer.tick 顶部，早于本类 tick()）。
     */
    public static void reset() {
        if (!syncPosList.isEmpty()) {
            // highlightPosList 是 HighlightTheProject.pos 的同一引用，先摘掉再清列表
            syncPosList.forEach(highlightPosList::remove);
        }
        syncPosList = new LinkedHashSet<>();
        targetBlockInv = null;
        targetDisabledSlots = null;
        syncDeferred = false;
        syncFailCount.clear();
        syncFailNumTime = 0;
        blockPos = null;
        num = 0;
        awaitingContent = false;
    }

    public static void tick() {
        if (me.aleksilassila.litematica.printer.utils.EatUtils.isBusy()) {
            return; // 暴饮暴食进食/取食中：容器同步状态机让路
        }
        // 快捷潜影盒取货中：容器同步状态机暂停，避免把潜影盒菜单当成目标容器
        if (InventoryUtils.isOpenHandler) {
            return;
        }
        // case 1/3 的挂起补跑：此刻菜单 dataSlots（合成器禁用位）已全部生效。
        // 注意不能先清 syncDeferred 再调 syncInv——case 体靠它==true 放行，先清会无限重新挂起
        if (syncDeferred) {
            if (num == 1 || num == 3) {
                syncInv(); // case 体检测到 syncDeferred==true 放行并自行清位
            } else {
                syncDeferred = false; // 状态已离开 1/3（如挂起期间取消同步）：丢弃挂起
            }
        }
        if (num == 2) {
            syncInv();
        }
        if (num == 3) {
            //打开容器超时（服务器无响应或未收到内容包），放弃本次打开，稍后再试
            syncFailNumTime++;
            if (syncFailNumTime >= 40) {
                syncFailNumTime = 0;
                if (client.player != null) client.player.closeContainer();
                if (blockPos != null) {
                    int failCount = syncFailCount.getOrDefault(blockPos, 0) + 1;
                    if (failCount >= 5) {
                        syncFailCount.remove(blockPos);
                        syncPosList.remove(blockPos);
                        highlightPosList.remove(blockPos);
                        MessageUtils.setOverlayMessage(I18n.INVENTORY_SYNC_CONTAINER_CANNOT_OPEN.getName());
                    } else {
                        syncFailCount.put(blockPos, failCount);
                        syncPosList.remove(blockPos);
                        syncPosList.add(blockPos);
                    }
                    blockPos = null;
                }
                num = 2;
                awaitingContent = false; // 开箱等超时：重排重开时会重新置位
            }
        }
        //回收泄漏的 closeScreen 计数，避免吞掉玩家手动打开的容器界面
        if (num == 0 && !InventoryUtils.isOpenHandler && ModUtils.closeScreen > 0) {
            ModUtils.closeScreen--;
        }
    }

    public static void switchPlayerInvToHotbarAir(int slot) {
        if (client.player == null) return;
        LocalPlayer player = client.player;
        AbstractContainerMenu sc = player.containerMenu;
        NonNullList<Slot> slots = sc.slots;
        int i = sc.equals(player.inventoryMenu) ? 9 : 0;
        for (; i < slots.size(); i++) {
            if (slots.get(i).getItem().isEmpty() && slots.get(i).container instanceof Inventory) {
                fi.dy.masa.malilib.util.InventoryUtils.swapSlots(sc, i, slot);
                return;
            }
        }
    }

    /**
     * 从当前选中的区域中筛选出指定名称的方块，并返回这些方块的位置列表。
     *
     * @param blockName 方块的名字，用于匹配要筛选的方块类型
     * @return 返回一个包含所有匹配到的方块位置的集合。如果没有找到匹配项或当前没有选中任何区域，则返回空集合。
     */
    public static Collection<BlockPos> filterBlocksByName(String blockName) {
        Set<BlockPos> blocks = new LinkedHashSet<>();
        if (client.level == null) return blocks;
        AreaSelection i = DataManager.getSelectionManager().getCurrentSelection();
        List<Box> boxes;
        if (i == null) return blocks;
        boxes = i.getAllSubRegionBoxes();
        for (Box box : boxes) {
            if (box.getPos1() == null || box.getPos2() == null) continue;
            PrinterBox printerBox = new PrinterBox(box.getPos1(), box.getPos2());
            //按区块扫描方块实体，避免逐方块 getBlockState 导致的全量扫描卡顿
            for (int cx = printerBox.minX >> 4; cx <= printerBox.maxX >> 4; cx++) {
                for (int cz = printerBox.minZ >> 4; cz <= printerBox.maxZ >> 4; cz++) {
                    LevelChunk chunk = (LevelChunk) client.level.getChunk(cx, cz, ChunkStatus.FULL, false);
                    if (chunk == null) continue;
                    for (BlockPos pos : chunk.getBlockEntities().keySet()) {
                        if (!printerBox.contains(pos)) continue;
                        BlockState state = chunk.getBlockState(pos);
                        if (!PinYinSearchUtils.matchName(blockName, state)) continue;
                        blocks.add(pos);
                    }
                }
            }
        }
        // 双箱去重：两个半箱都在选区内时，开任意一半都是同一个 54 格菜单，右半是左半的
        // 重复目标，剔除右半只开左半；选区只盖住右半时右半就是唯一目标（开着一样是整箱），保留
        for (Iterator<BlockPos> it = blocks.iterator(); it.hasNext(); ) {
            BlockPos pos = it.next();
            BlockState state = client.level.getBlockState(pos);
            if (state.getBlock() instanceof ChestBlock
                    && state.getValue(ChestBlock.TYPE) == ChestType.RIGHT
                    && blocks.contains(ChestBlock.getConnectedBlockPos(pos, state))) {
                it.remove();
            }
        }
        return blocks;
    }

// //右键单击
// client.interactionManager.clickSlot(sc.syncId, i, 1, SlotActionType.PICKUP, client.player);
// //左键单击
// client.interactionManager.clickSlot(sc.syncId, i, 0, SlotActionType.PICKUP, client.player);
// //点击背包外
// client.interactionManager.clickSlot(sc.syncId, -999, 0, SlotActionType.PICKUP, client.player);
// //丢弃一个
// client.interactionManager.clickSlot(sc.syncId, i, 0, SlotActionType.THROW, client.player);
// //丢弃全部
// client.interactionManager.clickSlot(sc.syncId, i, 1, SlotActionType.THROW, client.player);
// //开始拖动
// client.interactionManager.clickSlot(sc.syncId, -999, 0, SlotActionType.QUICK_CRAFT, client.player);
// //拖动经过的槽
// client.interactionManager.clickSlot(sc.syncId, i1, 1, SlotActionType.QUICK_CRAFT, client.player);
// //结束拖动
// client.interactionManager.clickSlot(sc.syncId, -999, 2, SlotActionType.QUICK_CRAFT, client.player);
// //副手交换
// client.interactionManager.clickSlot(sc.syncId, i, 40, SlotActionType.SWAP, client.player);

}