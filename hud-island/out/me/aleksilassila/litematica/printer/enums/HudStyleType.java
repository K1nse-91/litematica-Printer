package me.aleksilassila.litematica.printer.enums;

import me.aleksilassila.litematica.printer.I18n;
import me.aleksilassila.litematica.printer.config.ConfigOptionListEntry;

public enum HudStyleType implements ConfigOptionListEntry<HudStyleType> {
   FROST_MIST("frostMist", 687274751, 1442840575, 922746879, -788529153, 8, 12),
   CLEAR_VEIL("clearVeil", 452984831, 956301311, 654311423, -1073741825, 6, 11),
   SOFT_CLOUD("softCloud", 989001466, 1761607679, 922746879, -660019492, 8, 12),
   ISLAND("island", 0xf0060910, 0x29ffffff, 0x44ffffff, 0xff62e6ca, 10, 13);

   public static final int TITLE = -1;
   public static final int SECONDARY = -1511180;
   public static final int WARNING = -7526;
   public final int background;
   public final int border;
   public final int track;
   public final int progress;
   public final int padding;
   public final int lineHeight;
   private final I18n i18n;

   HudStyleType(String key, int background, int border, int track, int progress, int padding, int lineHeight) {
      this.i18n = I18n.of("hudStyleType." + key);
      this.background = background;
      this.border = border;
      this.track = track;
      this.progress = progress;
      this.padding = padding;
      this.lineHeight = lineHeight;
   }

   public I18n getI18n() {
      return this.i18n;
   }
}
