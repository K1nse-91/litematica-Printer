package me.aleksilassila.litematica.printer.gui;

import fi.dy.masa.malilib.config.ConfigManager;
import fi.dy.masa.malilib.gui.GuiBase;
import fi.dy.masa.malilib.render.GuiContext;
import me.aleksilassila.litematica.printer.Reference;
import me.aleksilassila.litematica.printer.config.Configs;
import me.aleksilassila.litematica.printer.enums.HudStyleType;
import me.aleksilassila.litematica.printer.utils.MessageUtils;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import org.jetbrains.annotations.Nullable;

public final class HudPreviewScreen extends GuiBase {
    private PrinterHud.Bounds bounds = new PrinterHud.Bounds(0, 0, 0, 0);
    private double grabX;
    private double grabY;
    private boolean dragging;
    private UiLayout.Box[] styleButtons = new UiLayout.Box[0];

    public HudPreviewScreen(@Nullable Screen parent) {
        this.title = MessageUtils.translatable("litematica_printer.gui.hud.preview").getString();
        setParent(parent);
    }

    @Override
    protected void drawScreenBackground(GuiContext ctx,int mouseX,int mouseY) {
        ctx.fill(0,0,getScreenWidth(),getScreenHeight(),0x18000000);
    }

    @Override
    protected void drawContents(GuiContext ctx, int mouseX, int mouseY, float partialTicks) {
        int width = getScreenWidth();
        int height = getScreenHeight();
        bounds = PrinterHud.draw(ctx, width, height, true);
        String help = MessageUtils.translatable("litematica_printer.gui.hud.dragHint").getString();
        int barY = bounds.y()+bounds.height() >= height-52 && bounds.y()>52 ? 8 : Math.max(0,height-48);
        styleButtons = new UiLayout.Box[HudStyleType.values().length];
        int available = Math.max(3,width-16), gap = width >= 96 ? 4 : 0;
        int buttonWidth = Math.max(1,(available-gap*2)/3);
        for (HudStyleType style : HudStyleType.values()) {
            UiLayout.Box b = new UiLayout.Box(8+style.ordinal()*(buttonWidth+gap),barY,buttonWidth,20);
            styleButtons[style.ordinal()] = b;
            boolean selected = Configs.Core.RENDER_HUD_STYLE.getOptionListValue() == style;
            boolean hovered = b.contains(mouseX,mouseY);
            Glass.rect(ctx,b.x(),b.y(),b.w(),b.h(),4,selected?0x48FFFFFF:hovered?0x30FFFFFF:0x18FFFFFF);
            Glass.ring(ctx,b.x(),b.y(),b.w(),b.h(),4,selected?0xA0FFFFFF:0x48FFFFFF);
            String label = Glass.fit(ctx,style.getDisplayName(),Math.max(0,b.w()-8));
            ctx.drawString(ctx.fontRenderer(),label,b.x()+(b.w()-ctx.fontRenderer().width(label))/2,b.y()+6,0xFFFFFFFF,true);
        }
        UiLayout.Box hint = new UiLayout.Box(8,barY+22,Math.max(1,width-16),20);
        String clipped = Glass.fit(ctx,help,hint.w());
        ctx.drawString(ctx.fontRenderer(),clipped,hint.x()+(hint.w()-ctx.fontRenderer().width(clipped))/2,
                hint.y()+6,0xFFE8F0F4,true);
    }

    @Override
    public boolean onMouseClicked(MouseButtonEvent event, boolean doubleClick) {
        //#if MC >= 260300
        //$$ boolean leftButton = event.input() == 1;
        //#else
        boolean leftButton = event.button() == 0;
        //#endif
        if (leftButton) {
            for (HudStyleType style : HudStyleType.values()) {
                if (style.ordinal() < styleButtons.length && styleButtons[style.ordinal()].contains(event.x(),event.y())) {
                    saveDrag();
                    Configs.Core.RENDER_HUD_STYLE.setOptionListValue(style);
                    ConfigManager.getInstance().onConfigsChanged(Reference.MOD_ID);
                    return true;
                }
            }
        }
        if (leftButton && bounds.contains(event.x(), event.y())) {
            grabX = event.x() - bounds.x();
            grabY = event.y() - bounds.y();
            dragging = true;
            return true;
        }
        return super.onMouseClicked(event, doubleClick);
    }

    @Override
    public boolean onMouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (!dragging) {
            return super.onMouseDragged(event, dx, dy);
        }
        int x = Math.clamp((int) Math.round(event.x() - grabX), 0, Math.max(0, getScreenWidth() - bounds.width()));
        int y = Math.clamp((int) Math.round(event.y() - grabY), 0, Math.max(0, getScreenHeight() - bounds.height()));
        Configs.Core.RENDER_HUD_X.setIntegerValue(x);
        Configs.Core.RENDER_HUD_Y.setIntegerValue(y);
        return true;
    }

    @Override
    public boolean onMouseReleased(MouseButtonEvent event) {
        if (saveDrag()) {
            return true;
        }
        return super.onMouseReleased(event);
    }

    @Override
    public void closeGui(boolean showParent) {
        saveDrag();
        super.closeGui(showParent);
    }

    private boolean saveDrag() {
        if (!dragging) {
            return false;
        }
        dragging = false;
        ConfigManager.getInstance().onConfigsChanged(Reference.MOD_ID);
        return true;
    }
}
