package me.aleksilassila.litematica.printer.mixin.printer.mc;

import me.aleksilassila.litematica.printer.gui.IslandAdvisor;
import me.aleksilassila.litematica.printer.utils.AutoInventoryController;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AutoInventoryController.class)
public abstract class IslandInventoryMixin {
    @Inject(method="dropBatch",at=@At("RETURN"),require=0)
    private void printer$dropped(CallbackInfoReturnable<Integer> ci){
        if(ci.getReturnValueI()>0)IslandAdvisor.inventory(false);
    }

    @Inject(method="onContainerContent",at=@At(value="INVOKE",shift=At.Shift.AFTER,
        target="Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;handleContainerInput(IIILnet/minecraft/world/inventory/ContainerInput;Lnet/minecraft/world/entity/player/Player;)V"),require=0)
    private void printer$packed(CallbackInfoReturnable<Boolean> ci){
        IslandAdvisor.inventory(true);
    }
}
