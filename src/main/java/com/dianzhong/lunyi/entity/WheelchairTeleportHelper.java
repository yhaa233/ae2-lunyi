package com.dianzhong.lunyi.entity;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;

/**
 * 玩家骑在轮椅上被传送（{@code /tp}、跨维传送或模组传送接口）时，让轮椅同步跟随传送并重新让玩家坐回轮椅。
 */
public final class WheelchairTeleportHelper {
    private WheelchairTeleportHelper() {
    }

    public static final class PendingTeleport {
        public final WheelchairEntity wheelchair;
        public final double mountOffsetY;
        public final int ownerId;

        public PendingTeleport(WheelchairEntity wheelchair, double mountOffsetY, int ownerId) {
            this.wheelchair = wheelchair;
            this.mountOffsetY = mountOffsetY;
            this.ownerId = ownerId;
        }
    }

    /**
     * 计算轮椅的目标 Y 坐标：
     * <ul>
     *   <li>相对 Y 传送（如 {@code /tp @s ~10 ~ ~}）时，原版按玩家骑乘后的 Y 结算，减去骑乘高度差可避免轮椅每次上浮；</li>
     *   <li>绝对 Y 传送（如 {@code /tp @s 100 80 200} 或 {@code /tp @s 某玩家}）直接落在目标 Y，避免轮椅陷进地板。</li>
     * </ul>
     */
    public static double computeTargetY(double playerY, double mountOffsetY, boolean relativeY) {
        return relativeY ? playerY - mountOffsetY : playerY;
    }

    /**
     * 将轮椅传送到玩家当前所在维度和位置，并让玩家重新骑上轮椅、同步客户端载具坐标。
     */
    public static void followPlayer(ServerPlayer player, WheelchairEntity wheelchair,
                                    double mountOffsetY, boolean relativeY) {
        if (player == null || wheelchair == null
                || wheelchair.isRemoved() || player.isRemoved() || !player.isAlive()) {
            return;
        }

        ServerLevel targetLevel = player.serverLevel();
        double targetX = player.getX();
        double targetY = computeTargetY(player.getY(), mountOffsetY, relativeY);
        double targetZ = player.getZ();
        float targetYRot = player.getYRot();

        WheelchairEntity targetChair;
        if (wheelchair.level() == targetLevel) {
            wheelchair.moveTo(targetX, targetY, targetZ, targetYRot, 0.0F);
            wheelchair.setYHeadRot(targetYRot);
            wheelchair.setYBodyRot(targetYRot);
            wheelchair.setDeltaMovement(Vec3.ZERO);
            wheelchair.resetFallDistance();
            targetChair = wheelchair;
        } else {
            DimensionTransition transition = new DimensionTransition(
                    targetLevel,
                    new Vec3(targetX, targetY, targetZ),
                    Vec3.ZERO,
                    targetYRot,
                    0.0F,
                    DimensionTransition.DO_NOTHING
            );
            Entity moved = wheelchair.changeDimension(transition);
            if (!(moved instanceof WheelchairEntity newChair) || newChair.isRemoved()) {
                return;
            }
            newChair.setYHeadRot(targetYRot);
            newChair.setYBodyRot(targetYRot);
            newChair.setDeltaMovement(Vec3.ZERO);
            newChair.resetFallDistance();
            targetChair = newChair;
        }

        if (player.getVehicle() != targetChair) {
            if (!player.startRiding(targetChair, true)) {
                return;
            }
        } else {
            targetChair.positionRider(player);
            if (player.connection != null) {
                player.connection.teleport(player.getX(), player.getY(), player.getZ(),
                        player.getYRot(), player.getXRot());
            }
        }

        if (player.connection instanceof WheelchairVehicleSync sync) {
            sync.ae2lunyi$syncVehiclePosition(targetChair);
        }
    }
}
