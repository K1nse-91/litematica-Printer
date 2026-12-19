package me.aleksilassila.litematica.printer.gui;

import fi.dy.masa.malilib.config.ConfigManager;
import fi.dy.masa.malilib.gui.GuiBase;
import fi.dy.masa.malilib.render.GuiContext;
import me.aleksilassila.litematica.printer.config.Configs.Core;
import me.aleksilassila.litematica.printer.enums.HudStyleType;
import me.aleksilassila.litematica.printer.gui.UiLayout.Box;
import me.aleksilassila.litematica.printer.utils.MessageUtils;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import org.jetbrains.annotations.Nullable;

public final class HudPreviewScreen extends GuiBase {
   private PrinterHud.Bounds bounds = new PrinterHud.Bounds(0, 0, 0, 0);
   private double grabX;
   private double grabY;
   private boolean dragging;
   private Box[] styleButtons = new Box[0];
   private Box[] controls=new Box[0];

   public HudPreviewScreen(@Nullable Screen parent) {
      this.title = MessageUtils.translatable("litematica_printer.gui.hud.preview").getString();
      this.setParent(parent);
   }

   protected void drawScreenBackground(GuiContext ctx, int mouseX, int mouseY) {
      ctx.fill(0, 0, this.getScreenWidth(), this.getScreenHeight(), 402653184);
   }

   protected void drawContents(GuiContext ctx, int mouseX, int mouseY, float partialTicks) {
      int width = this.getScreenWidth();
      int height = this.getScreenHeight();
      if(Core.RENDER_HUD_STYLE.getOptionListValue()!=HudStyleType.ISLAND)IslandTouch.clear();
      this.bounds = PrinterHud.draw(ctx, width, height, true);
      String help = MessageUtils.translatable(Core.RENDER_HUD_STYLE.getOptionListValue() == HudStyleType.ISLAND ? "litematica_printer.gui.hud.islandHint" : "litematica_printer.gui.hud.dragHint").getString();
      boolean island = Core.RENDER_HUD_STYLE.getOptionListValue() == HudStyleType.ISLAND;
      int w = Math.max(1, Math.min(488, width - 12));
      int h = island ? cardHeight(width) : 51;
      int x = (width - w) / 2;
      int y = Math.max(0, height - SAFE - h);
      if (!island && bounds.x() < x+w && bounds.x()+bounds.width() > x
            && bounds.y() < y+h+4 && bounds.y()+bounds.height() > y-4 && bounds.y() >= h+10) y=6;
      if (island) {
         IslandGlass.draw(ctx.getGuiGraphics(),x,y,w,h,12,1,1);
      } else {
         Glass.rect(ctx,x,y+2,w,h,10,0x44050B14);
         Glass.rect(ctx,x,y,w,h,10,0xE5101A29);
         Glass.ring(ctx,x,y,w,h,10,0x668EDBFF);
      }
      long now=System.nanoTime();
      float blend=1-(float)Math.exp(-Math.max(0,now-lastFrame)/85_000_000.0);
      lastFrame=now;
      int inner=w-16;
      HudStyleType[] styles=HudStyleType.values();
      styleButtons=row(x+8,y+7,inner,new int[styles.length]);
      for (HudStyleType style : styles) {
         int i=style.ordinal();
         boolean selected=Core.RENDER_HUD_STYLE.getOptionListValue()==style;
         button(ctx,styleButtons[i],i,mouseX,mouseY,blend,selected,
               selected?"✦ ":"",style.getDisplayName(),selected?0xFFB4FFF3:0xFFF0F6FF);
      }
      if (island) {
         ctx.fill(x+12,y+31,x+w-12,y+32,0x426EB3DA);
         String prefix="litematica_printer.gui.hud.mascot.";
         String[] names={tr(prefix+"mode",""),tr(prefix+"skin",""),tr(prefix+"hat",""),tr(prefix+"rest",""),"✿ ",tr(prefix+"theme","")};
         String[] values={tr(prefix+"mode."+IslandMascot.mode().key),tr(prefix+"skin."+IslandMascot.skinSource().key),
               tr(prefix+"hat."+IslandMascot.hat().name()),tr(prefix+(IslandMascot.reminders()?"on":"off")),tr(prefix+"demo"),tr(prefix+"theme."+IslandMascot.theme().name())};
         int[] colors={0xFF94DEFF,0xFFFFB6D6,0xFFFFDA87,IslandMascot.reminders()?0xFF8CF2C3:0xFFB7C4D3,0xFFFFBFD9,IslandMascot.theme()==IslandTheme.DARK_GLASS?0xFFD9B8FF:0xFF98EEFF};
         controls=new Box[6];
         int first=width<448?3:6;
         for(int start=0;start<6;start+=first){
            int[] widths=new int[Math.min(first,6-start)];
            for(int i=0;i<widths.length;i++) widths[i]=ctx.fontRenderer().width(names[start+i]+values[start+i])+10;
            Box[] buttons=row(x+8,y+(start==0?36:59),inner,widths);
            System.arraycopy(buttons,0,controls,start,buttons.length);
         }
         for(int i=0;i<6;i++) button(ctx,controls[i],4+i,mouseX,mouseY,blend,false,names[i],values[i],colors[i]);
      } else controls=new Box[0];
      String hint=Glass.fit(ctx,"✧  "+help,Math.max(0,inner));
      ctx.drawString(ctx.fontRenderer(),hint,(width-ctx.fontRenderer().width(hint))/2,y+h-16,0xFFBED6EB,true);
   }

   private static final int SAFE=56;
   private final float[] hover=new float[10];
   private long lastFrame;
   private static int cardHeight(int width){return width<448?103:80;}
   static int reservedHeight(int width){return cardHeight(width)+SAFE+5;}

   private static Box[] row(int x,int y,int width,int[] sizes) {
      int n=sizes.length, room=width-4*(n-1), total=0;
      for(int size:sizes) total+=size;
      Box[] boxes=new Box[n];
      for(int i=0;i<n;i++){
         int w=total>room ? Math.round(sizes[i]*(float)room/total) : sizes[i]+(room-total)/(n-i);
         boxes[i]=new Box(x,y,w,20);
         total-=sizes[i];
         room-=w;
         x+=w+4;
      }
      return boxes;
   }

   private static String tr(String key,Object... args) {
      return MessageUtils.translatable(key,args).getString();
   }

   private static int mix(float t,int a,int b) {
      int result=0;
      for(int shift=0;shift<32;shift+=8) {
         int start=(a>>>shift)&255, end=(b>>>shift)&255;
         result|=Math.round(start+(end-start)*t)<<shift;
      }
      return result;
   }

   private void button(GuiContext ctx,Box b,int index,int mx,int my,float blend,boolean selected,
                       String label,String value,int color) {
      float t=hover[index]+=((b.contains(mx,my)?1:0)-hover[index])*blend;
      int bg=mix(t,selected?0xFF165767:0xC0182538,selected?0xFF207484:0xEE304B68);
      int edge=mix(t,selected?0xFF79ECD6:0x646D92B5,selected?0xFFBAFFF2:0xEFA0DBFF);
      Glass.rect(ctx,b.x(),b.y(),b.w(),b.h(),7,bg);
      Glass.ring(ctx,b.x(),b.y(),b.w(),b.h(),7,edge);
      var font=ctx.fontRenderer();
      int room=Math.max(0,b.w()-8);
      int length=font.width(label)+font.width(value);
      float scale=Math.clamp(room/(float)Math.max(1,length),.8f,1f);
      int budget=(int)(room/scale);
      if (length>budget && index>=4 && index!=8) {
         label=label.stripTrailing();
         if (font.width(label)+font.width(value)>budget) label=label.substring(0,1)+"·";
      }
      value=Glass.fit(ctx,value,Math.max(0,budget-font.width(label)));
      var pose=ctx.getGuiGraphics().pose();
      pose.pushMatrix();
      try {
         pose.translate(b.x()+Math.round((b.w()-(font.width(label)+font.width(value))*scale)/2),
                        b.y()+Math.round((b.h()-8*scale)/2));
         pose.scale(scale,scale);
         ctx.drawString(font,label,0,0,index==8?0xFFE4BBFF:0xFFE5F0FF,true);
         ctx.drawString(font,value,font.width(label),0,color,true);
      } finally {
         pose.popMatrix();
      }
   }

   public boolean onMouseClicked(MouseButtonEvent event, boolean doubleClick) {
      boolean leftButton = event.input() == 1;
      if (leftButton) {
         if (Core.RENDER_HUD_STYLE.getOptionListValue() == HudStyleType.ISLAND) {
            for(int i=0;i<controls.length;i++) if(controls[i].contains(event.x(),event.y())) {
               switch(i) {
                 case 0 -> IslandMascot.cycleMode();
                 case 1 -> IslandMascot.cycleSkin();
                 case 2 -> IslandMascot.cycleHat();
                 case 3 -> IslandMascot.toggleReminder();
                 case 4 -> IslandMascot.demo();
                 case 5 -> IslandMascot.cycleTheme();
               }
               return true;
            }
         }
         for (HudStyleType style : HudStyleType.values()) {
            if (style.ordinal() < this.styleButtons.length && this.styleButtons[style.ordinal()].contains(event.x(), event.y())) {
               this.saveDrag();
               IslandTouch.clear();
               Core.RENDER_HUD_STYLE.setOptionListValue(style);
               ConfigManager.getInstance().onConfigsChanged("litematica_printer");
               return true;
            }
         }
      }

      if (leftButton && Core.RENDER_HUD_STYLE.getOptionListValue() != HudStyleType.ISLAND && this.bounds.contains(event.x(), event.y())) {
         this.grabX = event.x() - this.bounds.x();
         this.grabY = event.y() - this.bounds.y();
         this.dragging = true;
         return true;
      } else {
         return super.onMouseClicked(event, doubleClick);
      }
   }

   public boolean onMouseDragged(MouseButtonEvent event, double dx, double dy) {
      if (!this.dragging) {
         return super.onMouseDragged(event, dx, dy);
      }

      int x = Math.clamp((int)Math.round(event.x() - this.grabX), 0, Math.max(0, this.getScreenWidth() - this.bounds.width()));
      int y = Math.clamp((int)Math.round(event.y() - this.grabY), 0, Math.max(0, this.getScreenHeight() - this.bounds.height()));
      Core.RENDER_HUD_X.setIntegerValue(x);
      Core.RENDER_HUD_Y.setIntegerValue(y);
      return true;
   }

   public boolean onMouseReleased(MouseButtonEvent event) {
      return this.saveDrag() ? true : super.onMouseReleased(event);
   }

   public void closeGui(boolean showParent) {
      IslandTouch.clear();
      this.saveDrag();
      super.closeGui(showParent);
   }

   private boolean saveDrag() {
      if (!this.dragging) {
         return false;
      }

      this.dragging = false;
      ConfigManager.getInstance().onConfigsChanged("litematica_printer");
      return true;
   }
}
