package me.aleksilassila.litematica.printer.gui;

import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.schematic.placement.SubRegionPlacement.RequiredEnabled;
import fi.dy.masa.litematica.world.SchematicWorldHandler;
import java.util.*;
import me.aleksilassila.litematica.printer.Reference;
import me.aleksilassila.litematica.printer.config.Configs;
import me.aleksilassila.litematica.printer.enums.*;
import me.aleksilassila.litematica.printer.handler.handlers.GuiHandler.Snapshot;
import me.aleksilassila.litematica.printer.handler.handlers.PrintHandler;
import me.aleksilassila.litematica.printer.utils.*;
import net.minecraft.core.BlockPos;

import me.aleksilassila.litematica.printer.gui.IslandChunkTracker.Region;

final class PlacementProgress {
    private record Identity(Object placement, Object schematic, Object rotation, Object mirror) {}
    private static List<Region> regions=List.of();
    private static IslandChunkTracker tracker=new IslandChunkTracker(regions);
    private static Object dimension, schematic, filter;
    private static List<?> rules=List.of();
    private static int baseY;
    private static long lastTick=Long.MIN_VALUE, nextCheck, start;
    private static Snapshot result = new Snapshot(0,0,0,0);
    static int chunks() { return tracker.chunks(); }

    static Snapshot read(long tick) {
        var mc=Reference.MINECRAFT;
        var world=SchematicWorldHandler.getSchematicWorld();
        var selection=Configs.Print.PRINT_SELECTION_TYPE.getOptionListValue();
        if (mc.level==null || mc.player==null) return new Snapshot(0,0,0,0);
        boolean reset=dimension!=mc.level || schematic!=world || tick<lastTick || filter!=selection;
        if (!reset && lastTick==tick) return result;
        lastTick=tick;
        if (reset || tick>=nextCheck) {
            nextCheck=tick+5;
            var currentRules=List.of(Configs.Print.PRINT_SKIP.getBooleanValue(),
                List.copyOf(Configs.Print.PRINT_SKIP_LIST.getStrings()),
                Configs.Print.PRINT_SCAN_WHITELIST.getBooleanValue(),
                List.copyOf(Configs.Print.PRINT_SCAN_WHITELIST_LIST.getStrings()),
                Configs.Print.PRINT_SKIP_SHULKER.getBooleanValue(),Configs.Print.SKIP_WATERLOGGED_BLOCK.getBooleanValue());
            if (reset || regions.isEmpty()) baseY = mc.player.getBlockY();
            var layers = DataManager.getRenderLayerRange();
            boolean clipped = selection == SelectionType.LITEMATICA_RENDER_LAYER
                    && layers.getLayerMode() != fi.dy.masa.malilib.util.LayerMode.ALL;
            var current = new ArrayList<Region>();
            if (world!=null) for (var placement : DataManager.getSchematicPlacementManager().getAllSchematicsPlacements()) {
                if (!placement.isEnabled()) continue;
                for (var box : placement.getSubRegionBoxes(RequiredEnabled.PLACEMENT_ENABLED).values()) {
                    BlockPos a = box.getPos1(), b = box.getPos2();
                    if (a == null || b == null) continue;
                    int x0=Math.min(a.getX(),b.getX()), x1=Math.max(a.getX(),b.getX());
                    int y0=Math.min(a.getY(),b.getY()), y1=Math.max(a.getY(),b.getY());
                    int z0=Math.min(a.getZ(),b.getZ()), z1=Math.max(a.getZ(),b.getZ());
                    if (selection == SelectionType.LITEMATICA_SELECTION_BELOW_PLAYER) y1=Math.min(y1,baseY);
                    if (selection == SelectionType.LITEMATICA_SELECTION_ABOVE_PLAYER) y0=Math.max(y0,baseY);
                    if (clipped) {
                        int lo=layers.getMinLayerBoundary(), hi=layers.getMaxLayerBoundary();
                        switch (layers.getAxis()) {
                            case X -> { x0=Math.max(x0,lo); x1=Math.min(x1,hi); }
                            case Y -> { y0=Math.max(y0,lo); y1=Math.min(y1,hi); }
                            case Z -> { z0=Math.max(z0,lo); z1=Math.min(z1,hi); }
                        }
                    }
                    if (x0<=x1 && y0<=y1 && z0<=z1) {
                        var identity=new Identity(placement,placement.getSchematic(),placement.getRotation(),placement.getMirror());
                        current.add(new Region(identity,x0,y0,z0,x1,y1,z1));
                    }
                }
            }
            if (reset || !currentRules.equals(rules) || !current.equals(regions)) {
                dimension=mc.level;
                schematic=world;
                filter=selection;
                regions=current;
                rules=currentRules;
                tracker=new IslandChunkTracker(regions);
                start=tick;
            }
        }
        if (world==null || regions.isEmpty()) return result=new Snapshot(0,0,0,0);
        var level=mc.level;
        var pos=mc.player.blockPosition();
        tracker.tick(new IslandChunkTracker.Probe() {
            private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
            public boolean loaded(int x,int z) {
                return BlockStateUtils.isColumnLoaded(level,x,z) && world.getChunkSource().hasChunk(x,z);
            }
            public int sample(int x,int y,int z) {
                cursor.set(x,y,z);
                var wanted=world.getBlockState(cursor);
                if (wanted.isAir() || !PrintHandler.acceptsMaterialSample(wanted)) return 0;
                var actual=level.getBlockState(cursor);
                return BlockMatchResult.compare(wanted,actual)==BlockMatchResult.CORRECT
                    && !BlockStateUtils.isDryWaterloggedBlock(wanted,actual) ? 2 : 1;
            }
        },tick,pos.getX()>>4,pos.getZ()>>4,Math.max(3,mc.options.renderDistance().get())+3);
        // Use the printer's local work rate, never the number of blocks newly discovered.
        var local=me.aleksilassila.litematica.printer.handler.ClientPlayerTickManager.GUI.snapshot(PrintModeType.PRINTER,tick);
        return result=new Snapshot(tracker.done(),tracker.total(),local.rate(),tick-start);
    }
}
