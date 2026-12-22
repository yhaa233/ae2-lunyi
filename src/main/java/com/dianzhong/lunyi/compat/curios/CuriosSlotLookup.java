package com.dianzhong.lunyi.compat.curios;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import top.theillusivec4.curios.api.CuriosApi;

/**
 * 服务端/双端通用的 Curios 饰品栏查询实现（独立于客户端渲染类，避免专用服务器加载客户端类）。
 */
final class CuriosSlotLookup {
    private CuriosSlotLookup() {}

    static boolean hasEquipped(Player player, Item item) {
        return CuriosApi.getCuriosInventory(player)
                .map(handler -> handler.isEquipped(item))
                .orElse(false);
    }
}
