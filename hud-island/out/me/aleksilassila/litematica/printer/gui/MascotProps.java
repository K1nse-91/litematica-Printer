package me.aleksilassila.litematica.printer.gui;

import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.*;
import net.minecraft.client.model.geom.builders.*;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;

/** One independent material submitted in the player's existing PIP pass. */
public final class MascotProps {
    public static final Identifier TEXTURE=Identifier.fromNamespaceAndPath("litematica-printer","textures/gui/mascot_props.png");
    // The player rolls -90 degrees before the bed's own translation.
    // Local (-drop, along) therefore places the mattress at (along, drop).
    private static final float BED_DROP=6.3f, BED_ALONG=3.8f;
    private static final float FOOT_Y=6f, FOOT_HALF_HEIGHT=1.5f, FOOT_HALF_DEPTH=7f;
    private static final float QUILT_Y=-5.45f;

    static final float COVER_THRESHOLD=.92f;

    static float footProjection(float pitch) {
        double radians=Math.toRadians(pitch);
        return (float)((BED_DROP+FOOT_Y+FOOT_HALF_HEIGHT)*Math.cos(radians)
                +FOOT_HALF_DEPTH*Math.abs(Math.sin(radians)));
    }

    private static Object owner;
    private static MascotProps current;
    private final ModelPart root,head,bed,quilt;
    private final Model.Simple model;
    private static PartDefinition box(PartDefinition parent,String name,int tile,
                                      float x,float y,float z,float w,float h,float d,float angle) {
        var cubes=CubeListBuilder.create().texOffs(tile%4*128,tile/4*64).addBox(-w/2,-h/2,-d/2,w,h,d);
        return parent.addOrReplaceChild(name,cubes,PartPose.offsetAndRotation(x,y,z,0,0,angle));
    }
    private static PartDefinition group(PartDefinition parent,String name) {
        return parent.addOrReplaceChild(name,CubeListBuilder.create(),PartPose.ZERO);
    }
    private MascotProps() {
        MeshDefinition mesh=new MeshDefinition();
        var skull=group(mesh.getRoot(),"skull");
        var santa=group(skull,"SANTA_HAT");
        box(santa,"fur",0,0,-9.4f,0,10,2,10,0);
        box(santa,"felt1",1,0,-11.3f,0,9,2,9,0);
        box(santa,"felt2",1,.3f,-13,0,7.4f,1.8f,7,.08f);
        box(santa,"bend",1,1,-14.5f,0,5,1.8f,5,.21f);
        box(santa,"tip",1,3.4f,-15.2f,0,3.8f,1.9f,3,.32f);
        box(santa,"fold",1,5,-14.1f,0,1.8f,2.6f,2,-.43f);
        box(santa,"pom",0,5.8f,-12.5f,0,2.6f,3,2.6f,0);
        box(santa,"fluff",11,5.8f,-12.5f,0,3,2,2.8f,0);
        var ears=group(skull,"CAT_EARS");
        box(ears,"band",2,0,-8.6f,0,9,1,2,0);
        var crown=group(skull,"CROWN");
        box(crown,"gold",4,0,-9,0,8,2,7,0);
        box(crown,"ruby",5,0,-9.3f,-3.7f,1.7f,1.7f,1,.78f);
        for(int i=-1;i<=1;i++){
            box(crown,"point"+i,4,i*3,-10.6f,-3,1.6f,i==0?2.6f:2,1,0);
            if(i==0)continue;
            box(ears,"base"+i,2,i*3,-10,0,3,3,2,i*.18f);
            box(ears,"tip"+i,2,i*3.5f,-11.8f,0,1.5f,1.6f,2,i*.18f);
            box(ears,"pink"+i,3,i*3,-10,-1,1.6f,2,.4f,i*.18f);
        }
        var sprout=group(skull,"SPROUT");
        box(sprout,"stem",6,0,-10,0,1,4,1,.25f);
        box(sprout,"leaf1",7,-2.3f,-12,0,4,1.6f,2,.46f);
        box(sprout,"leaf2",6,1.4f,-12.5f,0,4,2,2,-.55f);
        var bunny=group(skull,"BUNNY_EARS");
        var horns=group(skull,"DEVIL_HORNS");
        var frog=group(skull,"FROG_HAT");
        box(frog,"cap",7,0,-9.4f,0,9.6f,2.1f,9.6f,0);
        box(frog,"dome",7,0,-10.8f,0,8,1.7f,8,0);
        box(frog,"smile",2,0,-9.6f,-4.85f,1.7f,.4f,.25f,0);
        var bow=skull.addOrReplaceChild("BOW",CubeListBuilder.create(),PartPose.offsetAndRotation(2,-10,-2,0,0,.25f));
        box(bow,"knot",5,0,0,0,2.2f,2.7f,3.3f,0);
        for(int side:new int[]{-1,1}) {
            box(bunny,"ear"+side,11,side*2.4f,-11.3f,0,2.7f,6,1.8f,side*.11f);
            box(bunny,"inner"+side,3,side*2.4f,-11.5f,-.92f,1.3f,4,.3f,side*.11f);
            box(horns,"base"+side,12,side*3,-9.7f,0,3,2.9f,3,side*.4f);
            box(horns,"curve"+side,1,side*3.9f,-11.5f,0,2,2.4f,2,side*.55f);
            box(horns,"tip"+side,5,side*4.3f,-13,0,1,1.9f,1,-side*.2f);
            box(frog,"lid"+side,6,side*2.7f,-11.8f,-2.6f,3.5f,3.5f,3,0);
            box(frog,"eye"+side,11,side*2.7f,-11.9f,-4,2.9f,2.9f,1.3f,0);
            box(frog,"pupil"+side,2,side*2.5f,-11.9f,-4.7f,1.4f,1.8f,.4f,0);
            box(frog,"cheek"+side,3,side*3,-9.5f,-4.85f,1.6f,.65f,.25f,0);
            box(bow,"wing"+side,3,side*2.3f,0,0,3.3f,3.6f,2.6f,-side*.13f);
            box(bow,"rim"+side,14,side*3.8f,-.2f,0,1.5f,4.3f,3,-side*.13f);
            box(bow,"tail"+side,5,side*1.6f,1.4f,1,1.6f,3,1,-side*.5f);
        }
        box(bunny,"tall",11,-2.9f,-15.6f,0,2.5f,3.5f,1.8f,-.15f);
        box(bunny,"pink",3,-2.9f,-15,-.92f,1.2f,2.7f,.3f,-.15f);
        box(bunny,"fold",11,3.7f,-14.7f,-.4f,4,2.5f,2,-.25f);
        box(bunny,"flop",11,5.3f,-13.6f,-.5f,2,2.6f,2,.32f);
        var halo=group(skull,"HALO");
        for(int i=0;i<16;i++){
            double a=i*Math.PI/8;
            halo.addOrReplaceChild("arc"+i,CubeListBuilder.create().texOffs(i%4==0?384:0,i%4==0?192:64)
                    .addBox(-.55f,-.45f,-1,1.1f,.9f,2),PartPose.offsetAndRotation(
                    4.6f*(float)Math.cos(a),-13,4.6f*(float)Math.sin(a),0,-(float)a,0));
        }
        var witch=group(skull,"WITCH_HAT");
        box(witch,"brim",13,0,-9,0,12,1.1f,11,0);
        box(witch,"band",10,0,-10.5f,0,8,2,8,0);
        box(witch,"buckle",4,0,-10.5f,-4.1f,2.8f,2,.5f,0);
        box(witch,"inset",13,0,-10.5f,-4.4f,1.3f,.9f,.3f,0);
        box(witch,"cone",13,-.2f,-12.5f,0,6,2.4f,6,-.12f);
        box(witch,"peak",13,-.8f,-14.5f,0,4,2.4f,4,-.25f);
        box(witch,"tip",13,-2,-16.2f,0,2,2.7f,2,-.65f);
        var cot=group(mesh.getRoot(),"bed");
        // Dimensions along the bed are measured from the neck. Leave the
        // projecting hat brim beyond the short pillow, clear of the sheet.
        float center=6.5f-BED_ALONG;
        box(cot,"frame",8,center,4,0,42,2,16,0);
        box(cot,"sheet",9,center,2,0,40,2,15,0);
        box(cot,"pillow",0,-4-BED_ALONG,0,0,7.1f,3,13,0);
        for(int i:new int[]{-1,1})box(cot,"foot"+i,8,center+i*18,FOOT_Y,0,
                3,2*FOOT_HALF_HEIGHT,2*FOOT_HALF_DEPTH,0);
        var blanket=box(cot,"quilt",10,13.05f-BED_ALONG,QUILT_Y,0,24.3f,13.7f,16.4f,0);
        box(blanket,"edge",0,-11.1f,0,0,2.2f,14,16.7f,0);
        box(blanket,"star",4,-4,0,-8.3f,3,3,.5f,.78f);
        var umbrella=group(mesh.getRoot(),"umbrella");
        box(umbrella,"shaft",9,0,-12,0,.65f,28,.65f,0);
        box(umbrella,"hook",4,-.8f,2,0,2.1f,.8f,1,0);
        box(umbrella,"curl",4,-1.8f,1.4f,0,.7f,1.6f,1,0);
        box(umbrella,"rib",9,-4,-26,4,9,.6f,.7f,0);
        box(umbrella,"canopy",19,-6,-27,7,16,1.5f,20,0);
        box(umbrella,"dome",17,-6,-28.3f,7,12,1.4f,14,0);
        box(umbrella,"finial",4,-6,-29.6f,7,1.6f,1.6f,1.6f,0);
        for(int i:new int[]{-1,1}){
            box(umbrella,"wing"+i,17,-6+i*9,-26,7,3,1.6f,16,i*.26f);
            box(umbrella,"rim"+i,19,-6,-26,7+i*10,13,1.7f,2,0);
        }
        root=LayerDefinition.create(mesh,512,320).bakeRoot();
        head=root.getChild("skull");
        bed=root.getChild("bed");
        quilt=bed.getChild("quilt");
        model=new Model.Simple(root,RenderTypes::entityTranslucent);
    }
    public static Model.Simple forPlayer(Object player) {
        return current!=null && player==owner && (current.head.visible||current.bed.visible||current.root.getChild("umbrella").visible)?current.model:null;
    }
    static void bind(Object player,ModelPart body,ModelPart skull,IslandMascot.Hat hat,float sleeping,float breath) {
        if(current==null)current=new MascotProps();
        owner=player;
        var a=current;
        a.root.loadPose(body.storePose());
        a.root.getChild("umbrella").visible=false;
        a.head.loadPose(skull.storePose());
        a.head.visible=hat!=IslandMascot.Hat.NONE;
        for(var option:IslandMascot.Hat.values())if(option!=IslandMascot.Hat.NONE)
            a.head.getChild(option.name()).visible=option==hat;
        a.head.getChild("HALO").y=breath;
        a.bed.visible=sleeping>COVER_THRESHOLD;
        // Separate bed transform cancels the sleeping player's roll.
        a.bed.zRot=-body.zRot;
        a.bed.x=-BED_DROP;
        a.bed.y=BED_ALONG;
        a.quilt.y=QUILT_Y+breath*.5f;
    }

    static void equip(ModelPart left,boolean rain,float breath){
        var canopy=current.root.getChild("umbrella");
        canopy.visible=rain;
        if(rain){
            float reach=9*(float)Math.cos(left.xRot);
            canopy.x=left.x-reach*(float)Math.sin(left.zRot)+1;
            canopy.y=left.y+reach*(float)Math.cos(left.zRot);
            canopy.z=left.z+9*(float)Math.sin(left.xRot);
            canopy.zRot=.022f*breath;
            canopy.xRot=.036f*breath;
        }
    }
}
