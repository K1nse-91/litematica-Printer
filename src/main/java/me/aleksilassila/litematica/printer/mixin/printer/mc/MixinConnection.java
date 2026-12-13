package me.aleksilassila.litematica.printer.mixin.printer.mc;

import me.aleksilassila.litematica.printer.config.Configs;
import me.aleksilassila.litematica.printer.handler.ClientPlayerTickManager;
import me.aleksilassila.litematica.printer.printer.zxy.inventory.InventoryUtils;
import me.aleksilassila.litematica.printer.utils.ConfigUtils;
import net.minecraft.client.Minecraft;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Environment(EnvType.CLIENT)
@Mixin(Connection.class)
public class MixinConnection {
    @Inject(method = "genericsFtw", at = @At("HEAD"), require = 1)
    private static void hookGenericsFtw(Packet<?> packet, PacketListener listener, CallbackInfo ci) {
        if (ConfigUtils.isPrinterEnable()) {
            ClientPlayerTickManager.setPacketTick(0);   // 用于延迟检测
        }
    }

    @Inject(method = "disconnect*", at = {@At("HEAD")})
    public void disconnect(Component ignored, CallbackInfo ci) {
        // 断线可能由 netty IO 线程触发（ReadTimeout 超时、解包异常等在 IO 线程内调 disconnect），
        // 而 resetRuntimeState 涉及大量仅主线程访问的集合（破坏队列/破基岩引擎任务表/打印簿记），
        // 必须调度回主线程执行，否则主线程 tick 与 IO 线程清理并发修改（CME/状态撕裂）。
        try {
            Minecraft.getInstance().execute(() -> {
                InventoryUtils.resetRuntimeState();
                // 断线时统一复位：原先只清打印状态机，破坏队列/重试簿记/寻路等残留坐标状态一并清掉
                ClientPlayerTickManager.resetRuntimeState();
                ConfigUtils.resetAutoEnableSession();
                if (Configs.Core.AUTO_DISABLE_PRINTER.getBooleanValue() && Configs.Core.WORK_SWITCH.getBooleanValue()) {
                    Configs.Core.WORK_SWITCH.setBooleanValue(false);
                }
            });
        } catch (Exception e) {
            // 客户端正在关闭时主线程队列可能拒绝新任务；此时进程即将退出，无需清理
        }
    }
}
