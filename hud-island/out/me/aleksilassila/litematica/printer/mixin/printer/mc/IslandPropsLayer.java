package me.aleksilassila.litematica.printer.mixin.printer.mc;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.render.pip.*;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.state.gui.pip.GuiSkinRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import me.aleksilassila.litematica.printer.gui.MascotProps;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GuiSkinRenderer.class)
public abstract class IslandPropsLayer MASCOT_PARENT {
    // 26.1.2 uses the renderer's own buffer before endBatch. Later versions
    // submit the prop geometry with the exact same view and depth buffer.
    MASCOT_CONSTRUCTOR
    @Inject(method="renderToTexture(Lnet/minecraft/client/renderer/state/gui/pip/GuiSkinRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;MASCOT_DESCRIPTOR)V",at=MASCOT_AT)
    private void printer$props(GuiSkinRenderState state,PoseStack pose,MASCOT_COLLECTOR CallbackInfo ci) {
        var model=MascotProps.forPlayer(state.playerModel());
        if (model!=null) {
            MASCOT_SUBMIT
        }
        me.aleksilassila.litematica.printer.gui.MascotItem.draw(state.playerModel(),pose,MASCOT_BUFFER);
    }
}