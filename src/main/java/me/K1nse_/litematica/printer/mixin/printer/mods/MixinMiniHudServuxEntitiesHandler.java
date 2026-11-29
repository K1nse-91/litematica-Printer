package me.K1nse_.litematica.printer.mixin.printer.mods;

//#if MC >= 260100
import fi.dy.masa.malilib.network.IClientPayloadData;
import me.K1nse_.litematica.printer.utils.servux.ServuxContainerSync;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 旁路观察 MiniHUD 接收到的 servux:entity_data 数据包，避免与 MiniHUD 抢占同通道。
 */
@Pseudo
@Mixin(targets = "fi.dy.masa.minihud.network.ServuxEntitiesHandler", remap = false)
public abstract class MixinMiniHudServuxEntitiesHandler {
    @Inject(method = "decodeClientData", at = @At("HEAD"), require = 0)
    private void litematica_printer$observeServuxEntityData(
            Identifier channel,
            IClientPayloadData packet,
            CallbackInfo ci
    ) {
        ServuxContainerSync.observeMiniHudPacket(channel, packet);
    }
}
//#else
//$$ import org.spongepowered.asm.mixin.Mixin;
//$$ import org.spongepowered.asm.mixin.Pseudo;
//$$
//$$ @Pseudo
//$$ @Mixin(targets = "fi.dy.masa.minihud.network.ServuxEntitiesHandler", remap = false)
//$$ public abstract class MixinMiniHudServuxEntitiesHandler {
//$$ }
//#endif
