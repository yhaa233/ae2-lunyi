package com.dianzhong.lunyi.compat.curios;

import com.dianzhong.lunyi.client.Yhaa233DollRenderer;
import com.dianzhong.lunyi.registry.ModBlocks;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HeadedModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import top.theillusivec4.curios.api.SlotContext;
import top.theillusivec4.curios.api.client.CuriosRendererRegistry;
import top.theillusivec4.curios.api.client.ICurioRenderer;

/**
 * Curios 饰品栏玩偶渲染器：佩戴于任意兼容饰品槽时，在玩家头顶持续旋转显示。
 */
final class CuriosDollRenderer implements ICurioRenderer {
    static void register() {
        CuriosRendererRegistry.register(ModBlocks.YHAA233_DOLL_ITEM.get(), CuriosDollRenderer::new);
        CuriosRendererRegistry.register(ModBlocks.YHAA233_WHEELCHAIR_DOLL_ITEM.get(), CuriosDollRenderer::new);
    }

    @Override
    public <T extends LivingEntity, M extends EntityModel<T>> void render(
            ItemStack stack, SlotContext slotContext, PoseStack poseStack,
            RenderLayerParent<T, M> renderLayerParent, MultiBufferSource renderTypeBuffer,
            int light, float limbSwing, float limbSwingAmount, float partialTicks,
            float ageInTicks, float netHeadYaw, float headPitch) {
        if (!slotContext.visible()) {
            return;
        }
        poseStack.pushPose();
        M parentModel = renderLayerParent.getModel();
        if (parentModel instanceof HumanoidModel<?> humanoid) {
            humanoid.head.translateAndRotate(poseStack);
        } else if (parentModel instanceof HeadedModel headed) {
            headed.getHead().translateAndRotate(poseStack);
        }
        // 玩家头顶（含帽子外层）位于模型坐标 y = -8.5/16 = -0.53125
        poseStack.translate(0.0F, -0.53125F, 0.0F);
        // 由 HumanoidModel (+Y 向下) 转回世界 (+Y 向上)，与头盔/放置渲染保持一致旋转方向
        poseStack.scale(-1.0F, -1.0F, 1.0F);
        float yaw = Yhaa233DollRenderer.continuousSpinYaw(partialTicks);
        Yhaa233DollRenderer.renderDollAtOrigin(poseStack, renderTypeBuffer, light, OverlayTexture.NO_OVERLAY,
                yaw, Yhaa233DollRenderer.WORN_SCALE);
        poseStack.popPose();
    }
}
