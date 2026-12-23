package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.entity.WheelchairEntity;
import com.dianzhong.lunyi.network.DismountPayload;
import com.dianzhong.lunyi.network.OpenTerminalPayload;
import com.dianzhong.lunyi.registry.ModBlocks;
import com.dianzhong.lunyi.registry.ModEntities;

import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * 客户端初始化：模型层、渲染器、按键注册，以及每 tick 检查脱离键。
 */
public final class ClientSetup {
    private ClientSetup() {}

    public static void registerConfigScreen(net.neoforged.fml.ModContainer container) {
        container.registerExtensionPoint(net.neoforged.neoforge.client.gui.IConfigScreenFactory.class,
                (minecraft, parent) -> new WheelchairConfigScreen(parent));
    }

    public static void showCraftPlan(com.dianzhong.lunyi.network.CraftPlanPayload payload) {
        Minecraft.getInstance().setScreen(new CraftPlanScreen(payload));
    }

    public static void acceptAstralJeiRecipes(com.dianzhong.lunyi.network.AstralJeiRecipesPayload payload) {
        if (net.neoforged.fml.ModList.get().isLoaded("jei")) {
            com.dianzhong.lunyi.compat.jei.AstralJeiSync.acceptPayload(payload);
        }
    }

    public static void acceptAstralResearchSync(boolean stargateUnlocked) {
        com.dianzhong.lunyi.block.AstralResearchData.setClientStargateUnlocked(stargateUnlocked);
        if (net.neoforged.fml.ModList.get().isLoaded("jei")) {
            com.dianzhong.lunyi.compat.jei.AstralJeiSync.syncResearchVisibility();
        }
    }

    public static void acceptAstralBiologySync(com.dianzhong.lunyi.network.AstralBiologySyncPayload payload) {
        acceptAstralResearchSync(payload.stargateUnlocked());
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null
                && mc.player.containerMenu instanceof com.dianzhong.lunyi.block.HolographicCoreMenu menu
                && menu.containerId == payload.containerId()) {
            menu.applyBiologySync(payload);
        }
    }

    /** 待延迟 3 tick 二次刷新的区块区域（等异步光照到达后再重建一次网格，彻底消除黑块与边界残影）。 */
    private record DelayedRefresh(com.dianzhong.lunyi.network.ScepterChunkRefreshPayload payload, int ticksLeft) {}
    private static final java.util.List<DelayedRefresh> PENDING_CHUNK_REFRESHES = new java.util.ArrayList<>();

    public static void refreshExcavatedChunks(com.dianzhong.lunyi.network.ScepterChunkRefreshPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        applyChunkSectionRefresh(mc, payload);
        if (PENDING_CHUNK_REFRESHES.size() < 64) {
            PENDING_CHUNK_REFRESHES.add(new DelayedRefresh(payload, 3));
        }
    }

    private static void applyChunkSectionRefresh(Minecraft mc,
                                                 com.dianzhong.lunyi.network.ScepterChunkRefreshPayload p) {
        if (mc.level == null || mc.levelRenderer == null) return;
        int minSy = Math.max(mc.level.getMinSection(), p.minSecY() - 1);
        int maxSy = Math.min(mc.level.getMaxSection() - 1, p.maxSecY() + 1);
        int minCx = p.minCx() - 1;
        int maxCx = p.maxCx() + 1;
        int minCz = p.minCz() - 1;
        int maxCz = p.maxCz() + 1;
        for (int sx = minCx; sx <= maxCx; sx++) {
            for (int sz = minCz; sz <= maxCz; sz++) {
                if (!mc.level.hasChunk(sx, sz)) continue;
                for (int sy = minSy; sy <= maxSy; sy++) {
                    mc.levelRenderer.setSectionDirty(sx, sy, sz);
                }
            }
        }
    }

    /** 模型层、渲染器、按键，都是 mod 总线事件。 */
    @EventBusSubscriber(modid = ae2lunyi.MODID, value = Dist.CLIENT)
    public static final class ModBus {
        private ModBus() {}

        @SubscribeEvent
        static void onDimensionEffects(net.neoforged.neoforge.client.event.RegisterDimensionSpecialEffectsEvent event) {
            event.register(com.dianzhong.lunyi.world.PrismRealm.ID, new PrismSky());
        }

        @SubscribeEvent
        static void onRegisterLayerDefinitions(EntityRenderersEvent.RegisterLayerDefinitions event) {
            event.registerLayerDefinition(WheelchairModel.LAYER_LOCATION, WheelchairModel::createBodyLayer);
            event.registerLayerDefinition(Yhaa233DollModel.LAYER_LOCATION, Yhaa233DollModel::createBodyLayer);
        }

        @SubscribeEvent
        static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
            event.registerEntityRenderer(ModEntities.WHEELCHAIR.get(), WheelchairRenderer::new);
            event.registerBlockEntityRenderer(ModBlocks.HOLOGRAPHIC_CORE_BE.get(), context -> new HolographicCoreRenderer());
            event.registerBlockEntityRenderer(ModBlocks.ASTRAL_PROJECTOR_BE.get(), context -> new AstralGlobeRenderer());
            event.registerBlockEntityRenderer(ModBlocks.PRISM_CORE_BE.get(), context -> new PrismRenderer());
            event.registerBlockEntityRenderer(ModBlocks.PRISM_RIFT_BE.get(), context -> new PrismRenderer.ReturnRift());
            event.registerBlockEntityRenderer(ModBlocks.ARMILLARY_KEYSTONE_BE.get(), context -> new ArmillaryRenderer());
            event.registerBlockEntityRenderer(ModBlocks.YHAA233_DOLL_BE.get(), context -> new Yhaa233DollRenderer());
        }

        @SubscribeEvent
        static void onClientSetup(net.neoforged.fml.event.lifecycle.FMLClientSetupEvent event) {
            ClientSettings.load();
            event.enqueueWork(com.dianzhong.lunyi.compat.curios.CuriosCompat::registerClientRenderers);
        }

        @SubscribeEvent
        static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
            event.register(ModKeyMappings.DISMOUNT);
            event.register(ModKeyMappings.MUCHU_RADIAL);
        }

        @SubscribeEvent
        static void onRegisterShaders(net.neoforged.neoforge.client.event.RegisterShadersEvent event) {
            YaoriShaders.register(event);
            MuchuShaders.register(event);
            AstralGlobeRenderer.register(event);
        }

        @SubscribeEvent
        static void onRegisterClientExtensions(
                net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent event) {
            event.registerItem(new net.neoforged.neoforge.client.extensions.common.IClientItemExtensions() {
                private HolographicCoreRenderer renderer;

                @Override
                public HolographicCoreRenderer getCustomRenderer() {
                    if (renderer == null) renderer = new HolographicCoreRenderer();
                    return renderer;
                }
            }, ModBlocks.HOLOGRAPHIC_CORE_ITEM.get());
            event.registerItem(new net.neoforged.neoforge.client.extensions.common.IClientItemExtensions() {
                private Yhaa233DollRenderer renderer;

                @Override
                public Yhaa233DollRenderer getCustomRenderer() {
                    if (renderer == null) renderer = new Yhaa233DollRenderer();
                    return renderer;
                }
            }, ModBlocks.YHAA233_DOLL_ITEM.get(), ModBlocks.YHAA233_WHEELCHAIR_DOLL_ITEM.get());
            event.registerItem(new net.neoforged.neoforge.client.extensions.common.IClientItemExtensions() {
                @Override
                public net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer getCustomRenderer() {
                    return YaoriItemRenderer.get();
                }
            }, com.dianzhong.lunyi.registry.ModItems.YAORI.get());
            event.registerItem(new net.neoforged.neoforge.client.extensions.common.IClientItemExtensions() {
                @Override
                public net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer getCustomRenderer() {
                    return MuchuItemRenderer.get();
                }
            }, com.dianzhong.lunyi.registry.ModItems.MUCHU.get());
            event.registerItem(new net.neoforged.neoforge.client.extensions.common.IClientItemExtensions() {
                @Override
                public net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer getCustomRenderer() {
                    return GoldenScepterItemRenderer.get();
                }
            }, com.dianzhong.lunyi.registry.ModItems.GOLDEN_SCEPTER.get());
        }

        @SubscribeEvent
        static void onBakingCompleted(net.neoforged.neoforge.client.event.ModelEvent.BakingCompleted event) {
            ScepterProjectionRenderer.clear();
            BuilderProjection.clear();
            Yhaa233DollRenderer.invalidateModel();
        }

        @SubscribeEvent
        static void onModifyBakingResult(net.neoforged.neoforge.client.event.ModelEvent.ModifyBakingResult event) {
            var coreModel = net.minecraft.client.resources.model.ModelResourceLocation.inventory(ModBlocks.HOLOGRAPHIC_CORE.getId());
            event.getModels().computeIfPresent(coreModel, (id, model) -> new YaoriBakedModel(model));
            var dollModel = net.minecraft.client.resources.model.ModelResourceLocation.inventory(ModBlocks.YHAA233_DOLL.getId());
            event.getModels().computeIfPresent(dollModel, (id, model) -> new YaoriBakedModel(model));
            var wheelchairDollModel = net.minecraft.client.resources.model.ModelResourceLocation.inventory(
                    ModBlocks.YHAA233_WHEELCHAIR_DOLL.getId());
            event.getModels().computeIfPresent(wheelchairDollModel, (id, model) -> new YaoriBakedModel(model));
            var yaoriModelId = net.minecraft.client.resources.model.ModelResourceLocation.inventory(
                    net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "yaori"));
            var original = event.getModels().get(yaoriModelId);
            if (original != null) {
                YaoriItemRenderer.setBaseModel(original);
                event.getModels().put(yaoriModelId, new YaoriBakedModel(original));
            }
            var muchuModelId = net.minecraft.client.resources.model.ModelResourceLocation.inventory(
                    net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "muchu"));
            var muchuOriginal = event.getModels().get(muchuModelId);
            if (muchuOriginal != null) {
                MuchuItemRenderer.setBaseModel(muchuOriginal);
                event.getModels().put(muchuModelId, new YaoriBakedModel(muchuOriginal));
            }
            var scepterModelId = net.minecraft.client.resources.model.ModelResourceLocation.inventory(
                    net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "golden_scepter"));
            var scepterOriginal = event.getModels().get(scepterModelId);
            if (scepterOriginal != null) {
                GoldenScepterItemRenderer.invalidateMesh();
                event.getModels().put(scepterModelId, new YaoriBakedModel(scepterOriginal));
            }
        }

        /** 注册轮椅自己的 AE2 终端界面（装了 AE2 才有意义）。 */
        @SubscribeEvent
        static void onRegisterMenuScreens(net.neoforged.neoforge.client.event.RegisterMenuScreensEvent event) {
            // 样板仓与全息矩阵核心：普通容器界面
            event.register(com.dianzhong.lunyi.registry.ModMenus.PATTERN_STORE.get(),
                    com.dianzhong.lunyi.compat.ae2.PatternStoreScreen::new);
            event.register(com.dianzhong.lunyi.registry.ModMenus.HOLOGRAPHIC_CORE.get(),
                    HolographicCoreScreen::new);
            event.register(com.dianzhong.lunyi.registry.ModMenus.PRISM.get(),PrismScreen::new);

            if (!com.dianzhong.lunyi.compat.ae2.Ae2Compat.isAvailable()) {
                return;
            }
            try {
                com.dianzhong.lunyi.compat.ae2.WheelchairTermScreen.register(event);
            } catch (Throwable t) {
                ae2lunyi.LOGGER.error("Failed to register the wheelchair terminal screen", t);
            }
        }
    }

    /** 游戏总线事件：脱离键、E 键。 */
    @EventBusSubscriber(modid = ae2lunyi.MODID, value = Dist.CLIENT)
    public static final class GameBus {
        private GameBus() {}

        @SubscribeEvent
        static void onPrismSky(net.neoforged.neoforge.client.event.RenderLevelStageEvent event) {
            PrismSky.renderOverlay(event);
        }

        // 旧存档中的全息核心只有方块状态。仅在客户端补齐渲染所需的方块实体。
        @SubscribeEvent
        static void onChunkLoad(net.neoforged.neoforge.event.level.ChunkEvent.Load event) {
            if (event.getChunk() instanceof net.minecraft.world.level.chunk.LevelChunk chunk
                    && chunk.getLevel().isClientSide()) {
                var core = ModBlocks.HOLOGRAPHIC_CORE.get();
                chunk.findBlocks(state -> state.is(core), (pos, state) ->
                        chunk.getBlockEntity(pos.immutable(), net.minecraft.world.level.chunk.LevelChunk.EntityCreationType.IMMEDIATE));
            }
        }

        private static boolean lastVeinMineActive = false;
        private static int lastVeinMineSize = -1;

        @SubscribeEvent
        static void onClientTick(ClientTickEvent.Post event) {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.player == null) {
                return;
            }
            boolean veinActive = minecraft.screen == null
                    && minecraft.isWindowActive()
                    && ClientSettings.isVeinMineKeyDown(minecraft.getWindow().getWindow());
            int veinSize = ClientSettings.veinMineSize;
            if (veinActive != lastVeinMineActive || (veinActive && veinSize != lastVeinMineSize)) {
                lastVeinMineActive = veinActive;
                lastVeinMineSize = veinSize;
                if (minecraft.getConnection() != null) {
                    PacketDistributor.sendToServer(
                            new com.dianzhong.lunyi.network.VeinMineStatePayload(veinActive, veinSize));
                }
            }
            ScepterProjectionRenderer.tickRotate(minecraft);
            while (ModKeyMappings.DISMOUNT.consumeClick()) {
                if (minecraft.player.getVehicle() instanceof WheelchairEntity) {
                    PacketDistributor.sendToServer(DismountPayload.INSTANCE);
                }
            }
            while (ModKeyMappings.MUCHU_RADIAL.consumeClick()) {
                tryOpenMuchuRadial(minecraft);
            }
            ScepterTimeStatusCache.clientTick();
            if (net.neoforged.fml.ModList.get().isLoaded("jei")) {
                com.dianzhong.lunyi.compat.jei.AstralJeiSync.clientTick();
            }
            for (int i = PENDING_CHUNK_REFRESHES.size() - 1; i >= 0; i--) {
                DelayedRefresh entry = PENDING_CHUNK_REFRESHES.get(i);
                if (entry.ticksLeft() <= 1) {
                    applyChunkSectionRefresh(minecraft, entry.payload());
                    PENDING_CHUNK_REFRESHES.remove(i);
                } else {
                    PENDING_CHUNK_REFRESHES.set(i, new DelayedRefresh(entry.payload(), entry.ticksLeft() - 1));
                }
            }
        }

        @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.HIGHEST)
        static void onMuchuRadialKey(InputEvent.Key event) {
            if (event.getAction() != GLFW.GLFW_PRESS) {
                return;
            }
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.player == null || minecraft.screen != null) {
                return;
            }
            if (ClientSettings.isModeKey(event.getKey())) {
                if (tryOpenScepterModeRadial(minecraft)) {
                    return;
                }
            }
            if (ModKeyMappings.MUCHU_RADIAL.matches(event.getKey(), event.getScanCode())) {
                tryOpenMuchuRadial(minecraft);
            }
        }

        private static boolean tryOpenScepterModeRadial(Minecraft minecraft) {
            if (minecraft.player == null || minecraft.screen != null
                    || !com.dianzhong.lunyi.registry.ModItems.GOLDEN_SCEPTER.isBound()) {
                return false;
            }
            var scepter = com.dianzhong.lunyi.registry.ModItems.GOLDEN_SCEPTER.get();
            var main = minecraft.player.getMainHandItem();
            if (main.is(scepter)) {
                minecraft.setScreen(new ScepterModeRadialScreen(net.minecraft.world.InteractionHand.MAIN_HAND, main));
                return true;
            }
            var off = minecraft.player.getOffhandItem();
            if (off.is(scepter)) {
                minecraft.setScreen(new ScepterModeRadialScreen(net.minecraft.world.InteractionHand.OFF_HAND, off));
                return true;
            }
            return false;
        }

        private static boolean tryOpenMuchuRadial(Minecraft minecraft) {
            if (minecraft.player == null || minecraft.screen != null) {
                return false;
            }
            var main = minecraft.player.getMainHandItem();
            var off = minecraft.player.getOffhandItem();
            if (com.dianzhong.lunyi.registry.ModItems.GOLDEN_SCEPTER.isBound()) {
                var scepter = com.dianzhong.lunyi.registry.ModItems.GOLDEN_SCEPTER.get();
                if (main.is(scepter)) {
                    while (ModKeyMappings.MUCHU_RADIAL.consumeClick()) {}
                    openScepterToolWheel(minecraft, net.minecraft.world.InteractionHand.MAIN_HAND, main);
                    return true;
                }
                if (off.is(scepter)) {
                    while (ModKeyMappings.MUCHU_RADIAL.consumeClick()) {}
                    openScepterToolWheel(minecraft, net.minecraft.world.InteractionHand.OFF_HAND, off);
                    return true;
                }
            }
            if (com.dianzhong.lunyi.registry.ModItems.MUCHU.isBound()) {
                var muchu = com.dianzhong.lunyi.registry.ModItems.MUCHU.get();
                if (main.is(muchu)) {
                    while (ModKeyMappings.MUCHU_RADIAL.consumeClick()) {}
                    minecraft.setScreen(new MuchuRadialScreen(net.minecraft.world.InteractionHand.MAIN_HAND, main));
                    return true;
                }
                if (off.is(muchu)) {
                    while (ModKeyMappings.MUCHU_RADIAL.consumeClick()) {}
                    minecraft.setScreen(new MuchuRadialScreen(net.minecraft.world.InteractionHand.OFF_HAND, off));
                    return true;
                }
            }
            if (com.dianzhong.lunyi.registry.ModItems.YAORI.isBound()) {
                var yaori = com.dianzhong.lunyi.registry.ModItems.YAORI.get();
                if (main.is(yaori)) {
                    while (ModKeyMappings.MUCHU_RADIAL.consumeClick()) {}
                    minecraft.setScreen(new YaoriRadialScreen(net.minecraft.world.InteractionHand.MAIN_HAND, main));
                    return true;
                }
                if (off.is(yaori)) {
                    while (ModKeyMappings.MUCHU_RADIAL.consumeClick()) {}
                    minecraft.setScreen(new YaoriRadialScreen(net.minecraft.world.InteractionHand.OFF_HAND, off));
                    return true;
                }
            }
            return false;
        }

        private static void openScepterToolWheel(Minecraft minecraft, net.minecraft.world.InteractionHand hand,
                                                 net.minecraft.world.item.ItemStack stack) {
            var s = com.dianzhong.lunyi.item.GoldenScepterItem.readSettings(stack);
            if (s.isToolMode()) {
                minecraft.setScreen(new ScepterToolRadialScreen(hand, stack));
            } else {
                minecraft.setScreen(new ScepterCreationRadialScreen(hand, stack));
            }
        }

        @SubscribeEvent
        static void onClientLoggingOut(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) {
            AstralGlobeRenderer.clear();
            com.dianzhong.lunyi.block.AstralResearchData.clearClientState();
            PrismRenderer.clear();
            ArmillaryRenderer.clear();
            PrismSky.clear();
            ScepterStructureCache.clear();
            ScepterSpaceCache.clear();
            ScepterProjectionRenderer.clear();
            BuilderProjection.clear();
            ScepterTimeStatusCache.clear();
            lastVeinMineActive = false;
            lastVeinMineSize = -1;
            VeinMineOverlay.clear();
            com.dianzhong.lunyi.network.ScepterDestructionUndoInfoPayload.clearClient();
            if (net.neoforged.fml.ModList.get().isLoaded("jei")) {
                com.dianzhong.lunyi.compat.jei.AstralJeiSync.clear();
            }
            PENDING_CHUNK_REFRESHES.clear();
        }

        /** 破坏权能选点射线检测上限（忽略手长，全视距准星所指即所选）。 */
        static final double DESTRUCTION_PICK_RANGE = 512.0D;

        /**
         * 1. 破坏 / 时间 / 空间权能左键/右键（忽略手长，跟随显示摄像机，兼容 Tweakeroo 灵魂出鞘）；
         * 2. Alt + 左键方块（手持暮初/权柄工具模式且开启精准采集）：强制挖掘目标方块并保存其 NBT 掉落；
         * 3. Alt + 右键轮椅：打开样板仓界面。
         */
        @SubscribeEvent
        static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.player == null || minecraft.screen != null) {
                return;
            }

            if (com.dianzhong.lunyi.registry.ModItems.GOLDEN_SCEPTER.isBound()
                    && (event.isAttack() || event.isUseItem())) {
                var item = com.dianzhong.lunyi.registry.ModItems.GOLDEN_SCEPTER.get();
                var hand = event.isAttack() ? net.minecraft.world.InteractionHand.MAIN_HAND : event.getHand();
                if (event.isAttack() && !minecraft.player.getMainHandItem().is(item) && minecraft.player.getOffhandItem().is(item)) {
                    var auth = com.dianzhong.lunyi.item.GoldenScepterItem.readCreationSettings(minecraft.player.getOffhandItem()).activeAuthority();
                    if (auth == com.dianzhong.lunyi.item.GoldenScepterItem.CreationAuthority.SPACE
                            || auth == com.dianzhong.lunyi.item.GoldenScepterItem.CreationAuthority.TIME) {
                        hand = net.minecraft.world.InteractionHand.OFF_HAND;
                    }
                }
                var held = minecraft.player.getItemInHand(hand);
                if (held.is(item)) {
                    var s = com.dianzhong.lunyi.item.GoldenScepterItem.readSettings(held);
                    var cs = com.dianzhong.lunyi.item.GoldenScepterItem.readCreationSettings(held);
                    if (!s.isToolMode()) {
                        boolean offhand = hand == net.minecraft.world.InteractionHand.OFF_HAND;
                        boolean shift = isShiftHeld(minecraft);
                        if (handleRegionAuthorityClick(minecraft, event.isAttack(), offhand, cs.activeAuthority(), shift)) {
                            minecraft.player.swing(hand);
                            event.setSwingHand(false);
                            event.setCanceled(true);
                            return;
                        }
                    }
                }
            }

            long window = minecraft.getWindow().getWindow();
            boolean alt = net.minecraft.client.gui.screens.Screen.hasAltDown()
                    || org.lwjgl.glfw.GLFW.glfwGetKey(window, GLFW.GLFW_KEY_LEFT_ALT) == GLFW.GLFW_PRESS
                    || org.lwjgl.glfw.GLFW.glfwGetKey(window, GLFW.GLFW_KEY_RIGHT_ALT) == GLFW.GLFW_PRESS;
            if (!alt) {
                return;
            }

            if (event.isAttack()) {
                var mainHand = minecraft.player.getMainHandItem();
                boolean canForceMine = (mainHand.is(com.dianzhong.lunyi.registry.ModItems.MUCHU.get())
                        && com.dianzhong.lunyi.item.MuchuPickaxe.readSettings(mainHand).silkTouch())
                        || (com.dianzhong.lunyi.registry.ModItems.GOLDEN_SCEPTER.isBound()
                        && mainHand.is(com.dianzhong.lunyi.registry.ModItems.GOLDEN_SCEPTER.get())
                        && com.dianzhong.lunyi.item.GoldenScepterItem.readSettings(mainHand).isToolMode()
                        && com.dianzhong.lunyi.item.GoldenScepterItem.readSettings(mainHand).silkTouch());
                if (canForceMine
                        && minecraft.hitResult instanceof net.minecraft.world.phys.BlockHitResult blockHit
                        && blockHit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK) {
                    PacketDistributor.sendToServer(
                            new com.dianzhong.lunyi.network.MuchuForceMinePayload(blockHit.getBlockPos()));
                    minecraft.player.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
                    event.setSwingHand(false);
                    event.setCanceled(true);
                }
                return;
            }

            if (minecraft.hitResult instanceof net.minecraft.world.phys.EntityHitResult hit
                    && hit.getEntity() instanceof WheelchairEntity wheelchair) {
                PacketDistributor.sendToServer(
                        new com.dianzhong.lunyi.network.OpenPatternStorePayload(wheelchair.getId()));
                event.setCanceled(true);
            }
        }

        /**
         * 沿着当前显示摄像机（兼容 Tweakeroo 灵魂出鞘 / 自由视角 / 第一第三人称）的视线发射最远 512 格射线选点。
         */
        @org.jetbrains.annotations.Nullable
        static net.minecraft.world.phys.BlockHitResult pickDestructionBlock(Minecraft minecraft) {
            if (minecraft.level == null || minecraft.player == null) return null;
            net.minecraft.client.Camera camera = minecraft.gameRenderer.getMainCamera();
            net.minecraft.world.entity.Entity camEntity =
                    minecraft.getCameraEntity() != null ? minecraft.getCameraEntity() : minecraft.player;
            net.minecraft.world.phys.Vec3 start = camera.getPosition();
            org.joml.Vector3f look = camera.getLookVector();
            net.minecraft.world.phys.Vec3 end = start.add(
                    look.x() * DESTRUCTION_PICK_RANGE,
                    look.y() * DESTRUCTION_PICK_RANGE,
                    look.z() * DESTRUCTION_PICK_RANGE);
            var hit = minecraft.level.clip(new net.minecraft.world.level.ClipContext(
                    start, end,
                    net.minecraft.world.level.ClipContext.Block.OUTLINE,
                    net.minecraft.world.level.ClipContext.Fluid.NONE,
                    camEntity));
            if (hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK) {
                return hit;
            }
            return null;
        }

        /** 根据当前显示摄像机的朝向计算 6 向主方向（兼容 Tweakeroo 灵魂出鞘，不再跟随人物模型）。 */
        static net.minecraft.core.Direction resolveCameraFacing(Minecraft minecraft) {
            org.joml.Vector3f look = minecraft.gameRenderer.getMainCamera().getLookVector();
            return net.minecraft.core.Direction.getNearest(look.x(), look.y(), look.z());
        }

        private static boolean isAltHeld(Minecraft minecraft) {
            long window = minecraft.getWindow().getWindow();
            return net.minecraft.client.gui.screens.Screen.hasAltDown()
                    || GLFW.glfwGetKey(window, GLFW.GLFW_KEY_LEFT_ALT) == GLFW.GLFW_PRESS
                    || GLFW.glfwGetKey(window, GLFW.GLFW_KEY_RIGHT_ALT) == GLFW.GLFW_PRESS;
        }

        private static boolean isShiftHeld(Minecraft minecraft) {
            long window = minecraft.getWindow().getWindow();
            return (minecraft.player != null && minecraft.player.isShiftKeyDown())
                    || net.minecraft.client.gui.screens.Screen.hasShiftDown()
                    || GLFW.glfwGetKey(window, GLFW.GLFW_KEY_LEFT_SHIFT) == GLFW.GLFW_PRESS
                    || GLFW.glfwGetKey(window, GLFW.GLFW_KEY_RIGHT_SHIFT) == GLFW.GLFW_PRESS;
        }

        /** 沿显示摄像机视线查找指向的非玩家实体（最远 64 格，受方块遮挡限制，兼容灵魂出鞘）。 */
        @org.jetbrains.annotations.Nullable
        static net.minecraft.world.entity.Entity pickCameraEntity(Minecraft minecraft,
                                                                  @org.jetbrains.annotations.Nullable net.minecraft.world.phys.BlockHitResult blockHit) {
            if (minecraft.level == null || minecraft.player == null) return null;
            net.minecraft.client.Camera camera = minecraft.gameRenderer.getMainCamera();
            net.minecraft.world.entity.Entity camEntity =
                    minecraft.getCameraEntity() != null ? minecraft.getCameraEntity() : minecraft.player;
            net.minecraft.world.phys.Vec3 start = camera.getPosition();
            org.joml.Vector3f look = camera.getLookVector();
            double maxDist = 64.0D;
            if (blockHit != null) {
                maxDist = Math.min(maxDist, start.distanceTo(blockHit.getLocation()));
            }
            net.minecraft.world.phys.Vec3 end = start.add(look.x() * maxDist, look.y() * maxDist, look.z() * maxDist);
            net.minecraft.world.phys.AABB searchBox = new net.minecraft.world.phys.AABB(start, end).inflate(1.0D);
            var hit = net.minecraft.world.entity.projectile.ProjectileUtil.getEntityHitResult(
                    minecraft.level, camEntity, start, end, searchBox,
                    e -> e != minecraft.player && e != camEntity && e.isAlive() && !e.isSpectator() && e.isPickable());
            return hit != null ? hit.getEntity() : null;
        }

        /**
         * 统一处理破坏 / 时间 / 空间三大选区权能的左键/右键交互（返回 true 表示已消费并屏蔽原版动作）。
         */
        private static boolean handleRegionAuthorityClick(Minecraft minecraft, boolean isLeftClick, boolean offhand,
                                                          com.dianzhong.lunyi.item.GoldenScepterItem.CreationAuthority auth,
                                                          boolean shift) {
            switch (auth) {
                case CREATION -> {
                    if (isLeftClick) return false;
                    var hit = pickDestructionBlock(minecraft);
                    if (hit != null) ScepterProjectionRenderer.place(minecraft, offhand, hit);
                    return true;
                }
                case DESTRUCTION -> {
                    if (isLeftClick) {
                        var hit = pickDestructionBlock(minecraft);
                        if (hit != null) {
                            PacketDistributor.sendToServer(
                                    com.dianzhong.lunyi.network.ScepterDestructionActionPayload.setPos1(offhand, hit.getBlockPos()));
                        }
                        return true;
                    }
                    if (!shift) {
                        var hit = pickDestructionBlock(minecraft);
                        if (hit != null) {
                            PacketDistributor.sendToServer(
                                    com.dianzhong.lunyi.network.ScepterDestructionActionPayload.setPos2(offhand, hit.getBlockPos()));
                            return true;
                        }
                    }
                    return false;
                }
                case TIME -> {
                    var blockHit = pickDestructionBlock(minecraft);
                    if (shift) {
                        if (isLeftClick && isAltHeld(minecraft)) {
                            PacketDistributor.sendToServer(
                                    com.dianzhong.lunyi.network.ScepterTimeActionPayload.cancelAll(offhand));
                            return true;
                        }
                        var entity = pickCameraEntity(minecraft, blockHit);
                        java.util.UUID entityId = entity != null ? entity.getUUID() : null;
                        net.minecraft.core.BlockPos pos = blockHit != null ? blockHit.getBlockPos() : null;
                        if (isLeftClick) {
                            PacketDistributor.sendToServer(
                                    com.dianzhong.lunyi.network.ScepterTimeActionPayload.shiftLeftClick(offhand, entityId, pos));
                        } else {
                            PacketDistributor.sendToServer(
                                    com.dianzhong.lunyi.network.ScepterTimeActionPayload.shiftRightClick(offhand, entityId, pos));
                        }
                        return true;
                    }
                    if (isLeftClick) {
                        if (blockHit != null) {
                            PacketDistributor.sendToServer(
                                    com.dianzhong.lunyi.network.ScepterTimeActionPayload.setPos1(offhand, blockHit.getBlockPos()));
                        }
                        return true;
                    }
                    if (blockHit != null) {
                        PacketDistributor.sendToServer(
                                com.dianzhong.lunyi.network.ScepterTimeActionPayload.setPos2(offhand, blockHit.getBlockPos()));
                        return true;
                    }
                    return false;
                }
                case SPACE -> {
                    var blockHit = pickDestructionBlock(minecraft);
                    if (isLeftClick) {
                        if (blockHit != null) {
                            PacketDistributor.sendToServer(
                                    com.dianzhong.lunyi.network.ScepterSpaceActionPayload.setPos1(offhand, blockHit.getBlockPos()));
                        }
                        return true;
                    }
                    if (blockHit != null) {
                        if (shift) {
                            ScepterProjectionRenderer.place(minecraft, offhand, blockHit);
                        } else {
                            PacketDistributor.sendToServer(
                                    com.dianzhong.lunyi.network.ScepterSpaceActionPayload.setPos2(offhand, blockHit.getBlockPos()));
                        }
                        return true;
                    }
                    return false;
                }
                default -> {
                    return false;
                }
            }
        }

        /**
         * 适配 Tweakeroo 灵魂出鞘（Free Camera）：自由摄像机开启时原版交互事件会被拦截，
         * 在底层鼠标按下事件中直接沿显示摄像机射线完成破坏 / 时间 / 空间权能的左右键操作。
         */
        @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.HIGH)
        static void onFreeCamMouseButton(InputEvent.MouseButton.Pre event) {
            if (event.getAction() != GLFW.GLFW_PRESS) return;
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.player == null || minecraft.screen != null) return;
            int btn = event.getButton();
            boolean middle = btn == GLFW.GLFW_MOUSE_BUTTON_MIDDLE;
            if (!middle && (minecraft.getCameraEntity() == null || minecraft.getCameraEntity() == minecraft.player)) return;
            if (!middle && btn != GLFW.GLFW_MOUSE_BUTTON_LEFT && btn != GLFW.GLFW_MOUSE_BUTTON_RIGHT) return;
            if (!com.dianzhong.lunyi.registry.ModItems.GOLDEN_SCEPTER.isBound()) return;
            var item = com.dianzhong.lunyi.registry.ModItems.GOLDEN_SCEPTER.get();
            boolean offhand = false;
            var held = minecraft.player.getMainHandItem();
            if (!held.is(item)) {
                held = minecraft.player.getOffhandItem();
                if (!held.is(item)) return;
                offhand = true;
            }
            var s = com.dianzhong.lunyi.item.GoldenScepterItem.readSettings(held);
            if (s.isToolMode()) return;
            var cs = com.dianzhong.lunyi.item.GoldenScepterItem.readCreationSettings(held);
            if (middle) {
                if (ScepterSelectionRenderer.pickTarget(minecraft, held, cs.activeAuthority(), offhand)) {
                    event.setCanceled(true);
                }
                return;
            }
            boolean shift = isShiftHeld(minecraft);
            if (handleRegionAuthorityClick(minecraft, btn == GLFW.GLFW_MOUSE_BUTTON_LEFT, offhand, cs.activeAuthority(), shift)) {
                event.setCanceled(true);
            }
        }

        /**
         * 破坏 / 时间 / 空间权能 · Alt + 滚轮沿显示摄像机面向方向微调选区距离（±1），Shift + Alt + 滚轮每次增减 50 格。
         */
        @SubscribeEvent
        static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
            double dy = event.getScrollDeltaY();
            if (dy == 0.0) return;
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.player == null || minecraft.screen != null
                    || !com.dianzhong.lunyi.registry.ModItems.GOLDEN_SCEPTER.isBound()) {
                return;
            }
            long window = minecraft.getWindow().getWindow();
            boolean alt = net.minecraft.client.gui.screens.Screen.hasAltDown()
                    || GLFW.glfwGetKey(window, GLFW.GLFW_KEY_LEFT_ALT) == GLFW.GLFW_PRESS
                    || GLFW.glfwGetKey(window, GLFW.GLFW_KEY_RIGHT_ALT) == GLFW.GLFW_PRESS;
            if (!alt) return;

            var item = com.dianzhong.lunyi.registry.ModItems.GOLDEN_SCEPTER.get();
            boolean offhand = false;
            var stack = minecraft.player.getMainHandItem();
            if (!stack.is(item)) {
                stack = minecraft.player.getOffhandItem();
                if (!stack.is(item)) return;
                offhand = true;
            }
            var s = com.dianzhong.lunyi.item.GoldenScepterItem.readSettings(stack);
            if (s.isToolMode()) return;
            var auth = com.dianzhong.lunyi.item.GoldenScepterItem.readCreationSettings(stack).activeAuthority();
            boolean shift = isShiftHeld(minecraft);
            int step = (dy > 0.0 ? 1 : -1) * (shift ? 50 : 1);
            net.minecraft.core.Direction facing = resolveCameraFacing(minecraft);

            switch (auth) {
                case DESTRUCTION -> {
                    PacketDistributor.sendToServer(
                            com.dianzhong.lunyi.network.ScepterDestructionActionPayload.expand(offhand, facing, step));
                    event.setCanceled(true);
                }
                case TIME -> {
                    PacketDistributor.sendToServer(
                            com.dianzhong.lunyi.network.ScepterTimeActionPayload.expand(offhand, facing, step));
                    event.setCanceled(true);
                }
                case SPACE -> {
                    PacketDistributor.sendToServer(
                            com.dianzhong.lunyi.network.ScepterSpaceActionPayload.expand(offhand, facing, step));
                    event.setCanceled(true);
                }
                default -> {
                }
            }
        }

        /** 连按 F8 的时间戳（1 秒内三下打开设置，固定键，不可改）。 */
        private static final long[] F8_TAPS = new long[3];
        private static int f8Count = 0;
        private static final long F8_WINDOW_MS = 1000L;

        /** 双击飞行键的时间窗（毫秒）。 */
        private static long lastFlightKeyTime = 0L;
        private static final long DOUBLE_TAP_MS = 350L;

        /**
         * 全局按键：
         * 1. 两个菜单键**同时按住**（不分先后）打开设置界面；
         * 2. 双击飞行键切换飞行。
         */
        @SubscribeEvent
        static void onGlobalKeyInput(InputEvent.Key event) {
            if (event.getAction() != GLFW.GLFW_PRESS) {
                return;
            }
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.player == null || minecraft.screen != null) {
                return;
            }

            // 固定应急快捷键：1 秒内连按三下 F8 打开设置界面（不可更改）
            if (event.getKey() == GLFW.GLFW_KEY_F8) {
                long nowF8 = System.currentTimeMillis();
                if (f8Count == 0 || nowF8 - F8_TAPS[0] > F8_WINDOW_MS) {
                    f8Count = 0;
                }
                if (f8Count < F8_TAPS.length) {
                    F8_TAPS[f8Count] = nowF8;
                }
                f8Count++;
                if (f8Count >= F8_TAPS.length) {
                    f8Count = 0;
                    try {
                        ae2lunyi.LOGGER.info("Opening wheelchair config screen (triple F8)");
                        minecraft.setScreen(new WheelchairConfigScreen(minecraft.screen));
                    } catch (Throwable t) {
                        ae2lunyi.LOGGER.error("Failed to open wheelchair config screen via F8", t);
                    }
                }
                return;
            }


            long window = minecraft.getWindow().getWindow();
            if (ClientSettings.menuKeyL > 0 && ClientSettings.menuKeyC > 0
                    && GLFW.glfwGetKey(window, ClientSettings.menuKeyL) == GLFW.GLFW_PRESS
                    && GLFW.glfwGetKey(window, ClientSettings.menuKeyC) == GLFW.GLFW_PRESS) {
                try {
                    ae2lunyi.LOGGER.info("Opening wheelchair config screen");
                    minecraft.setScreen(new WheelchairConfigScreen());
                } catch (Throwable t) {
                    ae2lunyi.LOGGER.error("Failed to open wheelchair config screen", t);
                }
                return;
            }

            if (event.getKey() == ClientSettings.scepterRotateKey && ScepterProjectionRenderer.rotate(minecraft)) return;
            if (event.getKey() == ClientSettings.scepterExecuteKey
                    && com.dianzhong.lunyi.registry.ModItems.GOLDEN_SCEPTER.isBound()) {
                var item = com.dianzhong.lunyi.registry.ModItems.GOLDEN_SCEPTER.get();
                boolean offhand = false;
                var held = minecraft.player.getMainHandItem();
                if (!held.is(item)) {
                    held = minecraft.player.getOffhandItem();
                    if (held.is(item)) {
                        offhand = true;
                    } else {
                        held = net.minecraft.world.item.ItemStack.EMPTY;
                    }
                }
                if (!held.isEmpty() && !com.dianzhong.lunyi.item.GoldenScepterItem.readSettings(held).isToolMode()) {
                    var authority = com.dianzhong.lunyi.item.GoldenScepterItem.readCreationSettings(held).activeAuthority();
                    if (authority == com.dianzhong.lunyi.item.GoldenScepterItem.CreationAuthority.SPACE) {
                        var region = com.dianzhong.lunyi.item.GoldenScepterItem.readSpaceSettings(held);
                        if (region.hasFullSelection() && region.pos1().dimension().equals(minecraft.level.dimension())) {
                            minecraft.setScreen(new SpaceCaptureNameScreen(offhand, region));
                        } else {
                            minecraft.player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                                    "message.ae2_lunyi.scepter.space_no_selection"), true);
                        }
                        return;
                    }
                    var camHit = pickDestructionBlock(minecraft);
                    if (authority == com.dianzhong.lunyi.item.GoldenScepterItem.CreationAuthority.CREATION) {
                        if (camHit != null) ScepterProjectionRenderer.place(minecraft, offhand, camHit);
                        return;
                    }
                    net.minecraft.core.BlockPos target = camHit != null ? camHit.getBlockPos() : null;
                    boolean sneaking = net.minecraft.client.gui.screens.Screen.hasShiftDown()
                            || minecraft.player.isShiftKeyDown();
                    PacketDistributor.sendToServer(
                            com.dianzhong.lunyi.network.ScepterExecutePayload.of(offhand, target, sneaking));
                    return;
                }
            }

            if (event.getKey() == ClientSettings.flightToggleKey
                    && minecraft.player.getVehicle() instanceof WheelchairEntity) {
                long now = System.currentTimeMillis();
                if (now - lastFlightKeyTime <= DOUBLE_TAP_MS) {
                    PacketDistributor.sendToServer(
                            com.dianzhong.lunyi.network.ToggleFlightPayload.INSTANCE);
                    lastFlightKeyTime = 0L;
                } else {
                    lastFlightKeyTime = now;
                }
            }
        }

        /**
         * 骑在轮椅上按 E：直接打开 AE2 终端。
         * <p>
         * 不能在 {@link ClientTickEvent} 里用 {@code consumeClick()} —— 那时
         * {@code Minecraft#handleKeybinds()} 早就把这次点击消耗掉了（背包都已经弹出来）。
         * 所以在这一层拦：按键按下、人在轮椅上、按的是"打开背包"那个键，就发包并取消事件，
         * 这样背包不会跟着弹出来。用 keyInventory 比较而不是写死 E，玩家改键也能用。
         */
        @SubscribeEvent
        static void onKeyInput(InputEvent.Key event) {
            if (event.getAction() != GLFW.GLFW_PRESS) {
                return;
            }
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.player == null || minecraft.screen != null) {
                return;
            }
            if (!(minecraft.player.getVehicle() instanceof WheelchairEntity)) {
                return;
            }
            if (!ClientSettings.inventoryKeyOpensTerminal) {
                return;
            }
            if (minecraft.options.keyInventory.matches(event.getKey(), event.getScanCode())) {
                // InputEvent.Key 在 1.21 里不能取消，所以背包可能先弹一下；
                // 但服务端立刻回一个打开终端的包，客户端会把屏幕换成终端，观感上就是闪一下。
                PacketDistributor.sendToServer(OpenTerminalPayload.INSTANCE);
            }
        }
    }

    /** Alt + 右键轮椅合成核心：把背包里的样板全部上传（Alt 只能在客户端读到）。 */
    @SubscribeEvent
    static void onRightClickCore(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock event) {
        if (!event.getLevel().isClientSide()) {
            return;
        }
        if (!net.minecraft.client.gui.screens.Screen.hasAltDown()) {
            return;
        }
        var state = event.getLevel().getBlockState(event.getPos());
        if (!(state.getBlock() instanceof com.dianzhong.lunyi.block.WheelchairCpuBlock)) {
            return;
        }
        PacketDistributor.sendToServer(
                new com.dianzhong.lunyi.network.UploadPatternsPayload(event.getPos()));
        event.setCanceled(true);
        event.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS);
    }
}
