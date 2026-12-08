package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.entity.WheelchairEntity;
import com.dianzhong.lunyi.network.DismountPayload;
import com.dianzhong.lunyi.network.OpenTerminalPayload;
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

    /** 模型层、渲染器、按键，都是 mod 总线事件。 */
    @EventBusSubscriber(modid = ae2lunyi.MODID, value = Dist.CLIENT)
    public static final class ModBus {
        private ModBus() {}

        @SubscribeEvent
        static void onRegisterLayerDefinitions(EntityRenderersEvent.RegisterLayerDefinitions event) {
            event.registerLayerDefinition(WheelchairModel.LAYER_LOCATION, WheelchairModel::createBodyLayer);
        }

        @SubscribeEvent
        static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
            event.registerEntityRenderer(ModEntities.WHEELCHAIR.get(), WheelchairRenderer::new);
        }

        @SubscribeEvent
        static void onClientSetup(net.neoforged.fml.event.lifecycle.FMLClientSetupEvent event) {
            ClientSettings.load();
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
        }

        @SubscribeEvent
        static void onRegisterClientExtensions(
                net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent event) {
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
        }

        @SubscribeEvent
        static void onModifyBakingResult(net.neoforged.neoforge.client.event.ModelEvent.ModifyBakingResult event) {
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
        }

        /** 注册轮椅自己的 AE2 终端界面（装了 AE2 才有意义）。 */
        @SubscribeEvent
        static void onRegisterMenuScreens(net.neoforged.neoforge.client.event.RegisterMenuScreensEvent event) {
            // 样板仓：普通容器界面
            event.register(com.dianzhong.lunyi.registry.ModMenus.PATTERN_STORE.get(),
                    com.dianzhong.lunyi.compat.ae2.PatternStoreScreen::new);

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
        static void onClientTick(ClientTickEvent.Post event) {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.player == null) {
                return;
            }
            while (ModKeyMappings.DISMOUNT.consumeClick()) {
                if (minecraft.player.getVehicle() instanceof WheelchairEntity) {
                    PacketDistributor.sendToServer(DismountPayload.INSTANCE);
                }
            }
            while (ModKeyMappings.MUCHU_RADIAL.consumeClick()) {
                tryOpenMuchuRadial(minecraft);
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
            if (ModKeyMappings.MUCHU_RADIAL.matches(event.getKey(), event.getScanCode())) {
                tryOpenMuchuRadial(minecraft);
            }
        }

        private static boolean tryOpenMuchuRadial(Minecraft minecraft) {
            if (minecraft.player == null || minecraft.screen != null) {
                return false;
            }
            var main = minecraft.player.getMainHandItem();
            var off = minecraft.player.getOffhandItem();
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

        /**
         * 1. Alt + 左键方块（手持暮初且开启精准采集）：强制挖掘目标方块并保存其 NBT 掉落；
         * 2. Alt + 右键轮椅：打开样板仓界面。
         */
        @SubscribeEvent
        static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.player == null || minecraft.screen != null) {
                return;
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
                if (mainHand.is(com.dianzhong.lunyi.registry.ModItems.MUCHU.get())
                        && com.dianzhong.lunyi.item.MuchuPickaxe.readSettings(mainHand).silkTouch()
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
            if (GLFW.glfwGetKey(window, ClientSettings.menuKeyL) == GLFW.GLFW_PRESS
                    && GLFW.glfwGetKey(window, ClientSettings.menuKeyC) == GLFW.GLFW_PRESS) {
                try {
                    ae2lunyi.LOGGER.info("Opening wheelchair config screen");
                    minecraft.setScreen(new WheelchairConfigScreen());
                } catch (Throwable t) {
                    ae2lunyi.LOGGER.error("Failed to open wheelchair config screen", t);
                }
                return;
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
