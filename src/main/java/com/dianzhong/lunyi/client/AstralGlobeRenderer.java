package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.block.AstralProjectorBlock;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import org.joml.Matrix4f;

public final class AstralGlobeRenderer implements BlockEntityRenderer<AstralProjectorBlock.Projector> {
    static final ResourceLocation EARTH = id("textures/entity/astral_earth.png");
    static final ResourceLocation METAL = id("textures/entity/astral_metal.png");
    static final ResourceLocation PLATE = id("textures/block/reinforced_casing.png");
    private static ShaderInstance shader;
    private static CompletableFuture<Void> textures;

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, path);
    }

    static void register(RegisterShadersEvent event) {
        shader = null;
        textures = null;
        try {
            event.registerShader(new ShaderInstance(event.getResourceProvider(), id("astral_surface"),
                    DefaultVertexFormat.POSITION_TEX_COLOR), loaded -> shader = loaded);
        } catch (IOException ex) {
            ae2lunyi.LOGGER.warn("Using entity rendering fallback for the Astral Globe", ex);
        }
    }

    // All projectors share the meshes, including one crystal drawn at four local pivots.
    private enum Part {
        EARTH_NEAR, EARTH_FAR, INNER, OUTER, BASE, BASE_FAR, CRYSTAL;
        private VertexBuffer buffer;

        private AstralGlobeMesh.Vertex[] vertices() {
            return switch (this) {
                case EARTH_NEAR -> AstralGlobeMesh.EARTH;
                case EARTH_FAR -> AstralGlobeMesh.DISTANT_EARTH;
                case INNER -> AstralGlobeMesh.INNER;
                case OUTER -> AstralGlobeMesh.OUTER;
                case BASE, BASE_FAR -> AstralPedestal.build(this == BASE_FAR);
                case CRYSTAL -> AstralPedestal.crystal();
            };
        }

        private VertexBuffer upload() {
            var vertices = vertices();
            boolean globe = this == EARTH_NEAR || this == EARTH_FAR;
            float material = this == INNER || this == OUTER ? -.5F : -1.5F;
            var format = DefaultVertexFormat.POSITION_TEX_COLOR;
            try (var bytes = new ByteBufferBuilder(vertices.length * format.getVertexSize())) {
                var builder = new BufferBuilder(bytes, VertexFormat.Mode.QUADS, format);
                for (var v : vertices) {
                    // Negative U selects either the ring graduations or the casing's planar UVs.
                    builder.addVertex(v.x(), v.y(), v.z()).setUv(globe ? v.u() : material, v.v()).setColor(v.color());
                }
                var gpu = new VertexBuffer(VertexBuffer.Usage.STATIC);
                try {
                    gpu.bind();
                    gpu.upload(builder.buildOrThrow());
                    return gpu;
                } catch (RuntimeException ex) {
                    gpu.close();
                    throw ex;
                }
            }
        }

        void draw(Matrix4f transform, ShaderInstance program) {
            if (buffer == null) buffer = upload();
            buffer.bind();
            buffer.drawWithShader(transform, RenderSystem.getProjectionMatrix(), program);
        }
    }

    static void clear() {
        textures = null;
        for (var part : Part.values()) {
            if (part.buffer != null) part.buffer.close();
            part.buffer = null;
        }
    }

    @Override
    public boolean shouldRenderOffScreen(AstralProjectorBlock.Projector projector) {
        return true;
    }

    @Override
    public int getViewDistance() {
        // The loaded section and the full structure's frustum bounds already limit visibility.
        return Integer.MAX_VALUE;
    }

    @Override
    public AABB getRenderBoundingBox(AstralProjectorBlock.Projector projector) {
        var pos = projector.getBlockPos();
        return new AABB(-18,-10,-18,19,37,19).move(pos);
    }

    @Override
    public void render(AstralProjectorBlock.Projector projector, float partial, PoseStack poses,
                       MultiBufferSource buffers, int light, int overlay) {
        var state = projector.getBlockState();
        if (!state.getValue(AstralProjectorBlock.ACTIVE) || projector.getLevel() == null) return;
        long time = projector.getLevel().getGameTime();
        Direction facing = state.getValue(AstralProjectorBlock.FACING);
        if (!ready()) return;
        boolean pack = YaoriShaders.isIrisShaderActive() || shader == null;
        if (!pack) {
            draw(new Matrix4f(RenderSystem.getModelViewMatrix()).mul(poses.last().pose()), facing, time, partial, false);
        }
        poses.pushPose();
        try {
            poses.translate(.5, -9, .5);
            poses.mulPose(Axis.YP.rotationDegrees(180 - facing.toYRot()));
            if (pack) AstralPackRenderer.draw(poses, buffers, time, partial, light, false);
            HolographicCoreRenderer.emitCentralCube(poses, buffers.getBuffer(
                    RenderType.entityCutout(HolographicCoreRenderer.TEXTURE)), time, partial);
        } finally {
            poses.popPose();
        }
    }

    static boolean ready() {
        // Decode the 4K map off-thread on first use.
        if (textures == null) {
            var manager = Minecraft.getInstance().getTextureManager();
            textures = CompletableFuture.allOf(manager.preload(EARTH, Util.backgroundExecutor()),
                    manager.preload(PLATE, Util.backgroundExecutor()));
        }
        return textures.isDone();
    }

    /** Input matrix maps the projector's lower corner into view space. */
    static void draw(Matrix4f origin, Direction facing, long time, float partial, boolean ghost) {
        ShaderInstance program = shader != null ? shader : GameRenderer.getPositionTexColorShader();
        if (program == null) return;
        origin.translate(.5F,-9,.5F).rotateY((float)Math.toRadians(180 - facing.toYRot()));
        var projection = RenderSystem.getProjectionMatrix();
        var clip = new Matrix4f(projection).mul(origin);
        boolean baseVisible = !ghost && clip.testAab(-17.5F,-.1F,-17.5F,17.5F,16,17.5F);
        var center = new Matrix4f(origin).translate(0,9.5F + AstralGlobeMesh.HEIGHT,0);
        boolean earthVisible = clip.set(projection).mul(center).testSphere(0,0,0,AstralGlobeMesh.RADIUS);
        float tilt = (float)Math.toRadians(-24);
        float inner = AstralGlobeMesh.angle(time, partial, AstralGlobeMesh.INNER_PERIOD);
        float outer = AstralGlobeMesh.angle(time, partial, AstralGlobeMesh.OUTER_PERIOD);
        var innerModel = new Matrix4f(center).rotateY(-inner).rotateZ(tilt);
        var outerModel = new Matrix4f(center).rotateY(outer).rotateX((float)Math.toRadians(84));
        // Test the thin bands in their own planes before introducing their in-plane spin.
        boolean innerVisible = clip.set(projection).mul(innerModel).testAab(-15.2F,-.37F,-15.2F,15.2F,.37F,15.2F);
        boolean outerVisible = clip.set(projection).mul(outerModel).testAab(-17.6F,-.56F,-17.6F,17.6F,.56F,17.6F);
        if (!baseVisible && !earthVisible && !innerVisible && !outerVisible) return;
        int previous = RenderSystem.getShaderTexture(0);
        float[] tint = RenderSystem.getShaderColor().clone();
        try (var pass = new AstralRenderPass(ghost)) {
            RenderSystem.setShaderColor(1,1,1,ghost ? .6F : 1);
            if (earthVisible) {
                float earth = AstralGlobeMesh.angle(time, partial, AstralGlobeMesh.EARTH_PERIOD);
                RenderSystem.setShaderTexture(0, EARTH);
                (ghost || distant(center) ? Part.EARTH_FAR : Part.EARTH_NEAR).draw(center.rotateZ(tilt).rotateY(earth), program);
            }
            if (baseVisible || innerVisible || outerVisible) {
                RenderSystem.setShaderTexture(0, shader == null ? METAL : PLATE);
                if (innerVisible) Part.INNER.draw(innerModel.rotateY(inner*2), program);
                if (outerVisible) Part.OUTER.draw(outerModel.rotateY(-outer*3), program);
                if (baseVisible) {
                    (distant(origin) ? Part.BASE_FAR : Part.BASE).draw(origin, program);
                    float spin = AstralGlobeMesh.angle(time, partial, AstralPedestal.CRYSTAL_PERIOD);
                    clip.set(projection).mul(origin);
                    var model = new Matrix4f();
                    for (var p : AstralPedestal.PYLONS) {
                        if (clip.testAab(p.x()-1.76F,11.9F,p.z()-1.76F,p.x()+1.76F,15.05F,p.z()+1.76F)) {
                            Part.CRYSTAL.draw(model.set(origin).translate(p.x(),0,p.z()).rotateY(spin), program);
                        }
                    }
                }
            }
        } finally {
            VertexBuffer.unbind();
            RenderSystem.setShaderTexture(0, previous);
            RenderSystem.setShaderColor(tint[0],tint[1],tint[2],tint[3]);
        }
    }

    static boolean distant(Matrix4f model) {
        return model.m30()*model.m30() + model.m31()*model.m31() + model.m32()*model.m32() > 96*96;
    }
}
