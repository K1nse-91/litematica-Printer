package me.aleksilassila.litematica.printer.gui;

import java.util.LinkedHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.world.item.Item;
import net.minecraft.ChatFormatting;
import me.aleksilassila.litematica.printer.utils.MessageUtils;

public final class IslandTouch {
    private record Hit(float x,float y,float w,float h) {
        boolean has(double px,double py){return px>=x && py>=y && px<x+w && py<y+h;}
    }
    private static Hit head,stock,side;
    private static long frame;
    private static boolean demo;
    static float lookX,lookY;
    private static Object pressedScreen;
    private static double startX,startY;
    private static float relX,relY,startOffset,startHeight,unit;
    private static boolean shift,dragging;
    private static float offset;
    private static double pixels;
    private static void cancel(){
        pressedScreen=null;
        if(dragging)IslandPlay.drop();
        dragging=false;
    }
    static void clear(){cancel();head=stock=side=null;frame=0;lookX=lookY=0;}
    public static void poll(long now){
        if(pressedScreen==null)return;
        var mc=Minecraft.getInstance();
        if(screen()!=pressedScreen || !mc.isWindowActive() || !IslandAdvisor.recent(now,frame,.5)){
            cancel();return;
        }
        var w=mc.getWindow();
        move(mc.mouseHandler.getScaledXPos(w),mc.mouseHandler.getScaledYPos(w),now);
    }
    static boolean beyondThreshold(double dx,double dy,double pixelScale){
        return (dx*dx+dy*dy)*pixelScale*pixelScale>16;
    }
    private static void move(double x,double y,long now){
        double dx=x-startX,dy=y-startY;
        if(!dragging && beyondThreshold(dx,dy,pixels))dragging=true;
        if(dragging)IslandPlay.drag(startOffset+(float)dx/unit,startHeight-(float)dy/unit,now);
    }
    static void begin(boolean preview,long now){
        if(demo!=preview)cancel();
        poll(now);
        frame=now;demo=preview;head=stock=side=null;
    }
    static void stock(float x,float y,float w,float h){stock=new Hit(x,y,w,h);}
    static void side(float x,float y,float w,float h){side=new Hit(x,y,w,h);}
    static void head(float x,float top,float bottom,float scale,float halfWidth,float position,float dt){
        if(scale*13.5f<4 || bottom<=top)return;
        head=new Hit(x-halfWidth*scale,top,2*halfWidth*scale,bottom-top);
        offset=position;
        if(pressedScreen==null)unit=scale;
        var mc=Minecraft.getInstance();
        var win=mc.getWindow();
        double mx=mc.mouseHandler.getScaledXPos(win),my=mc.mouseHandler.getScaledYPos(win);
        boolean hover=screen()!=null && head.has(mx,my);
        float k=1-(float)Math.exp(-12*dt);
        lookX+=((hover?(float)((mx-x)/(halfWidth*scale)):0)-lookX)*k;
        lookY+=((hover?1:0)-lookY)*k;
    }
    static Object screen(){
        var mc=Minecraft.getInstance();
        return mc.gui==null?null:mc.gui.screen();
    }
    public static void button(double x,double y,boolean down,boolean right,boolean withShift){
        var mc=Minecraft.getInstance();
        Object open=screen();
        long now=System.nanoTime();
        if(open==null || mc.level==null || mc.player==null || !IslandAdvisor.recent(now,frame,.25)
                || demo!=(open instanceof HudPreviewScreen)){
            cancel();return;
        }
        if(!down){
            if(right || pressedScreen==null)return;
            if(pressedScreen==open){
                move(x,y,now);
                if(!dragging)IslandPlay.tap(relX,relY,false,shift,now);
            }
            cancel();return;
        }
        if(!right && (demo || open instanceof ChatScreen) &&
                ((stock!=null && stock.has(x,y)) || (side!=null && side.has(x,y)))){
            summary();return;
        }
        if(head==null || !head.has(x,y) || pressedScreen!=null)return;
        relX=(float)Math.clamp(2*(x-head.x)/head.w-1,-1f,1f);
        relY=(float)Math.clamp((y-head.y)/head.h,0f,1f);
        if(right){IslandPlay.tap(relX,relY,true,false,now);return;}
        startX=x;startY=y;shift=withShift;
        startOffset=offset;startHeight=IslandPlay.height;
        pixels=mc.getWindow().getGuiScale();
        pressedScreen=open;
    }
    public static boolean pressed(){return pressedScreen!=null;}
    private static void summary(){
        var totals=new LinkedHashMap<Item,Long>();
        for(var m:IslandAdvisor.missing)
            if(m.count()>0)totals.merge(m.item(),(long)m.count(),Long::sum);
        String key="litematica_printer.gui.hud.mascot.";
        MessageUtils.addMessage(MessageUtils.translatable(key+(totals.isEmpty()?"empty":"report")).withStyle(ChatFormatting.AQUA));
        totals.forEach((item,n)->{
            var stack=item.getDefaultInstance();
            int size=Math.max(1,stack.getMaxStackSize());
            MessageUtils.addMessage(MessageUtils.literal("  ").append(stack.getHoverName())
                .append(MessageUtils.translatable(key+"quantity",n,n/size,n%size).withStyle(ChatFormatting.GOLD)));
        });
    }
}
