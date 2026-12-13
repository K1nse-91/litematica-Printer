package me.aleksilassila.litematica.printer.guide.guides;

import me.aleksilassila.litematica.printer.enums.BlockMatchResult;
import me.aleksilassila.litematica.printer.guide.Guide;
import me.aleksilassila.litematica.printer.guide.Result;
import me.aleksilassila.litematica.printer.printer.SchematicBlockContext;
import me.aleksilassila.litematica.printer.printer.action.Action;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.piston.PistonBaseBlock;

/**
 * 活塞放置
 */
public class PistonGuide extends Guide {

    public PistonGuide(SchematicBlockContext context) {
        super(context);
    }

    @Override
    protected Result onBuildActionMissingBlock(BlockMatchResult state) {
        Direction facing = getProperty(requiredState, PistonBaseBlock.FACING).orElse(null);
        if (facing == null) return Result.SKIP;
        return Result.success(new Action()
                .setLookDirection(facing.getOpposite())
                .setNeedWaitModifyLook());
    }

    @Override
    protected Result onBuildActionWrongState(BlockMatchResult state) {
        // 朝向靠右键改不了，必须挖掉重放：放行给后续 Guide（DefaultGuide 的"破坏错误状态方块"）
        if (!getProperty(requiredState, PistonBaseBlock.FACING)
                .equals(getProperty(currentState, PistonBaseBlock.FACING))) {
            return Result.PASS;
        }
        // 朝向一致时剩下只有 EXTENDED（由红石推拉决定，玩家无法用物品修正），
        // 挖掉重放也会随环境变回 → 跳过，避免 BREAK_WRONG_STATE_BLOCK 开启时无限破坏重放
        return Result.SKIP;
    }
}
