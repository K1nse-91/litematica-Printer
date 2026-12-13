package me.aleksilassila.litematica.printer.gui;

import fi.dy.masa.malilib.render.GuiContext;

/** Shared restrained dark surfaces. No animation, reflective layers or game access at initialization. */
public final class Glass {
    public static final int TEXT=0xFFE9EDEF, MUTED=0xFF9CA7AC, EDGE=0xFF394247;
    public static final int PANEL=0xEE161B1E, FIELD=0xB00D1113, ACCENT=0xFF91C9BE, SELECTED=0x553E786D;
    public enum Tone { PRIMARY, SECONDARY, GHOST }
    private Glass() {}
    private static int inset(int r,int row) {
        double dy=r-row-0.5; return (int)Math.round(r-Math.sqrt(Math.max(0.0,(double)r*r-dy*dy)));
    }
    public static void rect(GuiContext ctx,int x,int y,int w,int h,int r,int color) {
        if(w<=0 || h<=0) return;
        int radius=Math.max(0,Math.min(r,Math.min(w,h)/2));
        if(radius==0) {ctx.fill(x,y,x+w,y+h,color);return;}
        ctx.fill(x,y+radius,x+w,y+h-radius,color);
        for(int i=0;i<radius;i++) {
            int in=inset(radius,i);
            ctx.fill(x+in,y+i,x+w-in,y+i+1,color);
            ctx.fill(x+in,y+h-i-1,x+w-in,y+h-i,color);
        }
    }
    public static void ring(GuiContext ctx,int x,int y,int w,int h,int r,int color) {
        if(w<=0 || h<=0) return;
        int radius=Math.max(0,Math.min(r,Math.min(w,h)/2));
        if(radius==0) {
            ctx.fill(x,y,x+w,y+1,color);
            if(h==1) return;
            ctx.fill(x,y+h-1,x+w,y+h,color);
            if(h>2) {
                ctx.fill(x,y+1,x+1,y+h-1,color);
                if(w>1) ctx.fill(x+w-1,y+1,x+w,y+h-1,color);
            }
            return;
        }
        // Outer rounded rectangle minus its one-pixel inset. Each row/span is disjoint.
        // In particular row zero owns the whole top/bottom span, with no separate straight edge.
        int topInset=inset(radius,0);
        ctx.fill(x+topInset,y,x+w-topInset,y+1,color);
        ctx.fill(x+topInset,y+h-1,x+w-topInset,y+h,color);
        for(int i=1;i<radius;i++) {
            int outer=inset(radius,i), inner=1+inset(radius-1,i-1);
            ctx.fill(x+outer,y+i,x+inner,y+i+1,color);
            ctx.fill(x+w-inner,y+i,x+w-outer,y+i+1,color);
            ctx.fill(x+outer,y+h-i-1,x+inner,y+h-i,color);
            ctx.fill(x+w-inner,y+h-i-1,x+w-outer,y+h-i,color);
        }
        if(h>radius*2) {
            ctx.fill(x,y+radius,x+1,y+h-radius,color);
            ctx.fill(x+w-1,y+radius,x+w,y+h-radius,color);
        }
    }

    /** Only PrinterHud uses these white mist surfaces; picker and rule dialogs keep panel(). */
    public static void hudPanel(GuiContext ctx,UiLayout.Box b,me.aleksilassila.litematica.printer.enums.HudStyleType style) {
        rect(ctx,b.x(),b.y(),b.w(),b.h(),6,style.background);
        ring(ctx,b.x(),b.y(),b.w(),b.h(),6,style.border);
        if(style==me.aleksilassila.litematica.printer.enums.HudStyleType.CLEAR_VEIL && b.w()>16) {
            ctx.fill(b.x()+8,b.y()+2,b.x()+b.w()-8,b.y()+3,0x70FFFFFF);
        }
    }

    public static void panel(GuiContext ctx,UiLayout.Box b) {
        rect(ctx,b.x(),b.y()+2,b.w(),b.h(),6,0x50000000);
        rect(ctx,b.x(),b.y(),b.w(),b.h(),6,PANEL);
        ring(ctx,b.x(),b.y(),b.w(),b.h(),6,EDGE);
    }
    public static void field(GuiContext ctx,UiLayout.Box b,boolean focused) {
        rect(ctx,b.x(),b.y(),b.w(),b.h(),4,FIELD);
        ring(ctx,b.x(),b.y(),b.w(),b.h(),4,focused?ACCENT:EDGE);
    }
    public static String fit(GuiContext ctx,String text,int width) {
        if(width<=0) return "";
        var font=ctx.fontRenderer(); if(font.width(text)<=width) return text;
        String end="…"; if(font.width(end)>width) return font.plainSubstrByWidth(text,width);
        return font.plainSubstrByWidth(text,width-font.width(end))+end;
    }
    public static void label(GuiContext ctx,String text,UiLayout.Box b,int color,boolean centered) {
        if(b.h()<8) return;
        String clipped=fit(ctx,text,Math.max(0,b.w()));
        ctx.drawString(ctx.fontRenderer(),clipped,b.x()+(centered?(b.w()-ctx.fontRenderer().width(clipped))/2:0),b.y()+(b.h()-8)/2,color,false);
    }
    public static void button(GuiContext ctx,UiLayout.Box b,String text,Tone tone,boolean hovered,boolean enabled) {
        int fill=tone==Tone.PRIMARY?(hovered&&enabled?0xFF386A60:0xFF2B5149):tone==Tone.SECONDARY?0xFF2B3337:0;
        if(hovered&&enabled&&tone!=Tone.PRIMARY) fill=0xFF394348;
        if(fill!=0) rect(ctx,b.x(),b.y(),b.w(),b.h(),4,fill);
        if(tone==Tone.SECONDARY) ring(ctx,b.x(),b.y(),b.w(),b.h(),4,EDGE);
        label(ctx,text,b.inset(4),enabled?TEXT:0xFF68747A,true);
    }
    public static void tooltip(GuiContext ctx,String text,int mouseX,int mouseY,int width,int height) {
        if(text.isEmpty()) return;
        var font=ctx.fontRenderer();
        int w=Math.min(Math.max(1,width-8),Math.min(260,font.width(text)+12));
        var lines=font.split(net.minecraft.network.chat.Component.literal(text),Math.max(1,w-12));
        int h=Math.min(height-4,lines.size()*11+10), x=Math.max(2,Math.min(mouseX+10,width-w-2)), y=Math.max(2,Math.min(mouseY+12,height-h-2));
        panel(ctx,new UiLayout.Box(x,y,w,h)); int lineY=y+5;
        for(var line:lines) {if(lineY+9>y+h) break;ctx.drawString(font,line,x+6,lineY,TEXT,false);lineY+=11;}
    }
}
