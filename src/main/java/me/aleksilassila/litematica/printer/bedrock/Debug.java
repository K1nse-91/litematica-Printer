/*
 * 缝合自 bunnyi116/fabric-bedrock-miner（原类：com.github.bunnyi116.bedrockminer.Debug）
 * 改动：debug 开关改读打印机的「核心-调试输出」配置（原为引擎自身 config.debug）。
 */
package me.aleksilassila.litematica.printer.bedrock;

import me.aleksilassila.litematica.printer.config.Configs;

public class Debug {
    public static void alwaysWrite(String var1, Object... var2) {
        BedrockEngine.LOGGER.info(var1, var2);
    }

    public static void alwaysWrite(Object obj) {
        BedrockEngine.LOGGER.info(obj.toString());
    }

    public static void alwaysWrite() {
        alwaysWrite("");
    }

    /** 调试开关状态（缝合改动 L3：热路径先查开关再做字符串格式化） */
    public static boolean isEnabled() {
        return Configs.Core.DEBUG_OUTPUT.getBooleanValue();
    }

    public static void write(String var1, Object... var2) {
        if (Configs.Core.DEBUG_OUTPUT.getBooleanValue()) {
            BedrockEngine.LOGGER.info(var1, var2);
        }
    }

    public static void write(Object obj) {
        if (Configs.Core.DEBUG_OUTPUT.getBooleanValue()) {
            BedrockEngine.LOGGER.info(obj.toString());
        }
    }

    public static void write() {
        write("");
    }
}
