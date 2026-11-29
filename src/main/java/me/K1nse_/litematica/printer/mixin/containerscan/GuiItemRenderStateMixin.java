package me.K1nse_.litematica.printer.mixin.containerscan;

//#if MC >= 260100
import me.K1nse_.litematica.printer.containerscan.PopupItemOpacity;
import net.minecraft.client.renderer.state.gui.GuiItemRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(GuiItemRenderState.class)
abstract class GuiItemRenderStateMixin implements PopupItemOpacity.Tinted {
    @Unique
    private final int containerScan$itemTint = PopupItemOpacity.currentTint();

    @Override
    public int containerScan$itemTint() {
        return containerScan$itemTint;
    }
}
//#else
//$$ import net.minecraft.client.Minecraft;
//$$ import org.spongepowered.asm.mixin.Mixin;
//$$
//$$ @Mixin(Minecraft.class)
//$$ abstract class GuiItemRenderStateMixin {
//$$ }
//#endif
