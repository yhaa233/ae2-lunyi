package com.dianzhong.lunyi.mixin;

import appeng.api.integrations.igtooltip.TooltipBuilder;
import appeng.api.integrations.igtooltip.TooltipContext;
import appeng.integration.modules.igtooltip.GridNodeState;
import appeng.integration.modules.igtooltip.blocks.GridNodeStateDataProvider;
import com.dianzhong.lunyi.compat.ae2.ScepterAeWirelessLinks;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 在 Jade / WTHIT / TOP 展示 AE2 方块实体的“设备在线”状态时，若该设备正通过「世界权柄」
 * 远程无线连接，则在“设备在线”旁边追加“(由权柄连接)”标识。
 */
@Mixin(value = GridNodeStateDataProvider.class, remap = false)
public abstract class ScepterGridNodeStateBlockMixin {
    private static final String AE2_TAG_STATE = "gridNodeState";

    @Inject(
            method = "provideServerData(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/block/entity/BlockEntity;Lnet/minecraft/nbt/CompoundTag;)V",
            at = @At("RETURN")
    )
    private void ae2Lunyi$tagScepterLinkedBlock(Player player, BlockEntity object, CompoundTag serverData, CallbackInfo ci) {
        if (serverData.contains(AE2_TAG_STATE, Tag.TAG_BYTE)
                && serverData.getByte(AE2_TAG_STATE) == (byte) GridNodeState.ONLINE.ordinal()
                && ScepterAeWirelessLinks.isBlockEntityScepterLinked(object)) {
            serverData.putBoolean(ScepterAeWirelessLinks.TAG_JADE_SCEPTER_LINKED, true);
        }
    }

    @Inject(
            method = "buildTooltip(Lnet/minecraft/world/level/block/entity/BlockEntity;Lappeng/api/integrations/igtooltip/TooltipContext;Lappeng/api/integrations/igtooltip/TooltipBuilder;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void ae2Lunyi$appendScepterLinkedBadgeBlock(BlockEntity object, TooltipContext context,
                                                        TooltipBuilder tooltip, CallbackInfo ci) {
        CompoundTag serverData = context.serverData();
        if (!serverData.contains(AE2_TAG_STATE, Tag.TAG_BYTE)
                || !serverData.getBoolean(ScepterAeWirelessLinks.TAG_JADE_SCEPTER_LINKED)) {
            return;
        }
        int ordinal = serverData.getByte(AE2_TAG_STATE);
        GridNodeState[] values = GridNodeState.values();
        if (ordinal < 0 || ordinal >= values.length || values[ordinal] != GridNodeState.ONLINE) {
            return;
        }
        tooltip.addLine(ScepterAeWirelessLinks.appendScepterLinkedBadge(
                values[ordinal].textComponent().withStyle(ChatFormatting.GRAY)));
        ci.cancel();
    }
}
