package com.dianzhong.lunyi.entity;

import net.minecraft.world.entity.Entity;

/**
 * 由 {@code ServerGamePacketListenerImplMixin} 实现的同步接口，用于在轮椅跟随玩家传送后
 * 立刻刷新服务端的载具防作弊基准坐标并向客户端发送乘员与载具移动包。
 */
public interface WheelchairVehicleSync {
    void ae2lunyi$syncVehiclePosition(Entity vehicle);
}
