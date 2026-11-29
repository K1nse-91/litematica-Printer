package me.K1nse_.litematica.printer.handler;

import fi.dy.masa.litematica.world.SchematicWorldHandler;
import fi.dy.masa.litematica.world.WorldSchematic;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
import it.unimi.dsi.fastutil.objects.ReferenceSet;
import it.unimi.dsi.fastutil.objects.ReferenceSets;
import me.K1nse_.litematica.printer.config.Configs;
import me.K1nse_.litematica.printer.enums.BlockMatchResult;
import me.K1nse_.litematica.printer.printer.PrinterBox;
import me.K1nse_.litematica.printer.utils.ConfigUtils;
import me.K1nse_.litematica.printer.utils.mods.LitematicaUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 投影与选区完成度扫描器：
 * 按区块快照 + 高度裁剪截面 + 多线程并行统计，并对全空气 16x16x16 层段做 O(1) 跳过，
 * 使大范围工作区与大型投影下也能快速完成进度刷新且不阻塞主线程。
 */
public final class PrintProgressTracker {
    public static final PrintProgressTracker INSTANCE = new PrintProgressTracker();

    private static final long SNAPSHOT_BUDGET_NS = 2_000_000L;
    private static final int RESCAN_INTERVAL_TICKS = 20;
    private static final int IDLE_RESCAN_INTERVAL_TICKS = 60;
    private static final int JOIN_SETTLE_TICKS = 40;
    private static final int MAX_PLANNED_CHUNKS = 16384;
    private static final long LARGE_BOX_CHUNK_THRESHOLD = 4096L;
    private static final int WORKER_THREADS = Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() / 2));
    private static final int MAX_INFLIGHT = Math.max(24, WORKER_THREADS * 8);
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final ExecutorService PROGRESS_POOL = Executors.newFixedThreadPool(WORKER_THREADS, r -> {
        Thread t = new Thread(r, "litematica-printer-progress");
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY - 1);
        return t;
    });

    private final Minecraft client = Minecraft.getInstance();
    private final Map<HudStatsManager.Mode, Progress> progressMap = new EnumMap<>(HudStatsManager.Mode.class);
    private final Object counterLock = new Object();
    private final AtomicLong scanGeneration = new AtomicLong();
    private final AtomicInteger inflightJobs = new AtomicInteger();

    private List<ChunkPlan> chunkPlans = List.of();
    private int planIndex;
    private volatile boolean scanning;
    private long nextScanTick = Long.MIN_VALUE;
    private int joinSettleTicksRemaining;

    private volatile boolean trackPrint;
    private volatile boolean trackMine;
    private volatile boolean trackFill;
    private volatile boolean trackFluid;
    private ReferenceSet<Item> fillItemSet = ReferenceSets.emptySet();

    private PrintProgressTracker() {
        for (HudStatsManager.Mode mode : HudStatsManager.Mode.values()) {
            this.progressMap.put(mode, new Progress());
        }
    }

    public double getProgress(HudStatsManager.Mode mode) {
        return this.progressMap.get(mode).get();
    }

    public long getFinished(HudStatsManager.Mode mode) {
        return this.progressMap.get(mode).getFinished();
    }

    public long getTotal(HudStatsManager.Mode mode) {
        return this.progressMap.get(mode).getTotal();
    }

    public boolean isScanning(HudStatsManager.Mode mode) {
        if (!this.scanning) {
            return false;
        }
        return switch (mode) {
            case PRINT -> this.trackPrint;
            case MINE -> this.trackMine;
            case FILL -> this.trackFill;
            case FLUID -> this.trackFluid;
            default -> false;
        };
    }

    public void tick() {
        ClientLevel level = this.client.level;
        if (level == null || this.client.player == null) {
            return;
        }
        // HUD 关闭时不扫描，零开销
        if (!Configs.Core.RENDER_HUD.getBooleanValue()) {
            if (this.scanning) {
                this.scanGeneration.incrementAndGet();
                this.inflightJobs.set(0);
                this.scanning = false;
                this.chunkPlans = List.of();
            }
            return;
        }
        // 刚进服/切换世界先让出 2 秒窗口，避免与区块/着色器初始化争抢主线程和 GC
        if (this.joinSettleTicksRemaining > 0 && !Configs.Core.WORK_SWITCH.getBooleanValue()) {
            this.joinSettleTicksRemaining--;
            return;
        }
        this.joinSettleTicksRemaining = 0;
        WorldSchematic schematic = SchematicWorldHandler.getSchematicWorld();
        if (!this.scanning) {
            if (level.getGameTime() < this.nextScanTick) {
                return;
            }
            this.startScan(level, schematic);
            if (!this.scanning) {
                return;
            }
        }

        long deadline = System.nanoTime() + SNAPSHOT_BUDGET_NS;
        long generation = this.scanGeneration.get();
        while (this.planIndex < this.chunkPlans.size()
                && this.inflightJobs.get() < MAX_INFLIGHT
                && System.nanoTime() < deadline) {
            ChunkPlan plan = this.chunkPlans.get(this.planIndex++);
            boolean hasPrint = !plan.printSlices.isEmpty()
                    && schematic != null
                    && schematic.getChunkSource().hasChunk(plan.cx, plan.cz);
            boolean worldLoaded = level.hasChunk(plan.cx, plan.cz);
            boolean hasSelection = worldLoaded && !plan.selSlices.isEmpty();
            if (!hasPrint && !hasSelection) {
                continue;
            }

            SectionSnapshot schSnap = hasPrint
                    ? copySections(schematic.getChunk(plan.cx, plan.cz), plan.printMinY, plan.printMaxY)
                    : null;
            int cliMinY = hasPrint && hasSelection
                    ? Math.min(plan.printMinY, plan.selMinY)
                    : (hasPrint ? plan.printMinY : plan.selMinY);
            int cliMaxY = hasPrint && hasSelection
                    ? Math.max(plan.printMaxY, plan.selMaxY)
                    : (hasPrint ? plan.printMaxY : plan.selMaxY);
            SectionSnapshot cliSnap = worldLoaded
                    ? copySections(level.getChunk(plan.cx, plan.cz), cliMinY, cliMaxY)
                    : null;

            ReferenceSet<Item> fillSet = this.fillItemSet;
            boolean doPrint = this.trackPrint && hasPrint;
            boolean doMine = this.trackMine && hasSelection;
            boolean doFill = this.trackFill && hasSelection;
            boolean doFluid = this.trackFluid && hasSelection;
            if (!doPrint && !doMine && !doFill && !doFluid) {
                continue;
            }

            this.inflightJobs.incrementAndGet();
            try {
                PROGRESS_POOL.execute(() -> {
                    try {
                        this.processChunkPlan(plan, schSnap, cliSnap, worldLoaded, doPrint, doMine, doFill, doFluid, fillSet, generation);
                    } finally {
                        this.inflightJobs.decrementAndGet();
                    }
                });
            } catch (Throwable t) {
                this.inflightJobs.decrementAndGet();
            }
        }

        if (this.planIndex >= this.chunkPlans.size() && this.inflightJobs.get() == 0) {
            this.finishScan(level);
        }
    }

    public void reset() {
        this.scanGeneration.incrementAndGet();
        this.inflightJobs.set(0);
        this.scanning = false;
        this.chunkPlans = List.of();
        this.planIndex = 0;
        this.nextScanTick = Long.MIN_VALUE;
        this.joinSettleTicksRemaining = JOIN_SETTLE_TICKS;
        synchronized (this.counterLock) {
            for (Progress progress : this.progressMap.values()) {
                progress.resetAll();
            }
        }
    }

    private void startScan(ClientLevel level, @Nullable WorldSchematic schematic) {
        boolean wantPrint = ConfigUtils.isPrintMode() && schematic != null;
        boolean wantMine = ConfigUtils.isMineMode();
        boolean wantFill = ConfigUtils.isFillMode();
        boolean wantFluid = ConfigUtils.isFluidMode();
        if (!wantPrint && !wantMine && !wantFill && !wantFluid) {
            this.scanning = false;
            return;
        }

        List<PrinterBox> printBoxes = wantPrint ? LitematicaUtils.createSchematicPlacementBoxes() : List.of();
        List<PrinterBox> selBoxes = (wantMine || wantFill || wantFluid) ? LitematicaUtils.createSelection1Boxes() : List.of();
        if (printBoxes.isEmpty() && selBoxes.isEmpty()) {
            this.scanning = false;
            synchronized (this.counterLock) {
                for (Progress progress : this.progressMap.values()) {
                    progress.reset();
                    progress.snapshot();
                }
            }
            this.nextScanTick = level.getGameTime() + getRescanIntervalTicks();
            return;
        }

        int worldMinY = level.getMinY();
        int worldMaxY = level.getMaxY() - 1;
        Long2ObjectOpenHashMap<ChunkPlanBuilder> byChunk = new Long2ObjectOpenHashMap<>();
        this.addBoxesToChunkMap(byChunk, printBoxes, true, Integer.MIN_VALUE, Integer.MAX_VALUE, level, schematic);
        this.addBoxesToChunkMap(byChunk, selBoxes, false, worldMinY, worldMaxY, level, schematic);

        if (byChunk.isEmpty()) {
            this.scanning = false;
            synchronized (this.counterLock) {
                for (Progress progress : this.progressMap.values()) {
                    progress.reset();
                    progress.snapshot();
                }
            }
            this.nextScanTick = level.getGameTime() + getRescanIntervalTicks();
            return;
        }

        List<ChunkPlan> plans = new ArrayList<>(byChunk.size());
        for (ChunkPlanBuilder builder : byChunk.values()) {
            plans.add(builder.build());
        }

        Item[] fillArr = Modules.FILL.getFillModeItemList();
        if (fillArr != null && fillArr.length > 0) {
            ReferenceOpenHashSet<Item> set = new ReferenceOpenHashSet<>(fillArr.length);
            for (Item item : fillArr) {
                if (item != null) {
                    set.add(item);
                }
            }
            this.fillItemSet = set.isEmpty() ? ReferenceSets.emptySet() : ReferenceSets.unmodifiable(set);
        } else {
            this.fillItemSet = ReferenceSets.emptySet();
        }

        synchronized (this.counterLock) {
            for (Progress progress : this.progressMap.values()) {
                progress.reset();
            }
        }
        this.trackPrint = wantPrint && !printBoxes.isEmpty();
        this.trackMine = wantMine && !selBoxes.isEmpty();
        this.trackFill = wantFill && !selBoxes.isEmpty();
        this.trackFluid = wantFluid && !selBoxes.isEmpty();
        this.chunkPlans = plans;
        this.planIndex = 0;
        this.scanGeneration.incrementAndGet();
        this.inflightJobs.set(0);
        this.scanning = true;
    }

    private static int getRescanIntervalTicks() {
        return Configs.Core.WORK_SWITCH.getBooleanValue() ? RESCAN_INTERVAL_TICKS : IDLE_RESCAN_INTERVAL_TICKS;
    }

    private void addBoxesToChunkMap(
            Long2ObjectOpenHashMap<ChunkPlanBuilder> byChunk,
            List<PrinterBox> boxes,
            boolean isPrint,
            int clampMinY,
            int clampMaxY,
            ClientLevel level,
            @Nullable WorldSchematic schematic
    ) {
        if (boxes.isEmpty() || (isPrint && schematic == null)) {
            return;
        }
        int playerCx = this.client.player != null ? this.client.player.getBlockX() >> 4 : 0;
        int playerCz = this.client.player != null ? this.client.player.getBlockZ() >> 4 : 0;
        int viewRadius = Math.max(8, this.client.options.getEffectiveRenderDistance() + 2);

        for (int i = 0; i < boxes.size(); i++) {
            PrinterBox box = boxes.get(i);
            if (box == null) {
                continue;
            }
            int minY = Math.max(clampMinY, box.minY);
            int maxY = Math.min(clampMaxY, box.maxY);
            if (minY > maxY) {
                continue;
            }
            int minCx = box.minX >> 4;
            int maxCx = box.maxX >> 4;
            int minCz = box.minZ >> 4;
            int maxCz = box.maxZ >> 4;
            if (!isPrint) {
                // 仅遍历玩家当前视距内且实际已加载的客户端区块，避免跨大选区时分配海量未加载 ChunkPlan 导致卡顿或 OOM
                minCx = Math.max(minCx, playerCx - viewRadius);
                maxCx = Math.min(maxCx, playerCx + viewRadius);
                minCz = Math.max(minCz, playerCz - viewRadius);
                maxCz = Math.min(maxCz, playerCz + viewRadius);
                if (minCx > maxCx || minCz > maxCz) {
                    continue;
                }
                for (int cx = minCx; cx <= maxCx; cx++) {
                    for (int cz = minCz; cz <= maxCz; cz++) {
                        if (!level.hasChunk(cx, cz)) {
                            continue;
                        }
                        if (!appendChunkSlice(byChunk, box, minY, maxY, cx, cz, false)) {
                            return;
                        }
                    }
                }
            } else {
                long spanChunks = (long) (maxCx - minCx + 1) * (long) (maxCz - minCz + 1);
                if (spanChunks > LARGE_BOX_CHUNK_THRESHOLD) {
                    var loaded = schematic.getChunkSource().getLoadedNonEmptyChunkPosSet();
                    for (int j = 0; j < loaded.size(); j++) {
                        ChunkPos cp = loaded.get(j);
                        //#if MC >= 260100
                        int cx = cp.x();
                        int cz = cp.z();
                        //#else
                        //$$ int cx = cp.x;
                        //$$ int cz = cp.z;
                        //#endif
                        if (cx < minCx || cx > maxCx || cz < minCz || cz > maxCz) {
                            continue;
                        }
                        if (!appendChunkSlice(byChunk, box, minY, maxY, cx, cz, true)) {
                            return;
                        }
                    }
                } else {
                    for (int cx = minCx; cx <= maxCx; cx++) {
                        for (int cz = minCz; cz <= maxCz; cz++) {
                            if (!schematic.getChunkSource().hasChunk(cx, cz)) {
                                continue;
                            }
                            if (!appendChunkSlice(byChunk, box, minY, maxY, cx, cz, true)) {
                                return;
                            }
                        }
                    }
                }
            }
        }
    }

    private static boolean appendChunkSlice(
            Long2ObjectOpenHashMap<ChunkPlanBuilder> byChunk,
            PrinterBox box,
            int minY,
            int maxY,
            int cx,
            int cz,
            boolean isPrint
    ) {
        long key = chunkKey(cx, cz);
        ChunkPlanBuilder builder = byChunk.get(key);
        if (builder == null) {
            if (byChunk.size() >= MAX_PLANNED_CHUNKS) {
                return false;
            }
            builder = new ChunkPlanBuilder(cx, cz);
            byChunk.put(key, builder);
        }
        int chunkMinX = Math.max(box.minX, cx << 4);
        int chunkMaxX = Math.min(box.maxX, (cx << 4) + 15);
        int chunkMinZ = Math.max(box.minZ, cz << 4);
        int chunkMaxZ = Math.min(box.maxZ, (cz << 4) + 15);
        int[] slice = new int[]{chunkMinX, minY, chunkMinZ, chunkMaxX, maxY, chunkMaxZ};
        if (isPrint) {
            builder.addPrint(slice);
        } else {
            builder.addSelection(slice);
        }
        return true;
    }

    private void processChunkPlan(
            ChunkPlan plan,
            @Nullable SectionSnapshot schSnap,
            @Nullable SectionSnapshot cliSnap,
            boolean worldLoaded,
            boolean doPrint,
            boolean doMine,
            boolean doFill,
            boolean doFluid,
            ReferenceSet<Item> fillItems,
            long generation
    ) {
        if (this.scanGeneration.get() != generation) {
            return;
        }
        long printTotal = 0L;
        long printFinished = 0L;
        long mineTotal = 0L;
        long mineFinished = 0L;
        long fillTotal = 0L;
        long fillFinished = 0L;
        long fluidTotal = 0L;
        long fluidFinished = 0L;

        if (doPrint && schSnap != null) {
            boolean needDedup = plan.printSlices.size() > 1;
            IntOpenHashSet seen = needDedup ? new IntOpenHashSet() : null;
            for (int sIdx = 0; sIdx < plan.printSlices.size(); sIdx++) {
                int[] box = plan.printSlices.get(sIdx);
                int y = box[1];
                while (y <= box[4]) {
                    if (this.scanGeneration.get() != generation) {
                        return;
                    }
                    int bandEnd = Math.min(box[4], y | 15);
                    LevelChunkSection schSec = schSnap.sectionAt(y);
                    if (schSec != null && !schSec.hasOnlyAir()) {
                        LevelChunkSection cliSec = cliSnap == null ? null : cliSnap.sectionAt(y);
                        boolean cliAllAir = !worldLoaded || cliSec == null || cliSec.hasOnlyAir();
                        for (int yy = y; yy <= bandEnd; yy++) {
                            int ly = yy & 15;
                            for (int z = box[2]; z <= box[5]; z++) {
                                int lz = z & 15;
                                for (int x = box[0]; x <= box[3]; x++) {
                                    int lx = x & 15;
                                    if (seen != null && !seen.add(packLocal(lx, yy, lz))) {
                                        continue;
                                    }
                                    BlockState required = schSec.getBlockState(lx, ly, lz);
                                    if (required.isAir()) {
                                        continue;
                                    }
                                    printTotal++;
                                    if (!cliAllAir) {
                                        BlockState current = cliSec.getBlockState(lx, ly, lz);
                                        if (BlockMatchResult.compare(required, current) == BlockMatchResult.CORRECT) {
                                            printFinished++;
                                        }
                                    }
                                }
                            }
                        }
                    }
                    y = bandEnd + 1;
                }
            }
        }

        if ((doMine || doFill || doFluid) && worldLoaded) {
            boolean needDedup = plan.selSlices.size() > 1;
            IntOpenHashSet seen = needDedup ? new IntOpenHashSet() : null;
            boolean hasFillItems = doFill && !fillItems.isEmpty();
            for (int sIdx = 0; sIdx < plan.selSlices.size(); sIdx++) {
                int[] box = plan.selSlices.get(sIdx);
                int y = box[1];
                int areaXZ = (box[3] - box[0] + 1) * (box[5] - box[2] + 1);
                while (y <= box[4]) {
                    if (this.scanGeneration.get() != generation) {
                        return;
                    }
                    int bandEnd = Math.min(box[4], y | 15);
                    LevelChunkSection cliSec = cliSnap == null ? null : cliSnap.sectionAt(y);
                    if ((cliSec == null || cliSec.hasOnlyAir()) && !needDedup) {
                        int cells = (bandEnd - y + 1) * areaXZ;
                        if (doMine) {
                            mineTotal += cells;
                            mineFinished += cells;
                        }
                        if (doFill) {
                            fillTotal += cells;
                        }
                        if (doFluid) {
                            fluidTotal += cells;
                            fluidFinished += cells;
                        }
                    } else {
                        boolean secAir = cliSec == null || cliSec.hasOnlyAir();
                        for (int yy = y; yy <= bandEnd; yy++) {
                            int ly = yy & 15;
                            for (int z = box[2]; z <= box[5]; z++) {
                                int lz = z & 15;
                                for (int x = box[0]; x <= box[3]; x++) {
                                    int lx = x & 15;
                                    if (seen != null && !seen.add(packLocal(lx, yy, lz))) {
                                        continue;
                                    }
                                    BlockState current = secAir ? AIR : cliSec.getBlockState(lx, ly, lz);
                                    if (doMine) {
                                        mineTotal++;
                                        if (current.isAir()) {
                                            mineFinished++;
                                        }
                                    }
                                    if (doFill) {
                                        fillTotal++;
                                        if (hasFillItems && fillItems.contains(current.getBlock().asItem())) {
                                            fillFinished++;
                                        }
                                    }
                                    if (doFluid) {
                                        fluidTotal++;
                                        if (!(current.getBlock() instanceof LiquidBlock)) {
                                            fluidFinished++;
                                        }
                                    }
                                }
                            }
                        }
                    }
                    y = bandEnd + 1;
                }
            }
        }

        if (this.scanGeneration.get() != generation) {
            return;
        }
        synchronized (this.counterLock) {
            if (this.scanGeneration.get() != generation) {
                return;
            }
            if (doPrint) {
                this.progressMap.get(HudStatsManager.Mode.PRINT).addBatch(printTotal, printFinished);
            }
            if (doMine) {
                this.progressMap.get(HudStatsManager.Mode.MINE).addBatch(mineTotal, mineFinished);
            }
            if (doFill) {
                this.progressMap.get(HudStatsManager.Mode.FILL).addBatch(fillTotal, fillFinished);
            }
            if (doFluid) {
                this.progressMap.get(HudStatsManager.Mode.FLUID).addBatch(fluidTotal, fluidFinished);
            }
        }
    }

    private void finishScan(ClientLevel level) {
        this.scanning = false;
        this.chunkPlans = List.of();
        synchronized (this.counterLock) {
            for (Progress progress : this.progressMap.values()) {
                progress.snapshot();
            }
        }
        this.nextScanTick = level.getGameTime() + getRescanIntervalTicks();
    }

    private static SectionSnapshot copySections(ChunkAccess chunk, int minBoxY, int maxBoxY) {
        LevelChunkSection[] src = chunk.getSections();
        LevelChunkSection[] out = new LevelChunkSection[src.length];
        int minY = chunk.getMinY();
        int startIdx = Math.max(0, (minBoxY - minY) >> 4);
        int endIdx = Math.min(src.length - 1, (maxBoxY - minY) >> 4);
        for (int i = startIdx; i <= endIdx; i++) {
            LevelChunkSection section = src[i];
            out[i] = section != null && !section.hasOnlyAir() ? section.copy() : null;
        }
        return new SectionSnapshot(out, minY);
    }

    private static long chunkKey(int cx, int cz) {
        return (long) cz << 32 | (cx & 0xFFFFFFFFL);
    }

    private static int packLocal(int lx, int y, int lz) {
        return ((y + 2048) & 8191) << 8 | (lz << 4) | lx;
    }

    private record SectionSnapshot(@Nullable LevelChunkSection[] sections, int minY) {
        @Nullable
        LevelChunkSection sectionAt(int y) {
            int idx = (y - this.minY) >> 4;
            return idx >= 0 && idx < this.sections.length ? this.sections[idx] : null;
        }
    }

    private record ChunkPlan(
            int cx,
            int cz,
            List<int[]> printSlices,
            int printMinY,
            int printMaxY,
            List<int[]> selSlices,
            int selMinY,
            int selMaxY
    ) {
    }

    private static final class ChunkPlanBuilder {
        final int cx;
        final int cz;
        List<int[]> printSlices = List.of();
        int printMinY = Integer.MAX_VALUE;
        int printMaxY = Integer.MIN_VALUE;
        List<int[]> selSlices = List.of();
        int selMinY = Integer.MAX_VALUE;
        int selMaxY = Integer.MIN_VALUE;

        ChunkPlanBuilder(int cx, int cz) {
            this.cx = cx;
            this.cz = cz;
        }

        void addPrint(int[] slice) {
            if (this.printSlices.isEmpty()) {
                this.printSlices = new ArrayList<>(2);
            }
            this.printSlices.add(slice);
            this.printMinY = Math.min(this.printMinY, slice[1]);
            this.printMaxY = Math.max(this.printMaxY, slice[4]);
        }

        void addSelection(int[] slice) {
            if (this.selSlices.isEmpty()) {
                this.selSlices = new ArrayList<>(2);
            }
            this.selSlices.add(slice);
            this.selMinY = Math.min(this.selMinY, slice[1]);
            this.selMaxY = Math.max(this.selMaxY, slice[4]);
        }

        ChunkPlan build() {
            return new ChunkPlan(
                    this.cx,
                    this.cz,
                    this.printSlices,
                    this.printMinY,
                    this.printMaxY,
                    this.selSlices,
                    this.selMinY,
                    this.selMaxY
            );
        }
    }

    /** 进度计数器：扫描中的临时值（scan*）与显示快照（display*）分离。 */
    private static final class Progress {
        private long scanTotal;
        private long scanFinished;
        private volatile long displayTotal;
        private volatile long displayFinished;
        private volatile double displayProgress;

        private void reset() {
            this.scanTotal = 0L;
            this.scanFinished = 0L;
        }

        private void resetAll() {
            this.scanTotal = 0L;
            this.scanFinished = 0L;
            this.displayTotal = 0L;
            this.displayFinished = 0L;
            this.displayProgress = 0.0D;
        }

        private void addBatch(long total, long finished) {
            this.scanTotal += total;
            this.scanFinished += finished;
        }

        private void snapshot() {
            this.displayTotal = this.scanTotal;
            this.displayFinished = this.scanFinished;
            this.displayProgress = this.scanTotal > 0L
                    ? (double) this.scanFinished / (double) this.scanTotal
                    : 0.0D;
        }

        private double get() {
            return this.displayProgress;
        }

        private long getFinished() {
            return this.displayFinished;
        }

        private long getTotal() {
            return this.displayTotal;
        }
    }
}
