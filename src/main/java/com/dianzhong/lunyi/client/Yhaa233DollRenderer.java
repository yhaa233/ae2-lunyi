package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.block.Yhaa233DollBlock;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/**
 * 作者玩偶（yhaa233）渲染器：同时负责放置方块渲染、物品栏/手持渲染与头盔栏佩戴旋转渲染。
 */
public final class Yhaa233DollRenderer extends BlockEntityWithoutLevelRenderer
        implements BlockEntityRenderer<Yhaa233DollBlock.DollBlockEntity> {
    public static final float PLACED_SCALE = 0.56F;
    public static final float WORN_SCALE = 0.52F;

    private static Yhaa233DollModel cachedModel;

    public Yhaa233DollRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    public static void invalidateModel() {
        cachedModel = null;
    }

    private static Yhaa233DollModel model() {
        if (cachedModel == null) {
            try {
                cachedModel = new Yhaa233DollModel(
                        Minecraft.getInstance().getEntityModels().bakeLayer(Yhaa233DollModel.LAYER_LOCATION));
            } catch (IllegalArgumentException ignored) {
                cachedModel = new Yhaa233DollModel(Yhaa233DollModel.createBodyLayer().bakeRoot());
            }
        }
        return cachedModel;
    }

    public static float continuousSpinYaw(float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        long ticks = mc.level != null ? mc.level.getGameTime() : (System.currentTimeMillis() / 50L);
        return Yhaa233DollBlock.DollBlockEntity.normalizeAngle(
                (ticks + partialTick) * Yhaa233DollBlock.DollBlockEntity.DEG_PER_TICK);
    }

    /**
     * 在当前 PoseStack 原点（底面正中，+Y 朝上，-Z 朝前）绘制玩偶。
     */
    public static void renderDollAtOrigin(PoseStack poses, MultiBufferSource buffers,
                                          int light, int overlay, float yawDeg, float scale) {
        renderDollAtOrigin(poses, buffers, light, overlay, yawDeg, scale, false);
    }

    public static void renderDollAtOrigin(PoseStack poses, MultiBufferSource buffers,
                                          int light, int overlay, float yawDeg, float scale, boolean foil) {
        poses.pushPose();
        poses.mulPose(Axis.YP.rotationDegrees(yawDeg));
        poses.scale(-scale, -scale, scale);
        RenderType renderType = RenderType.entityTranslucent(Yhaa233DollModel.TEXTURE);
        VertexConsumer consumer = foil
                ? ItemRenderer.getFoilBufferDirect(buffers, renderType, false, true)
                : buffers.getBuffer(renderType);
        model().render(poses, consumer, light, overlay);
        poses.popPose();
    }

    @Override
    public void render(Yhaa233DollBlock.DollBlockEntity doll, float partialTick, PoseStack poses,
                       MultiBufferSource buffers, int light, int overlay) {
        long gameTime = doll.getLevel() != null ? doll.getLevel().getGameTime() : 0L;
        float yaw = doll.computeYaw(gameTime, partialTick);
        poses.pushPose();
        poses.translate(0.5F, 0.0F, 0.5F);
        renderDollAtOrigin(poses, buffers, light, overlay, yaw, PLACED_SCALE);
        poses.popPose();
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack poses,
                             MultiBufferSource buffers, int light, int overlay) {
        poses.pushPose();
        if (context == ItemDisplayContext.HEAD) {
            // CustomHeadLayer.translateToHead 已缩放 0.625 并将原点移至头心，y = +0.45 恰好贴合玩家头顶/帽子外层。
            float partialTick = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true);
            poses.translate(0.5F, 0.95F, 0.5F);
            renderDollAtOrigin(poses, buffers, light, overlay, continuousSpinYaw(partialTick), WORN_SCALE / 0.625F);
        } else {
            poses.translate(0.5F, 0.08F, 0.5F);
            renderDollAtOrigin(poses, buffers, light, overlay, 180.0F, PLACED_SCALE, stack.hasFoil());
        }
        poses.popPose();
    }
}
