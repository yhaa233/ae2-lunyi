package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.item.GoldenScepterItem;
import com.dianzhong.lunyi.item.SpacePocketStorage;
import com.dianzhong.lunyi.item.StructureNameLocalizer;
import com.dianzhong.lunyi.registry.ModItems;
import com.dianzhong.lunyi.ae2lunyi;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.core.particles.ParticleTypes;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.Util;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;

final class ScepterPreviewHandler {
    private static final Map<ServerPlayer, Long> NEXT_REQUEST = new WeakHashMap<>();

    private record Active(int request, ResourceKey<Level> dimension, InteractionHand hand, String id,
                          CreationBlueprint blueprint) {}
    private static final Map<ServerPlayer, Active> ACTIVE = new WeakHashMap<>();

    private ScepterPreviewHandler() {}

    static void handle(ServerPlayer player, RequestScepterPreviewPayload request) {
        if (player.isSpectator() || !ModItems.GOLDEN_SCEPTER.isBound()) {
            PacketDistributor.sendToPlayer(player, new ScepterPreviewPayload(request.requestId(), false, List.of()));
            return;
        }
        var hand = request.offhand() ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        var held = player.getItemInHand(hand);
        if (!held.is(ModItems.GOLDEN_SCEPTER.get()) || GoldenScepterItem.readSettings(held).isToolMode()) {
            // 快捷栏刚切换回世界权柄时，SetCarriedItem 包可能稍晚到达；回发非终止空包通知客户端快速重试，避免卡死 30 秒
            PacketDistributor.sendToPlayer(player, new ScepterPreviewPayload(request.requestId(), false, List.of()));
            return;
        }

        long now = Util.getMillis();
        if (now < NEXT_REQUEST.getOrDefault(player, 0L)) {
            // An empty non-final page asks the client to retry after the rate limit.
            PacketDistributor.sendToPlayer(player, new ScepterPreviewPayload(request.requestId(), false, List.of()));
            return;
        }
        NEXT_REQUEST.put(player, now + 200);

        ServerLevel level = player.serverLevel();
        var settings = GoldenScepterItem.readCreationSettings(held);
        var target = request.target().orElse(null);
        String id = request.selectionId();
        switch (settings.activeAuthority()) {
            case SPACE -> {
                if (target != null || !id.equals(GoldenScepterItem.readSpaceSettings(held).selectedSnapshotId())) {
                    PacketDistributor.sendToPlayer(player, new ScepterPreviewPayload(request.requestId(), false, List.of()));
                    return;
                }
                var slices = SpacePocketStorage.preview(level, id, request.requestId());
                if (slices.isEmpty()) {
                    PacketDistributor.sendToPlayer(player, new ScepterPreviewPayload(request.requestId(), true, List.of()));
                    return;
                }
                ACTIVE.put(player, new Active(request.requestId(), level.dimension(), hand, id, null));
                for (var slice : slices) PacketDistributor.sendToPlayer(player, slice);
            }
            case CREATION -> {
                if (target == null || !Level.isInSpawnableBounds(target) || !id.equals(settings.structureId())) {
                    PacketDistributor.sendToPlayer(player, new ScepterPreviewPayload(request.requestId(), false, List.of()));
                    return;
                }
                var previous = ACTIVE.get(player);
                CreationBlueprint plan = previous != null && previous.id.equals(id)
                        && previous.hand == hand && previous.dimension.equals(level.dimension()) ? previous.blueprint : null;
                try {
                    if (plan == null) plan = CreationBlueprint.generate(level, new ChunkPos(target), id);
                } catch (RuntimeException ex) {
                    ae2lunyi.LOGGER.warn("Could not generate projection for {}", id, ex);
                }
                if (plan == null) {
                    ACTIVE.remove(player);
                    PacketDistributor.sendToPlayer(player, new ScepterPreviewPayload(request.requestId(), true, List.of()));
                    return;
                }
                ACTIVE.put(player, new Active(request.requestId(), level.dimension(), hand, id, plan));
                long prepared = Util.getMillis();
                plan.send(request.requestId(), page -> PacketDistributor.sendToPlayer(player, page));
                long sent = Util.getMillis();
                if (sent - now >= 250) {
                    ae2lunyi.LOGGER.info("Slow projection {} ({} blocks): prepare {} ms, queue packets {} ms",
                            id, plan.blocks().size(), prepared - now, sent - prepared);
                }
            }
            default -> PacketDistributor.sendToPlayer(player, new ScepterPreviewPayload(request.requestId(), false, List.of()));
        }
    }

    static void place(ServerPlayer player, PlaceProjectionPayload request) {
        if (player.isSpectator() || !ModItems.GOLDEN_SCEPTER.isBound() || !Level.isInSpawnableBounds(request.clicked())) return;
        var hand = request.offhand() ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        var held = player.getItemInHand(hand);
        if (!held.is(ModItems.GOLDEN_SCEPTER.get()) || GoldenScepterItem.readSettings(held).isToolMode()) return;
        var settings = GoldenScepterItem.readCreationSettings(held);

        var active = ACTIVE.get(player);
        if (active == null || active.request != request.requestId()
                || !active.dimension.equals(player.level().dimension())
                || active.hand != hand) {
            // 若服务端已持有同维度同结构的蓝图（例如切栏位或重试引起的 requestId 偏移），仍直接允许放置并同步状态
            if (settings.activeAuthority() == GoldenScepterItem.CreationAuthority.CREATION
                    && active != null && active.blueprint != null
                    && active.dimension.equals(player.level().dimension())
                    && active.id.equals(settings.structureId())) {
                active = new Active(request.requestId(), active.dimension, hand, active.id, active.blueprint);
                ACTIVE.put(player, active);
            } else {
                if (settings.activeAuthority() == GoldenScepterItem.CreationAuthority.CREATION
                        && !settings.structureId().isEmpty()) {
                    player.displayClientMessage(Component.translatable("message.ae2_lunyi.scepter.preview_pending"), true);
                    handle(player, new RequestScepterPreviewPayload(request.requestId(), request.offhand(),
                            settings.structureId(), java.util.Optional.of(request.clicked())));
                }
                return;
            }
        }
        if (active.blueprint == null) {
            if (settings.activeAuthority() == GoldenScepterItem.CreationAuthority.SPACE
                    && active.id.equals(GoldenScepterItem.readSpaceSettings(held).selectedSnapshotId())
                    && SpacePocketStorage.releaseSelected(player, held, request.clicked(), request.face(), request.rotation())) {
                ACTIVE.remove(player);
            }
            return;
        }
        if (settings.activeAuthority() != GoldenScepterItem.CreationAuthority.CREATION
                || !active.id.equals(settings.structureId()) || player.getCooldowns().isOnCooldown(held.getItem())) return;
        var level = player.serverLevel();
        var pos = SpacePocketStorage.releaseOrigin(request.clicked(), request.face());
        var autoConnectTarget = GoldenScepterItem.getAutoConnectTarget(player, held);
        if (!active.blueprint.place(level, pos, request.rotation(), autoConnectTarget)) {
            int top = pos.getY() + active.blueprint.bounds().maxY();
            boolean height = level.isOutsideBuildHeight(pos) || level.isOutsideBuildHeight(top);
            player.displayClientMessage(height
                    ? Component.translatable("message.ae2_lunyi.scepter.creation_height",
                            pos.getY(), top, level.getMinBuildHeight(), level.getMaxBuildHeight() - 1)
                    : Component.translatable("message.ae2_lunyi.scepter.creation_failed",
                            StructureNameLocalizer.displayComponent(active.id)), true);
            return;
        }
        player.getCooldowns().addCooldown(held.getItem(), 20);
        level.playSound(null, pos, SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 1.0F, 1.1F);
        level.sendParticles(ParticleTypes.END_ROD, pos.getX() + 0.5D, pos.getY() + 1.5D, pos.getZ() + 0.5D,
                32, 1.2D, 1.0D, 1.2D, 0.06D);
        player.displayClientMessage(Component.translatable("message.ae2_lunyi.scepter.creation_summoned",
                        StructureNameLocalizer.displayComponent(active.id))
                .withStyle(net.minecraft.ChatFormatting.GOLD), true);
    }
}
