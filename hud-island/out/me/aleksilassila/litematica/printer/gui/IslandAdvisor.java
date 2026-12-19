package me.aleksilassila.litematica.printer.gui;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.client.Minecraft;
import net.minecraft.world.effect.MobEffects;
import me.aleksilassila.litematica.printer.config.Configs;
import me.aleksilassila.litematica.printer.enums.PrintModeType;
import me.aleksilassila.litematica.printer.handler.ClientPlayerTickManager;
import me.aleksilassila.litematica.printer.handler.handlers.GuiHandler.Snapshot;
import me.aleksilassila.litematica.printer.handler.handlers.GuiHandler.Missing;
import me.aleksilassila.litematica.printer.utils.ConfigUtils;

public final class IslandAdvisor {
    static final long S=1_000_000_000L;
    enum Kind { ALERT, DONE, STAR, REST, STALL, PET, WELCOME, HUNGRY, SIGH, IDLE }
    record Cue(Kind kind,String key,long value,long start,long life,int color){}
    static Cue cue;
    static long completion,petAt,stars,feedback;
    static int pets;
    static boolean danger,lag,rain,packing,working;
    static PrintModeType primary;
    static List<Missing> missing=List.of();
    static final EnumMap<PrintModeType,Double> rates=new EnumMap<>(PrintModeType.class);
    private static final EnumMap<PrintModeType,Snapshot> last=new EnumMap<>(PrintModeType.class);
    private static final Map<String,Long> diagnoses=new HashMap<>();
    private static final Queue<Long> awards=new ArrayDeque<>();
    private static long stalled,shortSince,alertAfter,sighAfter,diagnoseAfter;
    private static String diagnosis;
    private static boolean welcome,fire;
    private static java.lang.ref.WeakReference<Object> level=new java.lang.ref.WeakReference<>(null);

    public static void inventory(boolean pack){packing=pack;feedback=System.nanoTime();}
    static boolean recent(long now,long start,double seconds){return start!=0 && now-start<seconds*S;}
    static boolean is(Kind kind){return cue!=null && cue.kind==kind;}
    static void award(long count){awards.add(count);}
    static boolean offer(Kind k,String key,long value,long now,long life,int color){
        if(cue!=null && now-cue.start<cue.life && cue.kind.ordinal()<=k.ordinal())return false;
        cue=new Cue(k,key,value,now,life,color);
        return true;
    }
    static void pet(){
        long now=System.nanoTime();
        pets++;
        if(is(Kind.PET))cue=null;
        if(offer(Kind.PET,"pet"+ThreadLocalRandom.current().nextInt(3),pets,now,2*S,0xff91c3))petAt=now;
    }

    static void tick(Minecraft mc,long now){
        if(level.get()!=mc.level || (mc.player==null && working)){
            level=new java.lang.ref.WeakReference<>(mc.level);
            welcome=mc.level!=null;
            completion=petAt=stars=feedback=alertAfter=sighAfter=0;
            cue=null;diagnoses.clear();clearWork();
            danger=rain=false;
            IslandActivity.reset();
            IslandPlay.reset();
        }
        if(mc.level==null || mc.player==null)return;
        var p=mc.player;
        fire=p.isOnFire()&&!p.hasEffect(MobEffects.FIRE_RESISTANCE);
        danger=!p.isCreative()&&!p.isSpectator()&&p.isAlive()&&(fire||p.getHealth()<=6);
        IslandPlay.tick(p,now);
        rain=mc.level.dimension().equals(net.minecraft.world.level.Level.OVERWORLD)&&mc.level.isRaining();
        if(!ConfigUtils.isPrinterEnable()){if(working)clearWork();return;}
        var modes=PrinterHud.selectedModes();
        if(modes.isEmpty()){clearWork();return;}
        working=true;primary=modes.getFirst();
        var gui=ClientPlayerTickManager.GUI;
        lag=Configs.Core.LAG_CHECK.getBooleanValue() && ClientPlayerTickManager.getPacketTick()>Configs.Core.LAG_CHECK_MAX.getIntegerValue();
        missing=modes.contains(PrintModeType.PRINTER)?gui.getMaterials().missing():List.of();
        if(missing.isEmpty())shortSince=0;else if(shortSince==0)shortSince=now;
        long tick=mc.level.getGameTime();
        boolean changed=!last.keySet().containsAll(modes)||last.size()!=modes.size(),complete=true;
        last.keySet().retainAll(modes);
        rates.clear();
        for(var mode:modes){
            Snapshot cur=PrinterHud.snapshot(mode,tick);
            rates.put(mode,cur.rate());
            Snapshot old=last.put(mode,cur);
            boolean full=cur.total()>0 && cur.finished()>=cur.total();
            complete&=full;
            if(old==null || cur.elapsedTicks()<old.elapsedTicks()){changed=true;continue;}
            long delta=cur.finished()-old.finished();
            // Newly discovered schematic columns already contain placed blocks.
            if(mode==PrintModeType.PRINTER)delta-=Math.max(0,cur.total()-old.total());
            if(delta>0){PrinterSessionTimer.addBlocks(delta);changed=true;}
            if(full && old.total()>old.finished()){
                completion=now;
                offer(Kind.DONE,"done",0,now,3*S,0x8bffce);
            }
        }
        if(complete || changed || stalled==0){
            stalled=now;diagnosis=null;
            if(is(Kind.STALL))cue=null;
        }
        if(missing.isEmpty() && is(Kind.SIGH))cue=null;
        if(!complete && now-stalled>=30*S){
            var tool=p.getMainHandItem();
            boolean mining=modes.contains(PrintModeType.MINE)||modes.contains(PrintModeType.TRENCH)
                    || modes.contains(PrintModeType.PRINTER)&&(Configs.Break.BREAK_WRONG_BLOCK.getBooleanValue()||Configs.Break.BREAK_WRONG_STATE_BLOCK.getBooleanValue());
            diagnosis=mining && tool.isDamageableItem() && tool.getMaxDamage()-tool.getDamageValue()<=10?"tool"
                    :lag?"lag":!missing.isEmpty()?"missing":"target";
        }
    }

    private static void clearWork(){
        working=lag=false;primary=null;missing=List.of();last.clear();rates.clear();
        shortSince=stalled=diagnoseAfter=0;diagnosis=null;
        if(is(Kind.STALL)||is(Kind.SIGH)||is(Kind.REST))cue=null;
    }

    static void frame(long now,boolean reminder,boolean preview){
        if(cue!=null && now-cue.start>=cue.life)cue=null;
        if(danger && now>=alertAfter && offer(Kind.ALERT,fire?"fire":"health",0,now,3*S,0xff775e))alertAfter=now+15*S;
        if(!awards.isEmpty() && offer(Kind.STAR,"award",awards.peek(),now,4*S,0xffda70)){
            awards.remove();stars=now;
        }
        if(is(Kind.REST)&&!reminder)cue=null;
        if(reminder)offer(Kind.REST,"",0,now,IslandTimer.DISPLAY,0xffffff);
        if(diagnosis!=null && now>=diagnoseAfter && now>=diagnoses.getOrDefault(diagnosis,0L)
                && offer(Kind.STALL,diagnosis,0,now,4*S,0xffca80)){
            diagnoses.put(diagnosis,now+45*S);diagnoseAfter=now+12*S;
        }
        if(welcome&&!preview){
            welcome=!offer(Kind.WELCOME,"welcome"+ThreadLocalRandom.current().nextInt(3),0,now,3*S,0x91e8ff);
        }
        if(shortSince!=0 && now-shortSince>=12*S && now>=sighAfter && offer(Kind.SIGH,"sigh",0,now,2500000000L,0xffb88c))
            sighAfter=now+32*S;
    }
}
