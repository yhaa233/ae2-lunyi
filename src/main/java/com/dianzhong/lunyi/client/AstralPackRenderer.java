package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.client.AstralGlobeMesh.Vertex;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Vector3f;

/** Let Iris supply the program, target and extended vertex attributes, including in shadow passes. */
public final class AstralPackRenderer {
    private AstralPackRenderer() {}

    private static final class Casings {
        static final Vertex[] NEAR = panels(false);
        static final Vertex[] FAR = panels(true);
        static final Vertex[] CRYSTAL = bakePanels(AstralPedestal.crystal());
    }

    static void draw(PoseStack poses, MultiBufferSource buffers, long tick, float partial, int light, boolean ghost) {
        if (!ghost) {
            var base = AstralGlobeRenderer.distant(poses.last().pose()) ? Casings.FAR : Casings.NEAR;
            var plate = buffers.getBuffer(RenderType.entitySolid(AstralGlobeRenderer.PLATE));
            emit(poses.last(), plate, base, light, -1);
            var spin = Axis.YP.rotation(AstralGlobeMesh.angle(tick, partial, AstralPedestal.CRYSTAL_PERIOD));
            for (var p : AstralPedestal.PYLONS) {
                poses.pushPose();
                poses.translate(p.x(), 0, p.z());
                poses.mulPose(spin);
                emit(poses.last(), plate, Casings.CRYSTAL, light, -1);
                poses.popPose();
            }
        }

        poses.pushPose();
        poses.translate(0, 9.5F + AstralGlobeMesh.HEIGHT, 0);
        boolean far = ghost || AstralGlobeRenderer.distant(poses.last().pose());
        emitGlobe(poses, buffers, tick, partial, ghost, far);
        poses.popPose();
    }

    /** 在全息矩阵核心 GUI 视口中绘制与星渊仪上方同步旋转的地球与双轨道环。 */
    public static void drawGuiGlobe(PoseStack poses, MultiBufferSource buffers, long tick, float partial,
                                    float centerX, float centerY, float scale) {
        poses.pushPose();
        poses.translate(centerX, centerY, 120.0F);
        poses.scale(scale, -scale, scale);
        poses.mulPose(Axis.XP.rotationDegrees(14.0F));
        emitGlobe(poses, buffers, tick, partial, false, false);
        poses.popPose();
    }

    /** 在 JEI 多方块结构预览视口中绘制完整的星渊仪（含底座、水晶柱与旋转地球双环）。 */
    public static void drawGuiAstral(PoseStack poses, MultiBufferSource buffers, long tick, float partial,
                                     float centerX, float centerY, float scale) {
        AstralGlobeRenderer.ready();
        poses.pushPose();
        poses.translate(centerX, centerY, 120.0F);
        poses.scale(scale, -scale, scale);
        poses.mulPose(Axis.XP.rotationDegrees(22.0F));
        poses.mulPose(Axis.YP.rotationDegrees(((tick + partial) * 0.85F) % 360.0F));
        poses.translate(0.0F, -10.0F, 0.0F);
        draw(poses, buffers, tick, partial, LightTexture.FULL_BRIGHT, false);
        poses.popPose();
    }

    private static void emitGlobe(PoseStack poses, MultiBufferSource buffers, long tick, float partial,
                                  boolean ghost, boolean far) {
        int mask = ghost ? 0x99ffffff : -1;
        int bright = LightTexture.FULL_BRIGHT;
        var sphere = far ? AstralGlobeMesh.DISTANT_EARTH : AstralGlobeMesh.EARTH;
        var earth = AstralGlobeRenderer.EARTH;
        poses.pushPose();
        poses.mulPose(Axis.ZP.rotationDegrees(-24));
        poses.mulPose(Axis.YP.rotation(AstralGlobeMesh.angle(tick, partial, AstralGlobeMesh.EARTH_PERIOD)));
        emit(poses.last(), buffers.getBuffer(ghost ? RenderType.entityTranslucentCull(earth)
                : RenderType.entitySolid(earth)), sphere, bright, mask);
        poses.popPose();

        var metal = AstralGlobeRenderer.METAL;
        var bands = buffers.getBuffer(ghost ? RenderType.entityTranslucentCull(metal) : RenderType.entitySolid(metal));
        float inner = AstralGlobeMesh.angle(tick, partial, AstralGlobeMesh.INNER_PERIOD);
        float outer = AstralGlobeMesh.angle(tick, partial, AstralGlobeMesh.OUTER_PERIOD);
        poses.pushPose();
        poses.mulPose(Axis.YP.rotation(-inner));
        poses.mulPose(Axis.ZP.rotationDegrees(-24));
        poses.mulPose(Axis.YP.rotation(inner * 2));
        emit(poses.last(), bands, AstralGlobeMesh.INNER, bright, mask);
        poses.popPose();
        poses.pushPose();
        poses.mulPose(Axis.YP.rotation(outer));
        poses.mulPose(Axis.XP.rotationDegrees(84));
        poses.mulPose(Axis.YP.rotation(-outer * 3));
        emit(poses.last(), bands, AstralGlobeMesh.OUTER, bright, mask);
        poses.popPose();
    }

    private static void emit(PoseStack.Pose pose, VertexConsumer out, Vertex[] mesh, int light, int mask) {
        var p = new Vector3f();
        var n = new Vector3f();
        for (var v : mesh) {
            pose.pose().transformPosition(v.x(), v.y(), v.z(), p);
            pose.transformNormal(v.nx(), v.ny(), v.nz(), n);
            out.addVertex(p.x, p.y, p.z, v.color() & mask, v.u(), v.v(), OverlayTexture.NO_OVERLAY,
                    light, n.x, n.y, n.z);
        }
    }

    // Bake the normal and planar mapping usually calculated by astral_surface.fsh once per LOD.
    static Vertex[] panels(boolean far) {
        return bakePanels(AstralPedestal.build(far));
    }

    private static Vertex[] bakePanels(Vertex[] vertices) {
        for (int i = 0; i < vertices.length; i += 4) {
            var a = vertices[i];
            var b = vertices[i+1];
            var c = vertices[i+2];
            var d = vertices[i+3];
            // The caps of the lathed parts have two coincident corners.
            var n = new Vector3f(c.x()-a.x(), c.y()-a.y(), c.z()-a.z())
                    .cross(d.x()-b.x(), d.y()-b.y(), d.z()-b.z()).normalize();
            boolean floor = Math.abs(n.y) > .68F;
            boolean side = !floor && Math.abs(n.x) > Math.abs(n.z);
            for (int j = i; j < i+4; j++) {
                var p = vertices[j];
                float u = .5F + (side ? p.z() : p.x()) / 4.6F;
                float v = .35F - (floor ? p.z() : p.y()) / 4.6F;
                int rgb = p.color();
                int tint = 0xff000000 | lift(rgb >> 16) << 16 | lift(rgb >> 8) << 8 | lift(rgb);
                vertices[j] = new Vertex(p.x(), p.y(), p.z(), u, v, n.x, n.y, n.z, tint);
            }
        }
        return vertices;
    }

    private static int lift(int channel) {
        return Math.min(255, (channel & 255) * 3 / 2);
    }
}
