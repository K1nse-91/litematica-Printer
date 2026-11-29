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
