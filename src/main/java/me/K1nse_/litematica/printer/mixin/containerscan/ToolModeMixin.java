package me.K1nse_.litematica.printer.mixin.containerscan;

//#if MC >= 260100
import fi.dy.masa.litematica.tool.ToolMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = ToolMode.class, remap = false)
enum ToolModeMixin {
    LITEMATICA_CONTAINER_SCAN("litematica_container_scan", "container_scan.title", false, false);

    @Shadow
    ToolModeMixin(String configName, String translationKey, boolean creativeOnly, boolean usesSchematic) {
    }
}
//#else
//$$ import net.minecraft.client.Minecraft;
//$$ import org.spongepowered.asm.mixin.Mixin;
//$$
//$$ @Mixin(Minecraft.class)
//$$ abstract class ToolModeMixin {
//$$ }
//#endif
