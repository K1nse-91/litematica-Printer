package me.aleksilassila.litematica.printer.bedrock.mixin;

import me.aleksilassila.litematica.printer.bedrock.util.NetworkUtils;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.prediction.BlockStatePredictionHandler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = ClientLevel.class, priority = 1010)
public abstract class ClientLevelMixin implements NetworkUtils.SequenceExtension {
    //#if MC > 11802
    @Final
    @Shadow
    private BlockStatePredictionHandler blockStatePredictionHandler;

    @Override
    public int litematica_printer_bedrock$getSequence() {
        try (BlockStatePredictionHandler pendingUpdateManager = this.blockStatePredictionHandler.startPredicting()) {
            return pendingUpdateManager.currentSequence();
        }
    }
    //#endif
}
