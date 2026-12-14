package com.dianzhong.lunyi.client;

import com.mojang.blaze3d.systems.RenderSystem;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL14C;

/**
 * Direct VertexBuffer draws bypass RenderType's setup and clear hooks. A preceding
 * batch may have disabled depth testing even when we are drawing opaque geometry.
 */
final class AstralRenderPass implements AutoCloseable {
    private final boolean depth = GL11C.glIsEnabled(GL11C.GL_DEPTH_TEST);
    private final boolean write = GL11C.glGetBoolean(GL11C.GL_DEPTH_WRITEMASK);
    private final int function = GL11C.glGetInteger(GL11C.GL_DEPTH_FUNC);
    private final boolean cull = GL11C.glIsEnabled(GL11C.GL_CULL_FACE);
    private final boolean blend = GL11C.glIsEnabled(GL11C.GL_BLEND);
    private final BlendFactors factors;

    private record BlendFactors(int src, int dst, int srcAlpha, int dstAlpha) {
        static BlendFactors capture() {
            return new BlendFactors(GL11C.glGetInteger(GL14C.GL_BLEND_SRC_RGB),
                    GL11C.glGetInteger(GL14C.GL_BLEND_DST_RGB),
                    GL11C.glGetInteger(GL14C.GL_BLEND_SRC_ALPHA),
                    GL11C.glGetInteger(GL14C.GL_BLEND_DST_ALPHA));
        }
    }

    AstralRenderPass(boolean preview) {
        factors = preview ? BlendFactors.capture() : null;
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11C.GL_LEQUAL);
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        if (preview) {
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
        } else {
            RenderSystem.disableBlend();
        }
    }

    @Override
    public void close() {
        if (factors != null) {
            RenderSystem.blendFuncSeparate(factors.src, factors.dst, factors.srcAlpha, factors.dstAlpha);
        }
        if (blend) RenderSystem.enableBlend();
        else RenderSystem.disableBlend();
        if (cull) RenderSystem.enableCull();
        else RenderSystem.disableCull();
        RenderSystem.depthMask(write);
        RenderSystem.depthFunc(function);
        if (!depth) RenderSystem.disableDepthTest();
    }
}
