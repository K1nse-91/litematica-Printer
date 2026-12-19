package me.aleksilassila.litematica.printer.gui;

import fi.dy.masa.malilib.render.GuiContext;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import me.aleksilassila.litematica.printer.enums.PrintModeType;
import static me.aleksilassila.litematica.printer.gui.IslandAdvisor.*;

final class IslandActivity {
    private static float spring,velocity;
    private static long last;
    private static String label="";
    private static Item icon;
    private static boolean shortage;
    private static int color;
    private static final double[] sweep=new double[PrintModeType.values().length];

    static void reset(){
        spring=velocity=0;last=0;
        icon=null;label="";shortage=false;
        java.util.Arrays.fill(sweep,0);
    }

    static PrinterHud.Bounds draw(GuiContext ctx,int sw,float fx,float y,float w,float h,float scale,long now,int above) {
        int x=Math.round(fx),top=Math.round(y);
        float right=fx+w*scale,bottom=y+h*scale;
        boolean show=true;
        shortage=false;
        if(danger){icon=null;label="♥ !";color=0xffff696c;}
        else if(lag){icon=null;label="!";color=0xffffc050;}
        else if(!missing.isEmpty()){
            var m=missing.getFirst();
            icon=m.item();label="×"+m.count();color=0xffffd094;shortage=true;
        }else if(recent(now,completion,2.5)){icon=null;label="✔";color=0xff78ffca;}
        else if(recent(now,feedback,2.5)){icon=packing?Items.SHULKER_BOX:Items.DROPPER;label="✓";color=0xff91dfff;}
        else show=false;
        float dt=last==0?.016f:Math.clamp((now-last)*1e-9f,0,.1f);
        last=now;
        for(int i=0;i<8;i++){
            velocity+=((show?1:0)-spring)*390*dt/8-velocity*27*dt/8;
            spring+=velocity*dt/8;
        }
        if(spring>.015f){
            var g=ctx.getGuiGraphics();
            var font=ctx.fontRenderer();
            int width=Math.max(24,font.width(label)+(icon==null?14:29));
            float available=sw-right-4;
            boolean below=available<(width+6)*scale*.67f;
            float size=below?Math.min(scale,Math.max(.01f,(ctx.getGuiGraphics().guiHeight()-bottom-5)/(28f))):Math.min(scale,available/(width+6));
            float bx=below?right-width*size:right+5*size;
            float by=below?bottom+4*size:y;
            bx+=(spring-1)*(width+6)*size;
            float sc=size*Math.min(1,spring);
            by+=12*(size-sc);
            var pose=g.pose();
            pose.pushMatrix();
            try{
                pose.translate(bx,by);pose.scale(sc,sc);
                if(!IslandGlass.draw(g,0,0,width,24,12,1,Math.min(1,spring))){
                    Glass.rect(ctx,0,2,width,24,12,0x54060914);
                    Glass.rect(ctx,0,0,width,24,12,0xf4101a29);
                    Glass.ring(ctx,0,0,width,24,12,0x7283dfea);
                }
                if(icon!=null)g.item(icon.getDefaultInstance(),5,4);
                ctx.drawString(font,label,icon!=null?22:(width-font.width(label))/2,8,color,true);
            }finally{pose.popMatrix();}
            if(shortage)IslandTouch.side(bx,by,width*sc,24*sc);
            right=Math.max(right,bx+width*sc);
            bottom=Math.max(bottom,by+24*sc);
        }
        return new PrinterHud.Bounds(x,top-above,(int)Math.ceil(right-x),(int)Math.ceil(bottom-top)+above);
    }

    static void celebrate(GuiContext ctx,int w,int h){
        long age=System.nanoTime()-completion;
        if(completion==0 || age<0 || age>=1200000000L)return;
        float p=age/1200000000f;
        int rim=((int)(225*Math.sin(p*Math.PI))<<24)|(p<.6f?0x81ffda:0xffda88);
        Glass.ring(ctx,0,0,w,h,Math.min(h/2,16),rim);
    }

    static void glint(GuiContext ctx,PrintModeType mode,int w,double dt){
        if(mode==null)return;
        double rate=rates.getOrDefault(mode,0d);
        int i=mode.ordinal();
        double fast=Math.min(1,Math.max(0,rate)/12);
        sweep[i]=(sweep[i]+dt*(rate<=.05?.07:.33+fast*.94))%1;
        float middle=(float)(sweep[i]*(w+24)-12);
        double gain=rate<=.05?.09+.045*Math.sin(System.nanoTime()*1.7e-9):.25+.36*fast;
        if(rate<=.05)ctx.fill(0,0,w,2,((int)(gain*180)<<24)|0xffffff);
        var p=ctx.getGuiGraphics().pose();
        p.pushMatrix();
        try{
            p.translate(middle,0);
            for(int k=-10;k<=10;k++){
                if(middle+k<0||middle+k+1>w)continue;
                int a=(int)(gain*255*(1-Math.abs(k)*.095));
                ctx.fill(k,0,k+1,2,(a<<24)|0xffffff);
            }
        }finally{p.popMatrix();}
    }
}
