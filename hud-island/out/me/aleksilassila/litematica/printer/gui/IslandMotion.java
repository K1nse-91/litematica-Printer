package me.aleksilassila.litematica.printer.gui;

/** Reversible, frame-rate independent transition. A live data update never restarts it. */
final class IslandMotion {
    private long previous;
    private double phase;
    private boolean expanding;

    void reset() {
        previous=0;
        phase=0;
        expanding=false;
    }

    double step(long now,boolean target) {
        // Finish the previous direction up to the actual toggle, even after a long frame.
        if (previous!=0) {
            double elapsed=Math.max(0,now-previous);
            phase=Math.clamp(phase+elapsed/(expanding ? 320_000_000.0 : -240_000_000.0),0,1);
        }
        previous=now;
        expanding=target;
        return phase;
    }

    double phase() { return phase; }

    static double ease(double t) {
        t=Math.clamp(t,0,1);
        return t*t*t*(t*(t*6.0-15.0)+10.0);
    }
}
