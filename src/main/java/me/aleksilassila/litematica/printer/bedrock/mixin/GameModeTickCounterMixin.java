/*
 * 缝合自 bunnyi116/fabric-bedrock-miner（原类：com.github.bunnyi116.bedrockminer.mixin.MinecraftMixin，名字有误导——实际目标是 MultiPlayerGameMode）。
 * 改动：类名改为 GameModeTickCounterMixin；原 dev.Context 的 tick 计数并入 BedrockEngine.contextTicks。
 */
package me.aleksilassila.litematica.printer.bedrock.mixin;

import me.aleksilassila.litematica.printer.bedrock.BedrockEngine;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MultiPlayerGameMode.class)
public class GameModeTickCounterMixin {
    @Inject(method = "tick", at = @At("HEAD"))
    private void tick(CallbackInfo ci) {
        BedrockEngine.contextTicks++;
    }
}
