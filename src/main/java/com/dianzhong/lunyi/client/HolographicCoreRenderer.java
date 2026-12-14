package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.block.HolographicCoreBlock;
import com.dianzhong.lunyi.registry.ModBlocks;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/** 区块网格负责带窗口的外壳。内壁与唯一的旋转立方体共用深度缓冲。 */
public final class HolographicCoreRenderer extends BlockEntityWithoutLevelRenderer
        implements BlockEntityRenderer<HolographicCoreBlock.Core> {
    static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath(
            ae2lunyi.MODID, "textures/entity/holographic_core.png");
    private static final Direction[] FACES = Direction.values();

    HolographicCoreRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    @Override
    public void render(HolographicCoreBlock.Core core, float partialTick, PoseStack poses,
                       MultiBufferSource buffers, int light, int overlay) {
        if (core.getLevel() != null && !core.getBlockState().getValue(HolographicCoreBlock.INTEGRATED)) {
            renderInterior(poses, buffers, core.getLevel().getGameTime(), partialTick, overlay);
        }
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack poses,
                             MultiBufferSource buffers, int light, int overlay) {
        Minecraft mc = Minecraft.getInstance();
        mc.getBlockRenderer().renderSingleBlock(ModBlocks.HOLOGRAPHIC_CORE.get().defaultBlockState(),
                poses, buffers, light, overlay, net.neoforged.neoforge.client.model.data.ModelData.EMPTY, null);
        renderInterior(poses, buffers, mc.level == null ? 0L : mc.level.getGameTime(),
                mc.getTimer().getGameTimeDeltaPartialTick(true), overlay);
    }

    private static void renderInterior(PoseStack poses, MultiBufferSource buffers, long tick, float partialTick, int overlay) {
        emitInterior(poses, buffers.getBuffer(RenderType.entityCutout(TEXTURE)), tick, partialTick, overlay);
    }

    static void emitInterior(PoseStack poses, VertexConsumer vertices, long tick, float partialTick, int overlay) {
        poses.pushPose();
        poses.translate(0.5F, 0.5F, 0.5F);
        // 向内的面只有远端可见，透过窗口能看到内壁，不会看到相邻方块。
        box(poses, vertices, 0.49F, true, overlay);
        rotate(poses, tick, partialTick);
        box(poses, vertices, 0.195F, false, overlay);
        poses.popPose();
    }

    /** One world-space rotor shared by all four open sight lines. */
    static void emitCentralCube(PoseStack poses, VertexConsumer vertices, long tick, float partialTick) {
        poses.pushPose();
        poses.translate(0, 6, 0);
        poses.scale(5.1F, 5.1F, 5.1F);
        rotate(poses, tick, partialTick);
        box(poses, vertices, .195F, false, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY);
        poses.popPose();
    }

    private static void rotate(PoseStack poses, long tick, float partialTick) {
        float phase = (float) ((tick % 80 + partialTick) * (2 * Math.PI / 80));
        poses.translate(0, 0.024 * Math.sin(phase * 2), 0);
        poses.mulPose(Axis.YP.rotation(phase));
        poses.mulPose(Axis.XP.rotation(0.55F + 0.17F * (float) Math.sin(phase)));
        poses.mulPose(Axis.ZP.rotationDegrees(35));
    }

    private static void box(PoseStack poses, VertexConsumer vertices, float radius, boolean inside, int overlay) {
        // 左半张为内壁，右半张为晶体表面。将同一朝上的四边形转到六个方向。
        float y = inside ? -radius : radius;
        float u = inside ? 0 : 0.5F;
        for (Direction face : FACES) {
            poses.pushPose();
            poses.mulPose(face.getRotation());
            var pose = poses.last();
            vertex(vertices, pose, -radius, y, -radius, u, 0, overlay);
            vertex(vertices, pose, -radius, y,  radius, u, 1, overlay);
            vertex(vertices, pose,  radius, y,  radius, u + 0.5F, 1, overlay);
            vertex(vertices, pose,  radius, y, -radius, u + 0.5F, 0, overlay);
            poses.popPose();
        }
    }

    private static void vertex(VertexConsumer vertices, PoseStack.Pose pose, float x, float y, float z,
                               float u, float v, int overlay) {
        vertices.addVertex(pose, x, y, z).setColor(0xFFFFFFFF).setUv(u, v)
                .setOverlay(overlay).setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0, 1, 0);
    }
}
