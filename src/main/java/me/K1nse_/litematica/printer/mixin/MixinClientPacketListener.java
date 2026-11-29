package me.K1nse_.litematica.printer.mixin;

import me.K1nse_.litematica.printer.printer.zxy.inventory.InventoryUtils;
import me.K1nse_.litematica.printer.printer.zxy.inventory.SwitchItem;
import me.K1nse_.litematica.printer.utils.mods.AxShulkersCache;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ClientboundContainerClosePacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import static me.K1nse_.litematica.printer.printer.zxy.inventory.InventoryUtils.isOpenHandler;
import static me.K1nse_.litematica.printer.printer.zxy.inventory.SwitchItem.reSwitchItem;

@Mixin(ClientPacketListener.class)
public abstract class MixinClientPacketListener {

    @Inject(at = @At("TAIL"), method = "handleContainerContent")
    public void onInventory(ClientboundContainerSetContentPacket packet, CallbackInfo ci) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null && player.containerMenu != player.inventoryMenu) {
            String uuid;
            if (isOpenHandler) {
                uuid = InventoryUtils.getOpeningShulkerUuid();
            } else if (reSwitchItem != null) {
                uuid = SwitchItem.getActiveReturningUuid();
            } else {
                uuid = AxShulkersCache.consumePendingManualUuid(player.containerMenu);
            }
            if (uuid != null) {
                AxShulkersCache.recordMenu(uuid, player.containerMenu);
            }
        }
        if (isOpenHandler) {
            InventoryUtils.switchInv();
        }
        if (reSwitchItem != null) {
            SwitchItem.reSwitchItem();
        }
    }

    @Inject(at = @At("TAIL"), method = "handleContainerSetSlot")
    public void onContainerSetSlot(ClientboundContainerSetSlotPacket packet, CallbackInfo ci) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null && player.containerMenu != player.inventoryMenu) {
            AxShulkersCache.onActiveMenuSlotChanged(player.containerMenu);
        }
    }

    @Inject(at = @At("TAIL"), method = "handleContainerClose")
    public void onContainerClose(ClientboundContainerClosePacket packet, CallbackInfo ci) {
        AxShulkersCache.onMenuClosed(packet.getContainerId());
    }
}
