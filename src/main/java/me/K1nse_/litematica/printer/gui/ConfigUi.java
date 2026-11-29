package me.K1nse_.litematica.printer.gui;

import com.google.common.collect.ImmutableList;
import fi.dy.masa.malilib.config.IConfigBase;
import fi.dy.masa.malilib.gui.GuiConfigsBase;
import fi.dy.masa.malilib.gui.button.ButtonBase;
import fi.dy.masa.malilib.gui.button.ButtonGeneric;
import fi.dy.masa.malilib.gui.button.IButtonActionListener;
import me.K1nse_.litematica.printer.I18n;
import me.K1nse_.litematica.printer.Reference;
import me.K1nse_.litematica.printer.mixin_extension.ConfigExtension;
import me.K1nse_.litematica.printer.config.Configs;
import me.K1nse_.litematica.printer.utils.UpdateCheckerUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;

public class ConfigUi extends GuiConfigsBase {
    private static Tab tab = Tab.CORE;
    /** 上次绘制时的可见性签名，用于检测「依赖开关」变化后重建列表 */
    private long lastVisibilitySignature = Long.MIN_VALUE;
    /** 已排队的列表重建，避免在绘制期间直接重建导致首帧空白 */
    private boolean rebuildScheduled;

    public ConfigUi(@Nullable Screen parent) {
        super(10, 50, Reference.MOD_ID, parent, Reference.MOD_NAME + " " + UpdateCheckerUtils.LOCAL_VERSION);
    }

    public ConfigUi() {
        //#if MC > 260100
        //$$ this(Minecraft.getInstance().gui.screen());
        //#else
        this(Minecraft.getInstance().screen);
        //#endif
    }

    public static void refresh() {
        //#if MC > 260100
        //$$ if (Reference.MINECRAFT.gui.screen() instanceof ConfigUi gui) {
        //#else
        if (Reference.MINECRAFT.screen instanceof ConfigUi gui) {
        //#endif
            gui.initGui();
        }
    }

    @Override
    public void initGui() {
        super.initGui();
        this.clearOptions();
        int x = 10;
        int y = 26;
        int maxRight = Math.max(120, this.width - 10);
        for (Tab tab : Tab.values()) {
            ButtonGeneric button = new ButtonGeneric(x, y, -1, 20, tab.getName(), tab.getComment());
            if (x > 10 && x + button.getWidth() > maxRight) {
                x = 10;
                y += 22;
                button = new ButtonGeneric(x, y, -1, 20, tab.getName(), tab.getComment());
            }
            button.setEnabled(ConfigUi.tab != tab);
            this.addButton(button, new ButtonListener(tab, this));
            x += button.getWidth() + 2;
        }
        int desiredListY = y + 24;
        if (desiredListY != this.getListY()) {
            this.setListPosition(10, desiredListY);
            this.reCreateListWidget();
        }
        this.lastVisibilitySignature = this.computeVisibilitySignature();
    }

    public void reset() {
        reCreateListWidget();
        Objects.requireNonNull(getListWidget()).resetScrollbarPosition();
        initGui();
    }

    @Override
    public List<ConfigOptionWrapper> getConfigs() {
        ImmutableList.Builder<ConfigOptionWrapper> builder = ImmutableList.builder();
        for (IConfigBase config : ConfigUi.tab.getConfigs()) {
            if (config instanceof ConfigExtension extension) {
                @Nullable BooleanSupplier visible = extension.litematica_printer$getVisible();
                if (visible != null && visible.getAsBoolean()) {
                    builder.add(new ConfigOptionWrapper(config));
                }
            }
        }
        return builder.build();
    }

    public enum Tab {
        CORE(I18n.of("category.core")),
        HOTKEYS(I18n.of("category.hotkeys")),
        PLACEMENT(I18n.of("category.placement")),
        BREAK(I18n.of("category.break")),
        PRINT(I18n.of("category.print")),
        SPECIAL_PRINT(I18n.of("category.specialPrint")),
        EXCAVATE(I18n.of("category.mine")),
        FILL(I18n.of("category.fill")),
        FLUID(I18n.of("category.fluid")),
        BEDROCK(I18n.of("category.bedrock")),
        //#if MC >= 260100
        GO(I18n.of("category.go")),
        //#endif
        SPECIAL(I18n.of("category.special"));

        private final I18n i18n;

        Tab(I18n i18n) {
            this.i18n = i18n;
        }

        public String getName() {
            return i18n.getConfigName().getString();
        }

        public String getComment() {
            return i18n.getConfigDesc().getString();
        }

        public ImmutableList<IConfigBase> getConfigs() {
            return switch (this) {
                case CORE -> Configs.Core.OPTIONS;
                case HOTKEYS -> Configs.Hotkeys.OPTIONS;
                case PLACEMENT -> Configs.Placement.OPTIONS;
                case BREAK -> Configs.Break.OPTIONS;
                case PRINT -> Configs.Print.OPTIONS;
                case SPECIAL_PRINT -> Configs.SpecialPrint.OPTIONS;
                case EXCAVATE -> Configs.Mine.OPTIONS;
                case FILL -> Configs.Fill.OPTIONS;
                case FLUID -> Configs.Fluid.OPTIONS;
                case BEDROCK -> Configs.Bedrock.OPTIONS;
                //#if MC >= 260100
                case GO -> Configs.Go.OPTIONS;
                //#endif
                case SPECIAL -> Configs.Special.OPTIONS;
            };
        }
    }

    public record ButtonListener(Tab tab, ConfigUi parent) implements IButtonActionListener {
        @Override
        public void actionPerformedWithButton(ButtonBase button, int mouseButton) {
            ConfigUi.tab = this.tab;
            this.parent.reset();
        }
    }
    private long computeVisibilitySignature() {
        long hash = 17L;
        for (IConfigBase config : ConfigUi.tab.getConfigs()) {
            if (config instanceof ConfigExtension extension) {
                BooleanSupplier visible = extension.litematica_printer$getVisible();
                hash = hash * 31L + (visible != null && visible.getAsBoolean() ? 1L : 0L);
            }
        }
        return hash;
    }

    @Override
    public void drawContents(fi.dy.masa.malilib.render.GuiContext ctx, int mouseX, int mouseY, float partialTicks) {
        long signature = this.computeVisibilitySignature();
        if (signature != this.lastVisibilitySignature) {
            this.lastVisibilitySignature = signature;
            if (!this.rebuildScheduled) {
                this.rebuildScheduled = true;
                Minecraft.getInstance().execute(() -> {
                    this.rebuildScheduled = false;
                    //#if MC > 260100
                    //$$ if (Minecraft.getInstance().gui.screen() != this) {
                    //#else
                    if (Minecraft.getInstance().screen != this) {
                    //#endif
                        return;
                    }
                    try {
                        // 与“重置”同一路径：重建列表后必须重新 initGui 布局，否则会留下空白页
                        this.reset();
                    } catch (Throwable ignored) {
                    }
                });
            }
        }
        super.drawContents(ctx, mouseX, mouseY, partialTicks);
    }

}
