package me.K1nse_.litematica.printer.guide.guides;

import fi.dy.masa.litematica.world.WorldSchematic;
import me.K1nse_.litematica.printer.config.Configs;
import me.K1nse_.litematica.printer.guide.Result;
import me.K1nse_.litematica.printer.printer.SchematicBlockContext;
import me.K1nse_.litematica.printer.printer.action.UseItemAction;
import me.K1nse_.litematica.printer.utils.InventoryUtils;
import me.K1nse_.litematica.printer.utils.minecraft.BlockStateUtils;
import me.K1nse_.litematica.printer.utils.minecraft.BucketRaycaster;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;

/**
 * 水桶 / 岩浆桶与含水方块注水的共享放置辅助逻辑。
 */
final class FluidBucketHelper {
    private static final Direction[] ENCLOSURE_DIRS = {
            Direction.DOWN,
            Direction.NORTH,
            Direction.SOUTH,
            Direction.EAST,
            Direction.WEST
    };

    private FluidBucketHelper() {
    }

    static Result tryPlaceFluidSource(SchematicBlockContext context, Fluid fluid, Item bucketItem) {
        if (context.client.player == null || !canPlaceFluidInto(context.currentState)) {
            return Result.SKIP;
        }
        if (Configs.Print.PRINT_FLUID_SAFE_ENCLOSURE.getBooleanValue()
                && !isFluidEnclosureReady(context.level, context.schematic, context.blockPos)) {
            return Result.SKIP;
        }
        if (!InventoryUtils.playerHasAccessToItem(context.client.player, bucketItem)) {
            return Result.SKIP;
        }
        BucketRaycaster.HitLook hit = BucketRaycaster.findFluidSourceHit(context.level, context.client.player, context.blockPos, fluid);
        if (hit == null) {
            return Result.SKIP;
        }
        return Result.success(new UseItemAction(bucketItem, hit.look(), hit.side()));
    }

    static Result tryWaterlogBlock(SchematicBlockContext context, Item waterBucket) {
        if (context.client.player == null) {
            return Result.SKIP;
        }
        if (!(context.currentState.getBlock() instanceof LiquidBlockContainer container)
                || !container.canPlaceLiquid(context.client.player, context.level, context.blockPos, context.currentState, Fluids.WATER)) {
            return Result.SKIP;
        }
        if (Configs.Print.PRINT_FLUID_SAFE_ENCLOSURE.getBooleanValue()
                && !isFluidEnclosureReady(context.level, context.schematic, context.blockPos)) {
            return Result.SKIP;
        }
        if (!InventoryUtils.playerHasAccessToItem(context.client.player, waterBucket)) {
            return Result.SKIP;
        }
        BucketRaycaster.HitLook hit = BucketRaycaster.findWaterlogHit(context.level, context.client.player, context.blockPos);
        if (hit == null) {
            return Result.SKIP;
        }
        return Result.success(new UseItemAction(waterBucket, hit.look(), hit.side()));
    }

    static boolean canPlaceFluidInto(BlockState currentState) {
        if (currentState.isAir()) {
            return true;
        }
        if (currentState.getBlock() instanceof LiquidBlock) {
            return !currentState.getFluidState().isSource();
        }
        return BlockStateUtils.isReplaceable(currentState);
    }

    static boolean isFluidEnclosureReady(ClientLevel level, WorldSchematic schematic, BlockPos pos) {
        for (Direction dir : ENCLOSURE_DIRS) {
            BlockPos neighborPos = pos.relative(dir);
            BlockState reqNeighbor = schematic.getBlockState(neighborPos);
            if (!reqNeighbor.isAir() && reqNeighbor.getFluidState().isEmpty()) {
                BlockState curNeighbor = level.getBlockState(neighborPos);
                if (curNeighbor.isAir() || !curNeighbor.getFluidState().isEmpty() || BlockStateUtils.isReplaceable(curNeighbor)) {
                    return false;
                }
            }
        }
        return true;
    }
}
