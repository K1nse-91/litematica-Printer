from pathlib import Path
import os,subprocess,zipfile,io,json,re,hashlib
os.environ['JAVA_TOOL_OPTIONS']=''
b='me.aleksilassila.litematica.printer'
base=b.replace('.','/')
from contextlib import nullcontext
script=Path('build.py').read_text(encoding='utf8')
exec(script[:script.index('tools=')])
folder=BUILD
file=BUILD/ARTIFACT
reference=next(Path('..').glob('*Island-v16.jar'),None)
if not reference: print('No V16 reference supplied. Skipping V16 comparison.')
j=Path('D:/jdk25/bin')
test=folder/'Verify.java'
test.write_text("""package me.aleksilassila.litematica.printer.gui;
import java.util.*;
import net.minecraft.client.model.geom.ModelPart;
public class Verify {
    private static final float SLEEP_PITCH=-14f;
    private static final float SKIN_PIVOT=-1.0625f;
    // GuiSkinRenderer translates the skin by -1.601 before the view pitch.
    private static final float SLEEP_COS=(float)Math.cos(Math.toRadians(SLEEP_PITCH));
    private static final float SLEEP_ANCHOR=1.6010001f*SLEEP_COS+SKIN_PIVOT*(1-SLEEP_COS)
            -MascotProps.footProjection(SLEEP_PITCH)/16f;
    private static final class Rig {
        final Object model;
        final ModelPart root;
        final ModelPart head;
        final ModelPart body;
        final ModelPart rightArm;
        final ModelPart leftArm;
        final ModelPart rightLeg;
        final ModelPart leftLeg;

        Rig(Object model, ModelPart root) {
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


 static float preparedYAnchor,preparedRotY,preparedRotX,preparedPixelOffset,playOffset;
 static class Bounds {
   float x=100,y=100,z=100,X=-100,Y=-100,Z=-100;
   void vertex(org.joml.Vector3f v){
     x=Math.min(x,v.x); X=Math.max(X,v.x); y=Math.min(y,v.y); Y=Math.max(Y,v.y); z=Math.min(z,v.z); Z=Math.max(Z,v.z);
   }
   public String toString(){return x+".."+X+", "+y+".."+Y+", "+z+".."+Z;}
   boolean inside(Bounds b){return x>b.x && y>b.y && z>b.z && X<b.X && Y<b.Y && Z<b.Z;}
   boolean apart(Bounds b){return X<b.x||x>b.X||Y<b.y||y>b.Y||Z<b.z||z>b.Z;}
 }
 static Map<String,Bounds> boxes(ModelPart r){
    Map<String,Bounds> map=new TreeMap<>();
    r.visit(new com.mojang.blaze3d.vertex.PoseStack(),(pose,path,i,cube)->{
      Bounds box=map.computeIfAbsent(path,k->new Bounds());
      for(var poly:cube.polygons)for(var p:poly.vertices()){
        var v=new org.joml.Vector3f(p.worldX(),p.worldY(),p.worldZ());
        pose.pose().transformPosition(v);
        box.vertex(v.mul(16));
      }
    });
    return map;
 }
 static void sleepTest(){
   int cases=0;
   for(boolean slim:new boolean[]{false,true}){
    var mesh=net.minecraft.client.model.player.PlayerModel.createMesh(net.minecraft.client.model.geom.builders.CubeDeformation.NONE,slim);
    var player=net.minecraft.client.model.geom.builders.LayerDefinition.create(mesh,64,64).bakeRoot();
    Rig r=new Rig(null,player);
    for(var hat:IslandMascot.Hat.values())for(float breath:new float[]{-.32f,0,.32f})for(float w:new float[]{.9201f,1}){
       for(var part:List.of(r.root,r.head,r.body,r.leftArm,r.rightArm,r.leftLeg,r.rightLeg)){
         part.resetPose(); part.setRotation(-.8f,0,.3f);
       }
       r.root.yRot=0;
       settleIntoBed(r,w);
       MascotProps.bind(r,r.root,r.head,hat,w,breath);
       var bed=boxes(MascotProps.forPlayer(r).root());
       var quilt=bed.get("/bed/quilt");
       var pillow=bed.get("/bed/pillow");
       var sheet=bed.get("/bed/sheet");
       var edge=bed.get("/bed/quilt/edge");
       var body=boxes(player);
       for(var e:body.entrySet()){
          String k=e.getKey();var b=e.getValue();
          if(k.startsWith("/head")){
            assert b.apart(pillow)&&b.apart(sheet)&&b.apart(edge)&&b.apart(quilt):k+" "+b+" vs "+pillow;
          }else{
            assert b.inside(quilt):k+" "+b+" vs "+quilt;
          }
       }
       for(var e:bed.entrySet())if(e.getKey().startsWith("/skull/"+hat+"/")){
           var b=e.getValue();
           assert b.apart(pillow)&&b.apart(sheet)&&b.apart(edge)&&b.apart(quilt):e.getKey()+" "+b+" vs "+pillow;
       }
       for(int side:new int[]{-1,1}){
         var foot=bed.get("/bed/foot"+side);
         double dy=preparedYAnchor+preparedPixelOffset/13.5+SLEEP_COS*(foot.Y/16-1.6010001)+Math.abs(Math.sin(Math.toRadians(preparedRotX)))*foot.Z/16-SKIN_PIVOT*(1-SLEEP_COS);
         assert Math.abs(dy)<1e-5:dy;
       }
       cases++;
    }
   }
   System.out.println("Sleeping skin, hats, quilt and feet PASS "+cases);
 }

 public static void main(String[] args) throws Exception {
    assert IslandTheme.values().length==2;
    for(String old:new String[]{null,"","unknown","CLASSIC","AUTO_GLASS","DARK_GLASS"})
        assert IslandTheme.parse(old)==IslandTheme.DARK_GLASS;
    assert IslandTheme.parse("CLEAR_GLASS")==IslandTheme.CLEAR_GLASS;
    assert IslandTheme.DARK_GLASS.next()==IslandTheme.CLEAR_GLASS;
    assert IslandTheme.CLEAR_GLASS.next()==IslandTheme.DARK_GLASS;
    assert IslandGlass.makePipeline()!=null;
    System.out.println("Pipeline and themes PASS");
    IslandTimer t=new IslandTimer();
    long second=1000000000L;
    PrinterSessionTimer clock=new PrinterSessionTimer();
    assert clock.sample(0,true)==0;
    assert clock.sample(420*second,false)==420*second;
    assert clock.sample(1200*second,true)==420*second;
    assert clock.sample(1379*second,true)==599*second;
    t.tick(0,false,0,true);
    assert !t.idle(119*second) && t.idle(120*second);
    t.tick(1379*second,true,599*second,true); assert !t.visible(1379*second);
    t.tick(1380*second,true,clock.sample(1380*second,true),true);
    assert t.visible(1380*second) && !t.visible(1389*second) && t.minutes()==10;
    int prev=t.index;
    t.tick(1381*second,false,clock.sample(1381*second,false),true);
    t.tick(2000*second,true,clock.sample(2000*second,true),true);
    t.tick(2599*second,true,clock.sample(2599*second,true),true);
    assert t.minutes()==20 && t.index!=prev && t.visible(2599*second);
    t.tick(3199*second,true,clock.sample(3199*second,true),false);
    assert !t.visible(3199*second);
    assert PrinterHud.sessionTime(3599).equals("59:59") && PrinterHud.sessionTime(3661).equals("1:01:01");
    assert IslandMascot.Hat.values().length==11;
    assert IslandTimer.night(13000) && !IslandTimer.night(23000) && IslandTimer.night(38000);
    System.out.println("Timer PASS");
    Object owner=new Object();
    ModelPart root=new ModelPart(List.of(),Map.of()),head=new ModelPart(List.of(),Map.of());
    head.setRotation(.1f,.2f,.3f);
    for(var hat:IslandMascot.Hat.values())for(int i=0;i<2;i++){
       MascotProps.bind(owner,root,head,hat,i,.1f);
       assert MascotProps.forPlayer(new Object())==null;
       var m=MascotProps.forPlayer(owner);
       if(i==0&&hat==IslandMascot.Hat.NONE){assert m==null;continue;}
       assert m.root().getChild("skull").zRot==head.zRot;
       var skull=m.root().getChild("skull");
       for(var item:IslandMascot.Hat.values()) if(item!=IslandMascot.Hat.NONE)
          assert skull.getChild(item.name()).visible==(item==hat);
       assert m.root().getChild("bed").visible==(i==1);
    }
    MascotProps.bind(owner,root,head,IslandMascot.Hat.NONE,0,.1f);
    MascotProps.equip(head,true,.2f);
    assert MascotProps.forPlayer(owner).root().getChild("umbrella").visible;
    assert !IslandTouch.beyondThreshold(2,0,2) && IslandTouch.beyondThreshold(2,.1,2);
    for(double y:new double[]{.1,.28,.52,.78}){
       IslandImpulse left=new IslandImpulse(),right=new IslandImpulse();
       left.hit(-.6,y);right.hit(.6,y);
       left.step(.08);right.step(.08);
       if(y<.28)assert left.squash.x>0 && left.pitch.x>0;
       else if(y<.52)assert left.tilt.x>0 && left.tilt.x==-right.tilt.x && left.yaw.x==-right.yaw.x;
       else if(y<.78)assert left.sway.x>0 && left.sway.x==-right.sway.x;
       else assert left.kick.x>0;
       left.step(2);
       assert Math.abs(left.kick.x)+Math.abs(left.sway.x)+Math.abs(left.tilt.x)+Math.abs(left.squash.x)<.0001;
    }
    for(int hz:new int[]{30,60,144,240}){
        var impulse=new IslandImpulse();
        impulse.hit(-1,.37);
        impulse.step(.05);
        double tilt=impulse.tilt.x;
        impulse.hit(1,.37);
        assert impulse.tilt.x==tilt && impulse.tilt.v<0;
        var r=new IslandRoam();
        IslandPlay.reset();
        IslandPlay.drag(200,50,second);
        IslandPlay.step(r,180,1f/hz,second);
        assert r.x==66 && IslandPlay.height==18;
        IslandPlay.drop();
        boolean bounce=false;
        for(int n=0;n<2*hz;n++){
            IslandPlay.step(r,180,1f/hz,second+n*second/hz);
            assert IslandPlay.height>=0 && IslandPlay.height<=18;
            if(IslandPlay.fall>0)bounce=true;
        }
        assert r.x==66 && IslandPlay.height==0 && bounce;
    }
    IslandAdvisor.cue=null;
    IslandPlay.reset();
    IslandPlay.tap(0,.5f,true,false,second);
    assert IslandAdvisor.cue.key().startsWith("poke");
    IslandPlay.step(new IslandRoam(),180,.016f,second+400000000L);
    assert Math.abs(IslandPlay.yaw()-180)<.01;
    IslandPlay.step(new IslandRoam(),180,.016f,2*second);
    assert IslandPlay.yaw()==0;
    IslandPlay.tap(0,.5f,false,true,2*second);
    assert IslandPlay.food(2*second)>=0 && IslandPlay.food(4*second)<0;
    for(int n=0;n<3;n++)IslandPlay.tap(.5f,.55f,true,false,2*second+(n+1)*100000000L);
    assert IslandAdvisor.cue.key().equals("dizzy");
    IslandAdvisor.cue=null;
    IslandPlay.reset();
    long[] times=new long[3];
    assert !IslandPlay.series(times,1,1500) && !IslandPlay.series(times,700,1500);
    assert IslandPlay.series(times,1450,1500) && !IslandPlay.series(times,2800,1500);
    System.out.println("Hit zones, impulse, drag, landing, spin, snacks, streaks PASS");
    System.out.println("Model PASS");
    sleepTest();
    for(int fps:new int[]{30,60,144,240}){
       IslandRoam r=new IslandRoam();
       float max=0;
       for(int frame=0;frame<fps*50;frame++){
           float w=frame<fps*35?320:Math.max(62,320-(frame-fps*35)*1100f/fps);
           r.step(w,1f/fps,true,false,false);
           assert Math.abs(r.x)<=w/2-24+.001;
           max=Math.max(max,Math.abs(r.x));
       }
       assert max>10;
       for(int i=0;i<fps;i++)r.step(62,1f/fps,true,false,true);
       assert Math.abs(r.x)<.02;
    }
    for(int width:new int[]{75,76,91,152})for(int n=0;n<2000;n++){
       float center=n*.25f;
       int left=IslandRoam.left(center,width,500);
       assert left>=0 && left+width<=500;
       double dx=center-left-width*.5;
       for(double yaw:new double[]{-70,-20,0,15,70}){
          double a=Math.toRadians(yaw);
          double x=dx*Math.cos(a),z=-dx*Math.sin(a);
          assert Math.abs(left+width*.5+x*Math.cos(a)-z*Math.sin(a)-center)<.0001;
       }
    }
    var kinds=IslandAdvisor.Kind.values();
    for(int i=kinds.length-1;i>=0;i--){
       assert IslandAdvisor.offer(kinds[i],"test",0,1,200,0);
       assert !IslandAdvisor.offer(kinds[kinds.length-1],"test",0,1,200,0);
    }
    IslandAdvisor.cue=null;
    PrinterSessionTimer.addBlocks(999);
    IslandAdvisor.frame(1,false,false);
    assert IslandAdvisor.cue==null;
    PrinterSessionTimer.addBlocks(19001);
    for(int threshold:new int[]{1000,5000,10000,20000}){
       IslandAdvisor.frame(threshold*second,false,false);
       assert IslandAdvisor.cue.value()==threshold;
    }
    System.out.println("Movement, priorities and milestones PASS");
 }
}
""")
with zipfile.ZipFile(file) as outer,(zipfile.ZipFile(reference) if reference else nullcontext()) as old:
 assert not outer.testzip()
 for name in [x['file'] for x in json.loads(outer.read('fabric.mod.json'))['jars']]:
  v=Path(name).name.split('-')[0]
  with zipfile.ZipFile(io.BytesIO(outer.read(name))) as sub,(zipfile.ZipFile(io.BytesIO(old.read(next(n for n in old.namelist() if n.startswith('META-INF/jars/'+v+'-'))))) if old else nullcontext()) as prior:
   assert not sub.testzip()
   for part in ('config/Configs$Core.class','gui/IslandMotion.class','gui/IslandChunkTracker.class','gui/PlacementProgress.class','printer/ActionManager.class','guide/guides/ChestGuide.class','guide/guides/WaterGuide.class','printer/PrintTaskController.class'):
    if prior: assert prior.read(base+'/'+part)==sub.read(base+'/'+part)
   assert json.loads(sub.read('litematica-printer.mixins.json'))['client'].count('printer.mc.IslandPropsLayer')==1
   assert json.loads(sub.read('litematica-printer.mixins.json'))['client'].count('printer.mc.SessionClockMixin')==1
   for cls in ('gui/PrinterSessionTimer','gui/IslandMascot','gui/PrinterHud','gui/MascotProps','gui/HudPreviewScreen','mixin/printer/mc/SessionClockMixin'):
    assert sub.read(base+'/'+cls+'.class')==(folder/v/base/(cls+'.class')).read_bytes()
   import struct
   assert struct.unpack('>II',sub.read('assets/litematica-printer/textures/gui/mascot_props.png')[16:24])==(512,320)
   for name2 in ('printer.mc.GlassGraphicsAccessor','printer.mc.GlassRendererMixin','printer.mc.IslandMouseMixin','printer.mc.IslandInventoryMixin'):
    assert json.loads(sub.read('litematica-printer.mixins.json'))['client'].count(name2)==1
   for name2 in ('obsidian','crystal'):
    from PIL import Image
    image=Image.open(io.BytesIO(sub.read('assets/litematica-printer/textures/gui/'+name2+'.png')))
    image.load()
    assert image.size==(256,192) and image.getpixel((128,72))[3]>0
   for name2 in ('work_island','k1nse_mascot'):
    asset='assets/litematica-printer/textures/gui/'+name2+'.png'
    if name2=='work_island':
     icons=Image.open(io.BytesIO(sub.read(asset)))
     assert icons.size==(176,144)
     assert icons.crop((0,0,144,144)).getbbox() is None
     if prior:
      original_icons=Image.open(io.BytesIO(prior.read(asset)))
      assert icons.crop((144,0,176,144)).tobytes()==original_icons.crop((144,0,176,144)).tobytes()
    elif prior: assert sub.read(asset)==prior.read(asset)
   keys=None
   for lang in ['zh_cn','zh_tw','en_us','lzh']:
    d=json.loads(sub.read('assets/litematica-printer/lang/'+lang+'.json'))
    k={a:sorted(re.findall(r'%(?:\d+\$)?[.0-9]*[dfs]',s)) for a,s in d.items()}
    if prior:
     before=json.loads(prior.read('assets/litematica-printer/lang/'+lang+'.json'))
     assert set(d)==set(before)-{'litematica_printer.gui.hud.mascot.theme.'+n for n in ('CLASSIC','AUTO_GLASS')}
    if keys:assert keys==k
    keys=k
   for part in ('gui/IslandImpulse','gui/IslandPlay','gui/MascotItem','mixin/printer/mc/IslandPropsLayer','gui/IslandRoam','gui/IslandActivity','gui/IslandTouch','gui/IslandAdvisor','gui/IslandParticles','mixin/printer/mc/IslandMouseMixin','mixin/printer/mc/IslandInventoryMixin'):
    assert sub.read(base+'/'+part+'.class')==(folder/v/base/(part+'.class')).read_bytes()
   held=sub.read(base+'/gui/MascotItem.class')
   for key in ('ItemModelResolver','THIRD_PERSON_RIGHT_HAND','ItemStackRenderState','CRAFTING_TABLE','DIAMOND_PICKAXE','DIAMOND_SHOVEL','BRICKS','WATER_BUCKET','TNT','COOKIE','GOLDEN_APPLE','SWEET_BERRIES','CAKE'):
    assert key.encode() in held
   assert (b'ItemFeatureRenderer' in held)==(v=='26.1.2')
   assert b'grip' not in sub.read(base+'/gui/MascotProps.class')
   assert len(keys)==798
   print('CRC, Core, lang',v,len(keys),flush=True)
   for part in ('IslandTheme','IslandMascot','IslandGlass','PrinterHud','HudPreviewScreen','IslandSpeech','IslandActivity'):
    bytecode=sub.read(base+'/gui/'+part+'.class')
    assert b'CLASSIC' not in bytecode and b'AUTO_GLASS' not in bytecode
   dest=folder/v
   exec('if True:\n'+script[script.index(' mali='):script.index(' overlay=')]+script[script.index(' libs='):script.index(' hud=')])
   for group in ('io.netty','org.apache.commons','commons-io','org.apache.logging.log4j','org.joml','org.lwjgl','com.google.guava','org.jspecify','com.ibm.icu','org.apache.httpcomponents','org.apache.httpcomponents.client5','org.apache.httpcomponents.core5'):
    for dep in (mods/group).glob('*'):
     jar=next((x for x in dep.rglob('*.jar') if not any(k in x.name for k in ['-sources','-javadoc','-natives'])),None)
     if jar:libs.append(jar)
   packed=folder/(v+'.jar')
   packed.write_bytes(outer.read(name))
   cp=os.pathsep.join(map(str,[packed]+libs))
   signatures=subprocess.check_output([j/'javap.exe','-p','-s','-c','-classpath',cp,'net.minecraft.client.MouseHandler',b+'.utils.AutoInventoryController']).decode(errors='replace')
   assert 'onButton(long, net.minecraft.client.input.MouseButtonInfo, int)' in signatures
   move='(JDDDD)V' if v=='26.3' else '(JDD)V'
   mouse=(dest/base/'mixin/printer/mc/IslandMouseMixin.class').read_bytes()
   assert ('onMove'+move).encode() in mouse and ('descriptor: '+move) in signatures
   assert 'int dropBatch(' in signatures and 'boolean onContainerContent(' in signatures
   assert 'handleContainerInput:(IIILnet/minecraft/world/inventory/ContainerInput;Lnet/minecraft/world/entity/player/Player;)V' in signatures
   mc=subprocess.check_output([j/'javap.exe','-p','-s','-classpath',cp,'net.minecraft.client.Minecraft']).decode()
   assert 'void tick();' in mc and '(Lnet/minecraft/client/gui/screens/Screen;ZZ)V' in mc
   m=dest/'IslandPropsLayer.java'
   method=re.search('method="([^"]+)"',m.read_text())[1].split('renderToTexture')[1]
   desc=subprocess.check_output([j/'javap.exe','-p','-s','-classpath',cp,'net.minecraft.client.gui.render.pip.GuiSkinRenderer']).decode()
   assert method in desc
   subprocess.run([j/'javac.exe','-proc:none','-cp',cp,'-d',str(folder/'tests'),test],check=True)
   res=subprocess.run([j/'java.exe','-ea','-cp',str(folder/'tests')+os.pathsep+cp,b+'.gui.Verify'],stderr=subprocess.PIPE)
   if res.returncode:raise RuntimeError(res.stderr.decode(errors='replace')[:1250])
print(file.stat().st_size,hashlib.sha256(file.read_bytes()).hexdigest())