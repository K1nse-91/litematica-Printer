package me.K1nse_.litematica.printer.mixin.containerscan;

//#if MC >= 260100
import fi.dy.masa.litematica.tool.ToolMode;
import me.K1nse_.litematica.printer.containerscan.ContainerScanClient;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ToolMode.class, remap = false)
abstract class ToolModeCycleMixin {
    @Inject(method = "cycle", at = @At("RETURN"), cancellable = true)
    private void containerScan$skipWhenDisabled(Player player, boolean forward, CallbackInfoReturnable<ToolMode> cir) {
        ToolMode result = cir.getReturnValue();
        if (result != null
                && !ContainerScanClient.isFeatureEnabled()
                && "LITEMATICA_CONTAINER_SCAN".equals(result.name())
                && (Object) this != result) {
            cir.setReturnValue(result.cycle(player, forward));
        }
    }
}
//#else
//$$ import net.minecraft.client.Minecraft;
//$$ import org.spongepowered.asm.mixin.Mixin;
//$$
//$$ @Mixin(Minecraft.class)
//$$ abstract class ToolModeCycleMixin {
//$$ }
//#endif
