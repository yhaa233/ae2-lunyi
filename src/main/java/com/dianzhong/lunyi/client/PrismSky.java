package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.world.PrismRealm;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

/** A star dome and polar lights, independent of render distance and cloud settings. */
final class PrismSky extends DimensionSpecialEffects {
    private static VertexBuffer dome;
    private static boolean overlayDome;

    PrismSky() { super(Float.NaN,false,SkyType.NORMAL,false,false); }

    @Override public Vec3 getBrightnessDependentFogColor(Vec3 fog, float brightness) { return fog; }
    @Override public boolean isFoggyAt(int x, int z) { return false; }

    static void clear() {
        if (dome != null) dome.close();
        dome = null;
    }

    private static VertexBuffer build(boolean overlay) {
        try (var memory = new ByteBufferBuilder(512*1024)) {
            var b = new BufferBuilder(memory, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            PrismSkyMesh.emit((x,y,z,color) -> b.addVertex(x,y,z).setColor(color),overlay);
            var vbo = new VertexBuffer(VertexBuffer.Usage.STATIC);
            try {
                vbo.bind();
                vbo.upload(b.buildOrThrow());
                return vbo;
            } catch (RuntimeException ex) {
                vbo.close();
                throw ex;
            }
        }
    }

    @Override
    public boolean renderSky(ClientLevel level, int ticks, float partial, Matrix4f view, Camera camera,
                             Matrix4f projection, boolean foggy, Runnable setupFog) {
        // Leave the sky pass to Iris. Its deferred passes can replace anything drawn here.
        if (foggy || camera.getFluidInCamera() != FogType.NONE || YaoriShaders.isIrisShaderActive())
            return false;
        var shader = GameRenderer.getPositionColorShader();
        if (shader == null) return false;
        setupFog.run();
        draw(level,partial,view,projection,shader,false);
        return true;
    }

    // AFTER_LEVEL is after Iris final compositing but before GameRenderer clears depth for the hand.
    static void renderOverlay(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        var mc = Minecraft.getInstance();
        var level = mc.level;
        if (level == null || !level.dimension().equals(PrismRealm.KEY) || !YaoriShaders.isIrisShaderActive()) return;
        var camera = event.getCamera();
        if (camera.getFluidInCamera() != FogType.NONE || mc.gui.getBossOverlay().shouldCreateWorldFog()) return;
        if (camera.getEntity() instanceof LivingEntity living &&
                (living.hasEffect(MobEffects.BLINDNESS) || living.hasEffect(MobEffects.DARKNESS))) return;
        var shader = GameRenderer.getPositionColorShader();
        if (shader == null) return;
        draw(level,event.getPartialTick().getGameTimeDeltaPartialTick(false),event.getModelViewMatrix(),
                PrismSkyMesh.atFarPlane(event.getProjectionMatrix()),shader,true);
    }

    private static void draw(ClientLevel level, float partial, Matrix4f view, Matrix4f projection,
                             ShaderInstance shader, boolean overlay) {
        float[] tint = RenderSystem.getShaderColor().clone();
        try (var pass = new AstralRenderPass(true)) {
            RenderSystem.disableCull();
            RenderSystem.depthMask(false);
            RenderSystem.setShaderColor(1,1,1,1);
            if (dome == null || overlay != overlayDome) {
                clear();
                dome = build(overlay);
                overlayDome = overlay;
            }
            dome.bind();
            float phase = (float)((level.getGameTime()%36000 + partial)*2*Math.PI/36000);
            dome.drawWithShader(new Matrix4f(view).rotateY(phase),projection,shader);
        } finally {
            VertexBuffer.unbind();
            RenderSystem.setShaderColor(tint[0],tint[1],tint[2],tint[3]);
        }
    }
}
