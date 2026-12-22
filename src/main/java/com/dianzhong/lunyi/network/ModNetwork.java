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
                .playToServer(ScepterConfigPayload.TYPE, ScepterConfigPayload.STREAM_CODEC,
                        (payload, context) -> {
                            Player player = context.player();
                            var hand = payload.offhand()
                                    ? net.minecraft.world.InteractionHand.OFF_HAND
                                    : net.minecraft.world.InteractionHand.MAIN_HAND;
                            var held = player.getItemInHand(hand);
                            if (held.is(com.dianzhong.lunyi.registry.ModItems.GOLDEN_SCEPTER.get())) {
                                com.dianzhong.lunyi.item.GoldenScepterItem.writeSettings(held, payload.toSettings());
                                player.inventoryMenu.broadcastChanges();
                            }
                        })
                .playToServer(ScepterCreationConfigPayload.TYPE, ScepterCreationConfigPayload.STREAM_CODEC,
                        (payload, context) -> {
                            Player player = context.player();
                            var hand = payload.offhand()
                                    ? net.minecraft.world.InteractionHand.OFF_HAND
                                    : net.minecraft.world.InteractionHand.MAIN_HAND;
                            var held = player.getItemInHand(hand);
                            if (held.is(com.dianzhong.lunyi.registry.ModItems.GOLDEN_SCEPTER.get())) {
                                com.dianzhong.lunyi.item.GoldenScepterItem.writeCreationSettings(held, payload.toSettings());
                                player.inventoryMenu.broadcastChanges();
                            }
                        })
                .playToServer(ScepterDestructionConfigPayload.TYPE, ScepterDestructionConfigPayload.STREAM_CODEC,
                        (payload, context) -> {
                            Player player = context.player();
                            var hand = payload.offhand()
                                    ? net.minecraft.world.InteractionHand.OFF_HAND
                                    : net.minecraft.world.InteractionHand.MAIN_HAND;
                            var held = player.getItemInHand(hand);
                            if (held.is(com.dianzhong.lunyi.registry.ModItems.GOLDEN_SCEPTER.get())) {
                                var cur = com.dianzhong.lunyi.item.GoldenScepterItem.readDestructionSettings(held);
                                com.dianzhong.lunyi.item.GoldenScepterItem.writeDestructionSettings(held, payload.applyTo(cur));
                                player.inventoryMenu.broadcastChanges();
                            }
                        })
                .playToServer(SelectScepterTargetPayload.TYPE, SelectScepterTargetPayload.CODEC,
                        (payload, context) -> {
                            if (context.player() instanceof net.minecraft.server.level.ServerPlayer sp) payload.handle(sp);
                        })
                .playToServer(ScepterDestructionActionPayload.TYPE, ScepterDestructionActionPayload.STREAM_CODEC,
                        (payload, context) -> {
                            if (context.player() instanceof net.minecraft.server.level.ServerPlayer sp) {
                                var hand = payload.offhand()
                                        ? net.minecraft.world.InteractionHand.OFF_HAND
                                        : net.minecraft.world.InteractionHand.MAIN_HAND;
                                var held = sp.getItemInHand(hand);
                                if (held.is(com.dianzhong.lunyi.registry.ModItems.GOLDEN_SCEPTER.get())) {
                                    if (payload.action() == ScepterDestructionActionPayload.ACTION_SET_POS1
                                            || payload.action() == ScepterDestructionActionPayload.ACTION_SET_POS2) {
                                        var s = com.dianzhong.lunyi.item.GoldenScepterItem.readSettings(held);
                                        var cs = com.dianzhong.lunyi.item.GoldenScepterItem.readCreationSettings(held);
                                        if (!s.isToolMode()
                                                && cs.activeAuthority() == com.dianzhong.lunyi.item.GoldenScepterItem.CreationAuthority.DESTRUCTION) {
                                            boolean isPos2 = payload.action() == ScepterDestructionActionPayload.ACTION_SET_POS2;
                                            com.dianzhong.lunyi.item.GoldenScepterItem.setDestructionPoint(sp, held, payload.pos(), isPos2);
                                        }
                                    } else if (payload.action() == ScepterDestructionActionPayload.ACTION_EXPAND) {
                                        com.dianzhong.lunyi.item.GoldenScepterItem.adjustDestructionSelection(
                                                sp, hand, payload.facing(), payload.delta());
                                    } else if (payload.action() == ScepterDestructionActionPayload.ACTION_REQUEST_UNDO_INFO) {
                                        com.dianzhong.lunyi.item.DestructionExcavator.syncUndoInfo(sp);
                                    } else if (payload.action() == ScepterDestructionActionPayload.ACTION_ROLLBACK) {
                                        com.dianzhong.lunyi.item.DestructionExcavator.handleRollback(sp, hand);
                                    }
                                }
                            }
                        })
                .playToClient(ScepterDestructionUndoInfoPayload.TYPE, ScepterDestructionUndoInfoPayload.STREAM_CODEC,
                        (payload, context) -> context.enqueueWork(() -> {
                            if (net.neoforged.fml.loading.FMLEnvironment.dist
                                    == net.neoforged.api.distmarker.Dist.CLIENT) {
                                ScepterDestructionUndoInfoPayload.acceptClient(payload);
                            }
                        }))
                .playToServer(ScepterExecutePayload.TYPE, ScepterExecutePayload.STREAM_CODEC,
                        (payload, context) -> {
                            if (context.player() instanceof net.minecraft.server.level.ServerPlayer sp) {
                                var hand = payload.offhand()
                                        ? net.minecraft.world.InteractionHand.OFF_HAND
                                        : net.minecraft.world.InteractionHand.MAIN_HAND;
                                com.dianzhong.lunyi.item.GoldenScepterItem.executeCreationAuthority(
                                        sp, hand, payload.targetPosOrNull(), payload.sneaking());
                            }
                        })
                .playToServer(RequestStructureListPayload.TYPE, RequestStructureListPayload.STREAM_CODEC,
                        (payload, context) -> {
                            if (context.player() instanceof net.minecraft.server.level.ServerPlayer sp) {
                                var list = com.dianzhong.lunyi.item.GoldenScepterItem.collectRegisteredStructures(sp.serverLevel());
                                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(
                                        sp, new ScepterStructureListPayload(list));
                            }
                        })
                .playToClient(ScepterStructureListPayload.TYPE, ScepterStructureListPayload.STREAM_CODEC,
                        (payload, context) -> context.enqueueWork(() -> {
                            if (net.neoforged.fml.loading.FMLEnvironment.dist
                                    == net.neoforged.api.distmarker.Dist.CLIENT) {
                                com.dianzhong.lunyi.client.ScepterStructureCache.accept(payload.structureIds());
                            }
                        }))
                .playToServer(PlaceProjectionPayload.TYPE, PlaceProjectionPayload.CODEC,
                        (payload, context) -> {
                            if (context.player() instanceof net.minecraft.server.level.ServerPlayer sp) {
                                ScepterPreviewHandler.place(sp, payload);
                            }
                        })
                .playToServer(RequestScepterPreviewPayload.TYPE, RequestScepterPreviewPayload.STREAM_CODEC,
                        (payload, context) -> {
                            if (context.player() instanceof net.minecraft.server.level.ServerPlayer sp) {
                                ScepterPreviewHandler.handle(sp, payload);
                            }
                        })
                .playToClient(ScepterPreviewPayload.TYPE, ScepterPreviewPayload.STREAM_CODEC,
                        (payload, context) -> com.dianzhong.lunyi.client.ScepterProjectionRenderer.accept(payload))
                .playToClient(SpacePreviewPayload.TYPE, SpacePreviewPayload.CODEC,
                        (payload, context) -> com.dianzhong.lunyi.client.ScepterProjectionRenderer.acceptSpace(payload))
                .playToClient(ScepterPreviewPayload.RemovedSpaceSnapshot.TYPE,
                        ScepterPreviewPayload.RemovedSpaceSnapshot.STREAM_CODEC,
                        (payload, context) -> com.dianzhong.lunyi.client.ScepterProjectionRenderer.removeSnapshot(payload.id()))
                .playToClient(ScepterChunkRefreshPayload.TYPE, ScepterChunkRefreshPayload.STREAM_CODEC,
                        (payload, context) -> context.enqueueWork(() -> {
                            if (net.neoforged.fml.loading.FMLEnvironment.dist
                                    == net.neoforged.api.distmarker.Dist.CLIENT) {
                                com.dianzhong.lunyi.client.ClientSetup.refreshExcavatedChunks(payload);
                            }
                        }))
                .playToServer(ScepterTimeConfigPayload.TYPE, ScepterTimeConfigPayload.STREAM_CODEC,
                        (payload, context) -> {
                            if (context.player() instanceof net.minecraft.server.level.ServerPlayer sp) {
                                var hand = payload.offhand()
                                        ? net.minecraft.world.InteractionHand.OFF_HAND
                                        : net.minecraft.world.InteractionHand.MAIN_HAND;
                                var held = sp.getItemInHand(hand);
                                if (held.is(com.dianzhong.lunyi.registry.ModItems.GOLDEN_SCEPTER.get())) {
                                    var cur = com.dianzhong.lunyi.item.GoldenScepterItem.readTimeSettings(held);
                                    com.dianzhong.lunyi.item.GoldenScepterItem.writeTimeSettings(held, payload.applyTo(cur));
                                    sp.inventoryMenu.broadcastChanges();
                                }
                                if (payload.stopAllActive()) {
                                    int stopped = com.dianzhong.lunyi.item.TimeAuthorityManager.cancelAllForPlayer(
                                            sp.getUUID(), sp.serverLevel().dimension());
                                    com.dianzhong.lunyi.item.TimeAuthorityManager.syncDimension(sp.serverLevel());
                                    sp.displayClientMessage(
                                            net.minecraft.network.chat.Component.translatable(
                                                    stopped > 0
                                                            ? "message.ae2_lunyi.scepter.time_cancelled_all"
                                                            : "message.ae2_lunyi.scepter.time_nothing_active",
                                                    stopped).withStyle(net.minecraft.ChatFormatting.YELLOW),
                                            true);
                                }
                            }
                        })
                .playToServer(ScepterTimeActionPayload.TYPE, ScepterTimeActionPayload.STREAM_CODEC,
                        (payload, context) -> {
                            if (context.player() instanceof net.minecraft.server.level.ServerPlayer sp) {
                                var hand = payload.offhand()
                                        ? net.minecraft.world.InteractionHand.OFF_HAND
                                        : net.minecraft.world.InteractionHand.MAIN_HAND;
                                var held = sp.getItemInHand(hand);
                                if (!held.is(com.dianzhong.lunyi.registry.ModItems.GOLDEN_SCEPTER.get())) return;
                                var s = com.dianzhong.lunyi.item.GoldenScepterItem.readSettings(held);
                                var cs = com.dianzhong.lunyi.item.GoldenScepterItem.readCreationSettings(held);
                                if (s.isToolMode()
                                        || cs.activeAuthority() != com.dianzhong.lunyi.item.GoldenScepterItem.CreationAuthority.TIME) {
                                    return;
                                }
                                var ts = com.dianzhong.lunyi.item.GoldenScepterItem.readTimeSettings(held);
                                switch (payload.action()) {
                                    case ScepterTimeActionPayload.ACTION_SET_POS1 -> {
                                        if (payload.posOrNull() != null) {
                                            com.dianzhong.lunyi.item.GoldenScepterItem.setTimePoint(sp, held, payload.posOrNull(), false);
                                        }
                                    }
                                    case ScepterTimeActionPayload.ACTION_SET_POS2 -> {
                                        if (payload.posOrNull() != null) {
                                            com.dianzhong.lunyi.item.GoldenScepterItem.setTimePoint(sp, held, payload.posOrNull(), true);
                                        }
                                    }
                                    case ScepterTimeActionPayload.ACTION_EXPAND ->
                                            com.dianzhong.lunyi.item.GoldenScepterItem.adjustTimeSelection(
                                                    sp, hand, payload.facing(), payload.delta());
                                    case ScepterTimeActionPayload.ACTION_SHIFT_RIGHT_CLICK -> {
                                        var entId = payload.entityUuidOrNull();
                                        if (entId != null) {
                                            var entity = sp.serverLevel().getEntity(entId);
                                            if (entity != null) {
                                                com.dianzhong.lunyi.item.TimeAuthorityManager.accelerateEntity(
                                                        sp, sp.serverLevel(), entity, ts);
                                                return;
                                            }
                                        }
                                        if (payload.posOrNull() != null) {
                                            com.dianzhong.lunyi.item.TimeAuthorityManager.accelerateBlock(
                                                    sp, sp.serverLevel(), payload.posOrNull(), ts);
                                        } else {
                                            com.dianzhong.lunyi.item.TimeAuthorityManager.accelerateSky(
                                                    sp, sp.serverLevel(), ts);
                                        }
                                    }
                                    case ScepterTimeActionPayload.ACTION_SHIFT_LEFT_CLICK ->
                                            com.dianzhong.lunyi.item.TimeAuthorityManager.cancelTarget(
                                                    sp, sp.serverLevel(), payload.entityUuidOrNull(), payload.posOrNull());
                                    case ScepterTimeActionPayload.ACTION_CANCEL_ALL ->
                                            com.dianzhong.lunyi.item.TimeAuthorityManager.cancelAllByPlayer(
                                                    sp, sp.serverLevel());
                                }
                            }
                        })
                .playToServer(CaptureSpacePayload.TYPE, CaptureSpacePayload.CODEC, (payload, context) -> {
                    if (context.player() instanceof net.minecraft.server.level.ServerPlayer player) payload.capture(player);
                })
                .playToServer(ScepterSpaceActionPayload.TYPE, ScepterSpaceActionPayload.STREAM_CODEC,
                        (payload, context) -> {
                            if (context.player() instanceof net.minecraft.server.level.ServerPlayer sp) {
                                var hand = payload.offhand()
                                        ? net.minecraft.world.InteractionHand.OFF_HAND
                                        : net.minecraft.world.InteractionHand.MAIN_HAND;
                                var held = sp.getItemInHand(hand);
                                if (!held.is(com.dianzhong.lunyi.registry.ModItems.GOLDEN_SCEPTER.get())) return;
                                switch (payload.action()) {
                                    case ScepterSpaceActionPayload.ACTION_SET_POS1 ->
                                            com.dianzhong.lunyi.item.GoldenScepterItem.setSpacePoint(sp, held, payload.pos(), false);
                                    case ScepterSpaceActionPayload.ACTION_SET_POS2 ->
                                            com.dianzhong.lunyi.item.GoldenScepterItem.setSpacePoint(sp, held, payload.pos(), true);
                                    case ScepterSpaceActionPayload.ACTION_EXPAND ->
                                            com.dianzhong.lunyi.item.GoldenScepterItem.adjustSpaceSelection(
                                                    sp, hand, payload.facing(), payload.delta());
                                    case ScepterSpaceActionPayload.ACTION_SELECT_SNAPSHOT -> {
                                        var cur = com.dianzhong.lunyi.item.GoldenScepterItem.readSpaceSettings(held);
                                        com.dianzhong.lunyi.item.GoldenScepterItem.writeSpaceSettings(
                                                held, cur.withSelectedSnapshot(payload.snapshotId()));
                                        sp.inventoryMenu.broadcastChanges();
                                    }
                                    case ScepterSpaceActionPayload.ACTION_RELEASE_AT ->
                                            com.dianzhong.lunyi.item.SpacePocketStorage.releaseSelected(
                                                    sp, held, payload.pos(), payload.face());
                                    case ScepterSpaceActionPayload.ACTION_CLEAR_SELECTION -> {
                                        var cur = com.dianzhong.lunyi.item.GoldenScepterItem.readSpaceSettings(held);
                                        com.dianzhong.lunyi.item.GoldenScepterItem.writeSpaceSettings(
                                                held, cur.clearSelection());
                                        sp.inventoryMenu.broadcastChanges();
                                    }
                                    case ScepterSpaceActionPayload.ACTION_DELETE_SNAPSHOT -> {
                                        com.dianzhong.lunyi.item.SpacePocketStorage.deleteSnapshot(sp, payload.snapshotId());
                                        var cur = com.dianzhong.lunyi.item.GoldenScepterItem.readSpaceSettings(held);
                                        if (cur.selectedSnapshotId().equals(payload.snapshotId())) {
                                            com.dianzhong.lunyi.item.GoldenScepterItem.writeSpaceSettings(
                                                    held, cur.withSelectedSnapshot(""));
                                            sp.inventoryMenu.broadcastChanges();
                                        }
                                    }
                                }
                            }
                        })
                .playToServer(RequestSpaceListPayload.TYPE, RequestSpaceListPayload.STREAM_CODEC,
                        (payload, context) -> {
                            if (context.player() instanceof net.minecraft.server.level.ServerPlayer sp) {
                                com.dianzhong.lunyi.item.SpacePocketStorage.syncListToPlayer(sp);
                            }
                        })
                .playToClient(ScepterSpaceListPayload.TYPE, ScepterSpaceListPayload.STREAM_CODEC,
                        (payload, context) -> context.enqueueWork(() -> {
                            if (net.neoforged.fml.loading.FMLEnvironment.dist
                                    == net.neoforged.api.distmarker.Dist.CLIENT) {
                                com.dianzhong.lunyi.client.ScepterSpaceCache.accept(payload.snapshots());
                            }
                        }))
                .playToClient(ScepterTimeStatusPayload.TYPE, ScepterTimeStatusPayload.STREAM_CODEC,
                        (payload, context) -> context.enqueueWork(() -> {
                            if (net.neoforged.fml.loading.FMLEnvironment.dist
                                    == net.neoforged.api.distmarker.Dist.CLIENT) {
                                com.dianzhong.lunyi.client.ScepterTimeStatusCache.accept(payload);
                            }
                        }))
                .playToServer(MuchuForceMinePayload.TYPE, MuchuForceMinePayload.STREAM_CODEC,
                        (payload, context) -> {
                            if (context.player() instanceof net.minecraft.server.level.ServerPlayer sp) {
                                if (!com.dianzhong.lunyi.item.MuchuPickaxe.forceMineWithNbt(sp, payload.pos())) {
                                    com.dianzhong.lunyi.item.GoldenScepterItem.forceMineWithNbt(sp, payload.pos());
                                }
                            }
                        })
                .playToServer(VeinMineStatePayload.TYPE, VeinMineStatePayload.STREAM_CODEC,
                        (payload, context) -> {
                            if (context.player() instanceof net.minecraft.server.level.ServerPlayer sp) {
                                com.dianzhong.lunyi.item.VeinMining.setPlayerState(
                                        sp.getUUID(), payload.active(), payload.maxBlocks());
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
                .playToClient(AstralJeiRecipesPayload.TYPE, AstralJeiRecipesPayload.STREAM_CODEC,
                        (payload, context) -> context.enqueueWork(() -> {
                            if (net.neoforged.fml.loading.FMLEnvironment.dist
                                    == net.neoforged.api.distmarker.Dist.CLIENT) {
                                com.dianzhong.lunyi.client.ClientSetup.acceptAstralJeiRecipes(payload);
                            }
                        }))
                .playToServer(AstralPatternActionPayload.TYPE, AstralPatternActionPayload.STREAM_CODEC,
                        (payload, context) -> {
                            Player player = context.player();
                            if (player.containerMenu instanceof com.dianzhong.lunyi.block.HolographicCoreMenu menu) {
                                switch (payload.action()) {
                                    case AstralPatternActionPayload.ACTION_SET_SEARCH ->
                                            menu.setSearchQuery(payload.query());
                                    case AstralPatternActionPayload.ACTION_MIGRATE_NETWORK ->
                                            menu.migrateNetworkPatterns(player);
                                    case AstralPatternActionPayload.ACTION_IMPORT_INVENTORY ->
                                            menu.importInventoryPatterns(player);
                                    default -> {}
                                }
                            }
                        })
                .playToServer(AstralBiologyActionPayload.TYPE, AstralBiologyActionPayload.STREAM_CODEC,
                        (payload, context) -> {
                            Player player = context.player();
                            if (player.containerMenu instanceof com.dianzhong.lunyi.block.HolographicCoreMenu menu) {
                                menu.handleBiologyAction(player, payload);
                            }
                        })
                .playToClient(AstralBiologySyncPayload.TYPE, AstralBiologySyncPayload.STREAM_CODEC,
                        (payload, context) -> context.enqueueWork(() -> {
                            if (net.neoforged.fml.loading.FMLEnvironment.dist
                                    == net.neoforged.api.distmarker.Dist.CLIENT) {
                                com.dianzhong.lunyi.client.ClientSetup.acceptAstralBiologySync(payload);
                            }
                        }))
                .playToClient(AstralResearchSyncPayload.TYPE, AstralResearchSyncPayload.STREAM_CODEC,
                        (payload, context) -> context.enqueueWork(() -> {
                            if (net.neoforged.fml.loading.FMLEnvironment.dist
                                    == net.neoforged.api.distmarker.Dist.CLIENT) {
                                com.dianzhong.lunyi.client.ClientSetup.acceptAstralResearchSync(payload.stargateUnlocked());
                            }
                        }))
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
        event.registrar("1").optional()
                .playToServer(ConfirmLongCraftPayload.TYPE, ConfirmLongCraftPayload.STREAM_CODEC,
                        (payload, context) -> context.enqueueWork(() -> {
                            if (net.neoforged.fml.ModList.get().isLoaded("ae2")
                                    && context.player() instanceof net.minecraft.server.level.ServerPlayer sp) {
                                com.dianzhong.lunyi.compat.ae2.LongCraftAmountHelper.handleServerConfirm(
                                        sp,
                                        payload.containerId(),
                                        payload.amount(),
                                        payload.craftMissingAmount(),
                                        payload.autoStart()
                                );
                            }
                        }));
        Ae2Compat.registerNetworkPayloads(event);
    }
}
