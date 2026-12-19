package me.aleksilassila.litematica.printer.gui;

import fi.dy.masa.malilib.render.GuiContext;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.StringJoiner;
import me.aleksilassila.litematica.printer.Reference;
import me.aleksilassila.litematica.printer.config.Configs.Core;
import me.aleksilassila.litematica.printer.enums.HudStyleType;
import me.aleksilassila.litematica.printer.enums.PrintModeType;
import me.aleksilassila.litematica.printer.gui.UiLayout.Box;
import me.aleksilassila.litematica.printer.handler.ClientPlayerTickManager;
import me.aleksilassila.litematica.printer.handler.handlers.GuiHandler;
import me.aleksilassila.litematica.printer.handler.handlers.BedrockHandler.Progress;
import me.aleksilassila.litematica.printer.handler.handlers.GuiHandler.Materials;
import me.aleksilassila.litematica.printer.handler.handlers.GuiHandler.Missing;
import me.aleksilassila.litematica.printer.handler.handlers.GuiHandler.Snapshot;
import me.aleksilassila.litematica.printer.utils.ConfigUtils;
import me.aleksilassila.litematica.printer.utils.MessageUtils;
import net.minecraft.client.gui.Font;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.item.Items;
import org.joml.Matrix3x2fStack;

public final class PrinterHud {
   private PrinterHud() {
   }

   public static PrinterHud.Bounds draw(GuiContext ctx, int screenWidth, int screenHeight, boolean preview) {
      if (!preview && Core.RENDER_HUD_STYLE.getOptionListValue() == HudStyleType.ISLAND) {
         pending=ctx.getGuiGraphics();
         return new Bounds(0,0,0,0);
      }
      List<PrinterHud.Row> rows = !ConfigUtils.isPrinterEnable() ? List.of()
            : Core.RENDER_HUD_STYLE.getOptionListValue() == HudStyleType.ISLAND ? islandRows() : liveRows();
      if (preview && rows.isEmpty()) {
         rows = previewRows();
      }

      if (rows.isEmpty()) {
         return new PrinterHud.Bounds(0, 0, 0, 0);
      }

      Font font = ctx.fontRenderer();
      HudStyleType style = (HudStyleType)Core.RENDER_HUD_STYLE.getOptionListValue();
      if (style == HudStyleType.ISLAND) return island(ctx, screenWidth, screenHeight, preview, rows, true);
      int pad = style.padding;
      int lineHeight = style.lineHeight;
      int marker = style == HudStyleType.CLEAR_VEIL ? 6 : 0;
      int split = -1;
      if (style == HudStyleType.SOFT_CLOUD) {
         for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).ink() == PrinterHud.Ink.SECONDARY) {
               split = i;
               break;
            }
         }
      }

      int contentWidth = rows.stream().mapToInt(rowx -> font.width(rowx.text())).max().orElse(80) + pad * 2 + marker;
      int contentHeight = pad * 2 + (split >= 0 ? 7 : 0);

      for (PrinterHud.Row row : rows) {
         contentHeight += lineHeight + (row.bar() >= 0.0 ? 5 : 0);
      }

      float scale = Core.RENDER_HUD_SCALE.getIntegerValue() / 100.0F;
      scale = Math.max(0.001F, Math.min(scale, Math.min((screenWidth - 4.0F) / contentWidth, (screenHeight - 4.0F) / contentHeight)));
      // A tall floating preview must leave room for the control card on at least one side.
      if (preview) {
         int position = Math.max(0, Core.RENDER_HUD_Y.getIntegerValue());
         float available = position < 61 ? screenHeight - 111f - position : screenHeight - 61f;
         scale = Math.min(scale, Math.max(1f, available) / contentHeight);
      }
      int scaledWidth = Math.round(contentWidth * scale);
      int scaledHeight = Math.round(contentHeight * scale);
      int x = Math.clamp(Core.RENDER_HUD_X.getIntegerValue(), 0, Math.max(0, screenWidth - scaledWidth));
      int y = Math.clamp(Core.RENDER_HUD_Y.getIntegerValue(), 0, Math.max(0, screenHeight - scaledHeight));
      Matrix3x2fStack pose = ctx.getGuiGraphics().pose();
      pose.pushMatrix();

      try {
         pose.translate(x, y);
         pose.scale(scale, scale);
         Glass.hudPanel(ctx, new Box(0, 0, contentWidth, contentHeight), style);
         int lineY = pad;

         for (int index = 0; index < rows.size(); index++) {
            PrinterHud.Row row = rows.get(index);
            if (index == split) {
               ctx.fill(pad, lineY + 1, contentWidth - pad, lineY + 2, 822083583);
               lineY += 7;
            }
            int color = switch (row.ink()) {
               case TITLE -> -1;
               case SECONDARY -> style == HudStyleType.CLEAR_VEIL ? -1 : -1511180;
               case WARNING -> -7526;
            };
            if (marker > 0 && row.ink() == PrinterHud.Ink.TITLE) {
               ctx.fill(pad, lineY, pad + 2, lineY + 8, -1060637717);
            }

            ctx.drawString(font, row.text(), pad + marker, lineY, color, true);
            lineY += lineHeight;
            if (row.bar() >= 0.0) {
               int barX = pad + marker;
               int barWidth = contentWidth - pad - barX;
               ctx.fill(barX, lineY, barX + barWidth, lineY + 2, style.track);
               int fill = (int)Math.round(barWidth * Math.clamp(row.bar(), 0.0, 1.0));
               if (fill > 0) {
                  ctx.fill(barX, lineY, barX + fill, lineY + 2, style.progress);
               }

               lineY += 5;
            }
         }
      } finally {
         pose.popMatrix();
      }

      return new PrinterHud.Bounds(x, y, scaledWidth, scaledHeight);
   }

   private static net.minecraft.client.gui.GuiGraphicsExtractor pending;
   public static void flushIsland(net.minecraft.client.gui.GuiGraphicsExtractor graphics, boolean hidden) {
      boolean requested = pending == graphics;
      pending = null;
      var mc = Reference.MINECRAFT;
      if (sampleLevel.get()!=mc.level) {
         sampleLevel=new java.lang.ref.WeakReference<>(mc.level);
         layout=null;
         sample=List.of();
         sampleTick=Long.MIN_VALUE;
         badge=null;
         motion.reset();
         IslandMascot.reset();
         IslandTouch.clear();
         Arrays.fill(smoothBarsReady, false);
         lastBarNanos = 0L;
         held=List.of();
      }
      PrinterSessionTimer.sync();
      if (hidden || mc.level==null || mc.player==null || mc.player.isSpectator()
            || !Core.RENDER_HUD.getBooleanValue() || Core.RENDER_HUD_STYLE.getOptionListValue()!=HudStyleType.ISLAND
            || (HUD_PREVIEW)) {
         if (!(HUD_PREVIEW)) IslandTouch.clear();
         lastIsland = null;
         return;
      }
      boolean enabled = ConfigUtils.isPrinterEnable();
      if (enabled && !requested) { lastIsland=null; return; }
      if (enabled!=wasEnabled) { sampleTick=Long.MIN_VALUE; badge=null; }
      wasEnabled=enabled;
      List<Row> rows = enabled ? islandRows() : List.of();
      boolean working=!rows.isEmpty();
      if (working) held=rows;
      long now=System.nanoTime();
      double phase=motion.step(now,working);
      if (!working && phase==0) held=List.of();
      graphics.nextStratum();
      var ctx=GuiContext.fromGuiGraphics(graphics);
      int sw=graphics.guiWidth(), sh=graphics.guiHeight();
      if (held.isEmpty()) {
         lastIsland=standby(ctx,sw,sh);
      } else {
         lastIsland=island(ctx,sw,sh,false,held,working);
      }
      lastIslandAt=now;
   }

   private static final IslandMotion motion=new IslandMotion();
   private static boolean wasEnabled;
   private static List<Row> held=List.of();
   private record Badge(String label,Icon icon,int width) {}
   private static Badge badge;
   private static Font badgeFont;
   private static long badgeTick=Long.MIN_VALUE;
   private static List<PrintModeType> badgeModes=List.of();

   private static Badge badgeFor(GuiContext ctx,List<PrintModeType> modes) {
      StringJoiner labels=new StringJoiner(" · ");
      for (PrintModeType mode:modes) labels.add(mode.getDisplayName());
      String label=Glass.fit(ctx,modes.isEmpty()?text("noMode"):labels.toString(),186);
      Icon icon=modes.isEmpty()?null:new Icon(modeIcon(modes.getFirst()).getDefaultInstance(),10,5,16,-1);
      int width=Math.max(62,ctx.fontRenderer().width(label)+(icon==null?24:44));
      return new Badge(label,icon,width);
   }

   // No world scans, inventory reads or sample progress while the printer is off.
   private static Bounds standby(GuiContext ctx,int sw,int sh) {
      long tick=Reference.MINECRAFT.level.getGameTime();
      Font font=ctx.fontRenderer();
      if (badge==null || tick!=badgeTick || font!=badgeFont) {
         var modes=selectedModes();
         if (badge==null || !modes.equals(badgeModes) || font!=badgeFont || tick%20==0) {
            badge=badgeFor(ctx,modes);
            badgeModes=modes;
            badgeFont=font;
         }
         badgeTick=tick;
      }
      long now=System.nanoTime();
      IslandMascot.prepare(now,false,false,false,badge.width);
      int w=badge.width;
      float scale=Math.max(.001f,Math.min(Core.RENDER_HUD_SCALE.getIntegerValue()/100f,
         Math.min((sw-10f)/w,(sh-9f)/(26f+IslandMascot.maxTopPx()))));
      float fx=(sw-w*scale)*.5f;
      float fy=IslandMascot.topOffsetFloat(scale);
      float centerX=sw*.5f;
      var g=ctx.getGuiGraphics();
      IslandMascot.renderBehind(g,sw,sh,fy,scale);
      var pose=g.pose();
      pose.pushMatrix();
      try {
         pose.translate(fx,fy);
         pose.scale(scale,scale);
         panel(ctx,w,26,0);
         if (badge.icon!=null) drawIcon(ctx,badge.icon);
         ctx.drawString(font,badge.label,badge.icon==null?12:31,9,0xffd6e6f3,IslandMascot.theme()!=IslandTheme.CLASSIC);
      } finally { pose.popMatrix(); }
      IslandMascot.renderFront(g,sw,sh,centerX,fy,scale,now);
      int by=Math.round(fy);
      int above=Math.min(by,IslandMascot.reservedAboveHeight(scale));
      return IslandActivity.draw(ctx,sw,fx,fy,w,26,scale,now,above);
   }

   // 4x supersampled, nine-sliced panel. Keep corners at their native GUI
   // radius; only the flat strips stretch. The statistics icons share the texture.
   private static final net.minecraft.resources.Identifier SKIN =
         net.minecraft.resources.Identifier.fromNamespaceAndPath("litematica-printer","textures/gui/work_island.png");
   private static final int AMBER = 0xffffbf76, MINT = 0xff62e6ca;
   private static final int PAGE_SIZE = 3;
   private static final long PAGE_TIME = 3_500_000_000L;
   private static Bounds lastIsland;
   private static long lastIslandAt;

   static Bounds activeIsland() {
      if (lastIsland == null || System.nanoTime() - lastIslandAt > 180_000_000L
            || !Core.RENDER_HUD.getBooleanValue()
            || Core.RENDER_HUD_STYLE.getOptionListValue() != HudStyleType.ISLAND) return null;
      return lastIsland;
   }

   private static void panel(GuiContext ctx, int w, int h, double phase) {
      if (IslandGlass.draw(ctx.getGuiGraphics(),0,0,w,h,Math.min(17,h/2),1,phase)) return;
      var g = ctx.getGuiGraphics();
      var pipeline = net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED;
      int cap=Math.min(16,(h-1)/2);
      for (int j=0;j<3;j++) {
         int y = j==0 ? 0 : j==1 ? cap : h-cap;
         int v = j==0 ? 0 : j==1 ? 64 : 80;
         for (int i=0;i<3;i++) {
            int x = i==0 ? 0 : i==1 ? 16 : w-16;
            int u = i==0 ? 0 : i==1 ? 64 : 80;
            g.blit(pipeline, SKIN, x,y,u,v, i==1?w-32:16, j==1?h-2*cap:cap,
                  i==1?16:64, j==1?16:64, 176,144);
         }
      }
   }

   // Samples are tick data. Keep interpolation and drawing at the frame rate.
   private static java.lang.ref.WeakReference<ClientLevel> sampleLevel = new java.lang.ref.WeakReference<>(null);
   private static long sampleSecond = -1;
   private static long sampleTick = Long.MIN_VALUE;
   private static List<Row> sample = List.of();

   private static List<Row> islandRows() {
      var level = Reference.MINECRAFT.level;
      if (level == null || Reference.MINECRAFT.player == null) return List.of();
      long tick = level.getGameTime();
      if (sampleLevel.get() != level) {
         sampleLevel = new java.lang.ref.WeakReference<>(level);
         sampleTick = Long.MIN_VALUE;
         layout = null;
      }
      long second = PrinterSessionTimer.sync();
      if (tick != sampleTick || sampleSecond != second) {
         sampleSecond = second;
         var fresh = liveRows();
         if (!fresh.equals(sample)) sample = fresh;
         sampleTick = tick;
      }
      return sample;
   }

   private record Stat(String value, net.minecraft.world.item.Item icon, int sprite) {}
   private record Line(String text, int x, int y, int color) {}
   private record Icon(net.minecraft.world.item.ItemStack stack, int x, int y, int size, int sprite) {}
   private record Meter(PrintModeType mode, int y, double fraction) {}
   private record Material(net.minecraft.world.item.ItemStack icon, String name, String amount, int amountX) {}
   private record Layout(List<Row> rows, Font font, int page, int width, int height,
                         List<Line> lines, List<Icon> icons, List<Meter> meters, int headerY,
                         String caption, String counter, int counterX, List<Material> materials, Badge badge) {}
   private static Layout layout;
   private static long pageStart, previousFrame, lastBarNanos;
   private static int page;
   private static boolean previewing;
   private static final double[] smoothBars = new double[PrintModeType.values().length];
   private static final boolean[] smoothBarsReady = new boolean[PrintModeType.values().length];

   private static net.minecraft.world.item.Item modeIcon(PrintModeType mode) {
      return switch(mode) {
         case PRINTER -> Items.CRAFTING_TABLE;
         case MINE -> Items.DIAMOND_PICKAXE;
         case TRENCH -> Items.IRON_SHOVEL;
         case FILL -> Items.BRICKS;
         case FLUID -> Items.WATER_BUCKET;
         case BEDROCK -> Items.BEDROCK;
         default -> Items.GRASS_BLOCK;
      };
   }

   private static Layout measure(GuiContext ctx, List<Row> rows, Font font, int page) {
      int width = 230, y = 6;
      List<Missing> missing = List.of();
      for (Row row : rows) {
         if (!row.shortages.isEmpty()) missing = row.shortages;
         else if (row.mode!=null)
            width=Math.max(width,Math.min(360,64+font.width(row.text)+font.width(row.value)+font.width(row.percent)));
         else if (!row.stats.isEmpty()) {
            for (Stat stat:row.stats)
               width=Math.max(width,Math.min(360,22+row.stats.size()*(21+font.width(stat.value))));
         } else width = Math.max(width, Math.min(360, font.width(row.text)+24));
      }
      List<Line> lines = new ArrayList<>();
      List<Icon> icons = new ArrayList<>();
      List<Meter> meters = new ArrayList<>();
      for (Row row:rows) {
         if (row.mode==null) continue;
         icons.add(new Icon(modeIcon(row.mode).getDefaultInstance(),10,y,16,-1));
         int right=width-12;
         if (!row.percent.isEmpty()) {
            right-=font.width(row.percent);
            lines.add(new Line(row.percent,right,y+4,MINT));
            right-=9;
         }
         String value=Glass.fit(ctx,row.value,width-88);
         right-=font.width(value);
         lines.add(new Line(value,right,y+4,0xffc6d7e4));
         lines.add(new Line(Glass.fit(ctx,row.text,Math.max(16,right-39)),31,y+4,-1));
         if (row.bar>=0) meters.add(new Meter(row.mode,y+19,row.bar));
         y+=row.bar>=0?27:21;
      }
      for (Row row:rows) {
         if (row.mode!=null || !row.shortages.isEmpty()) continue;
         if (!row.stats.isEmpty()) {
            int cell=(width-20)/row.stats.size();
            for (int i=0;i<row.stats.size();i++) {
               Stat stat=row.stats.get(i);
               int x=10+i*cell;
               icons.add(new Icon(stat.icon==null?null:stat.icon.getDefaultInstance(),x,y,12,stat.sprite));
               lines.add(new Line(Glass.fit(ctx,stat.value,cell-18),x+16,y+2,
                     stat.sprite<0 ? 0xffc5d6e5 : 0xffedf5ff));
            }
            y+=16;
         } else {
            lines.add(new Line(Glass.fit(ctx,row.text,width-24),12,y+2,AMBER));
            y+=14;
         }
      }
      int headerY = y + 6;
      String caption = "", counter = "";
      int counterX = width - 12;
      List<Material> materials = List.of();
      if (!missing.isEmpty()) {
         int pages = (missing.size()+PAGE_SIZE-1)/PAGE_SIZE;
         if (pages>1) counter = (page+1)+"/"+pages;
         counterX -= font.width(counter);
         caption = Glass.fit(ctx,text("missing",missing.size()),counterX-18);
         materials = new ArrayList<>(PAGE_SIZE);
         int start = page*PAGE_SIZE;
         for (int i=start;i<Math.min(start+PAGE_SIZE,missing.size());i++) {
            Missing shortage = missing.get(i);
            var stack = shortage.item().getDefaultInstance();
            String amount = "×" + shortage.count();
            int amountX = width-12-font.width(amount);
            String name = Glass.fit(ctx,stack.getHoverName().getString(),amountX-38);
            materials.add(new Material(stack,name,amount,amountX));
         }
         y = headerY+12+18*Math.min(missing.size(),PAGE_SIZE);
      }
      var modes=new ArrayList<PrintModeType>();
      for (Row row:rows) if (row.mode!=null) modes.add(row.mode);
      return new Layout(rows,font,page,width,Math.max(38,y+5),lines,icons,meters,headerY,caption,counter,counterX,materials,badgeFor(ctx,modes));
   }

   private static void drawIcon(GuiContext ctx,Icon icon) {
      var g=ctx.getGuiGraphics();
      if (icon.sprite>=0) {
         g.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED,SKIN,
            icon.x,icon.y,148,4+32*icon.sprite,12,12,24,24,176,144);
         return;
      }
      var pose=g.pose();
      pose.pushMatrix();
      try {
         pose.translate(icon.x,icon.y);
         float scale=icon.size/16f;
         pose.scale(scale,scale);
         g.item(icon.stack,0,0);
      } finally { pose.popMatrix(); }
   }

   private static Bounds island(GuiContext ctx, int sw, int sh, boolean preview, List<Row> rows, boolean working) {
      long now = System.nanoTime();
      Font font = ctx.fontRenderer();
      if (layout == null || now-previousFrame > 500_000_000L || previewing != preview) {
         pageStart = now;
         page = 0;
         previewing = preview;
         layout = null;
      }
      previousFrame = now;
      double barDt = lastBarNanos == 0L ? 0.016 : Math.clamp((now - lastBarNanos) / 1_000_000_000.0, 0.0, 0.1);
      lastBarNanos = now;
      int types = rows.getLast().shortages.size();
      int pages = (types+PAGE_SIZE-1)/PAGE_SIZE;
      if (pages <= 1 || page >= pages) {
         page = 0;
         pageStart = now;
      } else if (now-pageStart >= PAGE_TIME) {
         page = (page+1)%pages;
         pageStart = now;
      }
      if (layout == null || layout.page != page || layout.font != font || layout.rows != rows)
         layout = measure(ctx,rows,font,page);
      Layout l = layout;
      double phase=preview?1:motion.phase();
      double horizontal=IslandMotion.ease(phase/.58);
      double vertical=IslandMotion.ease((phase-.24)/.76);
      float wf=(float)(l.badge.width+(l.width-l.badge.width)*horizontal);
      float hf=(float)(26.0+(l.height-26.0)*vertical);
      int w=Math.max(32,Math.round(wf));
      int h=Math.max(26,Math.round(hf));
      IslandMascot.prepare(now,working,isAllModesCompleted(rows),preview,wf);
      float desired=Core.RENDER_HUD_SCALE.getIntegerValue()/100f;
      float fit=Math.min((sw-10f)/wf,(sh-(preview?HudPreviewScreen.reservedHeight(sw):9f))/(hf+IslandMascot.maxTopPx()));
      // A small settling motion, pinned to the top centre rather than the left edge.
      double spring=phase>.58 && phase<1?Math.sin(Math.PI*(phase-.58)/.42):0;
      float scale=Math.max(.001f,Math.min(desired*(float)(1+.018*spring*spring),fit));
      float fx=(sw-wf*scale)*.5f;
      float fy=IslandMascot.topOffsetFloat(scale);
      float centerX=sw*.5f;
      var g=ctx.getGuiGraphics();
      IslandMascot.renderBehind(g,sw,sh,fy,scale);
      var pose=g.pose();
      pose.pushMatrix();
      try {
         pose.translate(fx,fy);
         pose.scale(scale,scale);
         if (phase>0.0 && phase<1.0) {
            pose.scale(wf/w,hf/h);
         }
         panel(ctx,w,h,phase);
         IslandActivity.celebrate(ctx,w,h);
         if(horizontal>=1 && h>l.headerY-16) {
            float start=Math.max(0,l.headerY-16);
            IslandTouch.stock(fx,fy+start*scale,wf*scale,(hf-start)*scale);
         }
         if (horizontal<1) {
            drawIcon(ctx,l.badge.icon);
            ctx.drawString(font,l.badge.label,31,9,0xffd6e6f3,IslandMascot.theme()!=IslandTheme.CLASSIC);
         } else {
            for (Meter m:l.meters) {
               double f = smoothBar(m.mode,m.fraction,barDt,preview);
               if (m.y+6<=h) meter(ctx,12,m.y,w-24,f,m.mode,barDt);
            }
            for (Icon icon:l.icons) if (icon.y+icon.size+3<=h) drawIcon(ctx,icon);
            for (Line line:l.lines) {
               double reveal=phase>=1 || (line.y==10 && line.x==31)?1:
                     Math.min(IslandMotion.ease((phase-.58)/.19),IslandMotion.ease((h-line.y-9)/5.0));
               if (reveal<.02) continue;
               int color=(line.color&0xffffff)|((int)Math.round(255*reveal)<<24);
               ctx.drawString(font,line.text,line.x,line.y,color,IslandMascot.theme()!=IslandTheme.CLASSIC);
            }
         }
         if (horizontal>=1 && !l.materials.isEmpty() && h>=l.headerY+12) {
            ctx.fill(12,l.headerY-4,w-12,l.headerY-3,0x27ffffff);
            ctx.drawString(font,l.caption,12,l.headerY,AMBER,IslandMascot.theme()!=IslandTheme.CLASSIC);
            if (!l.counter.isEmpty()) ctx.drawString(font,l.counter,l.counterX,l.headerY,0xffa4b0bf,IslandMascot.theme()!=IslandTheme.CLASSIC);
            double slide = pages>1 ? Math.max(0,1-(now-pageStart)/220_000_000.0) : 0;
            if (slide>0) pose.translate((float)(5*slide*slide*slide),0);
            for (int i=0;i<l.materials.size();i++) {
               Material item = l.materials.get(i);
               int line = l.headerY+12+18*i;
               if (line+18>h) break;
               g.item(item.icon,10,line);
               ctx.drawString(font,item.name,30,line+4,0xfff3f6fb,IslandMascot.theme()!=IslandTheme.CLASSIC);
               ctx.drawString(font,item.amount,item.amountX,line+4,AMBER,IslandMascot.theme()!=IslandTheme.CLASSIC);
            }
         }
      } finally {
         pose.popMatrix();
      }
      IslandMascot.renderFront(g,sw,sh,centerX,fy,scale,now);
      int by=Math.round(fy);
      int above=Math.min(by,IslandMascot.reservedAboveHeight(scale));
      return IslandActivity.draw(ctx,sw,fx,fy,wf,hf,scale,now,above);
   }

   private static double smoothBar(PrintModeType mode, double target, double dt, boolean preview) {
      double clamped = Math.clamp(target, 0.0, 1.0);
      if (preview || mode == null) {
         return clamped;
      }
      int idx = mode.ordinal();
      if (!smoothBarsReady[idx] || clamped < smoothBars[idx] - 0.15) {
         smoothBarsReady[idx] = true;
         return smoothBars[idx] = clamped;
      }
      double next = smoothBars[idx] + (clamped - smoothBars[idx]) * (1.0 - Math.exp(-dt * 16.0));
      if (Math.abs(clamped - next) < 0.0002) {
         next = clamped;
      }
      return smoothBars[idx] = next;
   }

   private static boolean isAllModesCompleted(List<Row> rows) {
      boolean hasMode = false;
      for (Row row : rows) {
         if (row.mode != null) {
            hasMode = true;
            if (row.bar < 0.9999) {
               return false;
            }
         }
      }
      return hasMode;
   }

   private static void meter(GuiContext ctx,int x,int y,int width,double fraction,PrintModeType mode,double dt) {
      var g=ctx.getGuiGraphics();
      var pipe=net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED;
      g.blit(pipe,SKIN,x,y,148,124,width,3,24,6,176,144);
      float fill=(float)(width*Math.clamp(fraction,0.0,1.0));
      if (fill>0.01f) {
         var pose=g.pose();
         pose.pushMatrix();
         try {
            pose.translate(x,y);
            pose.scale(fill/(float)width,1.0f);
            if(IslandMascot.theme()==IslandTheme.CLASSIC)
               g.blit(pipe,SKIN,0,0,148,108,width,3,24,6,176,144);
            else g.blit(pipe,IslandMascot.theme().atlas(),0,0,0,160,width,3,256,16,256,192);
            IslandActivity.glint(ctx,mode,width,dt);
         } finally {
            pose.popMatrix();
         }
      }
   }

   static List<PrintModeType> selectedModes() {
      List<PrintModeType> active = new ArrayList<>();
      if (ConfigUtils.isPrintMode()) {
         active.add(PrintModeType.PRINTER);
      }

      if (ConfigUtils.isMineMode()) {
         active.add(PrintModeType.MINE);
      }

      if (ConfigUtils.isTrenchMode()) {
         active.add(PrintModeType.TRENCH);
      }

      if (ConfigUtils.isFillMode()) {
         active.add(PrintModeType.FILL);
      }

      if (ConfigUtils.isFluidMode()) {
         active.add(PrintModeType.FLUID);
      }

      if (ConfigUtils.isBedrockMode()) {
         active.add(PrintModeType.BEDROCK);
      }

      return active;
   }

   static Snapshot snapshot(PrintModeType mode,long tick){
         Snapshot snapshot;
         if (mode == PrintModeType.BEDROCK) {
            Progress bedrock = ClientPlayerTickManager.BEDROCK.getProgress(tick);
            double average = bedrock.elapsedTicks() > 0L ? bedrock.completed() * 20.0 / bedrock.elapsedTicks() : 0.0;
            snapshot = new Snapshot(bedrock.completed(), bedrock.total(), average, bedrock.elapsedTicks());
         } else {
            snapshot = mode == PrintModeType.PRINTER ? PlacementProgress.read(tick) : ClientPlayerTickManager.GUI.snapshot(mode, tick);
         }

         return snapshot;
   }

   private static List<PrinterHud.Row> liveRows() {
      ClientLevel level = Reference.MINECRAFT.level;
      if (level == null) {
         return List.of();
      }

      List<PrintModeType> active=selectedModes();
      if (active.isEmpty()) {
         return List.of();
      }

      GuiHandler gui = ClientPlayerTickManager.GUI;
      long tick = level.getGameTime();
      long elapsed = PrinterSessionTimer.sync();
      long remaining = 0L;
      double rate = 0.0;
      List<PrinterHud.Row> rows = new ArrayList<>();
      if (Core.LAG_CHECK.getBooleanValue() && ClientPlayerTickManager.getPacketTick() > Core.LAG_CHECK_MAX.getIntegerValue()) {
         rows.add(new PrinterHud.Row(text("waiting"), PrinterHud.Ink.WARNING, -1.0));
      }

      for (PrintModeType mode : active) {
         Snapshot snapshot=snapshot(mode,tick);
         rows.add(progressRow(mode,snapshot.finished(),snapshot.total()));
         remaining += Math.max(0L, snapshot.total() - snapshot.finished());
         rate += snapshot.rate();
      }

      rows.add(summary(elapsed,remaining,rate));
      appendMaterials(rows,gui.getMaterials(),active.contains(PrintModeType.PRINTER),PlacementProgress.chunks());
      return rows;
   }

   private static PrinterHud.Row progressRow(PrintModeType mode, long finished, long total) {
      double progress = total <= 0L ? -1.0 : (double)finished / total;
      String title = mode.getDisplayName();
      if (Core.RENDER_HUD_STYLE.getOptionListValue()==HudStyleType.ISLAND) {
         String value = total>0 ? finished+" / "+total : mode==PrintModeType.PRINTER ? text("noLoaded") : text("idle");
         String percent = total<=0 ? "" : finished==total ? "100%" : Math.min(999,finished*1000/total)/10.0+"%";
         return new Row(title,Ink.TITLE,progress,List.of(),mode,value,percent,List.of());
      }
      String result = progress < 0.0 ? text("noTarget", title) : text("progress", title, finished, total, Math.round(progress * 100.0));
      return new PrinterHud.Row(result, PrinterHud.Ink.TITLE, progress);
   }

   private static PrinterHud.Row summary(long elapsed, long remaining, double rate) {
      if (Core.RENDER_HUD_STYLE.getOptionListValue()==HudStyleType.ISLAND) {
         String eta=rate>0.01 && remaining>0 ? duration((long)Math.ceil(remaining/rate)) : "—";
         return Row.stats(List.of(new Stat(text("speedShort",String.format(Locale.ROOT,"%.1f",rate)),null,0),
               new Stat(text("elapsedShort",sessionTime(elapsed)),null,1),new Stat(text("etaShort",eta),null,2)));
      }
      return new PrinterHud.Row(
         text(
            "timing",
            String.format(Locale.ROOT, "%.1f", rate),
            sessionTime(elapsed),
            rate > 0.01 && remaining > 0L ? duration((long)Math.ceil(remaining / rate)) : "—"
         ),
         PrinterHud.Ink.SECONDARY,
         -1.0
      );
   }

   private static void appendMaterials(List<PrinterHud.Row> rows, Materials materials, boolean showMissing,int chunks) {
      if (Core.RENDER_HUD_STYLE.getOptionListValue()==HudStyleType.ISLAND) {
         List<Stat> stats=new ArrayList<>();
         stats.add(new Stat(text("blocksShort",materials.blocks()),Items.CHEST,-1));
         stats.add(new Stat(text("boxesShort",materials.shulkers()),Items.SHULKER_BOX,-1));
         if (showMissing) stats.add(new Stat(text("chunks",chunks),Items.GRASS_BLOCK,-1));
         rows.add(Row.stats(stats));
         if (showMissing && !materials.missing().isEmpty()) rows.add(new Row("",Ink.WARNING,-1,materials.missing()));
         return;
      }
      rows.add(new PrinterHud.Row(text("stock", materials.blocks(), materials.shulkers()), PrinterHud.Ink.SECONDARY, -1.0));
      if (showMissing && !materials.missing().isEmpty()) {
         rows.add(new PrinterHud.Row(text("missing", materials.missing().size()), PrinterHud.Ink.WARNING, -1.0));
         int displayed = Math.min(4, materials.missing().size());

         for (int i = 0; i < displayed; i++) {
            Missing missing = (Missing)materials.missing().get(i);
            rows.add(
               new PrinterHud.Row(
                  text("missingItem", missing.item().getDefaultInstance().getHoverName().getString(), missing.count()), PrinterHud.Ink.WARNING, -1.0
               )
            );
         }

         if (displayed < materials.missing().size()) {
            rows.add(new PrinterHud.Row(text("moreMissing", materials.missing().size() - displayed), PrinterHud.Ink.SECONDARY, -1.0));
         }
      }
   }

   private static List<PrinterHud.Row> previewRows() {
      List<PrinterHud.Row> rows = new ArrayList<>();
      var modes=Core.RENDER_HUD_STYLE.getOptionListValue()==HudStyleType.ISLAND ? selectedModes() : List.of(PrintModeType.PRINTER);
      if (modes.isEmpty()) modes=List.of(PrintModeType.PRINTER);
      for (PrintModeType mode:modes) rows.add(progressRow(mode,36L,64L));
      rows.add(summary(30L, 28L, 1.2));
      appendMaterials(rows, new Materials(96, 2, List.of(new Missing(Items.STONE, 12))), modes.contains(PrintModeType.PRINTER),4);
      return rows;
   }

   static String sessionTime(long seconds) {
      return seconds < 3600 ? duration(seconds)
            : String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60);
   }

   private static String duration(long seconds) {
      return String.format(Locale.ROOT, "%d:%02d", seconds / 60L, seconds % 60L);
   }

   private static String text(String key, Object... args) {
      return MessageUtils.translatable("litematica_printer.hud." + key, args).getString();
   }

   public record Bounds(int x, int y, int width, int height) {
      public boolean contains(double mouseX, double mouseY) {
         return mouseX >= this.x && mouseX < this.x + this.width && mouseY >= this.y && mouseY < this.y + this.height;
      }
   }

   private enum Ink {
      TITLE,
      SECONDARY,
      WARNING;
   }

   private record Row(String text, PrinterHud.Ink ink, double bar, List<Missing> shortages,
                      PrintModeType mode,String value,String percent,List<Stat> stats) {
      Row(String text, Ink ink, double bar,List<Missing> shortages) {
         this(text,ink,bar,shortages,null,"","",List.of());
      }
      static Row stats(List<Stat> stats) {
         return new Row("",Ink.SECONDARY,-1,List.of(),null,"","",stats);
      }
      Row(String text, Ink ink, double bar) {
         this(text, ink, bar, List.of());
      }
   }
}
