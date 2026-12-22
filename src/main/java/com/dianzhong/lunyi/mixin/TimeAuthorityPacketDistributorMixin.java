package com.dianzhong.lunyi.mixin;

import com.dianzhong.lunyi.item.TimeAuthorityPacketCoalescer;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 仅在世界权柄执行额外加速 tick 期间接管区块/附近/实体广播包，将其合并为每 tick 至多 1 条，
 * 防止如 GeckoLib 动画触发包等高频广播打爆联机通道。非加速期间零开销直通。
 */
@Mixin(value = PacketDistributor.class, remap = false)
public final class TimeAuthorityPacketDistributorMixin {
    @Inject(method = "sendToPlayersTrackingChunk", at = @At("HEAD"), cancellable = true)
    private static void ae2lunyi$coalesceTrackingChunk(ServerLevel level, ChunkPos chunkPos,
                                                       CustomPacketPayload payload,
                                                       CustomPacketPayload[] payloads,
                                                       CallbackInfo ci) {
        if (TimeAuthorityPacketCoalescer.isInAcceleratedTick()) {
            TimeAuthorityPacketCoalescer.enqueueChunkPacket(level, chunkPos, payload, payloads);
            ci.cancel();
        }
    }

    @Inject(method = "sendToPlayersNear", at = @At("HEAD"), cancellable = true)
    private static void ae2lunyi$coalesceNear(ServerLevel level, @Nullable ServerPlayer excluded,
                                              double x, double y, double z, double radius,
                                              CustomPacketPayload payload,
                                              CustomPacketPayload[] payloads,
                                              CallbackInfo ci) {
        if (TimeAuthorityPacketCoalescer.isInAcceleratedTick()) {
            TimeAuthorityPacketCoalescer.enqueueNearPacket(level, excluded, x, y, z, radius, payload, payloads);
            ci.cancel();
        }
    }

    @Inject(method = "sendToPlayersTrackingEntity", at = @At("HEAD"), cancellable = true)
    private static void ae2lunyi$coalesceTrackingEntity(Entity entity,
                                                        CustomPacketPayload payload,
                                                        CustomPacketPayload[] payloads,
                                                        CallbackInfo ci) {
        if (TimeAuthorityPacketCoalescer.isInAcceleratedTick()) {
            TimeAuthorityPacketCoalescer.enqueueEntityPacket(entity, false, payload, payloads);
            ci.cancel();
        }
    }

    @Inject(method = "sendToPlayersTrackingEntityAndSelf", at = @At("HEAD"), cancellable = true)
    private static void ae2lunyi$coalesceTrackingEntityAndSelf(Entity entity,
                                                               CustomPacketPayload payload,
                                                               CustomPacketPayload[] payloads,
                                                               CallbackInfo ci) {
        if (TimeAuthorityPacketCoalescer.isInAcceleratedTick()) {
            TimeAuthorityPacketCoalescer.enqueueEntityPacket(entity, true, payload, payloads);
            ci.cancel();
        }
    }
}
