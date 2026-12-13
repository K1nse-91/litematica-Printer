package me.aleksilassila.litematica.printer.gui;

import java.util.ArrayList;
import java.util.List;

/** Pure geometry shared by rendering, hit testing and offline layout checks. */
public final class UiLayout {
    private UiLayout() {}
    public record Box(int x, int y, int w, int h) {
        public int right() { return x + w; }
        public int bottom() { return y + h; }
        public boolean contains(double mx, double my) { return mx >= x && mx < right() && my >= y && my < bottom(); }
        public Box inset(int p) { int n = Math.max(0, Math.min(p, Math.min(w, h) / 2)); return new Box(x+n,y+n,w-2*n,h-2*n); }
    }
    public static Box panel(int width, int height, int preferredWidth, int preferredHeight) {
        int w = Math.max(1, Math.min(preferredWidth, width - Math.min(16, width / 8)));
        int h = Math.max(1, Math.min(preferredHeight, height - Math.min(16, height / 8)));
        return new Box((width-w)/2,(height-h)/2,w,h);
    }
    /** Fits intrinsic text widths to a bounded row; callers ellipsize constrained labels. */
    public static List<Box> row(Box area, int gap, int... desired) {
        List<Box> result = new ArrayList<>();
        if (desired.length == 0) return result;
        gap = Math.min(gap, area.w() / Math.max(1, 2 * desired.length));
        int budget = Math.max(0, area.w() - gap * (desired.length-1));
        long total = 0; for (int w : desired) total += Math.max(1,w);
        int x = area.x(); long cumulative = 0;
        for (int w : desired) {
            long before = cumulative; cumulative += Math.max(1,w);
            int allocated = total <= budget ? Math.max(1,w) : (int)(cumulative*budget/total-before*budget/total);
            result.add(new Box(x,area.y(),allocated,area.h())); x += allocated + gap;
        }
        return result;
    }
    public record Picker(Box panel, Box header, Box search, Box tabs, Box grid, Box footer, int columns, int rows) {
        public int pageSize() { return columns * rows; }
        public Box cell(int index) {
            int col = index % columns, row = index / columns;
            int x = grid.x()+col*grid.w()/columns, right = grid.x()+(col+1)*grid.w()/columns;
            int y = grid.y()+row*grid.h()/rows, bottom = grid.y()+(row+1)*grid.h()/rows;
            return new Box(x,y,right-x,bottom-y);
        }
    }
    public static Picker picker(int width, int height) {
        Box panel=panel(width,height,620,420), in=panel.inset(12);
        // Shrink vertical chrome only for windows smaller than Minecraft's normal GUI minimum.
        int unit=Math.min(22,Math.max(1,in.h()/7)), gap=Math.min(6,Math.max(0,in.h()/28));
        Box header=new Box(in.x(),in.y(),in.w(),unit);
        Box search=new Box(in.x(),header.bottom()+gap,in.w(),unit);
        Box tabs=new Box(in.x(),search.bottom()+gap,in.w(),unit);
        Box footer=new Box(in.x(),in.bottom()-unit,in.w(),unit);
        Box grid=new Box(in.x(),tabs.bottom()+gap,in.w(),Math.max(1,footer.y()-gap-tabs.bottom()-gap));
        return new Picker(panel,header,search,tabs,grid,footer,Math.max(1,in.w()/48),Math.max(1,grid.h()/38));
    }
}
