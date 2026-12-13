package me.aleksilassila.litematica.printer.handler.handlers;

import me.aleksilassila.litematica.printer.config.Configs;
import me.aleksilassila.litematica.printer.enums.PrintModeType;
import me.aleksilassila.litematica.printer.handler.ClientPlayerTickHandler;
import me.aleksilassila.litematica.printer.mixin_extension.BlockBreakResult;
import me.aleksilassila.litematica.printer.printer.action.Action;
import me.aleksilassila.litematica.printer.printer.ActionManager;
import me.aleksilassila.litematica.printer.utils.BlockStateUtils;
import me.aleksilassila.litematica.printer.utils.BreakUtils;
import me.aleksilassila.litematica.printer.utils.ConfigUtils;
import me.aleksilassila.litematica.printer.utils.InventoryUtils;
import me.aleksilassila.litematica.printer.utils.LitematicaUtils;
import me.aleksilassila.litematica.printer.utils.PinYinSearchUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

public class FluidHandler extends ClientPlayerTickHandler {
    public final static String NAME = "fluid";

    private List<String> fillBlocks = new ArrayList<>();
    private List<Item> fillItems = new ArrayList<>();

    private List<String> fluidBlocks = new ArrayList<>();
    private final Map<BlockState, Boolean> fluidMatches = new IdentityHashMap<>();

    public FluidHandler() {
        super(NAME, PrintModeType.FLUID, Configs.Core.FLUID, Configs.Fluid.FLUID_SELECTION_TYPE, true);
    }

    @Override
    protected int getTickInterval() {
        return Configs.Place.PLACE_INTERVAL.getIntegerValue();
    }

    @Override
    protected int getMaxExecutions() {
        return Configs.Place.PLACE_BLOCKS_PER_TICK.getIntegerValue();
    }

    @Override
    protected void preprocess() {
        // 填充方块
        List<String> fileBlocks = Configs.Fluid.FLUID_REPLACE_BLOCK_LIST.getStrings();
        if (!fileBlocks.equals(fillBlocks)) {
            fillBlocks = new ArrayList<>(fileBlocks);
            // 列表被清空时同步清空已解析缓存，避免旧配置残留继续参与排流体
            fillItems = new ArrayList<>();
            for (String itemName : fillBlocks) {
                List<Item> list = BuiltInRegistries.ITEM.stream().filter(item -> PinYinSearchUtils.matchName(itemName, new ItemStack(item))).toList();
                fillItems.addAll(list);
            }
        }
        // 流体方块
        List<String> fluidBlocks = Configs.Fluid.FLUID_LIST.getStrings();
        if (!fluidBlocks.equals(this.fluidBlocks)) {
            this.fluidBlocks = new ArrayList<>(fluidBlocks);
            fluidMatches.clear();
        }
    }

    @Override
    protected boolean canIterate() {
        return !fillItems.isEmpty() && !fluidBlocks.isEmpty();
    }

    /**
     * 位置级过滤：只有确实存在「流体列表」内流体的格位才算工作目标。
     * 判定必须放在 canProcessPos 里 —— 基类在执行前先问此方法，
     * 不通过的格位直接跳过、不消耗「每刻放置方块数」额度。
     * 若留在 executeIteration 里判定，范围内的空气/实心方块也会把每刻额度吃光，
     * 扫描推进被压到每刻几格，表现为排水极慢甚至几乎不动。
     */
    @Override
    public boolean canProcessPos(BlockPos blockPos) {
        BlockState state = level.getBlockState(blockPos);
        if (BlockStateUtils.isClearableCandle(state)
                && (!state.getFluidState().isEmpty() || BlockStateUtils.hasAdjacentFluid(level, blockPos))
                && BreakUtils.canClearWaterObstacle(blockPos)) {
            return !state.getFluidState().isEmpty()
                    ? Configs.Fluid.FLUID_CLEAR_WATERLOGGED.getBooleanValue() || BlockStateUtils.hasAdjacentFluid(level, blockPos)
                    : BlockStateUtils.hasAdjacentFluid(level, blockPos);
        }
        FluidState fluidState = state.getFluidState();
        if (fluidState.isEmpty() || !fluidMatches.computeIfAbsent(state, this::matchesConfiguredFluid)) {
            return false;
        }
        if (!Configs.Fluid.FILL_FLOWING_FLUID.getBooleanValue() && !fluidState.isSource()) {
            return false;
        }
        // 未开启「清除含水方块」时跳过含水方块：普通放置填不进去，别浪费放置额度
        if (!Configs.Fluid.FLUID_CLEAR_WATERLOGGED.getBooleanValue()
                && isWaterloggedBlock(state)) {
            return false;
        }
        return true;
    }

    private boolean matchesConfiguredFluid(BlockState state) {
        BlockState fluidBlock = state.getFluidState().createLegacyBlock();
        return fluidBlocks.stream().anyMatch(
                rule -> PinYinSearchUtils.matchBlockName(rule, state)
                        || (fluidBlock != state && PinYinSearchUtils.matchBlockName(rule, fluidBlock)));
    }

    /** 含水方块判定：非空气、非纯流体格，但格位内带有流体的实体方块（楼梯/台阶/海带等） */
    private boolean isWaterloggedBlock(BlockState state) {
        return !state.isAir()
                && !(state.getBlock() instanceof LiquidBlock)
                && !state.getFluidState().isEmpty();
    }

    /**
     * 排流体选区范围：选区内必过；开启「选区接触方块计入范围」后，
     * 与选区方块接触（相邻）的选区外方块也计入，方便处理贴着选区边界的水流
     */
    @Override
    protected boolean isWithinSelectionRange(BlockPos pos) {
        return LitematicaUtils.isWithinSelection1ModeRangeOrTouching(pos);
    }

    @Override
    protected void executeIteration(BlockPos blockPos, AtomicReference<Boolean> skipIteration) {
        BlockState current = level.getBlockState(blockPos);
        if (BlockStateUtils.isClearableCandle(current)
                && (!current.getFluidState().isEmpty() || BlockStateUtils.hasAdjacentFluid(level, blockPos))) {
            BlockBreakResult result = BreakUtils.INSTANCE.continueDestroyBlock(blockPos);
            if (result == BlockBreakResult.IN_PROGRESS || result == BlockBreakResult.COMPLETED_WAIT) {
                skipIteration.set(true);
            }
            if (result != BlockBreakResult.IN_PROGRESS) {
                this.setCooldown(blockPos, ConfigUtils.getBreakCooldown());
            }
            return;
        }
        // 清除含水方块：目标格位是含水方块时，先破坏该方块，排水交给后续 tick 的普通排液流程
        if (Configs.Fluid.FLUID_CLEAR_WATERLOGGED.getBooleanValue()
                && isWaterloggedBlock(current)) {
            BlockBreakResult result = BreakUtils.INSTANCE.continueDestroyBlock(blockPos);
            if (result == BlockBreakResult.IN_PROGRESS || result == BlockBreakResult.COMPLETED_WAIT) {
                skipIteration.set(true);
            }
            this.setCooldown(blockPos, ConfigUtils.getBreakCooldown());
            return;
        }
        if (!InventoryUtils.switchToItems(player, fillItems.toArray(new Item[0]))) {
            return;
        }
        Action action = new Action()
                .setActionSource(ActionManager.ActionSource.FLUID)
                .queueAction(blockPos, Direction.UP, false, player);
        ActionManager.INSTANCE.setNeedWaitModifyLookFromAction(action.getNeedWaitModifyLook());
        if (ActionManager.INSTANCE.sendQueue(player).isWaiting()) {
            skipIteration.set(true);
        } else {
            setCooldown(blockPos, Fluids.WATER.getTickDelay(level) * 2);
        }
    }
}