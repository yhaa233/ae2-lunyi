package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.ae2lunyi;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.resources.ResourceLocation;

/**
 * 作者玩偶（yhaa233）3D 坐姿 Q 版模型。
 * <p>
 * 贴图采用标准 64×64 Minecraft 纤细手臂（Slim / Alex）皮肤 UV（含帽子、外套、双袖、双裤外层），
 * 原点 {@code (0, 0, 0)} 位于坐姿底面正中（ModelPart 坐标系中 +Y 向下、-Z 朝前）。
 */
public final class Yhaa233DollModel {
    public static final ModelLayerLocation LAYER_LOCATION = new ModelLayerLocation(
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "yhaa233_doll"), "main");
    public static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath(
            ae2lunyi.MODID, "textures/entity/yhaa233_doll.png");

    private final ModelPart root;

    public Yhaa233DollModel(ModelPart root) {
        this.root = root;
        ModelPart head = root.getChild("head");
        head.xScale = 1.08F;
        head.yScale = 1.08F;
        head.zScale = 1.08F;

        ModelPart body = root.getChild("body");
        body.yScale = 0.72F;

        ModelPart rightArm = root.getChild("right_arm");
        rightArm.yScale = 0.72F;

        ModelPart leftArm = root.getChild("left_arm");
        leftArm.yScale = 0.72F;

        ModelPart rightLeg = root.getChild("right_leg");
        rightLeg.yScale = 0.72F;

        ModelPart leftLeg = root.getChild("left_leg");
        leftLeg.yScale = 0.72F;
    }

    public static LayerDefinition createBodyLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition root = mesh.getRoot();

        // 头部 + 帽子外层（枢轴在颈部 y = -10.6）
        root.addOrReplaceChild("head", CubeListBuilder.create()
                        .texOffs(0, 0).addBox(-4.0F, -8.0F, -4.0F, 8.0F, 8.0F, 8.0F)
                        .texOffs(32, 0).addBox(-4.0F, -8.0F, -4.0F, 8.0F, 8.0F, 8.0F, new CubeDeformation(0.5F)),
                PartPose.offset(0.0F, -10.6F, 0.0F));

        // 躯干 + 外套外层（缩放到 0.72 倍后底部落在 y = -1.96）
        root.addOrReplaceChild("body", CubeListBuilder.create()
                        .texOffs(16, 16).addBox(-4.0F, 0.0F, -2.0F, 8.0F, 12.0F, 4.0F)
                        .texOffs(16, 32).addBox(-4.0F, 0.0F, -2.0F, 8.0F, 12.0F, 4.0F, new CubeDeformation(0.25F)),
                PartPose.offset(0.0F, -10.6F, 0.0F));

        // 右臂 + 右袖外层（纤细 3px 手臂，略向前外展呈坐姿玩偶感）
        root.addOrReplaceChild("right_arm", CubeListBuilder.create()
                        .texOffs(40, 16).addBox(-2.0F, -2.0F, -2.0F, 3.0F, 12.0F, 4.0F)
                        .texOffs(40, 32).addBox(-2.0F, -2.0F, -2.0F, 3.0F, 12.0F, 4.0F, new CubeDeformation(0.25F)),
                PartPose.offsetAndRotation(-5.0F, -9.2F, 0.0F, -0.58F, 0.0F, 0.28F));

        // 左臂 + 左袖外层（纤细 3px 手臂）
        root.addOrReplaceChild("left_arm", CubeListBuilder.create()
                        .texOffs(32, 48).addBox(-1.0F, -2.0F, -2.0F, 3.0F, 12.0F, 4.0F)
                        .texOffs(48, 48).addBox(-1.0F, -2.0F, -2.0F, 3.0F, 12.0F, 4.0F, new CubeDeformation(0.25F)),
                PartPose.offsetAndRotation(5.0F, -9.2F, 0.0F, -0.58F, 0.0F, -0.28F));

        // 右腿 + 右裤腿外层（向前伸出坐姿，底面贴合 y = 0）
        root.addOrReplaceChild("right_leg", CubeListBuilder.create()
                        .texOffs(0, 16).addBox(-2.0F, 0.0F, -2.0F, 4.0F, 12.0F, 4.0F)
                        .texOffs(0, 32).addBox(-2.0F, 0.0F, -2.0F, 4.0F, 12.0F, 4.0F, new CubeDeformation(0.25F)),
                PartPose.offsetAndRotation(-1.9F, -2.25F, -0.5F, -1.48F, 0.22F, 0.0F));

        // 左腿 + 左裤腿外层
        root.addOrReplaceChild("left_leg", CubeListBuilder.create()
                        .texOffs(16, 48).addBox(-2.0F, 0.0F, -2.0F, 4.0F, 12.0F, 4.0F)
                        .texOffs(0, 48).addBox(-2.0F, 0.0F, -2.0F, 4.0F, 12.0F, 4.0F, new CubeDeformation(0.25F)),
                PartPose.offsetAndRotation(1.9F, -2.25F, -0.5F, -1.48F, -0.22F, 0.0F));

        return LayerDefinition.create(mesh, 64, 64);
    }

    public void render(PoseStack poses, VertexConsumer consumer, int light, int overlay) {
        this.root.render(poses, consumer, light, overlay);
    }
}
