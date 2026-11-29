package me.K1nse_.litematica.printer.handler.handlers.print;

import fi.dy.masa.litematica.world.WorldSchematic;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import me.K1nse_.litematica.printer.handler.scan.ScanCache;
import me.K1nse_.litematica.printer.handler.scan.ScanIntent;
import me.K1nse_.litematica.printer.printer.PrinterBox;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Item;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;

public final class SortedSchematicTargetQueue {
    private final Deque<BlockPos> queue = new ArrayDeque<>();
    private List<PrinterBox> boxes = List.of();
    private boolean hasMoreSource;

    public void clear() {
        this.queue.clear();
        this.boxes = List.of();
        this.hasMoreSource = false;
    }

    public Iterable<BlockPos> iterable(List<PrinterBox> sourceBoxes, ClientLevel level, WorldSchematic schematic, LocalPlayer player, int scanGuardLimit) {
        if (!this.boxes.equals(sourceBoxes)) {
            this.queue.clear();
        }
        this.boxes = List.copyOf(sourceBoxes);
        this.fill(sourceBoxes, level, schematic, player, scanGuardLimit);
        return this::iterator;
    }

    private void fill(List<PrinterBox> sourceBoxes, ClientLevel level, WorldSchematic schematic, LocalPlayer player, int scanGuardLimit) {
        int collectLimit = scanGuardLimit > 0 ? scanGuardLimit : Integer.MAX_VALUE;
        boolean previousHasMoreSource = this.hasMoreSource;
        List<BlockPos> positions = new ArrayList<>();
        LongSet queuedKeys = new LongOpenHashSet();
        while (!this.queue.isEmpty()) {
            BlockPos queued = this.queue.removeFirst();
            if (!containsAny(sourceBoxes, queued)) {
                continue;
            }
            positions.add(queued);
            queuedKeys.add(ScanCache.key(queued));
        }
        this.hasMoreSource = positions.size() >= collectLimit && previousHasMoreSource;
        if (positions.size() < collectLimit) {
            Iterable<BlockPos> candidates = ScanCache.INSTANCE.iterable(
                    "print_sorted",
                    sourceBoxes,
                    level,
                    schematic,
                    player,
                    scanGuardLimit,
                    ScanIntent.PRINT,
                    pos -> true
            );
            for (BlockPos candidate : candidates) {
                if (candidate == null) {
                    this.hasMoreSource = true;
                    break;
                }
                if (positions.size() >= collectLimit) {
                    this.hasMoreSource = true;
                    break;
                }
                if (queuedKeys.add(ScanCache.key(candidate))) {
                    positions.add(candidate);
                }
            }
        }
        int count = positions.size();
        if (count > 1) {
            Item heldItem = player.getMainHandItem().getItem();
            Vec3 eye = player.getEyePosition();
            Vec3 view = player.getLookAngle().normalize();
            double eyeX = eye.x;
            double eyeY = eye.y;
            double eyeZ = eye.z;
            double viewX = view.x;
            double viewY = view.y;
            double viewZ = view.z;

            List<ScoredTarget> scored = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                BlockPos pos = positions.get(i);
                boolean notHeld = schematic.getBlockState(pos).getBlock().asItem() != heldItem;
                double dx = (pos.getX() + 0.5D) - eyeX;
                double dy = (pos.getY() + 0.5D) - eyeY;
                double dz = (pos.getZ() + 0.5D) - eyeZ;
                double distSqr = dx * dx + dy * dy + dz * dz;
                double viewScore = distSqr < 1.0E-6D
                        ? 0.0D
                        : -((dx * viewX + dy * viewY + dz * viewZ) / Math.sqrt(distSqr));
                scored.add(new ScoredTarget(pos, notHeld, distSqr, viewScore));
            }
            scored.sort(SCORED_TARGET_COMPARATOR);
            for (int i = 0; i < count; i++) {
                this.queue.add(scored.get(i).pos);
            }
        } else {
            this.queue.addAll(positions);
        }
    }

    private static final Comparator<ScoredTarget> SCORED_TARGET_COMPARATOR = (a, b) -> {
        int cmp = Boolean.compare(a.notHeld, b.notHeld);
        if (cmp != 0) {
            return cmp;
        }
        cmp = Double.compare(a.distSqr, b.distSqr);
        if (cmp != 0) {
            return cmp;
        }
        return Double.compare(a.viewScore, b.viewScore);
    };

    private record ScoredTarget(BlockPos pos, boolean notHeld, double distSqr, double viewScore) {
    }

    private static boolean containsAny(List<PrinterBox> boxes, BlockPos pos) {
        for (PrinterBox box : boxes) {
            if (box.contains(pos)) {
                return true;
            }
        }
        return false;
    }

    private Iterator<BlockPos> iterator() {
        return new Iterator<>() {
            private boolean returnedSentinel;

            @Override
            public boolean hasNext() {
                return !queue.isEmpty() || hasMoreSource && !this.returnedSentinel;
            }

            @Override
            public BlockPos next() {
                if (!queue.isEmpty()) {
                    return queue.removeFirst();
                }
                this.returnedSentinel = true;
                return null;
            }
        };
    }
}
