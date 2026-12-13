package me.aleksilassila.litematica.printer.guide.guides;

import fi.dy.masa.litematica.world.WorldSchematic;
import me.aleksilassila.litematica.printer.config.Configs;
import me.aleksilassila.litematica.printer.printer.FluidPourTracker;
import me.aleksilassila.litematica.printer.guide.Result;
import me.aleksilassila.litematica.printer.printer.SchematicBlockContext;
import me.aleksilassila.litematica.printer.printer.action.UseItemAction;
import me.aleksilassila.litematica.printer.utils.BlockStateUtils;
import me.aleksilassila.litematica.printer.utils.BlockUtils;
import me.aleksilassila.litematica.printer.utils.BucketRaycaster;
import me.aleksilassila.litematica.printer.utils.InventoryUtils;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;

public final class FluidBucketHelper {
    private static final Direction[] ENCLOSURE_DIRS = new Direction[]{
            Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST
    };

    private FluidBucketHelper() {
    }

    public static Result tryPlaceFluidSource(SchematicBlockContext context, Fluid fluid, Item bucketItem) {
        if (context.client.player == null || FluidPourTracker.isLocked(context.level, context.blockPos) || !canPlaceFluidInto(context.currentState)) {
            return Result.SKIP;
        }
        var presentFluid = context.currentState.getFluidState();
        if (!presentFluid.isEmpty() && !presentFluid.is(fluid == Fluids.WATER ? FluidTags.WATER : FluidTags.LAVA)) {
            return Result.SKIP;
        }
        if ((fluid == Fluids.WATER && !canPlaceWaterAt(context)) || !hasSafeEnclosure(context)) {
            return Result.SKIP;
        }
        if (!InventoryUtils.playerHasAccessToItem(context.client.player, bucketItem)) {
            return Result.SKIP;
        }
        BucketRaycaster.HitLook hit = BucketRaycaster.findFluidSourceHit(
                context.level, context.client.player, context.blockPos, fluid);
        return hit == null ? Result.SKIP : Result.success(new UseItemAction(bucketItem, hit.look(), hit.side()));
    }

    static Result tryWaterlogBlock(SchematicBlockContext context, Item waterBucket) {
        if (context.client.player == null || FluidPourTracker.isLocked(context.level, context.blockPos) || !canPlaceWaterAt(context)) {
            return Result.SKIP;
        }
        if (!(context.currentState.getBlock() instanceof LiquidBlockContainer container
                && container.canPlaceLiquid(
                        context.client.player, context.level, context.blockPos, context.currentState, Fluids.WATER))) {
            return Result.SKIP;
        }
        if (!InventoryUtils.playerHasAccessToItem(context.client.player, waterBucket)) {
            return Result.SKIP;
        }
        BucketRaycaster.HitLook hit = BucketRaycaster.findWaterlogHit(
                context.level, context.client.player, context.blockPos);
        return hit == null ? Result.SKIP : Result.success(new UseItemAction(waterBucket, hit.look(), hit.side()));
    }

    public static boolean canReceiveBucket(ClientLevel level, net.minecraft.client.player.LocalPlayer player, BlockPos pos, Item bucket) {
        BlockState state=level.getBlockState(pos);
        Fluid fluid=bucket==net.minecraft.world.item.Items.WATER_BUCKET?Fluids.WATER:Fluids.LAVA;
        if (state.getBlock() instanceof LiquidBlockContainer container && container.canPlaceLiquid(player,level,pos,state,fluid)) return true;
        return canPlaceFluidInto(state) && (state.getFluidState().isEmpty()
                || state.getFluidState().is(fluid==Fluids.WATER?FluidTags.WATER:FluidTags.LAVA));
    }

    static boolean canPlaceFluidInto(BlockState currentState) {
        if (currentState.isAir()) {
            return true;
        }
        return currentState.getBlock() instanceof LiquidBlock
                ? !currentState.getFluidState().isSource()
                : BlockUtils.isReplaceable(currentState);
    }

    public static boolean canPlaceWaterAt(SchematicBlockContext context) {
        return !context.level.environmentAttributes().getValue(EnvironmentAttributes.WATER_EVAPORATES, context.blockPos);
    }

    public static boolean hasSafeEnclosure(SchematicBlockContext context) {
        return !Configs.Print.PRINT_FLUID_SAFE_ENCLOSURE.getBooleanValue()
                || isFluidEnclosureReady(context.level, context.schematic, context.blockPos);
    }

    private static boolean isFluidEnclosureReady(ClientLevel level, WorldSchematic schematic, BlockPos pos) {
        for (Direction dir : ENCLOSURE_DIRS) {
            BlockPos neighborPos = pos.relative(dir);
            BlockState reqNeighbor = schematic.getBlockState(neighborPos);
            if (!reqNeighbor.isAir() && reqNeighbor.getFluidState().isEmpty()) {
                BlockState curNeighbor = level.getBlockState(neighborPos);
                if (curNeighbor.isAir()
                        || curNeighbor.getBlock() instanceof LiquidBlock
                        || BlockUtils.isReplaceable(curNeighbor)) {
                    return false;
                }
                if (curNeighbor != reqNeighbor && Shapes.joinIsNotEmpty(
                        reqNeighbor.getCollisionShape(schematic, neighborPos),
                        curNeighbor.getCollisionShape(level, neighborPos), BooleanOp.ONLY_FIRST)) {
                    return false;
                }
            }
        }
        return true;
    }
}
