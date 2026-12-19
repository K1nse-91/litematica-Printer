package me.aleksilassila.litematica.printer.guide.guides;

import me.aleksilassila.litematica.printer.config.Configs;
import me.aleksilassila.litematica.printer.enums.BlockMatchResult;
import me.aleksilassila.litematica.printer.guide.Guide;
import me.aleksilassila.litematica.printer.guide.Result;
import me.aleksilassila.litematica.printer.handler.ClientPlayerTickManager;
import me.aleksilassila.litematica.printer.printer.SchematicBlockContext;
import me.aleksilassila.litematica.printer.printer.action.Action;
import me.aleksilassila.litematica.printer.utils.BreakUtils;
import net.minecraft.core.*;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.Vec3;
import java.util.*;

public class ChestGuide extends Guide {
    private static final Map<BlockPos,Long> pending=new HashMap<>();
    private static Object dimension;
    public ChestGuide(SchematicBlockContext context) { super(context); }
    public static void resetPending() { pending.clear(); dimension=null; }

    private boolean waiting(BlockPos pos) {
        if (dimension!=level.dimension()) { resetPending(); dimension=level.dimension(); }
        long tick=ClientPlayerTickManager.getCurrentHandlerTime();
        if (pending.size()>64) pending.values().removeIf(t->tick<t || tick-t>=20);
        Long last=pending.get(pos);
        return last!=null && last<=tick && tick-last<20;
    }
    private Direction partnerDirection() {
        Direction facing=requiredState.getValue(ChestBlock.FACING);
        return requiredState.getValue(ChestBlock.TYPE)==ChestType.LEFT
            ? facing.getClockWise() : facing.getCounterClockWise();
    }
    // PrintHandler consults isDirectional only to bypass look waiting in fast mode.
    // Keep the actual playerLook and side, but never opt chests into that shortcut.
    private static final class ChestPlacement extends Action {
        @Override public boolean isDirectional(){return false;}
    }
    private Action placement() {
        return new ChestPlacement().setLookDirection(requiredState.getValue(ChestBlock.FACING).getOpposite())
            .setWaitForHorizontalLook(true).setNeedWaitModifyLook(true).setShift(true);
    }
    @Override protected Result onBuildActionMissingBlock(BlockMatchResult match) {
        if (requiredState.getValue(ChestBlock.TYPE)!=ChestType.SINGLE) {
            boolean inFlight=waiting(blockPos);
            Direction side=partnerDirection();
            BlockPos partner=blockPos.relative(side);
            if (!level.getChunkSource().hasChunk(partner.getX()>>4,partner.getZ()>>4)) return Result.SKIP;
            BlockState other=level.getBlockState(partner);
            if (other.getBlock() instanceof ChestBlock) {
                if (other.getBlock()!=requiredBlock || other.getValue(ChestBlock.TYPE)!=ChestType.SINGLE
                    || other.getValue(ChestBlock.FACING)!=requiredState.getValue(ChestBlock.FACING)) return Result.SKIP;
                // Action.queueAction uses target.relative(side) and clicks side.getOpposite().
                pending.put(partner,ClientPlayerTickManager.getCurrentHandlerTime());
                return Result.success(placement().setSides(side).setFixedSide(side).setRequiresSupport());
            }
            if (inFlight || waiting(partner)) return Result.SKIP;
            long t=ClientPlayerTickManager.getCurrentHandlerTime();
            pending.put(blockPos.immutable(),t);
            pending.put(partner,t);
        }
        Map<Direction,Vec3> sides=new EnumMap<>(Direction.class);
        for (Direction d:Direction.values())
            if (!(level.getBlockState(blockPos.relative(d)).getBlock() instanceof ChestBlock)) sides.put(d,Vec3.ZERO);
        return sides.isEmpty()?Result.SKIP:Result.success(placement().setSides(sides));
    }
    @Override protected Result onBuildActionWrongState(BlockMatchResult match) {
        if (currentBlock!=requiredBlock || !(currentBlock instanceof ChestBlock)) return Result.PASS;
        ChestType wanted=requiredState.getValue(ChestBlock.TYPE), actual=currentState.getValue(ChestBlock.TYPE);
        boolean wrongFacing=currentState.getValue(ChestBlock.FACING)!=requiredState.getValue(ChestBlock.FACING);
        if (!wrongFacing && actual==wanted) return Result.SKIP;
        if (!wrongFacing && actual==ChestType.SINGLE && wanted!=ChestType.SINGLE) {
            BlockPos partner=blockPos.relative(partnerDirection());
            if (!level.getChunkSource().hasChunk(partner.getX()>>4,partner.getZ()>>4) || waiting(blockPos)) return Result.SKIP;
            BlockState other=level.getBlockState(partner);
            // A correctly oriented first half must survive until its partner arrives.
            if (other.getBlock()!=requiredBlock || other.getValue(ChestBlock.FACING)!=requiredState.getValue(ChestBlock.FACING))
                return Result.SKIP;
            if (other.getValue(ChestBlock.TYPE)==ChestType.SINGLE && wanted==ChestType.LEFT) return Result.SKIP;
        }
        if (Configs.Break.BREAK_WRONG_BLOCK.getBooleanValue() && Configs.Break.BREAK_WRONG_STATE_BLOCK.getBooleanValue()
            && BreakUtils.canBreakBlock(blockPos) && BreakUtils.breakRestriction(level,blockPos,currentState))
            BreakUtils.INSTANCE.add(context);
        return Result.SKIP;
    }
}
