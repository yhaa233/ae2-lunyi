package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.item.GoldenScepterItem;
import com.dianzhong.lunyi.item.GoldenScepterItem.CreationAuthority;
import com.dianzhong.lunyi.item.SpacePocketStorage;
import com.dianzhong.lunyi.network.PlaceProjectionPayload;
import com.dianzhong.lunyi.network.RequestScepterPreviewPayload;
import com.dianzhong.lunyi.network.ScepterPreviewPayload;
import com.dianzhong.lunyi.network.SpacePreviewPayload;
import com.dianzhong.lunyi.registry.ModItems;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

@EventBusSubscriber(modid = ae2lunyi.MODID, value = Dist.CLIENT)
public final class ScepterProjectionRenderer {
    private static final long REQUEST_TIMEOUT_MS = 30000;
    private static final long INITIAL_ACK_TIMEOUT_MS = 1500;
    private static final long ROTATE_INTERVAL_MS = 450;
    private static final RenderType OCCLUDED_LINES = RenderType.create("scepter_occluded_projection",
            DefaultVertexFormat.POSITION_COLOR_NORMAL, VertexFormat.Mode.LINES, 1536,
            RenderType.CompositeState.builder()
                    .setShaderState(RenderStateShard.RENDERTYPE_LINES_SHADER)
                    .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                    .setDepthTestState(RenderStateShard.GREATER_DEPTH_TEST)
                    .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                    .setCullState(RenderStateShard.NO_CULL)
                    .createCompositeState(false));
    private static SpacePreviewLevel source;
    private static SpaceProjectionMesh mesh;
    private static BoundingBox bounds;
    private static Selection selection;
    private static Rotation rotation = Rotation.NONE;
    private static long repeatAt;
    private static long timeoutAt;
    private static long nextRequestAt;
    private static long retryAfter;
    private static int requestId;
    private static boolean pending;
    private static boolean unavailable;
    private static net.minecraft.world.level.ChunkPos requestedChunk;

    private record Selection(ClientLevel level, InteractionHand hand, CreationAuthority authority, String id) {}

    private ScepterProjectionRenderer() {}

    public static void accept(ScepterPreviewPayload page) {
        if (selection == null || !pending || requestId != page.requestId()) return;
        if (page.blocks().isEmpty()) {
            pending = false;
            unavailable = page.last();
            retryAfter = Util.getMillis() + (unavailable ? 2000 : 150);
            return;
        }
        if (selection.authority() != CreationAuthority.CREATION) return;
        if (source == null) source = new SpacePreviewLevel(selection.level());
        var changed = source.append(page);
        if (mesh == null) mesh = new SpaceProjectionMesh(source);
        else mesh.update(changed);
        bounds = source.bounds;
        timeoutAt = Util.getMillis() + REQUEST_TIMEOUT_MS;
        pending = !page.last();
    }

    public static void acceptSpace(SpacePreviewPayload slice) {
        if (selection == null || !pending || requestId != slice.requestId() || selection.authority() != CreationAuthority.SPACE) return;
        if (slice.start() == 0) source = new SpacePreviewLevel(selection.level(), slice);
        if (source == null || !source.append(slice)) return;
        timeoutAt = Util.getMillis() + REQUEST_TIMEOUT_MS;
        if (source.complete()) finish();
    }

    private static void finish() {
        pending = false;
        if (mesh != null) mesh.close();
        var view = source.rotated(rotation);
        bounds = view.bounds;
        mesh = new SpaceProjectionMesh(view);
    }

    public static void removeSnapshot(String id) {
        if (selection != null && selection.authority() == CreationAuthority.SPACE && selection.id().equals(id)) {
            if (mesh != null) mesh.close();
            mesh = null;
            source = null;
            pending = false;
            unavailable = true;
        }
    }

    public static void clear() {
        if (mesh != null) mesh.close();
        mesh = null;
        source = null;
        selection = null;
        pending = false;
        unavailable = false;
        requestedChunk = null;
        retryAfter = 0;
        rotation = Rotation.NONE;
        repeatAt = 0;
    }

    private static boolean syncSelection(Minecraft mc) {
        Selection current = getSelection(mc);
        if (current == null) {
            // 临时切换快捷栏离开世界权柄时保留同维度缓存网格与 requestId，切回即可瞬间恢复预览与召唤
            if (selection != null && (mc.level == null || mc.level != selection.level())) {
                clear();
            }
            repeatAt = 0;
            return false;
        }
        if (!Objects.equals(selection, current)) {
            clear();
            selection = current;
        }
        return true;
    }

    static boolean rotate(Minecraft mc) {
        if (!syncSelection(mc) || pending || mesh == null) return false;
        rotation = rotation.getRotated(Rotation.CLOCKWISE_90);
        finish();
        repeatAt = Util.getMillis() + ROTATE_INTERVAL_MS;
        return true;
    }

    static void tickRotate(Minecraft mc) {
        if (repeatAt == 0) return;
        if (mc.screen != null || !mc.isWindowActive() || !com.mojang.blaze3d.platform.InputConstants.isKeyDown(
                mc.getWindow().getWindow(), ClientSettings.scepterRotateKey)) {
            repeatAt = 0;
        } else if (Util.getMillis() >= repeatAt && !rotate(mc)) {
            repeatAt = 0;
        }
    }

    static void place(Minecraft mc, boolean offhand, BlockHitResult hit) {
        if (!syncSelection(mc)) {
            var held = offhand ? mc.player.getOffhandItem() : mc.player.getMainHandItem();
            boolean space = GoldenScepterItem.readCreationSettings(held).activeAuthority() == CreationAuthority.SPACE;
            mc.player.displayClientMessage(net.minecraft.network.chat.Component.translatable(space
                    ? "message.ae2_lunyi.scepter.space_not_selected" : "message.ae2_lunyi.scepter.creation_not_selected"), true);
            return;
        }
        if (offhand != (selection.hand() == InteractionHand.OFF_HAND)) return;
        if (mesh == null || pending) {
            mc.player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                    unavailable ? "message.ae2_lunyi.scepter.preview_unavailable"
                            : "message.ae2_lunyi.scepter.preview_pending"), true);
            requestPreview(hit.getBlockPos(), true);
            return;
        }
        PacketDistributor.sendToServer(new PlaceProjectionPayload(requestId, offhand,
                hit.getBlockPos(), hit.getDirection(), rotation));
    }

    private static void requestPreview(BlockPos target, boolean retry) {
        long now = Util.getMillis();
        if (retry) {
            if (now < nextRequestAt) return;
        } else {
            if ((pending && now < timeoutAt) || now < Math.max(nextRequestAt, retryAfter)) return;
        }
        var chunk = new net.minecraft.world.level.ChunkPos(target);
        if (unavailable && !retry && (selection.authority() == CreationAuthority.SPACE || chunk.equals(requestedChunk))) return;
        requestedChunk = chunk;
        nextRequestAt = now + 200;
        retryAfter = 0;
        if (mesh != null) mesh.close();
        mesh = null;
        source = null;
        pending = true;
        unavailable = false;
        timeoutAt = now + INITIAL_ACK_TIMEOUT_MS;
        PacketDistributor.sendToServer(new RequestScepterPreviewPayload(++requestId,
                selection.hand() == InteractionHand.OFF_HAND, selection.id(),
                selection.authority() == CreationAuthority.SPACE ? Optional.empty() : Optional.of(target)));
    }

    @SubscribeEvent
    static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null || mc.options.hideGui || !syncSelection(mc)) return;
        var hit = ClientSetup.GameBus.pickDestructionBlock(mc);
        if (hit == null) return;
        if (mesh == null || (pending && Util.getMillis() >= timeoutAt)) {
            requestPreview(hit.getBlockPos(), false);
            return;
        }
        BlockPos origin = SpacePocketStorage.releaseOrigin(hit.getBlockPos(), hit.getDirection());
        boolean invalid = mc.level.isOutsideBuildHeight(origin.getY())
                || mc.level.isOutsideBuildHeight(origin.getY() + bounds.maxY());
        boolean space = selection.authority() == CreationAuthority.SPACE;
        drawProjection(event, mesh, origin, bounds, invalid ? 1 : space ? 0.94f : 1,
                invalid ? 0.24f : space ? 0.62f : 0.88f, invalid ? 0.26f : space ? 1 : 0.43f, null);
    }

    static void drawProjection(RenderLevelStageEvent event, SpaceProjectionMesh mesh, BlockPos origin,
                               BoundingBox bounds, float red, float green, float blue, @Nullable BlockPos conflict) {
        var camera = event.getCamera().getPosition();
        var poses = event.getPoseStack();
        poses.pushPose();
        poses.translate(origin.getX() - camera.x, origin.getY() - camera.y, origin.getZ() - camera.z);
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        try {
            mesh.render(event, origin);
            renderBox(poses, buffers.getBuffer(OCCLUDED_LINES), bounds, red, green, blue, 0.24f);
            if (conflict != null) {
                var local = conflict.subtract(origin);
                var marker = BoundingBox.fromCorners(local, local);
                renderBox(poses, buffers.getBuffer(OCCLUDED_LINES), marker, 1, 0.05F, 0.05F, 1);
                renderBox(poses, buffers.getBuffer(RenderType.lines()), marker, 1, 0.05F, 0.05F, 1);
            }
            buffers.endBatch(OCCLUDED_LINES);
            renderBox(poses, buffers.getBuffer(RenderType.lines()), bounds, red, green, blue, 1);
            renderBox(poses, buffers.getBuffer(RenderType.lines()), BoundingBox.fromCorners(BlockPos.ZERO, BlockPos.ZERO),
                    1, 1, 1, 1);
            buffers.endBatch(RenderType.lines());
        } finally {
            poses.popPose();
        }
    }

    @Nullable
    private static Selection getSelection(Minecraft mc) {
        if (mc.player == null || mc.level == null || mc.player.isSpectator() || !ModItems.GOLDEN_SCEPTER.isBound()) return null;
        var item = ModItems.GOLDEN_SCEPTER.get();
        var hand = mc.player.getMainHandItem().is(item) ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
        var stack = mc.player.getItemInHand(hand);
        if (!stack.is(item) || GoldenScepterItem.readSettings(stack).isToolMode()) return null;

        var settings = GoldenScepterItem.readCreationSettings(stack);
        var authority = settings.activeAuthority();
        String id = switch (authority) {
            case SPACE -> GoldenScepterItem.readSpaceSettings(stack).selectedSnapshotId();
            case CREATION -> settings.structureId();
            default -> "";
        };
        return id.isEmpty() ? null : new Selection(mc.level, hand, authority, id);
    }

    private static void renderBox(PoseStack poses, VertexConsumer lines, BoundingBox box,
                                  float red, float green, float blue, float alpha) {
        LevelRenderer.renderLineBox(poses, lines,
                box.minX() - 0.01, box.minY() - 0.01, box.minZ() - 0.01,
                box.maxX() + 1.01, box.maxY() + 1.01, box.maxZ() + 1.01,
                red, green, blue, alpha);
    }
}
