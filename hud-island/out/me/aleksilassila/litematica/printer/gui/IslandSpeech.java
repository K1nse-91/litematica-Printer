package me.aleksilassila.litematica.printer.gui;

import fi.dy.masa.malilib.render.GuiContext;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import me.aleksilassila.litematica.printer.utils.MessageUtils;

final class IslandSpeech {
    private static final String[] IDLE={"(・_・;)","(´･ω･`)","( ° △ ° )","(-_-) .oO","・ω・?","( ˘ω˘ )"};
    private static final int[] SOFT={0x8FD8FF,0xFF9EC7,0xFFE08A,0xCDB4FF,0x7CEAD4,0xFFC58F};
    private static final int[] HEART={0xFF9EC7,0xFFB88C,0x8FD8FF,0x7CEAD4};
    private static final String PREFIX="litematica_printer.gui.hud.mascot.";
    private static String tr(String k,Object... args){return MessageUtils.translatable(PREFIX+k,args).getString();}
    private static int color(int rgb,double a){return (Math.clamp((int)(255*a),0,255)<<24)|rgb;}
    static void draw(GuiGraphicsExtractor graphics,int sw,int sh,float cx,float y,float scale,long now,
                     long age,int index,long minutes,float daze,float sleep,IslandAdvisor.Cue cue) {
        var ctx=GuiContext.fromGuiGraphics(graphics);
        var f=ctx.fontRenderer();
        var matrix=graphics.pose();
        double t=now*1e-9;
        if(cue==null && sleep>.8f) {
            for(int i=0;i<3;i++){
                double p=(t*.55+i/3.0)%1;
                matrix.pushMatrix();
                try {
                    matrix.translate(cx-(17+(float)p*7)*scale,Math.max(1,y-(15+(float)p*12)*scale));
                    matrix.scale(.75f*scale,.75f*scale);
                    double alpha=Math.sin(Math.PI*p);
                    if(alpha>.04)ctx.drawString(f,i==0?"Z":"z",0,0,color(SOFT[i],alpha),true);
                } finally {matrix.popMatrix();}
            }
            return;
        }
        boolean reminder=cue!=null && cue.kind()==IslandAdvisor.Kind.REST;
        if(cue==null && daze<.02f)return;
        int face=Math.floorMod((long)(t/4),IDLE.length);
        double fade=cue==null?daze*Math.min(t%4,4-t%4)*4:
            Math.min(now-cue.start(),cue.life()-(now-cue.start()))/220000000.0;
        if(reminder)fade=Math.min(fade,Math.min(age,IslandTimer.DISPLAY-age)/400000000.0);
        double alpha=IslandMotion.ease(fade);
        if(alpha<.03)return;
        String[] parts;
        int[] colors;
        if(reminder){
            String msg=tr("notice"+index,"|");
            int split=msg.indexOf('|');
            parts=new String[]{split<0?msg:msg.substring(0,split),split<0?"":tr("minutes",minutes),
                split<0?"":msg.substring(split+1)," "+tr("heart"+index)};
            colors=new int[]{0xF4F7FC,0xFFD875,0xF4F7FC,HEART[index%4]};
        }else if(cue!=null){
            boolean snack=cue.key().startsWith("snack");
            String message=tr(cue.key(),"|");
            int split=message.indexOf('|');
            parts=split<0?new String[]{"✦ ",message}:new String[]{message.substring(0,split),
                    snack?tr("treat"+cue.key().charAt(5)):String.format(java.util.Locale.ROOT,"%,d",cue.value()),message.substring(split+1)};
            colors=split<0?new int[]{cue.color(),cue.kind()==IslandAdvisor.Kind.ALERT?0xff977d:0xf4f7fc}:
                    new int[]{0xf4f7fc,cue.color(),0xf4f7fc};
        }else{
            parts=new String[]{IDLE[face]};colors=new int[]{SOFT[face]};
        }
        int w=16;
        for(String s:parts)w+=f.width(s);
        float s=Math.min(Math.min(scale,1.25f),(sw-8f)/w)*(float)(.9+.1*alpha);
        if(s<=0)return;
        float x=Math.clamp(cue!=null?cx-s*w/2:cx+12*scale,3f,Math.max(3f,sw-w*s-3));
        float top=cue!=null?Math.max(1,y-59*scale):Math.max(1,y-29*scale);
        if(cue!=null && y<54*scale && !reminder) {
            // Move the bubble to the free side when a lift brings the hat up to the screen edge.
            if(cx+(13+w)*s<sw-3)x=cx+13*s;
            else if(cx-(13+w)*s>3)x=cx-(13+w)*s;
        }
        matrix.pushMatrix();
        try {
            matrix.translate(x,top+(float)(1+Math.sin(t*3))*s);
            matrix.scale(s,s);
            boolean glass=IslandGlass.draw(graphics,0,0,w,17,7,(float)alpha,alpha);
            if(!glass) {
                Glass.rect(ctx,0,0,w,17,6,color(0x192C42,.89*alpha));
                Glass.ring(ctx,0,0,w,17,6,color(0xDEF4FF,.55*alpha));
            }
            int tail=Math.clamp(Math.round((cx-x)/s),6,w-6);
            for(int j=0;j<3;j++)ctx.fill(tail-3+j,17+j,tail+4-j,18+j,color(0xCEDDED,.85*alpha));
            int left=8;
            for(int i=0;i<parts.length;i++){
                ctx.drawString(f,parts[i],left,4,color(colors[i],alpha),glass);
                left+=f.width(parts[i]);
            }
        } finally {matrix.popMatrix();}
    }
}