package me.aleksilassila.litematica.printer.guide.guides;

import me.aleksilassila.litematica.printer.config.Configs;
import me.aleksilassila.litematica.printer.printer.FluidPourTracker;
import me.aleksilassila.litematica.printer.enums.BlockMatchResult;
import me.aleksilassila.litematica.printer.guide.Guide;
import me.aleksilassila.litematica.printer.guide.Result;
import me.aleksilassila.litematica.printer.printer.SchematicBlockContext;
import me.aleksilassila.litematica.printer.utils.BlockStateUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluids;

/**
 * 岩浆源自动放置规则（使用 {@code Items.LAVA_BUCKET} 配合安全封口与射线校验）。
 */
public class LavaGuide extends Guide {
    public LavaGuide(SchematicBlockContext context) {
        super(context);
    }

    @Override
    protected boolean canExecute() {
        return BlockStateUtils.isLavaSource(requiredState);
    }

    @Override
    protected Result onBuildAction(BlockMatchResult state) {
        if (FluidPourTracker.isLocked(context.level, context.blockPos)) return Result.SKIP;
        if (!Configs.Print.PRINT_LAVA.getBooleanValue()
                || BlockStateUtils.hasSourceLavaFluid(currentState)) {
            return Result.SKIP;
        }
        return FluidBucketHelper.tryPlaceFluidSource(context, Fluids.LAVA, Items.LAVA_BUCKET);
    }

    @Override
    protected Result onBuildActionCorrect(BlockMatchResult state) {
        return Result.SKIP;
    }
}
