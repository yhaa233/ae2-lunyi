package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.block.ArmillaryKeystoneBlock;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import java.util.EnumMap;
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

/**
 * 曜轮浑仪成型后的 3D 动态展示渲染器。
 * <p>
 * 采用与 {@link PrismRenderer} 一致的双管线架构：
 * 原版 / Sodium 下通过静态 VBO 极速渲染，Iris 光影环境下自动无缝切换至 {@link MultiBufferSource} 兼容路径，
 * 并同时提供 JEI 3D 预览 ({@link #drawGuiArmillary}) 与建造器全息投影预览 ({@link #drawPreview})。
 */
public final class ArmillaryRenderer implements BlockEntityRenderer<ArmillaryKeystoneBlock.Keystone> {
    private static final ResourceLocation WHITE = ResourceLocation.withDefaultNamespace("textures/misc/white.png");
    private static final ArmillaryMesh.Layer[] LAYERS = ArmillaryMesh.Layer.values();
    private static final EnumMap<ArmillaryMesh.Layer, VertexBuffer> GPU = new EnumMap<>(ArmillaryMesh.Layer.class);
    private static final EnumMap<ArmillaryMesh.Layer, ArmillaryMesh.Vertex[]> CPU = new EnumMap<>(ArmillaryMesh.Layer.class);

    static void clear() {
        GPU.values().forEach(VertexBuffer::close);
        GPU.clear();
        CPU.clear();
    }

    @Override
    public boolean shouldRenderOffScreen(ArmillaryKeystoneBlock.Keystone keystone) {
        return true;
    }

    @Override
    public int getViewDistance() {
        return Integer.MAX_VALUE;
    }

    @Override
    public AABB getRenderBoundingBox(ArmillaryKeystoneBlock.Keystone keystone) {
        return new AABB(-28, -6, -28, 29, 64, 29).move(keystone.getBlockPos());
    }

    @Override
    public void render(ArmillaryKeystoneBlock.Keystone keystone, float partial, PoseStack poses,
                       MultiBufferSource buffers, int light, int overlay) {
        var state = keystone.getBlockState();
        if (!state.getValue(ArmillaryKeystoneBlock.ACTIVE) || keystone.getLevel() == null) return;
        long ticks = keystone.getLevel().getGameTime();
        poses.pushPose();
        try {
            poses.translate(0.5, -ArmillaryKeystoneBlock.KEYSTONE_Y, 0.5);
            float yaw = (float) Math.toRadians(180.0 - state.getValue(ArmillaryKeystoneBlock.FACING).toYRot());
            renderFrame(poses, buffers, ticks, partial, yaw, false);
        } finally {
            poses.popPose();
        }
    }

    /** 手持曜轮浑仪建造器时在世界中叠加的成型全息预览。 */
    public static void drawPreview(PoseStack poses, MultiBufferSource buffers, long ticks, float partial, float yawRad) {
        drawPack(poses, buffers, ticks, partial, yawRad, true);
    }

    /** JEI 多方块结构分类中的 3D 实时旋转预览。 */
    public static void drawGuiArmillary(PoseStack poses, MultiBufferSource buffers, long tick, float partial,
                                        float centerX, float centerY, float scale) {
        poses.pushPose();
        try {
            poses.translate(centerX, centerY, 120.0F);
            poses.scale(scale, -scale, scale);
            poses.mulPose(Axis.XP.rotationDegrees(22.0F));
            float yaw = (float) Math.toRadians(((tick + partial) * 0.72F) % 360.0F);
            poses.translate(0.0F, -28.0F, 0.0F);
            drawPack(poses, buffers, tick, partial, yaw, false);
        } finally {
            poses.popPose();
        }
    }

    private static void renderFrame(PoseStack poses, MultiBufferSource buffers,
                                    long ticks, float partial, float yaw, boolean preview) {
        if (preview || YaoriShaders.isIrisShaderActive() || GameRenderer.getPositionColorShader() == null) {
            drawPack(poses, buffers, ticks, partial, yaw, preview);
        } else {
            Matrix4f base = new Matrix4f(RenderSystem.getModelViewMatrix()).mul(poses.last().pose());
            drawVbo(base, ticks, partial, yaw);
        }
    }

    private static void applyLayerTransform(ArmillaryMesh.Layer layer, Matrix4f mat,
                                            double time, float baseYaw) {
        mat.rotateY(baseYaw);
        switch (layer) {
            case PEDESTAL, ARCHES -> {
                // 静止底座与四拱顶环
            }
            case OUTER_RING -> {
                mat.translate(0.0F, ArmillaryMesh.CORE_CENTER_Y, 0.0F);
                mat.rotateY((float) (time * 0.0052));
                mat.rotateX((float) Math.toRadians(12.0));
                mat.rotateZ((float) (time * 0.0034));
            }
            case MID_RING -> {
                mat.translate(0.0F, ArmillaryMesh.CORE_CENTER_Y, 0.0F);
                mat.rotateY((float) (-time * 0.0085));
                mat.rotateX((float) Math.toRadians(36.0));
                mat.rotateZ((float) (-time * 0.0062));
            }
            case EQUATOR_RING -> {
                mat.translate(0.0F, ArmillaryMesh.CORE_CENTER_Y, 0.0F);
                mat.rotateY((float) (time * 0.0110));
                mat.rotateX((float) Math.toRadians(Math.sin(time * 0.025) * 4.5));
            }
            case CORE_SOLID, CORE_AURA -> {
                float bob = (float) (Math.sin(time * 0.065) * 0.42);
                mat.translate(0.0F, ArmillaryMesh.CORE_CENTER_Y + bob, 0.0F);
                mat.rotateY((float) (time * 0.018));
                mat.rotateX((float) (Math.sin(time * 0.032) * 0.16));
                if (layer == ArmillaryMesh.Layer.CORE_AURA) {
                    float pulse = 1.0F + (float) (Math.sin(time * 0.09) * 0.035);
                    mat.scale(pulse, pulse, pulse);
                }
            }
            case BEAM -> {
                float pulse = 1.0F + (float) (Math.sin(time * 0.08) * 0.08);
                mat.rotateY((float) (time * 0.012));
                mat.scale(pulse, 1.0F, pulse);
            }
            case CONSTELLATION -> {
                float floatY = (float) (Math.sin(time * 0.045) * 0.35);
                mat.translate(0.0F, 53.2F + floatY, 0.0F);
                mat.rotateY((float) (-time * 0.0075));
            }
        }
    }

    private static VertexBuffer upload(ArmillaryMesh.Layer layer) {
        var vertices = CPU.computeIfAbsent(layer, ArmillaryMesh.Layer::build);
        var format = DefaultVertexFormat.POSITION_COLOR;
        try (var memory = new ByteBufferBuilder(vertices.length * format.getVertexSize())) {
            var builder = new BufferBuilder(memory, VertexFormat.Mode.QUADS, format);
            for (var p : vertices) {
                builder.addVertex(p.x(), p.y(), p.z()).setColor(p.color());
            }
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

    private static void drawVbo(Matrix4f base, long ticks, float partial, float yaw) {
        double time = ticks + partial;
        float[] previous = RenderSystem.getShaderColor().clone();
        try (var pass = new AstralRenderPass(true)) {
            RenderSystem.disableCull();
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            Matrix4f model = new Matrix4f();
            for (ArmillaryMesh.Layer layer : LAYERS) {
                model.set(base);
                applyLayerTransform(layer, model, time, yaw);
                RenderSystem.depthMask(!layer.translucent());
                VertexBuffer vbo = GPU.computeIfAbsent(layer, ArmillaryRenderer::upload);
                vbo.bind();
                vbo.drawWithShader(model, RenderSystem.getProjectionMatrix(), GameRenderer.getPositionColorShader());
            }
        } finally {
            VertexBuffer.unbind();
            RenderSystem.setShaderColor(previous[0], previous[1], previous[2], previous[3]);
        }
    }

    private static void drawPack(PoseStack poses, MultiBufferSource buffers,
                                 long ticks, float partial, float yaw, boolean preview) {
        double time = ticks + partial;
        Vector3f pos = new Vector3f();
        Vector3f nrm = new Vector3f();
        Matrix4f local = new Matrix4f();
        for (ArmillaryMesh.Layer layer : LAYERS) {
            boolean translucent = preview || layer.translucent();
            RenderType type = translucent
                    ? RenderType.entityTranslucentEmissive(WHITE)
                    : RenderType.entityCutoutNoCull(WHITE);
            var consumer = buffers.getBuffer(type);
            var vertices = CPU.computeIfAbsent(layer, ArmillaryMesh.Layer::build);

            poses.pushPose();
            local.identity();
            applyLayerTransform(layer, local, time, yaw);
            poses.mulPose(local);
            var pose = poses.last();
            var m = pose.pose();
            int light = LightTexture.FULL_BRIGHT;
            for (int i = 0; i < vertices.length; i++) {
                var p = vertices[i];
                int j = i & 3;
                pos.set(p.x(), p.y(), p.z()).mulPosition(m);
                nrm.set(p.nx(), p.ny(), p.nz());
                pose.transformNormal(nrm, nrm);
                if (nrm.lengthSquared() < 1e-6F) nrm.set(0.0F, 1.0F, 0.0F);
                else nrm.normalize();
                int col = preview ? scaleAlpha(p.color(), 0.45F) : p.color();
                consumer.addVertex(pos.x(), pos.y(), pos.z())
                        .setColor(col)
                        .setUv(j == 1 || j == 2 ? 1.0F : 0.0F, j < 2 ? 0.0F : 1.0F)
                        .setOverlay(OverlayTexture.NO_OVERLAY)
                        .setLight(light)
                        .setNormal(nrm.x(), nrm.y(), nrm.z());
            }
            poses.popPose();
        }
    }

    private static int scaleAlpha(int argb, float factor) {
        int a = Math.clamp(Math.round(((argb >>> 24) & 0xFF) * factor), 0, 255);
        return (a << 24) | (argb & 0x00FFFFFF);
    }
}
