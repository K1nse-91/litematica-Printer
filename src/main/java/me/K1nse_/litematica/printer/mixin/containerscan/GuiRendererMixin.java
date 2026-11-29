package me.K1nse_.litematica.printer.mixin.containerscan;

//#if MC >= 260100
import me.K1nse_.litematica.printer.containerscan.PopupItemOpacity;
import net.minecraft.client.gui.render.GuiItemAtlas;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.state.gui.GuiItemRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

@Mixin(GuiRenderer.class)
abstract class GuiRendererMixin {
    @ModifyConstant(method = "submitBlitFromItemAtlas", constant = @Constant(intValue = -1))
    private int containerScan$tintItem(int color, GuiItemRenderState item, GuiItemAtlas.SlotView slot) {
        return PopupItemOpacity.applyTint(color, item);
    }
}
//#else
//$$ import net.minecraft.client.Minecraft;
//$$ import org.spongepowered.asm.mixin.Mixin;
//$$
//$$ @Mixin(Minecraft.class)
//$$ abstract class GuiRendererMixin {
//$$ }
//#endif
