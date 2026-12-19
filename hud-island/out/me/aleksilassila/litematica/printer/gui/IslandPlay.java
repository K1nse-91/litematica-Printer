package me.aleksilassila.litematica.printer.gui;

import java.util.Arrays;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import me.aleksilassila.litematica.printer.config.Configs;
import static me.aleksilassila.litematica.printer.gui.IslandAdvisor.*;

/** Purely cosmetic responses. No inventory operations or player input writes. */
final class IslandPlay {
    static IslandImpulse force=new IslandImpulse();
    private static final long[] taps=new long[5],sneaks=new long[3];
    static long dizzy,feed,spin,dance,fright;
    private static long craving;
    private static boolean shifted;
    private static float health=Float.NaN;
    private static boolean eating;
    private static ItemStack playerFood;
    static long mealStart;
    private static long mealEnd;
    static int snack;
    static float height,fall,swing,chew;
    static boolean held;
    private static double rotation,turnEnd;
    private static long turnAt;
    private static double turnFrom;
    private static float previousX;
    private static boolean pendingDrop;
    private static float targetX,up;

    static void reset(){
        force=new IslandImpulse();
        Arrays.fill(taps,0);Arrays.fill(sneaks,0);
        dizzy=feed=spin=dance=fright=craving=0;
        shifted=eating=held=pendingDrop=false;
        playerFood=null;
        mealStart=mealEnd=0;
        IslandSpeech.releaseSide();
        height=fall=swing=chew=0;
        rotation=turnEnd=turnFrom=turnAt=0;
        health=Float.NaN;
        IslandTouch.clear();
    }
    static boolean series(long[] times,long now,long window){
        System.arraycopy(times,1,times,0,times.length-1);
        times[times.length-1]=now;
        return times[0]!=0 && now-times[0]<=window;
    }
    static void say(String key,long now,double seconds,int color){
        if(is(Kind.PET))cue=null;
        offer(Kind.PET,key,0,now,(long)(seconds*S),color);
    }
    static void tap(float x,float y,boolean right,boolean shift,long now){
        force.hit(x,y);
        if(right){
            turnFrom=rotation;
            turnEnd=360*(Math.floor(rotation/360)+1);
            if(turnEnd-rotation<180)turnEnd+=360;
            turnAt=spin=now;
        }
        boolean dizzyNow=series(taps,now,3*S);
        if(dizzyNow){
            dizzy=now;
            say("dizzy",now,2.5,0xffd278);
            return;
        }
        if(recent(now,dizzy,2.5))return;
        if(right)say("poke"+ThreadLocalRandom.current().nextInt(2),now,1.6,0xffa9ce);
        else if(shift){
            feed=now;snack=ThreadLocalRandom.current().nextInt(4);
            say("snack"+snack,now,2,0xffce89);
        }else pet();
    }
    static void drag(float x,float y,long now){
        if(!held){
            previousX=x;
            say("lift"+ThreadLocalRandom.current().nextInt(2),now,2.8,0x91e8ff);
            held=true;
        }
        targetX=x;up=Math.clamp(y,0,18);
    }
    static void drop(){
        if(held)pendingDrop=true;
        held=false;
        IslandSpeech.releaseSide();
        if(is(Kind.PET) && cue.key().startsWith("lift"))cue=null;
    }
    static void tick(LocalPlayer player,long now){
        boolean crouch=player.isShiftKeyDown();
        boolean manual=!Configs.Special.AUTO_SNEAK_WALK.getBooleanValue() && !danger
                && !player.isSleeping() && !IslandMascot.asleep();
        if(!manual)Arrays.fill(sneaks,0);
        else if(crouch && !shifted && !recent(now,dance,12) && series(sneaks,now,1500000000L)){
            dance=now;say("dance",now,2.5,0xff9cce);
        }
        shifted=crouch;
        float hp=player.getHealth();
        if(!danger && player.isAlive() && hp<health && !recent(now,fright,8)){
            fright=now;say("ouch",now,.9,0xff926e);
        }
        health=hp;
        var stack=player.getUseItem();
        boolean food=player.isUsingItem() && !stack.isEmpty() && consumable(stack);
        if(food){
            if(!eating)mealStart=now;
            if(playerFood==null || !ItemStack.matches(playerFood,stack))playerFood=stack.copy();
        }else if(eating)mealEnd=now;
        else if(now-mealEnd>=300000000L)playerFood=null;
        if(food && !eating && !recent(now,craving,35)
                && offer(Kind.HUNGRY,"hungry",0,now,2700000000L,0xffd994))craving=now;
        eating=food;
    }
    private static boolean consumable(ItemStack stack){
        if(stack.has(DataComponents.FOOD))return true;
        var action=stack.getUseAnimation();
        return action==ItemUseAnimation.EAT || action==ItemUseAnimation.DRINK;
    }

    static ItemStack meal(long now){
        return eating || now-mealEnd<300000000L ? playerFood : null;
    }

    static float lift(long now){
        if(eating || meal(now)==null)return 1;
        float t=Math.clamp((now-mealEnd)/300000000f,0,1);
        return 1-t*t*(3-2*t);
    }

    static boolean blockingMeal(){
        return is(Kind.ALERT) || is(Kind.DONE);
    }

    static boolean biting(long now){
        return !blockingMeal() && !held && height<=.01f && !recent(now,dizzy,2.5)
                && !recent(now,fright,.9) && (meal(now)!=null || food(now)>=0);
    }

    static boolean busy(long now){
        return held||pendingDrop||height>.01f||recent(now,spin,.83)||recent(now,dizzy,2.5)
                ||recent(now,feed,2)||recent(now,dance,2.5)||recent(now,fright,.9)||meal(now)!=null;
    }
    static void step(IslandRoam roam,float width,float dt,long now){
        force.step(dt);
        if(held || pendingDrop){
            float limit=Math.max(0,width/2-24);
            float x=Math.clamp(targetX,-limit,limit);
            swing+=Math.clamp((x-previousX)*.029f,-.45f,.45f);
            previousX=x;
            roam.place(x);
            height=up;fall=0;
            pendingDrop=false;
        }else if(height>0 || fall!=0){
            // Bound the gravity substep so landing stays stable even after a slow frame.
            int n=Math.max(1,(int)Math.ceil(dt*180));
            for(int i=0;i<n;i++){
                fall-=320*dt/n;
                height+=fall*dt/n;
                if(height<=0){
                    height=0;
                    if(fall> -16){fall=0;break;}
                    force.squash.add(Math.min(8,-fall*.065));
                    fall*=-.29f;
                }
            }
        }
        swing=Math.clamp(swing*(float)Math.exp(-dt*7),-.48f,.48f);
        if(turnAt!=0){
            double f=IslandMotion.ease((now-turnAt)/800000000.0);
            rotation=turnFrom+(turnEnd-turnFrom)*f;
            if(f>=1){rotation=turnEnd=turnFrom=0;turnAt=0;}
        }
        chew=(float)Math.sin((meal(now)!=null?now:now-feed)*1e-9*19);
    }
    static float yaw(){return (float)rotation;}
    static boolean priority(){return cue!=null && cue.kind().ordinal()<Kind.PET.ordinal();}
    static int food(long now){return recent(now,feed,2)&&!priority()&&!held&&!recent(now,dizzy,2.5)?snack:-1;}
}
