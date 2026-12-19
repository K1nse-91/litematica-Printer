package me.aleksilassila.litematica.printer.mixin.printer.mc;

import me.aleksilassila.litematica.printer.gui.PrinterSessionTimer;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public abstract class SessionClockMixin {
    @Inject(method = {"tick()V", "disconnect(Lnet/minecraft/client/gui/screens/Screen;ZZ)V"}, at = @At("RETURN"))
    private void printer$syncSessionClock(CallbackInfo ci) {
        PrinterSessionTimer.tick();
    }
}
