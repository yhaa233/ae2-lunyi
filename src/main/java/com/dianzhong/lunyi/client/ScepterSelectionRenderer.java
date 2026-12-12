package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.item.SelectionTarget;
import com.dianzhong.lunyi.network.SelectScepterTargetPayload;
import net.neoforged.neoforge.network.PacketDistributor;
import com.dianzhong.lunyi.item.GoldenScepterItem;
import com.dianzhong.lunyi.item.GoldenScepterItem.CreationAuthority;
import com.dianzhong.lunyi.network.ScepterTimeStatusPayload.BlockInfo;
import com.dianzhong.lunyi.network.ScepterTimeStatusPayload.EntityInfo;
import com.dianzhong.lunyi.network.ScepterTimeStatusPayload.RegionInfo;
import com.dianzhong.lunyi.registry.ModItems;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.List;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

/**
 * 「世界权柄 · 破坏 / 时间 / 空间权能」类投影（Litematica）3D 选区边框渲染器 + 时间加速 3D 浮字与实时 HUD：
 * <ul>
 *   <li>破坏权能：流光金选区 + 绑定容器翠绿框；</li>
 *   <li>时间权能：时序青金选区（最大 16×5×16）+ 正在加速的选区/机器/生物 3D 浮字（倍率与剩余时间）+ 屏幕 HUD 倒计时面板；</li>
 *   <li>空间权能：星界紫金选区（最大 64×256×64）；</li>
 *   <li>兼容 Tweakeroo 灵魂出鞘与 512 格远距准星，实时高亮当前摄像机指向的目标方块。</li>
 * </ul>
 */
@EventBusSubscriber(modid = ae2lunyi.MODID, value = Dist.CLIENT)
public final class ScepterSelectionRenderer {
    private ScepterSelectionRenderer() {}

    @SubscribeEvent
    static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return;
        }

        boolean hasActiveTime = !ScepterTimeStatusCache.regions().isEmpty()
                || !ScepterTimeStatusCache.blocks().isEmpty()
                || !ScepterTimeStatusCache.entities().isEmpty();
        ItemStack scepter = ModItems.GOLDEN_SCEPTER.isBound() ? findHeldRegionScepter(mc.player) : ItemStack.EMPTY;
        if (scepter.isEmpty() && !hasActiveTime) {
            return;
        }

        PoseStack poseStack = event.getPoseStack();
        Camera camera = event.getCamera();
        Vec3 cam = camera.getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();

        poseStack.pushPose();
        poseStack.translate(-cam.x, -cam.y, -cam.z);

        // 1. 手持权柄时的当前框选盒（破坏 / 时间 / 空间）
        if (!scepter.isEmpty()) {
            renderHeldSelection(mc, scepter, poseStack, buffers);
        }

        // 2. 正在运行的时间权能加速区域、机器与生物高亮及 3D 倍率/剩余时间浮字
        if (hasActiveTime) {
            renderActiveTimeAccelerations(mc, camera, cam, poseStack, buffers);
        }

        poseStack.popPose();
    }

    static boolean pickTarget(Minecraft mc, ItemStack stack, CreationAuthority auth, boolean offhand) {
        if (mc.level == null) return false;
        var points = SelectionTarget.points(stack, auth);
        var p1 = sameDimPos(points.first(), mc.level.dimension());
        var p2 = sameDimPos(points.second(), mc.level.dimension());
        if (p1 == null && p2 == null) return false;
        var camera = mc.gameRenderer.getMainCamera();
        var start = camera.getPosition();
        var look = camera.getLookVector();
        var end = start.add(look.x() * 512, look.y() * 512, look.z() * 512);
        var target = SelectionTarget.pick(p1, p2, start, end);
        if (target == null) return false;
        PacketDistributor.sendToServer(new SelectScepterTargetPayload(offhand, target.ordinal()));
        return true;
    }

    private static void renderHeldSelection(Minecraft mc, ItemStack scepter,
                                            PoseStack poseStack, MultiBufferSource.BufferSource buffers) {
        CreationAuthority auth = GoldenScepterItem.readCreationSettings(scepter).activeAuthority();
        ResourceKey<Level> currentDim = mc.level.dimension();

        BlockPos p1 = null;
        BlockPos p2 = null;
        BlockPos container = null;
        float fillR, fillG, fillB, lineR, lineG, lineB;

        switch (auth) {
            case DESTRUCTION -> {
                var ds = GoldenScepterItem.readDestructionSettings(scepter);
                p1 = sameDimPos(ds.pos1(), currentDim);
                p2 = sameDimPos(ds.pos2(), currentDim);
                container = sameDimPos(ds.boundContainer(), currentDim);
                fillR = 1.0f; fillG = 0.80f; fillB = 0.22f;
                lineR = 1.0f; lineG = 0.86f; lineB = 0.28f;
            }
            case TIME -> {
                var ts = GoldenScepterItem.readTimeSettings(scepter);
                p1 = sameDimPos(ts.pos1(), currentDim);
                p2 = sameDimPos(ts.pos2(), currentDim);
                fillR = 0.22f; fillG = 0.85f; fillB = 1.0f;
                lineR = 0.35f; lineG = 0.94f; lineB = 1.0f;
            }
            case SPACE -> {
                var ss = GoldenScepterItem.readSpaceSettings(scepter);
                p1 = sameDimPos(ss.pos1(), currentDim);
                p2 = sameDimPos(ss.pos2(), currentDim);
                fillR = 0.74f; fillG = 0.38f; fillB = 1.0f;
                lineR = 0.86f; lineG = 0.56f; lineB = 1.0f;
            }
            default -> {
                return;
            }
        }

        BlockPos farAim = null;
        boolean freeCamActive = mc.getCameraEntity() != null && mc.getCameraEntity() != mc.player;
        if (freeCamActive || mc.hitResult == null || mc.hitResult.getType() != net.minecraft.world.phys.HitResult.Type.BLOCK) {
            var picked = ClientSetup.GameBus.pickDestructionBlock(mc);
            if (picked != null) {
                farAim = picked.getBlockPos();
            }
        }

        if (p1 == null && p2 == null && container == null && farAim == null) {
            return;
        }

        if (p1 != null && p2 != null) {
            double minX = Math.min(p1.getX(), p2.getX()) - 0.004;
            double minY = Math.min(p1.getY(), p2.getY()) - 0.004;
            double minZ = Math.min(p1.getZ(), p2.getZ()) - 0.004;
            double maxX = Math.max(p1.getX(), p2.getX()) + 1.004;
            double maxY = Math.max(p1.getY(), p2.getY()) + 1.004;
            double maxZ = Math.max(p1.getZ(), p2.getZ()) + 1.004;

            VertexConsumer fillConsumer = buffers.getBuffer(RenderType.debugFilledBox());
            LevelRenderer.addChainedFilledBoxVertices(
                    poseStack, fillConsumer, minX, minY, minZ, maxX, maxY, maxZ,
                    fillR, fillG, fillB, 0.14f);
            buffers.endBatch(RenderType.debugFilledBox());
        }

        VertexConsumer lineConsumer = buffers.getBuffer(RenderType.lines());
        if (p1 != null && p2 != null) {
            double minX = Math.min(p1.getX(), p2.getX()) - 0.006;
            double minY = Math.min(p1.getY(), p2.getY()) - 0.006;
            double minZ = Math.min(p1.getZ(), p2.getZ()) - 0.006;
            double maxX = Math.max(p1.getX(), p2.getX()) + 1.006;
            double maxY = Math.max(p1.getY(), p2.getY()) + 1.006;
            double maxZ = Math.max(p1.getZ(), p2.getZ()) + 1.006;
            LevelRenderer.renderLineBox(poseStack, lineConsumer,
                    minX, minY, minZ, maxX, maxY, maxZ,
                    lineR, lineG, lineB, 0.95f);
        }
        if (p1 != null) {
            LevelRenderer.renderLineBox(poseStack, lineConsumer,
                    p1.getX() - 0.012, p1.getY() - 0.012, p1.getZ() - 0.012,
                    p1.getX() + 1.012, p1.getY() + 1.012, p1.getZ() + 1.012,
                    0.32f, 0.95f, 1.0f, 1.0f);
        }
        if (p2 != null) {
            LevelRenderer.renderLineBox(poseStack, lineConsumer,
                    p2.getX() - 0.012, p2.getY() - 0.012, p2.getZ() - 0.012,
                    p2.getX() + 1.012, p2.getY() + 1.012, p2.getZ() + 1.012,
                    1.0f, 0.56f, 0.16f, 1.0f);
        }
        if (auth != CreationAuthority.DESTRUCTION && (p1 != null || p2 != null)) {
            var target = SelectionTarget.read(scepter, auth, p1 != null, p2 != null);
            var active = switch (target) {
                case FIRST -> new net.minecraft.world.phys.AABB(p1);
                case SECOND -> new net.minecraft.world.phys.AABB(p2);
                case BOX -> new net.minecraft.world.phys.AABB(p1).minmax(new net.minecraft.world.phys.AABB(p2));
            };
            LevelRenderer.renderLineBox(poseStack, lineConsumer, active.inflate(0.047), 1f, 1f, 0.65f, 1f);
        }
        if (container != null) {
            LevelRenderer.renderLineBox(poseStack, lineConsumer,
                    container.getX() - 0.016, container.getY() - 0.016, container.getZ() - 0.016,
                    container.getX() + 1.016, container.getY() + 1.016, container.getZ() + 1.016,
                    0.28f, 1.0f, 0.55f, 0.95f);
        }
        if (farAim != null) {
            LevelRenderer.renderLineBox(poseStack, lineConsumer,
                    farAim.getX() - 0.008, farAim.getY() - 0.008, farAim.getZ() - 0.008,
                    farAim.getX() + 1.008, farAim.getY() + 1.008, farAim.getZ() + 1.008,
                    1.0f, 0.96f, 0.72f, 0.90f);
        }
        buffers.endBatch(RenderType.lines());
    }

    private static void renderActiveTimeAccelerations(Minecraft mc, Camera camera, Vec3 cam,
                                                      PoseStack poseStack, MultiBufferSource.BufferSource buffers) {
        List<RegionInfo> regions = ScepterTimeStatusCache.regions();
        List<BlockInfo> blocks = ScepterTimeStatusCache.blocks();
        List<EntityInfo> entities = ScepterTimeStatusCache.entities();

        // 线框批次
        if (!regions.isEmpty() || !blocks.isEmpty()) {
            float pulse = 0.72f + 0.28f * (float) Math.sin(System.currentTimeMillis() * 0.006);
            VertexConsumer lines = buffers.getBuffer(RenderType.lines());
            for (RegionInfo r : regions) {
                LevelRenderer.renderLineBox(poseStack, lines,
                        r.min().getX() - 0.015, r.min().getY() - 0.015, r.min().getZ() - 0.015,
                        r.max().getX() + 1.015, r.max().getY() + 1.015, r.max().getZ() + 1.015,
                        0.28f, 0.96f, 1.0f, pulse);
            }
            for (BlockInfo b : blocks) {
                BlockPos p = b.pos();
                LevelRenderer.renderLineBox(poseStack, lines,
                        p.getX() - 0.015, p.getY() - 0.015, p.getZ() - 0.015,
                        p.getX() + 1.015, p.getY() + 1.015, p.getZ() + 1.015,
                        1.0f, 0.88f, 0.30f, pulse);
            }
            buffers.endBatch(RenderType.lines());
        }

        // 3D 悬浮倍率与剩余时间标签（64 格以内显示）
        Font font = mc.font;
        for (RegionInfo r : regions) {
            double cx = (r.min().getX() + r.max().getX() + 1.0) * 0.5;
            double cy = r.max().getY() + 1.55;
            double cz = (r.min().getZ() + r.max().getZ() + 1.0) * 0.5;
            if (cam.distanceToSqr(cx, cy, cz) <= 64.0 * 64.0) {
                String text = "⚡ " + r.rate() + "× · " + ScepterTimeStatusCache.formatRemaining(r.remainingTicks());
                renderFloatingBadge(poseStack, buffers, font, camera, cx, cy, cz, text, 0xFF7BE8FF);
            }
        }
        for (BlockInfo b : blocks) {
            double cx = b.pos().getX() + 0.5;
            double cy = b.pos().getY() + 1.35;
            double cz = b.pos().getZ() + 0.5;
            if (cam.distanceToSqr(cx, cy, cz) <= 48.0 * 48.0) {
                String text = "⚡ " + b.rate() + "× · " + ScepterTimeStatusCache.formatRemaining(b.remainingTicks());
                renderFloatingBadge(poseStack, buffers, font, camera, cx, cy, cz, text, 0xFFFFE585);
            }
        }
        for (EntityInfo e : entities) {
            Entity ent = mc.level.getEntity(e.entityId());
            if (ent == null || !ent.isAlive()) continue;
            double cx = ent.getX();
            double cy = ent.getY() + ent.getBbHeight() + 0.65;
            double cz = ent.getZ();
            if (cam.distanceToSqr(cx, cy, cz) <= 48.0 * 48.0) {
                String text = "⚡ " + e.rate() + "× · " + ScepterTimeStatusCache.formatRemaining(e.remainingTicks());
                renderFloatingBadge(poseStack, buffers, font, camera, cx, cy, cz, text, 0xFFFFE585);
            }
        }
        buffers.endBatch();
    }

    private static void renderFloatingBadge(PoseStack poseStack, MultiBufferSource.BufferSource buffers,
                                            Font font, Camera camera,
                                            double x, double y, double z, String text, int textColor) {
        poseStack.pushPose();
        poseStack.translate(x, y, z);
        poseStack.mulPose(camera.rotation());
        poseStack.scale(0.028f, -0.028f, 0.028f);
        Matrix4f matrix = poseStack.last().pose();
        float halfW = -font.width(text) * 0.5f;
        font.drawInBatch(text, halfW, 0, textColor, false, matrix, buffers,
                Font.DisplayMode.SEE_THROUGH, 0xA8160F05, LightTexture.FULL_BRIGHT);
        poseStack.popPose();
    }

    private static BlockPos sameDimPos(GlobalPos gp, ResourceKey<Level> currentDim) {
        return (gp != null && gp.dimension().equals(currentDim)) ? gp.pos() : null;
    }

    private static ItemStack findHeldRegionScepter(net.minecraft.world.entity.player.Player player) {
        var item = ModItems.GOLDEN_SCEPTER.get();
        ItemStack main = player.getMainHandItem();
        if (isRegionAuthorityActive(main, item)) return main;
        ItemStack off = player.getOffhandItem();
        if (isRegionAuthorityActive(off, item)) return off;
        return ItemStack.EMPTY;
    }

    private static boolean isRegionAuthorityActive(ItemStack stack, net.minecraft.world.item.Item item) {
        if (!stack.is(item)) return false;
        GoldenScepterItem.Settings s = GoldenScepterItem.readSettings(stack);
        if (s.isToolMode()) return false;
        CreationAuthority auth = GoldenScepterItem.readCreationSettings(stack).activeAuthority();
        return auth == CreationAuthority.DESTRUCTION
                || auth == CreationAuthority.TIME
                || auth == CreationAuthority.SPACE;
    }
}
