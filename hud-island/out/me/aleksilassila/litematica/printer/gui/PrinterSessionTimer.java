package me.aleksilassila.litematica.printer.gui;

import me.aleksilassila.litematica.printer.utils.ConfigUtils;
import net.minecraft.client.Minecraft;

/** Client-thread only. No level references or persistence across JVM launches. */
public final class PrinterSessionTimer {
    private static final PrinterSessionTimer SESSION = new PrinterSessionTimer();
    private long total, last;
    private boolean running;

    long sample(long now, boolean enabled) {
        if (running) total += Math.max(0L, now - last);
        last = now;
        running = enabled;
        return total;
    }

    private static long blocks,next=1000;
    static void addBlocks(long count) {
        if(count<=0)return;
        blocks+=count;
        while(blocks>=next) {
            IslandAdvisor.award(next);
            next=next==1000?5000:next==5000?10000:next+10000;
        }
    }

    public static void tick() {
        sync();
        IslandAdvisor.tick(Minecraft.getInstance(),System.nanoTime());
    }

    public static long sync() {
        Minecraft mc = Minecraft.getInstance();
        boolean enabled = mc != null && mc.level != null && mc.player != null && ConfigUtils.isPrinterEnable();
        long now = System.nanoTime();
        long elapsed = SESSION.sample(now, enabled);
        if (mc != null && mc.level != null && mc.player != null)
            IslandMascot.clock(now, enabled, elapsed);
        return elapsed / 1_000_000_000L;
    }
}
