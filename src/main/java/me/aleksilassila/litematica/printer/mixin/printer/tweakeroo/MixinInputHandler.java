package me.aleksilassila.litematica.printer.mixin.printer.tweakeroo;

import me.aleksilassila.litematica.printer.config.Configs;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.level.ClipContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = "fi.dy.masa.tweakeroo.event.InputHandler", remap = false)
public abstract class MixinInputHandler {
    @Redirect(
            method = "onMouseClick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/player/LocalPlayer;isCreative()Z"
            ),
            require = 0
    )
    private boolean litematica_printer$allowAngelBlockOutsideCreative(LocalPlayer player) {
        if (!Configs.Special.TWEAKEROO_ANGEL_BLOCK_MAY_BUILD.getBooleanValue()) {
            return player.isCreative();
        }

        return player.isCreative() || player.getAbilities().mayBuild;
    }

    // 凭空放置的射线不再把水当成落点，改成和陆地/空中一致的“视线末端那一格”。
    // 注意：Mixin 禁止用 @Redirect 重定向构造器（<init>）的 INVOKE（会抛
    // Illegal @Redirect of constructor 导致进游戏即崩），所以这里改为重定向
    // tweakeroo 传给 ClipContext 的流体参数来源——ClipContext.Fluid.SOURCE_ONLY 的字段读取。
    @Redirect(
            method = "onMouseClick",
            at = @At(
                    value = "FIELD",
                    target = "Lnet/minecraft/world/level/ClipContext$Fluid;SOURCE_ONLY:Lnet/minecraft/world/level/ClipContext$Fluid;"
            ),
            require = 0
    )
    private ClipContext.Fluid litematica_printer$angelBlockFluid() {
        return Configs.Special.TWEAKEROO_ANGEL_BLOCK_MAY_BUILD.getBooleanValue()
                ? ClipContext.Fluid.NONE
                : ClipContext.Fluid.SOURCE_ONLY;
    }
}
