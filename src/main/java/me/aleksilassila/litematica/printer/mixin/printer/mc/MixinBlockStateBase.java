package me.aleksilassila.litematica.printer.mixin.printer.mc;

import me.aleksilassila.litematica.printer.utils.ShamakUtils;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 纱幕-破坏时间归零：手持 momo:shamak 附魔工具时，列表内方块的客户端破坏进度每刻恒为1.0
 * （破坏时间视为0，与原版硬度0方块如黏液块的秒破捷径一致）。
 * 之后"同刻开始+结束发包、音效、粒子、连点节奏"全部由原版挖掘流程原生完成。
 */
@Mixin(BlockBehaviour.BlockStateBase.class)
public abstract class MixinBlockStateBase {
    @Shadow
    protected float destroySpeed;

    @Inject(method = "getDestroyProgress", at = @At("HEAD"), cancellable = true)
    private void litematica_printer$shamakInstantProgress(Player player, BlockGetter level, BlockPos pos, CallbackInfoReturnable<Float> cir) {
        // 不可破坏方块（基岩等，硬度-1）交还原版判定
        if (this.destroySpeed < 0.0F) {
            return;
        }
        // 仅客户端本地玩家生效（服务端与其它调用方不受影响）
        if (!(player instanceof LocalPlayer localPlayer) || !player.level().isClientSide()) {
            return;
        }
        BlockState state = (BlockState) (Object) this;
        if (ShamakUtils.isInstantMineTarget(localPlayer, state)) {
            cir.setReturnValue(1.0F);
        }
    }
}
