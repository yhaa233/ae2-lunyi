package com.dianzhong.lunyi.mixin;

import com.dianzhong.lunyi.item.TimeAuthorityPacketCoalescer;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 仅在世界权柄执行额外加速 tick 期间对同位置同类型粒子与音效进行单 tick 去重限频。
 */
@Mixin(ServerLevel.class)
public abstract class TimeAuthorityLevelVisualMixin {
    @Inject(
            method = "sendParticles(Lnet/minecraft/core/particles/ParticleOptions;DDDIDDDD)I",
            at = @At("HEAD"),
            cancellable = true
    )
    private <T extends ParticleOptions> void ae2lunyi$throttleParticles(T type, double x, double y, double z,
                                                                        int count, double dx, double dy, double dz,
                                                                        double speed,
                                                                        CallbackInfoReturnable<Integer> cir) {
        if (TimeAuthorityPacketCoalescer.isInAcceleratedTick()
                && !TimeAuthorityPacketCoalescer.shouldAllowParticle((ServerLevel) (Object) this, type, x, y, z)) {
            cir.setReturnValue(0);
        }
    }

    @Inject(
            method = "playSeededSound(Lnet/minecraft/world/entity/player/Player;DDDLnet/minecraft/core/Holder;Lnet/minecraft/sounds/SoundSource;FFJ)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void ae2lunyi$throttlePosSound(@Nullable Player player, double x, double y, double z,
                                           Holder<SoundEvent> sound, SoundSource source,
                                           float volume, float pitch, long seed, CallbackInfo ci) {
        if (TimeAuthorityPacketCoalescer.isInAcceleratedTick()
                && !TimeAuthorityPacketCoalescer.shouldAllowSound((ServerLevel) (Object) this, x, y, z, sound)) {
            ci.cancel();
        }
    }

    @Inject(
            method = "playSeededSound(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/Holder;Lnet/minecraft/sounds/SoundSource;FFJ)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void ae2lunyi$throttleEntitySound(@Nullable Player player, Entity entity,
                                              Holder<SoundEvent> sound, SoundSource source,
                                              float volume, float pitch, long seed, CallbackInfo ci) {
        if (TimeAuthorityPacketCoalescer.isInAcceleratedTick() && entity != null
                && !TimeAuthorityPacketCoalescer.shouldAllowSound(
                        (ServerLevel) (Object) this, entity.getX(), entity.getY(), entity.getZ(), sound)) {
            ci.cancel();
        }
    }
}
