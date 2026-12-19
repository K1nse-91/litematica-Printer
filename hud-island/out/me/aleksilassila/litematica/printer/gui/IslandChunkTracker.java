package me.aleksilassila.litematica.printer.gui;

import java.util.*;

/** Client-thread only. A scanned column is replaced atomically. Unloading
 * does not undo progress and a new column is never treated as a burst of work. */
final class IslandChunkTracker {
    interface Probe {
        boolean loaded(int cx, int cz);
        // 0 = not printable, 1 = pending, 2 = complete
        int sample(int x, int y, int z);
    }
    record Region(Object identity, int x0, int y0, int z0, int x1, int y1, int z1) {
        boolean intersects(Column c) {
            return c.x >= (x0 >> 4) && c.x <= (x1 >> 4) && c.z >= (z0 >> 4) && c.z <= (z1 >> 4);
        }
        boolean contains(int x,int y,int z) {
            return x>=x0 && x<=x1 && y>=y0 && y<=y1 && z>=z0 && z<=z1;
        }
    }
    private record Column(int x, int z) {}
    private record Count(long done, long total, long tick) {}
    private final List<Region> regions;
    private final Map<Column,Count> known = new HashMap<>();
    private final Set<Column> queued = new HashSet<>();
    private final ArrayDeque<Column> fresh = new ArrayDeque<>(), refresh = new ArrayDeque<>();
    private Column center;
    private Scan scan;
    private int dx, dz, vx=1, vz, turn, chunks;
    private long done, total;

    IslandChunkTracker(List<Region> regions) { this.regions = regions; }
    long done() { return done; }
    long total() { return total; }
    int chunks() { return chunks; }

    private void offer(Column c, Probe probe, long tick) {
        if (queued.contains(c)) return;
        Count old = known.get(c);
        if (old != null && tick-old.tick < 5) return;
        if (old == null) {
            boolean touches=false;
            for (Region box:regions) if (box.intersects(c)) { touches=true; break; }
            if (!touches) return;
        }
        if (!probe.loaded(c.x,c.z)) return;
        queued.add(c);
        (old==null ? fresh : refresh).addLast(c);
    }

    // Spiral around the current player in bounded batches, independent of the
    // size of the schematic. Never request chunks or iterate unloaded volumes.
    private void discover(Probe probe, long tick, int cx, int cz, int radius) {
        if (center==null || center.x!=cx || center.z!=cz) {
            center=new Column(cx,cz);
            dx=dz=vz=0;
            vx=1;
            for (int x=-1;x<=1;x++) for(int z=-1;z<=1;z++)
                if (x!=0 || z!=0) offer(new Column(cx+x,cz+z),probe,tick);
        }
        int limit=Math.min(160,(2*radius+1)*(2*radius+1));
        for(int i=0;i<limit;i++) {
            if (Math.max(Math.abs(dx),Math.abs(dz))>radius) {
                dx=dz=vz=0;
                vx=1;
            }
            offer(new Column(cx+dx,cz+dz),probe,tick);
            dx+=vx;
            dz+=vz;
            if (dx==dz || (dx<0 && dx == -dz) || (dx>0 && dx == 1-dz && vz==0)) {
                int tmp=vx;
                vx=-vz;
                vz=tmp;
            }
        }
    }

    void tick(Probe probe, long tick, int cx, int cz, int radius) {
        long deadline=System.nanoTime()+500_000L;
        discover(probe,tick,cx,cz,radius);
        if (scan!=null && !probe.loaded(scan.c.x,scan.c.z)) {
            queued.remove(scan.c);
            scan=null;
        }
        for (int i=0;i<8192;i++) {
            if (i!=0 && (i&127)==0 && System.nanoTime()>=deadline) return;
            if (scan==null) {
                // Keep local changes responsive even during a long first sweep.
                if (turn++%4==0) {
                    Count near=known.get(center);
                    if ((near==null || tick-near.tick>=5) && probe.loaded(cx,cz)) {
                        offer(center,probe,tick);
                        if (queued.contains(center)) {
                            (near==null?fresh:refresh).remove(center);
                            scan=new Scan(center);
                        }
                    }
                }
                if (scan==null) {
                    Column c = (!fresh.isEmpty() && (refresh.isEmpty() || turn%4!=3))
                            ? fresh.pollFirst() : refresh.pollFirst();
                    if (c==null) return;
                    if (!probe.loaded(c.x,c.z)) {
                        queued.remove(c);
                        continue;
                    }
                    scan=new Scan(c);
                }
            }
            if (!scan.step(probe)) continue;
            Count next=new Count(scan.done,scan.total,tick);
            Count prev=known.put(scan.c,next);
            if (prev!=null) {
                done-=prev.done;
                total-=prev.total;
                if (prev.total>0) chunks--;
            }
            done+=next.done;
            total+=next.total;
            if (next.total>0) chunks++;
            queued.remove(scan.c);
            scan=null;
        }
    }

    private final class Scan {
        final Column c;
        int region=-1,x,y,z,x0,x1,z0,z1;
        long done,total;
        Region box;
        Scan(Column c) { this.c=c; }
        boolean step(Probe probe) {
            if (box==null) {
                if (++region>=regions.size()) return true;
                Region r=regions.get(region);
                if (!r.intersects(c)) return false;
                box=r;
                x=x0=Math.max(c.x*16,r.x0);
                x1=Math.min(c.x*16+15,r.x1);
                y=r.y0;
                z=z0=Math.max(c.z*16,r.z0);
                z1=Math.min(c.z*16+15,r.z1);
            }
            boolean duplicate=false;
            for(int j=0;j<region;j++) if (regions.get(j).contains(x,y,z)) { duplicate=true; break; }
            if (!duplicate) {
                int state=probe.sample(x,y,z);
                if (state>0) total++;
                if (state==2) done++;
            }
            if (++x>x1) {
                x=x0;
                if (++z>z1) {
                    z=z0;
                    if (++y>box.y1) box=null;
                }
            }
            return false;
        }
    }
}
