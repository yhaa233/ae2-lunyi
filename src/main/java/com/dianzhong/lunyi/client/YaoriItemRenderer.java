package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.ae2lunyi;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.shaders.AbstractUniform;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 曜日自定义物品渲染器：先绘制原版完整 3D 挤压贴图，再紧贴剑身与太阳核心表面叠加流动寰宇与旋转日轮层。
 */
public final class YaoriItemRenderer extends BlockEntityWithoutLevelRenderer {
    /** 紧贴原版物品正反面（8.5/16 与 7.5/16），侧面视角无浮空双贴图割裂感。 */
    private static final float FRONT_Z = 8.5f / 16.0f + 0.00025f;
    private static final float BACK_Z = 7.5f / 16.0f - 0.00025f;

    @Nullable
    private static YaoriItemRenderer instance;
    @Nullable
    private static BakedModel baseModel;
    @Nullable
    private static List<BladeSpan> bladeSpans;

    private record BladeSpan(float x0, float y0, float x1, float y1) {}

    private YaoriItemRenderer(Minecraft mc) {
        super(mc.getBlockEntityRenderDispatcher(), mc.getEntityModels());
    }

    public static YaoriItemRenderer get() {
        if (instance == null) {
            instance = new YaoriItemRenderer(Minecraft.getInstance());
        }
        return instance;
    }

    public static void setBaseModel(@Nullable BakedModel model) {
        baseModel = model;
        bladeSpans = null;
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext displayContext, PoseStack poseStack,
                             MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        BakedModel model = baseModel;
        if (model == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ItemRenderer itemRenderer = mc.getItemRenderer();

        // 1. 先绘制原始 3D 挤压贴图（完整的剑柄、太阳护手、光芒、金粉剑刃边）
        boolean direct = displayContext != ItemDisplayContext.GUI && !displayContext.firstPerson();
        RenderType baseType = ItemBlockRenderTypes.getRenderType(stack, direct);
        VertexConsumer baseBuffer = direct
                ? ItemRenderer.getFoilBufferDirect(bufferSource, baseType, true, stack.hasFoil())
                : ItemRenderer.getFoilBuffer(bufferSource, baseType, true, stack.hasFoil());
        itemRenderer.renderModelLists(model, stack, packedLight, packedOverlay, poseStack, baseBuffer);

        // 2. 紧贴剑身内部与太阳核心叠加流动星云与慢速旋转日轮（与剑身融为一体）
        float time = computeTime(mc);
        boolean isGui = displayContext == ItemDisplayContext.GUI;
        float yaw = 0.0f;
        float pitch = 0.0f;
        if (!isGui) {
            Entity cam = mc.getCameraEntity();
            if (cam != null) {
                float partial = mc.getTimer().getGameTimeDeltaPartialTick(true);
                yaw = (float) Math.toRadians(cam.getViewYRot(partial));
                pitch = (float) Math.toRadians(cam.getViewXRot(partial));
            }
        }

        ShaderInstance shader = YaoriShaders.cosmicShader();
        if (shader != null && !YaoriShaders.isIrisShaderActive()) {
            renderWithCustomShader(shader, poseStack, bufferSource, time, yaw, pitch, isGui);
        } else {
            renderIrisFallback(poseStack, bufferSource, time, yaw, pitch, isGui);
        }
    }

    private static float computeTime(Minecraft mc) {
        if (mc.level != null) {
            float partial = mc.getTimer().getGameTimeDeltaPartialTick(true);
            return (float) ((mc.level.getGameTime() % 240000L) + partial) * 0.05f;
        }
        return (System.nanoTime() % 1_000_000_000_000L) * 1.0e-9f;
    }

    private static void renderWithCustomShader(ShaderInstance shader, PoseStack poseStack,
                                               MultiBufferSource bufferSource,
                                               float time, float yaw, float pitch, boolean isGui) {
        RenderType cosmicType = YaoriShaders.cosmicBladeRenderType();
        if (bufferSource instanceof MultiBufferSource.BufferSource bs) {
            bs.endBatch(cosmicType);
        }

        setUniform(shader, "CosmicTime", time);
        setUniform(shader, "CosmicYaw", yaw);
        setUniform(shader, "CosmicPitch", pitch);
        setUniform(shader, "CosmicExternalScale", isGui ? 0.0f : 1.0f);

        VertexConsumer vc = bufferSource.getBuffer(cosmicType);
        PoseStack.Pose pose = poseStack.last();

        // 正面 (+Z)
        emitVertex(vc, pose, 0.0f, 0.0f, FRONT_Z, 0.0f, 1.0f, 0.0f, 0.0f, 1.0f, 255);
        emitVertex(vc, pose, 1.0f, 0.0f, FRONT_Z, 1.0f, 1.0f, 0.0f, 0.0f, 1.0f, 255);
        emitVertex(vc, pose, 1.0f, 1.0f, FRONT_Z, 1.0f, 0.0f, 0.0f, 0.0f, 1.0f, 255);
        emitVertex(vc, pose, 0.0f, 1.0f, FRONT_Z, 0.0f, 0.0f, 0.0f, 0.0f, 1.0f, 255);

        // 背面 (-Z)
        emitVertex(vc, pose, 0.0f, 1.0f, BACK_Z, 0.0f, 0.0f, 0.0f, 0.0f, -1.0f, 255);
        emitVertex(vc, pose, 1.0f, 1.0f, BACK_Z, 1.0f, 0.0f, 0.0f, 0.0f, -1.0f, 255);
        emitVertex(vc, pose, 1.0f, 0.0f, BACK_Z, 1.0f, 1.0f, 0.0f, 0.0f, -1.0f, 255);
        emitVertex(vc, pose, 0.0f, 0.0f, BACK_Z, 0.0f, 1.0f, 0.0f, 0.0f, -1.0f, 255);

        if (bufferSource instanceof MultiBufferSource.BufferSource bs) {
            bs.endBatch(cosmicType);
        }
    }

    /**
     * Iris 光影包开启时的原生 RenderType 兜底：紧贴剑身像素条渲染两层流动星云，完全兼容光影。
     */
    private static void renderIrisFallback(PoseStack poseStack, MultiBufferSource bufferSource,
                                           float time, float yaw, float pitch, boolean isGui) {
        List<BladeSpan> spans = loadBladeSpans();
        if (spans.isEmpty()) {
            return;
        }
        PoseStack.Pose pose = poseStack.last();
        float parallaxX = isGui ? 0.0f : Mth.sin(yaw) * 0.35f;
        float parallaxY = isGui ? 0.0f : Mth.sin(pitch) * 0.35f;

        float u1 = (-time * 0.09f + parallaxX) % 1.0f;
        float v1 = (time * 0.09f + parallaxY) % 1.0f;
        VertexConsumer vc1 = bufferSource.getBuffer(RenderType.entityTranslucentEmissive(YaoriShaders.COSMOS_TEXTURE));
        emitBladeSpans(vc1, pose, spans, 1.35f, u1, v1, 0.0f, 255);

        float u2 = (-time * 0.17f + parallaxX * 1.85f + 0.37f) % 1.0f;
        float v2 = (time * 0.14f + parallaxY * 1.85f + 0.61f) % 1.0f;
        VertexConsumer vc2 = bufferSource.getBuffer(RenderType.energySwirl(YaoriShaders.COSMOS_TEXTURE, u2, v2));
        emitBladeSpans(vc2, pose, spans, 1.95f, 0.0f, 0.0f, 0.0002f, 180);
    }

    private static void emitBladeSpans(VertexConsumer vc, PoseStack.Pose pose, List<BladeSpan> spans,
                                       float uvScale, float uOffset, float vOffset, float zExtra, int alpha) {
        float fz = FRONT_Z + zExtra;
        float bz = BACK_Z - zExtra;
        for (BladeSpan s : spans) {
            float u0 = s.x0 * uvScale + uOffset;
            float u1 = s.x1 * uvScale + uOffset;
            float vBottom = (1.0f - s.y0) * uvScale + vOffset;
            float vTop = (1.0f - s.y1) * uvScale + vOffset;

            emitVertex(vc, pose, s.x0, s.y0, fz, u0, vBottom, 0.0f, 0.0f, 1.0f, alpha);
            emitVertex(vc, pose, s.x1, s.y0, fz, u1, vBottom, 0.0f, 0.0f, 1.0f, alpha);
            emitVertex(vc, pose, s.x1, s.y1, fz, u1, vTop, 0.0f, 0.0f, 1.0f, alpha);
            emitVertex(vc, pose, s.x0, s.y1, fz, u0, vTop, 0.0f, 0.0f, 1.0f, alpha);

            emitVertex(vc, pose, s.x0, s.y1, bz, u0, vTop, 0.0f, 0.0f, -1.0f, alpha);
            emitVertex(vc, pose, s.x1, s.y1, bz, u1, vTop, 0.0f, 0.0f, -1.0f, alpha);
            emitVertex(vc, pose, s.x1, s.y0, bz, u1, vBottom, 0.0f, 0.0f, -1.0f, alpha);
            emitVertex(vc, pose, s.x0, s.y0, bz, u0, vBottom, 0.0f, 0.0f, -1.0f, alpha);
        }
    }

    private static void emitVertex(VertexConsumer vc, PoseStack.Pose pose,
                                   float x, float y, float z, float u, float v,
                                   float nx, float ny, float nz, int alpha) {
        vc.addVertex(pose, x, y, z)
                .setColor(255, 255, 255, alpha)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT)
                .setNormal(pose, nx, ny, nz);
    }

    private static void setUniform(ShaderInstance shader, String name, float value) {
        AbstractUniform uniform = shader.safeGetUniform(name);
        uniform.set(value);
    }

    /** 只抽取剑身内部区域（R > 128）供 Iris 光影兜底使用，不含护手太阳圆盘。 */
    private static List<BladeSpan> loadBladeSpans() {
        if (bladeSpans != null) {
            return bladeSpans;
        }
        List<BladeSpan> spans = new ArrayList<>();
        Optional<Resource> res = Minecraft.getInstance().getResourceManager().getResource(YaoriShaders.MASK_TEXTURE);
        if (res.isPresent()) {
            try (InputStream in = res.get().open(); NativeImage img = NativeImage.read(in)) {
                int w = img.getWidth();
                int h = img.getHeight();
                for (int py = 0; py < h; py++) {
                    int px = 0;
                    while (px < w) {
                        while (px < w && !isBladePixel(img.getPixelRGBA(px, py))) {
                            px++;
                        }
                        if (px >= w) {
                            break;
                        }
                        int start = px;
                        while (px < w && isBladePixel(img.getPixelRGBA(px, py))) {
                            px++;
                        }
                        float x0 = start / (float) w;
                        float x1 = px / (float) w;
                        float y1 = 1.0f - py / (float) h;
                        float y0 = 1.0f - (py + 1) / (float) h;
                        boolean merged = false;
                        for (int i = spans.size() - 1; i >= 0; i--) {
                            BladeSpan prev = spans.get(i);
                            if (Math.abs(prev.y0 - y1) < 1e-5f && prev.x0 == x0 && prev.x1 == x1) {
                                spans.set(i, new BladeSpan(x0, y0, x1, prev.y1));
                                merged = true;
                                break;
                            }
                        }
                        if (!merged) {
                            spans.add(new BladeSpan(x0, y0, x1, y1));
                        }
                    }
                }
            } catch (Exception e) {
                ae2lunyi.LOGGER.warn("Failed to read yaori_mask.png for Iris fallback", e);
            }
        }
        bladeSpans = List.copyOf(spans);
        return bladeSpans;
    }

    private static boolean isBladePixel(int abgr) {
        int alpha = (abgr >>> 24) & 0xFF;
        int red = abgr & 0xFF;
        return alpha >= 128 && red >= 128;
    }
}
