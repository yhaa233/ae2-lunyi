package com.dianzhong.lunyi.compat.ae2;

import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingRequester;
import appeng.api.stacks.AEKey;
import appeng.crafting.CraftingLink;
import appeng.me.service.CraftingService;
import com.dianzhong.lunyi.compat.ae2.planner.CraftPlan;
import com.dianzhong.lunyi.compat.ae2.planner.HugeCount;
import java.math.BigInteger;

/** 轮椅合成核心与星渊仪 CPU 共用的快速交付任务接口。 */
public interface FastCraftJob extends ICraftingCPU {
    CraftingLink connectRequester(CraftingService service, ICraftingRequester requester);

    long requestedPortion(AEKey key, long amount);

    long sendToRequester(AEKey key, long amount);

    void awaiting(int keys);

    void onDelivery(AEKey key, long inserted, boolean finished);

    default void onBigDelivery(AEKey key, BigInteger inserted, boolean finished) {
        onDelivery(key, CraftPlan.clampToLong(inserted), finished);
    }

    default void onHugeDelivery(AEKey key, HugeCount inserted, boolean finished) {
        onDelivery(key, inserted == null ? 0L : inserted.clampToLong(), finished);
    }

    @Override
    void cancelJob();
}
