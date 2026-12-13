package me.aleksilassila.litematica.printer.utils;

import me.aleksilassila.litematica.printer.Reference;
import me.aleksilassila.litematica.printer.config.Configs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Optional integration with Take It Out's world containers. */
public final class TakeItOutCompat {
    private static final long REQUEST_INTERVAL_NANOS = 500_000_000L;
    private static final long RESPONSE_TIMEOUT_NANOS = 4_000_000_000L;
    private static final String CLIENT_CLASS = "net.maxbel.takeitout.client.TakeitoutClient";
    private static final String SOURCES_CLASS = "net.maxbel.takeitout.client.WorldContainerSources";

    private static @Nullable Bridge bridge;
    private static boolean unavailable;
    private static @Nullable Item pending;
    private static long requestedAt;
    private static long nextRequest;

    private TakeItOutCompat() {
    }

    public static boolean isLoaded() {
        return ModUtils.isLoadMod("takeitout");
    }

    static void requestMissing(LocalPlayer player, Item[] alternatives) {
        if (!Configs.Special.TAKE_IT_OUT_REFILL.getBooleanValue() || !ConfigUtils.isPrinterEnable()
                || unavailable || !isLoaded() || player.containerMenu != player.inventoryMenu) {
            return;
        }
        if (Configs.Core.QUICK_SHULKER.getBooleanValue()) {
            for (Item item : alternatives) {
                if (item != null && item != Items.AIR && InventoryUtils.countAvailableIncludingShulkers(player, item) > 0) {
                    return;
                }
            }
        }
        long now = System.nanoTime();
        if (pending != null) {
            if (!InventoryUtils.playerHasItemInInventory(player, pending) && now - requestedAt < RESPONSE_TIMEOUT_NANOS) {
                return;
            }
            pending = null;
        }
        if (nextRequest != 0 && now - nextRequest < 0) {
            return;
        }
        nextRequest = now + REQUEST_INTERVAL_NANOS;
        try {
            if (bridge == null) {
                bridge = Bridge.resolve();
            }
            if (!bridge.autoTakeout().getBoolean(null)
                    || bridge.awaiting().get(null) instanceof ItemStack awaiting && !awaiting.isEmpty()) {
                return;
            }
            for (Item item : alternatives) {
                if (item == null || item == Items.AIR || InventoryUtils.playerHasItemInInventory(player, item)
                        || (Configs.Print.PRINT_ONLY_EMPTY_SHULKER.getBooleanValue() && InventoryUtils.isShulkerItem(item))) {
                    continue;
                }
                Object sent = bridge.request().invoke(null, Minecraft.getInstance(), new ItemStack(item),
                        bridge.singleItem().getBoolean(null), false);
                if (Boolean.TRUE.equals(sent)) {
                    pending = item;
                    requestedAt = now;
                    break;
                }
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ex) {
            unavailable = true;
            Reference.LOGGER.warn("Take It Out world-container integration is unavailable", ex);
        }
    }

    public static boolean isWaitingFor(Item item) {
        return Configs.Special.TAKE_IT_OUT_REFILL.getBooleanValue() && pending == item
                && System.nanoTime() - requestedAt < RESPONSE_TIMEOUT_NANOS;
    }

    public static void reset() {
        pending = null;
        nextRequest = 0;
    }

    private record Bridge(Method request, Field autoTakeout, Field awaiting, Field singleItem) {
        private static Bridge resolve() throws ReflectiveOperationException {
            Class<?> clientClass = Class.forName(CLIENT_CLASS);
            Class<?> sourcesClass = Class.forName(SOURCES_CLASS);
            return new Bridge(sourcesClass.getMethod("requestStack",
                    Minecraft.class, ItemStack.class, boolean.class, boolean.class),
                    clientClass.getField("AUTOTAKEOUT"),
                    clientClass.getField("awaitingStack"),
                    clientClass.getField("TAKE_SINGLE_ITEM_MODE"));
        }
    }
}
