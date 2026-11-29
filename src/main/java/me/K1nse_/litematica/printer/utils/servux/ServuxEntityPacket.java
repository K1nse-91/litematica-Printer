//#if MC >= 260100
package me.K1nse_.litematica.printer.utils.servux;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.GZIPInputStream;

import fi.dy.masa.malilib.util.data.tag.CompoundData;
import fi.dy.masa.malilib.util.data.tag.converter.DataConverterNbt;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * servux:entity_data 协议 v2 数据包编解码（参考 projection-containers）。
 */
public record ServuxEntityPacket(int kind, BlockPos pos, CompoundTag metadata, byte[] inventory)
        implements CustomPacketPayload {
    public static final Type<ServuxEntityPacket> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath("servux", "entity_data"));
    public static final StreamCodec<FriendlyByteBuf, ServuxEntityPacket> CODEC =
            StreamCodec.of((buffer, packet) -> packet.write(buffer), ServuxEntityPacket::read);

    public static final int PROTOCOL = 2;
    public static final int METADATA_REPLY = 1;
    public static final int METADATA_REQUEST = 2;
    public static final int BLOCK_REQUEST = 3;
    public static final int BLOCK_REPLY = 5;

    private static final int MAX_METADATA_BYTES = 4 * 1024;
    private static final int MAX_WIRE_BYTES = 1024 * 1024;
    private static final int MAX_NBT_BYTES = 4 * 1024 * 1024;
    private static final ServuxEntityPacket IGNORED = new ServuxEntityPacket(0, null, null, null);

    public static ServuxEntityPacket requestMetadata() {
        CompoundTag metadata = new CompoundTag();
        metadata.putInt("version", PROTOCOL);
        return new ServuxEntityPacket(METADATA_REQUEST, null, metadata, null);
    }

    public static ServuxEntityPacket requestBlock(BlockPos pos) {
        return new ServuxEntityPacket(BLOCK_REQUEST, pos, null, null);
    }

    private void write(FriendlyByteBuf buffer) {
        buffer.writeVarInt(kind);
        if (pos != null) {
            buffer.writeBlockPos(pos);
        }
        if (metadata != null) {
            buffer.writeNbt(metadata);
        }
        if (inventory != null) {
            buffer.writeInt(inventory.length);
            buffer.writeBytes(inventory);
        }
    }

    private static ServuxEntityPacket read(FriendlyByteBuf buffer) {
        try {
            int kind = buffer.readVarInt();
            if ((kind == METADATA_REPLY || kind == METADATA_REQUEST) && buffer.readableBytes() <= MAX_METADATA_BYTES) {
                return new ServuxEntityPacket(kind, null, buffer.readNbt(), null);
            }
            if (kind == BLOCK_REQUEST) {
                return requestBlock(buffer.readBlockPos());
            }
            if (kind == BLOCK_REPLY) {
                BlockPos pos = buffer.readBlockPos();
                int size = buffer.readInt();
                if (size > 0 && size <= MAX_WIRE_BYTES && size == buffer.readableBytes()) {
                    byte[] data = new byte[size];
                    buffer.readBytes(data);
                    return new ServuxEntityPacket(kind, pos, null, data);
                }
            }
        } catch (RuntimeException ignored) {
            // 畸形或截断的 Servux 响应直接丢弃
        }
        buffer.skipBytes(buffer.readableBytes());
        return IGNORED;
    }

    public CompoundData decodeInventory() {
        if (inventory == null) {
            return null;
        }
        try (ByteArrayInputStream bytes = new ByteArrayInputStream(inventory);
             DataInputStream input = new DataInputStream(decompress(bytes))) {
            CompoundTag vanilla = NbtIo.read(input, NbtAccounter.create(MAX_NBT_BYTES));
            return vanilla != null ? DataConverterNbt.fromVanillaCompound(vanilla) : null;
        } catch (IOException | RuntimeException ignored) {
            return null;
        }
    }

    private InputStream decompress(ByteArrayInputStream bytes) throws IOException {
        return inventory.length > 1 && inventory[0] == 0x1f && (inventory[1] & 0xff) == 0x8b
                ? new GZIPInputStream(bytes) : bytes;
    }

    @Override
    public Type<ServuxEntityPacket> type() {
        return TYPE;
    }
}
//#endif
