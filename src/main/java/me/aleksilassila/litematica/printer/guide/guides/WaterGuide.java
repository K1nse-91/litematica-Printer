package me.aleksilassila.litematica.printer.guide.guides;

import me.aleksilassila.litematica.printer.config.Configs;
import me.aleksilassila.litematica.printer.printer.FluidPourTracker;
import me.aleksilassila.litematica.printer.enums.BlockMatchResult;
import me.aleksilassila.litematica.printer.guide.Guide;
import me.aleksilassila.litematica.printer.guide.Result;
import me.aleksilassila.litematica.printer.printer.SchematicBlockContext;
import me.aleksilassila.litematica.printer.utils.BlockStateUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluids;

/**
 * 水源/含水方块规则：
 * 1) 开启「自动放置水」时，直接使用水桶放置水源或对干含水方块注水；
 * 2) 干含水方块仍可按 EMT 原有的兜底规则补水，保持较长的补水间隔。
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
        if (FluidPourTracker.isLocked(context.level, context.blockPos)) return Result.SKIP;
        if (shouldSkipWaterloggedTarget()) {
            return Result.SKIP;
        }
        if (BlockStateUtils.isWaterloggedTarget(requiredState)) {
            if (BlockStateUtils.isDryWaterloggedBlock(requiredState, currentState)
                    && BlockStateUtils.statesEqualIgnoreProperties(
                            requiredState, currentState, BlockStateProperties.WATERLOGGED)) {
                return tryWaterlogIfEnabled();
            }
            // 本体未放好或其它状态不对时，交给后续方块指南先处理本体
            if (state == BlockMatchResult.MISSING
                    || state == BlockMatchResult.WRONG_BLOCK
                    || state == BlockMatchResult.WRONG_STATE) {
                return Result.PASS;
            }
            return Result.SKIP;
        }
        if (state == BlockMatchResult.WRONG_BLOCK && !FluidBucketHelper.canPlaceFluidInto(currentState)) {
            return Result.PASS;
        }
        if (Configs.Print.PRINT_WATER.getBooleanValue()) {
            if (BlockStateUtils.hasSourceWaterFluid(currentState)) {
                return Result.SKIP;
            }
            return FluidBucketHelper.tryPlaceFluidSource(context, Fluids.WATER, Items.WATER_BUCKET);
        }
        // 错误方块（如泥土占位）：放行给后续 Guide（DefaultGuide）先破坏，破坏完后再走破冰放水流程
        if (state == BlockMatchResult.WRONG_BLOCK) {
            return Result.PASS;
        }
        return Result.SKIP;
    }

    @Override
    protected Result onBuildActionCorrect(BlockMatchResult state) {
        if (FluidPourTracker.isLocked(context.level, context.blockPos)) return Result.SKIP;
        if (shouldSkipWaterloggedTarget()) {
            return Result.SKIP;
        }
        if (BlockStateUtils.isDryWaterloggedBlock(requiredState, currentState)) {
            return tryWaterlogIfEnabled();
        }
        return BlockStateUtils.isWaterloggedTarget(requiredState) ? Result.PASS : Result.SKIP;
    }

    private Result tryWaterlogIfEnabled() {
        Result refill = FluidBucketHelper.tryWaterlogBlock(context, Items.WATER_BUCKET);
        if (refill.hasAction() && !Configs.Print.PRINT_WATER.getBooleanValue()) {
            var action = refill.action();
            action.setCooldownTicksOverride(Math.max(10, action.getCooldownTicksOverride()));
        }
        return refill;
    }

    private boolean shouldSkipWaterloggedTarget() {
        return Configs.Print.SKIP_WATERLOGGED_BLOCK.getBooleanValue()
                && BlockStateUtils.isWaterloggedTarget(requiredState);
    }
}
