package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.ae2lunyi;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.lang.reflect.Method;

/**
 * 曜日剑身的寰宇流动着色器与渲染类型管理。
 * <p>
 * 默认使用自定义核心着色器 {@code ae2_lunyi:yaori_cosmic} 在剑身与护手太阳内绘制流动星云与慢速旋转太阳；
 * 若玩家启用了 Iris 光影包，则自动降级到原版 {@link RenderType#energySwirl} 多层流动方案以保证光影兼容。
 */
public final class YaoriShaders {
    public static final ResourceLocation MASK_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "textures/item/yaori_mask.png");
    public static final ResourceLocation COSMOS_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "textures/item/yaori_cosmos.png");

    private static final ResourceLocation SHADER_ID =
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "yaori_cosmic");

    @Nullable
    private static ShaderInstance cosmicShader;

    private static final RenderType COSMIC_BLADE_TYPE = RenderType.create(
            "ae2_lunyi:yaori_cosmic",
            DefaultVertexFormat.NEW_ENTITY,
            VertexFormat.Mode.QUADS,
            256,
            false,
            true,
            RenderType.CompositeState.builder()
                    .setShaderState(new RenderStateShard.ShaderStateShard(YaoriShaders::cosmicShader))
                    .setTextureState(new RenderStateShard.TextureStateShard(MASK_TEXTURE, false, false))
                    .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                    .setCullState(RenderStateShard.NO_CULL)
                    .setLightmapState(RenderStateShard.NO_LIGHTMAP)
                    .setOverlayState(RenderStateShard.NO_OVERLAY)
                    .setLayeringState(RenderStateShard.VIEW_OFFSET_Z_LAYERING)
                    .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                    .createCompositeState(false));

    private static boolean irisChecked;
    @Nullable
    private static Object irisApiInstance;
    @Nullable
    private static Method irisIsShaderPackInUse;

    private YaoriShaders() {}

    public static void register(RegisterShadersEvent event) {
        try {
            event.registerShader(
                    new ShaderInstance(event.getResourceProvider(), SHADER_ID, DefaultVertexFormat.NEW_ENTITY),
                    shader -> cosmicShader = shader);
        } catch (IOException e) {
            ae2lunyi.LOGGER.error("Failed to load Yaori cosmic shader", e);
        }
    }

    @Nullable
    public static ShaderInstance cosmicShader() {
        return cosmicShader;
    }

    public static RenderType cosmicBladeRenderType() {
        return COSMIC_BLADE_TYPE;
    }

    /** 检查是否启用了 Iris 光影包（无硬依赖，未装 Iris 时恒返回 false）。 */
    public static boolean isIrisShaderActive() {
        if (!irisChecked) {
            irisChecked = true;
            try {
                Class<?> apiClass = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                irisApiInstance = apiClass.getMethod("getInstance").invoke(null);
                irisIsShaderPackInUse = apiClass.getMethod("isShaderPackInUse");
            } catch (Throwable ignored) {
                irisApiInstance = null;
                irisIsShaderPackInUse = null;
            }
        }
        if (irisApiInstance == null || irisIsShaderPackInUse == null) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(irisIsShaderPackInUse.invoke(irisApiInstance));
        } catch (Throwable ignored) {
            return false;
        }
    }
}
