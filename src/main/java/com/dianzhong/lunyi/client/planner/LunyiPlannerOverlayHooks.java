package com.dianzhong.lunyi.client.planner;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.client.ClientSettings;
import com.dianzhong.lunyi.compat.ae2.Ae2Compat;
import com.dianzhong.lunyi.compat.ae2.LunyiCraftAmountMenu;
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
 * 客户端规划器路由挂钩：当玩家在 AE2 终端点击下单打开 {@code CraftAmountScreen}、启用了轮椅规划器界面、
 * 且当前 ME 网络中存在轮椅合成核心或已成型的星渊仪时，在 {@code CraftAmountScreen} 任何一帧渲染前无缝切换至
 * {@link LunyiAmountScreen}；若网络中不存在轮椅合成核心或星渊仪，则不接管，放行给原版 AE2 或其他模组的规划与下单页面。
 * <p>
 * 由于 AE2 的 {@code CraftAmountMenu} 同步数据通过 {@code GuiDataSyncPacket} 异步到达（可能滞后 1~2 帧），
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

    enum RouteDecision {
        /** 等待服务端同步网络宿主状态或目标物品。 */
        WAIT,
        /** 当前网络不满足接管条件（无轮椅合成核心且无星渊仪）或已关闭接管，放行给原版/其他模组页面。 */
        PASS_THROUGH,
        /** 满足接管条件，切换至轮椅规划器。 */
        OPEN_LUNYI
    }

    static RouteDecision decideRoute(
            boolean lunyiPlannerEnabled,
            boolean alreadyAutoRouted,
            int takeoverState,
            boolean hasTarget
    ) {
        return decideRoute(lunyiPlannerEnabled, alreadyAutoRouted, takeoverState, hasTarget, false);
    }

    static RouteDecision decideRoute(
            boolean lunyiPlannerEnabled,
            boolean alreadyAutoRouted,
            int takeoverState,
            boolean hasTarget,
            boolean directAutoCraft
    ) {
        if (!lunyiPlannerEnabled || alreadyAutoRouted) {
            return RouteDecision.PASS_THROUGH;
        }
        if (takeoverState == LunyiCraftAmountMenu.TAKEOVER_PENDING) {
            return RouteDecision.WAIT;
        }
        if (takeoverState != LunyiCraftAmountMenu.TAKEOVER_ALLOWED) {
            return RouteDecision.PASS_THROUGH;
        }
        if (directAutoCraft) {
            // 补全下单由服务端直接推送 LunyiPlanSnapshotPayload 打开规划确认页，
            // 等待快照期间保持遮罩而不切到数量输入页，避免界面闪现。
            return RouteDecision.WAIT;
        }
        return hasTarget ? RouteDecision.OPEN_LUNYI : RouteDecision.WAIT;
    }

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
    static void onClosing(ScreenEvent.Closing event) {
        if (!Ae2Compat.isAvailable()) return;
        Ae2Bridge.onClosing(event);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    static void onClientTickPre(ClientTickEvent.Pre event) {
        if (!Ae2Compat.isAvailable()) return;
        Ae2Bridge.onClientTick();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    static void onClientTickPost(ClientTickEvent.Post event) {
        if (!Ae2Compat.isAvailable()) return;
        Ae2Bridge.onClientTick();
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
        private static boolean routeScheduledForScreen;

        private static void observeScreen(@Nullable Screen screen) {
            if (screen != lastObservedScreen) {
                lastObservedScreen = screen;
                observedAtMs = Util.getMillis();
                alreadyAutoRoutedForScreen = false;
                routeScheduledForScreen = false;
            }
        }

        private static int takeoverStateOf(appeng.client.gui.me.crafting.CraftAmountScreen amountScreen) {
            return amountScreen.getMenu() instanceof LunyiCraftAmountMenu lunyiMenu
                    ? lunyiMenu.ae2lunyi$plannerTakeoverState()
                    : LunyiCraftAmountMenu.TAKEOVER_DENIED;
        }

        private static boolean directAutoCraftOf(appeng.client.gui.me.crafting.CraftAmountScreen amountScreen) {
            return amountScreen.getMenu() instanceof LunyiCraftAmountMenu lunyiMenu
                    && lunyiMenu.ae2lunyi$isDirectAutoCraft();
        }

        private static void onOpening(ScreenEvent.Opening event) {
            Screen next = event.getNewScreen();
            observeScreen(next);
            if (!(next instanceof appeng.client.gui.me.crafting.CraftAmountScreen amountScreen)) {
                return;
            }
            appeng.api.stacks.GenericStack what = amountScreen.getMenu().getWhatToCraft();
            RouteDecision decision = decideRoute(
                    ClientSettings.isLunyiPlannerEnabled(),
                    alreadyAutoRoutedForScreen,
                    takeoverStateOf(amountScreen),
                    what != null && what.what() != null,
                    directAutoCraftOf(amountScreen)
            );
            if (decision == RouteDecision.PASS_THROUGH) {
                alreadyAutoRoutedForScreen = true;
            } else if (decision == RouteDecision.OPEN_LUNYI) {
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
                appeng.api.stacks.GenericStack what = amountScreen.getMenu().getWhatToCraft();
                RouteDecision decision = decideRoute(
                        ClientSettings.isLunyiPlannerEnabled(),
                        alreadyAutoRoutedForScreen,
                        takeoverStateOf(amountScreen),
                        what != null && what.what() != null,
                        directAutoCraftOf(amountScreen)
                );
                if (decision == RouteDecision.PASS_THROUGH) {
                    alreadyAutoRoutedForScreen = true;
                } else if (decision == RouteDecision.OPEN_LUNYI) {
                    scheduleRoute(amountScreen);
                }
            }
        }

        private static void onClosing(ScreenEvent.Closing event) {
            if (event.getScreen() == lastObservedScreen) {
                routeScheduledForScreen = false;
            }
        }

        private static void onClientTick() {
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
            appeng.api.stacks.GenericStack what = amountScreen.getMenu().getWhatToCraft();
            boolean directAutoCraft = directAutoCraftOf(amountScreen);
            RouteDecision decision = decideRoute(
                    ClientSettings.isLunyiPlannerEnabled(),
                    alreadyAutoRoutedForScreen,
                    takeoverStateOf(amountScreen),
                    what != null && what.what() != null,
                    directAutoCraft
            );
            if (decision == RouteDecision.PASS_THROUGH) {
                alreadyAutoRoutedForScreen = true;
                return;
            }
            if (decision == RouteDecision.OPEN_LUNYI) {
                // 不在 Render.Pre 内部直接调用 setScreen（避免渲染帧中 BufferUploader.reset() 与旧屏 Render.Post 冲突），
                // 先阻止原版数量页渲染并投递到主线程任务队列，在下一帧最开始安全完成切换。
                event.setCanceled(true);
                event.getGuiGraphics().fill(0, 0, screen.width, screen.height, LunyiPlannerPalette.backdropDim());
                scheduleRoute(amountScreen);
                return;
            }
            // 等待服务端同步网络宿主状态与 whatToCraft，或等待补全下单规划快照期间，阻止原版 CraftAmountScreen 闪现
            if (!alreadyAutoRoutedForScreen
                    && (directAutoCraft || Util.getMillis() - observedAtMs < SYNC_SUPPRESS_TIMEOUT_MS)) {
                event.setCanceled(true);
                event.getGuiGraphics().fill(0, 0, screen.width, screen.height, LunyiPlannerPalette.backdropDim());
            }
        }

        private static void scheduleRoute(appeng.client.gui.me.crafting.CraftAmountScreen amountScreen) {
            if (alreadyAutoRoutedForScreen || routeScheduledForScreen || !ClientSettings.isLunyiPlannerEnabled()) {
                return;
            }
            routeScheduledForScreen = true;
            Minecraft mc = Minecraft.getInstance();
            mc.tell(() -> {
                if (mc.screen == amountScreen) {
                    observeScreen(amountScreen);
                    tryRoute(amountScreen);
                }
            });
        }

        private static boolean tryRoute(appeng.client.gui.me.crafting.CraftAmountScreen amountScreen) {
            appeng.api.stacks.GenericStack what = amountScreen.getMenu().getWhatToCraft();
            RouteDecision decision = decideRoute(
                    ClientSettings.isLunyiPlannerEnabled(),
                    alreadyAutoRoutedForScreen,
                    takeoverStateOf(amountScreen),
                    what != null && what.what() != null,
                    directAutoCraftOf(amountScreen)
            );
            if (decision == RouteDecision.PASS_THROUGH) {
                alreadyAutoRoutedForScreen = true;
                routeScheduledForScreen = false;
                return false;
            }
            if (decision != RouteDecision.OPEN_LUNYI) {
                return false;
            }
            alreadyAutoRoutedForScreen = true;
            routeScheduledForScreen = false;
            long initial = Math.max(1L, what.amount());
            LunyiPlannerClientHooks.openAmountScreen(what.what(), HugeCount.of(initial), null);
            return true;
        }
    }
}
