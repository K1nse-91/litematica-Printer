package me.aleksilassila.litematica.printer.mixin.printer.litematica;

import fi.dy.masa.litematica.render.schematic.WorldRendererSchematic;
import org.spongepowered.asm.mixin.Mixin;

/**
 * 仅渲染方块：原本想在这里按"仅渲染方块列表"过滤 renderBlock / renderFluid。
 * <p>
 * 但 litematica-DSH 的 {@code WorldRendererSchematic.renderBlock / renderFluid}
 * 在所有版本里都已经原生调用 {@code RenderOnlyBlockCache.shouldRender(state)} 过滤，
 * 所以本 mixin 不需要任何注入。之前 26.1.2 分支按"新渲染管线签名"注入，
 * 与实际方法签名（BlockAndTintGetter, BlockState, BlockPos, PoseStack, BufferBuilder）不符，
 * 会导致 mixin 应用失败、游戏崩溃。因此这里保留空 mixin，不再注入。
 */
@Mixin(value = WorldRendererSchematic.class, remap = false)
public class MixinWorldRendererSchematic {
}
