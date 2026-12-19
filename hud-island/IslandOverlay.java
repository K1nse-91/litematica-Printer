package me.aleksilassila.litematica.printer.mixin.printer.mc;
import me.aleksilassila.litematica.printer.gui.PrinterHud;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value=net.minecraft.client.gui.HUD_CLASS.class, priority=100)
public abstract class IslandOverlay {
    @Inject(method="extractRenderState", at=@At("TAIL"))
    private void printer$lastLayer(GuiGraphicsExtractor graphics, DeltaTracker delta, CallbackInfo ci) {
        PrinterHud.flushIsland(graphics,HUD_HIDDEN);
    }
}
