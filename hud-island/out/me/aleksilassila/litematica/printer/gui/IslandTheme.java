package me.aleksilassila.litematica.printer.gui;

import net.minecraft.resources.Identifier;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;

enum IslandTheme {
    CLASSIC("work_island"), DARK_GLASS("obsidian"), CLEAR_GLASS("crystal"), AUTO_GLASS("obsidian");

    final Identifier skin;
    private static long last;
    private static float light;
    IslandTheme(String texture) {
        skin=Identifier.fromNamespaceAndPath("litematica-printer","textures/gui/"+texture+".png");
    }
    static IslandTheme parse(String name) {
        try { return valueOf(name); } catch (IllegalArgumentException ignored) { return CLASSIC; }
    }
    IslandTheme next(){return values()[(ordinal()+1)%values().length];}
    static void frame(long now){
        var theme=IslandMascot.theme();
        if(theme!=AUTO_GLASS){light=theme==CLEAR_GLASS?1:0;last=now;return;}
        var mc=Minecraft.getInstance();
        float target=0;
        if(mc.level!=null && mc.player!=null && Level.OVERWORLD.equals(mc.level.dimension())
                && !IslandTimer.night(mc.level.getDefaultClockTime())){
            int sky=mc.level.getBrightness(LightLayer.SKY,mc.player.blockPosition().above());
            target=Math.clamp((sky-4)/9f,0,1);
        }
        light+=(target-light)*(last==0?1:1-(float)Math.exp(-Math.clamp(now-last,0L,100000000L)*4e-9));
        last=now;
    }
    float clarity(){return this==AUTO_GLASS?light:this==CLEAR_GLASS?1:0;}
    Identifier atlas(){return clarity()>.5f?CLEAR_GLASS.skin:DARK_GLASS.skin;}
}
