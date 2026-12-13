package me.aleksilassila.litematica.printer.mixin.printer.mc;

import fi.dy.masa.malilib.render.GuiContext;
import me.aleksilassila.litematica.printer.gui.PrinterHud;
import me.aleksilassila.litematica.printer.gui.HudPreviewScreen;
import me.aleksilassila.litematica.printer.utils.MessageUtils;
import me.aleksilassila.litematica.printer.config.Configs;
import me.aleksilassila.litematica.printer.go.GhastRideState;
import me.aleksilassila.litematica.printer.utils.ConfigUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;


//#if MC <= 11904
//$$import com.mojang.blaze3d.vertex.PoseStack;
//#elseif MC > 12006
import net.minecraft.client.DeltaTracker;
//#endif

/**
 * HUD渲染Mixin，负责打印器调试信息和进度条的绘制
 */
//#if MC >= 260200
//$$ @Mixin(net.minecraft.client.gui.Hud.class) // 26.2 起 HUD 渲染从 Gui 迁移到 Hud
//#else
@Mixin(Gui.class)
//#endif
public abstract class MixinGui {
    // @formatter:off
    //#if MC >= 260100
    //$$ @Inject(method = "extractHotbarAndDecorations", at = @At("TAIL"))
    //#else
    @Inject(method = "renderItemHotbar", at = @At("TAIL"))
    //#endif

    //#if MC > 12006
    private void hookRenderItemHotbar(GuiGraphics guiGraphics, DeltaTracker deltaTracker, CallbackInfo ci) {
    //#elseif MC >= 12006
    //$$ private void hookRenderItemHotbar(GuiGraphics guiGraphics, float f, CallbackInfo ci) {
    //#elseif MC > 11904 && MC < 12006
    //$$ private void hookRenderItemHotbar(float f, GuiGraphics guiGraphics, CallbackInfo ci) {
    //#else
    //$$ private void hookRenderItemHotbar(float f, PoseStack poseStack, CallbackInfo ci) {
    //#endif
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.player.isSpectator() || !ConfigUtils.isPrinterEnable()) {
            return;
        }

        if (Configs.Core.RENDER_HUD.getBooleanValue()) {
            //#if MC >= 12111
            // The preview screen owns the sole HUD card while it is open.
            //#if MC >= 260200
            //$$ boolean previewOpen = mc.gui != null && mc.gui.screen() instanceof HudPreviewScreen;
            //#else
            boolean previewOpen = mc.screen instanceof HudPreviewScreen;
            //#endif
            if (!previewOpen) {
                PrinterHud.draw(GuiContext.fromGuiGraphics(guiGraphics), mc.getWindow().getGuiScaledWidth(),
                        mc.getWindow().getGuiScaledHeight(), false);
            }
            //#endif
            showGhastHint();
        }
    }
    // @formatter:on

    @Unique
    private void showGhastHint() {
        // 乐魂寻路：骑乘状态不满足时改走动作栏提示（与「暴饮暴食」同一位置，快捷栏上方）。
        // 仅在 打印机打印模式 + 扫描自动寻路 + 乐魂寻路 三者同时开启时提示；
        // 动作栏约 2 秒淡出，每 ~1.9 秒重置一次使其近似常驻，文案变化时立即刷新
        if (Configs.Go.GHAST_PATHFIND.getBooleanValue()
                && Configs.Go.PRINT_SCAN_AUTOWALK.getBooleanValue()
                && ConfigUtils.isPrintModeActive()) {
            String ghastHint = ghastHint();
            long nowMs = System.currentTimeMillis();
            if (ghastHint != null
                    && (!ghastHint.equals(lastGhastHint) || nowMs >= ghastHintRefreshAt)) {
                lastGhastHint = ghastHint;
                ghastHintRefreshAt = nowMs + GHAST_HINT_REFRESH_MS;
                MessageUtils.setOverlayMessage(ghastHint);
            }
        } else {
            lastGhastHint = null; // 条件不满足：清除记录，下次满足立即提示
        }
    }

    /** 动作栏提示的重置间隔（毫秒）：略短于原版 2 秒淡出，防文字闪断 */
    @Unique
    private static final long GHAST_HINT_REFRESH_MS = 1900L;
    /** 上一次设置的动作栏提示文案（变化即立即刷新） */
    @Unique
    private static String lastGhastHint;
    /** 下一次动作栏提示重置时刻（毫秒，System.currentTimeMillis 基准） */
    @Unique
    private static long ghastHintRefreshAt;

    /**
     * 乐魂寻路的骑乘状态提示文案；可操控时返回 null。
     * 每种"不可操控"的原因各对应一条提示（未骑 / 非第一上鞍者 / 未装备挽具 / 被站立占用）。
     */
    @Unique
    private String ghastHint() {
        GhastRideState.Status status = GhastRideState.check(Minecraft.getInstance().player);
        String key = switch (status) {
            case NOT_RIDING -> "notRiding";
            case NOT_CONTROLLER -> "notController";
            case NO_HARNESS -> "noHarness";
            case STILL_TIMEOUT -> "occupied";
            case OK -> null;
        };
        return key == null ? null : MessageUtils.translatable("litematica_printer.hud.ghast." + key).getString();
    }
}
