package com.dianzhong.lunyi.compat.ae2;

import appeng.api.integrations.igtooltip.ClientRegistration;
import appeng.api.integrations.igtooltip.CommonRegistration;
import appeng.api.integrations.igtooltip.TooltipBuilder;
import appeng.api.integrations.igtooltip.TooltipContext;
import appeng.api.integrations.igtooltip.TooltipProvider;
import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.block.HolographicCoreBlock;
import com.dianzhong.lunyi.compat.ae2.Ae2Compat.HolographicCoreNetworkSnapshot;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;

/**
 * 通过 AE2 官方 {@link TooltipProvider} SPI 向 Jade / WTHIT / TheOneProbe 暴露
 * 全息矩阵核心的实时 ME 网络状态，玩家准星对准方块即可看到在线状态与节点信息。
 */
public final class HolographicCoreTooltipProvider implements TooltipProvider {
    private static final ResourceLocation DATA_ID =
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "holographic_core_network");
    private static final String KEY_STATUS = "ae2LunyiCoreStatus";
    private static final String KEY_NODES = "ae2LunyiCoreNodes";
    private static final String KEY_ENERGY = "ae2LunyiCoreEnergy";

    @Override
    public void registerCommon(CommonRegistration registration) {
        registration.addBlockEntityData(DATA_ID, HolographicCoreBlock.Core.class,
                HolographicCoreTooltipProvider::provideServerData);
    }

    @Override
    public void registerClient(ClientRegistration registration) {
        registration.addBlockEntityBody(
                HolographicCoreBlock.Core.class,
                HolographicCoreBlock.class,
                DATA_ID,
                HolographicCoreTooltipProvider::buildTooltip);
    }

    private static void provideServerData(Player player, HolographicCoreBlock.Core core, CompoundTag data) {
        HolographicCoreNetworkSnapshot snap = core.networkSnapshot();
        data.putByte(KEY_STATUS, (byte) snap.status());
        data.putInt(KEY_NODES, snap.gridNodeCount());
        data.putInt(KEY_ENERGY, snap.energyPercent());
        if (snap.status() == HolographicCoreNetworkSnapshot.STATUS_ONLINE
                && ScepterAeWirelessLinks.isBlockEntityScepterLinked(core)) {
            data.putBoolean(ScepterAeWirelessLinks.TAG_JADE_SCEPTER_LINKED, true);
        }
    }

    private static void buildTooltip(HolographicCoreBlock.Core core, TooltipContext context, TooltipBuilder tooltip) {
        CompoundTag data = context.serverData();
        if (!data.contains(KEY_STATUS)) {
            return;
        }
        int status = data.getByte(KEY_STATUS);
        Component stateLine = switch (status) {
            case HolographicCoreNetworkSnapshot.STATUS_ONLINE -> {
                var online = Component.translatable("gui.ae2_lunyi.holographic_core.status.online")
                        .withStyle(ChatFormatting.AQUA);
                yield data.getBoolean(ScepterAeWirelessLinks.TAG_JADE_SCEPTER_LINKED)
                        ? ScepterAeWirelessLinks.appendScepterLinkedBadge(online)
                        : online;
            }
            case HolographicCoreNetworkSnapshot.STATUS_BOOTING ->
                    Component.translatable("gui.ae2_lunyi.holographic_core.status.booting")
                            .withStyle(ChatFormatting.YELLOW);
            case HolographicCoreNetworkSnapshot.STATUS_NO_POWER ->
                    Component.translatable("gui.ae2_lunyi.holographic_core.status.no_power")
                            .withStyle(ChatFormatting.GOLD);
            case HolographicCoreNetworkSnapshot.STATUS_UNFORMED ->
                    Component.translatable("gui.ae2_lunyi.holographic_core.status.unformed")
                            .withStyle(ChatFormatting.RED);
            case HolographicCoreNetworkSnapshot.STATUS_AE2_UNAVAILABLE ->
                    Component.translatable("gui.ae2_lunyi.holographic_core.status.no_ae2")
                            .withStyle(ChatFormatting.GRAY);
            default -> Component.translatable("gui.ae2_lunyi.holographic_core.status.disconnected")
                    .withStyle(ChatFormatting.GRAY);
        };
        tooltip.addLine(stateLine);

        boolean linked = status == HolographicCoreNetworkSnapshot.STATUS_ONLINE
                || status == HolographicCoreNetworkSnapshot.STATUS_NO_POWER
                || status == HolographicCoreNetworkSnapshot.STATUS_BOOTING;
        if (linked) {
            int nodes = data.getInt(KEY_NODES);
            int energy = data.getInt(KEY_ENERGY);
            if (energy >= 0) {
                tooltip.addLine(Component.translatable(
                                "gui.ae2_lunyi.holographic_core.jade_detail", nodes, energy)
                        .withStyle(ChatFormatting.GRAY));
            } else {
                tooltip.addLine(Component.translatable(
                                "gui.ae2_lunyi.holographic_core.jade_nodes", nodes)
                        .withStyle(ChatFormatting.GRAY));
            }
        }
    }
}
