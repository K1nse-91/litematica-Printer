/*
 * 缝合自 bunnyi116/fabric-bedrock-miner（原类：com.github.bunnyi116.bedrockminer.BedrockMiner）
 * 源仓库：https://github.com/bunnyi116/fabric-bedrock-miner （GPL-3.0）
 * 本文件为衍生作品，随本项目以 AGPL-3.0 整体发布（GPL-3.0 §13 允许并入 AGPL-3.0 组合作品）。
 * 改动：去除 ModInitializer/指令注册/开发包依赖；dev.Context 的 tick 计数器并入本类。
 */
package me.aleksilassila.litematica.printer.bedrock;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.HitResult;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class BedrockEngine {
    public static final String MOD_NAME = "Bedrock Engine (embedded)";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_NAME);
    /** 每 tick +1（原 dev.Context 的 tick 计数，由 GameModeTickCounterMixin 驱动） */
    public static volatile int contextTicks;

    // 常用游戏变量(通过 mixin 从 MultiPlayerGameMode 更新)
    public static Minecraft minecraft;
    public static ClientLevel level;
    public static LocalPlayer player;
    public static Inventory playerInventory;
    public static @Nullable HitResult hitResult;
    public static ClientPacketListener connection;
    public static MultiPlayerGameMode gameMode;
    public static GameType gameType;

    public static void initGameVariable() {
        Minecraft mc = Minecraft.getInstance();
        BedrockEngine.minecraft = mc;
        if (mc == null) {
            level = null; player = null; playerInventory = null; hitResult = null;
            connection = null; gameMode = null; gameType = null;
            return;
        }
        BedrockEngine.level = mc.level;
        BedrockEngine.player = mc.player;
        BedrockEngine.playerInventory = mc.player == null ? null : mc.player.getInventory();
        BedrockEngine.hitResult = mc.hitResult;
        BedrockEngine.connection = mc.getConnection();
        BedrockEngine.gameMode = mc.gameMode;
        BedrockEngine.gameType = mc.gameMode == null ? null : mc.gameMode.getPlayerMode();
    }

    public static boolean gameVariableIsValid() {
        return minecraft != null
                && level != null
                && player != null
                && connection != null
                && gameMode != null && gameType != null && playerInventory != null
                && minecraft == Minecraft.getInstance()
                && level == minecraft.level && player == minecraft.player
                && gameMode == minecraft.gameMode && connection == minecraft.getConnection();
    }
}
