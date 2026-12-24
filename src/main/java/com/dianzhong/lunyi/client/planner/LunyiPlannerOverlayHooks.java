package com.dianzhong.lunyi.client.planner;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.client.ClientSettings;
import com.dianzhong.lunyi.compat.ae2.Ae2Compat;
import com.dianzhong.lunyi.compat.ae2.planner.HugeCount;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.jetbrains.annotations.Nullable;

/**
 * 客户端规划器路由挂钩：当玩家在 AE2 终端点击下单打开 {@code CraftAmountScreen} 且启用了轮椅规划器界面时，
 * 在 {@code CraftAmountScreen} 任何一帧渲染前无缝切换至 {@link LunyiAmountScreen}。
 * <p>
 * 由于 AE2 的 {@code CraftAmountMenu#whatToCraft} 通过 {@code GuiDataSyncPacket} 异步到达（可能滞后 1~2 帧），
 * 本挂钩在 {@link ScreenEvent.Opening} / {@link ScreenEvent.Init.Post} / {@link ClientTickEvent.Pre} 阶段即时检测并切换，
 * 并在 {@link ScreenEvent.Render.Pre} 中阻止原版数量界面渲染（等待同步期间仅绘制半透明遮罩，超时 1.5s 后自动回退），
 * 彻底消除原版数量规划页面闪现的问题。
 * <p>
 * 外层类不直接引用任何 AE2 类型，所有对 {@code CraftAmountScreen} 的访问都隔离在内部类 {@link Ae2Bridge} 中。
 */
@EventBusSubscriber(modid = ae2lunyi.MODID, value = Dist.CLIENT)
public final class LunyiPlannerOverlayHooks {
    private static final long SYNC_SUPPRESS_TIMEOUT_MS = 1500L;

    private LunyiPlannerOverlayHooks() {}

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    static void onOpening(ScreenEvent.Opening event) {
        if (!Ae2Compat.isAvailable()) return;
        Ae2Bridge.onOpening(event);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    static void onInitPost(ScreenEvent.Init.Post event) {
        if (!Ae2Compat.isAvailable()) return;
        Ae2Bridge.onInitPost(event);
    }

    @SubscribeEvent
    static void onClientTickPre(ClientTickEvent.Pre event) {
        if (!Ae2Compat.isAvailable()) return;
        Ae2Bridge.onClientTickPre();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    static void onRenderPre(ScreenEvent.Render.Pre event) {
        if (!Ae2Compat.isAvailable()) return;
        Ae2Bridge.onRenderPre(event);
    }

    private static final class Ae2Bridge {
        private static @Nullable Screen lastObservedScreen;
        private static long observedAtMs;
        private static boolean alreadyAutoRoutedForScreen;

        private static void observeScreen(@Nullable Screen screen) {
            if (screen != lastObservedScreen) {
                lastObservedScreen = screen;
                observedAtMs = Util.getMillis();
                alreadyAutoRoutedForScreen = false;
            }
        }

        private static void onOpening(ScreenEvent.Opening event) {
            Screen next = event.getNewScreen();
            observeScreen(next);
            if (!(next instanceof appeng.client.gui.me.crafting.CraftAmountScreen amountScreen)) {
                return;
            }
            if (!ClientSettings.isLunyiPlannerEnabled() || alreadyAutoRoutedForScreen) {
                return;
            }
            appeng.api.stacks.GenericStack what = amountScreen.getMenu().getWhatToCraft();
            if (what != null && what.what() != null) {
                alreadyAutoRoutedForScreen = true;
                long initial = Math.max(1L, what.amount());
                event.setNewScreen(LunyiPlannerClientHooks.createAmountScreen(
                        what.what(), HugeCount.of(initial), null));
            }
        }

        private static void onInitPost(ScreenEvent.Init.Post event) {
            Screen screen = event.getScreen();
            observeScreen(screen);
            if (screen instanceof appeng.client.gui.me.crafting.CraftAmountScreen amountScreen) {
                tryRoute(amountScreen);
            }
        }

        private static void onClientTickPre() {
            Screen screen = Minecraft.getInstance().screen;
            if (screen instanceof appeng.client.gui.me.crafting.CraftAmountScreen amountScreen) {
                observeScreen(screen);
                tryRoute(amountScreen);
            }
        }

        private static void onRenderPre(ScreenEvent.Render.Pre event) {
            Screen screen = event.getScreen();
            if (!(screen instanceof appeng.client.gui.me.crafting.CraftAmountScreen amountScreen)) {
                return;
            }
            if (!ClientSettings.isLunyiPlannerEnabled()) {
                return;
            }
            observeScreen(screen);
            if (tryRoute(amountScreen)) {
                event.setCanceled(true);
                Screen current = Minecraft.getInstance().screen;
                if (current instanceof LunyiAmountScreen lunyi) {
                    lunyi.render(event.getGuiGraphics(), event.getMouseX(), event.getMouseY(), event.getPartialTick());
                }
                return;
            }
            // 等待 AE2 GuiDataSyncPacket 同步 whatToCraft 期间，阻止原版 CraftAmountScreen 闪现
            if (!alreadyAutoRoutedForScreen && Util.getMillis() - observedAtMs < SYNC_SUPPRESS_TIMEOUT_MS) {
                event.setCanceled(true);
                event.getGuiGraphics().fill(0, 0, screen.width, screen.height, LunyiPlannerPalette.backdropDim());
            }
        }

        private static boolean tryRoute(appeng.client.gui.me.crafting.CraftAmountScreen amountScreen) {
            if (alreadyAutoRoutedForScreen || !ClientSettings.isLunyiPlannerEnabled()) {
                return false;
            }
            appeng.api.stacks.GenericStack what = amountScreen.getMenu().getWhatToCraft();
            if (what == null || what.what() == null) {
                return false;
            }
            alreadyAutoRoutedForScreen = true;
            long initial = Math.max(1L, what.amount());
            LunyiPlannerClientHooks.openAmountScreen(what.what(), HugeCount.of(initial), null);
            return true;
        }
    }
}
