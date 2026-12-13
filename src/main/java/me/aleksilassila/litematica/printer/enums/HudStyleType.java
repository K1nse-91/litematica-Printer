package me.aleksilassila.litematica.printer.enums;

import me.aleksilassila.litematica.printer.I18n;
import me.aleksilassila.litematica.printer.config.ConfigOptionListEntry;

/** HUD-only palettes. Pure values: no Minecraft, registry, ItemStack or UI instance initialization. */
public enum HudStyleType implements ConfigOptionListEntry<HudStyleType> {
    FROST_MIST("frostMist", 0x28F6FAFF, 0x55FFFFFF, 0x36FFFFFF, 0xD0FFFFFF, 8, 12),
    CLEAR_VEIL("clearVeil", 0x1AFFFFFF, 0x38FFFFFF, 0x26FFFFFF, 0xBFFFFFFF, 6, 11),
    SOFT_CLOUD("softCloud", 0x3AF2F6FA, 0x68FFFFFF, 0x36FFFFFF, 0xD8A8E6DC, 8, 12);

    public static final int TITLE = 0xFFFFFFFF, SECONDARY = 0xFFE8F0F4, WARNING = 0xFFFFE29A;
    public final int background, border, track, progress, padding, lineHeight;
    private final I18n i18n;

    HudStyleType(String key, int background, int border, int track, int progress, int padding, int lineHeight) {
        this.i18n = I18n.of("hudStyleType." + key);
        this.background = background; this.border = border; this.track = track; this.progress = progress;
        this.padding = padding; this.lineHeight = lineHeight;
    }

    @Override
    public I18n getI18n() { return i18n; }
}
