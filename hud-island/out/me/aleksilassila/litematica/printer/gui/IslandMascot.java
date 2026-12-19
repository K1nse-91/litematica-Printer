package me.aleksilassila.litematica.printer.gui;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** 3D player/mascot doll perched above or peeking behind the Work Island capsule. */
final class IslandMascot {
    enum Mode {
        AUTO("auto"),
        PEEK("peek"),
        SIT("sit"),
        WAVE("wave"),
        SLEEP("sleep"), DAZE("daze"), FLY("fly"), OFF("off");

        final String key;

        Mode(String key) {
            this.key = key;
        }

        Mode next() {
            Mode[] all = values();
            return all[(this.ordinal() + 1) % all.length];
        }
    }

    enum SkinSource {
        K1NSE("k1nse"),
        PLAYER("player");

        final String key;

        SkinSource(String key) {
            this.key = key;
        }

        SkinSource next() {
            return this == K1NSE ? PLAYER : K1NSE;
        }
    }

    private enum Pose {
        PEEK,
        SIT,
        WAVE, SLEEP, DAZE, FLY, WALK
    }

    enum Hat { SANTA_HAT,CAT_EARS,CROWN,SPROUT,BUNNY_EARS,HALO,DEVIL_HORNS,FROG_HAT,BOW,WITCH_HAT,NONE }
    private static Hat hat=Hat.SANTA_HAT;
    private static boolean reminders=true;
    private static final IslandTimer timer=new IslandTimer();
    private static long demo=-1;
    private static Pose target=Pose.PEEK;
    private static float sleep,fly,daze,bubble;
    private static IslandRoam roam=new IslandRoam();
    private static float frameTime,screenX,jump,rainLift;
    private static boolean umbrella;
    private static me.aleksilassila.litematica.printer.enums.PrintModeType tool;
    private static long frameNow;
    private static float playOffset,interaction;
    static boolean asleep(){return sleep>.5f || target==Pose.SLEEP;}
    static float center(float cx,float scale){return cx+roam.x*scale;}

    private static boolean preparedSlim;
    private static IslandTheme theme=IslandTheme.DARK_GLASS;
    static IslandTheme theme(){ensureLoaded();return theme;}
    static void cycleTheme(){theme=theme().next();save();}
    static Hat hat(){ensureLoaded();return hat;}
    static void cycleHat(){hat=Hat.values()[(hat().ordinal()+1)%Hat.values().length];save();}
    static boolean reminders(){ensureLoaded();return reminders;}
    static void toggleReminder(){
        reminders=!reminders();
        demo=reminders?System.nanoTime():-1;
        save();
    }
    private static int demoIndex=-1;
    static void demo(){demoIndex=(demoIndex+1)%8;demo=System.nanoTime();}
    static void clock(long now,boolean enabled,long elapsed){
        timer.tick(now,enabled,elapsed,reminders());
    }
    private static boolean showNotice(long now,boolean preview){
        return preview ? demo>=0 && now-demo<IslandTimer.DISPLAY : timer.visible(now);
    }

    private static final Identifier K1NSE_SKIN =
            Identifier.fromNamespaceAndPath("litematica-printer", "textures/gui/k1nse_mascot.png");
    private static final Path CONFIG_PATH =
            FabricLoader.getInstance().getConfigDir().resolve("litematica_printer_island_mascot.properties");

    private static final long START_WAVE_NANOS = 2_400_000_000L;
    private static final long DONE_WAVE_NANOS = 3_000_000_000L;
    private static final long PREVIEW_CYCLE_NANOS = 3_500_000_000L;
    private static final float SLEEP_PITCH=-14f;
    private static final float SKIN_PIVOT=-1.0625f;
    // GuiSkinRenderer translates the skin by -1.601 before the view pitch.
    private static final float SLEEP_COS=(float)Math.cos(Math.toRadians(SLEEP_PITCH));
    private static final float SLEEP_ANCHOR=1.6010001f*SLEEP_COS+SKIN_PIVOT*(1-SLEEP_COS)
            -MascotProps.footProjection(SLEEP_PITCH)/16f;
    private static final float MODEL_SCALE_BASE = 13.5F;
    private static final float BOX_WIDTH_BASE = 76.0F;
    private static final float BOX_HEIGHT_BASE = 90.0F;
    private static final float PEEK_TOP_PX = 28.0F;
    private static final float SIT_TOP_PX = 37.0F;
    private static final float WAVE_TOP_PX = 47.0F;
    private static final int NORMAL_TOP_PX = 9;

    private static final class Rig {
        final MASCOT_MODEL_TYPE model;
        final ModelPart root;
        final ModelPart head;
        final ModelPart body;
        final ModelPart rightArm;
        final ModelPart leftArm;
        final ModelPart rightLeg;
        final ModelPart leftLeg;

        Rig(MASCOT_MODEL_TYPE model, ModelPart root) {
            this.model = model;
            this.root = root;
            this.head = root.getChild("head");
            this.body = root.getChild("body");
            this.rightArm = root.getChild("right_arm");
            this.leftArm = root.getChild("left_arm");
            this.rightLeg = root.getChild("right_leg");
            this.leftLeg = root.getChild("left_leg");
        }
    }

    private static boolean loaded;
    private static Mode mode = Mode.AUTO;
    private static SkinSource skinSource = SkinSource.K1NSE;

    private static EntityModelSet cachedModels;
    private static Rig wideRig;
    private static Rig slimRig;

    private static boolean wasWorking;
    private static boolean wasCompleted;
    private static boolean wasPreview;
    private static long waveUntilNanos;
    private static long previewStartNanos;
    private static long lastFrameNanos;
    private static long originNanos;

    // Smoothed pose blend weights and camera/vertical placement state.
    private static float peekWeight = 1.0F;
    private static float sitWeight = 0.0F;
    private static float waveWeight = 0.0F;
    private static boolean frontDraw;
    private static float noticeAlpha;

    // Live frame layout shared between prepare -> renderBehind -> renderFront.
    private static boolean preparedVisible;
    private static Rig preparedRig;
    private static Identifier preparedTexture;
    private static float preparedPixelOffset;
    private static float preparedRotX;
    private static float preparedRotY;
    private static float preparedYAnchor;

    private IslandMascot() {
    }

    static Mode mode() {
        ensureLoaded();
        return mode;
    }

    static SkinSource skinSource() {
        ensureLoaded();
        return skinSource;
    }

    static boolean isEnabled() {
        return mode() != Mode.OFF;
    }

    static void cycleMode() {
        ensureLoaded();
        mode = mode.next();
        save();
    }

    static void cycleSkin() {
        ensureLoaded();
        skinSource = skinSource.next();
        save();
    }

    static void reset() {
        roam=new IslandRoam();
        rainLift=jump=playOffset=interaction=0;
        timer.notice=-1;
        demo=-1;
        sleep=fly=daze=bubble=noticeAlpha=sitWeight=waveWeight=0;
        peekWeight=1;
        wasWorking = false;
        wasCompleted = false;
        wasPreview = false;
        waveUntilNanos = 0L;
        previewStartNanos = 0L;
        lastFrameNanos = 0L;
        originNanos = 0L;
        preparedVisible = false;
    }

    static float maxTopPx() {
        return isEnabled() ? 76f : (float) NORMAL_TOP_PX;
    }

    private static float hatBrimPx() {
        return switch (hat) {
            case NONE -> 0f;
            case BUNNY_EARS, WITCH_HAT, SANTA_HAT -> 7.0f;
            case HALO, DEVIL_HORNS, FROG_HAT, SPROUT -> 4.8f;
            default -> 3.5f;
        };
    }

    private static float steadyHeadTopPx() {
        float upright = peekWeight * 12.5f + sitWeight * 16.0f + waveWeight * 27.0f + hatBrimPx();
        return upright * (1f - sleep) + 17.5f * sleep + fly * 5.0f;
    }

    static float currentTopPx() {
        if (!isEnabled()) {
            return NORMAL_TOP_PX;
        }
        float normal=peekWeight * PEEK_TOP_PX + sitWeight * SIT_TOP_PX + waveWeight * WAVE_TOP_PX;
        float base=normal+(39-normal)*sleep+fly*7+rainLift;
        float need = steadyHeadTopPx() + 27.0f;
        base += noticeAlpha * Math.max(0f, need - base);
        // Preserve headroom for the tallest hats only at the very top of a lift.
        return Math.max(base,37*waveWeight+IslandPlay.height);
    }

    static float topOffsetFloat(float islandScale) {
        return isEnabled() ? Math.max((float) NORMAL_TOP_PX, currentTopPx() * islandScale) : (float) NORMAL_TOP_PX;
    }

    static int topOffset(float islandScale) {
        return Math.round(topOffsetFloat(islandScale));
    }

    static int reservedAboveHeight(float islandScale) {
        return isEnabled() ? Math.round(Math.max(0.0F, currentTopPx() - 2.0F) * islandScale) : 0;
    }

    static void prepare(long now, boolean working, boolean completed, boolean preview,float width) {
        frameNow=now;
        IslandTouch.begin(preview,now);
        ensureLoaded();
        preparedVisible = false;
        if (mode == Mode.OFF) {
            IslandTouch.clear();
            lastFrameNanos = now;
            wasWorking = working;
            wasCompleted = completed;
            wasPreview = preview;
            return;
        }

        double dt = lastFrameNanos == 0L ? 0.016 : Math.clamp((now - lastFrameNanos) / 1_000_000_000.0, 0.0, 0.1);
        lastFrameNanos = now;
        if (originNanos == 0L) {
            originNanos = now;
        }
        if (preview != wasPreview) {
            previewStartNanos = now;
            wasPreview = preview;
        }

        if (!preview) {
            if (!wasWorking && working) {
                waveUntilNanos = Math.max(waveUntilNanos, now + START_WAVE_NANOS);
            } else if (working && !wasCompleted && completed) {
                waveUntilNanos = Math.max(waveUntilNanos, now + DONE_WAVE_NANOS);
            } else if (wasWorking && !working && wasCompleted) {
                waveUntilNanos = Math.max(waveUntilNanos, now + DONE_WAVE_NANOS);
            }
            wasWorking = working;
            wasCompleted = completed;
        }

        if (!preview) demo=-1;
        IslandAdvisor.frame(now,showNotice(now,preview),preview);
        target=resolveTargetPose(now,working,preview);
        var cue=IslandAdvisor.cue;
        boolean priority=IslandPlay.priority();
        boolean social=IslandPlay.busy(now) && !priority;
        boolean tap=IslandAdvisor.is(IslandAdvisor.Kind.PET);
        boolean respond=priority || social || tap || IslandAdvisor.is(IslandAdvisor.Kind.WELCOME);
        boolean lifted=IslandPlay.held || IslandPlay.height>.01f;
        boolean mealActive=IslandPlay.biting(now) && IslandPlay.meal(now)!=null;
        if(mealActive && !IslandPlay.blockingMeal())target=Pose.SIT;
        else if(priority || IslandAdvisor.is(IslandAdvisor.Kind.WELCOME))target=Pose.WAVE;
        else if(social || tap){
            if(lifted || IslandAdvisor.recent(now,IslandPlay.dance,2.5))target=Pose.WAVE;
            else if(target==Pose.SLEEP || target==Pose.FLY || target==Pose.DAZE)target=Pose.SIT;
            else if(IslandPlay.biting(now))target=Pose.SIT;
        }
        boolean home=target==Pose.SLEEP;
        frameTime=(float)dt;
        roam.step(width,frameTime,mode==Mode.AUTO,respond||IslandTouch.pressed()||target==Pose.FLY||target==Pose.WAVE,home);
        IslandPlay.step(roam,width,frameTime,now);
        if((home && Math.abs(roam.x)>.05f) || (roam.walk>.08f && !respond && target!=Pose.FLY))target=Pose.WALK;
        umbrella=IslandAdvisor.rain && target!=Pose.SLEEP && target!=Pose.FLY && sleep<.05f && !social;
        tool=working && !respond && (target==Pose.SIT||target==Pose.WALK) && sleep<.05f ? IslandAdvisor.primary:null;
        jump=IslandAdvisor.recent(now,IslandAdvisor.completion,.6)?
                (float)Math.sin((now-IslandAdvisor.completion)*1e-9*Math.PI/.6)*4f:0;
        float alpha = (float) (1.0 - Math.exp(-dt * 14.0));
        interaction+=((social||tap?1:0)-interaction)*alpha;
        rainLift+=((umbrella?8:0)-rainLift)*alpha;
        sleep+=((target==Pose.SLEEP?1:0)-sleep)*alpha;
        fly+=((target==Pose.FLY?1:0)-fly)*alpha;
        daze+=((target==Pose.DAZE?1:0)-daze)*alpha;
        bubble+=((target==Pose.DAZE?1:0)-bubble)*alpha;
        // Reserve the same headroom for every cue, including pet and snack reactions.
        noticeAlpha+=((cue!=null?1:0)-noticeAlpha)*alpha;
        peekWeight += ((target == Pose.PEEK ? 1.0F : 0.0F) - peekWeight) * alpha;
        sitWeight += (((target == Pose.SIT || target==Pose.DAZE) ? 1.0F : 0.0F) - sitWeight) * alpha;
        waveWeight += (((target == Pose.WAVE || target==Pose.WALK || target==Pose.FLY || target==Pose.SLEEP) ? 1.0F : 0.0F) - waveWeight) * alpha;

        float sum = peekWeight + sitWeight + waveWeight;
        if (sum > 0.0001F) {
            peekWeight /= sum;
            sitWeight /= sum;
            waveWeight /= sum;
        } else {
            peekWeight = 1.0F;
        }

        frontDraw = peekWeight < 0.16F;

        Minecraft mc = Minecraft.getInstance();
        boolean slim = true;
        Identifier texture = K1NSE_SKIN;
        if (skinSource == SkinSource.PLAYER && mc.player != null) {
            PlayerSkin playerSkin = mc.player.getSkin();
            if (playerSkin != null && playerSkin.body() != null && playerSkin.body().texturePath() != null) {
                texture = playerSkin.body().texturePath();
                slim = playerSkin.model() == PlayerModelType.SLIM;
            }
        }

        Rig rig = ensureRig(mc, slim);
        if (rig == null) {
            return;
        }

        double t = (now - originNanos) * 1.0e-9;
        applyPose(rig, t);
        preparedSlim=slim;
        preparedRig = rig;
        preparedTexture = texture;
        preparedVisible = true;
    }

    static void renderBehind(GuiGraphicsExtractor g, int sw, int sh, float islandTopYFloat, float islandScale) {
        screenX=center(sw*.5f,islandScale);
        if (!preparedVisible || frontDraw) {
            return;
        }
        int[] box = computeFixedBox(sw, sh);
        if (box == null) {
            return;
        }
        float modelScale = MODEL_SCALE_BASE * islandScale;
        if (modelScale < 4.0F) {
            return;
        }
        int clipBottom = Math.min(sh, Math.round(islandTopYFloat + Math.min(2f,1.1f * islandScale)));
        if (clipBottom <= box[1]) {
            return;
        }
        applyVerticalPlacement(preparedRig, box, islandTopYFloat, islandScale, modelScale);
        g.enableScissor(box[0], 0, box[2], clipBottom);
        g.skin(preparedRig.model, preparedTexture, modelScale, preparedRotX, preparedRotY, SKIN_PIVOT,
                box[0], box[1], box[2], box[3]);
        g.disableScissor();
        g.nextStratum();
    }

    // Match the final pose after walking, prop and spring transforms, not just the blend target.
    private static boolean quietPeek(long now) {
        return target==Pose.PEEK && peekWeight>=.97f && interaction<=.02f
                && !IslandTouch.pressed() && !IslandPlay.busy(now)
                && !IslandAdvisor.is(IslandAdvisor.Kind.PET) && !IslandPlay.priority()
                && !IslandAdvisor.is(IslandAdvisor.Kind.WELCOME)
                && Math.abs(preparedRotY)<6f && Math.abs(preparedRig.root.zRot)<.05f
                && Math.abs(playOffset)<.4f;
    }

    private static boolean restingPaw(ModelPart arm,boolean left) {
        if(left ? umbrella : tool!=null)return false;
        return arm.visible && Math.abs(arm.xRot+1.49f)<.11f && Math.abs(arm.yRot)<.08f
                && Math.abs(arm.zRot-(left?.08f:-.08f))<.08f;
    }

    static void renderFront(GuiGraphicsExtractor g, int sw, int sh, float centerXFloat, float islandTopYFloat, float islandScale, long now) {
        if (!preparedVisible) return;
        centerXFloat=screenX;
        // Use the current blended pose and the same lift offset as the rendered root.
        float brim=switch(hat){
            case NONE -> 0;
            case BUNNY_EARS,WITCH_HAT,SANTA_HAT -> 7.5f;
            case HALO,DEVIL_HORNS,FROG_HAT,SPROUT -> 5;
            default -> 3.5f;
        };
        float top=(26.9f-preparedYAnchor*MODEL_SCALE_BASE-preparedPixelOffset+brim)*(1-sleep)+18*sleep;
        float bottom=frontDraw?8*sitWeight+2*waveWeight+playOffset:1;
        IslandTouch.head(screenX-6*sleep*islandScale,islandTopYFloat-top*islandScale,
                islandTopYFloat+bottom*islandScale,islandScale,7+7*sleep,roam.x,frameTime);
        if (!frontDraw) {
            if (MODEL_SCALE_BASE*islandScale>=4 && quietPeek(now)) {
                g.nextStratum();
                var pose=g.pose();
                pose.pushMatrix();
                try {
                    pose.translate(centerXFloat,islandTopYFloat);
                    pose.scale(islandScale/4,islandScale/4);
                    int w=preparedSlim?3:4;
                    for(int i=0;i<2;i++){
                        // The screen-left UV patch belongs to the doll's right arm.
                        boolean left=i==1;
                        if(!restingPaw(left?preparedRig.leftArm:preparedRig.rightArm,left))continue;
                        int x=i==0?-23:13;
                        g.fill(x-1,-4,x+11,6,0x880b1123);
                        g.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED,preparedTexture,
                                x,-5,i==0?44:36,i==0?29:61,10,10,w,3,64,64);
                        g.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED,preparedTexture,
                                x,-5,i==0?44:52,i==0?45:61,10,10,w,3,64,64);
                    }
                } finally {pose.popMatrix();}
            }
            effects(g,sw,sh,centerXFloat,islandTopYFloat,islandScale,now);
            return;
        }
        int[] box = computeFixedBox(sw, sh);
        if (box == null) {
            return;
        }
        float modelScale = MODEL_SCALE_BASE * islandScale;
        if (modelScale < 4.0F) {
            return;
        }
        applyVerticalPlacement(preparedRig, box, islandTopYFloat, islandScale, modelScale);
        g.nextStratum();
        g.skin(preparedRig.model, preparedTexture, modelScale, preparedRotX, preparedRotY, SKIN_PIVOT,
                box[0], box[1], box[2], box[3]);
        g.nextStratum();
        effects(g,sw,sh,centerXFloat,islandTopYFloat,islandScale,now);
    }

    private static void effects(GuiGraphicsExtractor g,int sw,int sh,float centerXFloat,float islandTopYFloat,float islandScale,long now){
        var cue=IslandAdvisor.cue;
        float faceY=islandTopYFloat+(preparedYAnchor*MODEL_SCALE_BASE+preparedPixelOffset-23)*islandScale;
        IslandParticles.draw(g,centerXFloat,faceY,islandScale,now);
        islandTopYFloat+=playOffset*islandScale;
        float headTopY=islandTopYFloat-steadyHeadTopPx()*islandScale;
        if (cue!=null || bubble>.02f || sleep>.8f) {
            long start=wasPreview?demo:timer.notice;
            IslandSpeech.draw(g,sw,sh,centerXFloat,islandTopYFloat,headTopY,islandScale,now,now-start,
                wasPreview?Math.max(0,demoIndex):timer.index,wasPreview?10:timer.minutes(),bubble,sleep,cue);
        }
        if (waveWeight > 0.35F && sleep+fly+roam.walk+interaction<.1f) {
            double t = (now - originNanos) * 1.0e-9;
            drawWaveStars(g, centerXFloat, islandTopYFloat, islandScale, t, Math.clamp((waveWeight - 0.35F) / 0.65F, 0.0F, 1.0F));
        }
    }

    private static Pose resolveTargetPose(long now, boolean working, boolean preview) {
        if (showNotice(now,preview)) return Pose.WAVE;
        if (mode!=Mode.AUTO && mode!=Mode.OFF) {
            if (!preview && (mode==Mode.SLEEP || mode==Mode.DAZE) && (working || timer.disabled<0))
                return now<waveUntilNanos ? Pose.WAVE : Pose.SIT;
            return Pose.valueOf(mode.name());
        }
        if (preview) return Pose.values()[(int)((now-previewStartNanos)/PREVIEW_CYCLE_NANOS%6)];
        var mc=Minecraft.getInstance();
        if (!working && mc.level!=null && IslandTimer.night(mc.level.getDefaultClockTime())) return Pose.SLEEP;
        if (mc.player!=null && (mc.player.isFallFlying() || mc.player.getAbilities().flying)) return Pose.FLY;
        if (timer.idle(now)) return Pose.DAZE;
        if (now<waveUntilNanos) return Pose.WAVE;
        return working?Pose.SIT:Pose.PEEK;
    }

    private static Rig ensureRig(Minecraft mc, boolean slim) {
        EntityModelSet models = mc.getEntityModels();
        if (models == null) {
            return null;
        }
        if (models != cachedModels) {
            cachedModels = models;
            wideRig = null;
            slimRig = null;
        }
        if (slim) {
            if (slimRig == null) {
                ModelPart root = models.bakeLayer(ModelLayers.PLAYER_SLIM);
                slimRig = new Rig(MASCOT_MAKE_SLIM, root);
            }
            return slimRig;
        }
        if (wideRig == null) {
            ModelPart root = models.bakeLayer(ModelLayers.PLAYER);
            wideRig = new Rig(MASCOT_MAKE_WIDE, root);
        }
        return wideRig;
    }

    private static void applyPose(Rig rig, double t) {
        rig.root.resetPose();
        rig.head.resetPose();
        rig.body.resetPose();
        rig.rightArm.resetPose();
        rig.leftArm.resetPose();
        rig.rightLeg.resetPose();
        rig.leftLeg.resetPose();

        // Peek pose (behind capsule)
        float peekHeadX = 0.08F + (float) Math.sin(t * 2.4) * 0.035F;
        float peekHeadY = (float) Math.sin(t * 1.45) * 0.28F;
        float peekHeadZ = 0.09F + (float) Math.sin(t * 1.85) * 0.045F;
        float peekArmX = -1.49F + (float) Math.sin(t * 2.4) * 0.05F;
        float peekLeftArmZ = 0.08F;
        float peekRightArmZ = -0.08F;
        float peekRotX = -3.0F;
        float peekRotY = (float)Math.sin(t * 1.15)*2;
        float peekOffsetPx = 1.6F + (float) Math.sin(t * 2.4) * .18F;

        // Sit pose (swinging legs over capsule rim)
        float swing = (float) Math.sin(t * 4.4) * 0.34F;
        float sitHeadX = 0.06F + (float) Math.sin(t * 2.1) * 0.045F;
        float sitHeadY = (float) Math.sin(t * 1.1) * 0.24F;
        float sitHeadZ = -0.06F + (float) Math.sin(t * 1.5) * 0.035F;
        float sitLeftLegX = -1.20F + swing;
        float sitRightLegX = -1.20F - swing;
        float sitLeftLegZ = -0.08F;
        float sitRightLegZ = 0.08F;
        float sitLeftLegY = -0.10F;
        float sitRightLegY = 0.10F;
        float sitLeftArmX = -0.35F + (float) Math.sin(t * 2.3) * 0.07F;
        float sitRightArmX = -0.35F - (float) Math.sin(t * 2.3) * 0.07F;
        float sitLeftArmZ = -0.22F;
        float sitRightArmZ = 0.22F;
        float sitRotX = -9.0F;
        float sitRotY = 18.0F + (float) Math.sin(t * 0.85) * 5.0F;
        float sitOffsetPx = 1.5F + (float) Math.sin(t * 2.2) * 0.45F;

        // Wave pose (standing & waving hello on top)
        float waveHeadX = -0.03F + (float) Math.sin(t * 2.7) * 0.035F;
        float waveHeadY = -0.14F + (float) Math.sin(t * 2.4) * 0.12F;
        float waveHeadZ = 0.09F;
        float waveLeftArmZ = -2.35F + (float) Math.sin(t * 9.5) * 0.36F;
        float waveLeftArmX = -0.22F;
        float waveRightArmZ = 0.18F;
        float waveRightArmX = -0.08F;
        float waveLeftLegZ = -0.05F;
        float waveRightLegZ = 0.05F;
        float hop = (float) (0.5 - 0.5 * Math.cos(t * 5.6)) * 1.35F;
        float waveRotX = -8.0F;
        float waveRotY = 14.0F + (float) Math.sin(t * 1.25) * 5.0F;
        float waveOffsetPx = 1.5F - hop;

        rig.head.xRot = peekWeight * peekHeadX + sitWeight * sitHeadX + waveWeight * waveHeadX;
        rig.head.yRot = peekWeight * peekHeadY + sitWeight * sitHeadY + waveWeight * waveHeadY;
        rig.head.zRot = peekWeight * peekHeadZ + sitWeight * sitHeadZ + waveWeight * waveHeadZ;

        rig.leftArm.xRot = peekWeight * peekArmX + sitWeight * sitLeftArmX + waveWeight * waveLeftArmX;
        rig.leftArm.zRot = peekWeight * peekLeftArmZ + sitWeight * sitLeftArmZ + waveWeight * waveLeftArmZ;
        rig.rightArm.xRot = peekWeight * peekArmX + sitWeight * sitRightArmX + waveWeight * waveRightArmX;
        rig.rightArm.zRot = peekWeight * peekRightArmZ + sitWeight * sitRightArmZ + waveWeight * waveRightArmZ;

        rig.leftLeg.xRot = sitWeight * sitLeftLegX;
        rig.leftLeg.yRot = sitWeight * sitLeftLegY;
        rig.leftLeg.zRot = sitWeight * sitLeftLegZ + waveWeight * waveLeftLegZ;
        rig.rightLeg.xRot = sitWeight * sitRightLegX;
        rig.rightLeg.yRot = sitWeight * sitRightLegY;
        rig.rightLeg.zRot = sitWeight * sitRightLegZ + waveWeight * waveRightLegZ;

        preparedRotX = peekWeight * peekRotX + sitWeight * sitRotX + waveWeight * waveRotX;
        preparedRotY = peekWeight * peekRotY + sitWeight * sitRotY + waveWeight * waveRotY;

        float modelHeightFactor = peekWeight * 1.10F + sitWeight * 0.851F + waveWeight * 0.101F;
        float offsetPx = peekWeight * peekOffsetPx + sitWeight * sitOffsetPx + waveWeight * waveOffsetPx;
        preparedYAnchor = modelHeightFactor;
        preparedPixelOffset = offsetPx;
        rig.head.zRot+=daze*(.38f+.07f*(float)Math.sin(t*1.2))+noticeAlpha*.16f;
        rig.head.xRot+=daze*.19f;
        rig.leftArm.zRot+=fly*(-1.49f-rig.leftArm.zRot);
        rig.rightArm.zRot+=fly*(1.49f-rig.rightArm.zRot);
        rig.leftArm.xRot*=1-fly;
        rig.rightArm.xRot*=1-fly;
        rig.root.xRot=-.32f*fly;
        preparedPixelOffset+=fly*(-4f+1.6f*(float)Math.sin(t*3)-offsetPx);
        rig.leftArm.zRot*=1-sleep;
        rig.rightArm.zRot*=1-sleep;
        float breath=.32f*(float)Math.sin(t*2.1);
        float walk=roam.walk;
        float stepSwing=(float)Math.sin(roam.stride);
        preparedRotY=preparedRotY*(1-walk)+roam.turn;
        rig.leftLeg.xRot+=(stepSwing*.66f-rig.leftLeg.xRot)*walk;
        rig.rightLeg.xRot+=(-stepSwing*.66f-rig.rightLeg.xRot)*walk;
        rig.leftArm.zRot*=1-walk;
        rig.rightArm.zRot*=1-walk;
        rig.leftArm.xRot+=(-stepSwing*.55f-rig.leftArm.xRot)*walk;
        rig.rightArm.xRot+=(stepSwing*.55f-rig.rightArm.xRot)*walk;
        if(tool!=null){
            rig.rightArm.xRot=-.62f+.063f*(float)Math.sin(t*6)+walk*stepSwing*.14f;
            rig.rightArm.zRot=.18f;
        }
        if(umbrella){rig.leftArm.xRot=-1.24f;rig.leftArm.zRot=-.18f;}
        if(IslandAdvisor.is(IslandAdvisor.Kind.PET) && IslandAdvisor.cue.key().startsWith("pet")){
            rig.rightArm.xRot=-1.96f;rig.rightArm.zRot=-.55f;
            if(!umbrella){rig.leftArm.xRot=-1.96f;rig.leftArm.zRot=.55f;}
        }
        if(umbrella && target==Pose.WAVE)rig.rightArm.zRot=2.3f+.3f*(float)Math.sin(t*10);
        rig.head.yRot-=IslandTouch.lookX*.42f;
        rig.head.xRot+=roam.look*.42f-IslandTouch.lookY*.24f;
        rig.head.zRot+=roam.look*.23f;
        if(IslandAdvisor.is(IslandAdvisor.Kind.SIGH)) {
            float sigh=(float)Math.sin(Math.PI*Math.clamp((System.nanoTime()-IslandAdvisor.cue.start())/2.5e9,0,1));
            rig.head.zRot+=.28f*sigh;
            rig.head.xRot+=.17f*sigh;
        }
        if(IslandAdvisor.is(IslandAdvisor.Kind.ALERT)){
            rig.rightArm.zRot=2.34f+.47f*(float)Math.sin(t*17);
            if(!umbrella)rig.leftArm.zRot=-2.34f+.47f*(float)Math.sin(t*17);
        }
        playOffset=-jump-walk*(float)Math.abs(stepSwing)*1.1f;
        play(rig,t);
        preparedPixelOffset+=playOffset;
        breathing=breath;
        if(sleep>0) settleIntoBed(rig,sleep);
    }

    // Resolve after locomotion, look and touch. The last 8% must be fully
    // settled on the same frame that the blanket appears, even at high FPS.
    private static void settleIntoBed(Rig r,float weight) {
        float blend=Math.min(1f,weight/MascotProps.COVER_THRESHOLD);
        float stay=1-blend;
        r.root.zRot=stay*r.root.zRot-blend*1.5707963f;
        r.root.x=-8*blend;
        r.root.xRot*=stay;
        r.head.xRot*=stay;
        r.head.yRot=stay*r.head.yRot-.04f*blend;
        r.head.zRot=stay*r.head.zRot+.024f*blend;
        r.body.y+=1.35f*blend;
        r.body.xRot*=stay;
        r.body.zRot*=stay;
        tuckArm(r.leftArm,blend);
        tuckArm(r.rightArm,blend);
        straightenLeg(r.leftLeg,stay);
        straightenLeg(r.rightLeg,stay);
        preparedRotY*=stay;
        preparedRotX=stay*preparedRotX+blend*SLEEP_PITCH;
        preparedYAnchor=stay*preparedYAnchor+blend*SLEEP_ANCHOR;
        preparedPixelOffset*=stay;
        playOffset*=stay;
    }

    private static void tuckArm(ModelPart arm,float blend) {
        float stay=1-blend;
        arm.x*=1-.62f*blend;
        arm.y+=2*blend;
        arm.z-=3*blend;
        arm.xRot=stay*arm.xRot-.08f*blend;
        arm.yRot*=stay;
        arm.zRot*=stay;
    }

    private static void straightenLeg(ModelPart leg,float stay) {
        leg.xRot*=stay;
        leg.yRot*=stay;
        leg.zRot*=stay;
    }

    private static void play(Rig r,double t){
        long now=frameNow;
        var force=IslandPlay.force;
        float kick=force.kick.get(),lean=force.sway.get();
        r.head.zRot+=force.tilt.get();
        r.head.yRot+=force.yaw.get();
        r.head.xRot+=force.pitch.get();
        r.root.zRot+=lean;
        r.rightArm.zRot+=lean*1.6f;
        r.leftArm.zRot-=lean*1.6f;
        r.leftLeg.xRot+=kick;
        r.rightLeg.xRot-=kick;
        r.body.zRot+=kick*.09f;
        playOffset+=force.squash.get()*3.2f;
        if(IslandPlay.priority() && !IslandPlay.biting(now))return;
        preparedRotY=preparedRotY*(1-interaction)+IslandPlay.yaw();
        playOffset-=IslandPlay.height;
        if(IslandPlay.held || IslandPlay.height>.01f){
            float flail=(float)Math.sin(t*25);
            r.root.zRot+=IslandPlay.swing;
            r.leftLeg.xRot=flail*.95f;r.rightLeg.xRot=-flail*.95f;
            r.leftArm.zRot=-1.7f+.53f*flail;r.rightArm.zRot=1.7f+.53f*flail;
            return;
        }
        if(IslandAdvisor.recent(now,IslandPlay.spin,.5))
            playOffset-=3.4f*(float)Math.sin((now-IslandPlay.spin)*Math.PI/500000000);
        if(IslandAdvisor.recent(now,IslandPlay.dizzy,2.5)){
            double a=(now-IslandPlay.dizzy)*1e-8;
            r.head.zRot+=.38f*(float)Math.sin(a);
            r.head.xRot+=.28f*(float)Math.cos(a);
        }else if(IslandAdvisor.recent(now,IslandPlay.fright,.9)){
            double age=(now-IslandPlay.fright)*1e-9;
            playOffset-=4*(float)Math.sin(Math.min(1,age/.42)*Math.PI);
            r.head.y+=1.2f;r.head.xRot+=.22f;
            r.leftArm.xRot=r.rightArm.xRot=-2.06f;
            r.leftArm.yRot=.32f;r.rightArm.yRot=-.32f;
        }else if(IslandPlay.biting(now)){
            float lift=IslandPlay.lift(now),chew=IslandPlay.chew;
            r.head.xRot+=(.2f+.13f*chew)*lift;
            r.body.xRot+=.12f*lift;
            float reach=-1.72f+.11f*chew;
            r.leftArm.xRot+=(reach-r.leftArm.xRot)*lift;
            r.rightArm.xRot+=(reach-r.rightArm.xRot)*lift;
            r.leftArm.zRot*=1-lift;
            r.rightArm.zRot*=1-lift;
            r.leftArm.yRot=(.38f+.05f*chew)*lift;
            r.rightArm.yRot=-r.leftArm.yRot;
        }else if(IslandAdvisor.recent(now,IslandPlay.dance,2.5)){
            double a=(now-IslandPlay.dance)*1e-9*14;
            float down=.5f-.5f*(float)Math.cos(a);
            playOffset+=3*down;
            r.body.xRot+=down*.48f;
            r.leftLeg.xRot-=down*.6f;r.rightLeg.xRot-=down*.6f;
            r.leftArm.zRot=-.65f;r.rightArm.zRot=.65f;
            r.root.zRot+=.12f*(float)Math.sin(a*.5);
        }
    }

    private static float breathing;
    private static void applyVerticalPlacement(Rig rig, int[] box, float islandTopYFloat, float islandScale, float modelScale) {
        float pixelOffset = preparedPixelOffset * islandScale;
        float desiredY1 = islandTopYFloat + pixelOffset + preparedYAnchor * modelScale;
        float cosPitch = Math.max(0.5F, (float) Math.cos(Math.toRadians(preparedRotX)));
        rig.root.y = ((desiredY1 - box[3]) / (modelScale * cosPitch)) * 16.0F;
        // GuiSkinRenderer rotates about -Y. Undo that rotation for subpixel screen X.
        float dx=(screenX-(box[0]+box[2])*.5f)*16/modelScale;
        double yaw=Math.toRadians(preparedRotY);
        rig.root.x+=dx*(float)Math.cos(yaw);
        rig.root.z-=dx*(float)Math.sin(yaw);
        MascotProps.bind(rig.model,rig.root,rig.head,hat,sleep,breathing);
        MascotProps.equip(rig.leftArm,umbrella,breathing);
        boolean biting=IslandPlay.biting(frameNow);
        var eatingStack=biting?IslandPlay.meal(frameNow):null;
        if(biting && eatingStack==null)
            eatingStack=MascotItem.snack(IslandPlay.food(frameNow));
        MascotItem.prepare(rig.model,rig.root,rig.rightArm,preparedSlim,tool,eatingStack,
                IslandPlay.chew,IslandPlay.lift(frameNow));
    }

    // Keep the PIP framebuffer size fixed per screen/config scale so GPU textures are never reallocated mid-animation.
    private static int[] computeFixedBox(int sw, int sh) {
        float desired = me.aleksilassila.litematica.printer.config.Configs.Core.RENDER_HUD_SCALE.getIntegerValue() / 100.0F;
        float boxScale = Math.clamp(Math.min(desired, Math.min((sw - 10.0F) / BOX_WIDTH_BASE, (sh - 9.0F) / BOX_HEIGHT_BASE)), 0.1F, 4.0F);
        int boxW = Math.max(24, Math.min(sw, Math.round(BOX_WIDTH_BASE * boxScale)));
        int boxH = Math.max(24, Math.min(sh, Math.round(BOX_HEIGHT_BASE * boxScale)));
        if (boxW < 8 || boxH < 8) {
            return null;
        }
        int x0 = IslandRoam.left(screenX,boxW,sw);
        return new int[]{x0, 0, x0 + boxW, boxH};
    }

    private static void drawWaveStars(GuiGraphicsExtractor g, float centerX, float islandTopY, float islandScale, double t, float alpha) {
        float pulse1 = 0.55F + 0.45F * (float) Math.sin(t * 6.5);
        float pulse2 = 0.55F + 0.45F * (float) Math.cos(t * 5.2);
        drawStar(g, centerX + 13.0F * islandScale, islandTopY - 23.0F * islandScale,
                Math.max(2.0F, 3.0F * islandScale), alpha * pulse1);
        drawStar(g, centerX + 19.0F * islandScale, islandTopY - 15.0F * islandScale,
                Math.max(1.0F, 2.0F * islandScale), alpha * pulse2);
    }

    private static void drawStar(GuiGraphicsExtractor g, float cx, float cy, float arm, float alpha) {
        int a = Math.clamp(Math.round(alpha * 255.0F), 0, 255);
        if (a < 16 || cy < 1.0F) {
            return;
        }
        int aPx = Math.max(1, Math.round(arm));
        int outer = (a << 24) | 0xFFEE9A;
        int core = (a << 24) | 0xFFFABA;
        var pose = g.pose();
        pose.pushMatrix();
        try {
            pose.translate(cx, cy);
            g.fill(-aPx, 0, aPx + 1, 1, outer);
            g.fill(0, -aPx, 1, aPx + 1, outer);
            g.fill(0, 0, 1, 1, core);
        } finally {
            pose.popMatrix();
        }
    }

    private static void ensureLoaded() {
        if (loaded) {
            return;
        }
        loaded = true;
        if (!Files.isRegularFile(CONFIG_PATH)) {
            return;
        }
        try (var reader = Files.newBufferedReader(CONFIG_PATH)) {
            Properties props = new Properties();
            props.load(reader);
            theme=IslandTheme.parse(props.getProperty("theme"));
            reminders=Boolean.parseBoolean(props.getProperty("reminders","true"));
            try {hat=Hat.valueOf(props.getProperty("hat","SANTA_HAT"));}catch(IllegalArgumentException ignored){}
            String m = props.getProperty("mode", "");
            for (Mode value : Mode.values()) {
                if (value.key.equalsIgnoreCase(m)) {
                    mode = value;
                    break;
                }
            }
            String s = props.getProperty("skin", "");
            for (SkinSource value : SkinSource.values()) {
                if (value.key.equalsIgnoreCase(s)) {
                    skinSource = value;
                    break;
                }
            }
        } catch (Exception ignored) {
        }
    }

    private static void save() {
        try {
            Files.createDirectories(CONFIG_PATH.getParent());
            Properties props = new Properties();
            props.setProperty("theme",theme.name());
            props.setProperty("hat",hat.name());
            props.setProperty("reminders",Boolean.toString(reminders));
            props.setProperty("mode", mode.key);
            props.setProperty("skin", skinSource.key);
            try (var writer = Files.newBufferedWriter(CONFIG_PATH)) {
                props.store(writer, "Litematica Printer Work Island Mascot");
            }
        } catch (Exception ignored) {
        }
    }
}
