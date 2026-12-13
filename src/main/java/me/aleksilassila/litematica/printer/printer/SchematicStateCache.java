package me.aleksilassila.litematica.printer.printer;

import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.schematic.LitematicaSchematic;
import fi.dy.masa.litematica.schematic.container.LitematicaBlockStateContainer;
import fi.dy.masa.litematica.schematic.placement.SchematicPlacement;
import fi.dy.masa.litematica.schematic.placement.SchematicPlacementManager;
import fi.dy.masa.litematica.schematic.placement.SubRegionPlacement;
import fi.dy.masa.litematica.util.SchematicUtils;
import fi.dy.masa.litematica.selection.Box;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import me.aleksilassila.litematica.printer.enums.BlockMatchResult;
import me.aleksilassila.litematica.printer.printer.verifier.VerifierActiveUpdate;
import me.aleksilassila.litematica.printer.utils.BlockStateUtils;
import me.aleksilassila.litematica.printer.utils.ConfigUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 原理图状态与格位判定缓存（扫描性能优化核心）。
 *
 * <p>解决两类每格重复开销：
 * <ol>
 *   <li><b>原理图状态点查</b>：旧实现 {@code LitematicaUtils.getSchematicBlockState} 每次调用都
 *       遍历所有 placement × 所有 subregion 盒并重算镜像/旋转变换。本类将 subregion 盒索引
 *       与变换参数预计算缓存，并按位置缓存点查结果。</li>
 *   <li><b>格位判定</b>：缓存 {@link BlockMatchResult} 结论，"已正确"的格位在迭代时被直接跳过。
 *       结论由三重信号作废，保证不漏扫：
 *       <ul>
 *         <li>现实世界方块变化（{@code ClientLevel.setBlock} mixin 通知，覆盖服务端回包、
 *             本地放置预测、流体/活塞等一切客户端世界写入）；</li>
 *         <li>原理图变化（placement 增删/旋转/镜像/启停/移动原点/子区域原点等指纹变化）；
 *             </li>
 *         <li>保底 TTL（40 tick ≈ 2 秒，兜住指纹未覆盖的罕见变化）。</li>
 *       </ul>
 *   </li>
 * </ol>
 *
 * <p>线程模型：全部方法仅客户端主线程调用（setBlock mixin 亦在主线程触发）。
 */
public final class SchematicStateCache {
    public static final SchematicStateCache INSTANCE = new SchematicStateCache();

    /** 缓存条目保底重验间隔（tick）。仅在所有失效信号都未覆盖的罕见场景下产生最多 2 秒的滞后 */
    private static final int TTL_TICKS = 40;

    /**
     * 强制刷新间隔（tick，3 秒）。
     * <p>指纹只看"位置与变换"（放置/子区域的旋转、镜像、原点、开关、容器身份），
     * 子区域尺寸调整、外部工具原地改写等变化看不到。这条按期重建区域索引兜住这类盲区。
     * <p>只重建索引，<b>不清方块状态缓存</b>：旧结论继续可用，各条按自身 TTL 逐条回源，
     * 避免一次性清空导致整表集中回源（刷新拖很久，还会和下一轮叠加）。
     */
    private static final int FORCE_REFRESH_TICKS = 60;

    private static final class Entry {
        @Nullable BlockState schematicState;
        long stateTick = Long.MIN_VALUE;
        @Nullable BlockMatchResult verdict;
        long verdictTick = Long.MIN_VALUE;
        /** 目标含水、当前却是同种干方块：不能算"无需处理"，要留给补水流程 */
        boolean dryWaterlogged;
    }

    /** 现实世界坐标 -> 缓存条目 */
    private final Long2ObjectOpenHashMap<Entry> entries = new Long2ObjectOpenHashMap<>();

    /** 当前绑定的维度（换维度即整体失效） */
    @Nullable
    private ClientLevel boundLevel;

    /** 上次强制全量刷新的游戏刻（换维度重置） */
    private long lastForceRefreshTick = Long.MIN_VALUE;

    /** 原理图指纹：per-tick 记忆化，变化即整体失效 */
    private long stampTick = Long.MIN_VALUE;
    private int stamp = Integer.MIN_VALUE;

    /**
     * 原理图内容被原地改写（编辑模式）标记：由 {@code LitematicaBlockStateContainer#set} 注入置位，
     * 在 {@link #ensureFresh()} 中每游戏刻至多消费一次。
     * <p>编辑模式改方块是原地改写同一个容器对象，指纹（放置/原点/容器身份）看不到变化，
     * 只能靠此标记作废判定缓存。
     */
    private volatile boolean contentDirty;

    /** 修订号：任何实际失效都递增，供空闲退避立即恢复逐 tick 扫描 */
    private long revision = 0L;

    /** subregion 盒索引（预计算盒与放置变换），stamp 变化时重建 */
    private final ArrayList<RegionEntry> regionIndex = new ArrayList<>();
    private boolean regionIndexDirty = true;

    /** 过期清扫间隔（tick）：周期性移除长期未访问的条目，限制稳态表规模 */
    private static final int SWEEP_INTERVAL_TICKS = 100;
    /** 条目保留窗口（tick）：状态与判定均超过该时长未被访问即移除 */
    private static final long ENTRY_RETAIN_TICKS = 200;
    /**
     * "仍需工作"判定的保留窗口（tick）：这类条目承载的是"这个格位还要打印"这件事本身，
     * 不是可随时重算的缓存，不能按普通窗口（10 秒）当垃圾清掉。
     * <p>否则玩家跑远去拿材料的这段时间里它会掉出"同种方块优先"的待办清单，
     * 之后只能靠整盒遍历把它捞回来（而整盒遍历又常被定向扫描挤掉），
     * 表现为"那个位置长时间不打印，同类型其他位置却立即打印"。
     * <p>有界保活：窗口仍然有限，条目一旦被放好（判定转 CORRECT）就回到普通窗口正常回收。
     */
    private static final long PENDING_RETAIN_TICKS = 2400;
    private long lastSweepTick = Long.MIN_VALUE;

    /** 待办清单记忆化 TTL（tick）：主循环内多个候选格的重复调用为 O(1) 命中 */
    private static final int PENDING_LIST_TTL_TICKS = 10;

    /** 物品 -> 待办清单记忆化（物品为注册表单例，identity 语义；revision 变化即失效） */
    private final HashMap<Item, PendingList> pendingLists = new HashMap<>();

    private static final class PendingList {
        final ArrayList<BlockPos> list;
        final long builtTick;
        final long builtRevision;

        PendingList(ArrayList<BlockPos> list, long builtTick, long builtRevision) {
            this.list = list;
            this.builtTick = builtTick;
            this.builtRevision = builtRevision;
        }
    }

    private SchematicStateCache() {
    }

    /** 修订号：任何实际失效（世界方块变化命中缓存 / 原理图指纹变化 / 换维度）都递增 */
    public long getRevision() {
        return revision;
    }

    /**
     * 原理图内容变化回调（由 {@code LitematicaBlockStateContainer#set} 注入调用）。
     * 编辑模式原地改写方块、从文件重新加载原理图都会走到容器写入，此处只置标志位：
     * 该回调可能在一次批量替换中被高频调用，实际清理统一放到 {@link #ensureFresh()} 每刻至多一次。
     * <p>可在任意线程调用（原理图读盘/预览加载在工作线程），故仅做 volatile 置位。
     */
    public void onSchematicContentChanged() {
        this.contentDirty = true;
    }

    /**
     * 现实世界方块变化回调（由 ClientLevel.setBlock mixin 调用）。
     * 仅作废该位置的判定结论；原理图状态缓存不受现实世界变化影响，保留。
     */
    public void onWorldBlockChanged(BlockPos pos) {
        Entry e = entries.get(pos.asLong());
        if (e != null && e.verdict != null) {
            e.verdict = null;
            e.verdictTick = Long.MIN_VALUE;
            revision++;
        }
    }

    /**
     * 查询位置对应的原理图方块状态（带缓存）。
     * 返回 null 表示该位置不属于任何启用的 subregion（与旧实现语义一致）。
     */
    @Nullable
    public BlockState getSchematicState(BlockPos pos) {
        long now = ensureFresh();
        long key = pos.asLong();
        Entry e = entries.get(key);
        if (e != null && now - e.stateTick < TTL_TICKS) {
            return e.schematicState;
        }
        BlockState state = querySchematicState(pos);
        if (e == null) {
            e = new Entry();
            entries.put(key, e);
        }
        e.schematicState = state;
        e.stateTick = now;
        return state;
    }

    /**
     * 该位置是否已有"CORRECT"判定且未被作废（无需任何打印工作）。
     * 调用方在迭代循环中据此直接跳过整条昂贵链路。
     *
     * <p>判定只在目标区块已加载时计算并缓存：区块未加载时不落缓存，
     * 保持与旧实现逐 tick 重算完全一致的行为。
     */
    public boolean isVerifiedNoWork(BlockPos pos, ClientLevel level) {
        long now = ensureFresh();
        if (level != boundLevel) {
            return false;
        }
        long key = pos.asLong();
        Entry e = entries.get(key);
        if (e != null && e.verdict == BlockMatchResult.CORRECT && now - e.verdictTick < TTL_TICKS) {
            // 干含水方块比较时被忽略成 CORRECT，但实际还要补水，不能据此跳过
            return !e.dryWaterlogged;
        }
        // 区块未加载：世界状态不可信（读到空气），不缓存判定，交由原流程逐 tick 处理。
        // 注意不能用 ClientLevel.hasChunk——它在客户端恒返回 true，见 BlockStateUtils.isColumnLoaded
        if (!BlockStateUtils.isColumnLoaded(level, pos.getX() >> 4, pos.getZ() >> 4)) {
            return false;
        }
        BlockState required = getSchematicState(pos);
        if (required == null) {
            // 非原理图方块：不缓存（与旧行为一致，由外层范围检查处理）
            return false;
        }
        BlockState current = level.getBlockState(pos);
        BlockMatchResult verdict = BlockMatchResult.compare(required, current);
        if (e == null) {
            e = new Entry();
            entries.put(key, e);
        }
        e.dryWaterlogged = verdict == BlockMatchResult.CORRECT
                && required.hasProperty(BlockStateProperties.WATERLOGGED)
                && required.getValue(BlockStateProperties.WATERLOGGED)
                && required.getBlock() == current.getBlock()
                && current.hasProperty(BlockStateProperties.WATERLOGGED)
                && !current.getValue(BlockStateProperties.WATERLOGGED);
        e.verdict = verdict;
        e.verdictTick = now;
        // 主动回填：扫描器路过即对账，把与优化版验证器记录不一致的差异提交进复查管线
        //（区域内才生效、仅漂移处产生提交；开销为一次区域索引盒测试 + 验证器哈希读）
        RegionEntry owner = findRegionEntry(pos);
        if (owner != null) {
            VerifierActiveUpdate.onScannerVerdict(owner.placement, pos, required, current);
        }
        return verdict == BlockMatchResult.CORRECT && !e.dryWaterlogged;
    }

    /**
     * 收集缓存中"需要工作且目标物品为 item"的格位（供"优先同种方块"快速路径）。
     * 结果按物品记忆化（短 TTL + 修订号失效）：主循环内多个候选格的重复调用为 O(1) 命中；
     * 记忆化过期或任何失效信号（revision 变化）后重建，重建成本受过期清扫限制的表规模约束。
     * 仅返回已判定过的格位；调用方必须保留原有的全盒权威扫描作为兜底，避免漏判。
     * 返回的列表为缓存共享实例，调用方不得修改。
     */
    public List<BlockPos> getPendingPositions(Item item) {
        long now = ensureFresh();
        PendingList pl = pendingLists.get(item);
        if (pl != null && pl.builtRevision == revision && now - pl.builtTick < PENDING_LIST_TTL_TICKS) {
            return pl.list;
        }
        ArrayList<BlockPos> out = new ArrayList<>();
        for (Long2ObjectMap.Entry<Entry> le : entries.long2ObjectEntrySet()) {
            Entry e = le.getValue();
            if (e.verdict == null || e.verdict == BlockMatchResult.CORRECT) continue;
            if (e.schematicState == null || e.schematicState.getBlock().asItem() != item) continue;
            out.add(BlockPos.of(le.getLongKey()));
        }
        pendingLists.put(item, new PendingList(out, now, revision));
        return out;
    }

    // ==================== 内部实现 ====================

    /** per-tick 记忆化的指纹检查 + 维度绑定检查 + 周期清扫，返回当前游戏刻 */
    private long ensureFresh() {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel lvl = mc == null ? null : mc.level;
        long now = lvl == null ? 0L : lvl.getGameTime();
        if (lvl != boundLevel) {
            boundLevel = lvl;
            lastForceRefreshTick = Long.MIN_VALUE;
            if (!entries.isEmpty()) {
                revision++;
            }
            entries.clear();
            pendingLists.clear();
        }
        if (now != stampTick) {
            int s = computeStamp();
            if (s != stamp) {
                stamp = s;
                if (!entries.isEmpty()) {
                    revision++;
                }
                entries.clear();
                pendingLists.clear();
                regionIndexDirty = true;
            }
            stampTick = now;
        }
        // 原理图内容被原地改写（编辑模式）：位置类指纹看不到变化，按标记整体作废判定。
        // 容器对象未更换，区域索引仍然有效，无需置 regionIndexDirty。
        if (contentDirty) {
            contentDirty = false;
            if (!entries.isEmpty()) {
                revision++;
            }
            entries.clear();
            pendingLists.clear();
        }
        // 保底：每 3 秒只重建区域索引（盒子与变换的唯一来源），兜住指纹盲区（子区域尺寸等）。
        // 不清方块状态缓存：旧结论继续沿用、各条按自身 TTL 逐条回源，单线程里天然只有一个刷新在跑，
        // 不会因为一次刷新拖得久而叠加出多轮刷新。
        // 只在实际打印时计时：打印机关着就不推进时钟，重新打开后立刻对齐一次。
        if (lvl != null && ConfigUtils.isPrintModeActive()) {
            if (lastForceRefreshTick == Long.MIN_VALUE) {
                lastForceRefreshTick = now;
            } else if (now - lastForceRefreshTick >= FORCE_REFRESH_TICKS) {
                lastForceRefreshTick = now;
                regionIndexDirty = true;
            }
        }
        sweepStale(now);
        return now;
    }

    /**
     * 周期清扫：移除状态与判定均长期未被访问的条目。
     * 普通条目按 {@link #ENTRY_RETAIN_TICKS}（10 秒）回收，"仍需工作"的条目按
     * {@link #PENDING_RETAIN_TICKS}（2 分钟）保活，避免待办清单把还没打印的格位弄丢。
     * 限制稳态表规模，避免大图纸长时间打印后内存与全表遍历成本无限增长；
     * 被清扫的条目若再次被访问会按 TTL 语义正常重算，不影响任何判定结论。
     */
    private void sweepStale(long now) {
        if (entries.isEmpty()) {
            return;
        }
        if (lastSweepTick != Long.MIN_VALUE && now - lastSweepTick < SWEEP_INTERVAL_TICKS) {
            return;
        }
        lastSweepTick = now;
        long normalMinTick = now - ENTRY_RETAIN_TICKS;
        long pendingMinTick = now - PENDING_RETAIN_TICKS;
        entries.values().removeIf(e ->
        {
            // "仍需工作"的条目按长窗口保活（见 PENDING_RETAIN_TICKS）；其余按普通窗口回收
            long minTick = isPendingVerdict(e) ? pendingMinTick : normalMinTick;
            return e.stateTick < minTick && e.verdictTick < minTick;
        });
    }

    /** 该条目的判定是否表示"这个格位仍需打印工作"（非空且非 CORRECT） */
    private static boolean isPendingVerdict(Entry e) {
        return e.verdict != null && e.verdict != BlockMatchResult.CORRECT;
    }

    /**
     * 原理图指纹：placement 增删 + 每个 placement 的旋转/镜像/启用状态 + <b>放置原点</b> +
     * 各启用子区域的原点/旋转/镜像/启用状态 + <b>各子区域容器对象的身份</b>。
     * 任何影响"世界坐标位置或形状"的变化都必须触发失效：原点不进指纹的话，移动原理图后
     * 世界坐标索引停留在旧位置，打印机会继续在原位置打印、新位置查不到方块。
     * <p>容器身份必须进指纹：投影的"从文件重新加载"是同一个 placement 原地重读文件
     * （{@code LitematicaSchematic.readFromData} 清空并新建各子区域容器），放置对象、原点、
     * 旋转等全都不变，只有容器换了对象。不把容器身份算进去的话区域索引会一直攥着旧容器，
     * 打印机就永远按重载前的图纸打印。
     */
    private static int computeStamp() {
        SchematicPlacementManager manager = DataManager.getSchematicPlacementManager();
        Collection<SchematicPlacement> placements = manager.getAllSchematicsPlacements();
        int s = placements.size();
        for (SchematicPlacement p : placements) {
            s = 31 * s + System.identityHashCode(p);
            s = 31 * s + p.getRotation().ordinal();
            s = 31 * s + p.getMirror().ordinal();
            s = 31 * s + (p.isEnabled() ? 1 : 0);
            s = 31 * s + Long.hashCode(p.getOrigin().asLong());
            LitematicaSchematic schematic = p.getSchematic();
            for (Map.Entry<String, SubRegionPlacement> entry : p.getEnabledRelativeSubRegionPlacements().entrySet()) {
                SubRegionPlacement sub = entry.getValue();
                s = 31 * s + Long.hashCode(sub.getPos().asLong());
                s = 31 * s + sub.getRotation().ordinal();
                s = 31 * s + sub.getMirror().ordinal();
                s = 31 * s + (sub.isEnabled() ? 1 : 0);
                LitematicaBlockStateContainer container =
                        schematic == null ? null : schematic.getSubRegionContainer(entry.getKey());
                s = 31 * s + (container == null ? 0 : System.identityHashCode(container));
            }
        }
        return s;
    }

    /**
     * 该世界坐标区域是否与任何已启用 subregion 盒相交
     *（用于"扫描自动寻路"快速跳过远离原理图的子区块）。
     */
    public boolean intersectsSchematic(BlockPos min, BlockPos max) {
        ensureRegionIndex();
        for (int i = 0; i < regionIndex.size(); i++) {
            PrinterBox box = regionIndex.get(i).box;
            if (box.minX <= max.getX() && box.maxX >= min.getX()
                    && box.minY <= max.getY() && box.maxY >= min.getY()
                    && box.minZ <= max.getZ() && box.maxZ >= min.getZ()) {
                return true;
            }
        }
        return false;
    }

    /**
     * 收集与原理图相交的所有子区块最小角坐标（世界坐标，去重）。
     * 供"扫描自动寻路"FIND 阶段选中心（离玩家最近的原理图子区块）用：
     * 直接由 subregion 盒展开子区块范围，无需逐格扫描。
     */
    public void collectIntersectingSections(java.util.function.Consumer<BlockPos> out) {
        ensureRegionIndex();
        LongOpenHashSet seen = new LongOpenHashSet();
        for (int i = 0; i < regionIndex.size(); i++) {
            PrinterBox box = regionIndex.get(i).box;
            int sx0 = box.minX >> 4;
            int sx1 = box.maxX >> 4;
            int sy0 = box.minY >> 4;
            int sy1 = box.maxY >> 4;
            int sz0 = box.minZ >> 4;
            int sz1 = box.maxZ >> 4;
            for (int sx = sx0; sx <= sx1; sx++) {
                for (int sy = sy0; sy <= sy1; sy++) {
                    for (int sz = sz0; sz <= sz1; sz++) {
                        if (seen.add(BlockPos.asLong(sx, sy, sz))) {
                            out.accept(new BlockPos(sx << 4, sy << 4, sz << 4));
                        }
                    }
                }
            }
        }
    }

    /** 定位坐标所属的启用 subregion 索引条目（仅盒包含测试，供主动回填取所属放置） */
    @Nullable
    private RegionEntry findRegionEntry(BlockPos pos) {
        ensureRegionIndex();
        for (int i = 0; i < regionIndex.size(); i++) {
            RegionEntry re = regionIndex.get(i);
            if (re.box.contains(pos)) {
                return re;
            }
        }
        return null;
    }

    @Nullable
    private BlockState querySchematicState(BlockPos pos) {
        ensureRegionIndex();
        for (int i = 0; i < regionIndex.size(); i++) {
            RegionEntry re = regionIndex.get(i);
            if (!re.box.contains(pos)) {
                continue;
            }
            BlockPos local = SchematicUtils.getSchematicContainerPositionFromWorldPosition(
                    pos, re.placement.getSchematic(), re.regionName, re.placement, re.region, re.container);
            if (local != null) {
                BlockState state = re.container.get(local.getX(), local.getY(), local.getZ());
                return re.transform(state);
            }
        }
        return null;
    }

    private void ensureRegionIndex() {
        if (!regionIndexDirty) {
            return;
        }
        regionIndex.clear();
        SchematicPlacementManager manager = DataManager.getSchematicPlacementManager();
        for (SchematicPlacement placement : manager.getAllSchematicsPlacements()) {
            for (Map.Entry<String, Box> entry : placement.getSubRegionBoxes(
                    SubRegionPlacement.RequiredEnabled.PLACEMENT_ENABLED).entrySet()) {
                String regionName = entry.getKey();
                SubRegionPlacement region = placement.getRelativeSubRegionPlacement(regionName);
                if (region == null || !region.matchesRequirement(
                        SubRegionPlacement.RequiredEnabled.PLACEMENT_ENABLED)) {
                    continue;
                }
                LitematicaSchematic schematic = placement.getSchematic();
                if (schematic == null) {
                    continue;
                }
                LitematicaBlockStateContainer container = schematic.getSubRegionContainer(regionName);
                if (container == null) {
                    continue;
                }
                Box box = entry.getValue();
                Rotation mainRotation = placement.getRotation();
                Mirror mirrorMain = placement.getMirror();
                regionIndex.add(new RegionEntry(
                        placement, region, regionName, container,
                        new PrinterBox(box.getPos1(), box.getPos2()),
                        mirrorMain == Mirror.NONE ? null : mirrorMain,
                        effectiveSubMirror(mainRotation, region.getMirror()),
                        combinedRotation(mainRotation, region.getRotation())));
            }
        }
        regionIndexDirty = false;
    }

    /**
     * 子区域有效镜像：主放置旋转为 90/270 度时左右互换
     * （与 {@code LitematicaUtils.transformPlacementState} 旧逻辑一致）。
     */
    @Nullable
    private static Mirror effectiveSubMirror(Rotation mainRotation, Mirror subMirror) {
        if (subMirror == Mirror.NONE) {
            return null;
        }
        if (mainRotation == Rotation.CLOCKWISE_90 || mainRotation == Rotation.COUNTERCLOCKWISE_90) {
            return subMirror == Mirror.LEFT_RIGHT ? Mirror.FRONT_BACK : Mirror.LEFT_RIGHT;
        }
        return subMirror;
    }

    @Nullable
    private static Rotation combinedRotation(Rotation mainRotation, Rotation subRotation) {
        Rotation combined = mainRotation.getRotated(subRotation);
        return combined == Rotation.NONE ? null : combined;
    }

    /** 索引条目：subregion 盒 + 预计算的放置变换 */
    private static final class RegionEntry {
        final SchematicPlacement placement;
        final SubRegionPlacement region;
        final String regionName;
        final LitematicaBlockStateContainer container;
        final PrinterBox box;
        @Nullable final Mirror mirrorMain;
        @Nullable final Mirror mirrorSub;
        @Nullable final Rotation rotation;

        private RegionEntry(SchematicPlacement placement, SubRegionPlacement region, String regionName,
                            LitematicaBlockStateContainer container, PrinterBox box,
                            @Nullable Mirror mirrorMain, @Nullable Mirror mirrorSub, @Nullable Rotation rotation) {
            this.placement = placement;
            this.region = region;
            this.regionName = regionName;
            this.container = container;
            this.box = box;
            this.mirrorMain = mirrorMain;
            this.mirrorSub = mirrorSub;
            this.rotation = rotation;
        }

        @Nullable
        BlockState transform(@Nullable BlockState state) {
            if (state == null) {
                return null;
            }
            BlockState s = state;
            if (mirrorMain != null) {
                s = s.mirror(mirrorMain);
            }
            if (mirrorSub != null) {
                s = s.mirror(mirrorSub);
            }
            if (rotation != null) {
                s = s.rotate(rotation);
            }
            return s;
        }
    }

    /**
     * 后台扫描计划条目：一个启用 subregion 盒与目标子区块的<b>相交范围</b>（已裁到子区块内）
     * ＋容器＋预计算的变换参数。由 {@link #planSection} 在<b>主线程</b>构造，之后只读、
     * 可安全交给工作线程逐格读取。
     *
     * <p>工作线程只允许读容器与世界，<b>绝不能回写本类缓存/revision</b>，也不得调用
     * {@link #getSchematicState}（它会清缓存、递增 revision）。
     */
    public static final class RegionPlanEntry {
        public final int minX;
        public final int minY;
        public final int minZ;
        public final int maxX;
        public final int maxY;
        public final int maxZ;
        private final SchematicPlacement placement;
        private final SubRegionPlacement region;
        private final String regionName;
        private final LitematicaBlockStateContainer container;
        @Nullable
        private final Mirror mirrorMain;
        @Nullable
        private final Mirror mirrorSub;
        @Nullable
        private final Rotation rotation;

        private RegionPlanEntry(RegionEntry re, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
            this.minX = minX;
            this.minY = minY;
            this.minZ = minZ;
            this.maxX = maxX;
            this.maxY = maxY;
            this.maxZ = maxZ;
            this.placement = re.placement;
            this.region = re.region;
            this.regionName = re.regionName;
            this.container = re.container;
            this.mirrorMain = re.mirrorMain;
            this.mirrorSub = re.mirrorSub;
            this.rotation = re.rotation;
        }

        /**
         * 世界坐标处"原理图期望方块"（含镜像/旋转变换）；坐标不在该 subregion 容器内返回 null。
         * 纯读：只读预计算参数与容器数组，可在工作线程调用。
         */
        @Nullable
        public BlockState stateAt(int x, int y, int z) {
            BlockPos local = SchematicUtils.getSchematicContainerPositionFromWorldPosition(
                    new BlockPos(x, y, z), placement.getSchematic(), regionName, placement, region, container);
            if (local == null) {
                return null;
            }
            BlockState state = container.get(local.getX(), local.getY(), local.getZ());
            if (state == null) {
                return null;
            }
            BlockState s = state;
            if (mirrorMain != null) {
                s = s.mirror(mirrorMain);
            }
            if (mirrorSub != null) {
                s = s.mirror(mirrorSub);
            }
            if (rotation != null) {
                s = s.rotate(rotation);
            }
            return s;
        }
    }

    /**
     * 供"后台子区块扫描"构建只读计划：列出本子区块与各启用 subregion 盒的相交范围。
     * <b>只在主线程调用</b>（触碰区域索引）；返回的条目可跨线程只读使用。
     * 返回空列表＝本子区块与原理图不相交。
     */
    public List<RegionPlanEntry> planSection(BlockPos base) {
        ensureRegionIndex();
        int minX = base.getX();
        int minY = base.getY();
        int minZ = base.getZ();
        int maxX = minX + 15;
        int maxY = minY + 15;
        int maxZ = minZ + 15;
        ArrayList<RegionPlanEntry> out = new ArrayList<>(2);
        for (int i = 0; i < regionIndex.size(); i++) {
            RegionEntry re = regionIndex.get(i);
            int loX = Math.max(re.box.minX, minX);
            int hiX = Math.min(re.box.maxX, maxX);
            int loY = Math.max(re.box.minY, minY);
            int hiY = Math.min(re.box.maxY, maxY);
            int loZ = Math.max(re.box.minZ, minZ);
            int hiZ = Math.min(re.box.maxZ, maxZ);
            if (loX > hiX || loY > hiY || loZ > hiZ) {
                continue;
            }
            out.add(new RegionPlanEntry(re, loX, loY, loZ, hiX, hiY, hiZ));
        }
        return out;
    }

    /**
     * 把"工作线程判出的世界-原理图差异"提交进验证器复查管线（原"扫描器路过即对账"行为）。
     * 只能在主线程调用（要查区域索引与验证器数据）。
     */
    public void reconcileVerdict(BlockPos pos, BlockState required, BlockState current) {
        RegionEntry owner = findRegionEntry(pos);
        if (owner != null) {
            VerifierActiveUpdate.onScannerVerdict(owner.placement, pos, required, current);
        }
    }
}
