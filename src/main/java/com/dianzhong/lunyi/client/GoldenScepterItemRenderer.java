package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.ae2lunyi;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.InputStream;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * 「世界权柄 (Authority of the World)」自定义 3D 渲染器：
 * <ul>
 *   <li>全部贴图采用 {@code GL_LINEAR} 线性过滤（配合 1024×1024 亮金锐化高清贴图）；</li>
 *   <li>GUI 栏位：高清 2D 图标 + 中心太阳宝石均匀柔光；</li>
 *   <li>手持 / 掉落 / 展示框等 3D 视角：144×144 平滑双面浮雕雕塑主体（圆柱杖身 + 3D 浮雕缠绕钻带与巴洛克花纹、
 *       球形珐琅环与杖尾、圆润过渡的金翼与太阳光芒、防过曝均匀内发光琥珀太阳宝石），
 *       并在太阳周围以 3D 轨道公转与自转呈现太阳系八大行星（含土星卡西尼环缝光环与天王星侧倾细冰环）。</li>
 * </ul>
 */
public final class GoldenScepterItemRenderer extends BlockEntityWithoutLevelRenderer {
    public static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "textures/item/golden_scepter.png");
    public static final ResourceLocation EMISSIVE_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "textures/item/golden_scepter_emissive.png");
    public static final ResourceLocation PLANETS_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "textures/item/golden_scepter_planets.png");
    public static final ResourceLocation RING_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "textures/item/golden_scepter_ring.png");
    public static final ResourceLocation ORB_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "textures/item/golden_scepter_orb.png");
    public static final ResourceLocation MESH_LOCATION =
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "models/item/golden_scepter_mesh.bin");

    private static final int MAGIC_GSC2 = 0x47534332;
    private static final float CENTER_Z = 0.5f;

    /** 3D 主体：原版实体着色器 + GL_LINEAR 线性过滤，清晰锐利且兼容 Iris 光影。 */
    private static final RenderType SCEPTER_SOLID_TYPE = RenderType.create(
            "ae2_lunyi:golden_scepter_solid",
            DefaultVertexFormat.NEW_ENTITY,
            VertexFormat.Mode.QUADS,
            2048,
            true,
            false,
            RenderType.CompositeState.builder()
                    .setShaderState(RenderStateShard.RENDERTYPE_ENTITY_SOLID_SHADER)
                    .setTextureState(new RenderStateShard.TextureStateShard(TEXTURE, true, false))
                    .setTransparencyState(RenderStateShard.NO_TRANSPARENCY)
                    .setLightmapState(RenderStateShard.LIGHTMAP)
                    .setOverlayState(RenderStateShard.OVERLAY)
                    .createCompositeState(true));

    /** GUI 图标：透明混合 + GL_LINEAR 线性过滤。 */
    private static final RenderType SCEPTER_GUI_TYPE = RenderType.create(
            "ae2_lunyi:golden_scepter_gui",
            DefaultVertexFormat.NEW_ENTITY,
            VertexFormat.Mode.QUADS,
            256,
            false,
            true,
            RenderType.CompositeState.builder()
                    .setShaderState(RenderStateShard.RENDERTYPE_ENTITY_TRANSLUCENT_SHADER)
                    .setTextureState(new RenderStateShard.TextureStateShard(TEXTURE, true, false))
                    .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                    .setCullState(RenderStateShard.NO_CULL)
                    .setLightmapState(RenderStateShard.LIGHTMAP)
                    .setOverlayState(RenderStateShard.OVERLAY)
                    .createCompositeState(false));

    /** 太阳宝石均匀内发光层：半透明全亮插值混合（Translucent）+ GL_LINEAR，绝不过曝爆白。 */
    private static final RenderType SCEPTER_GEM_GLOW_TYPE = RenderType.create(
            "ae2_lunyi:golden_scepter_gem_glow",
            DefaultVertexFormat.NEW_ENTITY,
            VertexFormat.Mode.QUADS,
            512,
            false,
            true,
            RenderType.CompositeState.builder()
                    .setShaderState(RenderStateShard.RENDERTYPE_ENTITY_TRANSLUCENT_EMISSIVE_SHADER)
                    .setTextureState(new RenderStateShard.TextureStateShard(EMISSIVE_TEXTURE, true, false))
                    .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                    .setCullState(RenderStateShard.NO_CULL)
                    .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                    .setOverlayState(RenderStateShard.OVERLAY)
                    .createCompositeState(false));

    /** 八大行星球体：高分段光滑球面 + GL_LINEAR 行星贴图集 + 真实立体受光。 */
    private static final RenderType SCEPTER_PLANET_TYPE = RenderType.create(
            "ae2_lunyi:golden_scepter_planets",
            DefaultVertexFormat.NEW_ENTITY,
            VertexFormat.Mode.QUADS,
            2048,
            true,
            false,
            RenderType.CompositeState.builder()
                    .setShaderState(RenderStateShard.RENDERTYPE_ENTITY_SOLID_SHADER)
                    .setTextureState(new RenderStateShard.TextureStateShard(PLANETS_TEXTURE, true, false))
                    .setTransparencyState(RenderStateShard.NO_TRANSPARENCY)
                    .setLightmapState(RenderStateShard.LIGHTMAP)
                    .setOverlayState(RenderStateShard.OVERLAY)
                    .createCompositeState(false));

    /** 土星 / 天王星光环：双面半透明 + GL_LINEAR 径向卡西尼环缝贴图。 */
    private static final RenderType SCEPTER_RING_TYPE = RenderType.create(
            "ae2_lunyi:golden_scepter_ring",
            DefaultVertexFormat.NEW_ENTITY,
            VertexFormat.Mode.QUADS,
            512,
            false,
            true,
            RenderType.CompositeState.builder()
                    .setShaderState(RenderStateShard.RENDERTYPE_ENTITY_TRANSLUCENT_SHADER)
                    .setTextureState(new RenderStateShard.TextureStateShard(RING_TEXTURE, true, false))
                    .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                    .setCullState(RenderStateShard.NO_CULL)
                    .setLightmapState(RenderStateShard.LIGHTMAP)
                    .setOverlayState(RenderStateShard.OVERLAY)
                    .createCompositeState(false));

    /** 行星极淡大气微光层：极低不透明度加法柔光，让每颗星球如宝石般晶莹通透。 */
    private static final RenderType SCEPTER_ATMO_TYPE = RenderType.create(
            "ae2_lunyi:golden_scepter_atmo",
            DefaultVertexFormat.NEW_ENTITY,
            VertexFormat.Mode.QUADS,
            1024,
            false,
            true,
            RenderType.CompositeState.builder()
                    .setShaderState(RenderStateShard.RENDERTYPE_ENTITY_TRANSLUCENT_EMISSIVE_SHADER)
                    .setTextureState(new RenderStateShard.TextureStateShard(ORB_TEXTURE, true, false))
                    .setTransparencyState(RenderStateShard.ADDITIVE_TRANSPARENCY)
                    .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                    .setOverlayState(RenderStateShard.OVERLAY)
                    .createCompositeState(false));

    /** 预计算单位圆球网格（16 经度 × 12 纬度 = 192 个平滑 quad），运行期零 trig 开销。 */
    private static final int SPHERE_LON = 16;
    private static final int SPHERE_LAT = 12;
    private static final float[] UNIT_SPHERE_VERTS = buildUnitSphere(SPHERE_LON, SPHERE_LAT);
    private static final int UNIT_SPHERE_QUADS = SPHERE_LON * SPHERE_LAT;
    private static final int RING_SEGS = 36;

    /**
     * 太阳系八大行星轨道与外观参数（由内向外：水、金、地、火、木、土、天、海）。
     */
    private record PlanetSpec(
            int tileIndex,
            float orbitFactor,
            float radius,
            float orbitSpeed,
            float phaseOffset,
            float inclinationDeg,
            float ascendingNodeDeg,
            float axialTiltDeg,
            float spinSpeed,
            float ringInner,
            float ringOuter,
            int ringAlpha,
            int atmoR, int atmoG, int atmoB, int atmoAlpha
    ) {}

    private static final PlanetSpec[] SOLAR_SYSTEM = {
            // 1. 水星 Mercury：最内圈、银灰小星、公转最快
            new PlanetSpec(0, 1.54f, 0.0074f, 1.25f, 0.30f,  18.0f,  15.0f,  2.0f, 0.45f, 0f, 0f, 0,   210, 210, 220, 14),
            // 2. 金星 Venus：暖金云层、逆向缓自转
            new PlanetSpec(1, 1.80f, 0.0102f, 0.92f, 2.25f, -15.0f,  60.0f,  6.0f,-0.30f, 0f, 0f, 0,   255, 222, 165, 20),
            // 3. 地球 Earth：蓝海绿陆白云、23.5° 黄赤交角、淡蓝大气晕
            new PlanetSpec(2, 2.08f, 0.0114f, 0.72f, 4.10f,  22.0f, 110.0f, 23.5f, 1.35f, 0f, 0f, 0,   120, 195, 255, 24),
            // 4. 火星 Mars：赤红沙漠与白极冠、25° 倾角
            new PlanetSpec(3, 2.34f, 0.0094f, 0.56f, 0.95f, -24.0f, 155.0f, 25.0f, 1.20f, 0f, 0f, 0,   255, 155, 115, 16),
            // 5. 木星 Jupiter：最大气态巨星、大红斑、快速自转
            new PlanetSpec(4, 2.70f, 0.0176f, 0.40f, 3.05f,  16.0f, 210.0f,  5.0f, 1.80f, 0f, 0f, 0,   255, 210, 165, 18),
            // 6. 土星 Saturn：暖金云带 + 27° 倾斜卡西尼环缝半透明光环
            new PlanetSpec(5, 3.12f, 0.0146f, 0.30f, 5.25f, -22.0f, 265.0f, 27.0f, 1.55f, 1.32f, 2.38f, 225, 255, 232, 185, 18),
            // 7. 天王星 Uranus：晶莹冰青 + 82° 侧躺极淡冰环
            new PlanetSpec(6, 3.44f, 0.0122f, 0.23f, 1.65f,  28.0f, 315.0f, 82.0f,-1.10f, 1.45f, 1.82f,  95, 150, 245, 255, 22),
            // 8. 海王星 Neptune：深邃湛蓝风暴云纹、最外圈悠缓公转
            new PlanetSpec(7, 3.72f, 0.0120f, 0.17f, 4.65f, -26.0f, 350.0f, 28.0f, 1.15f, 0f, 0f, 0,   100, 160, 255, 22)
    };

    @Nullable
    private static GoldenScepterItemRenderer instance;
    @Nullable
    private static ScepterMesh cachedMesh;
    private static boolean loadAttempted = false;

    /**
     * 紧凑平铺顶点数组：每个顶点 8 个 float (x, y, z, u, v, nx, ny, nz)，每 4 个顶点构成 1 个 quad。
     */
    private record ScepterMesh(float gemCx, float gemCy, float gemRadius,
                               float[] mainVerts, int mainQuadCount,
                               float[] emissiveVerts, int emissiveQuadCount) {}

    private GoldenScepterItemRenderer(Minecraft mc) {
        super(mc.getBlockEntityRenderDispatcher(), mc.getEntityModels());
    }

    public static GoldenScepterItemRenderer get() {
        if (instance == null) {
            instance = new GoldenScepterItemRenderer(Minecraft.getInstance());
        }
        return instance;
    }

    public static void invalidateMesh() {
        cachedMesh = null;
        loadAttempted = false;
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext displayContext, PoseStack poseStack,
                             MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        Minecraft mc = Minecraft.getInstance();
        float time = computeTime(mc);
        float pulse = 0.72f + 0.28f * Mth.sin(time * 2.5f);

        if (displayContext == ItemDisplayContext.GUI) {
            renderGuiIcon(poseStack, bufferSource, packedOverlay, pulse);
            return;
        }

        ScepterMesh mesh = getOrLoadMesh();
        if (mesh == null) {
            renderGuiIcon(poseStack, bufferSource, packedOverlay, pulse);
            return;
        }

        PoseStack.Pose pose = poseStack.last();

        // 给本体提供基础金光光照下限（保留立体法线明暗层次的同时，黄昏与暗处依然明亮耀眼）
        int liftedLight = LightTexture.pack(
                Math.max(LightTexture.block(packedLight), 12),
                Math.max(LightTexture.sky(packedLight), 14));

        // 1. 平滑双面浮雕雕塑主体网格（1024×1024 亮金锐化贴图 + 144 网格浮雕花纹 + GL_LINEAR）
        VertexConsumer mainVc = bufferSource.getBuffer(SCEPTER_SOLID_TYPE);
        emitMeshQuads(mainVc, pose, mesh.mainVerts, mesh.mainQuadCount, liftedLight, packedOverlay, 255, 255, 255, 255);

        // 2. 太阳中心琥珀宝石均匀柔光层（与原色半透明融合，整颗宝石通透均匀、绝不过曝爆白）
        int gemAlpha = Mth.clamp((int) (108.0f * (0.85f + 0.15f * pulse)), 85, 125);
        VertexConsumer emisVc = bufferSource.getBuffer(SCEPTER_GEM_GLOW_TYPE);
        emitMeshQuads(emisVc, pose, mesh.emissiveVerts, mesh.emissiveQuadCount,
                LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 255, 255, 255, gemAlpha);

        // 3. 环绕太阳宝石公转与自转的 3D 太阳系八大行星（含土星光环、天王星细环与淡大气微光）
        renderSolarSystem(poseStack, bufferSource, mesh.gemCx, mesh.gemCy, mesh.gemRadius, time, liftedLight);
    }

    private static void renderGuiIcon(PoseStack poseStack, MultiBufferSource bufferSource,
                                      int packedOverlay, float pulse) {
        PoseStack.Pose pose = poseStack.last();
        VertexConsumer vc = bufferSource.getBuffer(SCEPTER_GUI_TYPE);
        emitFlatQuad(vc, pose, CENTER_Z, LightTexture.FULL_BRIGHT, packedOverlay, 255, 255, 255, 255);

        int glowAlpha = Mth.clamp((int) (85.0f * (0.85f + 0.15f * pulse)), 68, 102);
        VertexConsumer emis = bufferSource.getBuffer(SCEPTER_GEM_GLOW_TYPE);
        emitFlatQuad(emis, pose, CENTER_Z + 0.002f, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY,
                255, 255, 255, glowAlpha);
    }

    private static void emitFlatQuad(VertexConsumer vc, PoseStack.Pose pose, float z,
                                     int light, int overlay, int r, int g, int b, int a) {
        vc.addVertex(pose, 0.0f, 0.0f, z).setColor(r, g, b, a).setUv(0.0f, 1.0f).setOverlay(overlay).setLight(light).setNormal(pose, 0.0f, 0.0f, 1.0f);
        vc.addVertex(pose, 1.0f, 0.0f, z).setColor(r, g, b, a).setUv(1.0f, 1.0f).setOverlay(overlay).setLight(light).setNormal(pose, 0.0f, 0.0f, 1.0f);
        vc.addVertex(pose, 1.0f, 1.0f, z).setColor(r, g, b, a).setUv(1.0f, 0.0f).setOverlay(overlay).setLight(light).setNormal(pose, 0.0f, 0.0f, 1.0f);
        vc.addVertex(pose, 0.0f, 1.0f, z).setColor(r, g, b, a).setUv(0.0f, 0.0f).setOverlay(overlay).setLight(light).setNormal(pose, 0.0f, 0.0f, 1.0f);
    }

    private static void emitMeshQuads(VertexConsumer vc, PoseStack.Pose pose,
                                      float[] verts, int quadCount,
                                      int light, int overlay, int r, int g, int b, int a) {
        int totalVerts = quadCount * 4;
        for (int i = 0; i < totalVerts; i++) {
            int off = i * 8;
            vc.addVertex(pose, verts[off], verts[off + 1], verts[off + 2] + CENTER_Z)
                    .setColor(r, g, b, a)
                    .setUv(verts[off + 3], verts[off + 4])
                    .setOverlay(overlay)
                    .setLight(light)
                    .setNormal(pose, verts[off + 5], verts[off + 6], verts[off + 7]);
        }
    }

    /**
     * 在太阳宝石周围绘制太阳系八大行星：
     * 每颗行星拥有独立的 3D 倾斜轨道、公转速度、自转轴倾角与自转角速度，土星与天王星附带倾斜半透明行星环。
     * <p>
     * 必须按 {@link RenderType} 分轮顺序调用 {@code bufferSource.getBuffer(...)}，避免共享 {@code BufferBuilder}
     * 在连续获取不同自定义 {@code RenderType} 时被提前关闭（修复打开背包渲染玩家手持模型时触发 {@code Not building!}）。
     */
    private static void renderSolarSystem(PoseStack poseStack, MultiBufferSource bufferSource,
                                          float cx, float cy, float gemRadius, float time, int liftedLight) {
        int planetLight = LightTexture.pack(
                Math.max(LightTexture.block(liftedLight), 13),
                Math.max(LightTexture.sky(liftedLight), 15));

        int count = SOLAR_SYSTEM.length;
        float[] oxArr = new float[count];
        float[] oyArr = new float[count];
        float[] ozArr = new float[count];

        for (int i = 0; i < count; i++) {
            PlanetSpec p = SOLAR_SYSTEM[i];
            float orbitR = gemRadius * p.orbitFactor;
            float angle = time * p.orbitSpeed + p.phaseOffset;

            float lx = Mth.cos(angle) * orbitR;
            float ly = Mth.sin(angle) * orbitR;
            float incRad = p.inclinationDeg * Mth.DEG_TO_RAD;
            float nodeRad = p.ascendingNodeDeg * Mth.DEG_TO_RAD;

            float ty = ly * Mth.cos(incRad);
            float tz = ly * Mth.sin(incRad);
            float cosN = Mth.cos(nodeRad), sinN = Mth.sin(nodeRad);
            oxArr[i] = cx + (lx * cosN - ty * sinN);
            oyArr[i] = cy + (lx * sinN + ty * cosN);
            ozArr[i] = CENTER_Z + tz;
        }

        // 4x2 图集内留出 2px 安全内边距，确保 GL_LINEAR 绝不串色
        final float padU = 2.0f / 512.0f;
        final float padV = 2.0f / 256.0f;
        final float tileW = 0.25f - 2.0f * padU;
        final float tileH = 0.50f - 2.0f * padV;

        // Pass 1：整批绘制 8 颗行星本体（带轴倾角与自转）
        VertexConsumer planetVc = bufferSource.getBuffer(SCEPTER_PLANET_TYPE);
        for (int i = 0; i < count; i++) {
            PlanetSpec p = SOLAR_SYSTEM[i];
            float tileU0 = (p.tileIndex % 4) * 0.25f + padU;
            float tileV0 = (p.tileIndex / 4) * 0.50f + padV;

            poseStack.pushPose();
            poseStack.translate(oxArr[i], oyArr[i], ozArr[i]);
            poseStack.mulPose(Axis.XP.rotationDegrees(18.0f));
            poseStack.mulPose(Axis.ZP.rotationDegrees(p.axialTiltDeg));
            poseStack.mulPose(Axis.YP.rotation(time * p.spinSpeed));
            emitTexturedSphere(planetVc, poseStack.last(), p.radius, tileU0, tileV0, tileW, tileH,
                    planetLight, OverlayTexture.NO_OVERLAY, 255, 255, 255, 255);
            poseStack.popPose();
        }

        // Pass 2：整批绘制行星环（土星卡西尼光环 / 天王星极淡冰环）
        VertexConsumer ringVc = bufferSource.getBuffer(SCEPTER_RING_TYPE);
        for (int i = 0; i < count; i++) {
            PlanetSpec p = SOLAR_SYSTEM[i];
            if (p.ringOuter <= p.ringInner || p.ringAlpha <= 0) continue;

            int rTint = (p.tileIndex == 6) ? 190 : 255;
            int gTint = (p.tileIndex == 6) ? 242 : 246;
            int bTint = (p.tileIndex == 6) ? 255 : 225;

            poseStack.pushPose();
            poseStack.translate(oxArr[i], oyArr[i], ozArr[i]);
            poseStack.mulPose(Axis.XP.rotationDegrees(18.0f));
            poseStack.mulPose(Axis.ZP.rotationDegrees(p.axialTiltDeg));
            emitPlanetRing(ringVc, poseStack.last(), p.radius * p.ringInner, p.radius * p.ringOuter,
                    planetLight, OverlayTexture.NO_OVERLAY, rTint, gTint, bTint, p.ringAlpha);
            poseStack.popPose();
        }

        // Pass 3：整批绘制极淡的对应色大气微光
        VertexConsumer atmoVc = bufferSource.getBuffer(SCEPTER_ATMO_TYPE);
        for (int i = 0; i < count; i++) {
            PlanetSpec p = SOLAR_SYSTEM[i];
            if (p.atmoAlpha <= 0) continue;

            poseStack.pushPose();
            poseStack.translate(oxArr[i], oyArr[i], ozArr[i]);
            poseStack.mulPose(Axis.XP.rotationDegrees(18.0f));
            poseStack.mulPose(Axis.ZP.rotationDegrees(p.axialTiltDeg));
            emitTexturedSphere(atmoVc, poseStack.last(), p.radius * 1.14f, 0.0f, 0.0f, 1.0f, 1.0f,
                    LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY,
                    p.atmoR, p.atmoG, p.atmoB, p.atmoAlpha);
            poseStack.popPose();
        }
    }

    private static void emitTexturedSphere(VertexConsumer vc, PoseStack.Pose pose, float radius,
                                           float uBase, float vBase, float uSpan, float vSpan,
                                           int light, int overlay, int r, int g, int b, int a) {
        int totalVerts = UNIT_SPHERE_QUADS * 4;
        for (int i = 0; i < totalVerts; i++) {
            int off = i * 5;
            float nx = UNIT_SPHERE_VERTS[off];
            float ny = UNIT_SPHERE_VERTS[off + 1];
            float nz = UNIT_SPHERE_VERTS[off + 2];
            float u = uBase + UNIT_SPHERE_VERTS[off + 3] * uSpan;
            float v = vBase + UNIT_SPHERE_VERTS[off + 4] * vSpan;
            vc.addVertex(pose, nx * radius, ny * radius, nz * radius)
                    .setColor(r, g, b, a)
                    .setUv(u, v)
                    .setOverlay(overlay)
                    .setLight(light)
                    .setNormal(pose, nx, ny, nz);
        }
    }

    /** 绘制位于赤道面（XZ 平面）的平滑圆环，径向 U 从 0（内缘）映射到 1（外缘）。 */
    private static void emitPlanetRing(VertexConsumer vc, PoseStack.Pose pose,
                                       float innerR, float outerR,
                                       int light, int overlay, int r, int g, int b, int a) {
        for (int i = 0; i < RING_SEGS; i++) {
            float a0 = (float) i / RING_SEGS * Mth.TWO_PI;
            float a1 = (float) (i + 1) / RING_SEGS * Mth.TWO_PI;
            float c0 = Mth.cos(a0), s0 = Mth.sin(a0);
            float c1 = Mth.cos(a1), s1 = Mth.sin(a1);

            vc.addVertex(pose, c0 * innerR, 0.0f, s0 * innerR).setColor(r, g, b, a).setUv(0.0f, 0.0f).setOverlay(overlay).setLight(light).setNormal(pose, 0.0f, 1.0f, 0.0f);
            vc.addVertex(pose, c0 * outerR, 0.0f, s0 * outerR).setColor(r, g, b, a).setUv(1.0f, 0.0f).setOverlay(overlay).setLight(light).setNormal(pose, 0.0f, 1.0f, 0.0f);
            vc.addVertex(pose, c1 * outerR, 0.0f, s1 * outerR).setColor(r, g, b, a).setUv(1.0f, 1.0f).setOverlay(overlay).setLight(light).setNormal(pose, 0.0f, 1.0f, 0.0f);
            vc.addVertex(pose, c1 * innerR, 0.0f, s1 * innerR).setColor(r, g, b, a).setUv(0.0f, 1.0f).setOverlay(overlay).setLight(light).setNormal(pose, 0.0f, 1.0f, 0.0f);
        }
    }

    /** 预烘焙单位球（每个顶点 5 个 float：nx, ny, nz, u, v），CCW 外向绕序。 */
    private static float[] buildUnitSphere(int lonSegs, int latSegs) {
        float[] out = new float[lonSegs * latSegs * 4 * 5];
        int ptr = 0;
        for (int lat = 0; lat < latSegs; lat++) {
            float v0 = (float) lat / latSegs;
            float v1 = (float) (lat + 1) / latSegs;
            float theta0 = v0 * Mth.PI;
            float theta1 = v1 * Mth.PI;
            float sinT0 = Mth.sin(theta0), cosT0 = Mth.cos(theta0);
            float sinT1 = Mth.sin(theta1), cosT1 = Mth.cos(theta1);

            for (int lon = 0; lon < lonSegs; lon++) {
                float u0 = (float) lon / lonSegs;
                float u1 = (float) (lon + 1) / lonSegs;
                float phi0 = u0 * Mth.TWO_PI;
                float phi1 = u1 * Mth.TWO_PI;
                float sinP0 = Mth.sin(phi0), cosP0 = Mth.cos(phi0);
                float sinP1 = Mth.sin(phi1), cosP1 = Mth.cos(phi1);

                // CCW outward winding: (+phi) x (+theta) = outward normal
                ptr = putSphereVtx(out, ptr, sinT0 * cosP0, cosT0, sinT0 * sinP0, u0, v0);
                ptr = putSphereVtx(out, ptr, sinT0 * cosP1, cosT0, sinT0 * sinP1, u1, v0);
                ptr = putSphereVtx(out, ptr, sinT1 * cosP1, cosT1, sinT1 * sinP1, u1, v1);
                ptr = putSphereVtx(out, ptr, sinT1 * cosP0, cosT1, sinT1 * sinP0, u0, v1);
            }
        }
        return out;
    }

    private static int putSphereVtx(float[] out, int ptr, float nx, float ny, float nz, float u, float v) {
        out[ptr++] = nx;
        out[ptr++] = ny;
        out[ptr++] = nz;
        out[ptr++] = u;
        out[ptr++] = v;
        return ptr;
    }

    private static float computeTime(Minecraft mc) {
        if (mc.level != null) {
            float partial = mc.getTimer().getGameTimeDeltaPartialTick(true);
            return (float) ((mc.level.getGameTime() % 240000L) + partial) * 0.05f;
        }
        return (System.nanoTime() % 1_000_000_000_000L) * 1.0e-9f;
    }

    @Nullable
    private static ScepterMesh getOrLoadMesh() {
        if (loadAttempted) {
            return cachedMesh;
        }
        loadAttempted = true;
        Optional<Resource> res = Minecraft.getInstance().getResourceManager().getResource(MESH_LOCATION);
        if (res.isEmpty()) {
            ae2lunyi.LOGGER.warn("Golden scepter mesh resource missing: {}", MESH_LOCATION);
            return null;
        }
        try (InputStream in = res.get().open();
             DataInputStream dis = new DataInputStream(new BufferedInputStream(in))) {
            int magic = dis.readInt();
            if (magic != MAGIC_GSC2) {
                ae2lunyi.LOGGER.warn("Unexpected golden scepter mesh magic: 0x{}", Integer.toHexString(magic));
                return null;
            }
            float gemCx = dis.readFloat();
            float gemCy = dis.readFloat();
            float gemRadius = dis.readFloat();
            int mainQuads = dis.readInt();
            float[] mainVerts = readCompactQuads(dis, mainQuads);
            int emisQuads = dis.readInt();
            float[] emisVerts = readCompactQuads(dis, emisQuads);
            cachedMesh = new ScepterMesh(gemCx, gemCy, gemRadius, mainVerts, mainQuads, emisVerts, emisQuads);
            ae2lunyi.LOGGER.info("Loaded Authority of the World smooth 3D mesh: {} main quads, {} emissive quads",
                    mainQuads, emisQuads);
        } catch (Exception e) {
            ae2lunyi.LOGGER.error("Failed to load Authority of the World 3D mesh", e);
            cachedMesh = null;
        }
        return cachedMesh;
    }

    private static float[] readCompactQuads(DataInputStream dis, int quadCount) throws java.io.IOException {
        int totalVerts = quadCount * 4;
        float[] out = new float[totalVerts * 8];
        for (int i = 0; i < totalVerts; i++) {
            int off = i * 8;
            out[off]     = dis.readShort() / 32000.0f;
            out[off + 1] = dis.readShort() / 32000.0f;
            out[off + 2] = dis.readShort() / 128000.0f;
            out[off + 3] = dis.readShort() / 32000.0f;
            out[off + 4] = dis.readShort() / 32000.0f;
            float nx = dis.readByte() / 127.0f;
            float ny = dis.readByte() / 127.0f;
            float nz = dis.readByte() / 127.0f;
            float len = Mth.sqrt(nx * nx + ny * ny + nz * nz);
            if (len > 1.0e-5f) {
                nx /= len;
                ny /= len;
                nz /= len;
            } else {
                nx = 0.0f;
                ny = 0.0f;
                nz = 1.0f;
            }
            out[off + 5] = nx;
            out[off + 6] = ny;
            out[off + 7] = nz;
        }
        return out;
    }
}
