package me.aleksilassila.litematica.printer.utils;

import fi.dy.masa.malilib.util.restrictions.UsageRestriction;
import me.aleksilassila.litematica.printer.config.Configs;
import me.aleksilassila.litematica.printer.enums.AutoManageModeType;
import me.aleksilassila.litematica.printer.handler.ClientPlayerTickManager;
import me.aleksilassila.litematica.printer.printer.zxy.utils.ZxyUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BundleItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ShulkerBoxBlock;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 背包自动处理控制器：按黑白名单将主背包指定物品自动丢弃或装入潜影盒。
 * 严格与容器同步、快捷潜影盒取物及自动进食互斥，避免菜单冲突或锁死鼠标右键。
 */
public final class AutoInventoryController {
    public static final AutoInventoryController INSTANCE = new AutoInventoryController();

    private static final int PACK_OPEN_TIMEOUT_TICKS = 40;
    private static final int NO_SPACE_COOLDOWN_TICKS = 40;
    private static final int TIMEOUT_BACKOFF_TICKS = 60;

    private final Minecraft client = Minecraft.getInstance();
    private boolean packingActive;
    private int packingBoxInvSlot = -1;
    private long packingDeadlineTick;
    private long nextActionTick = Long.MIN_VALUE;
    private long nextNoSpaceRetryTick = Long.MIN_VALUE;
    private long dropBudgetTick = Long.MIN_VALUE;
    private int dropActionsThisTick;

    private record DropTarget(int invSlot, ItemStack snapshot) {}

    private record DropFilter(boolean blacklist, List<String> rules, Set<Item> workProtected) {
        boolean allows(ItemStack stack) {
            return isEligibleItem(stack, this.blacklist, this.rules, this.workProtected, true);
        }
    }

    private AutoInventoryController() {
    }

    public boolean isPackingActive() {
        return this.packingActive;
    }

    public void reset() {
        if (this.packingActive) {
            me.aleksilassila.litematica.printer.printer.zxy.inventory.InventoryUtils
                    .clearAutomatedQuickShulkerScreenProtection();
        }
        this.packingActive = false;
        this.packingBoxInvSlot = -1;
        this.packingDeadlineTick = 0L;
        this.nextActionTick = Long.MIN_VALUE;
        this.nextNoSpaceRetryTick = Long.MIN_VALUE;
        this.dropBudgetTick = Long.MIN_VALUE;
        this.dropActionsThisTick = 0;
    }

    /**
     * 在 Tick 顶部调用：如果正处于自动装盒的后台开盒等待窗口，超时则自动清理，
     * 否则返回 true 暂让其他处理器避免并发抢占容器菜单。
     */
    public boolean tickPendingPacking() {
        if (!this.packingActive) {
            return false;
        }
        LocalPlayer player = this.client.player;
        ClientLevel level = this.client.level;
        if (player == null || level == null
                || !Configs.Special.AUTO_MANAGE_INVENTORY.getBooleanValue()
                || Configs.Special.AUTO_MANAGE_MODE.getOptionListValue() != AutoManageModeType.PACK_SHULKER) {
            this.abortPacking(player, 20);
            return false;
        }
        if (level.getGameTime() >= this.packingDeadlineTick) {
            this.abortPacking(player, TIMEOUT_BACKOFF_TICKS);
            return false;
        }
        return true;
    }

    public void tick() {
        if (!Configs.Special.AUTO_MANAGE_INVENTORY.getBooleanValue()) {
            if (this.packingActive) {
                this.abortPacking(this.client.player, 0);
            }
            return;
        }
        LocalPlayer player = this.client.player;
        ClientLevel level = this.client.level;
        if (player == null || level == null || this.client.gameMode == null || player.isSpectator()) {
            return;
        }
        if (this.packingActive
                || (this.dropBudgetTick == ClientPlayerTickManager.getCurrentHandlerTime()
                        && this.dropActionsThisTick > 0)) {
            return;
        }
        if (!isSafeIdleContext(player)) {
            return;
        }
        long now = level.getGameTime();
        if (now < this.nextActionTick) {
            return;
        }
        UsageRestriction.ListType listType =
                (UsageRestriction.ListType) Configs.Special.AUTO_MANAGE_LIST_TYPE.getOptionListValue();
        if (listType == UsageRestriction.ListType.NONE) {
            return;
        }
        List<String> rules = listType == UsageRestriction.ListType.WHITELIST
                ? Configs.Special.AUTO_MANAGE_WHITELIST.getStrings()
                : Configs.Special.AUTO_MANAGE_BLACKLIST.getStrings();
        if (listType == UsageRestriction.ListType.WHITELIST && rules.isEmpty()) {
            return;
        }

        AutoManageModeType mode = (AutoManageModeType) Configs.Special.AUTO_MANAGE_MODE.getOptionListValue();
        Set<Item> workProtectedItems = collectActiveFillMaterials(player);
        boolean blacklist = listType == UsageRestriction.ListType.BLACKLIST;

        if (mode == AutoManageModeType.DROP) {
            if (this.isSafeDropContext(player)) {
                DropFilter filter = new DropFilter(blacklist, rules, workProtectedItems);
                if (this.dropBatch(player, collectDropTargets(player, filter), filter) > 0) {
                    this.nextActionTick = now + Configs.Special.AUTO_MANAGE_INTERVAL.getIntegerValue();
                }
            }
        } else {
            this.tickPackShulker(player, now, blacklist, rules, workProtectedItems);
        }
    }

    /** 收到服务端容器内容包时调用，若命中自动装盒会话则执行一次批量移入并关盒。 */
    public boolean onContainerContent(LocalPlayer player, int containerId) {
        if (!this.packingActive || player == null || this.client.gameMode == null) {
            return false;
        }
        AbstractContainerMenu menu = player.containerMenu;
        if (menu.equals(player.inventoryMenu) || menu.containerId != containerId) {
            return false;
        }
        if (!(menu instanceof net.minecraft.world.inventory.ShulkerBoxMenu)) {
            this.abortPacking(player, 40);
            return false;
        }

        UsageRestriction.ListType listType =
                (UsageRestriction.ListType) Configs.Special.AUTO_MANAGE_LIST_TYPE.getOptionListValue();
        if (!Configs.Special.AUTO_MANAGE_INVENTORY.getBooleanValue()
                || Configs.Special.AUTO_MANAGE_MODE.getOptionListValue() != AutoManageModeType.PACK_SHULKER
                || listType == UsageRestriction.ListType.NONE) {
            this.finishPacking(player, 20);
            return true;
        }
        boolean blacklist = listType == UsageRestriction.ListType.BLACKLIST;
        List<String> rules = blacklist
                ? Configs.Special.AUTO_MANAGE_BLACKLIST.getStrings()
                : Configs.Special.AUTO_MANAGE_WHITELIST.getStrings();
        Set<Item> workProtectedItems = collectActiveFillMaterials(player);

        // 容器槽位在前，玩家 36 格（背包 27 + 热键栏 9）在后；同时再用 slot.container 精确校验
        int boxSlots = Math.max(0, menu.slots.size() - 36);
        int selectedInvSlot = InventoryUtils.getSelectedSlot(player.getInventory());
        int movedActions = 0;

        for (int menuSlot = 0; menuSlot < menu.slots.size() && movedActions < 27; menuSlot++) {
            Slot slot = menu.slots.get(menuSlot);
            if (slot.container != player.getInventory()) {
                continue;
            }
            int invSlot = slot.getContainerSlot();
            if (invSlot < 0 || invSlot >= 36 || invSlot == this.packingBoxInvSlot || invSlot == selectedInvSlot) {
                continue;
            }
            ItemStack stack = slot.getItem();
            if (!isEligibleItem(stack, blacklist, rules, workProtectedItems, false)) {
                continue;
            }
            if (!canBoxAcceptAny(menu, boxSlots, stack)) {
                continue;
            }
            if (!menu.getCarried().isEmpty()) {
                break;
            }
            this.client.gameMode.handleInventoryMouseClick(
                    menu.containerId,
                    menuSlot,
                    0,
                    ClickType.QUICK_MOVE,
                    player
            );
            movedActions++;
        }

        long cooldown = Math.max(
                Configs.Special.AUTO_MANAGE_INTERVAL.getIntegerValue(),
                Configs.Core.QUICK_SHULKER_COOLDOWN.getIntegerValue()
        );
        if (movedActions == 0 && this.client.level != null) {
            this.nextNoSpaceRetryTick = this.client.level.getGameTime() + NO_SPACE_COOLDOWN_TICKS;
        }
        this.finishPacking(player, (int) Math.max(4, cooldown));
        return true;
    }

    private static ArrayDeque<DropTarget> collectDropTargets(LocalPlayer player, DropFilter filter) {
        Inventory inventory = player.getInventory();
        int selected = InventoryUtils.getSelectedSlot(inventory);
        boolean dropHotbar = Configs.Special.AUTO_MANAGE_DROP_HOTBAR.getBooleanValue();
        ArrayDeque<DropTarget> result = new ArrayDeque<>();
        // 从主背包开始，最后才扫描快捷栏。一次性操作只处理这次快照中的物品组。
        int slotCount = dropHotbar ? 36 : 27;
        for (int index = 0; index < slotCount; index++) {
            int invSlot = (index + 9) % 36;
            ItemStack stack = inventory.getItem(invSlot);
            if (invSlot != selected && filter.allows(stack)) {
                result.addLast(new DropTarget(invSlot, stack.copy()));
            }
        }
        return result;
    }

    private int dropBatch(LocalPlayer player, ArrayDeque<DropTarget> targets, DropFilter filter) {
        long tick = ClientPlayerTickManager.getCurrentHandlerTime();
        if (tick != this.dropBudgetTick) {
            this.dropBudgetTick = tick;
            this.dropActionsThisTick = 0;
        }
        int batchSize = Configs.Special.AUTO_MANAGE_DROP_BATCH_SIZE.getIntegerValue();
        Inventory inventory = player.getInventory();
        int dropped = 0;
        while (this.dropActionsThisTick < batchSize && !targets.isEmpty() && this.isSafeDropContext(player)) {
            DropTarget target = targets.removeFirst();
            int invSlot = target.invSlot();
            if (invSlot == InventoryUtils.getSelectedSlot(inventory)
                    || (invSlot < 9 && !Configs.Special.AUTO_MANAGE_DROP_HOTBAR.getBooleanValue())) {
                continue;
            }
            int menuSlot = findInventoryMenuSlot(player.inventoryMenu, inventory, invSlot);
            if (menuSlot < 0) {
                continue;
            }
            Slot slot = player.inventoryMenu.slots.get(menuSlot);
            ItemStack stack = slot.getItem();
            if (stack.isEmpty() || !slot.mayPickup(player) || !ItemStack.matches(stack, target.snapshot())
                    || !filter.allows(stack)) {
                continue;
            }
            this.dropActionsThisTick++;
            this.client.gameMode.handleInventoryMouseClick(
                    player.inventoryMenu.containerId, menuSlot, 1, ClickType.THROW, player
            );
            if (slot.getItem().isEmpty()) {
                dropped++;
            }
        }
        return dropped;
    }

    private boolean isSafeDropContext(LocalPlayer player) {
        return player == this.client.player && player.isAlive() && !player.isSpectator()
                && this.client.level != null && this.client.gameMode != null
                && !me.aleksilassila.litematica.printer.printer.zxy.inventory.InventoryUtils.isQuickShulkerWindowActive()
                && ZxyUtils.num == 0 && this.isSafeIdleContext(player);
    }

    private void tickPackShulker(LocalPlayer player, long now, boolean blacklist, List<String> rules, Set<Item> workProtected) {
        if (now < this.nextNoSpaceRetryTick) {
            return;
        }
        Inventory inventory = player.getInventory();
        int selectedSlot = InventoryUtils.getSelectedSlot(inventory);

        // 先收集背包里所有可装盒的物品样本
        int candidateCount = 0;
        ItemStack[] candidates = new ItemStack[36];
        for (int invSlot = 0; invSlot < 36; invSlot++) {
            if (invSlot == selectedSlot) {
                continue;
            }
            ItemStack stack = inventory.getItem(invSlot);
            if (isEligibleItem(stack, blacklist, rules, workProtected, false)) {
                candidates[candidateCount++] = stack;
            }
        }
        if (candidateCount == 0) {
            return;
        }

        // 按优先级挑选背包内单体潜影盒：1=含同类未满堆叠 -> 2=含同类且有空槽 -> 3=有空槽
        int bestBoxInvSlot = -1;
        int bestPriority = Integer.MAX_VALUE;
        for (int invSlot = 0; invSlot < 36; invSlot++) {
            ItemStack boxStack = inventory.getItem(invSlot);
            if (!isSingleShulkerBox(boxStack) || BlockUtils.isShulkerRecentlyOpened(invSlot)) {
                continue;
            }
            int priority = evaluateShulkerPriority(boxStack, candidates, candidateCount);
            if (priority < bestPriority) {
                bestPriority = priority;
                bestBoxInvSlot = invSlot;
                if (priority == 1) {
                    break;
                }
            }
        }

        if (bestBoxInvSlot < 0) {
            this.nextNoSpaceRetryTick = now + NO_SPACE_COOLDOWN_TICKS;
            return;
        }
        int shulkerMenuSlot = findInventoryMenuSlot(player.inventoryMenu, inventory, bestBoxInvSlot);
        if (shulkerMenuSlot < 0) {
            return;
        }

        ItemStack boxStack = inventory.getItem(bestBoxInvSlot);
        BlockUtils.openShulker(boxStack, shulkerMenuSlot);
        me.aleksilassila.litematica.printer.printer.zxy.inventory.InventoryUtils.markAutomatedQuickShulkerOpened();
        this.packingActive = true;
        this.packingBoxInvSlot = bestBoxInvSlot;
        this.packingDeadlineTick = now + PACK_OPEN_TIMEOUT_TICKS;
    }

    private boolean isSafeIdleContext(LocalPlayer player) {
        //#if MC >= 260200
        //$$ if (this.client.gui == null || this.client.gui.screen() != null) return false;
        //#else
        if (this.client.screen != null) return false;
        //#endif
        if (!player.containerMenu.equals(player.inventoryMenu) || !player.containerMenu.getCarried().isEmpty()) {
            return false;
        }
        return !me.aleksilassila.litematica.printer.printer.zxy.inventory.InventoryUtils.isOpenHandler
                && !BreakUtils.INSTANCE.isNeedHandle()
                && !EatUtils.isBusy();
    }

    private static boolean isEligibleItem(ItemStack stack, boolean blacklist, List<String> rules,
                                          Set<Item> workProtected, boolean dropMode) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        Item item = stack.getItem();
        if (isAlwaysProtected(stack, item)) {
            return false;
        }
        if ((blacklist || dropMode) && workProtected.contains(item)) {
            return false;
        }
        if (blacklist && isBlacklistExtraProtected(stack, item)) {
            return false;
        }
        boolean matched = matchesRules(rules, stack);
        return blacklist ? !matched : matched;
    }

    private static boolean isAlwaysProtected(ItemStack stack, Item item) {
        if (item == Items.AIR || item instanceof BundleItem || isShulkerItem(item)) {
            return true;
        }
        return false;
    }

    private static boolean isBlacklistExtraProtected(ItemStack stack, Item item) {
        if (stack.isDamageableItem() || stack.isEnchanted()) {
            return true;
        }
        if (item == Items.TOTEM_OF_UNDYING || item == Items.FIREWORK_ROCKET) {
            return true;
        }
        return stack.get(DataComponents.FOOD) != null;
    }

    private static boolean matchesRules(List<String> rules, ItemStack stack) {
        if (rules == null || rules.isEmpty()) {
            return false;
        }
        for (String rule : rules) {
            if (rule != null && !rule.isEmpty() && PinYinSearchUtils.matchItemName(rule, stack)) {
                return true;
            }
        }
        return false;
    }

    private static Set<Item> collectActiveFillMaterials(LocalPlayer player) {
        Set<Item> protectedItems = new HashSet<>();
        if (!ConfigUtils.isPrinterEnable()) {
            return protectedItems;
        }
        if (ConfigUtils.isTrenchMode() || ConfigUtils.isFillMode() || ConfigUtils.isFluidMode()) {
            for (Item item : ClientPlayerTickManager.FILL.resolveFluidFillItemsForTrench(player)) {
                if (item != null && item != Items.AIR) {
                    protectedItems.add(item);
                }
            }
        }
        return protectedItems;
    }

    private static boolean isShulkerItem(Item item) {
        return Block.byItem(item) instanceof ShulkerBoxBlock
                || BuiltInRegistries.ITEM.getKey(item).getPath().contains("shulker_box");
    }

    private static boolean isSingleShulkerBox(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getCount() == 1 && isShulkerItem(stack.getItem());
    }

    private static int evaluateShulkerPriority(ItemStack boxStack, ItemStack[] candidates, int candidateCount) {
        NonNullList<ItemStack> stored;
        try {
            stored = fi.dy.masa.malilib.util.InventoryUtils.getStoredItems(boxStack, 27);
        } catch (Exception ignored) {
            return Integer.MAX_VALUE;
        }
        boolean hasPartialMatch = false;
        boolean hasAnyMatch = false;
        int emptySlots = Math.max(0, 27 - stored.size());
        for (ItemStack slotStack : stored) {
            if (slotStack.isEmpty()) {
                emptySlots++;
                continue;
            }
            for (int i = 0; i < candidateCount; i++) {
                ItemStack candidate = candidates[i];
                if (ItemStack.isSameItemSameComponents(slotStack, candidate)) {
                    hasAnyMatch = true;
                    if (slotStack.getCount() < slotStack.getMaxStackSize()) {
                        hasPartialMatch = true;
                    }
                }
            }
        }
        if (hasPartialMatch) return 1;
        if (hasAnyMatch && emptySlots > 0) return 2;
        if (emptySlots > 0) return 3;
        return Integer.MAX_VALUE;
    }

    private static boolean canBoxAcceptAny(AbstractContainerMenu menu, int boxSlots, ItemStack stack) {
        for (int i = 0; i < boxSlots && i < menu.slots.size(); i++) {
            Slot boxSlot = menu.slots.get(i);
            if (boxSlot.container instanceof Inventory) {
                continue;
            }
            ItemStack current = boxSlot.getItem();
            if (current.isEmpty() && boxSlot.mayPlace(stack)) {
                return true;
            }
            if (!current.isEmpty()
                    && ItemStack.isSameItemSameComponents(current, stack)
                    && current.getCount() < Math.min(boxSlot.getMaxStackSize(current), current.getMaxStackSize())) {
                return true;
            }
        }
        return false;
    }

    private static int findInventoryMenuSlot(AbstractContainerMenu menu, Inventory inventory, int invSlot) {
        for (int i = 0; i < menu.slots.size(); i++) {
            Slot slot = menu.slots.get(i);
            if (slot.container == inventory && slot.getContainerSlot() == invSlot) {
                return i;
            }
        }
        return -1;
    }

    private void finishPacking(@org.jetbrains.annotations.Nullable LocalPlayer player, int cooldownTicks) {
        this.packingActive = false;
        this.packingBoxInvSlot = -1;
        this.packingDeadlineTick = 0L;
        if (this.client.level != null) {
            this.nextActionTick = this.client.level.getGameTime() + Math.max(1, cooldownTicks);
        }
        if (player != null && !player.containerMenu.equals(player.inventoryMenu)) {
            me.aleksilassila.litematica.printer.printer.zxy.inventory.InventoryUtils
                    .closeAutomatedQuickShulkerContainer(player);
        } else {
            me.aleksilassila.litematica.printer.printer.zxy.inventory.InventoryUtils
                    .clearAutomatedQuickShulkerScreenProtection();
        }
    }

    private void abortPacking(LocalPlayer player, int backoffTicks) {
        this.packingActive = false;
        this.packingBoxInvSlot = -1;
        this.packingDeadlineTick = 0L;
        if (this.client.level != null && backoffTicks > 0) {
            this.nextActionTick = this.client.level.getGameTime() + backoffTicks;
        }
        if (player != null && !player.containerMenu.equals(player.inventoryMenu)) {
            me.aleksilassila.litematica.printer.printer.zxy.inventory.InventoryUtils
                    .closeAutomatedQuickShulkerContainer(player);
        } else {
            me.aleksilassila.litematica.printer.printer.zxy.inventory.InventoryUtils
                    .clearAutomatedQuickShulkerScreenProtection();
        }
    }
}
