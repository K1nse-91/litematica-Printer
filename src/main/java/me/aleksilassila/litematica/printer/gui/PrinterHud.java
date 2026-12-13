package me.aleksilassila.litematica.printer.gui;

import fi.dy.masa.malilib.render.GuiContext;
import me.aleksilassila.litematica.printer.Reference;
import me.aleksilassila.litematica.printer.config.Configs;
import me.aleksilassila.litematica.printer.enums.PrintModeType;
import me.aleksilassila.litematica.printer.enums.HudStyleType;
import me.aleksilassila.litematica.printer.handler.ClientPlayerTickManager;
import me.aleksilassila.litematica.printer.handler.handlers.GuiHandler;
import me.aleksilassila.litematica.printer.utils.ConfigUtils;
import me.aleksilassila.litematica.printer.utils.MessageUtils;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class PrinterHud {
    private enum Ink { TITLE, SECONDARY, WARNING }

    private PrinterHud() {
    }

    public record Bounds(int x, int y, int width, int height) {
        public boolean contains(double mouseX, double mouseY) {
            return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
        }
    }

    private record Row(String text, Ink ink, double bar) {
    }

    public static Bounds draw(GuiContext ctx, int screenWidth, int screenHeight, boolean preview) {
        // Use the same live snapshot for every active mode in both render entry points.
        List<Row> rows = ConfigUtils.isPrinterEnable() ? liveRows() : List.of();
        if (preview && rows.isEmpty()) {
            rows = previewRows();
        }
        if (rows.isEmpty()) {
            return new Bounds(0, 0, 0, 0);
        }
        var font = ctx.fontRenderer();
        HudStyleType style = (HudStyleType) Configs.Core.RENDER_HUD_STYLE.getOptionListValue();
        int pad = style.padding, lineHeight = style.lineHeight;
        int marker = style == HudStyleType.CLEAR_VEIL ? 6 : 0;
        int split = -1;
        if (style == HudStyleType.SOFT_CLOUD) {
            for (int i = 0; i < rows.size(); i++) {
                if (rows.get(i).ink() == Ink.SECONDARY) {split = i; break;}
            }
        }
        int contentWidth = rows.stream().mapToInt(row -> font.width(row.text())).max().orElse(80) + pad * 2 + marker;
        int contentHeight = pad * 2 + (split >= 0 ? 7 : 0);
        for (Row row : rows) {
            contentHeight += lineHeight + (row.bar() >= 0 ? 5 : 0);
        }
        float scale = Configs.Core.RENDER_HUD_SCALE.getIntegerValue() / 100.0F;
        scale = Math.max(0.001F, Math.min(scale, Math.min(
                (screenWidth - 4F) / contentWidth, (screenHeight - 4F) / contentHeight)));
        int scaledWidth = Math.round(contentWidth * scale);
        int scaledHeight = Math.round(contentHeight * scale);
        int x = Math.clamp(Configs.Core.RENDER_HUD_X.getIntegerValue(), 0, Math.max(0, screenWidth - scaledWidth));
        int y = Math.clamp(Configs.Core.RENDER_HUD_Y.getIntegerValue(), 0, Math.max(0, screenHeight - scaledHeight));

        var pose = ctx.getGuiGraphics().pose();
        pose.pushMatrix();
        try {
            pose.translate(x, y);
            pose.scale(scale, scale);
            Glass.hudPanel(ctx, new UiLayout.Box(0,0,contentWidth,contentHeight), style);
            int lineY = pad;
            for (int index = 0; index < rows.size(); index++) {
                Row row = rows.get(index);
                if (index == split) {
                    ctx.fill(pad,lineY+1,contentWidth-pad,lineY+2,0x30FFFFFF);
                    lineY += 7;
                }
                int color = switch(row.ink()) {
                    case TITLE -> HudStyleType.TITLE;
                    case SECONDARY -> style == HudStyleType.CLEAR_VEIL ? HudStyleType.TITLE : HudStyleType.SECONDARY;
                    case WARNING -> HudStyleType.WARNING;
                };
                if (marker > 0 && row.ink() == Ink.TITLE) {
                    ctx.fill(pad,lineY,pad+2,lineY+8,0xC0C7F3EB);
                }
                ctx.drawString(font, row.text(), pad+marker, lineY, color, true);
                lineY += lineHeight;
                if (row.bar() >= 0) {
                    int barX = pad+marker, barWidth = contentWidth-pad-barX;
                    ctx.fill(barX,lineY,barX+barWidth,lineY+2,style.track);
                    int fill = (int) Math.round(barWidth * Math.clamp(row.bar(), 0, 1));
                    if (fill > 0) ctx.fill(barX,lineY,barX+fill,lineY+2,style.progress);
                    lineY += 5;
                }
            }
        } finally {
            pose.popMatrix();
        }
        return new Bounds(x, y, scaledWidth, scaledHeight);
    }

    private static List<Row> liveRows() {
        var level = Reference.MINECRAFT.level;
        if (level == null) {
            return List.of();
        }
        List<PrintModeType> active = new ArrayList<>();
        if (ConfigUtils.isPrintMode()) active.add(PrintModeType.PRINTER);
        if (ConfigUtils.isMineMode()) active.add(PrintModeType.MINE);
        if (ConfigUtils.isTrenchMode()) active.add(PrintModeType.TRENCH);
        if (ConfigUtils.isFillMode()) active.add(PrintModeType.FILL);
        if (ConfigUtils.isFluidMode()) active.add(PrintModeType.FLUID);
        if (ConfigUtils.isBedrockMode()) active.add(PrintModeType.BEDROCK);
        if (active.isEmpty()) {
            return List.of();
        }

        GuiHandler gui = ClientPlayerTickManager.GUI;
        long tick = level.getGameTime();
        long elapsed = 0;
        long remaining = 0;
        double rate = 0;
        List<Row> rows = new ArrayList<>();
        if (Configs.Core.LAG_CHECK.getBooleanValue()
                && ClientPlayerTickManager.getPacketTick() > Configs.Core.LAG_CHECK_MAX.getIntegerValue()) {
            rows.add(new Row(text("waiting"), Ink.WARNING, -1));
        }
        for (PrintModeType mode : active) {
            GuiHandler.Snapshot snapshot;
            if (mode == PrintModeType.BEDROCK) {
                var bedrock = ClientPlayerTickManager.BEDROCK.getProgress(tick);
                double average = bedrock.elapsedTicks() > 0 ? bedrock.completed() * 20.0 / bedrock.elapsedTicks() : 0;
                snapshot = new GuiHandler.Snapshot(bedrock.completed(), bedrock.total(), average, bedrock.elapsedTicks());
            } else {
                snapshot = gui.snapshot(mode, tick);
            }
            rows.add(progressRow(mode, snapshot.finished(), snapshot.total()));
            elapsed = Math.max(elapsed, snapshot.elapsedTicks());
            remaining += Math.max(0, snapshot.total() - snapshot.finished());
            rate += snapshot.rate();
        }

        rows.add(summary(elapsed, remaining, rate));
        appendMaterials(rows, gui.getMaterials(), active.contains(PrintModeType.PRINTER));
        return rows;
    }

    private static Row progressRow(PrintModeType mode, long finished, long total) {
        double progress = total <= 0 ? -1 : (double) finished / total;
        String title = mode.getDisplayName();
        String result = progress < 0 ? text("noTarget", title)
                : text("progress", title, finished, total, Math.round(progress * 100));
        return new Row(result, Ink.TITLE, progress);
    }

    private static Row summary(long elapsed, long remaining, double rate) {
        return new Row(text("timing", String.format(Locale.ROOT, "%.1f", rate), duration(elapsed / 20),
                rate > 0.01D && remaining > 0 ? duration((long) Math.ceil(remaining / rate)) : "—"), Ink.SECONDARY, -1);
    }

    private static void appendMaterials(List<Row> rows, GuiHandler.Materials materials, boolean showMissing) {
        rows.add(new Row(text("stock", materials.blocks(), materials.shulkers()), Ink.SECONDARY, -1));
        if (!showMissing || materials.missing().isEmpty()) {
            return;
        }
        rows.add(new Row(text("missing", materials.missing().size()), Ink.WARNING, -1));
        int displayed = Math.min(4, materials.missing().size());
        for (int i = 0; i < displayed; i++) {
            var missing = materials.missing().get(i);
            rows.add(new Row(text("missingItem", missing.item().getDefaultInstance().getHoverName().getString(),
                    missing.count()), Ink.WARNING, -1));
        }
        if (displayed < materials.missing().size()) {
            rows.add(new Row(text("moreMissing", materials.missing().size() - displayed), Ink.SECONDARY, -1));
        }
    }

    private static List<Row> previewRows() {
        List<Row> rows = new ArrayList<>();
        rows.add(progressRow(PrintModeType.PRINTER, 36, 64));
        rows.add(summary(600, 28, 1.2));
        appendMaterials(rows, new GuiHandler.Materials(96, 2, List.of(new GuiHandler.Missing(Items.STONE, 12))), true);
        return rows;
    }

    private static String duration(long seconds) {
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }

    private static String text(String key, Object... args) {
        return MessageUtils.translatable("litematica_printer.hud." + key, args).getString();
    }
}
