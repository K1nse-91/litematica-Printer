package me.aleksilassila.litematica.printer.bedrock.util;

import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.prediction.PredictiveAction;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerGamePacketListener;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;

import static me.aleksilassila.litematica.printer.bedrock.BedrockEngine.*;

public class NetworkUtils {
    public static void sendPacket(Packet<?> packet) {
        if (packet == null || !gameVariableIsValid()) return;
        ClientPacketListener connection = minecraft.getConnection();
        if (connection != null) {
            connection.send(packet);
        }
    }

    public static void sendPacket(PredictiveAction packetCreator) {
        if (packetCreator == null || !gameVariableIsValid()) return;
        if (level instanceof SequenceExtension sequenceExtension) {
            int currentSequence = sequenceExtension.litematica_printer_bedrock$getSequence();
            Packet<ServerGamePacketListener> packet = packetCreator.predict(currentSequence);
            NetworkUtils.sendPacket(packet);
        }
    }

    public interface SequenceExtension {
        default int litematica_printer_bedrock$getSequence() {
            return 0;
        }
    }
}
