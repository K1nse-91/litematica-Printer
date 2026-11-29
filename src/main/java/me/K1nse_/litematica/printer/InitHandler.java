package me.K1nse_.litematica.printer;

import fi.dy.masa.malilib.interfaces.IInitializationHandler;
import me.K1nse_.litematica.printer.gui.ConfigUi;
import me.K1nse_.litematica.printer.config.Configs;
import me.K1nse_.litematica.printer.enums.PrintModeType;
import me.K1nse_.litematica.printer.handler.ClientPlayerTickManager;
import me.K1nse_.litematica.printer.handler.handlers.bedrock.BedrockController;
import me.K1nse_.litematica.printer.printer.zxy.utils.HighlightBlockRenderer;
import me.K1nse_.litematica.printer.printer.verifier.VerifierRegistry;
import me.K1nse_.litematica.printer.utils.minecraft.MessageUtils;

import static me.K1nse_.litematica.printer.config.Configs.*;

public class InitHandler implements IInitializationHandler {
    private static void initModConfig() {
    }

    @Override
    public void registerModHandlers() {
        Configs.init();
        initModConfig();
        initConfigCallback();
        HighlightBlockRenderer.init();  // 高亮显示方块渲染器
        // 优化校验器（移植自 EMT）：异步分区校验 + 待渲染区块 + 断线清理
                VerifierRegistry.init();
    }

    private void initConfigCallback() {
        Hotkeys.CLOSE_ALL_MODE.getKeybind().setCallback((action, keybind) -> {
            if (keybind.isKeybindHeld()) {
                Core.MINE.setBooleanValue(false);
                Core.FLUID.setBooleanValue(false);
                Core.WORK_SWITCH.setBooleanValue(false);
                Core.WORK_MODE_TYPE.setOptionListValue(PrintModeType.PRINTER);
                MessageUtils.setOverlayMessage(I18n.CLOSE_ALL_MODE_NOTICE.getName());
            }
            return true;
        });

        // 工作开关
        Core.WORK_SWITCH.setValueChangeCallback(b -> {
            if (!b.getBooleanValue()) {
                ClientPlayerTickManager.resetRuntime("work_switch_off");
            }
        });

        // 切换模式时, 关闭破基岩
        Core.WORK_MODE_TYPE.setValueChangeCallback(b -> {
            if (!b.getOptionListValue().equals(PrintModeType.BEDROCK)) {
                BedrockController.reset();
            }
        });

        // 特殊设置时，自动刷新界面
        Core.WORK_MODE.setValueChangeCallback(b -> ConfigUi.refresh());
        Print.FILL_COMPOSTER.setValueChangeCallback(b -> ConfigUi.refresh());
        Break.BREAK_LIMITER.setValueChangeCallback(b -> ConfigUi.refresh());
        Break.BREAK_LIMIT.setValueChangeCallback(b -> ConfigUi.refresh());
        Mine.EXCAVATE_LIMITER.setValueChangeCallback(b -> ConfigUi.refresh());
        Mine.EXCAVATE_LIMIT.setValueChangeCallback(b -> ConfigUi.refresh());
        Fill.FILL_BLOCK_MODE.setValueChangeCallback(b -> ConfigUi.refresh());
        Core.LAG_CHECK.setValueChangeCallback(b -> ConfigUi.refresh());
        Core.RENDER_HUD.setValueChangeCallback(b -> ConfigUi.refresh());
        Configs.Placement.RTT_ADAPTIVE_INTERVAL.setValueChangeCallback(b -> ConfigUi.refresh());
        //#if MC >= 260100
        Special.CONTAINER_SCAN.setValueChangeCallback(b -> me.K1nse_.litematica.printer.containerscan.ContainerScanClient.onToggleChanged(b.getBooleanValue()));
        //#endif
    }
}
