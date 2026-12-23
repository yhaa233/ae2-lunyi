package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.block.ArmillaryKeystoneBlock;
import com.dianzhong.lunyi.block.AstralProjectorBlock;
import com.dianzhong.lunyi.item.BuilderPlan;
import com.dianzhong.lunyi.item.MultiblockBuilderItem;
import com.dianzhong.lunyi.network.ScepterPreviewPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

@EventBusSubscriber(modid = ae2lunyi.MODID, value = Dist.CLIENT)
public final class BuilderProjection {
    private static BuilderPlan plan;
    private static ClientLevel level;
    private static SpaceProjectionMesh mesh;
    private static BoundingBox bounds;
    private static BlockPos lastOrigin;
    private static long checkedAt;
    private static BuilderPlan.Conflict conflict;

    private BuilderProjection() {}

    static void clear() {
        if (mesh != null) mesh.close();
        mesh = null;
        level = null;
        plan = null;
        lastOrigin = null;
        conflict = null;
    }

    @SubscribeEvent
    static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || mc.level == null || player.isSpectator()) {
            if (mesh != null) clear();
            return;
        }
        var held = player.getMainHandItem().getItem();
        if (!(held instanceof MultiblockBuilderItem)) held = player.getOffhandItem().getItem();
        if (!(held instanceof MultiblockBuilderItem builder)) {
            if (mesh != null) clear();
            return;
        }
        if (mc.screen != null || mc.options.hideGui || player.getCooldowns().isOnCooldown(builder)) return;
        var hit = MultiblockBuilderItem.pick(player);
        if (hit == null) return;
        var origin = MultiblockBuilderItem.entrance(player, hit.getBlockPos(), hit.getDirection());
        if (origin == null) return;

        var current = builder.plan(player.getDirection());
        if (current == null) return;
        if (current != plan || mc.level != level) {
            clear();
            level = mc.level;
            plan = current;
            var view = new SpacePreviewLevel(level);
            view.append(new ScepterPreviewPayload(0, true, plan.blocks()));
            bounds = view.bounds;
            if (builder.kind() == MultiblockBuilderItem.Kind.GLOBE) {
                var center = BlockPos.ZERO.relative(player.getDirection(), 17);
                bounds.encapsulate(center.offset(-18, 0, -18));
                bounds.encapsulate(center.offset(18, 45, 18));
            }
            mesh = new SpaceProjectionMesh(view);
        }
        long now = level.getGameTime();
        if (lastOrigin == null || (now != checkedAt && !origin.equals(lastOrigin)) || now - checkedAt >= 5) {
            conflict = (builder.kind() == MultiblockBuilderItem.Kind.GLOBE ? plan.forSite(level, player, origin) : plan)
                    .check(level, player, origin);
            checkedAt = now;
            lastOrigin = origin;
        }
        boolean valid = conflict == null;
        ScepterProjectionRenderer.drawProjection(event, mesh, origin, bounds,
                valid ? 0.15F : 1F, valid ? 1F : 0.16F, valid ? 0.94F : 0.12F, valid ? null : conflict.pos());
        if (builder.kind() == MultiblockBuilderItem.Kind.ARMILLARY) {
            var anchor = origin.relative(player.getDirection(), ArmillaryKeystoneBlock.FRONT_OFFSET)
                    .above(ArmillaryKeystoneBlock.KEYSTONE_Y);
            var state = level.getBlockState(anchor);
            if (state.getBlock() instanceof ArmillaryKeystoneBlock && state.getValue(ArmillaryKeystoneBlock.ACTIVE)) return;
            var camera = event.getCamera().getPosition();
            var poses = event.getPoseStack();
            var buffers = mc.renderBuffers().bufferSource();
            poses.pushPose();
            try {
                poses.translate(anchor.getX() + 0.5 - camera.x,
                        anchor.getY() - ArmillaryKeystoneBlock.KEYSTONE_Y - camera.y,
                        anchor.getZ() + 0.5 - camera.z);
                float yawRad = (float) Math.toRadians(180.0 - player.getDirection().toYRot());
                ArmillaryRenderer.drawPreview(poses, buffers, now,
                        event.getPartialTick().getGameTimeDeltaPartialTick(true), yawRad);
                buffers.endLastBatch();
            } finally {
                poses.popPose();
            }
            return;
        }
        if (builder.kind() != MultiblockBuilderItem.Kind.GLOBE) return;
        var anchor = origin.relative(player.getDirection(), 17).above(9);
        var state = level.getBlockState(anchor);
        if (state.getBlock() instanceof AstralProjectorBlock && state.getValue(AstralProjectorBlock.ACTIVE)) return;
        var camera = event.getCamera().getPosition();
        if (!AstralGlobeRenderer.ready()) return;
        if (YaoriShaders.isIrisShaderActive()) {
            var poses = event.getPoseStack();
            var buffers = mc.renderBuffers().bufferSource();
            poses.pushPose();
            try {
                poses.translate(anchor.getX()+.5-camera.x, anchor.getY()-9-camera.y, anchor.getZ()+.5-camera.z);
                poses.mulPose(com.mojang.math.Axis.YP.rotationDegrees(180 - player.getDirection().toYRot()));
                AstralPackRenderer.draw(poses, buffers, now, event.getPartialTick().getGameTimeDeltaPartialTick(true),
                        net.minecraft.client.renderer.LightTexture.FULL_BRIGHT, true);
                buffers.endLastBatch();
            } finally {
                poses.popPose();
            }
            return;
        }
        var transform = new org.joml.Matrix4f(event.getModelViewMatrix()).mul(event.getPoseStack().last().pose())
                .translate((float)(anchor.getX() - camera.x), (float)(anchor.getY() - camera.y),
                        (float)(anchor.getZ() - camera.z));
        AstralGlobeRenderer.draw(transform, player.getDirection(), now,
                event.getPartialTick().getGameTimeDeltaPartialTick(true), true);
    }
}
