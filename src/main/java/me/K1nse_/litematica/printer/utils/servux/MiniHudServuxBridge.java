//#if MC >= 260100
package me.K1nse_.litematica.printer.utils.servux;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.function.Consumer;

import fi.dy.masa.malilib.config.options.ConfigBoolean;
import fi.dy.masa.malilib.network.IClientPayloadData;
import fi.dy.masa.malilib.util.data.tag.CompoundData;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.Nullable;

/**
 * 复用 MiniHUD 的 servux:entity_data 通道编解码器，避免与同通道重复注册冲突。
 */
final class MiniHudServuxBridge {
    private final CustomPacketPayload.Type<CustomPacketPayload> id;
    private final Constructor<?> payload;
    private final Method metadataRequest;
    private final Method blockRequest;
    private final Method unwrap;
    private final Method pos;
    private final Method compound;
    private final ConfigBoolean syncSetting;

    private MiniHudServuxBridge(
            CustomPacketPayload.Type<CustomPacketPayload> id,
            Constructor<?> payload,
            Method metadataRequest,
            Method blockRequest,
            Method unwrap,
            Method pos,
            Method compound,
            ConfigBoolean syncSetting
    ) {
        this.id = id;
        this.payload = payload;
        this.metadataRequest = metadataRequest;
        this.blockRequest = blockRequest;
        this.unwrap = unwrap;
        this.pos = pos;
        this.compound = compound;
        this.syncSetting = syncSetting;
    }

    @SuppressWarnings("unchecked")
    static @Nullable MiniHudServuxBridge connect() {
        try {
            Class<?> packet = Class.forName("fi.dy.masa.minihud.network.ServuxEntitiesPacket");
            Class<?> payload = Class.forName(packet.getName() + "$Payload");
            CustomPacketPayload.Type<CustomPacketPayload> id =
                    (CustomPacketPayload.Type<CustomPacketPayload>) payload.getField("ID").get(null);
            Class<?> config = Class.forName("fi.dy.masa.minihud.config.Configs$Generic");
            ConfigBoolean syncSetting = (ConfigBoolean) config.getField("ENTITY_DATA_SYNC").get(null);
            return new MiniHudServuxBridge(
                    id,
                    payload.getConstructor(packet),
                    packet.getMethod("MetadataRequest", CompoundData.class),
                    packet.getMethod("BlockEntityRequest", BlockPos.class),
                    payload.getMethod("data"),
                    packet.getMethod("getPos"),
                    packet.getMethod("getCompound"),
                    syncSetting
            );
        } catch (ReflectiveOperationException | LinkageError | ClassCastException ignored) {
            return null;
        }
    }

    boolean isSyncSettingEnabled() {
        return syncSetting.getBooleanValue();
    }

    boolean ensureReceiver(Consumer<IClientPayloadData> receive) {
        if (ClientPlayNetworking.getReceived().contains(id.id())) {
            return true;
        }
        try {
            return ClientPlayNetworking.registerReceiver(id, (packet, context) -> {
                try {
                    receive.accept((IClientPayloadData) unwrap.invoke(packet));
                } catch (ReflectiveOperationException ignored) {
                }
            });
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    boolean requestMetadata() {
        CompoundData metadata = new CompoundData();
        metadata.putInt("version", ServuxEntityPacket.PROTOCOL);
        return send(metadataRequest, metadata);
    }

    boolean requestBlock(BlockPos pos) {
        return send(blockRequest, pos);
    }

    private boolean send(Method factory, Object argument) {
        try {
            ClientPlayNetworking.send((CustomPacketPayload) payload.newInstance(factory.invoke(null, argument)));
            return true;
        } catch (ReflectiveOperationException ignored) {
            return false;
        }
    }

    BlockPos blockPosition(IClientPayloadData packet) throws ReflectiveOperationException {
        return (BlockPos) pos.invoke(packet);
    }

    CompoundData data(IClientPayloadData packet) throws ReflectiveOperationException {
        return (CompoundData) compound.invoke(packet);
    }
}
//#endif
