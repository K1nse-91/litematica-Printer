package me.aleksilassila.litematica.printer.gui;

import com.google.common.collect.ImmutableList;
import fi.dy.masa.malilib.config.IConfigBase;
import fi.dy.masa.malilib.gui.GuiBase;
import fi.dy.masa.malilib.gui.GuiConfigsBase;
import fi.dy.masa.malilib.render.GuiContext;
import me.aleksilassila.litematica.printer.Reference;
import me.aleksilassila.litematica.printer.config.Configs;
import me.aleksilassila.litematica.printer.config.ConfigLoadGuard;
import me.aleksilassila.litematica.printer.config.Configs.Page;
import me.aleksilassila.litematica.printer.mixin_extension.ConfigExtension;
import me.aleksilassila.litematica.printer.utils.MessageUtils;
import me.aleksilassila.litematica.printer.utils.ModReleaseInfo;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.BooleanSupplier;

public class ConfigUi extends GuiConfigsBase {
    private static final int LEFT = 10;
    private static final int TAB_Y = 28;
    private static final int FIRST_LIST_Y = 56;
    private static Page activePage = Page.GENERAL;
    private boolean refreshPending;

    public ConfigUi(@Nullable Screen parent) {
        super(LEFT, FIRST_LIST_Y, Reference.MOD_ID, parent,
                MessageUtils.translatable("litematica_printer.gui.config.title",
                        Reference.MOD_NAME, ModReleaseInfo.versionName()).getString());
    }

    public ConfigUi() {
        //#if MC >= 260200
        //$$ this(Minecraft.getInstance().gui.screen());
        //#else
        this(Minecraft.getInstance().screen);
        //#endif
    }

    public static void refresh() {
        if (ConfigLoadGuard.isLoading()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) {
            return;
        }
        //#if MC >= 260200
        //$$ if (mc.gui != null && mc.gui.screen() instanceof ConfigUi gui) {
        //#else
        if (mc.screen instanceof ConfigUi gui) {
        //#endif
            // Config buttons are still handling the click that changed the visibility.
            gui.refreshPending = true;
        }
    }

    @Override
    public void initGui() {
        refreshPending = false;
        super.initGui();
        int x = LEFT;
        int y = TAB_Y;
        for (Page page : Page.values()) {
            String title = page.getI18n().getConfigName().getString();
            String description = page.getI18n().getConfigDesc().getString();
            StyledTextButton button = new StyledTextButton(x, y, Math.min(this.width-LEFT*2, this.font.width(StyledTextButton.stripColorCodes(title))+16), title, description);
            if (x > LEFT && x + button.getWidth() > this.width - LEFT) {
                x = LEFT;
                y += 22;
                button = new StyledTextButton(x, y, Math.min(this.width-LEFT*2, this.font.width(StyledTextButton.stripColorCodes(title))+16), title, description);
            }
            button.setEnabled(page != activePage);
            addButton(button, (source, mouseButton) -> {
                activePage = page;
                rebuildList(0);
            });
            x += button.getWidth() + 2;
        }

        if (activePage == Page.RENDER) {
            String label = MessageUtils.translatable("litematica_printer.gui.hud.preview").getString();
            int previewWidth = Math.min(this.width-LEFT*2, this.font.width(StyledTextButton.stripColorCodes(label))+16);
            StyledTextButton preview = new StyledTextButton(x, y, previewWidth, label);
            if (x > LEFT && x + preview.getWidth() > this.width - LEFT) {
                y += 22;
                preview = new StyledTextButton(LEFT, y, previewWidth, label);
            }
            addButton(preview, (source, mouseButton) -> GuiBase.openGui(new HudPreviewScreen(this)));
        }

        int listY = y + 28;
        if (getListY() != listY) {
            int scroll = getListWidget().getScrollbar().getValue();
            setListPosition(LEFT, listY);
            clearOptions();
            reCreateListWidget();
            getListWidget().initGui();
            getListWidget().getScrollbar().setValue(scroll);
        }
    }

    @Override
    protected int getBrowserHeight() {
        return Math.max(24, super.getBrowserHeight() - (getListY() - FIRST_LIST_Y));
    }

    private void rebuildList(int scroll) {
        clearOptions();
        // Retain malilib's search widget and keybind filter when visibility changes.
        initGui();
        getListWidget().refreshEntries();
        getListWidget().getScrollbar().setValue(scroll);
    }

    @Override
    public void drawContents(GuiContext context, int mouseX, int mouseY, float partialTicks) {
        ConfigLoadGuard.flushPendingCallbacks();
        if (refreshPending) {
            rebuildList(getListWidget().getScrollbar().getValue());
        }
        super.drawContents(context, mouseX, mouseY, partialTicks);
    }

    static Page currentPage() {return activePage;}

    @Override
    protected fi.dy.masa.malilib.gui.widgets.WidgetListConfigOptions createListWidget(int x,int y) {
        return new GroupedConfigList(x,y,getBrowserWidth(),getBrowserHeight(),getConfigWidth(),useKeybindSearch(),this);
    }

    @Override
    public List<ConfigOptionWrapper> getConfigs() {
        ImmutableList.Builder<ConfigOptionWrapper> builder = ImmutableList.builder();
        for (IConfigBase config : Configs.getPageOptions(activePage)) {
            BooleanSupplier visible = config instanceof ConfigExtension extension
                    ? extension.litematica_printer$getVisible() : null;
            if (visible == null || visible.getAsBoolean()) {
                builder.add(new ConfigOptionWrapper(config));
            }
        }
        return builder.build();
    }
}
