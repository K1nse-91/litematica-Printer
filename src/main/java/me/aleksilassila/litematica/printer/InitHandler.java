package me.aleksilassila.litematica.printer;

import fi.dy.masa.malilib.config.IConfigBase;
import fi.dy.masa.malilib.interfaces.IInitializationHandler;
import fi.dy.masa.malilib.interfaces.IValueChangeCallback;
import me.aleksilassila.litematica.printer.bedrock.ExternalMiner;
import me.aleksilassila.litematica.printer.bedrock.task.TaskManager;
import me.aleksilassila.litematica.printer.handler.ClientPlayerTickManager;
import me.aleksilassila.litematica.printer.utils.ConfigUtils;
import me.aleksilassila.litematica.printer.config.Configs;
import me.aleksilassila.litematica.printer.config.ConfigLoadGuard;
import me.aleksilassila.litematica.printer.enums.PrintModeType;
import me.aleksilassila.litematica.printer.printer.ActionManager;
import me.aleksilassila.litematica.printer.printer.zxy.utils.HighlightBlockRenderer;
import me.aleksilassila.litematica.printer.utils.MessageUtils;

import java.util.function.Consumer;

import static me.aleksilassila.litematica.printer.config.Configs.*;

public class InitHandler implements IInitializationHandler {
    @Override
    public void registerModHandlers() {
        Configs.init();
        initConfigCallback();
        ConfigLoadGuard.activateCallbacks();
        HighlightBlockRenderer.init();  // 高亮显示方块渲染器
        me.aleksilassila.litematica.printer.printer.verifier.PendingChunkRenderer.init(); // 验证器待验证区块标记
        me.aleksilassila.litematica.printer.printer.verifier.VerifierRegistry.init(); // 验证器跨维度注册表（断线清理）
    }

    private void initConfigCallback() {
        Hotkeys.CLOSE_ALL_MODE.getKeybind().setCallback((action, keybind) -> {
            if (keybind.isKeybindHeld()) {
                Core.MINE.setBooleanValue(false);
                Core.TRENCH.setBooleanValue(false);
                Core.FLUID.setBooleanValue(false);
                Core.WORK_SWITCH.setBooleanValue(false);
                Core.WORK_MODE_TYPE.setOptionListValue(PrintModeType.PRINTER);
                MessageUtils.setOverlayMessage(MessageUtils.nullToEmpty("已关闭全部模式"));
            }
            return true;
        });

        // 工作开关
        Core.WORK_SWITCH.setValueChangeCallback(guardedCallback(b -> {
            if (!b.getBooleanValue()) {
                me.aleksilassila.litematica.printer.printer.FluidPourTracker.clear();
                ActionManager.INSTANCE.clearQueue();
                ClientPlayerTickManager.GUI.resetHud();
                stopBedrockEngine();
                me.aleksilassila.litematica.printer.printer.zxy.inventory.InventoryUtils.clearPendingQuickShulkerDemands();
            }
        }));

        Core.PRINT.setValueChangeCallback(guardedCallback(b -> {
            if (!b.getBooleanValue()) me.aleksilassila.litematica.printer.printer.FluidPourTracker.clear();
        }));

        Core.QUICK_SHULKER.setValueChangeCallback(guardedCallback(b -> {
            if (!b.getBooleanValue()) {
                me.aleksilassila.litematica.printer.printer.zxy.inventory.InventoryUtils.clearPendingQuickShulkerDemands();
            }
        }));

        Core.RENDER_HUD.setValueChangeCallback(guardedCallback(config -> {
            if (!config.getBooleanValue()) {
                ClientPlayerTickManager.GUI.resetHud();
            }
        }));
        Core.WORK_MODE_TYPE.setValueChangeCallback(guardedCallback(config -> stopInactiveBedrockEngine()));
        Core.WORK_MODE.setValueChangeCallback(guardedCallback(config -> stopInactiveBedrockEngine()));
        Hotkeys.BEDROCK.setValueChangeCallback(guardedCallback(config -> stopInactiveBedrockEngine()));
        Special.TAKE_IT_OUT_REFILL.setValueChangeCallback(guardedCallback(config -> {
            if (!config.getBooleanValue()) {
                me.aleksilassila.litematica.printer.utils.TakeItOutCompat.reset();
            }
        }));
    }

    private static <T extends IConfigBase> IValueChangeCallback<T> guardedCallback(Consumer<T> callback) {
        return ConfigLoadGuard.guard(callback)::accept;
    }

    private static void stopInactiveBedrockEngine() {
        if (!ConfigUtils.isPrintMode()) me.aleksilassila.litematica.printer.printer.FluidPourTracker.clear();
        if (!ConfigUtils.isBedrockMode()) {
            stopBedrockEngine();
        }
    }

    /** 停止内置破基岩引擎并清空任务，恢复引擎自身"手动点击"入口（原外部模组桥接的清理逻辑） */
    public static void stopBedrockEngine() {
        ExternalMiner.stop();
        ClientPlayerTickManager.BEDROCK.resetSession();
        stopBundledBedrockEngine();
    }

    public static void stopBundledBedrockEngine() {
        TaskManager engine = TaskManager.getInstance();
        if (engine.isRunning()) {
            // 收尾清理：把残留的引擎部件（活塞/火把/黏液块）打掉再清任务，
            // 否则"目标已破、部件残留"的活塞会一直留在场上
            me.aleksilassila.litematica.printer.bedrock.task.TaskManager.cleanupDroppedPieces();
            engine.setRunning(false, false);
            engine.removeAll(false);
            engine.setBedrockMinerFeatureEnable(true);
        }
        // 显式复位转头伪装：引擎停转后 LocalPlayerMixin 不再驱动 TaskManager.tick，
        // 内部的 20gt 自动复位随之停摆，残留的 ActionManager.look 需在此确定性清除
        // （换维度路径 ActionManager.resetRuntime 也会清通道，此处双保险并清引擎内部标志）
        if (me.aleksilassila.litematica.printer.bedrock.BedrockEngine.player != null
                && me.aleksilassila.litematica.printer.bedrock.task.TaskLookManager.INSTANCE.isModify()) {
            me.aleksilassila.litematica.printer.bedrock.task.TaskLookManager.INSTANCE.reset();
        }
    }
}
