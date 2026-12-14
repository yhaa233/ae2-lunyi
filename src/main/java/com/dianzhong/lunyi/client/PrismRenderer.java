package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.block.PrismCoreBlock;
import com.dianzhong.lunyi.block.PrismRiftBlock;
import com.dianzhong.lunyi.block.PrismJump;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.IdentityHashMap;
import java.util.stream.Stream;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public final class PrismRenderer implements BlockEntityRenderer<PrismCoreBlock.Core> {
    private static final ResourceLocation WHITE = ResourceLocation.withDefaultNamespace("textures/misc/white.png");
    private static final PrismMesh.Geometry[] LAYERS = Stream.concat(Stream.of(PrismMesh.Layer.values()),
            Stream.of(PrismMesh.Effect.values())).sorted(java.util.Comparator.comparing(PrismMesh.Geometry::translucent))
            .toArray(PrismMesh.Geometry[]::new);
    private static final IdentityHashMap<PrismMesh.Geometry,VertexBuffer> GPU = new IdentityHashMap<>();
    private static final IdentityHashMap<PrismMesh.Geometry,PrismMesh.Vertex[]> PACK = new IdentityHashMap<>();

    static void clear() {
        GPU.values().forEach(VertexBuffer::close);
        GPU.clear();
        PACK.clear();
    }

    @Override
    public boolean shouldRenderOffScreen(PrismCoreBlock.Core core) { return true; }

    @Override
    public int getViewDistance() { return Integer.MAX_VALUE; }

    @Override
    public AABB getRenderBoundingBox(PrismCoreBlock.Core core) {
        if (core.charge().start() >= 0) return new AABB(-140,-32,-140,141,164,141).move(core.getBlockPos());
        return new AABB(-60,-16,-60,61,107,61).move(core.getBlockPos());
    }

    @Override
    public void render(PrismCoreBlock.Core core, float partial, PoseStack poses, MultiBufferSource buffers,
                       int light, int overlay) {
        var state = core.getBlockState();
        if (state.getValue(PrismCoreBlock.PHASE) != PrismCoreBlock.ACTIVE || core.getLevel() == null) return;
        long ticks = core.getLevel().getGameTime();
        poses.pushPose();
        try {
            poses.translate(.5,-16,.5);
            float yaw = (float)Math.toRadians(180-state.getValue(PrismCoreBlock.FACING).toYRot());
            renderFrame(poses,buffers,new Frame(ticks,partial,core.charge().elapsed(ticks)+(double)partial,yaw,false));
        } finally {
            poses.popPose();
        }
    }

    static final class ReturnRift implements BlockEntityRenderer<PrismRiftBlock.Anchor> {
        @Override public int getViewDistance() { return 160; }
        @Override public AABB getRenderBoundingBox(PrismRiftBlock.Anchor anchor) {
            return new AABB(-4,-1,-1,5,9,2).move(anchor.getBlockPos());
        }
        @Override public void render(PrismRiftBlock.Anchor anchor,float partial,PoseStack poses,
                                     MultiBufferSource buffers,int light,int overlay) {
            poses.pushPose();
            try {
                float scale = PrismRiftBlock.SCALE;
                poses.translate(.5,0,.5);
                poses.scale(scale,scale,scale);
                poses.translate(0,-117,0);
                renderFrame(poses,buffers,new Frame(0,partial,PrismJump.REST,0,true));
            } finally {
                poses.popPose();
            }
        }
    }

    /** 在 JEI 多方块结构预览视口中绘制完整的星霓穹仪 3D 模型。 */
    public static void drawGuiPrism(PoseStack poses, MultiBufferSource buffers, long tick, float partial,
                                    float centerX, float centerY, float scale) {
        poses.pushPose();
        poses.translate(centerX, centerY, 120.0F);
        poses.scale(scale, -scale, scale);
        poses.mulPose(com.mojang.math.Axis.XP.rotationDegrees(18.0F));
        float yaw = (float) Math.toRadians(((tick + partial) * 0.75F) % 360.0F);
        poses.translate(0.0F, -52.0F, 0.0F);
        drawPack(poses, buffers, new Frame(tick, partial, 0.0, yaw, false));
        poses.popPose();
    }

    private static void renderFrame(PoseStack poses,MultiBufferSource buffers,Frame frame) {
        if (YaoriShaders.isIrisShaderActive() || GameRenderer.getPositionColorShader() == null)
            drawPack(poses,buffers,frame);
        else draw(new Matrix4f(RenderSystem.getModelViewMatrix()).mul(poses.last().pose()),frame);
    }

    private record Frame(long ticks,float partial,double elapsed,float yaw,boolean returnRift) {
        boolean transform(PrismMesh.Geometry geometry,Matrix4f matrix) {
            if (returnRift) return geometry == PrismMesh.Effect.RIFT || geometry == PrismMesh.Effect.VEIL;
            if (geometry instanceof PrismMesh.Layer layer) {
                matrix.rotateY(yaw+layer.angle(ticks,partial,elapsed));
                return true;
            }
            if (elapsed <= 0) return false;
            var m = ((PrismMesh.Effect)geometry).motion(elapsed);
            if (m == null) return false;
            matrix.translate(0,m.lift(),0).rotateY(m.angle()).scale(m.x(),m.y(),m.z());
            return true;
        }
    }

    private static VertexBuffer upload(PrismMesh.Geometry layer) {
        var vertices = layer.build();
        var format = DefaultVertexFormat.POSITION_COLOR;
        try (var memory = new ByteBufferBuilder(vertices.length * format.getVertexSize())) {
            var builder = new BufferBuilder(memory, VertexFormat.Mode.QUADS, format);
            for (var p : vertices) builder.addVertex(p.x(),p.y(),p.z()).setColor(p.color());
            var buffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
            try {
                buffer.bind();
                buffer.upload(builder.buildOrThrow());
                return buffer;
            } catch (RuntimeException ex) {
                buffer.close();
                throw ex;
            }
        }
    }

    // Both rendering paths share the same clock. Only upload a surge mesh on its first visible frame.
    private static void draw(Matrix4f base, Frame frame) {
        float[] previous = RenderSystem.getShaderColor().clone();
        try (var pass = new AstralRenderPass(true)) {
            RenderSystem.disableCull();
            RenderSystem.setShaderColor(1,1,1,1);
            var model = new Matrix4f();
            for (var layer : LAYERS) {
                if (!frame.transform(layer,model.set(base))) continue;
                RenderSystem.depthMask(!layer.translucent());
                var buffer = GPU.computeIfAbsent(layer, PrismRenderer::upload);
                buffer.bind();
                buffer.drawWithShader(model,
                        RenderSystem.getProjectionMatrix(), GameRenderer.getPositionColorShader());
            }
        } finally {
            VertexBuffer.unbind();
            RenderSystem.setShaderColor(previous[0],previous[1],previous[2],previous[3]);
        }
    }

    // Shader packs need the regular entity render pipeline and tangent-compatible UVs.
    private static void drawPack(PoseStack poses, MultiBufferSource buffers, Frame frame) {
        var normal = new Vector3f();
        var p = new Vector3f();
        var edge = new Vector3f();
        var transform = new Matrix4f();
        for (var layer : LAYERS) {
            if (!frame.transform(layer,transform.set(poses.last().pose()))) continue;
            var mesh = PACK.computeIfAbsent(layer, PrismMesh.Geometry::build);
            var out = buffers.getBuffer(layer.translucent() ? RenderType.entityTranslucentEmissive(WHITE)
                    : RenderType.entityCutoutNoCull(WHITE));
            for (int i = 0; i < mesh.length; i+=4) {
                var a = mesh[i]; var b = mesh[i+1]; var c = mesh[i+2]; var d = mesh[i+3];
                normal.set(c.x()-a.x(), c.y()-a.y(), c.z()-a.z())
                        .cross(edge.set(d.x()-b.x(), d.y()-b.y(), d.z()-b.z()));
                if (normal.lengthSquared() < 1e-10F) normal.set(0,1,0);
                transform.transformDirection(normal).normalize();
                for (int j = 0; j < 4; j++) {
                    var v = mesh[i+j];
                    transform.transformPosition(v.x(),v.y(),v.z(),p);
                    out.addVertex(p.x,p.y,p.z,v.color(),j == 1 || j == 2 ? 1 : 0,j < 2 ? 0 : 1,
                            OverlayTexture.NO_OVERLAY,LightTexture.FULL_BRIGHT,normal.x,normal.y,normal.z);
                }
            }
        }
    }
}
