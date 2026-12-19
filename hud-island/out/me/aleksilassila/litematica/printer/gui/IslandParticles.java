package me.aleksilassila.litematica.printer.gui;

import net.minecraft.client.gui.GuiGraphicsExtractor;

final class IslandParticles {
    private static final int[] COLORS={0xffd877,0x93ffda,0xff8bbb,0x7bcdff,0xbf99ff};
    private static final int[] HEART={10,31,31,14,4},STAR={4,4,31,4,4};
    static void draw(GuiGraphicsExtractor g,float x,float y,float scale,long now){
        if(!IslandPlay.priority()) {
            burst(g,x,y,scale,now,IslandAdvisor.petAt,5);
            if(IslandAdvisor.recent(now,IslandPlay.dizzy,2.5))
                orbit(g,x,y,scale,(now-IslandPlay.dizzy)*1e-9f);
        }
        if(!IslandPlay.blockingMeal() && !IslandAdvisor.recent(now,IslandPlay.dizzy,2.5) && IslandPlay.biting(now)){
            boolean shared=IslandPlay.meal(now)!=null;
            long start=shared?IslandPlay.mealStart:IslandPlay.feed;
            crumbs(g,x,y+3*scale,scale,(now-start)*1e-9f,shared,IslandPlay.lift(now));
        }
        burst(g,x,y,scale,now,IslandAdvisor.completion,18);
        burst(g,x,y,scale,now,IslandAdvisor.stars,9);
    }
    private static void glyph(GuiGraphicsExtractor g,int[] shape,int argb){
        for(int j=0;j<5;j++)for(int k=0;k<5;k++)
            if((shape[j]&(1<<k))!=0)g.fill(k-2,j-2,k-1,j-1,argb);
    }
    private static void orbit(GuiGraphicsExtractor g,float x,float y,float scale,float t){
        var p=g.pose();
        int alpha=Math.clamp((int)((2.5f-t)*900),0,255)<<24;
        for(int i=0;i<4;i++){
            float a=t*5+i*1.5707963f;
            p.pushMatrix();
            try{
                p.translate(x+9*(float)Math.cos(a)*scale,y+(-8+2*(float)Math.sin(a))*scale);
                p.scale(.68f*scale,.68f*scale);
                p.rotate(a*2);
                glyph(g,STAR,alpha|COLORS[i]);
            }finally{p.popMatrix();}
        }
    }
    private static void crumbs(GuiGraphicsExtractor g,float x,float y,float scale,float t,boolean shared,float lift){
        int rgb=shared?0xffdfa6:switch(IslandPlay.snack){
            case 0 -> 0xe5a455;
            case 1 -> 0xffda36;
            case 2 -> 0xff4364;
            default -> 0xffe0db;
        };
        var p=g.pose();
        for(int i=0;i<(shared?4:8);i++){
            boolean heart=i>=6;
            float age=t-(heart?(i-6)*.8f:i*.28f);
            if(shared)age%=1.12f;
            float u=age/(heart?1.1f:.5f);
            if(u<0 || u>1)continue;
            int alpha=Math.round((shared?155:255)*lift*(1-u))<<24;
            float side=(i%2==0?-1:1)*(2+u*(heart?9:5));
            p.pushMatrix();
            try{
                p.translate(x+side*scale,y+scale*(heart?-14*u:11*u*u-5*u));
                p.scale(.75f*scale,.75f*scale);
                if(heart)glyph(g,HEART,alpha|0xff86b5);
                else {p.rotate(u*5);g.fill(-1,-1,1,1,alpha|rgb);}
            }finally{p.popMatrix();}
        }
    }
    private static void burst(GuiGraphicsExtractor g,float x,float y,float scale,long now,long start,int count){
        if(!IslandAdvisor.recent(now,start,1.85))return;
        float t=(now-start)*1e-9f;
        boolean hearts=count==5;
        var p=g.pose();
        for(int i=0;i<count;i++){
            float age=t-i%4*.055f;
            if(age<0 || age>1.6)continue;
            float side=2f*i/(count-1)-1;
            float dx=hearts?side*(7+8*age)+(float)Math.sin(age*5+i):side*(4+36*age);
            float dy=hearts?-age*13-i%3:age*(31*age-23-i*7%16);
            int color=(Math.min(255,(int)((1.6f-age)*300))<<24)|(hearts?0xff87b8:COLORS[i%5]);
            p.pushMatrix();
            try{
                p.translate(x+dx*scale,y+dy*scale);
                p.scale(.62f*scale,.62f*scale);
                if(!hearts)p.rotate(age*side*6);
                if(count==18 && i%3!=0)g.fill(-1,-2,1,3,color);
                else {
                    glyph(g,hearts?HEART:STAR,color);
                }
            }finally{p.popMatrix();}
        }
    }
}
