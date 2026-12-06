package com.dianzhong.lunyi.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.item.ItemDisplayContext;
import net.neoforged.neoforge.client.model.BakedModelWrapper;

/**
 * 包装曜日原始模型，启用自定义物品渲染器同时保留原版手持/GUI 变换。
 */
public final class YaoriBakedModel extends BakedModelWrapper<BakedModel> {
    public YaoriBakedModel(BakedModel originalModel) {
        super(originalModel);
    }

    @Override
    public boolean isCustomRenderer() {
        return true;
    }

    @Override
    public BakedModel applyTransform(ItemDisplayContext context, PoseStack poseStack, boolean applyLeftHandTransform) {
        this.originalModel.applyTransform(context, poseStack, applyLeftHandTransform);
        return this;
    }
}
