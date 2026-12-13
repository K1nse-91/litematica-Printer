package me.aleksilassila.litematica.printer.guide.guides;

import me.aleksilassila.litematica.printer.enums.BlockMatchResult;
import me.aleksilassila.litematica.printer.guide.Guide;
import me.aleksilassila.litematica.printer.guide.Result;
import me.aleksilassila.litematica.printer.printer.SchematicBlockContext;
import me.aleksilassila.litematica.printer.printer.action.ClickAction;
import net.minecraft.world.level.block.RepeaterBlock;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * 红石中继器
 */
public class RepeaterGuide extends Guide {

    public RepeaterGuide(SchematicBlockContext context) {
        super(context);
    }

    @Override
    protected Result onBuildActionWrongState(BlockMatchResult state) {
        // 朝向靠右键改不了，必须挖掉重放：放行给后续 Guide（DefaultGuide 的"破坏错误状态方块"）
        if (!getProperty(requiredState, BlockStateProperties.HORIZONTAL_FACING)
                .equals(getProperty(currentState, BlockStateProperties.HORIZONTAL_FACING))) {
            return Result.PASS;
        }
        if (!getProperty(requiredState, RepeaterBlock.DELAY).equals(getProperty(currentState, RepeaterBlock.DELAY))) {
            return Result.success(new ClickAction());
        }
        // 朝向与延时都一致时，剩下的只有 POWERED/LOCKED 差异：由红石输入信号决定，无法用物品修正，
        // 挖掉重放后仍会随环境变回 → 必须跳过（同 ComparatorGuide）
        return Result.SKIP;
    }
}
