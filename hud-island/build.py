from pathlib import Path
import os,subprocess,zipfile,json,io
os.environ['JAVA_TOOL_OPTIONS']=''
VERSION='1.1.0+261220'
VERSIONS=('26.1.2','26.2','26.3')
BUILD=Path('build-'+VERSION)
ARTIFACT=f'litematica-printer-26.1-26.3-ZzYoK-{VERSION}.jar'
root=Path('D:/devtools/gradle-home/caches')
mods=root/'modules-2/files-2.1'
profileJar=Path('D:/Axolotl/Roaming/red.ghs.axolotl/profiles/26.3-Fabric 0.20.1/mods/litematica-printer-26.1-26.3-ZzYoK-Island-v6.jar')
orig=Path('v8-source/litematica-printer-26.1-26.3-ZzYoK-Island-v8.jar')
sub='me/aleksilassila/litematica/printer'
src=Path('out')/sub
tools=BUILD/'tools'
tools.mkdir(exist_ok=True,parents=True)
for v in VERSIONS:
 dest=BUILD/v
 dest.mkdir(parents=True,exist_ok=True)
 mali=next((profileJar.parent if v=='26.3' else mods/'fi.dy.masa.malilib').rglob('malilib-fabric-'+v+'-*.jar'))
 overlay=Path('IslandOverlay.java').read_text(encoding='utf-8').replace('HUD_CLASS','Gui' if v=='26.1.2' else 'Hud')
 overlay=overlay.replace('HUD_HIDDEN','net.minecraft.client.Minecraft.getInstance().options.hideGui' if v=='26.1.2' else '((net.minecraft.client.gui.Hud)(Object)this).isHidden()')
 (dest/'IslandOverlay.java').write_text(overlay,encoding='utf-8')
 libs=[next(profileJar.parent.glob('Jade-mc26.3-*.jar')),next(Path('.').glob('dsh'+v+'-*.jar')),next((mods/'net.fabricmc/sponge-mixin').rglob('sponge-mixin-*.jar')),Path(v+'.jar'),root/'fabric-loom'/v/'minecraft-client.jar',mali]
 for lib in ['org.joml','com.mojang','com.google.guava','org.slf4j','org.jetbrains','net.fabricmc/fabric-loader','com.google.code.gson','it.unimi.dsi']:
  libs.extend(p for p in (mods/lib).rglob('*.jar') if not p.name.endswith('-sources.jar') and not p.name.endswith('-javadoc.jar'))
 hud=(src/'gui/PrinterHud.java').read_text(encoding='utf-8')
 hud=hud.replace('HUD_PREVIEW','mc.screen instanceof HudPreviewScreen' if v=='26.1.2' else 'mc.gui==null || mc.gui.screen() instanceof HudPreviewScreen')
 progress=(src/'gui/PlacementProgress.java').read_text(encoding='utf-8')
 if v=='26.1.2':
  progress=progress.replace('getMinLayerBoundary()', 'getLayerMin()').replace('getMaxLayerBoundary()', 'getLayerMax()')
 (dest/'PlacementProgress.java').write_text(progress,encoding='utf-8')
 prev=(src/'gui/HudPreviewScreen.java').read_text(encoding='utf-8')
 if v!='26.3':prev=prev.replace('event.input() == 1','event.button() == 0')
 mascot=(src/'gui/IslandMascot.java').read_text(encoding='utf-8')
 if v=='26.1.2':
  mascot=(mascot
   .replace('MASCOT_MODEL_TYPE','net.minecraft.client.model.player.PlayerModel')
   .replace('MASCOT_MAKE_WIDE','new net.minecraft.client.model.player.PlayerModel(root, false)')
   .replace('MASCOT_MAKE_SLIM','new net.minecraft.client.model.player.PlayerModel(root, true)'))
 else:
  mascot=(mascot
   .replace('MASCOT_MODEL_TYPE','net.minecraft.client.model.Model.Simple')
   .replace('MASCOT_MAKE_WIDE','new net.minecraft.client.model.Model.Simple(root, net.minecraft.client.renderer.rendertype.RenderTypes::entityTranslucent)')
   .replace('MASCOT_MAKE_SLIM','new net.minecraft.client.model.Model.Simple(root, net.minecraft.client.renderer.rendertype.RenderTypes::entityTranslucent)'))
 (dest/'IslandMascot.java').write_text(mascot,encoding='utf-8')
 (dest/'PrinterHud.java').write_text(hud,encoding='utf-8')
 (dest/'HudPreviewScreen.java').write_text(prev,encoding='utf-8')
 layer=(src/'mixin/printer/mc/IslandPropsLayer.java').read_text(encoding='utf-8')
 old=v=='26.1.2'
 for key,value in {
 'BUFFER':'bufferSource' if old else 'submit',
 'PARENT':'extends PictureInPictureRenderer<GuiSkinRenderState>' if old else '',
 'CONSTRUCTOR':'protected IslandPropsLayer(MultiBufferSource.BufferSource buffer){super(buffer);}' if old else '',
 'DESCRIPTOR':'' if old else 'Lnet/minecraft/client/renderer/SubmitNodeCollector;',
 'COLLECTOR':'' if old else 'SubmitNodeCollector submit,',
 'AT':'@At(value="INVOKE",target="Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;endBatch()V")' if old else '@At("RETURN")',
 'SUBMIT':'model.renderToBuffer(pose,bufferSource.getBuffer(model.renderType(MascotProps.TEXTURE)),15728880,OverlayTexture.NO_OVERLAY);' if old else 'submit.submitModel(model,net.minecraft.util.Unit.INSTANCE,pose,MascotProps.TEXTURE,15728880,OverlayTexture.NO_OVERLAY,0'+(',null' if v=='26.2' else '')+');'
 }.items():layer=layer.replace('MASCOT_'+key,value)
 (dest/'IslandPropsLayer.java').write_text(layer)
 item=(src/'gui/MascotItem.java').read_text(encoding='utf8')
 if v!='26.3':item=item.replace('pose.rotate(', 'pose.mulPose(')
 if old:
  item=item.replace('// LEGACY_BRIDGE','''
    private static final SubmitNodeStorage local=new SubmitNodeStorage();
    private static final net.minecraft.client.renderer.feature.ItemFeatureRenderer renderer=new net.minecraft.client.renderer.feature.ItemFeatureRenderer();
    private static final OutlineBufferSource outline=new OutlineBufferSource();
    public static void draw(Object model,PoseStack pose,MultiBufferSource.BufferSource buffer){
        if(model!=owner || owner==null)return;
        try {
            draw(model,pose,local);
            for(var order:local.getSubmitsPerOrder().values()){
                renderer.renderSolid(order,buffer,outline);
                renderer.renderTranslucent(order,buffer,outline);
            }
        } finally {local.clear();}
    }''')
 (dest/'MascotItem.java').write_text(item,encoding='utf8')
 glass=(src/'gui/IslandGlass.java').read_text(encoding='utf8')
 if v!='26.1.2':glass=glass.replace('getMainRenderTarget()', 'gameRenderer.mainRenderTarget()')
 if v=='26.3':
  glass=glass.replace('com.mojang.blaze3d.pipeline.', 'com.mojang.renderpearl.api.pipeline.').replace('com.mojang.blaze3d.textures.', 'com.mojang.renderpearl.api.textures.')
  glass=glass.replace('!device.precompilePipeline(pipeline).isValid()', 'RenderSystem.getCompiledPipelineNullable(pipeline)==null')
 (dest/'IslandGlass.java').write_text(glass,encoding='utf8')
 touch=(src/'gui/IslandTouch.java').read_text(encoding='utf8')
 if v=='26.1.2':touch=touch.replace('mc.gui==null?null:mc.gui.screen()', 'mc.screen')
 mouse=(src/'mixin/printer/mc/IslandMouseMixin.java').read_text(encoding='utf8')
 if v!='26.3':mouse=mouse.replace('event.input()', 'event.button()').replace('onMove(JDDDD)V','onMove(JDD)V')
 (dest/'IslandTouch.java').write_text(touch,encoding='utf8')
 (dest/'IslandMouseMixin.java').write_text(mouse,encoding='utf8')
 extra=[str(src/'gui'/(n+'.java')) for n in ('IslandRoam','IslandAdvisor','IslandParticles','IslandActivity')]
 extra.extend([str(dest/'MascotItem.java'),str(src/'gui/IslandImpulse.java'),str(src/'gui/IslandPlay.java'),str(dest/'IslandTouch.java'),str(dest/'IslandMouseMixin.java'),str(src/'mixin/printer/mc/IslandInventoryMixin.java')])
 compile=subprocess.run(['D:/jdk25/bin/javac.exe','-J-Duser.language=en','-proc:none','-implicit:none','-encoding','UTF-8','-cp',os.pathsep.join(map(str,libs)),'-d',str(dest),str(src/'enums/HudStyleType.java'),str(dest/'IslandMascot.java'),str(dest/'IslandPropsLayer.java'),str(src/'gui/IslandTimer.java'),str(src/'gui/IslandTheme.java'),str(dest/'IslandGlass.java'),str(src/'mixin/printer/mc/GlassRendererMixin.java'),str(src/'mixin/printer/mc/GlassGraphicsAccessor.java'),str(src/'gui/PrinterSessionTimer.java'),str(src/'mixin/printer/mc/SessionClockMixin.java'),str(src/'gui/MascotProps.java'),str(src/'gui/IslandSpeech.java'),str(src/'guide/guides/ChestGuide.java'),str(src/'guide/guides/WaterGuide.java'),str(dest/'PrinterHud.java'),str(dest/'HudPreviewScreen.java'),str(dest/'PlacementProgress.java'),str(src/'gui/IslandChunkTracker.java'),str(src/'gui/IslandMotion.java'),str(src/'gui/IslandJadePlugin.java'),str(dest/'IslandOverlay.java'),*extra])
 if compile.returncode:raise SystemExit(compile.returncode)
 print(v,'compiled')

import re
def island_skin():
 # Preserve the 176x144 UV layout for the HUD glyphs and progress strips.
 import struct,zlib
 def chunk(key,payload):
  return struct.pack('>I',len(payload))+key+payload+struct.pack('>I',zlib.crc32(key+payload))
 raw=bytearray()
 # Three hand-drawn pixel glyphs: speed, elapsed time, ETA.
 icons=[
  [".......##...","......##....",".....###....","....###.....","...###......","..########..",".....####...",".....###....","....###.....","....##......","...##.......","...#........"],
  ["....####....","..##....##..",".#........#.",".#...#....#.","#....#.....#","#....#.....#","#.....##...#","#.......#..#",".#........#.",".#........#.","..##....##..","....####...."],
  [".##########.","..#......#..","..#......#..","..########..","...######...","....####....",".....##.....","....####....","...##..##...","..#..##..#..","..########..",".##########."]]
 for y in range(144):
  raw.append(0)
  raw.extend(bytes(144*4))
  for x in range(144,176):
   i=(y-4)//32
   u=x-148
   v=(y-4)%32
   rgba=(0,0,0,0)
   if 0<=i<3 and 0<=u<24 and v<24:
    color=[(255,199,94),(125,215,255),(196,165,255)][i]
    rgba=(*color,255 if icons[i][v//2][u//2]=='#' else 0)
   if 147<=x<=172 and 107<=y<=114:
    f=max(0,min(1,u/23))
    rgba=(round(58+42*f),round(195+46*f),round(255-60*f),255)
   if 147<=x<=172 and 123<=y<=130:rgba=(94,123,151,98)
   raw.extend(rgba)
 return b'\x89PNG\r\n\x1a\n'+chunk(b'IHDR',struct.pack('>IIBBBBB',176,144,8,6,0,0,0))+chunk(b'IDAT',zlib.compress(raw,9))+chunk(b'IEND',b'')
skin=island_skin()
mascot_skin=Path('K1nse_-skin-preview.png').read_bytes()
labels={
 'zh_cn':('工作灵动岛','顶部常驻显示工作进度、速度、用时、预计剩余时间和背包统计。附近缺料按图标、名称和数量竖排显示。','进度、速度、用时与背包统计常驻显示'),
 'zh_tw':('工作動態島','頂端常駐顯示工作進度、速度、耗時、預計剩餘時間與背包統計。附近缺料依圖示、名稱與數量直排顯示。','進度、速度、耗時與背包統計常駐顯示'),
 'lzh':('工事靈動島','居頂常示工進、速、已用之時、所餘之時及囊中物數。近處所缺，縱列其圖、名、數。','常示工進、速、時與囊中物數'),
 'en_us':('Work Island','Always shows progress, speed, elapsed time, ETA and inventory at the top. Nearby shortages appear in a vertical list with icons, names and quantities.','Progress, speed, time and inventory stay visible')}
def rewrite(data,patch,*,exclude=()):
 buf=io.BytesIO()
 with zipfile.ZipFile(io.BytesIO(data)) as z,zipfile.ZipFile(buf,'w',zipfile.ZIP_DEFLATED) as w:

  for n in z.namelist():
   if n in exclude:continue
   if n in (sub+'/gui/PlacementProgress$Pass.class',sub+'/gui/PlacementProgress$Region.class'):continue
   w.writestr(n,patch.get(n,z.read(n)))
  for n in sorted(patch.keys()-set(z.namelist())):w.writestr(n,patch[n])
 return buf.getvalue()
def accessories():
 import struct,zlib
 palette=[0xfff6eb,0xe33445,0x383445,0xff92b9,0xffc642,0xef2853,0x58ae45,0x95e34b,0x9e573d,0xe7d7ec,0x7650b7,0xffffff,0x991d44,0x40256a,0xff638e,0xffed93,0x51f2ee,0x72bafa,0xc85445,0xb5efff]
 def chunk(key,body):
  return struct.pack('>I',len(body))+key+body+struct.pack('>I',zlib.crc32(key+body))
 buf=bytearray()
 for y in range(320):
  buf.append(0)
  for x in range(512):
   tile=x//128+4*(y//64)
   rgb=palette[tile]
   shade=(((x*17+y*7+x*y)%7)-3)*3
   if tile==10 and (x+y)%7<2:shade+=23
   if tile==8 and y%3==0:shade-=20
   for shift in (16,8,0):buf.append(max(0,min(255,((rgb>>shift)&255)+shade)))
   buf.append(255)
 return bytes.fromhex('89504e470d0a1a0a')+chunk(b'IHDR',struct.pack('>IIBBBBB',512,320,8,6,0,0,0))+chunk(b'IDAT',zlib.compress(buf,9))+chunk(b'IEND',b'')
props=accessories()
from glass_assets import atlas, shader
glass_skins={'obsidian':atlas(False),'crystal':atlas(True)}
translations=json.loads(Path('mascot-lang.json').read_text(encoding='utf-8'))
nested={}
with zipfile.ZipFile(orig) as outer:
 wrapper=json.loads(outer.read('fabric.mod.json'))
 wrapper['version']=VERSION
 wrapper['depends']['litematica-printer']='>='+VERSION
 old_jars={entry['file'] for entry in wrapper['jars']}
 assert len(old_jars)==len(VERSIONS)
 for entry in wrapper['jars']:
  name=entry['file']
  v=Path(name).name.split('-')[0]
  assert v in VERSIONS
  entry['file']=f'META-INF/jars/{v}-{VERSION}.jar'
  dest=BUILD/v
  data=outer.read(name)

  patch={f.relative_to(dest).as_posix():f.read_bytes() for f in (dest/sub).rglob('*.class')}
  with zipfile.ZipFile(io.BytesIO(data)) as z:
   controller=sub+'/printer/PrintTaskController.class'
   original=dest/'original-controller.class'
   modified=dest/'patched-controller.class'
   original.write_bytes(z.read(controller))
   subprocess.run(['D:/jdk25/bin/java.exe','PatchIceTarget.java',str(original),str(modified)],check=True)
   patch[controller]=modified.read_bytes()
   core=sub+'/config/Configs$Core.class'
   assert z.read(core)==(Path('build-v7')/v/core).read_bytes(), 'Unexpected V7 defaults'
   mix='litematica-printer.mixins.json'
   cfg=json.loads(z.read(mix))
   assert cfg['client'].count('printer.mc.IslandOverlay')==1
   cfg['client'].extend(['printer.mc.IslandPropsLayer','printer.mc.SessionClockMixin','printer.mc.GlassRendererMixin','printer.mc.GlassGraphicsAccessor','printer.mc.IslandMouseMixin','printer.mc.IslandInventoryMixin'])
   assert cfg['client'].count('printer.mc.IslandPropsLayer')==1
   meta=json.loads(z.read('fabric.mod.json'))
   meta['version']=VERSION
   plugin=sub.replace('/','.')+'.gui.IslandJadePlugin'
   meta['entrypoints']['jade']=[plugin]
   patch['fabric.mod.json']=json.dumps(meta,ensure_ascii=False,indent=2).encode()
   patch[mix]=json.dumps(cfg).encode()
   skinpath='assets/litematica-printer/textures/gui/work_island.png'
   for theme,image in glass_skins.items():
    texture=skinpath.replace('work_island',theme)
    patch[texture]=image
    patch[texture+'.mcmeta']=b'{"texture":{"blur":true,"clamp":true}}'
   for stage in ('vsh','fsh'):
    patch['assets/litematica-printer/shaders/core/island_glass.'+stage]=shader(stage,v)
   patch[skinpath]=skin
   patch[skinpath+'.mcmeta']=b'{"texture":{"blur":true,"clamp":true}}'
   mascotpath='assets/litematica-printer/textures/gui/k1nse_mascot.png'
   patch[mascotpath]=mascot_skin
   patch[mascotpath.replace('k1nse_mascot','mascot_props')]=props
   patch[mascotpath.replace('k1nse_mascot','mascot_props')+'.mcmeta']=b'{"texture":{"blur":false,"clamp":true}}'
   patch[mascotpath+'.mcmeta']=b'{"texture":{"blur":false,"clamp":true}}'
   base=None
   for locale,(title,desc,hint) in labels.items():
    n='assets/litematica-printer/lang/'+locale+'.json'
    d=json.loads(z.read(n))
    k='litematica_printer.config.hudStyleType.island'
    d.update({k:title,k+'.desc':desc,'litematica_printer.gui.hud.islandHint':hint})
    prefix='litematica_printer.hud.'
    d.pop(prefix+'partial',None)
    d.pop(prefix+'counting',None)
    terms={
      'zh_cn':('暂未发现目标','无目标','%s/秒','已用 %s','剩余 %s','%s 方块','%s 潜影盒','%s 区块','进度按已统计的投影区块累计，新区块加载后自动计入。'),
      'zh_tw':('暫未發現目標','無目標','%s/秒','已用 %s','剩餘 %s','%s 方塊','%s 界伏盒','%s 區塊','進度依已統計的投影區塊累計，載入新區塊時自動計入。'),
      'lzh':('暫無所築','無所作','%s/秒','已用 %s','尚餘 %s','%s 方塊','%s 潛影盒','%s 區塊','凡已察區塊，皆計其功。新入者亦併計之。'),
      'en_us':('No targets in view','No target','%s/s','Time %s','ETA %s','%s blocks','%s boxes','%s chunks','Progress includes surveyed chunks. Newly loaded chunks are added automatically.')
    }[locale]
    for key,value in zip(('noLoaded','idle','speedShort','elapsedShort','etaShort','blocksShort','boxesShort','chunks'),terms):
     d[prefix+key]=value
    noMode,behavior,helpText={
     'zh_cn':('未选择模式','待机时显示当前模式，开启工作后展开进度、速度、用时和物资。','默认样式 · 待机显示模式，工作时自动展开'),
     'zh_tw':('未選擇模式','待機時顯示目前模式，啟動後展開進度、速度、耗時與物資。','預設樣式 · 待機顯示模式，工作時自動展開'),
     'en_us':('No mode selected','Shows the selected modes when idle. Expands to show progress, speed, time and supplies when work starts.','Default · Shows modes when idle and expands when working'),
     'lzh':('未擇工法','未作則示所擇之工，既作則展其進度、速、時與物料。','常式 · 靜示工法，動則展之')
    }[locale]
    d[prefix+'noMode']=noMode
    d['litematica_printer.gui.hud.islandHint']=helpText
    d[k+'.desc']=behavior+' '+terms[-1]
    updateNote,repositoryHelp={
     'zh_cn':('默认检查 GitHub 正式版更新，可随时关闭。','默认使用 K1nse-91/litematica-Printer。可改为其他 owner/repo，留空跳过检查。'),
     'zh_tw':('預設檢查 GitHub 正式版更新，可隨時關閉。','預設使用 K1nse-91/litematica-Printer。可改為其他 owner/repo，留空略過檢查。'),
     'lzh':('常查 GitHub 正版之新，亦可關之。','初取 K1nse-91/litematica-Printer，亦可另填 owner/repo，空則不查。'),
     'en_us':('Checks GitHub releases by default. You can turn this off.','Defaults to K1nse-91/litematica-Printer. Enter another owner/repo or leave blank to skip checks.')
    }[locale]
    d['litematica_printer.gui.group.general.updates.note']=updateNote
    d['litematica_printer.config.updateRepository.desc']=repositoryHelp
    mascotTexts={
     'zh_cn':('玩偶: %s','自动','探头','坐着','挥手','隐藏','皮肤: %s','K1nse_','当前玩家'),
     'zh_tw':('玩偶: %s','自動','探頭','坐著','揮手','隱藏','皮膚: %s','K1nse_','目前玩家'),
     'lzh':('偶人: %s','隨勢','窺探','端坐','揮手','隱匿','皮囊: %s','K1nse_','己身'),
     'en_us':('Mascot: %s','Auto','Peek','Sit','Wave','Off','Skin: %s','K1nse_','Player')
    }[locale]
    for mkey,mval in zip(('mode','mode.auto','mode.peek','mode.sit','mode.wave','mode.off','skin','skin.k1nse','skin.player'),mascotTexts):
     d['litematica_printer.gui.hud.mascot.'+mkey]=mval
    for key,val in translations[locale].items():d['litematica_printer.gui.hud.mascot.'+key]=val
    keys={key:sorted(re.findall(r'%(?:\d+\$)?[.0-9]*[dfs]',val)) for key,val in d.items()}
    assert {k.rsplit('.',1)[-1] for k in d if k.startswith('litematica_printer.gui.hud.mascot.theme.')}=={'DARK_GLASS','CLEAR_GLASS'}
    if base is None:base=keys
    assert keys==base
    patch[n]=json.dumps(d,ensure_ascii=False,indent=2).encode()
  name=entry['file']
  nested[name]=rewrite(data,patch)
  with zipfile.ZipFile(io.BytesIO(nested[name])) as check:
   assert not check.testzip()
   assert check.read(core)==(Path('build-v7')/v/core).read_bytes()
   assert b'isIceTarget' in check.read(controller)
   assert b'isIceTarget' in check.read(sub+'/guide/guides/WaterGuide.class')
   assert b'ChatScreen' not in check.read(sub+'/gui/PrinterHud.class')
   assert b'ISLAND' in check.read(sub+'/enums/HudStyleType.class')
   assert check.getinfo(sub+'/gui/IslandMascot.class').file_size > 0
   assert check.getinfo('assets/litematica-printer/textures/gui/k1nse_mascot.png').file_size > 0
   print(v,len(keys),'keys verified')
assert len(nested)==len(VERSIONS)
nested['fabric.mod.json']=json.dumps(wrapper,ensure_ascii=False,indent=2).encode()
out=rewrite(orig.read_bytes(),nested,exclude=old_jars)
with zipfile.ZipFile(io.BytesIO(out)) as check:
 assert check.testzip() is None
 meta=json.loads(check.read('fabric.mod.json'))
 assert meta['id']=='litematica-printer-wrapper' and meta['version']==VERSION
 assert {x for x in check.namelist() if x.endswith('.jar')}=={x['file'] for x in meta['jars']}
 for entry in meta['jars']:
  with zipfile.ZipFile(io.BytesIO(check.read(entry['file']))) as child:
   info=json.loads(child.read('fabric.mod.json'))
   assert info['id']=='litematica-printer' and info['version']==VERSION
   assert child.testzip() is None
target=BUILD/ARTIFACT
target.write_bytes(out)
print(target,len(out))
