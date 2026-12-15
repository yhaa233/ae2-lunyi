package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.item.GoldenScepterItem;
import com.dianzhong.lunyi.item.MuchuPickaxe;
import com.dianzhong.lunyi.item.SupremeMining;
import com.dianzhong.lunyi.item.VeinMining;
import com.dianzhong.lunyi.registry.ModItems;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.List;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * 连锁挖掘客户端预览：按住连锁键（默认 {@code ~}）时高亮待连锁挖掘的方块并显示数量 HUD。
 */
@EventBusSubscriber(modid = ae2lunyi.MODID, value = Dist.CLIENT)
public final class VeinMineOverlay {
    private static BlockPos cachedOrigin = null;
    private static BlockState cachedState = null;
    private static int cachedMaxBlocks = -1;
    private static long cachedTickBucket = -1L;
    private static List<BlockPos> cachedTargets = List.of();

    private VeinMineOverlay() {}

    public static void clear() {
        cachedOrigin = null;
        cachedState = null;
        cachedMaxBlocks = -1;
        cachedTickBucket = -1L;
        cachedTargets = List.of();
    }

    private static boolean isPreviewActive(Minecraft mc) {
        if (mc.player == null || mc.level == null || mc.screen != null || !mc.isWindowActive()) {
            return false;
        }
        if (mc.player.isSpectator()) {
            return false;
        }
        if (!ClientSettings.isVeinMineKeyDown(mc.getWindow().getWindow())) {
            return false;
        }
        ItemStack main = mc.player.getMainHandItem();
        if (ModItems.GOLDEN_SCEPTER.isBound() && main.is(ModItems.GOLDEN_SCEPTER.get())
                && !GoldenScepterItem.readSettings(main).isToolMode()) {
            return false;
        }
        return true;
    }

    private static List<BlockPos> getPreviewTargets(Minecraft mc) {
        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) {
            return List.of();
        }
        BlockPos origin = hit.getBlockPos();
        BlockState state = mc.level.getBlockState(origin);
        if (state.isAir()) {
            return List.of();
        }
        boolean creative = mc.player.isCreative();
        ItemStack main = mc.player.getMainHandItem();
        boolean supreme = SupremeMining.isSupremeMiningTool(main);
        float hardness = state.getDestroySpeed(mc.level, origin);
        if (!creative && hardness < 0.0F && !(supreme && MuchuPickaxe.isSpecialUnbreakableDrop(state))) {
            return List.of();
        }
        boolean requireHarvest = !creative && !supreme && state.requiresCorrectToolForDrops();
        if (requireHarvest && !state.canHarvestBlock(mc.level, origin, mc.player)) {
            return List.of();
        }

        int maxBlocks = ClientSettings.clampVeinMineSize(ClientSettings.veinMineSize);
        long tickBucket = mc.level.getGameTime() / 2L;
        if (origin.equals(cachedOrigin)
                && state == cachedState
                && maxBlocks == cachedMaxBlocks
                && tickBucket == cachedTickBucket) {
            return cachedTargets;
        }

        cachedOrigin = origin.immutable();
        cachedState = state;
        cachedMaxBlocks = maxBlocks;
        cachedTickBucket = tickBucket;
        cachedTargets = VeinMining.collectPreview(mc.level, cachedOrigin, state, maxBlocks, pos -> {
            BlockState candidate = mc.level.getBlockState(pos);
            if (!creative && candidate.getDestroySpeed(mc.level, pos) < 0.0F
                    && !(supreme && MuchuPickaxe.isSpecialUnbreakableDrop(candidate))) {
                return false;
            }
            return !requireHarvest || candidate.canHarvestBlock(mc.level, pos, mc.player);
        });
        return cachedTargets;
    }

    @SubscribeEvent
    static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (!isPreviewActive(mc)) {
            return;
        }
        List<BlockPos> targets = getPreviewTargets(mc);
        if (targets.isEmpty()) {
            return;
        }

        PoseStack poseStack = event.getPoseStack();
        Camera camera = event.getCamera();
        Vec3 cam = camera.getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();

        poseStack.pushPose();
        poseStack.translate(-cam.x, -cam.y, -cam.z);
        VertexConsumer consumer = buffers.getBuffer(RenderType.lines());
        double eps = 0.004D;
        for (BlockPos pos : targets) {
            LevelRenderer.renderLineBox(
                    poseStack, consumer,
                    pos.getX() - eps, pos.getY() - eps, pos.getZ() - eps,
                    pos.getX() + 1.0D + eps, pos.getY() + 1.0D + eps, pos.getZ() + 1.0D + eps,
                    0.45F, 0.92F, 1.0F, 0.85F);
        }
        buffers.endBatch(RenderType.lines());
        poseStack.popPose();
    }

    @SubscribeEvent
    static void onRenderGui(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (!isPreviewActive(mc) || mc.options.hideGui) {
            return;
        }
        List<BlockPos> targets = getPreviewTargets(mc);
        int maxBlocks = ClientSettings.clampVeinMineSize(ClientSettings.veinMineSize);
        String keyLabel = ClientSettings.keyName(ClientSettings.veinMineKey);
        Component text = targets.isEmpty()
                ? Component.translatable("gui.ae2_lunyi.vein_mine.hud_ready", keyLabel, maxBlocks)
                : Component.translatable("gui.ae2_lunyi.vein_mine.hud_active", keyLabel, targets.size(), maxBlocks);

        GuiGraphics graphics = event.getGuiGraphics();
        int width = mc.font.width(text);
        int x = (graphics.guiWidth() - width) / 2;
        int y = graphics.guiHeight() / 2 + 14;
        graphics.fill(x - 5, y - 3, x + width + 5, y + mc.font.lineHeight + 2, 0xA010141C);
        graphics.drawString(mc.font, text, x, y, targets.isEmpty() ? 0xFFB8C7D9 : 0xFF7BE8FF, false);
    }
}
