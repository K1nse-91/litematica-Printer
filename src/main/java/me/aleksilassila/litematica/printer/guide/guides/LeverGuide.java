package me.aleksilassila.litematica.printer.guide.guides;

import me.aleksilassila.litematica.printer.enums.BlockMatchResult;
import me.aleksilassila.litematica.printer.guide.Guide;
import me.aleksilassila.litematica.printer.guide.Result;
import me.aleksilassila.litematica.printer.printer.SchematicBlockContext;
import me.aleksilassila.litematica.printer.printer.action.ClickAction;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * 拉杆
 */
public class LeverGuide extends Guide {

    public LeverGuide(SchematicBlockContext context) {
        super(context);
    }

    @Override
    protected Result onBuildActionWrongState(BlockMatchResult state) {
        // 朝向/贴面靠右键改不了，必须挖掉重放：放行给后续 Guide（DefaultGuide 的"破坏错误状态方块"）
        if (!getProperty(requiredState, BlockStateProperties.HORIZONTAL_FACING)
                .equals(getProperty(currentState, BlockStateProperties.HORIZONTAL_FACING))
                || !getProperty(requiredState, BlockStateProperties.ATTACH_FACE)
                .equals(getProperty(currentState, BlockStateProperties.ATTACH_FACE))) {
            return Result.PASS;
        }
        if (!getProperty(requiredState, LeverBlock.POWERED).equals(getProperty(currentState, LeverBlock.POWERED))) {
            return Result.success(new ClickAction());
        }
        return Result.SKIP;
    }
}
