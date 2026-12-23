package com.dianzhong.lunyi.compat.ae2;

import com.dianzhong.lunyi.network.*;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * 仅在安装 AE2 时加载：注册轮椅规划器相关的双向网络包。
 */
public final class LunyiPlannerNetwork {
    private LunyiPlannerNetwork() {}

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1").optional();
        registrar.playToServer(QueryMaxCraftablePayload.TYPE, QueryMaxCraftablePayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer sp) {
                        LunyiPlannerSessionManager.handleQueryMaxCraftable(
                                sp, payload.targetKey(), payload.toPolicy());
                    }
                }));
        registrar.playToClient(MaxCraftableReplyPayload.TYPE, MaxCraftableReplyPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (FMLEnvironment.dist == Dist.CLIENT) {
                        com.dianzhong.lunyi.client.planner.LunyiPlannerClientHooks.onMaxCraftableReply(payload);
                    }
                }));
        registrar.playToServer(RequestLunyiPlanPayload.TYPE, RequestLunyiPlanPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer sp) {
                        LunyiPlannerSessionManager.handleRequestPlan(
                                sp,
                                payload.targetKey(),
                                payload.requestedAmount(),
                                payload.restockMode(),
                                payload.craftLessOnMissing(),
                                payload.toPolicy(),
                                payload.enginePref(),
                                payload.autoStartIfReady()
                        );
                    }
                }));
        registrar.playToClient(LunyiPlanSnapshotPayload.TYPE, LunyiPlanSnapshotPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (FMLEnvironment.dist == Dist.CLIENT) {
                        com.dianzhong.lunyi.client.planner.LunyiPlannerClientHooks.onPlanSnapshot(payload);
                    }
                }));
        registrar.playToServer(SubmitLunyiPlanPayload.TYPE, SubmitLunyiPlanPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer sp) {
                        LunyiPlannerSessionManager.handleSubmitPlan(sp, payload.planId(), payload.selectedCpuId());
                    }
                }));
        registrar.playToClient(LunyiOrderResultPayload.TYPE, LunyiOrderResultPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (FMLEnvironment.dist == Dist.CLIENT) {
                        com.dianzhong.lunyi.client.planner.LunyiPlannerClientHooks.onOrderResult(payload);
                    }
                }));
    }
}
