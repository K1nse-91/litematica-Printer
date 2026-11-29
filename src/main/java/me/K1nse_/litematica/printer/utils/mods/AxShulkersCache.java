package me.K1nse_.litematica.printer.utils.mods;

import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AxShulkers 潜影盒按 UUID 的会话级库存缓存：
 * 记录每次打开（自动盲开取物 / 玩家手动查看）后服务器下发的真实格位内容，
 * 后续取料优先命中缓存直达目标盒，彻底避免每次换材料都从头逐盒盲开。
 */
public final class AxShulkersCache {
    private static final int MAX_CACHED_BOXES = 512;
    private static final long MANUAL_OPEN_EXPIRY_TICKS = 25L;

    private static final Map<String, List<ItemStack>> CACHE = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, List<ItemStack>> eldest) {
            return size() > MAX_CACHED_BOXES;
        }
    };

    private static @Nullable String pendingManualUuid;
    private static long pendingManualUntilTick = Long.MIN_VALUE;

    private static int activeContainerId = -1;
    private static @Nullable String activeUuid;

    private AxShulkersCache() {
    }

    public static void reset() {
        CACHE.clear();
        clearPendingManualOpen();
        clearActiveMenu();
    }

    public static void clearPendingManualOpen() {
        pendingManualUuid = null;
        pendingManualUntilTick = Long.MIN_VALUE;
    }

    public static void clearActiveMenu() {
        activeContainerId = -1;
        activeUuid = null;
    }

    public static void markPendingManualOpen(ItemStack stack) {
        String uuid = ShulkerUtils.getAxShulkersUuid(stack);
        if (uuid == null || !isShulkerBoxItem(stack)) {
            return;
        }
        pendingManualUuid = uuid;
        pendingManualUntilTick = currentGameTick() + MANUAL_OPEN_EXPIRY_TICKS;
    }

    public static @Nullable String consumePendingManualUuid(AbstractContainerMenu menu) {
        if (pendingManualUuid == null || menu == null) {
            return null;
        }
        long now = currentGameTick();
        if (now > pendingManualUntilTick) {
            clearPendingManualOpen();
            return null;
        }
        int containerSize = getContainerSize(menu);
        // AxShulkers 打开的是单潜影盒 27 格容器界面
        if (containerSize != 27) {
            return null;
        }
        String uuid = pendingManualUuid;
        clearPendingManualOpen();
        return uuid;
    }

    public static void bindActiveMenu(int containerId, @Nullable String uuid) {
        if (uuid == null || uuid.isEmpty()) {
            clearActiveMenu();
            return;
        }
        activeContainerId = containerId;
        activeUuid = uuid;
    }

    public static void recordMenu(@Nullable String uuid, @Nullable AbstractContainerMenu menu) {
        if (uuid == null || uuid.isEmpty() || menu == null) {
            return;
        }
        int containerSize = getContainerSize(menu);
        if (containerSize <= 0 || containerSize > menu.slots.size()) {
            return;
        }
        List<ItemStack> snapshot = new ArrayList<>(containerSize);
        for (int i = 0; i < containerSize; i++) {
            ItemStack stack = menu.slots.get(i).getItem();
            snapshot.add(stack.isEmpty() ? ItemStack.EMPTY : stack.copy());
        }
        CACHE.put(uuid, List.copyOf(snapshot));
        activeContainerId = menu.containerId;
        activeUuid = uuid;
    }

    public static void onActiveMenuSlotChanged(@Nullable AbstractContainerMenu menu) {
        if (menu == null || activeUuid == null || menu.containerId != activeContainerId) {
            return;
        }
        recordMenu(activeUuid, menu);
    }

    public static void onMenuClosed(int containerId) {
        if (activeContainerId == containerId) {
            clearActiveMenu();
        }
    }

    public static boolean isCached(@Nullable String uuid) {
        return uuid != null && CACHE.containsKey(uuid);
    }

    public static boolean containsItem(@Nullable String uuid, @Nullable Item item) {
        if (uuid == null || item == null) {
            return false;
        }
        List<ItemStack> stacks = CACHE.get(uuid);
        if (stacks == null) {
            return false;
        }
        for (ItemStack stack : stacks) {
            if (!stack.isEmpty() && stack.is(item)) {
                return true;
            }
        }
        return false;
    }

    public static int countItem(@Nullable String uuid, @Nullable Item item) {
        if (uuid == null || item == null) {
            return 0;
        }
        List<ItemStack> stacks = CACHE.get(uuid);
        if (stacks == null) {
            return 0;
        }
        int total = 0;
        for (ItemStack stack : stacks) {
            if (!stack.isEmpty() && stack.is(item)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    public static void invalidate(@Nullable String uuid) {
        if (uuid != null) {
            CACHE.remove(uuid);
        }
    }

    private static int getContainerSize(AbstractContainerMenu menu) {
        if (menu.slots.isEmpty()) {
            return 0;
        }
        Slot first = menu.slots.get(0);
        if (first.container instanceof Inventory) {
            return 0;
        }
        return first.container.getContainerSize();
    }

    private static boolean isShulkerBoxItem(ItemStack stack) {
        return !stack.isEmpty()
                && BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().contains("shulker_box");
    }

    private static long currentGameTick() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level == null ? 0L : mc.level.getGameTime();
    }
}
