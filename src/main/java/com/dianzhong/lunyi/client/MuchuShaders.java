package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.ae2lunyi;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.io.IOException;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import org.jetbrains.annotations.Nullable;

/**
 * 暮初镐身的星夜着色器管理：绘制流动行云、闪烁繁星与划过夜空的流星。
 */
public final class MuchuShaders {
    public static final ResourceLocation MASK_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "textures/item/muchu_mask.png");
    public static final ResourceLocation COSMOS_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "textures/item/muchu_cosmos.png");

    private static final ResourceLocation SHADER_ID =
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "muchu_cosmic");

    @Nullable
    private static ShaderInstance cosmicShader;

    private static final RenderType COSMIC_HEAD_TYPE = RenderType.create(
            "ae2_lunyi:muchu_cosmic",
            DefaultVertexFormat.NEW_ENTITY,
            VertexFormat.Mode.QUADS,
            256,
            false,
            true,
            RenderType.CompositeState.builder()
                    .setShaderState(new RenderStateShard.ShaderStateShard(MuchuShaders::cosmicShader))
                    .setTextureState(new RenderStateShard.TextureStateShard(MASK_TEXTURE, false, false))
                    .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                    .setCullState(RenderStateShard.NO_CULL)
                    .setLightmapState(RenderStateShard.NO_LIGHTMAP)
                    .setOverlayState(RenderStateShard.NO_OVERLAY)
                    .setLayeringState(RenderStateShard.VIEW_OFFSET_Z_LAYERING)
                    .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                    .createCompositeState(false));

    private MuchuShaders() {}

    public static void register(RegisterShadersEvent event) {
        try {
            event.registerShader(
                    new ShaderInstance(event.getResourceProvider(), SHADER_ID, DefaultVertexFormat.NEW_ENTITY),
                    shader -> cosmicShader = shader);
        } catch (IOException e) {
            ae2lunyi.LOGGER.error("Failed to load Muchu cosmic shader", e);
        }
    }

    @Nullable
    public static ShaderInstance cosmicShader() {
        return cosmicShader;
    }

    public static RenderType cosmicHeadRenderType() {
        return COSMIC_HEAD_TYPE;
    }
}
