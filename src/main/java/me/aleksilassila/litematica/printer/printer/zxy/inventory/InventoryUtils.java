package me.aleksilassila.litematica.printer.printer.zxy.inventory;

import me.aleksilassila.litematica.printer.I18n;
import me.aleksilassila.litematica.printer.handler.ClientPlayerTickManager;
import me.aleksilassila.litematica.printer.utils.BlockUtils;
import me.aleksilassila.litematica.printer.utils.MessageUtils;
import me.aleksilassila.litematica.printer.config.Configs;
import me.aleksilassila.litematica.printer.mixin.printer.litematica.InventoryUtilsAccessor;
import me.aleksilassila.litematica.printer.printer.zxy.utils.ZxyUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.monster.Shulker;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.function.Predicate;

public class InventoryUtils {
    private static final int AUTOMATED_QUICK_SHULKER_SCREEN_PROTECTION_TIMEOUT_TICKS = 40;
    private static final long QUICK_SHULKER_SEARCH_TIMEOUT_NANOS = 1_000_000_000L;
    private static final int OPEN_HANDLER_TIMEOUT_TICKS = 40;

    private static int shulkerCooldown = 0;
    private static long quickShulkerSearchDeadlineNanos;
    private static long openHandlerDeadlineTick;
    private static int automatedQuickShulkerScreenProtectionTimeout;
    private static boolean automatedQuickShulkerScreenProtection;
    private static boolean automatedQuickShulkerOpened;
    private static boolean preserveAutomatedQuickShulkerScreenOnClose;
    private static Screen protectedScreen;

    private static final Minecraft client = Minecraft.getInstance();

    public static boolean isInventory(Level world, BlockPos pos) {
        return fi.dy.masa.malilib.util.InventoryUtils.getInventory(world, pos) != null;
    }

    public static boolean canOpenInv(BlockPos pos) {
        if (client.level != null) {
            BlockState blockState = client.level.getBlockState(pos);
            BlockEntity blockEntity = client.level.getBlockEntity(pos);
            boolean isInventory = InventoryUtils.isInventory(client.level, pos);
            try {
                if ((isInventory && blockState.getMenuProvider(client.level, pos) == null) ||
                        (blockEntity instanceof ShulkerBoxBlockEntity entity &&
                                //#if MC > 12103
                                !client.level.noCollision(Shulker.getProgressDeltaAabb(1.0F, blockState.getValue(BlockStateProperties.FACING), 0.0F, 0.5F, Vec3.atBottomCenterOf(pos)).move(pos).deflate(1.0E-6)) &&
                                //#elseif MC <= 12103 && MC > 12004
                                //$$ !client.level.noCollision(Shulker.getProgressDeltaAabb(1.0F, blockState.getValue(BlockStateProperties.FACING), 0.0F, 0.5F).move(pos).deflate(1.0E-6)) &&
                                //#elseif MC <= 12004
                                //$$ !client.level.noCollision(Shulker.getProgressDeltaAabb(blockState.getValue(BlockStateProperties.FACING), 0.0f, 0.5f).move(pos).deflate(1.0E-6)) &&
                                //#endif
                                entity.getAnimationStatus() == ShulkerBoxBlockEntity.AnimationStatus.CLOSED)) {
                    return false;
                } else if (!isInventory) {
                    return false;
                }
            } catch (Exception e) {
                return false;
            }
            return true;
        } else {
            return false;
        }
    }

    public static HashSet<Item> lastNeedItemList = new HashSet<>();
    /**
     * 各需求的组件级匹配器：key = 需求物品，value = 取货/选箱时要满足的组件谓词。
     * 没登记的物品走「同 Item 即同需求」的旧口径。自动补货（HandRestockShulkerCompat）
     * 会带上被消耗那组的完整组件（烟花火箭的飞行时长/烟火之星配方全在 FIREWORKS 组件里），
     * 防止无星/异种火箭被当同类补进副手；打印材料取货等旧调用方不登记、维持 Item 级。
     */
    private static final Map<Item, Predicate<ItemStack>> DEMAND_MATCHERS = new HashMap<>();
    public static boolean isOpenHandler = false;

    public static void addQuickShulkerDemand(Item item) {
        addQuickShulkerDemand(item, null);
    }

    /** 带组件匹配的需求登记：matcher 为 null 时退回 Item 级口径（并清掉该物品旧有的组件谓词） */
    public static void addQuickShulkerDemand(Item item, Predicate<ItemStack> matcher) {
        if (!Configs.Core.QUICK_SHULKER.getBooleanValue()
                || item == null
                || item == net.minecraft.world.item.Items.AIR
                || !hasMatchingShulkerItem(item, matcher)) {
            return;
        }
        if (lastNeedItemList.isEmpty()) {
            quickShulkerSearchDeadlineNanos = System.nanoTime() + QUICK_SHULKER_SEARCH_TIMEOUT_NANOS;
        }
        lastNeedItemList.add(item);
        if (matcher != null) {
            DEMAND_MATCHERS.put(item, matcher);
        } else {
            DEMAND_MATCHERS.remove(item);
        }
    }

    private static boolean hasMatchingShulkerItem(Item item, Predicate<ItemStack> matcher) {
        LocalPlayer player = client.player;
        if (player == null) {
            return false;
        }
        AbstractContainerMenu sc = player.inventoryMenu;
        for (int i = 9; i < sc.slots.size(); i++) {
            ItemStack stack = sc.slots.get(i).getItem();
            String itemid = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
            if (itemid.contains("shulker_box") && stack.getCount() == 1) {
                NonNullList<ItemStack> stored = fi.dy.masa.malilib.util.InventoryUtils.getStoredItems(stack, -1);
                for (ItemStack s : stored) {
                    if (matcher != null ? matcher.test(s) : s.getItem().equals(item)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** 清理尚未开盒的快捷潜影盒待取需求，避免关闭功能或无匹配潜影盒时持续阻塞手动右键 */
    public static void clearPendingQuickShulkerDemands() {
        lastNeedItemList = new HashSet<>();
        DEMAND_MATCHERS.clear();
        quickShulkerSearchDeadlineNanos = 0L;
    }

    /** 某堆物品是否满足该需求：登记过组件谓词走谓词，否则同 Item 即算 */
    private static boolean matchesDemand(Item item, ItemStack stack) {
        Predicate<ItemStack> matcher = DEMAND_MATCHERS.get(item);
        return matcher != null ? matcher.test(stack) : stack.getItem().equals(item);
    }

    public static boolean shouldSuppressContainerScreen() {
        LocalPlayer player = client.player;
        return automatedQuickShulkerScreenProtection
                && player != null
                && !player.containerMenu.equals(player.inventoryMenu)
                && (isOpenHandler || me.aleksilassila.litematica.printer.utils.AutoInventoryController.INSTANCE.isPackingActive());
    }

    public static void markAutomatedQuickShulkerOpened() {
        automatedQuickShulkerOpened = true;
    }

    /**
     * 快捷潜影盒取货窗口期：需求已挂起（正要开盒/开盒中）或盒菜单开着（取货/回置中）。
     * {@code MixinMinecraftManualUse} 在窗口期拦下 vanilla 的 startUseItem——手空+右键按着时
     * vanilla 每拍都会跑 useItemOn → useWithoutItem，准星指着箱子/门等容器会直接把它开开，
     * 把服务端 currentMenu 从潜影盒顶掉；后续掏货点击包带的是潜影盒 syncId，全部被静默拒收，
     * 而客户端本地预测照常把货搬进背包——「吃出幽灵物品」的根因（自动进食有
     * {@code EatUtils.isEating()} 闸门兜着，手动长按右键没有，这个窗口判定就是补那个缺口的）。
     * 窗口随取货结束（{@link #finishQuickShulkerTransfer} 清两盏灯）自动解除，
     * 打印机自己的放置走 useItemOn 直调、不经 startUseItem，不受影响。
     */
    public static boolean isQuickShulkerWindowActive() {
        return isOpenHandler
                || me.aleksilassila.litematica.printer.utils.AutoInventoryController.INSTANCE.isPackingActive()
                || (Configs.Core.QUICK_SHULKER.getBooleanValue() && !lastNeedItemList.isEmpty());
    }

    public static void beginAutomatedQuickShulkerScreenProtection() {
        automatedQuickShulkerScreenProtection = true;
        automatedQuickShulkerOpened = false;
        automatedQuickShulkerScreenProtectionTimeout = AUTOMATED_QUICK_SHULKER_SCREEN_PROTECTION_TIMEOUT_TICKS;
        preserveAutomatedQuickShulkerScreenOnClose = false;
        //#if MC >= 260200
        //$$ protectedScreen = client.gui.screen();
        //#else
        protectedScreen = client.screen;
        //#endif
    }

    public static boolean shouldPreserveAutomatedQuickShulkerScreenOnClose(Screen screen) {
        if (!automatedQuickShulkerScreenProtection
                || !preserveAutomatedQuickShulkerScreenOnClose
                || screen != null) {
            return false;
        }
        preserveAutomatedQuickShulkerScreenOnClose = false;
        automatedQuickShulkerScreenProtection = false;
        automatedQuickShulkerScreenProtectionTimeout = 0;
        protectedScreen = null;
        return true;
    }

    public static void closeAutomatedQuickShulkerContainer(LocalPlayer player) {
        if (!automatedQuickShulkerOpened) {
            clearAutomatedQuickShulkerScreenProtection();
            return;
        }
        if (!automatedQuickShulkerScreenProtection) {
            player.closeContainer();
            automatedQuickShulkerOpened = false;
            return;
        }
        preserveAutomatedQuickShulkerScreenOnClose = protectedScreen != null;
        player.closeContainer();
        automatedQuickShulkerScreenProtection = false;
        automatedQuickShulkerOpened = false;
        automatedQuickShulkerScreenProtectionTimeout = 0;
        preserveAutomatedQuickShulkerScreenOnClose = false;
        protectedScreen = null;
    }

    public static void clearAutomatedQuickShulkerScreenProtection() {
        automatedQuickShulkerScreenProtection = false;
        automatedQuickShulkerOpened = false;
        automatedQuickShulkerScreenProtectionTimeout = 0;
        preserveAutomatedQuickShulkerScreenOnClose = false;
        protectedScreen = null;
    }

    public static boolean switchItem() {
        if (!lastNeedItemList.isEmpty() && !isOpenHandler) {
            if (!Configs.Core.QUICK_SHULKER.getBooleanValue()) {
                clearPendingQuickShulkerDemands();
                return false;
            }
            LocalPlayer player = client.player;
            if (player == null || !player.containerMenu.equals(player.inventoryMenu)) {
                return false;
            }
            if (openShulker(lastNeedItemList)) {
                return true;
            }
            if (shulkerCooldown <= 0) {
                clearPendingQuickShulkerDemands();
            }
        }
        return false;
    }

    static int shulkerBoxSlot = -1;
    private static int quickShulkerEmptySlots;
    private static boolean quickShulkerHasNonShulkerItem;

    public static void switchInv() {
        LocalPlayer player = Minecraft.getInstance().player;
        AbstractContainerMenu sc = player.containerMenu;
        if (sc.equals(player.inventoryMenu)) {
            return;
        }
        if (resyncOpenPending) {
            MessageUtils.setOverlayMessage(I18n.INVENTORY_SHULKER_RESYNC.getName());
            finishQuickShulkerTransfer(player);
            return;
        }
        NonNullList<Slot> slots = sc.slots;
        int maxStacks = Configs.Core.QUICK_SHULKER_MAX_STACKS.getIntegerValue();
        int allowedStacks = quickShulkerEmptySlots > 0
                ? Math.min(maxStacks, quickShulkerEmptySlots)
                : (quickShulkerHasNonShulkerItem ? 1 : 0);
        if (allowedStacks == 0) {
            MessageUtils.setOverlayMessage(I18n.INVENTORY_BACKPACK_FULL.getName());
            finishQuickShulkerTransfer(player);
            return;
        }
        int movedStacks = 0;
        for (Item item : lastNeedItemList) {
            for (int y = 0; y < slots.get(0).container.getContainerSize() && movedStacks < allowedStacks; y++) {
                ItemStack source = slots.get(y).getItem();
                if (!matchesDemand(item, source)) {
                    continue;
                }
                try {
                    ItemStack takenSnapshot = source.copy();
                    int beforeCount = countPlayerInventoryItem(player, takenSnapshot.getItem());
                    if (quickShulkerEmptySlots > 0) {
                        client.gameMode.handleInventoryMouseClick(
                                sc.containerId,
                                y,
                                0,
                                ClickType.QUICK_MOVE,
                                player);
                        recordIfMovedOut(player, slots.get(y), takenSnapshot, beforeCount);
                        movedStacks++;
                        continue;
                    }
                    if (InventoryUtilsAccessor.getPICK_BLOCKABLE_SLOTS().isEmpty()) {
                        break;
                    }
                    int c = InventoryUtilsAccessor.getPickBlockTargetSlot(player);
                    if (c == -1) {
                        break;
                    }
                    if (BuiltInRegistries.ITEM.getKey(player.getInventory().getItem(c).getItem()).toString().contains("shulker_box")
                            && Configs.Core.QUICK_SHULKER.getBooleanValue()) {
                        MessageUtils.setOverlayMessage(I18n.INVENTORY_SHULKER_PRESELECT.getName());
                        continue;
                    }
                    fi.dy.masa.malilib.util.InventoryUtils.swapSlots(sc, y, c);
                    me.aleksilassila.litematica.printer.utils.InventoryUtils.setSelectedSlot(player.getInventory(), c);
                    recordIfMovedOut(player, slots.get(y), takenSnapshot, beforeCount);
                    movedStacks++;
                } catch (Exception e) {
                    System.out.println("切换物品异常");
                }
            }
        }
        finishQuickShulkerTransfer(player);
    }

    private static void finishQuickShulkerTransfer(LocalPlayer player) {
        boolean wasResync = resyncOpenPending;
        // 登记本次补货使用的盒槽位（幽灵物品同步用）：补货后窗口内放置失败
        // 会优先用该槽位开盒强制与服务端同步背包
        if (shulkerBoxSlot >= 9) {
            lastRefillShulkerMenuSlot = shulkerBoxSlot;
            lastRefillHandlerTick = ClientPlayerTickManager.getCurrentHandlerTime();
        }
        if (wasResync) {
            // 同步完成：服务端容器内容包已校正背包，幽灵追踪全部重新开始
            REFILLED_GHOST_TRACES.clear();
            resyncOpenPending = false;
            resyncCooldown = RESYNC_COOLDOWN_TICKS;
        }
        shulkerBoxSlot = -1;
        quickShulkerEmptySlots = 0;
        quickShulkerHasNonShulkerItem = false;
        lastNeedItemList = new HashSet<>();
        DEMAND_MATCHERS.clear();
        quickShulkerSearchDeadlineNanos = 0L;
        openHandlerDeadlineTick = 0L;
        isOpenHandler = false;
        // 通知自动补货适配：趁潜影盒容器未关闭，与取出物品同一 tick 执行"物品放回消耗前槽位"
        me.aleksilassila.litematica.printer.utils.HandRestockShulkerCompat
                .onQuickShulkerTransferFinished(player);
        AbstractContainerMenu currentMenu = player.containerMenu;
        if (!currentMenu.equals(player.inventoryMenu)) {
            closeAutomatedQuickShulkerContainer(player);
        } else {
            clearAutomatedQuickShulkerScreenProtection();
        }
    }

    // ==================== 补货后幽灵物品同步 ====================

    /**
     * 快捷潜影盒取物走客户端预测：若客户端看到的盒内物品与服务端不一致（上次取物
     * 实际未被服务端执行），取出的"材料"就是幽灵物品——手持/背包看似有货，放置却
     * 一直失败。开盒会让服务端下发容器内容（含玩家背包槽），客户端据此校正幽灵物品。
     *
     * <p>同步手段是<b>复用补货链路的空取</b>：开盒时 {@code lastNeedItemList} 为空，
     * 容器内容包触发的 {@link #switchInv()} 不会取放任何物品、直接走
     * {@link #finishQuickShulkerTransfer} 关盒——即一次完整的"开关潜影盒"同步，
     * 且界面被自动化保护机制压住不弹出。
     */
    /** 补货取出后的幽灵追踪期（tick，60秒）：期间内的放置失败才判幽灵，过后放弃追踪 */
    private static final long RESYNC_REFILL_ATTEMPT_TIMEOUT_TICKS = 1200;
    /** 开盒后等待容器内容包的超时（tick） */
    private static final int RESYNC_OPEN_TIMEOUT_TICKS = 20;
    /** 两次幽灵物品同步的最小间隔（tick，1.5秒） */
    private static final int RESYNC_COOLDOWN_TICKS = 30;

    /** 每个补货取出物品的幽灵追踪状态：以 traceId 隔离旧批确认，记录取出时刻、成功与连续失败状态及挂起同步 */
    private static final class RefillGhostTrace {
        final long traceId;
        final long refilledAtTick;
        boolean everConfirmedPlaced;
        int consecutiveFailures;
        boolean pendingResync;

        RefillGhostTrace(long traceId, long refilledAtTick) {
            this.traceId = traceId;
            this.refilledAtTick = refilledAtTick;
        }
    }

    /** 自增幽灵追踪批次号（0 保留为无追踪） */
    private static long nextGhostTraceId = 0L;
    /** 本次快捷潜影盒实际取出的物品 -> 独立幽灵检测状态（可同时追踪多个物品） */
    private static final Map<Item, RefillGhostTrace> REFILLED_GHOST_TRACES = new HashMap<>();
    /** 上一次补货使用的背包菜单槽位（inventoryMenu 槽 9..） */
    private static int lastRefillShulkerMenuSlot = -1;
    /** 上一次补货完成时的处理器 tick */
    private static long lastRefillHandlerTick = -1L;
    /** 已发起同步开盒、等待容器内容包 */
    private static boolean resyncOpenPending;
    /** 同步开盒的截止（处理器 tick） */
    private static long resyncDeadlineTick;

    /** 获取物品当前有效幽灵追踪批次号（0 表示当前未在追踪，用于隔离补货前残留确认） */
    public static long getGhostTraceId(Item item) {
        if (item == null || !Configs.Core.QUICK_SHULKER.getBooleanValue()) {
            return 0L;
        }
        RefillGhostTrace trace = REFILLED_GHOST_TRACES.get(item);
        return trace == null ? 0L : trace.traceId;
    }

    private static boolean hasPendingGhostResync() {
        for (RefillGhostTrace trace : REFILLED_GHOST_TRACES.values()) {
            if (trace.pendingResync) {
                return true;
            }
        }
        return false;
    }

    private static void clearAllPendingGhostResync() {
        for (RefillGhostTrace trace : REFILLED_GHOST_TRACES.values()) {
            trace.pendingResync = false;
        }
    }

    private static int countPlayerInventoryItem(LocalPlayer player, Item item) {
        if (player == null || item == null) {
            return 0;
        }
        net.minecraft.world.entity.player.Inventory inv = player.getInventory();
        int count = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (!stack.isEmpty() && stack.is(item)) {
                count += stack.getCount();
            }
        }
        return count;
    }

    /** 点击移物后确认该槽位确实发生移出或客户端背包总数增加，再记录进幽灵追踪表（防移前/移后引用置空漏记） */
    private static void recordIfMovedOut(LocalPlayer player, Slot slot, ItemStack takenSnapshot, int beforeCount) {
        ItemStack afterSlotStack = slot.getItem();
        if (countPlayerInventoryItem(player, takenSnapshot.getItem()) > beforeCount
                || afterSlotStack.getCount() < takenSnapshot.getCount()
                || !ItemStack.isSameItemSameComponents(afterSlotStack, takenSnapshot)) {
            recordRefilledItem(takenSnapshot);
        }
    }

    /** 记录当前潜影盒确实取出的物品：同物品再次补货时分配新 traceId 并重新计时 */
    private static void recordRefilledItem(ItemStack stack) {
        if (stack != null && !stack.isEmpty()) {
            long traceId = ++nextGhostTraceId;
            if (traceId == 0L) {
                traceId = ++nextGhostTraceId;
            }
            REFILLED_GHOST_TRACES.put(stack.getItem(), new RefillGhostTrace(
                    traceId,
                    ClientPlayerTickManager.getCurrentHandlerTime()));
        }
    }

    /**
     * 记录某物品一次放置确认结果（由 PrintHandler 回告）：
     * - 仅接受与当前活跃 traceId 匹配的确认（补货前残留确认直接丢弃，防污染阈值）；
     * - 从未确认放置成功的物品：失败 1 次直接触发开盒同步；
     * - 曾确认放置成功的物品（真组+幽灵组混存）：成功清零连续失败与挂起标志，连续失败 2 次再触发同步；
     * - 仅在真正收到服务端容器包完成同步后才清空追踪表；若已处于同步等待中不重复挂起。
     */
    public static void onPlacementOutcome(Item item, long expectedTraceId, boolean placed) {
        if (!Configs.Core.QUICK_SHULKER.getBooleanValue() || item == null || expectedTraceId == 0L) {
            return;
        }
        RefillGhostTrace trace = REFILLED_GHOST_TRACES.get(item);
        if (trace == null || trace.traceId != expectedTraceId) {
            return;
        }
        long now = ClientPlayerTickManager.getCurrentHandlerTime();
        if (now - trace.refilledAtTick > RESYNC_REFILL_ATTEMPT_TIMEOUT_TICKS) {
            // 追踪期已过：这次放置结果不再归因于该次补货
            REFILLED_GHOST_TRACES.remove(item);
            return;
        }
        LocalPlayer player = client.player;
        if (player != null && countPlayerInventoryItem(player, item) <= 0) {
            // 客户端背包已不再持有该物品（已耗尽或已被服务端清槽）：无需再追踪
            REFILLED_GHOST_TRACES.remove(item);
            return;
        }
        if (placed) {
            // 确认成功：清零连续失败并撤销挂起的补发请求，但不除名（同物品幽灵组仍需可检测）
            trace.consecutiveFailures = 0;
            trace.everConfirmedPlaced = true;
            trace.pendingResync = false;
            return;
        }
        trace.consecutiveFailures++;
        int threshold = trace.everConfirmedPlaced ? 2 : 1;
        if (trace.consecutiveFailures >= threshold) {
            if (resyncOpenPending) {
                return;
            }
            if (tryResyncOpenLastShulker()) {
                clearAllPendingGhostResync();
            } else {
                trace.pendingResync = true;
            }
        }
    }

    /** 清理过期或已耗尽追踪：超出 60 秒或本地背包已无该物品的条目 */
    private static void pruneExpiredGhostTraces() {
        if (REFILLED_GHOST_TRACES.isEmpty()) {
            return;
        }
        long now = ClientPlayerTickManager.getCurrentHandlerTime();
        LocalPlayer player = client.player;
        REFILLED_GHOST_TRACES.entrySet().removeIf(entry ->
                now - entry.getValue().refilledAtTick > RESYNC_REFILL_ATTEMPT_TIMEOUT_TICKS
                        || (player != null && countPlayerInventoryItem(player, entry.getKey()) <= 0));
    }

    /** 发起一次幽灵物品同步开盒；false = 当前不适合（冷却中/补货中/盒已不在等） */
    private static boolean tryResyncOpenLastShulker() {
        if (resyncOpenPending || isOpenHandler || resyncCooldown > 0
                || shulkerCooldown > 0 || !lastNeedItemList.isEmpty()) {
            return false;
        }
        LocalPlayer player = client.player;
        if (player == null || client.gameMode == null || me.aleksilassila.litematica.printer.utils.EatUtils.isBusy()) {
            return false;
        }
        if (!player.containerMenu.equals(player.inventoryMenu)) {
            return false;
        }
        int shulkerMenuSlot = findResyncShulkerMenuSlot(player);
        if (shulkerMenuSlot < 9) {
            return false;
        }
        ItemStack box = player.inventoryMenu.slots.get(shulkerMenuSlot).getItem();
        try {
            BlockUtils.openShulker(box, shulkerMenuSlot);
            automatedQuickShulkerOpened = true;
            // 置 isOpenHandler：容器内容包到达时 switchInv 按空需求清单执行，
            // 不取放任何物品，直接走 finishQuickShulkerTransfer 关盒完成同步
            openHandlerDeadlineTick = 0L;
            isOpenHandler = true;
            shulkerCooldown = Configs.Core.QUICK_SHULKER_COOLDOWN.getIntegerValue();
            resyncOpenPending = true;
            resyncDeadlineTick = ClientPlayerTickManager.getCurrentHandlerTime() + RESYNC_OPEN_TIMEOUT_TICKS;
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** 查找用于同步背包的潜影盒槽位：优先上次补货盒，盒子失效后回退到背包任意单个潜影盒 */
    private static int findResyncShulkerMenuSlot(LocalPlayer player) {
        NonNullList<Slot> slots = player.inventoryMenu.slots;
        if (lastRefillShulkerMenuSlot >= 9
                && lastRefillShulkerMenuSlot < slots.size()
                && isSingleShulkerBox(slots.get(lastRefillShulkerMenuSlot).getItem())) {
            return lastRefillShulkerMenuSlot;
        }
        for (int i = 9; i < slots.size(); i++) {
            if (isSingleShulkerBox(slots.get(i).getItem())) {
                return i;
            }
        }
        return -1;
    }

    private static boolean isSingleShulkerBox(ItemStack stack) {
        return !stack.isEmpty()
                && stack.getCount() == 1
                && BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().contains("shulker_box");
    }

    /** 同步开盒超时兜底：容器内容包一直没来则复位状态（界面若已打开则一并关闭） */
    private static void tickResyncOpenClose() {
        if (resyncCooldown > 0) {
            resyncCooldown--;
        }
        if (!resyncOpenPending) {
            return;
        }
        LocalPlayer player = client.player;
        if (player == null) {
            resyncOpenPending = false;
            return;
        }
        if (!isOpenHandler) {
            // 容器内容包已到、finishQuickShulkerTransfer 已关盒：同步完成
            resyncOpenPending = false;
            resyncCooldown = RESYNC_COOLDOWN_TICKS;
        } else if (ClientPlayerTickManager.getCurrentHandlerTime() >= resyncDeadlineTick) {
            resyncOpenPending = false;
            isOpenHandler = false;
            resyncCooldown = RESYNC_COOLDOWN_TICKS;
            lastNeedItemList = new HashSet<>();
            DEMAND_MATCHERS.clear();
            quickShulkerSearchDeadlineNanos = 0L;
            openHandlerDeadlineTick = 0L;
            if (!player.containerMenu.equals(player.inventoryMenu)) {
                closeAutomatedQuickShulkerContainer(player);
            } else {
                clearAutomatedQuickShulkerScreenProtection();
            }
        }
    }

    private static int resyncCooldown;

    private static void snapshotQuickShulkerInventory(net.minecraft.world.entity.player.Inventory inventory) {
        quickShulkerEmptySlots = 0;
        quickShulkerHasNonShulkerItem = false;
        for (int slot = 0; slot < Math.min(36, inventory.getContainerSize()); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack.isEmpty()) {
                quickShulkerEmptySlots++;
            } else if (!BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().contains("shulker_box")) {
                quickShulkerHasNonShulkerItem = true;
            }
        }
    }

    private static boolean openShulker(HashSet<Item> items) {
        if (shulkerCooldown > 0) {
            return false;
        }
        for (Item item : items) {
            AbstractContainerMenu sc = Minecraft.getInstance().player.inventoryMenu;
            for (int i = 9; i < sc.slots.size(); i++) {
                ItemStack stack = sc.slots.get(i).getItem();
                String itemid = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
                if (itemid.contains("shulker_box") && stack.getCount() == 1) {
                    NonNullList<ItemStack> items1 = fi.dy.masa.malilib.util.InventoryUtils.getStoredItems(stack, -1);
                    if (items1.stream().anyMatch(s1 -> matchesDemand(item, s1))) {
                        try {
                            shulkerBoxSlot = i;
                            snapshotQuickShulkerInventory(Minecraft.getInstance().player.getInventory());
                            BlockUtils.openShulker(stack, shulkerBoxSlot);
                            automatedQuickShulkerOpened = true;
                            openHandlerDeadlineTick = ClientPlayerTickManager.getCurrentHandlerTime() + OPEN_HANDLER_TIMEOUT_TICKS;
                            isOpenHandler = true;
                            shulkerCooldown = Configs.Core.QUICK_SHULKER_COOLDOWN.getIntegerValue();
                            return true;
                        } catch (Exception e) {
                        }
                    }
                }
            }
        }
        return false;
    }

    private static void abandonExpiredQuickShulkerSearch() {
        if (quickShulkerSearchDeadlineNanos == 0L || isOpenHandler
                || System.nanoTime() < quickShulkerSearchDeadlineNanos) {
            return;
        }
        LocalPlayer player = client.player;
        if (player != null) {
            finishQuickShulkerTransfer(player);
        } else {
            lastNeedItemList = new HashSet<>();
            DEMAND_MATCHERS.clear();
            quickShulkerSearchDeadlineNanos = 0L;
            shulkerBoxSlot = -1;
            quickShulkerEmptySlots = 0;
            quickShulkerHasNonShulkerItem = false;
            isOpenHandler = false;
            clearAutomatedQuickShulkerScreenProtection();
        }
    }

    /** 常规开盒超时兜底：服务端拦截/未返回容器包时复位，防止 isOpenHandler 永久卡死打印和右键 */
    private static void tickOpenHandlerTimeout() {
        if (!isOpenHandler || resyncOpenPending
                || openHandlerDeadlineTick == 0L
                || ClientPlayerTickManager.getCurrentHandlerTime() < openHandlerDeadlineTick) {
            return;
        }
        shulkerBoxSlot = -1;
        quickShulkerEmptySlots = 0;
        quickShulkerHasNonShulkerItem = false;
        lastNeedItemList = new HashSet<>();
        DEMAND_MATCHERS.clear();
        quickShulkerSearchDeadlineNanos = 0L;
        openHandlerDeadlineTick = 0L;
        isOpenHandler = false;
        me.aleksilassila.litematica.printer.utils.HandRestockShulkerCompat.clearPendingReturn();
        LocalPlayer player = client.player;
        if (player != null && !player.containerMenu.equals(player.inventoryMenu)) {
            closeAutomatedQuickShulkerContainer(player);
        } else {
            clearAutomatedQuickShulkerScreenProtection();
        }
    }

    /** 断线重进/换维度统一复位快捷潜影盒与幽灵物品同步状态 */
    public static void resetRuntimeState() {
        shulkerCooldown = 0;
        quickShulkerSearchDeadlineNanos = 0L;
        openHandlerDeadlineTick = 0L;
        shulkerBoxSlot = -1;
        quickShulkerEmptySlots = 0;
        quickShulkerHasNonShulkerItem = false;
        lastNeedItemList = new HashSet<>();
        DEMAND_MATCHERS.clear();
        isOpenHandler = false;
        lastRefillShulkerMenuSlot = -1;
        lastRefillHandlerTick = -1L;
        REFILLED_GHOST_TRACES.clear();
        resyncOpenPending = false;
        resyncDeadlineTick = 0L;
        resyncCooldown = 0;
        clearAutomatedQuickShulkerScreenProtection();
        BlockUtils.clearRecentlyOpenedShulker();
        me.aleksilassila.litematica.printer.utils.HandRestockShulkerCompat.clearPendingReturn();
    }

    public static void tick() {
        tickOpenHandlerTimeout();
        tickResyncOpenClose();
        pruneExpiredGhostTraces();
        if (hasPendingGhostResync() && tryResyncOpenLastShulker()) {
            clearAllPendingGhostResync();
        }
        // 暴饮暴食进食/取食中：仅让出被动补货检测，冷却与超时回收仍需照常推进
        if (!me.aleksilassila.litematica.printer.utils.EatUtils.isBusy() && client.player != null) {
            me.aleksilassila.litematica.printer.utils.HandRestockShulkerCompat.clientTick(client.player);
        }
        abandonExpiredQuickShulkerSearch();
        if (shulkerCooldown > 0) {
            shulkerCooldown--;
        }
        if (automatedQuickShulkerScreenProtectionTimeout > 0
                && --automatedQuickShulkerScreenProtectionTimeout == 0) {
            clearAutomatedQuickShulkerScreenProtection();
        }
    }
}