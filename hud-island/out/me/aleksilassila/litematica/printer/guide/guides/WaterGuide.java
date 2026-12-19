package me.aleksilassila.litematica.printer.guide.guides;

import me.aleksilassila.litematica.printer.config.Configs;
import me.aleksilassila.litematica.printer.enums.BlockMatchResult;
import me.aleksilassila.litematica.printer.guide.Guide;
import me.aleksilassila.litematica.printer.guide.Result;
import me.aleksilassila.litematica.printer.printer.FluidPourTracker;
import me.aleksilassila.litematica.printer.printer.SchematicBlockContext;
import me.aleksilassila.litematica.printer.utils.BlockStateUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluids;

public class WaterGuide extends Guide {
    public WaterGuide(SchematicBlockContext context) {
        super(context);
    }

    @Override
    protected boolean canExecute() {
        return BlockStateUtils.isWaterBlock(requiredState);
    }

    // PrintTaskController.handle must leave dry placement to the normal block guides.
    public static boolean isIceTarget(BlockState state) {
        return BlockStateUtils.isWaterBlock(state)
                && (!BlockStateUtils.isWaterloggedTarget(state) || Configs.Print.PRINT_WATER.getBooleanValue());
    }

    @Override
    protected Result onBuildAction(BlockMatchResult match) {
        if (FluidPourTracker.isLocked(context.level, context.blockPos) || shouldSkipWaterloggedTarget()) {
            return Result.SKIP;
        }
        if (BlockStateUtils.isWaterloggedTarget(requiredState)) {
            if (onlyMissingWater()) return tryWaterlogIfEnabled();
            return match == BlockMatchResult.MISSING || match == BlockMatchResult.WRONG_BLOCK
                    || match == BlockMatchResult.WRONG_STATE ? Result.PASS : Result.SKIP;
        }
        if (match == BlockMatchResult.WRONG_BLOCK && !FluidBucketHelper.canPlaceFluidInto(currentState)) {
            return Result.PASS;
        }
        if (!Configs.Print.PRINT_WATER.getBooleanValue()) {
            return match == BlockMatchResult.WRONG_BLOCK ? Result.PASS : Result.SKIP;
        }
        if (BlockStateUtils.hasSourceWaterFluid(currentState)) return Result.SKIP;
        return FluidBucketHelper.tryPlaceFluidSource(context, Fluids.WATER, Items.WATER_BUCKET);
    }

    @Override
    protected Result onBuildActionCorrect(BlockMatchResult match) {
        if (FluidPourTracker.isLocked(context.level, context.blockPos) || shouldSkipWaterloggedTarget()) {
            return Result.SKIP;
        }
        if (onlyMissingWater()) return tryWaterlogIfEnabled();
        return BlockStateUtils.isWaterloggedTarget(requiredState) ? Result.PASS : Result.SKIP;
    }

    private boolean onlyMissingWater() {
        return BlockStateUtils.isDryWaterloggedBlock(requiredState, currentState)
                && BlockStateUtils.statesEqualIgnoreProperties(requiredState, currentState, BlockStateProperties.WATERLOGGED);
    }

    private Result tryWaterlogIfEnabled() {
        // PASS would let wrong-block correction tear down the dry block.
        if (!Configs.Print.PRINT_WATER.getBooleanValue()) return Result.SKIP;
        return FluidBucketHelper.tryWaterlogBlock(context, Items.WATER_BUCKET);
    }

    private boolean shouldSkipWaterloggedTarget() {
        return Configs.Print.SKIP_WATERLOGGED_BLOCK.getBooleanValue()
                && BlockStateUtils.isWaterloggedTarget(requiredState);
    }
}
