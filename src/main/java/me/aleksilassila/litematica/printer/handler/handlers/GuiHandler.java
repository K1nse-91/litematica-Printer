package me.aleksilassila.litematica.printer.handler.handlers;

import me.aleksilassila.litematica.printer.config.Configs;
import me.aleksilassila.litematica.printer.enums.BlockMatchResult;
import me.aleksilassila.litematica.printer.enums.PrintModeType;
import me.aleksilassila.litematica.printer.go.AutoTrenchController;
import me.aleksilassila.litematica.printer.handler.ClientPlayerTickHandler;
import me.aleksilassila.litematica.printer.handler.ClientPlayerTickManager;
import me.aleksilassila.litematica.printer.utils.BlockStateUtils;
import me.aleksilassila.litematica.printer.utils.ConfigUtils;
import me.aleksilassila.litematica.printer.utils.InventoryUtils;
import me.aleksilassila.litematica.printer.utils.LitematicaUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/** Samples the current interaction range using the existing bounded handler traversal. */
public class GuiHandler extends ClientPlayerTickHandler {
    public static final String NAME = "gui";
    private static final List<PrintModeType> SAMPLE_MODES = List.of(
            PrintModeType.PRINTER, PrintModeType.MINE, PrintModeType.TRENCH, PrintModeType.FILL, PrintModeType.FLUID);
    private final Map<PrintModeType, Progress> progress = new EnumMap<>(PrintModeType.class);
    private final Map<Item, Integer> demand = new HashMap<>();
    private Materials materials = Materials.EMPTY;
    private BlockPos sampleOrigin;
    private long materialsTick = Long.MIN_VALUE;
    private boolean printing, mining, trenching, filling, draining;

    public GuiHandler() {
        super(NAME, null, Configs.Core.RENDER_HUD, null, true);
        initializeProgress();
    }

    public void resetHud() {
        initializeProgress();
        demand.clear();
        materials = Materials.EMPTY;
        sampleOrigin = null;
        materialsTick = Long.MIN_VALUE;
    }

    private void initializeProgress() {
        for (var mode : SAMPLE_MODES) {
            progress.put(mode, new Progress());
        }
    }

    public Snapshot snapshot(PrintModeType mode, long tick) {
        return progress.get(mode).snapshot(tick);
    }

    public Materials getMaterials() {
        return materials;
    }

    @Override
    protected boolean needsRangeCheck() {
        return false;
    }

    @Override
    protected void preprocess() {
        boolean print = ConfigUtils.isPrintMode();
        boolean mine = ConfigUtils.isMineMode();
        boolean trench = ConfigUtils.isTrenchMode();
        boolean fill = ConfigUtils.isFillMode();
        boolean fluid = ConfigUtils.isFluidMode();
        BlockPos cell = player.blockPosition();
        if (!Objects.equals(sampleOrigin, cell) || printing != print || mining != mine
                || trenching != trench || filling != fill || draining != fluid) {
            sampleOrigin = cell.immutable();
            progress.values().forEach(Progress::clearSample);
            demand.clear();
        }
        printing = print;
        mining = mine;
        trenching = trench;
        filling = fill;
        draining = fluid;
    }

    @Override
    protected void executeIteration(BlockPos pos, AtomicReference<Boolean> skipIteration) {
        BlockState current = level.getBlockState(pos);
        if (printing) {
            samplePrint(pos, current);
        }
        if (draining && LitematicaUtils.isWithinSelection1ModeRangeOrTouching(pos)
                && ConfigUtils.isPositionInSelectionRange(player, pos, Configs.Fluid.FLUID_SELECTION_TYPE)) {
            progress.get(PrintModeType.FLUID).count(current.getFluidState().isEmpty());
        }
        if (!(mining || trenching || filling) || !LitematicaUtils.isWithinSelection1ModeRange(pos)) {
            return;
        }
        if (filling && ConfigUtils.isPositionInSelectionRange(player, pos, Configs.Fill.FILL_SELECTION_TYPE)) {
            boolean placed = Arrays.asList(ClientPlayerTickManager.FILL.getFillModeItemList())
                    .contains(current.getBlock().asItem());
            progress.get(PrintModeType.FILL).count(placed);
        }
        if (ConfigUtils.isPositionInSelectionRange(player, pos, Configs.Mine.MINE_SELECTION_TYPE)) {
            if (mining) {
                progress.get(PrintModeType.MINE).count(current.isAir());
            }
            if (trenching && (!AutoTrenchController.INSTANCE.isActive()
                    || AutoTrenchController.INSTANCE.isInActiveSlice(pos))) {
                progress.get(PrintModeType.TRENCH).count(current.isAir());
            }
        }
    }

    private void samplePrint(BlockPos pos, BlockState current) {
        BlockState wanted = LitematicaUtils.getSchematicBlockState(pos);
        if (wanted == null || wanted.isAir() || !PrintHandler.acceptsMaterialSample(wanted)
                || !ConfigUtils.isPositionInSelectionRange(player, pos, Configs.Print.PRINT_SELECTION_TYPE)) {
            return;
        }
        BlockMatchResult match = BlockMatchResult.compare(wanted, current);
        boolean dry = BlockStateUtils.isDryWaterloggedBlock(wanted, current);
        progress.get(PrintModeType.PRINTER).count(match == BlockMatchResult.CORRECT && !dry);
        Item item = Items.AIR;
        if (dry) {
            item = Items.WATER_BUCKET;
        } else if (match == BlockMatchResult.MISSING || match == BlockMatchResult.WRONG_BLOCK) {
            if (BlockStateUtils.isLavaSource(wanted)) {
                item = Configs.Print.PRINT_LAVA.getBooleanValue() ? Items.LAVA_BUCKET : Items.AIR;
            } else if (wanted.is(Blocks.WATER)) {
                if (BlockStateUtils.isWaterBlock(wanted)) {
                    if (Configs.Print.PRINT_WATER.getBooleanValue()) {
                        item = Items.WATER_BUCKET;
                    } else if (Configs.Print.PRINT_ICE_FOR_WATER.getBooleanValue()) {
                        item = Items.ICE;
                    }
                }
            } else {
                item = wanted.getBlock().asItem();
            }
        }
        if (item != Items.AIR) {
            demand.merge(item, 1, Integer::sum);
        }
    }

    @Override
    protected void stopIteration(boolean interrupted) {
        if (interrupted) {
            return;
        }
        long now = level.getGameTime();
        for (var tracker : progress.values()) {
            tracker.publish(sampleOrigin, now);
        }
        if (materialsTick == Long.MIN_VALUE || now - materialsTick >= 10) {
            materials = sampleMaterials();
            materialsTick = now;
        }
        demand.clear();
    }

    private Materials sampleMaterials() {
        int blocks = 0;
        int shulkers = 0;
        Map<Item, Integer> available = new HashMap<>();
        boolean countShulkerContents = Configs.Core.QUICK_SHULKER.getBooleanValue();
        for (var stack : InventoryUtils.getMainStacks(player.getInventory())) {
            if (stack.isEmpty()) continue;
            available.merge(stack.getItem(), stack.getCount(), Integer::sum);
            if (InventoryUtils.isShulkerItem(stack.getItem())) {
                shulkers += stack.getCount();
                if (countShulkerContents) {
                    var contents = stack.get(DataComponents.CONTAINER);
                    if (contents != null) {
                        for (var stored : contents.nonEmptyItems()) {
                            //#if MC >= 260100
                            //$$ var itemStack = stored.create();
                            //$$ available.merge(itemStack.getItem(), stored.count(), Integer::sum);
                            //#else
                            available.merge(stored.getItem(), stored.getCount(), Integer::sum);
                            //#endif
                        }
                    }
                }
            } else if (stack.getItem() instanceof BlockItem) {
                blocks += stack.getCount();
            }
        }
        List<Missing> missing = player.getAbilities().instabuild ? List.of() : demand.entrySet().stream()
                .map(entry -> new Missing(entry.getKey(),
                        entry.getValue() - available.getOrDefault(entry.getKey(), 0)))
                .filter(entry -> entry.count() > 0)
                .sorted(Comparator.comparingInt(Missing::count).reversed()
                        .thenComparing(entry -> BuiltInRegistries.ITEM.getKey(entry.item()).toString()))
                .toList();
        return new Materials(blocks, shulkers, missing);
    }

    public record Snapshot(long finished, long total, double rate, long elapsedTicks) {
    }

    public record Missing(Item item, int count) {
    }

    public record Materials(int blocks, int shulkers, List<Missing> missing) {
        private static final Materials EMPTY = new Materials(0, 0, List.of());
    }

    private static final class Progress {
        private long counted;
        private long done;
        private long finished;
        private long total;
        private long started = Long.MIN_VALUE;
        private long lastTick;
        private double rate;
        private BlockPos lastOrigin;

        void count(boolean complete) {
            counted++;
            if (complete) done++;
        }

        void clearSample() {
            counted = 0;
            done = 0;
        }

        void publish(BlockPos at, long tick) {
            if (started == Long.MIN_VALUE && counted > 0) {
                started = tick;
            }
            if (Objects.equals(lastOrigin, at) && counted == total && tick > lastTick) {
                double observed = Math.max(0, (done - finished) * 20.0 / (tick - lastTick));
                rate = observed > 0 && rate == 0 ? observed : rate * 0.85 + observed * 0.15;
            } else {
                rate = 0;
            }
            lastOrigin = at;
            lastTick = tick;
            finished = done;
            total = counted;
            clearSample();
        }

        Snapshot snapshot(long tick) {
            if (tick - lastTick > 40) {
                rate = 0;
            }
            return new Snapshot(finished, total, rate, started == Long.MIN_VALUE ? 0 : Math.max(0, tick - started));
        }
    }
}
