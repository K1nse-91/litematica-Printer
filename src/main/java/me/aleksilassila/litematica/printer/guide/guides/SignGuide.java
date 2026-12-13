package me.aleksilassila.litematica.printer.guide.guides;

import me.aleksilassila.litematica.printer.enums.BlockMatchResult;
import me.aleksilassila.litematica.printer.guide.Guide;
import me.aleksilassila.litematica.printer.guide.Result;
import me.aleksilassila.litematica.printer.config.Configs;
import me.aleksilassila.litematica.printer.printer.SchematicBlockContext;
import me.aleksilassila.litematica.printer.printer.action.Action;
import me.aleksilassila.litematica.printer.utils.BlockUtils;
import me.aleksilassila.litematica.printer.utils.BreakUtils;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.List;

/**
 * 告示牌
 */
public class SignGuide extends Guide {

    public SignGuide(SchematicBlockContext context) {
        super(context);
    }

    @Override
    protected Result onBuildActionMissingBlock(BlockMatchResult state) {
        Direction facing = getProperty(requiredState, HorizontalDirectionalBlock.FACING).orElse(null);

        // 站立告示牌
        if (requiredBlock instanceof StandingSignBlock) {
            int rotation = getProperty(requiredState, StandingSignBlock.ROTATION).orElseThrow();
            // 原版 StandingSignBlock 放置公式为 rotation = round(yaw/22.5)&15（无 +180），
            // 而 rotationToPlayerYaw 会加 180，必须取反向补偿，否则告示牌恒差 180°（同 SkullGuide）
            return Result.success(new Action()
                    .setSides(Direction.DOWN)
                    .setLookRotation(BlockUtils.getOppositeRotation(rotation))
                    .setRequiresSupport());
        }

        // 墙壁告示牌
        if (requiredBlock instanceof WallSignBlock && facing != null) {
            return Result.success(new Action()
                    .setSides(facing.getOpposite())
                    .setLookDirection(facing.getOpposite())
                    .setRequiresSupport());
        }

        //#if MC >= 12002
        // 墙壁悬挂告示牌（WallHangingSignBlock）
        if (requiredBlock instanceof WallHangingSignBlock && facing != null) {
            List<Direction> sides = facing.getAxis() == Direction.Axis.X
                    ? List.of(Direction.NORTH, Direction.SOUTH)
                    : List.of(Direction.EAST, Direction.WEST);
            return Result.success(new Action()
                    .setSides(sides.toArray(new Direction[0]))
                    .setLookDirection(facing.getOpposite())
                    .setRequiresSupport());
        }

        // 天花板悬挂告示牌（CeilingHangingSignBlock）
        if (requiredBlock instanceof CeilingHangingSignBlock) {
            int rotation = getProperty(requiredState, CeilingHangingSignBlock.ROTATION).orElse((int) 0);
            boolean attached = getProperty(requiredState, BlockStateProperties.ATTACHED).orElse(false);
            return Result.success(new Action()
                    .setShift(attached)
                    .setSides(Direction.UP)
                    .setLookRotation(rotation)
                    .setRequiresSupport());
        }
        //#endif

        return Result.SKIP;
    }

    @Override
    protected Result onBuildActionWrongBlock(BlockMatchResult state) {
        if (Configs.Break.BREAK_WRONG_BLOCK.getBooleanValue() && BreakUtils.canBreakBlock(blockPos)) {
            boolean isLegitimateSign = currentBlock instanceof StandingSignBlock
                    || currentBlock instanceof WallSignBlock
                    //#if MC >= 12002
                    || currentBlock instanceof WallHangingSignBlock
                    || currentBlock instanceof CeilingHangingSignBlock
                    //#endif
                    ;
            if (!isLegitimateSign) {
                BreakUtils.INSTANCE.add(context);
            }
        }
        return Result.SKIP;
    }
}
