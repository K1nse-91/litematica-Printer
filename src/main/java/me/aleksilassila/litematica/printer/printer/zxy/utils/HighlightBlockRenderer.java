package me.aleksilassila.litematica.printer.printer.zxy.utils;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.client.renderer.RenderBuffers;
import net.minecraft.client.renderer.culling.Frustum;

import fi.dy.masa.malilib.config.options.ConfigColor;
import fi.dy.masa.malilib.event.RenderEventHandler;
import fi.dy.masa.malilib.interfaces.IRenderer;
import fi.dy.masa.malilib.render.RenderUtils;
import fi.dy.masa.malilib.util.data.Color4f;
import me.aleksilassila.litematica.printer.config.Configs;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.*;

import com.mojang.blaze3d.vertex.BufferBuilder;
//#if MC < 260200
//$$ import com.mojang.blaze3d.vertex.Tesselator;   // 26.2 起该旧版顶点缓冲入口已移除
//#endif


//#if MC <= 12104
//$$ import net.minecraft.client.Minecraft;
//$$ import net.minecraft.client.renderer.GameRenderer;
//#elseif MC > 12101
import fi.dy.masa.malilib.render.MaLiLibPipelines;
import fi.dy.masa.malilib.render.RenderContext;
//#endif

//#if MC == 12105
//$$ import net.minecraft.client.renderer.FogParameters;
//$$ import com.mojang.blaze3d.buffers.BufferUsage;
//#endif

//#if MC > 12006
import com.mojang.blaze3d.vertex.MeshData;
import org.joml.Vector4f;
//#endif

//#if MC >= 260001
//$$ import org.joml.Matrix4fc;
//$$ import com.mojang.blaze3d.buffers.GpuBufferSlice;
//$$ import net.minecraft.client.renderer.state.level.CameraRenderState;
//#endif

//#if MC <= 12104
//$$ @SuppressWarnings("deprecation")
//#endif
public class HighlightBlockRenderer implements IRenderer {
    public static HighlightBlockRenderer instance = new HighlightBlockRenderer();
    public static Map<String, HighlightTheProject> highlightTheProjectMap = new HashMap<>();
    public static String threadName = "litematica-printer-render";
    public static boolean shaderIng = false;
    public static List<String> clearList = new LinkedList<>();
    public static Map<String, Set<BlockPos>> setMap = new HashMap<>();

    public static void createHighlightBlockList(String id, ConfigColor color4f) {
        if (highlightTheProjectMap.get(id) == null) {
            highlightTheProjectMap.put(id, new HighlightTheProject(color4f, new LinkedHashSet<>()));
        }
    }

    public static Set<BlockPos> getHighlightBlockPosList(String id) {
        if (highlightTheProjectMap.get(id) != null) {
            return highlightTheProjectMap.get(id).pos();
        }
        return null;
    }

    public static void clear(String id) {
        if (!clearList.contains(id)) clearList.add(id);
    }

    public static void setPos(String id, Set<BlockPos> posSet) {
        HighlightTheProject highlightTheProject = highlightTheProjectMap.get(id);
        if (highlightTheProject != null && posSet != null) {
            setMap.put(id, posSet);
        }
    }

    //如果不注册无法渲染，
    public static void init() {
        RenderEventHandler.getInstance().registerWorldLastRenderer(instance);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client1) -> {
            for (Map.Entry<String, HighlightTheProject> stringHighlightTheProjectEntry : highlightTheProjectMap.entrySet()) {
                stringHighlightTheProjectEntry.getValue().pos.clear();
            }
        });
    }

    // @formatter:off

    //#if MC >= 260100
    //$$ public void test3(Matrix4fc matrices, Color4f color4f, Set<BlockPos> posSet) {
    //#elseif MC > 12004
    public void test3(Matrix4f matrices, Color4f color4f, Set<BlockPos> posSet) {
    //#else
    //$$ public void test3(PoseStack matrices, Color4f color4f, Set<BlockPos> posSet){
    //#endif
        //#if MC > 12104
        // 12105+ 首遍循环仅冗余设置雾，已移除
        //#else
        //$$ for (BlockPos pos : posSet) {
        //$$     RenderUtils.renderAreaSides(pos, pos, color4f, matrices, Minecraft.getInstance());
        //$$ }
        //#endif

        //#if MC > 12104
            // 「穿过方块渲染」：高亮不做深度测试，被墙挡住的容器也能看见
            var pipeline = Configs.Special.SYNC_INVENTORY_THROUGH_BLOCKS.getBooleanValue()
                    ? MaLiLibPipelines.POSITION_COLOR_TRANSLUCENT_NO_DEPTH
                    : MaLiLibPipelines.POSITION_COLOR_TRANSLUCENT;
            //#if MC > 12105
            RenderSystem.setShaderFog(RenderSystem.getShaderFog());
            //#else
            //$$ RenderSystem.setShaderFog(FogParameters.NO_FOG);
            //#endif
        //#else
        //$$ RenderSystem.enableBlend();
        //$$ RenderSystem.disableCull();
        //#endif

        //#if MC > 12101
        //#else
        //$$ RenderSystem.setShader(GameRenderer::getPositionColorShader);
        //#endif
        //#if MC < 260200
        Tesselator tesselator = Tesselator.getInstance();
        //#endif

        //#if MC > 12006
            //#if MC > 12104
                //#if MC == 12105
                //$$ RenderContext ctx = new RenderContext(pipeline, BufferUsage.STATIC_WRITE);
                //#else
                //#if MC >= 260200
                //$$ RenderContext ctx = new RenderContext(() -> threadName, pipeline, 0);
                //#else
                RenderContext ctx = new RenderContext(() -> threadName, pipeline);
                //#endif
                //#endif
            BufferBuilder buffer = ctx.getBuilder();
            //#else
            //$$ BufferBuilder buffer = tesselator.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            //#endif
        MeshData meshData;
        //#else
        //$$ BufferBuilder buffer = tesselator.getBuilder();
        //$$ buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        //#endif
        //#if MC > 12104
        Vec3 camPos = RenderUtils.camPos();
        int renderDistance = Configs.Special.SYNC_HIGHLIGHT_RENDER_DISTANCE.getIntegerValue();
        double maxDistSq = (double) renderDistance * renderDistance;
        //#endif
        for (BlockPos pos : posSet) {
            //#if MC > 12104
            if (renderDistance > 0) {
                double dx = pos.getX() + 0.5 - camPos.x;
                double dy = pos.getY() + 0.5 - camPos.y;
                double dz = pos.getZ() + 0.5 - camPos.z;
                if (dx * dx + dy * dy + dz * dz > maxDistSq) continue;
            }
            //#endif
            //#if MC >= 12105
            RenderUtils.renderAreaSidesBatched(pos, pos, color4f, 0.002, buffer);
            //#else
            //$$ RenderUtils.renderAreaSidesBatched(pos, pos, color4f, 0.002, buffer, Minecraft.getInstance());
            //#endif
        }
        try {
            if (buffer != null) {
                //#if MC > 12006
                meshData = buffer.buildOrThrow();
                    //#if MC > 12104
                    ctx.upload(meshData, true);
                    ctx.startResorting(meshData, ctx.createVertexSorter(fi.dy.masa.malilib.render.RenderUtils.camPos()));
                    meshData.close();
                    ctx.drawPost();
                    ctx.close();
                    //#else
                    //$$ BufferUploader.drawWithShader(meshData);
                    //$$ meshData.close();
                    //#endif
                //#else
                //$$ tesselator.end();
                //#endif
            }
        } catch (Exception e) {
//            Litematica.logger.error("renderAreaSides: Failed to draw Area Selection box (Error: {})", e.getLocalizedMessage());
        }

        //#if MC > 12104
        RenderSystem.setShaderFog(RenderSystem.getShaderFog());
        //#else
        //$$ RenderSystem.enableCull();
        //$$ RenderSystem.disableBlend();
        //#endif


//        fi.dy.masa.litematica.render.RenderUtils.renderAreaSides(pos, pos, color4f, matrices, client);
    }

    @Override
    //#if MC >= 260300
    //$$ public void onRenderWorldLast(RenderTarget fb, CameraRenderState cameraState, Frustum frustum, RenderBuffers buffers, GpuBufferSlice terrainFog, Vector4f fogColor, ProfilerFiller profiler) {
    //#elseif MC >= 260001
    //$$ public void onRenderWorldLast(RenderTarget fb, Matrix4fc matrices, CameraRenderState cameraState, Frustum culling, RenderBuffers buffers, GpuBufferSlice terrainFog, Vector4f fogColor, ProfilerFiller profiler) {
    //#elseif MC > 12004
    public void onRenderWorldLast(Matrix4f matrices, Matrix4f projMatrix) {
    //#else
    //$$ public void onRenderWorldLast(PoseStack matrices, Matrix4f projMatrix){
    //#endif
        //更改渲染
        setMap.forEach((k, v) -> {
            HighlightTheProject highlightTheProject = highlightTheProjectMap.get(k);
            if (highlightTheProject != null) {
                highlightTheProject.pos.clear();
                highlightTheProject.pos.addAll(v);
            }
        });
        setMap.clear();

        for (String string : clearList) {
            HighlightTheProject highlightTheProject = highlightTheProjectMap.get(string);
            if (highlightTheProject != null) {
                highlightTheProject.pos.clear();
            }
        }
        clearList.clear();

        shaderIng = true;
        highlightTheProjectMap.entrySet().stream().forEach(stringHighlightTheProjectEntry -> {
            String key = stringHighlightTheProjectEntry.getKey();
            HighlightTheProject value = stringHighlightTheProjectEntry.getValue();

            Color4f color = value.color4f.getColor();
            //#if MC >= 260300
            //$$ test3(com.mojang.blaze3d.systems.RenderSystem.getModelViewMatrixCopy(), color, value.pos);
            //#else
            test3(matrices, color, value.pos);
            //#endif

        });
        shaderIng = false;
    }

    // @formatter:on

    public record HighlightTheProject(ConfigColor color4f, Set<BlockPos> pos) {
    }
}