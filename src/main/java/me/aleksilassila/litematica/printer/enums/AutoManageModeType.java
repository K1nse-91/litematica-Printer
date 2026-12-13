package me.aleksilassila.litematica.printer.enums;

import me.aleksilassila.litematica.printer.I18n;
import me.aleksilassila.litematica.printer.config.ConfigOptionListEntry;

public enum AutoManageModeType implements ConfigOptionListEntry<AutoManageModeType> {
    DROP("autoManageMode.drop"),
    PACK_SHULKER("autoManageMode.packShulker");

    private final I18n i18n;

    AutoManageModeType(String translateKey) {
        this.i18n = I18n.of(translateKey);
    }

    @Override
    public I18n getI18n() {
        return this.i18n;
    }
}
