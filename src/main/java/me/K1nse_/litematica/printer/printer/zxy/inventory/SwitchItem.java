package me.K1nse_.litematica.printer.printer.zxy.inventory;

import fi.dy.masa.malilib.util.InventoryUtils;
import me.K1nse_.litematica.printer.I18n;
import me.K1nse_.litematica.printer.utils.minecraft.MessageUtils;
import me.K1nse_.litematica.printer.utils.mods.AxShulkersCache;
import me.K1nse_.litematica.printer.utils.mods.ModLoadUtils;
import me.K1nse_.litematica.printer.utils.mods.ShulkerUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

public class SwitchItem {
    @NotNull
    static Minecraft client = Minecraft.getInstance();
    public static ItemStack reSwitchItem = null;
    public static Map<ItemStack, ItemStatistics> itemStacks = new HashMap<>();

    public static void removeItem(ItemStack itemStack) {
        itemStacks.remove(itemStack);
    }

    public static void syncUseTime(ItemStack itemStack) {
        ItemStatistics itemStatistics = itemStacks.get(itemStack);
        if (itemStatistics != null) itemStatistics.syncUseTime();
    }

    public static void newItem(ItemStack itemStack, int slot, int shulkerBox) {
        if (shulkerBox != -1) itemStacks.put(itemStack, new ItemStatistics(slot, shulkerBox));
    }

    public static void openInv(ItemStack itemStack) {
        if (!client.player.containerMenu.equals(client.player.inventoryMenu) || ModLoadUtils.closeScreen > 0) {
            return;
        }
        AbstractContainerMenu sc = client.player.containerMenu;
        if (sc.slots.stream().skip(9).limit(sc.slots.size() - 10)
                .noneMatch(slot -> InventoryUtils.areStacksEqual(slot.getItem(), reSwitchItem))) {
            itemStacks.remove(reSwitchItem);
            reSwitchItem = null;
            return;
        }
        ItemStatistics itemStatistics = itemStacks.get(itemStack);
        if (itemStatistics != null) {
            if (ShulkerUtils.openShulker(sc.slots.get(itemStatistics.shulkerBoxSlot).getItem(), itemStatistics.shulkerBoxSlot)) {
                ModLoadUtils.closeScreen++;
            } else {
                removeItem(reSwitchItem);
                reSwitchItem = null;
            }
        } else {
            removeItem(reSwitchItem);
            reSwitchItem = null;
        }
    }

    /**
     * 检查所有已记录的物品，找到最近一次使用的物品（useTime最小），
     * 并尝试自动打开该物品的背包界面进行操作。
     * 如果没有可用物品，则在游戏界面显示“背包已满，请先清理”的提示。
     */
    public static void checkItems() {
        final long[] min = {System.currentTimeMillis()};
        AtomicReference<ItemStack> key = new AtomicReference<>();
        itemStacks.keySet().forEach(k -> {
            long useTime = itemStacks.get(k).useTime;
            if (useTime < min[0]) {
                min[0] = useTime;
                key.set(k);
            }
        });
        ItemStack itemStack = key.get();
        if (itemStack != null) {
            reSwitchItem = itemStack;
            openInv(itemStack);
        } else MessageUtils.setOverlayMessage(I18n.INVENTORY_FULL.getName(), false);
    }

    public static @org.jetbrains.annotations.Nullable String getActiveReturningUuid() {
        if (reSwitchItem == null || client.player == null) {
            return null;
        }
        ItemStatistics stats = itemStacks.get(reSwitchItem);
        if (stats == null || stats.shulkerBoxSlot < 0 || stats.shulkerBoxSlot >= client.player.inventoryMenu.slots.size()) {
            return null;
        }
        return ShulkerUtils.getAxShulkersUuid(client.player.inventoryMenu.slots.get(stats.shulkerBoxSlot).getItem());
    }

    public static void reSwitchItem() {
        if (client.player == null || reSwitchItem == null) return;
        LocalPlayer player = client.player;
        AbstractContainerMenu sc = player.containerMenu;
        if (sc.equals(player.inventoryMenu)) return;

        String returningUuid = getActiveReturningUuid();
        List<Integer> sameItem = new ArrayList<>();
        for (int i = 0; i < sc.slots.size(); i++) {
            Slot slot = sc.slots.get(i);
            if (!(slot.container instanceof Inventory) &&
                    InventoryUtils.areStacksEqual(reSwitchItem, slot.getItem()) &&
                    slot.getItem().getCount() < slot.getItem().getMaxStackSize()
            ) sameItem.add(i);
            if (slot.container instanceof Inventory && client.gameMode != null && InventoryUtils.areStacksEqual(slot.getItem(), reSwitchItem)) {
                int slot1 = itemStacks.get(reSwitchItem).slot;
                boolean reInv = false;
                //检查记录的槽位是否有物品
                if (sc.slots.get(slot1).getItem().isEmpty()) {
                    client.gameMode.handleContainerInput(sc.containerId, i, 0, ContainerInput.PICKUP, client.player);
                    client.gameMode.handleContainerInput(sc.containerId, slot1, 0, ContainerInput.PICKUP, client.player);
                    reInv = true;
                } else {
                    int count = reSwitchItem.getCount();
                    client.gameMode.handleContainerInput(sc.containerId, i, 0, ContainerInput.PICKUP, client.player);
                    for (Integer integer : sameItem) {
                        int count1 = sc.slots.get(integer).getItem().getCount();
                        int maxCount = sc.slots.get(integer).getItem().getMaxStackSize();
                        int i1 = maxCount - count1;
                        count -= i1;
                        client.gameMode.handleContainerInput(sc.containerId, integer, 0, ContainerInput.PICKUP, client.player);
                        if (count <= 0) reInv = true;
                    }
                }
                if (returningUuid != null) {
                    AxShulkersCache.recordMenu(returningUuid, sc);
                }
                removeItem(reSwitchItem);
                reSwitchItem = null;
                player.closeContainer();
                AxShulkersCache.onMenuClosed(sc.containerId);
                if (!reInv) {
                    MessageUtils.setOverlayMessage(I18n.INVENTORY_RESTORE_FAILED.getName(), false);
                }
                client.gameMode.handleContainerInput(sc.containerId, i, 0, ContainerInput.PICKUP, client.player);
                return;
            }
        }
    }

    public static void reSet() {
        reSwitchItem = null;
        itemStacks = new HashMap<>();
    }

    public static class ItemStatistics {
        public int slot;
        public int shulkerBoxSlot;
        public long useTime = System.currentTimeMillis();

        public ItemStatistics(int slot, int shulkerBox) {
            this.slot = slot;
            this.shulkerBoxSlot = shulkerBox;
        }

        public void syncUseTime() {
            this.useTime = System.currentTimeMillis();
        }
    }
}
