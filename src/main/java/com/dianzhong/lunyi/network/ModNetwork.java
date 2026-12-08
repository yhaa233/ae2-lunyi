package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.compat.ae2.Ae2Compat;
import com.dianzhong.lunyi.entity.WheelchairEntity;

import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * 网络包注册。
 */
@EventBusSubscriber(modid = ae2lunyi.MODID)
public final class ModNetwork {
    private ModNetwork() {}

    @SubscribeEvent
    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(YaoriSlashPayload.TYPE, YaoriSlashPayload.CODEC,
                (payload, context) -> context.enqueueWork(() -> com.dianzhong.lunyi.client.YaoriEffects.start(payload.casterId())));
        event.registrar("1")
                .playToClient(com.dianzhong.lunyi.network.CraftPlanPayload.TYPE,
                        com.dianzhong.lunyi.network.CraftPlanPayload.STREAM_CODEC,
                        (payload, context) -> context.enqueueWork(() -> {
                            if (net.neoforged.fml.loading.FMLEnvironment.dist
                                    == net.neoforged.api.distmarker.Dist.CLIENT) {
                                com.dianzhong.lunyi.client.ClientSetup.showCraftPlan(payload);
                            }
                        }));
        event.registrar("1")
                .playToServer(com.dianzhong.lunyi.network.ToggleFlightPayload.TYPE,
                        com.dianzhong.lunyi.network.ToggleFlightPayload.STREAM_CODEC,
                        (payload, context) -> {
                            if (context.player().getVehicle()
                                    instanceof com.dianzhong.lunyi.entity.WheelchairEntity wheelchair) {
                                wheelchair.toggleFlying();
                            }
                        })
                .playToClient(com.dianzhong.lunyi.network.JeiQueryPayload.TYPE,
                        com.dianzhong.lunyi.network.JeiQueryPayload.STREAM_CODEC,
                        (payload, context) -> net.minecraft.client.Minecraft.getInstance().execute(() -> {
                            boolean found = com.dianzhong.lunyi.compat.jei.JeiRecipeExtractor
                                    .hasRecipe(payload.kind(), payload.id(), payload.nbt());
                            net.neoforged.neoforge.network.PacketDistributor.sendToServer(
                                    new com.dianzhong.lunyi.network.JeiReplyPayload(
                                            payload.key(), found));
                        }))
                .playToServer(com.dianzhong.lunyi.network.JeiReplyPayload.TYPE,
                        com.dianzhong.lunyi.network.JeiReplyPayload.STREAM_CODEC,
                        (payload, context) -> com.dianzhong.lunyi.compat.jei.JeiFallback
                                .accept(payload.key(), payload.found()))
                .playToServer(YaoriConfigPayload.TYPE, YaoriConfigPayload.STREAM_CODEC,
                        (payload, context) -> {
                            Player player = context.player();
                            var hand = payload.offhand()
                                    ? net.minecraft.world.InteractionHand.OFF_HAND
                                    : net.minecraft.world.InteractionHand.MAIN_HAND;
                            var held = player.getItemInHand(hand);
                            if (held.is(com.dianzhong.lunyi.registry.ModItems.YAORI.get())) {
                                com.dianzhong.lunyi.item.YaoriSword.writeSettings(held, payload.toSettings());
                                player.inventoryMenu.broadcastChanges();
                            }
                        })
                .playToServer(MuchuConfigPayload.TYPE, MuchuConfigPayload.STREAM_CODEC,
                        (payload, context) -> {
                            Player player = context.player();
                            var hand = payload.offhand()
                                    ? net.minecraft.world.InteractionHand.OFF_HAND
                                    : net.minecraft.world.InteractionHand.MAIN_HAND;
                            var held = player.getItemInHand(hand);
                            if (held.is(com.dianzhong.lunyi.registry.ModItems.MUCHU.get())) {
                                com.dianzhong.lunyi.item.MuchuPickaxe.writeSettings(held, payload.toSettings());
                                player.inventoryMenu.broadcastChanges();
                            }
                        })
                .playToServer(MuchuForceMinePayload.TYPE, MuchuForceMinePayload.STREAM_CODEC,
                        (payload, context) -> {
                            if (context.player() instanceof net.minecraft.server.level.ServerPlayer sp) {
                                com.dianzhong.lunyi.item.MuchuPickaxe.forceMineWithNbt(sp, payload.pos());
                            }
                        })
                .playToServer(DismountPayload.TYPE, DismountPayload.STREAM_CODEC,
                        (payload, context) -> {
                            Player player = context.player();
                            if (player.getVehicle() instanceof WheelchairEntity) {
                                player.stopRiding();
                            }
                        })
                .playToServer(OpenTerminalPayload.TYPE, OpenTerminalPayload.STREAM_CODEC,
                        (payload, context) -> {
                            Player player = context.player();
                            if (player.getVehicle() instanceof WheelchairEntity wheelchair) {
                                Ae2Compat.tryOpenTerminal(player, wheelchair);
                            }
                        })
                .playToServer(UploadPatternsPayload.TYPE, UploadPatternsPayload.STREAM_CODEC,
                        (payload, context) -> {
                            Player player = context.player();
                            if (player.level().getBlockEntity(payload.pos())
                                    instanceof com.dianzhong.lunyi.block.WheelchairCpuBlockEntity core) {
                                com.dianzhong.lunyi.block.WheelchairCpuBlock.uploadAllPatterns(player, core);
                            }
                        })
                .playToServer(OpenPatternStorePayload.TYPE, OpenPatternStorePayload.STREAM_CODEC,
                        (payload, context) -> {
                            Player player = context.player();
                            if (player.level().getEntity(payload.entityId()) instanceof WheelchairEntity wheelchair) {
                                player.openMenu(new net.minecraft.world.SimpleMenuProvider(
                                        (id, inv, p) -> new com.dianzhong.lunyi.compat.ae2.PatternStoreMenu(
                                                id, inv, wheelchair.getPatterns(), 0,
                                                () -> Ae2Compat.refreshNearbyCores(wheelchair)),
                                        net.minecraft.network.chat.Component.translatable("block.ae2_lunyi.pattern_store")),
                                        buf -> {
                                            buf.writeBoolean(false);
                                            buf.writeVarInt(wheelchair.getId());
                                            buf.writeVarInt(0);
                                        });
                            }
                        });
    }
}
