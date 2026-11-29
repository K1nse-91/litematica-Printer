package me.K1nse_.litematica.printer;

import fi.dy.masa.malilib.event.InitializationHandler;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.ModInitializer;

public class LitematicaPrinterMod implements ModInitializer, ClientModInitializer {
    @Override
    public void onInitialize() {
    }

    @Override
    public void onInitializeClient() {
        InitializationHandler.getInstance().registerInitializationHandler(new InitHandler());
        //#if MC >= 260100
        // 自动寻路客户端命令 /go（移植自 EMT）
        me.K1nse_.litematica.printer.go.GoCommand.register();
        // 内置 Servux 容器同步通道
        me.K1nse_.litematica.printer.utils.servux.ServuxContainerSync.register();
        // 内置投影容器模式（合并自 projection-containers）
        me.K1nse_.litematica.printer.containerscan.ContainerScanClient.init();
        //#endif
    }
}
