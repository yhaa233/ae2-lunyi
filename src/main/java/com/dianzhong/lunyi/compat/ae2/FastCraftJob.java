package com.dianzhong.lunyi.compat.ae2;

import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingRequester;
import appeng.api.stacks.AEKey;
import appeng.crafting.CraftingLink;
import appeng.me.service.CraftingService;

/** 轮椅合成核心与星渊仪 CPU 共用的快速交付任务接口。 */
public interface FastCraftJob extends ICraftingCPU {
    CraftingLink connectRequester(CraftingService service, ICraftingRequester requester);

    long requestedPortion(AEKey key, long amount);

    long sendToRequester(AEKey key, long amount);

    void awaiting(int keys);

    void onDelivery(AEKey key, long inserted, boolean finished);

    @Override
    void cancelJob();
}
