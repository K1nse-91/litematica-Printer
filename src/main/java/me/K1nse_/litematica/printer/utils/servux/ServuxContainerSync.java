//#if MC >= 260100
package me.K1nse_.litematica.printer.utils.servux;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import fi.dy.masa.litematica.data.EntityDataManager;
import fi.dy.masa.malilib.interfaces.IDataSyncer;
import fi.dy.masa.malilib.network.IClientPayloadData;
import fi.dy.masa.malilib.util.InventoryUtils;
import fi.dy.masa.malilib.util.data.tag.CompoundData;
import fi.dy.masa.malilib.util.data.tag.converter.DataConverterNbt;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.CrafterBlockEntity;
import org.jetbrains.annotations.Nullable;

/**
 * 内置 Servux 容器同步读取服务：
 * - 单人模式：通过集成服务端异步直读 BlockEntity NBT；
 * - 多人模式：通过 servux:entity_data v2 通道读取（加载 MiniHUD 时自动复用其编解码通道，避免冲突），
 *   必要时回退至 Litematica EntityDataManager。
 */
public final class ServuxContainerSync {
    private static final int BATCH_SIZE = 8;
    private static final int MAX_CACHE_ENTRIES = 512;
    private static final long CACHE_TTL_NANOS = TimeUnit.MILLISECONDS.toNanos(2500L);
    private static final long HANDSHAKE_TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(4L);
    private static final long REQUEST_TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(6L);

    private static final Map<BlockPos, ContainerSnapshot> CACHE = new LinkedHashMap<>(128, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<BlockPos, ContainerSnapshot> eldest) {
            return size() > MAX_CACHE_ENTRIES;
        }
    };
    private static final Set<BlockPos> QUEUED_SET = new LinkedHashSet<>();
    private static final Deque<BlockPos> QUEUED = new ArrayDeque<>();
    private static final Map<BlockPos, RemotePending> REMOTE_PENDING = new HashMap<>();
    private static final Map<BlockPos, PendingResponse> DIRECT_RESPONSES = new HashMap<>();
    private static final Map<BlockPos, PendingResponse> SCAN_RAW_RESPONSES = new HashMap<>();

    private static boolean initialized;
    private static boolean miniHudInstalled;
    private static boolean channelClaimedExternally;
    private static @Nullable MiniHudServuxBridge miniHud;
    private static boolean miniHudLookedUp;

    private static @Nullable ClientPacketListener activeConnection;
    private static @Nullable ClientLevel activeLevel;
    private static boolean metadataRequested;
    private static long handshakeStartedAt;
    private static boolean compatible;
    private static boolean rejected;
    private static boolean remoteUnavailable;
    private static boolean miniHudWasEnabled;

    private static @Nullable CompletableFuture<List<LocalReadResult>> localBatchFuture;
    private static List<LocalReadTarget> localBatchTargets = List.of();

    private ServuxContainerSync() {
    }

    public static void register() {
        if (initialized) {
            return;
        }
        initialized = true;
        FabricLoader loader = FabricLoader.getInstance();
        miniHudInstalled = loader.isModLoaded("minihud");
        if (miniHudInstalled) {
            return;
        }
        if (loader.isModLoaded("litematica_container_scan")) {
            // projection-containers 已声明 servux:entity_data 编解码器，避免重复注册抛出异常
            channelClaimedExternally = true;
            return;
        }
        try {
            PayloadTypeRegistry.clientboundPlay().register(ServuxEntityPacket.TYPE, ServuxEntityPacket.CODEC);
            PayloadTypeRegistry.serverboundPlay().register(ServuxEntityPacket.TYPE, ServuxEntityPacket.CODEC);
            ClientPlayNetworking.registerGlobalReceiver(ServuxEntityPacket.TYPE, (packet, context) -> {
                Minecraft mc = context.client();
                if (mc.isSameThread()) {
                    receiveDirect(packet, mc);
                } else {
                    mc.execute(() -> receiveDirect(packet, mc));
                }
            });
        } catch (IllegalArgumentException | IllegalStateException ignored) {
            // 已有第三方 Mod 注册 servux:entity_data 通道时自动降级，避免客户端崩溃
            channelClaimedExternally = true;
        }
    }

    public static void observeMiniHudPacket(Identifier channel, IClientPayloadData packet) {
        if (!ServuxEntityPacket.TYPE.id().equals(channel) || packet == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.isSameThread()) {
            receiveMiniHud(packet, mc);
        } else {
            mc.execute(() -> receiveMiniHud(packet, mc));
        }
    }

    public static void resetRuntime() {
        CACHE.clear();
        QUEUED_SET.clear();
        QUEUED.clear();
        REMOTE_PENDING.clear();
        DIRECT_RESPONSES.clear();
        SCAN_RAW_RESPONSES.clear();
        localBatchFuture = null;
        localBatchTargets = List.of();
        activeConnection = null;
        activeLevel = null;
        metadataRequested = false;
        handshakeStartedAt = 0L;
        compatible = false;
        rejected = false;
        remoteUnavailable = false;
        miniHudWasEnabled = false;
    }

    public static void invalidate(BlockPos pos) {
        if (pos != null) {
            CACHE.remove(pos);
        }
    }

    public static boolean isUnavailableForCurrentSession() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return true;
        }
        if (mc.getSingleplayerServer() != null) {
            return false;
        }
        return remoteUnavailable && !hasLitematicaServuxFallback();
    }

    public static boolean isPending(BlockPos pos) {
        if (pos == null) {
            return false;
        }
        if (QUEUED_SET.contains(pos) || REMOTE_PENDING.containsKey(pos)) {
            return true;
        }
        for (LocalReadTarget target : localBatchTargets) {
            if (target.pos().equals(pos)) {
                return true;
            }
        }
        return false;
    }

    public static @Nullable ContainerSnapshot getCachedSnapshot(BlockPos pos) {
        if (pos == null) {
            return null;
        }
        ContainerSnapshot snapshot = CACHE.get(pos);
        if (snapshot == null) {
            return null;
        }
        if (System.nanoTime() - snapshot.fetchedAtNanos() > CACHE_TTL_NANOS) {
            CACHE.remove(pos);
            return null;
        }
        return snapshot;
    }

    /**
     * 请求异步读取指定坐标容器的内容（单人直读或多人 Servux）。
     * @return true 表示已有新鲜缓存或已入队等待；false 表示当前会话无法读取该位置。
     */
    public static boolean requestContainerData(BlockPos pos) {
        if (pos == null) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return false;
        }
        ensureSession(mc);
        if (getCachedSnapshot(pos) != null) {
            return true;
        }
        if (mc.getSingleplayerServer() == null && isUnavailableForCurrentSession()) {
            return false;
        }
        if (isPending(pos)) {
            return true;
        }
        BlockEntity be = mc.level.getBlockEntity(pos);
        if (be == null || be.isRemoved()) {
            return false;
        }
        BlockPos immutable = pos.immutable();
        if (QUEUED_SET.add(immutable)) {
            QUEUED.addLast(immutable);
        }
        return true;
    }

    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            if (activeLevel != null || activeConnection != null || !CACHE.isEmpty()) {
                resetRuntime();
            }
            return;
        }
        ensureSession(mc);

        IntegratedServer server = mc.getSingleplayerServer();
        if (server != null) {
            tickLocal(mc, server);
        } else {
            tickMultiplayer(mc);
        }
    }

    private static void ensureSession(Minecraft mc) {
        ClientPacketListener conn = mc.getConnection();
        if (mc.level != activeLevel || conn != activeConnection) {
            resetRuntime();
            activeLevel = mc.level;
            activeConnection = conn;
            if (miniHudInstalled && !miniHudLookedUp) {
                miniHud = MiniHudServuxBridge.connect();
                miniHudLookedUp = true;
            }
        }
    }

    private static void tickLocal(Minecraft mc, IntegratedServer server) {
        if (localBatchFuture != null && !localBatchFuture.isDone()) {
            return;
        }
        if (localBatchFuture != null) {
            try {
                List<LocalReadResult> results = localBatchFuture.join();
                long now = System.nanoTime();
                for (LocalReadResult result : results) {
                    if (result.snapshot() != null) {
                        CACHE.put(result.pos(), result.snapshot().withTimestamp(now));
                    }
                }
            } catch (CompletionException ignored) {
            }
            localBatchFuture = null;
            localBatchTargets = List.of();
        }
        if (QUEUED.isEmpty() || mc.level == null) {
            return;
        }
        List<LocalReadTarget> batch = new ArrayList<>(BATCH_SIZE);
        while (!QUEUED.isEmpty() && batch.size() < BATCH_SIZE) {
            BlockPos pos = QUEUED.removeFirst();
            QUEUED_SET.remove(pos);
            BlockEntity be = mc.level.getBlockEntity(pos);
            if (be != null && !be.isRemoved()) {
                batch.add(new LocalReadTarget(pos, be));
            }
        }
        if (batch.isEmpty()) {
            return;
        }
        localBatchTargets = batch;
        var dimension = mc.level.dimension();
        localBatchFuture = server.submit(() -> {
            ServerLevel world = server.getLevel(dimension);
            if (world == null) {
                return List.of();
            }
            RegistryAccess registry = world.registryAccess();
            long now = System.nanoTime();
            List<LocalReadResult> results = new ArrayList<>(batch.size());
            for (LocalReadTarget target : batch) {
                ContainerSnapshot snapshot = readLocalBlockEntity(world, target.pos(), target.entity(), registry, now);
                results.add(new LocalReadResult(target.pos(), snapshot));
            }
            return results;
        });
    }

    private static @Nullable ContainerSnapshot readLocalBlockEntity(
            ServerLevel world,
            BlockPos pos,
            BlockEntity clientEntity,
            RegistryAccess registry,
            long now
    ) {
        if (!world.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) {
            return null;
        }
        BlockEntity serverEntity = world.getBlockEntity(pos);
        if (serverEntity == null || serverEntity.getType() != clientEntity.getType()) {
            return null;
        }
        try {
            CompoundData data = DataConverterNbt.fromVanillaCompound(serverEntity.saveWithFullMetadata(registry));
            return decodeSnapshot(data, clientEntity, registry, now);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static void tickMultiplayer(Minecraft mc) {
        if (QUEUED.isEmpty() && REMOTE_PENDING.isEmpty()) {
            return;
        }
        boolean readyDirect = ensureDirectOrMiniHudReady();
        boolean hasFallback = hasLitematicaServuxFallback();
        if (!readyDirect && !hasFallback) {
            if (rejected || (handshakeStartedAt != 0L && System.nanoTime() - handshakeStartedAt >= HANDSHAKE_TIMEOUT_NANOS)) {
                remoteUnavailable = true;
                QUEUED.clear();
                QUEUED_SET.clear();
                REMOTE_PENDING.clear();
                DIRECT_RESPONSES.clear();
            }
            return;
        }

        long now = System.nanoTime();
        Iterator<Map.Entry<BlockPos, RemotePending>> iterator = REMOTE_PENDING.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<BlockPos, RemotePending> entry = iterator.next();
            RemotePending req = entry.getValue();
            BlockEntity be = mc.level != null ? mc.level.getBlockEntity(req.pos()) : null;
            if (be == null || be.isRemoved() || be != req.entity()) {
                DIRECT_RESPONSES.remove(req.pos());
                iterator.remove();
                continue;
            }
            CompoundData data = req.response().get();
            if (data != null) {
                ContainerSnapshot snapshot = decodeSnapshot(data, be, mc.level.registryAccess(), now);
                if (snapshot != null) {
                    CACHE.put(req.pos(), snapshot);
                }
                DIRECT_RESPONSES.remove(req.pos());
                iterator.remove();
            } else if (now - req.deadlineNanos() >= 0L) {
                DIRECT_RESPONSES.remove(req.pos());
                iterator.remove();
            }
        }

        while (!QUEUED.isEmpty() && REMOTE_PENDING.size() < BATCH_SIZE) {
            BlockPos pos = QUEUED.removeFirst();
            QUEUED_SET.remove(pos);
            BlockEntity be = mc.level != null ? mc.level.getBlockEntity(pos) : null;
            if (be == null || be.isRemoved()) {
                continue;
            }
            Supplier<CompoundData> supplier = readyDirect
                    ? sendDirectRequest(pos)
                    : sendLitematicaFallbackRequest(mc.level, pos);
            REMOTE_PENDING.put(pos, new RemotePending(pos, be, supplier, now + REQUEST_TIMEOUT_NANOS));
        }
    }

    private static boolean ensureDirectOrMiniHudReady() {
        if (activeConnection == null || channelClaimedExternally || (miniHudInstalled && miniHud == null)) {
            return false;
        }
        if (miniHud != null && miniHudWasEnabled && !miniHud.isSyncSettingEnabled()) {
            metadataRequested = false;
            compatible = false;
            rejected = false;
            remoteUnavailable = false;
            miniHudWasEnabled = false;
        }
        if (!metadataRequested && !rejected && ClientPlayNetworking.canSend(ServuxEntityPacket.TYPE)) {
            if (miniHud == null) {
                metadataRequested = true;
                handshakeStartedAt = System.nanoTime();
                ClientPlayNetworking.send(ServuxEntityPacket.requestMetadata());
            } else if (miniHud.ensureReceiver(packet -> receiveMiniHud(packet, Minecraft.getInstance()))) {
                miniHudWasEnabled = miniHud.isSyncSettingEnabled();
                metadataRequested = miniHud.requestMetadata();
                if (metadataRequested) {
                    handshakeStartedAt = System.nanoTime();
                }
            }
        }
        return compatible;
    }

    private static boolean hasLitematicaServuxFallback() {
        EntityDataManager edm = EntityDataManager.getInstance();
        return edm != null && edm.isEnabled() && edm.hasServuxServer();
    }

    private static Supplier<CompoundData> sendDirectRequest(BlockPos pos) {
        PendingResponse response = new PendingResponse();
        if (compatible && ClientPlayNetworking.canSend(ServuxEntityPacket.TYPE)) {
            DIRECT_RESPONSES.put(pos, response);
            if (miniHud == null) {
                ClientPlayNetworking.send(ServuxEntityPacket.requestBlock(pos));
            } else if (miniHud.ensureReceiver(packet -> receiveMiniHud(packet, Minecraft.getInstance()))) {
                miniHud.requestBlock(pos);
            }
        }
        return () -> response.data;
    }

    private static Supplier<CompoundData> sendLitematicaFallbackRequest(ClientLevel level, BlockPos pos) {
        IDataSyncer syncer = EntityDataManager.getInstance();
        CompoundData previous = syncer.getFromBlockEntityCacheData(pos);
        var immediate = syncer.requestBlockEntity(level, pos);
        if (immediate != null && immediate.getRight() != null && immediate.getRight() != previous) {
            CompoundData data = immediate.getRight();
            return () -> data;
        }
        return () -> {
            CompoundData cached = syncer.getFromBlockEntityCacheData(pos);
            return cached != null && cached != previous ? cached : null;
        };
    }

    private static void receiveDirect(ServuxEntityPacket packet, Minecraft mc) {
        if (activeConnection != mc.getConnection() || !metadataRequested) {
            return;
        }
        if (packet.kind() == ServuxEntityPacket.METADATA_REPLY) {
            acceptMetadata(supportsMetadata(packet.metadata()));
        } else if (compatible && packet.kind() == ServuxEntityPacket.BLOCK_REPLY && packet.pos() != null) {
            PendingResponse response = DIRECT_RESPONSES.remove(packet.pos());
            PendingResponse scanResponse = SCAN_RAW_RESPONSES.remove(packet.pos());
            if (response != null || scanResponse != null) {
                CompoundData decoded = packet.decodeInventory();
                if (response != null) {
                    response.data = decoded;
                }
                if (scanResponse != null) {
                    scanResponse.data = decoded;
                }
            }
        }
    }

    private static void receiveMiniHud(IClientPayloadData packet, Minecraft mc) {
        if (miniHud == null || activeConnection != mc.getConnection() || !metadataRequested) {
            return;
        }
        try {
            if (packet.getPacketType() == ServuxEntityPacket.METADATA_REPLY) {
                CompoundData metadata = miniHud.data(packet);
                acceptMetadata(supportsMetadata(
                        metadata.getIntOrDefault("version", -1),
                        metadata.getStringOrDefault("servux", "")
                ));
            } else if (compatible && packet.getPacketType() == ServuxEntityPacket.BLOCK_REPLY) {
                BlockPos pos = miniHud.blockPosition(packet);
                PendingResponse response = DIRECT_RESPONSES.remove(pos);
                PendingResponse scanResponse = SCAN_RAW_RESPONSES.remove(pos);
                if (response != null || scanResponse != null) {
                    CompoundData data = miniHud.data(packet);
                    if (response != null) {
                        response.data = data;
                    }
                    if (scanResponse != null) {
                        scanResponse.data = data;
                    }
                }
            }
        } catch (ReflectiveOperationException ignored) {
        }
    }

    /** 供内置容器扫描（ContainerScan）发起或恢复 Servux 会话握手。 */
    public static void beginRemoteScan(Minecraft mc) {
        ensureSession(mc);
        SCAN_RAW_RESPONSES.clear();
        if (!compatible) {
            metadataRequested = false;
            rejected = false;
            remoteUnavailable = false;
            handshakeStartedAt = 0L;
            miniHudWasEnabled = false;
        }
    }

    public static boolean isRemoteHandshakeReady() {
        ensureSession(Minecraft.getInstance());
        return ensureDirectOrMiniHudReady();
    }

    public static boolean isRemoteHandshakeRejected() {
        return rejected;
    }

    public static boolean hasLitematicaFallback() {
        return hasLitematicaServuxFallback();
    }

    public static Supplier<CompoundData> requestRawBlock(BlockPos pos) {
        PendingResponse response = new PendingResponse();
        if (pos != null && compatible && !channelClaimedExternally && ClientPlayNetworking.canSend(ServuxEntityPacket.TYPE)) {
            BlockPos immutable = pos.immutable();
            SCAN_RAW_RESPONSES.put(immutable, response);
            if (miniHud == null) {
                ClientPlayNetworking.send(ServuxEntityPacket.requestBlock(immutable));
            } else if (miniHud.ensureReceiver(packet -> receiveMiniHud(packet, Minecraft.getInstance()))) {
                miniHud.requestBlock(immutable);
            }
        }
        return () -> response.data;
    }

    public static void forgetRawBlock(BlockPos pos) {
        if (pos != null) {
            SCAN_RAW_RESPONSES.remove(pos);
        }
    }

    public static void clearRawRequests() {
        SCAN_RAW_RESPONSES.clear();
    }

    private static void acceptMetadata(boolean supported) {
        if (!compatible && !rejected) {
            compatible = supported;
            rejected = !supported;
            if (!supported) {
                remoteUnavailable = true;
            }
        }
    }

    private static boolean supportsMetadata(@Nullable CompoundTag metadata) {
        return metadata != null && supportsMetadata(
                metadata.getIntOr("version", -1),
                metadata.getStringOr("servux", "")
        );
    }

    private static boolean supportsMetadata(int protocol, String server) {
        return protocol == ServuxEntityPacket.PROTOCOL && server.startsWith("servux-fabric-");
    }

    private static @Nullable ContainerSnapshot decodeSnapshot(
            @Nullable CompoundData data,
            BlockEntity entity,
            RegistryAccess registry,
            long now
    ) {
        if (data == null || data.isEmpty()) {
            return null;
        }
        if (data.contains("LootTable", Tag.TAG_STRING) || data.contains("LootTable", Tag.TAG_COMPOUND)) {
            return new ContainerSnapshot(List.of(), null, true, now);
        }

        int expectedSlots = entity instanceof Container container ? container.getContainerSize() : -1;
        boolean[] disabledSlots = null;
        if (data.contains("disabled_slots", Tag.TAG_INT_ARRAY)) {
            disabledSlots = new boolean[9];
            for (int slot : data.getIntArray("disabled_slots")) {
                if (slot >= 0 && slot < disabledSlots.length) {
                    disabledSlots[slot] = true;
                }
            }
        } else if (entity instanceof CrafterBlockEntity) {
            disabledSlots = new boolean[9];
        }

        try {
            Container inv = InventoryUtils.getDataInventory(data, expectedSlots, registry);
            List<ItemStack> slots;
            if (inv != null) {
                int count = expectedSlots > 0 ? Math.min(expectedSlots, inv.getContainerSize()) : inv.getContainerSize();
                slots = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    ItemStack stack = inv.getItem(i);
                    slots.add(stack.isEmpty() ? ItemStack.EMPTY : stack.copy());
                }
            } else if (!data.contains("Items", Tag.TAG_LIST) && expectedSlots > 0 && data.contains("id", Tag.TAG_STRING)) {
                slots = new ArrayList<>(expectedSlots);
                for (int i = 0; i < expectedSlots; i++) {
                    slots.add(ItemStack.EMPTY);
                }
            } else {
                return null;
            }
            return new ContainerSnapshot(List.copyOf(slots), disabledSlots, false, now);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    public record ContainerSnapshot(
            List<ItemStack> slots,
            boolean @Nullable [] disabledSlots,
            boolean lootTable,
            long fetchedAtNanos
    ) {
        ContainerSnapshot withTimestamp(long now) {
            return new ContainerSnapshot(slots, disabledSlots, lootTable, now);
        }
    }

    private record LocalReadTarget(BlockPos pos, BlockEntity entity) {
    }

    private record LocalReadResult(BlockPos pos, @Nullable ContainerSnapshot snapshot) {
    }

    private record RemotePending(
            BlockPos pos,
            BlockEntity entity,
            Supplier<CompoundData> response,
            long deadlineNanos
    ) {
    }

    private static final class PendingResponse {
        private CompoundData data;
    }
}
//#endif
