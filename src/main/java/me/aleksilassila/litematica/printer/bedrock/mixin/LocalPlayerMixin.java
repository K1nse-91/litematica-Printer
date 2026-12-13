package me.aleksilassila.litematica.printer.bedrock.mixin;

import me.aleksilassila.litematica.printer.bedrock.BedrockEngine;
import me.aleksilassila.litematica.printer.bedrock.task.TaskManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import static me.aleksilassila.litematica.printer.bedrock.BedrockEngine.player;
import static me.aleksilassila.litematica.printer.bedrock.BedrockEngine.level;

@Mixin(value = LocalPlayer.class, priority = 1010)
public abstract class LocalPlayerMixin {
    @Inject(at = @At(value = "HEAD"), method = "tick")
    public void tick(CallbackInfo ci) {
        updateGameVariable();
        if (!BedrockEngine.gameVariableIsValid() || (Object) this != BedrockEngine.player) return;
        if (TaskManager.getInstance().isRunning()) {
            TaskManager.getInstance().tick();
        }
    }

    @Unique
    private void updateGameVariable() {
        BedrockEngine.initGameVariable();
    }
}
