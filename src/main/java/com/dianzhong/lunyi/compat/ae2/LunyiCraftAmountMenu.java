package com.dianzhong.lunyi.compat.ae2;

/**
 * 扩展 {@link appeng.menu.me.crafting.CraftAmountMenu}，向客户端同步当前 ME 网络是否包含
 * 轮椅合成核心或已成型的星渊仪，以决定是否由轮椅规划器接管下单与规划页面。
 */
public interface LunyiCraftAmountMenu {
    /** 服务端尚未同步结果（客户端等待 {@code GuiDataSyncPacket}）。 */
    int TAKEOVER_PENDING = 0;
    /** 网络中不存在轮椅合成核心或星渊仪：不接管，保留原版或其他模组的规划/下单页面。 */
    int TAKEOVER_DENIED = 1;
    /** 网络中存在轮椅合成核心或星渊仪：允许由轮椅规划器接管。 */
    int TAKEOVER_ALLOWED = 2;

    int ae2lunyi$plannerTakeoverState();

    /** 是否由补全下单（{@code openWithCraftingList}）直接拉起，客户端只需等待规划快照无需展示数量输入页。 */
    default boolean ae2lunyi$isDirectAutoCraft() {
        return false;
    }

    default void ae2lunyi$setDirectAutoCraft(boolean direct) {}
}
