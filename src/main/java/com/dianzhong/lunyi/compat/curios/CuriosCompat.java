package com.dianzhong.lunyi.compat.curios;

import com.dianzhong.lunyi.ae2lunyi;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.neoforged.fml.ModList;

/**
 * Curios 可选兼容层入口：此类不直接引用任何 Curios 类型，未安装 Curios 时完全安全跳过。
 */
public final class CuriosCompat {
    public static final String CURIOS_MODID = "curios";

    private CuriosCompat() {}

    public static boolean isAvailable() {
        ModList modList = ModList.get();
        return modList != null && modList.isLoaded(CURIOS_MODID);
    }

    public static void registerClientRenderers() {
        if (!isAvailable()) {
            return;
        }
        try {
            CuriosDollRenderer.register();
        } catch (Throwable t) {
            ae2lunyi.LOGGER.error("Failed to register Curios renderer for yhaa233 doll", t);
        }
    }

    /** 检查玩家是否在任意 Curios 饰品槽位中装备了指定物品。 */
    public static boolean hasEquipped(Player player, Item item) {
        if (!isAvailable() || player == null || item == null) {
            return false;
        }
        try {
            return CuriosSlotLookup.hasEquipped(player, item);
        } catch (Throwable t) {
            ae2lunyi.LOGGER.error("Failed to query Curios inventory for item {}", item, t);
            return false;
        }
    }
}
