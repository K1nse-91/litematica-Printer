package me.aleksilassila.litematica.printer.mixin.printer.mc;

import me.aleksilassila.litematica.printer.gui.IslandGlass;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GuiRenderer.class)
public abstract class GlassRendererMixin {
    @Shadow @Final private GuiRenderState renderState;

    @Inject(method="prepare()V",at=@At("HEAD"),require=0)
    private void printer$beforeGui(CallbackInfo ci) {
        if (IslandGlass.pending()) IslandGlass.prepare(renderState);
    }

    @Inject(method="close()V",at=@At("HEAD"),require=0)
    private void printer$releaseGlass(CallbackInfo ci) {
        IslandGlass.release();
    }
}
