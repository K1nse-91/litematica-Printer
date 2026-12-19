package me.aleksilassila.litematica.printer.gui;

import net.minecraft.resources.Identifier;

enum IslandTheme {
    DARK_GLASS("obsidian"), CLEAR_GLASS("crystal");

    private final Identifier skin;

    IslandTheme(String texture) {
        skin=Identifier.fromNamespaceAndPath("litematica-printer","textures/gui/"+texture+".png");
    }

    // Missing, retired and unrecognized preferences all use the default.
    static IslandTheme parse(String name) {
        return CLEAR_GLASS.name().equals(name) ? CLEAR_GLASS : DARK_GLASS;
    }

    IslandTheme next(){return this==DARK_GLASS ? CLEAR_GLASS : DARK_GLASS;}
    float clarity(){return this==CLEAR_GLASS ? 1f : 0f;}
    Identifier atlas(){return skin;}
}
