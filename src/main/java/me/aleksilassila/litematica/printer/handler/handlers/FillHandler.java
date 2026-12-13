package me.aleksilassila.litematica.printer.handler.handlers;

import lombok.Getter;
import me.aleksilassila.litematica.printer.I18n;
import me.aleksilassila.litematica.printer.config.Configs;
import me.aleksilassila.litematica.printer.enums.FillBlockModeType;
import me.aleksilassila.litematica.printer.enums.PrintModeType;
import me.aleksilassila.litematica.printer.handler.ClientPlayerTickHandler;
import me.aleksilassila.litematica.printer.printer.action.Action;
import me.aleksilassila.litematica.printer.printer.ActionManager;
import me.aleksilassila.litematica.printer.utils.*;
import me.aleksilassila.litematica.printer.mixin_extension.BlockBreakResult;
import me.aleksilassila.litematica.printer.printer.PrinterBox;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

public class FillHandler extends ClientPlayerTickHandler {
    public final static String NAME = "fill";

    // Only plants we actually cleared may extend FILL into outside water; unrelated air/terrain never does.
    private final Set<BlockPos> aquaticFollowups = new LinkedHashSet<>();
    private ClientLevel aquaticWorld;
    private List<PrinterBox> aquaticSelection = List.of();
    private long aquaticWarningTick = Long.MIN_VALUE;

    public void resetAquaticRuntime() {
        aquaticFollowups.clear(); aquaticWorld = null; aquaticSelection = List.of();
        aquaticWarningTick = Long.MIN_VALUE;
    }

    @Override
    public void tick() {
        if (!ConfigUtils.isPrinterEnable() || !ConfigUtils.isFillMode()) resetAquaticRuntime();
        super.tick();
    }

    private List<String> fillCacheBlocklist = new ArrayList<>();
    private List<String> trenchFluidRules = List.of();
    private final List<Item> trenchFluidItems = new ArrayList<>();
    @Getter
    private Item[] fillModeItemList = new Item[0];

    public FillHandler() {
        super(NAME, PrintModeType.FILL, Configs.Core.FILL, Configs.Fill.FILL_SELECTION_TYPE, true);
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
        List<PrinterBox> selection = List.copyOf(LitematicaUtils.createSelection1Boxes());
        if (aquaticWorld != level || !aquaticSelection.equals(selection)) resetAquaticRuntime();
        aquaticWorld = level; aquaticSelection = selection;
        aquaticFollowups.removeIf(pos -> !LitematicaUtils.isWithinSelectionBoxes(aquaticSelection,pos)
                && !(Configs.Fluid.FLUID_INCLUDE_TOUCHING.getBooleanValue()
                    && LitematicaUtils.isOutsideSelectionTouching(aquaticSelection,pos,true)));
        FillBlockModeType fillMode = (FillBlockModeType) Configs.Fill.FILL_BLOCK_MODE.getOptionListValue();
        switch (fillMode) {
            case BLOCKLIST:
                this.resolveBlockListFillItems();
                break;
            case HANDHELD:  // 手持物品
                if (Configs.Fill.FILL_BLOCK_MODE.getOptionListValue() == FillBlockModeType.HANDHELD) {
                    ItemStack heldStack = player.getMainHandItem(); // 获取主手物品
                    if (!heldStack.isEmpty() && heldStack.getCount() > 0) {
                        fillModeItemList = new Item[]{player.getMainHandItem().getItem()};
                    } else {
                        fillModeItemList = new Item[0];
                    }
                }
                break;
        }
    }

    /** 供挖掘/挖沟模式读取当前填充模式配置的方块列表；手持模式下若手里不是方块则回退到填充名单 */
    public Item[] resolveFillItemsForTrench(@Nullable net.minecraft.client.player.LocalPlayer currentPlayer) {
        FillBlockModeType fillMode = (FillBlockModeType) Configs.Fill.FILL_BLOCK_MODE.getOptionListValue();
        if (fillMode == FillBlockModeType.HANDHELD && currentPlayer != null) {
            ItemStack heldStack = currentPlayer.getMainHandItem();
            if (!heldStack.isEmpty() && heldStack.getCount() > 0 && heldStack.getItem() instanceof BlockItem) {
                return new Item[]{heldStack.getItem()};
            }
        }
        return this.resolveBlockListFillItems();
    }

    /** Trench-only priority: fluid replacement list first, then the existing trench/fill source. */
    public Item[] resolveFluidFillItemsForTrench(@Nullable net.minecraft.client.player.LocalPlayer currentPlayer) {
        List<String> rules = Configs.Fluid.FLUID_REPLACE_BLOCK_LIST.getStrings();
        if (!rules.equals(trenchFluidRules)) {
            trenchFluidRules = List.copyOf(rules); trenchFluidItems.clear();
            for (String rule : rules) {
                for (Item item : BuiltInRegistries.ITEM) {
                    if (item instanceof BlockItem && PinYinSearchUtils.matchName(rule, new ItemStack(item)))
                        trenchFluidItems.add(item);
                }
            }
        }
        java.util.LinkedHashSet<Item> result = new java.util.LinkedHashSet<>(trenchFluidItems);
        for (Item item : resolveFillItemsForTrench(currentPlayer)) if (item instanceof BlockItem) result.add(item);
        return result.toArray(new Item[0]);
    }

    private Item[] resolveBlockListFillItems() {
        List<String> strings = Configs.Fill.FILL_BLOCK_LIST.getStrings();
        if (!strings.equals(fillCacheBlocklist)) {
            fillCacheBlocklist = new ArrayList<>(strings);
            fillModeItemList = new Item[0];
            if (!strings.isEmpty()) {
                List<Item> items = new ArrayList<>();
                for (String itemName : fillCacheBlocklist) {
                    items.addAll(BuiltInRegistries.ITEM
                            .stream()
                            .filter(item -> PinYinSearchUtils.matchName(itemName, new ItemStack(item)))
                            .toList()
                    );
                }
                fillModeItemList = items.toArray(new Item[0]);
            }
        }
        return fillModeItemList;
    }

    @Override
    protected boolean canIterate() {
        return fillModeItemList.length > 0;
    }

    /**
     * 位置级过滤：非填充目标（已正确的实心方块等）直接跳过，不消耗「每刻放置方块数」额度。
     * 目标判定若留在 executeIteration 里，范围内的实心方块也会把每刻额度吃光，
     * 扫描推进被压到每刻几格，填充会异常缓慢。
     */
    @Override
    public boolean canProcessPos(BlockPos blockPos) {
        if (Configs.Fill.FILL_BLOCK_MODE.getOptionListValue() == FillBlockModeType.HANDHELD) {
            ItemStack heldStack = player.getMainHandItem(); // 获取主手物品
            if (heldStack.isEmpty() || heldStack.getCount() <= 0) {
                return false;
            }
        }
        return isWithinSelectionRange(blockPos) && isFillTarget(level.getBlockState(blockPos));
    }

    @Override
    protected Iterable<BlockPos> getCustomIterationPositions(PrinterBox box) {
        boolean touching = Configs.Fluid.FLUID_INCLUDE_TOUCHING.getBooleanValue();
        if (!touching && aquaticFollowups.isEmpty()) return null;
        Set<BlockPos> positions = new LinkedHashSet<>();
        // Refill lower cells first so sand/gravel can build support for cells cleared above the stem.
        aquaticFollowups.stream().sorted(java.util.Comparator.comparingInt(BlockPos::getY)).forEach(positions::add);
        for (BlockPos pos : touching ? box.expand(1) : box) positions.add(pos.immutable());
        return positions;
    }

    private boolean isOutsideAquaticTarget(BlockPos pos) {
        if (!Configs.Fluid.FLUID_INCLUDE_TOUCHING.getBooleanValue()
                || !LitematicaUtils.isOutsideSelectionTouching(aquaticSelection, pos, true)) return false;
        BlockState state = level.getBlockState(pos);
        return BlockStateUtils.isClearableAquaticPlant(state)
                || (BlockStateUtils.isClearableCandle(state)
                    && (!state.getFluidState().isEmpty() || BlockStateUtils.hasAdjacentFluid(level, pos)))
                || (aquaticFollowups.contains(pos) && state.getFluidState().is(FluidTags.WATER)
                    && BlockUtils.isReplaceable(state));
    }

    @Override
    protected boolean isWithinSelectionRange(BlockPos pos) {
        return LitematicaUtils.isWithinSelectionBoxes(aquaticSelection, pos) || isOutsideAquaticTarget(pos);
    }

    @Override
    protected boolean isAllowedBySelectionType(BlockPos pos) {
        if (LitematicaUtils.isWithinSelectionBoxes(aquaticSelection, pos)) return super.isAllowedBySelectionType(pos);
        if (!isOutsideAquaticTarget(pos)) return false;
        for (Direction side : Direction.values()) {
            BlockPos inside = pos.relative(side);
            if (LitematicaUtils.isWithinSelectionBoxes(aquaticSelection, inside)
                    && super.isAllowedBySelectionType(inside)) return true;
        }
        return false;
    }

    /** Ordinary inside fill targets plus the precisely bounded aquatic/candle preparation targets. */
    private boolean isFillTarget(BlockState state) {
        return BlockStateUtils.isClearableWaterObstacle(state) || state.isAir()
                || (state.getBlock() instanceof LiquidBlock)
                || Configs.Print.REPLACEABLE_LIST.getStrings().stream().anyMatch(s -> PinYinSearchUtils.matchName(s, state));
    }

    @Override
    protected void executeIteration(BlockPos blockPos, AtomicReference<Boolean> skipIteration) {
        // Always inspect the current world: a lower kelp/seagrass break may already have cleared this cell.
        if (BlockStateUtils.isClearableWaterObstacle(level.getBlockState(blockPos))) {
            clearAquaticPlant(blockPos, skipIteration);
            return;
        }
        // 目标判定已在 canProcessPos 完成：不通过的格位不会走到这里，也不消耗放置额度
        boolean aquaticRefill = aquaticFollowups.contains(blockPos);
        Item[] items = aquaticRefill ? aquaticFillItems(blockPos) : this.fillModeItemList;
        if (aquaticRefill && !hasAquaticFill(items)) {warnMissingAquaticFill();skipIteration.set(true);return;}
        if (!InventoryUtils.switchToItems(player, items)) {
            return;
        }
        if (Configs.Place.FALLING_CHECK.getBooleanValue() &&
            player.getMainHandItem().getItem() instanceof BlockItem item &&
            item.getBlock() instanceof FallingBlock block &&
            FallingBlock.isFree(level.getBlockState(blockPos.below()))
        ) {
            MessageUtils.setOverlayMessage(I18n.BLOCK_NO_SUPPORT.getName(block.getName().getString()));
            return;
        }

        Action action;
        if (ConfigUtils.getFillModeFacing() != null) {
            action = new Action()
                    .setActionSource(ActionManager.ActionSource.FILL)
                    .setLookDirection(ConfigUtils.getFillModeFacing().getOpposite())
                    .queueAction(blockPos, ConfigUtils.getFillModeFacing(), false, player);
        } else {
            action = new Action()
                    .setActionSource(ActionManager.ActionSource.FILL)
                    .queueAction(blockPos, getPlayerPlacementDirection(), false, player);
        }
        ActionManager.INSTANCE.setLook(action.getPlayerLook());
        ActionManager.INSTANCE.setNeedWaitModifyLookFromAction(action.getNeedWaitModifyLook());
        // 固定方向填充：目标视角已通过 look 包同步给服务端，无需等待客户端镜头实际转向，
        // 否则每次发送都会因 WAITING_FOR_LOOK 停轮，每刻只能放置 1 个
        ActionManager.INSTANCE.setWaitForHorizontalLook(false);
        if (aquaticRefill) {
            ClientLevel sentWorld = level;
            List<PrinterBox> sentSelection = aquaticSelection;
            ActionManager.INSTANCE.setExpectedStackPredicate(stack -> stack.getItem() instanceof BlockItem blockItem
                    && java.util.Arrays.stream(items).anyMatch(stack::is)
                    && (!Configs.Place.FALLING_CHECK.getBooleanValue() || !(blockItem.getBlock() instanceof FallingBlock)
                        || !FallingBlock.isFree(sentWorld.getBlockState(blockPos.below())))
                    && ConfigUtils.isFillMode() && sentWorld == aquaticWorld
                    && net.minecraft.client.Minecraft.getInstance().level == sentWorld
                    && sentSelection.equals(LitematicaUtils.createSelection1Boxes())
                    && isWithinSelectionRange(blockPos) && isAllowedBySelectionType(blockPos)
                    && !BlockStateUtils.isClearableWaterObstacle(sentWorld.getBlockState(blockPos))
                    && BlockUtils.isReplaceable(sentWorld.getBlockState(blockPos)));
        }
        ActionManager.SendResult result = ActionManager.INSTANCE.sendQueue(player);
        if (result.isWaiting()) {
            skipIteration.set(true);
        } else {
            this.setCooldown(blockPos, ConfigUtils.getPlaceCooldown());
        }
    }

    private void clearAquaticPlant(BlockPos pos, AtomicReference<Boolean> skipIteration) {
        this.setExecuteConsumedQuota(false);
        Item[] blocks = aquaticFillItems(pos);
        if (!hasAquaticFill(blocks)) {
            warnMissingAquaticFill(); skipIteration.set(true); return;
        }
        // Only request EMT inventory/restock after proving that a matching fill block exists.
        if (!InventoryUtils.switchToItems(player, blocks)) {skipIteration.set(true);return;}
        if (!BreakUtils.canClearWaterObstacle(pos)) return;
        this.rememberAquaticColumn(pos);
        BlockBreakResult result = BreakUtils.INSTANCE.continueDestroyBlockForMine(pos, Direction.DOWN, false);
        if (result == BlockBreakResult.COMPLETED || result == BlockBreakResult.COMPLETED_WAIT
                || result == BlockBreakResult.IN_PROGRESS) {
            aquaticFollowups.add(pos.immutable());
            if (result != BlockBreakResult.IN_PROGRESS) {
                this.setCooldown(pos, 1); // Next tick observes water/air before any placement is attempted.
            }
        }
        skipIteration.set(true);
    }

    private Item[] aquaticFillItems(BlockPos pos) {
        return java.util.Arrays.stream(fillModeItemList).filter(item -> item instanceof BlockItem blockItem
                && !BlockStateUtils.isClearableWaterObstacle(blockItem.getBlock().defaultBlockState())
                && (!Configs.Place.FALLING_CHECK.getBooleanValue() || !(blockItem.getBlock() instanceof FallingBlock)
                    || !FallingBlock.isFree(level.getBlockState(pos.below())))).toArray(Item[]::new);
    }

    private boolean hasAquaticFill(Item[] blocks) {
        return java.util.Arrays.stream(blocks).anyMatch(item -> player.getAbilities().instabuild
                || InventoryUtils.countAvailableIncludingShulkers(player, item) > 0);
    }

    private void warnMissingAquaticFill() {
        long now = level.getGameTime();
        if (aquaticWarningTick == Long.MIN_VALUE || now - aquaticWarningTick >= 100L) {
            aquaticWarningTick = now;
            MessageUtils.setOverlayMessage(MessageUtils.translatable("litematica_printer.fill.missingAquaticFill"));
        }
    }

    /** Server confirmation, rather than optimistic local placement, retires a boundary refill obligation. */
    public void onAquaticServerBlockUpdate(ClientLevel world, BlockPos pos, BlockState state) {
        if (world == null || world != aquaticWorld || !aquaticFollowups.contains(pos)) return;
        if (!BlockStateUtils.isClearableWaterObstacle(state) && state.getFluidState().isEmpty()
                && !BlockUtils.isReplaceable(state)) aquaticFollowups.remove(pos);
    }

    public void onAquaticServerChunk(ClientLevel world, int chunkX, int chunkZ) {
        if (world == null || world != aquaticWorld) return;
        for (BlockPos pos : List.copyOf(aquaticFollowups)) {
            if (pos.getX() >> 4 == chunkX && pos.getZ() >> 4 == chunkZ)
                onAquaticServerBlockUpdate(world,pos,world.getBlockState(pos));
        }
    }

    private void rememberAquaticColumn(BlockPos base) {
        BlockState state = level.getBlockState(base);
        boolean kelp = state.is(Blocks.KELP) || state.is(Blocks.KELP_PLANT);
        boolean tallSeagrass = state.is(Blocks.TALL_SEAGRASS);
        if (!kelp && !tallSeagrass) return;
        for (BlockPos above = base.above(); above.getY() <= level.getMaxY(); above = above.above()) {
            if (!BlockStateUtils.isColumnLoaded(level,above.getX() >> 4,above.getZ() >> 4)) break;
            BlockState next = level.getBlockState(above);
            if (kelp ? !(next.is(Blocks.KELP) || next.is(Blocks.KELP_PLANT)) : !next.is(Blocks.TALL_SEAGRASS)) break;
            if (isWithinSelectionRange(above) && isAllowedBySelectionType(above)) aquaticFollowups.add(above.immutable());
        }
    }

}