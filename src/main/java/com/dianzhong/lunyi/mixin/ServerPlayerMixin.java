package com.dianzhong.lunyi.mixin;

import com.dianzhong.lunyi.entity.WheelchairEntity;
import com.dianzhong.lunyi.entity.WheelchairTeleportHelper;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.level.portal.DimensionTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;

/**
 * 原版 {@code ServerPlayer#teleportTo} 在传送前会先调用 {@code stopRiding()}，导致玩家使用 {@code /tp}
 * 或跨维传送指令后轮椅被留在原地。这里在传送前记住当前乘坐的轮椅，传送完成后把轮椅带到目标位置并重新骑上。
 */
@Mixin(ServerPlayer.class)
public abstract class ServerPlayerMixin {
    @Unique
    private static final int AE2LUNYI_OWNER_7ARG = 1;
    @Unique
    private static final int AE2LUNYI_OWNER_6ARG = 2;
    @Unique
    private static final int AE2LUNYI_OWNER_3ARG = 3;
    @Unique
    private static final int AE2LUNYI_OWNER_CHANGE_DIM = 4;

    @Unique
    private WheelchairTeleportHelper.PendingTeleport ae2lunyi$pendingTeleport;
    @Unique
    private boolean ae2lunyi$syncingWheelchair;

    @Unique
    private void ae2lunyi$captureWheelchair(int ownerId) {
        if (this.ae2lunyi$syncingWheelchair) {
            return;
        }
        ServerPlayer self = (ServerPlayer) (Object) this;
        if (self.getVehicle() instanceof WheelchairEntity chair && !chair.isRemoved()) {
            if (this.ae2lunyi$pendingTeleport == null || this.ae2lunyi$pendingTeleport.ownerId == ownerId) {
                this.ae2lunyi$pendingTeleport = new WheelchairTeleportHelper.PendingTeleport(
                        chair, self.getY() - chair.getY(), ownerId);
            }
        }
    }

    @Unique
    private void ae2lunyi$completeWheelchairFollow(int ownerId, boolean succeeded, boolean relativeY) {
        WheelchairTeleportHelper.PendingTeleport pending = this.ae2lunyi$pendingTeleport;
        if (pending == null || pending.ownerId != ownerId) {
            return;
        }
        this.ae2lunyi$pendingTeleport = null;
        if (!succeeded) {
            return;
        }
        ServerPlayer self = (ServerPlayer) (Object) this;
        this.ae2lunyi$syncingWheelchair = true;
        try {
            WheelchairTeleportHelper.followPlayer(self, pending.wheelchair, pending.mountOffsetY, relativeY);
        } finally {
            this.ae2lunyi$syncingWheelchair = false;
        }
    }

    @Inject(
            method = "teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDLjava/util/Set;FF)Z",
            at = @At("HEAD")
    )
    private void ae2lunyi$beforeTeleport7(ServerLevel level, double x, double y, double z,
                                          Set<RelativeMovement> relativeMovements, float yRot, float xRot,
                                          CallbackInfoReturnable<Boolean> cir) {
        this.ae2lunyi$captureWheelchair(AE2LUNYI_OWNER_7ARG);
    }

    @Inject(
            method = "teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDLjava/util/Set;FF)Z",
            at = @At("RETURN")
    )
    private void ae2lunyi$afterTeleport7(ServerLevel level, double x, double y, double z,
                                         Set<RelativeMovement> relativeMovements, float yRot, float xRot,
                                         CallbackInfoReturnable<Boolean> cir) {
        boolean relativeY = relativeMovements != null && relativeMovements.contains(RelativeMovement.Y);
        this.ae2lunyi$completeWheelchairFollow(AE2LUNYI_OWNER_7ARG, Boolean.TRUE.equals(cir.getReturnValue()), relativeY);
    }

    @Inject(
            method = "teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDFF)V",
            at = @At("HEAD")
    )
    private void ae2lunyi$beforeTeleport6(ServerLevel level, double x, double y, double z,
                                          float yRot, float xRot, CallbackInfo ci) {
        this.ae2lunyi$captureWheelchair(AE2LUNYI_OWNER_6ARG);
    }

    @Inject(
            method = "teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDFF)V",
            at = @At("RETURN")
    )
    private void ae2lunyi$afterTeleport6(ServerLevel level, double x, double y, double z,
                                         float yRot, float xRot, CallbackInfo ci) {
        this.ae2lunyi$completeWheelchairFollow(AE2LUNYI_OWNER_6ARG, true, false);
    }

    @Inject(
            method = "teleportTo(DDD)V",
            at = @At("HEAD")
    )
    private void ae2lunyi$beforeTeleport3(double x, double y, double z, CallbackInfo ci) {
        this.ae2lunyi$captureWheelchair(AE2LUNYI_OWNER_3ARG);
    }

    @Inject(
            method = "teleportTo(DDD)V",
            at = @At("RETURN")
    )
    private void ae2lunyi$afterTeleport3(double x, double y, double z, CallbackInfo ci) {
        this.ae2lunyi$completeWheelchairFollow(AE2LUNYI_OWNER_3ARG, true, false);
    }

    @Inject(
            method = "changeDimension(Lnet/minecraft/world/level/portal/DimensionTransition;)Lnet/minecraft/world/entity/Entity;",
            at = @At("HEAD")
    )
    private void ae2lunyi$beforeChangeDimension(DimensionTransition transition, CallbackInfoReturnable<Entity> cir) {
        this.ae2lunyi$captureWheelchair(AE2LUNYI_OWNER_CHANGE_DIM);
    }

    @Inject(
            method = "changeDimension(Lnet/minecraft/world/level/portal/DimensionTransition;)Lnet/minecraft/world/entity/Entity;",
            at = @At("RETURN")
    )
    private void ae2lunyi$afterChangeDimension(DimensionTransition transition, CallbackInfoReturnable<Entity> cir) {
        ServerPlayer self = (ServerPlayer) (Object) this;
        this.ae2lunyi$completeWheelchairFollow(AE2LUNYI_OWNER_CHANGE_DIM, cir.getReturnValue() == self, false);
    }
}
