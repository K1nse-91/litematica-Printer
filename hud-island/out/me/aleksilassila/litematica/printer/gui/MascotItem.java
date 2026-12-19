package me.aleksilassila.litematica.printer.gui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import me.aleksilassila.litematica.printer.enums.PrintModeType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.*;

/** Resolve on the client during extraction, consume only in this doll's PIP pass. */
public final class MascotItem {
    private static final ItemStackRenderState state=new ItemStackRenderState();
    private static Object owner;
    private static ModelPart body,arm;
    private static boolean eating,slim,block;
    private static float bite,lift;
    private static ItemStack sample;

    static ItemStack snack(int index){
        return sample(switch(index){
            case 0 -> Items.COOKIE;
            case 1 -> Items.GOLDEN_APPLE;
            case 2 -> Items.SWEET_BERRIES;
            default -> Items.CAKE;
        });
    }

    private static ItemStack sample(Item item){
        if(sample==null || sample.getItem()!=item)sample=item.getDefaultInstance();
        return sample;
    }

    static void prepare(Object model,ModelPart root,ModelPart right,boolean narrow,PrintModeType mode,
                        ItemStack eatingStack,float chew,float raise){
        owner=null;
        eating=eatingStack!=null && !eatingStack.isEmpty();
        if(!eating && mode==null)return;
        var mc=Minecraft.getInstance();
        if(mc.player==null || mc.level==null)return;
        lift=raise;
        ItemStack stack=eating?eatingStack:sample(switch(mode){
            case MINE -> Items.DIAMOND_PICKAXE;
            case TRENCH -> Items.DIAMOND_SHOVEL;
            case FILL -> Items.BRICKS;
            case FLUID -> Items.WATER_BUCKET;
            case BEDROCK -> Items.TNT;
            default -> Items.CRAFTING_TABLE;
        });
        state.clear();
        mc.getItemModelResolver().updateForLiving(state,stack,
                eating?ItemDisplayContext.FIXED:ItemDisplayContext.THIRD_PERSON_RIGHT_HAND,mc.player);
        if(state.isEmpty())return;
        owner=model;body=root;arm=right;slim=narrow;block=stack.getItem() instanceof BlockItem;bite=chew;
    }

    public static void draw(Object model,PoseStack pose,SubmitNodeCollector submit){
        if(model!=owner || owner==null)return;
        pose.pushPose();
        try {
            body.translateAndRotate(pose);
            if(eating){
                float s=(block?.44f:.62f)*lift;
                pose.translate(0,(-0.7f-1.1f*bite*lift+6.5f*(1-lift))/16f,-7.8f/16f);
                pose.rotate(Axis.ZP.rotationDegrees(180));
                pose.rotate(Axis.XP.rotationDegrees(-14f+12f*bite*lift));
                pose.scale(s,s,s);
            }else{
                arm.translateAndRotate(pose);
                // Same basis as ItemInHandLayer. Offset before rotating so -Z is sleeve-local.
                pose.translate((slim?-1.05f:-1.55f)/16,10f/16,(block?-4.95f:-3.7f)/16);
                pose.rotate(Axis.XP.rotationDegrees(-90));
                pose.rotate(Axis.YP.rotationDegrees(180));
                pose.scale(.89f,.89f,.89f);
            }
            state.submit(pose,submit,15728880,OverlayTexture.NO_OVERLAY,0);
        } finally {pose.popPose();}
    }
    // LEGACY_BRIDGE
}
