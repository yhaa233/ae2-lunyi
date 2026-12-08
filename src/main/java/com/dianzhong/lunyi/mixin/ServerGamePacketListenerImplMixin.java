package com.dianzhong.lunyi.mixin;

import com.dianzhong.lunyi.entity.WheelchairVehicleSync;

import net.minecraft.network.protocol.game.ClientboundMoveVehiclePacket;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/**
 * 轮椅跟随玩家传送后，同步服务端的载具防作弊基准坐标并立刻向客户端发送载具定位包：
 * <ul>
 *   <li>客户端对本地控制的载具（{@code isControlledByLocalInstance() == true}）会忽略普通的
 *       {@code ClientboundTeleportEntityPacket}，必须通过 {@code ClientboundMoveVehiclePacket} 移动；</li>
 *   <li>若不刷新 {@code vehicleFirstGood/LastGood}，客户端回传新坐标的 {@code ServerboundMoveVehiclePacket}
 *       可能触发服务端“载具移动过快”而被拉回原点。</li>
 * </ul>
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplMixin implements WheelchairVehicleSync {
    @Shadow
    private Entity lastVehicle;
    @Shadow
    private double vehicleFirstGoodX;
    @Shadow
    private double vehicleFirstGoodY;
    @Shadow
    private double vehicleFirstGoodZ;
    @Shadow
    private double vehicleLastGoodX;
    @Shadow
    private double vehicleLastGoodY;
    @Shadow
    private double vehicleLastGoodZ;

    @Override
    public void ae2lunyi$syncVehiclePosition(Entity vehicle) {
        this.lastVehicle = vehicle;
        this.vehicleFirstGoodX = vehicle.getX();
        this.vehicleFirstGoodY = vehicle.getY();
        this.vehicleFirstGoodZ = vehicle.getZ();
        this.vehicleLastGoodX = vehicle.getX();
        this.vehicleLastGoodY = vehicle.getY();
        this.vehicleLastGoodZ = vehicle.getZ();
        ServerGamePacketListenerImpl self = (ServerGamePacketListenerImpl) (Object) this;
        self.send(new ClientboundSetPassengersPacket(vehicle));
        self.send(new ClientboundMoveVehiclePacket(vehicle));
    }
}
