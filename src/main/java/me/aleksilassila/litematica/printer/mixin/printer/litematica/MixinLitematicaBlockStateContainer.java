package me.aleksilassila.litematica.printer.mixin.printer.litematica;

import fi.dy.masa.litematica.schematic.container.LitematicaBlockStateContainer;
import me.aleksilassila.litematica.printer.printer.SchematicStateCache;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 原理图容器写入监听。
 *
 * <p>在投影的编辑模式里改方块是<b>原地改写同一个容器对象</b>，打印机的原理图指纹
 * （放置对象、原点、旋转、容器身份）完全看不到变化，判定缓存会一直沿用旧内容，
 * 表现为"改了图纸打印机还按改之前的打"。
 *
 * <p>这里在容器写入处打一个标记，交由 {@link SchematicStateCache} 每游戏刻至多作废一次缓存。
 * 容器被整体更换（"从文件重新加载"）的情况由指纹里的容器身份负责，不依赖本注入。
 */
@Mixin(LitematicaBlockStateContainer.class)
public abstract class MixinLitematicaBlockStateContainer {
    @Inject(method = "set(IIILnet/minecraft/world/level/block/state/BlockState;)V", at = @At("HEAD"))
    private void printer$onSchematicBlockSet(int x, int y, int z, BlockState state, CallbackInfo ci) {
        SchematicStateCache.INSTANCE.onSchematicContentChanged();
    }
}
