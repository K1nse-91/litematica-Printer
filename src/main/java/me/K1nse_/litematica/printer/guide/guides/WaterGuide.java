package me.K1nse_.litematica.printer.guide.guides;

import me.K1nse_.litematica.printer.config.Configs;
import me.K1nse_.litematica.printer.enums.BlockMatchResult;
import me.K1nse_.litematica.printer.guide.Guide;
import me.K1nse_.litematica.printer.guide.Result;
import me.K1nse_.litematica.printer.printer.SchematicBlockContext;
import me.K1nse_.litematica.printer.utils.minecraft.BlockStateUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluids;

/**
 * 水源与含水方块自动放置规则：
 * 1) 含水方块先由普通方块指南放置干燥方块，随后若启用「自动放置水」则用 {@code Items.WATER_BUCKET} 直接注水；
 * 2) 启用「自动放置水」时，支持对水源及气泡柱位置直接用 {@code Items.WATER_BUCKET} 放置水源。
 */
public class WaterGuide extends Guide {
    public WaterGuide(SchematicBlockContext context) {
        super(context);
    }

    @Override
    protected boolean canExecute() {
        return BlockStateUtils.isWaterBlock(requiredState);
    }

    @Override
    protected Result onBuildAction(BlockMatchResult state) {
        if (shouldSkipWaterloggedTarget()) {
            return Result.SKIP;
        }
        if (BlockStateUtils.isWaterloggedTarget(requiredState)) {
            if (BlockStateUtils.isDryWaterloggedBlock(requiredState, currentState)
                    && BlockStateUtils.statesEqualIgnoreProperties(
                            requiredState, currentState,
                            net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED)) {
                return tryWaterlogIfEnabled();
            }
            // 本体未放好或其它状态不对时，交给后续方块指南先处理本体
            if (state == BlockMatchResult.MISSING || state == BlockMatchResult.WRONG_BLOCK || state == BlockMatchResult.WRONG_STATE) {
                return Result.PASS;
            }
            return Result.SKIP;
        }
        if (!Configs.Print.PRINT_WATER.getBooleanValue()
                || BlockStateUtils.hasSourceWaterFluid(currentState)) {
            return Result.SKIP;
        }
        return FluidBucketHelper.tryPlaceFluidSource(context, Fluids.WATER, Items.WATER_BUCKET);
    }

    @Override
    protected Result onBuildActionCorrect(BlockMatchResult state) {
        if (shouldSkipWaterloggedTarget()) {
            return Result.SKIP;
        }
        if (BlockStateUtils.isDryWaterloggedBlock(requiredState, currentState)) {
            return tryWaterlogIfEnabled();
        }
        return BlockStateUtils.isWaterloggedTarget(requiredState) ? Result.PASS : Result.SKIP;
    }

    private Result tryWaterlogIfEnabled() {
        if (!Configs.Print.PRINT_WATER.getBooleanValue()) {
            return Result.SKIP;
        }
        return FluidBucketHelper.tryWaterlogBlock(context, Items.WATER_BUCKET);
    }

    private boolean shouldSkipWaterloggedTarget() {
        return Configs.Print.SKIP_WATERLOGGED_BLOCK.getBooleanValue()
                && BlockStateUtils.isWaterloggedTarget(requiredState);
    }
}
