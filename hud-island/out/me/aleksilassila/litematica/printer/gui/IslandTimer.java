package me.aleksilassila.litematica.printer.gui;

import java.util.concurrent.ThreadLocalRandom;

final class IslandTimer {
    static final long IDLE=120_000_000_000L, INTERVAL=600_000_000_000L, DISPLAY=9_000_000_000L;
    long disabled=-1,notice=-1;
    int index=-1;

    void tick(long now,boolean enabled,long elapsed,boolean reminders) {
        if (!enabled && disabled<0) disabled=now;
        if (enabled) disabled=-1;
        if (!enabled || !reminders) notice=-1;
        long interval=elapsed/INTERVAL;
        if (interval>previous && enabled && reminders) {
            int pick=ThreadLocalRandom.current().nextInt(index<0?8:7);
            index=index>=0 && pick>=index?pick+1:pick;
            notice=now;
        }
        if (enabled) previous=interval;
    }
    private long previous;
    boolean idle(long now) {return disabled>=0 && now-disabled>=IDLE;}
    boolean visible(long now) {return notice>=0 && now-notice<DISPLAY;}
    long minutes(){return previous*10;}
    static boolean night(long clock){long time=Math.floorMod(clock,24000);return time>=13000 && time<23000;}
}