package me.aleksilassila.litematica.printer.gui;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.textures.*;
import me.aleksilassila.litematica.printer.mixin.printer.mc.GlassGraphicsAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.state.gui.*;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2f;

/** Extraction never touches the framebuffer. Each panel starts out drawable with vanilla GUI_TEXTURED. */
public final class IslandGlass implements GuiElementRenderState {
    private static final int PAD=4;
    private static volatile boolean requested;
    private static RenderPipeline pipeline;
    private static GpuTexture snapshot;
    private static GpuTextureView view;
    private static TextureSetup sampler;
    private static long retry;
    private static boolean warned;

    private final Matrix3x2f pose;
    private final int x,y,w,h,params;
    private final TextureSetup fallback;
    private final ScreenRectangle area;
    private BlitRenderState live;

    private IslandGlass(GuiGraphicsExtractor g, IslandTheme theme, int x,int y,int w,int h,
                        int radius,float opacity,double phase) {
        pose=new Matrix3x2f(g.pose());
        this.x=x; this.y=y; this.w=w; this.h=h;
        // ARGB: opacity, glass type, radius as a fraction of height, eased highlight angle.
        params=(Math.round(255*opacity)<<24) | (Math.round(255*theme.clarity())<<16)
                | (Math.round(255f*radius/h)<<8) | (int)Math.round(255*IslandMotion.ease(phase));
        var atlas=Minecraft.getInstance().getTextureManager().getTexture(theme.atlas());
        fallback=TextureSetup.singleTexture(atlas.getTextureView(),atlas.getSampler());
        area=quad(RenderPipelines.GUI_TEXTURED,fallback).bounds();
    }

    private BlitRenderState quad(RenderPipeline pipe,TextureSetup texture) {
        // Extended UVs reserve a shadow gutter while [0,1] remains the exact panel.
        float u=PAD/(float)w,v=PAD/(float)h;
        return new BlitRenderState(pipe,texture,pose,x-PAD,y-PAD,x+w+PAD,y+h+PAD,-u,1+u,-v,1+v,params,null);
    }

    static boolean draw(GuiGraphicsExtractor g,int x,int y,int w,int h,int radius,float alpha,double phase) {
        IslandTheme theme=IslandMascot.theme();
        if (theme==IslandTheme.CLASSIC || w<=0 || h<=0) return false;
        var state=((GlassGraphicsAccessor)(Object)g).printer$glassState();
        state.addGuiElement(new IslandGlass(g,theme,x,y,w,h,radius,alpha,phase));
        requested=true;
        return true;
    }

    public static boolean pending(){return requested;}

    public static void prepare(GuiRenderState state) {
        if (!RenderSystem.isOnRenderThread()) return;
        if (retry!=0 && System.nanoTime()-retry<0) {
            requested=false;
            return;
        }
        // Only touch this renderer's actual list, including both sides of the menu blur boundary.
        class Frame implements java.util.function.Consumer<GuiElementRenderState> {
            boolean attempted,ready;
            public void accept(GuiElementRenderState element) {
                if (!(element instanceof IslandGlass glass)) return;
                if (!attempted) {
                    requested=false;
                    attempted=true;
                    ready=capture();
                }
                if (ready) glass.live=glass.quad(pipeline,sampler);
            }
        }
        state.forEachElement(new Frame(),GuiRenderState.TraverseRange.ALL);
    }

    static RenderPipeline makePipeline() throws ReflectiveOperationException {
        // Inherit vanilla GUI blend, vertex layout and version-specific bind groups.
        var field=RenderPipelines.class.getDeclaredField("GUI_TEXTURED_SNIPPET");
        field.setAccessible(true);
        var shader=Identifier.fromNamespaceAndPath("litematica-printer","core/island_glass");
        return RenderPipeline.builder((RenderPipeline.Snippet)field.get(null))
                .withLocation(Identifier.fromNamespaceAndPath("litematica-printer","island_glass"))
                .withVertexShader(shader).withFragmentShader(shader).build();
    }

    private static boolean capture() {
        try {
            var source=Minecraft.getInstance().getMainRenderTarget().getColorTexture();
            if (source==null || source.isClosed() || (source.usage() & GpuTexture.USAGE_COPY_SRC)==0) return false;
            int width=source.getWidth(0),height=source.getHeight(0);
            if(width<=0 || height<=0) return false;
            var device=RenderSystem.getDevice();
            if (pipeline==null) {
                pipeline=makePipeline();
            }
            if (!device.precompilePipeline(pipeline).isValid())
                throw new IllegalStateException("Island shader unavailable");
            if (snapshot==null || snapshot.isClosed() || view==null || view.isClosed() || sampler==null
                    || snapshot.getWidth(0)!=width || snapshot.getHeight(0)!=height || snapshot.getFormat()!=source.getFormat()) {
                release();
                snapshot=device.createTexture("Island scene",GpuTexture.USAGE_TEXTURE_BINDING|GpuTexture.USAGE_COPY_DST,
                        source.getFormat(),width,height,1,1);
                view=device.createTextureView(snapshot);
                sampler=TextureSetup.singleTexture(view,RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            }
            device.createCommandEncoder().copyTextureToTexture(source,snapshot,0,0,0,0,0,width,height);
            retry=0;
            return true;
        } catch (Exception | LinkageError failure) {
            retry=System.nanoTime()+15_000_000_000L;
            if (!warned) {
                warned=true;
                System.getLogger("litematica-printer").log(System.Logger.Level.WARNING,
                        "Using island glass atlas until GPU capture is available",failure);
            }
            return false;
        }
    }

    public static void release() {
        sampler=null;
        try {if(view!=null) view.close();} catch(RuntimeException ignored) {}
        view=null;
        try {if(snapshot!=null) snapshot.close();} catch(RuntimeException ignored) {}
        snapshot=null;
    }

    public RenderPipeline pipeline(){return live==null?RenderPipelines.GUI_TEXTURED:live.pipeline();}
    public TextureSetup textureSetup(){return live==null?fallback:live.textureSetup();}
    public ScreenRectangle bounds(){return area;}
    public ScreenRectangle scissorArea(){return null;}
    public void buildVertices(VertexConsumer consumer) {
        if (live!=null) { live.buildVertices(consumer); return; }
        int r=Math.min(Math.min((w-1)/2,(h-1)/2),Math.round(((params>>>8)&255)*h/255f));
        int[] xs={x-PAD,x+r,x+w-r,x+w+PAD},ys={y-PAD,y+r,y+h-r,y+h+PAD};
        float[] u={0,80/256f,176/256f,1},v={0,72/192f,72/192f,144/192f};
        for(int j=0;j<3;j++) for(int i=0;i<3;i++)
            new BlitRenderState(RenderPipelines.GUI_TEXTURED,fallback,pose,xs[i],ys[j],xs[i+1],ys[j+1],
                    u[i],u[i+1],v[j],v[j+1],params|0xffffff,null).buildVertices(consumer);
    }
}
