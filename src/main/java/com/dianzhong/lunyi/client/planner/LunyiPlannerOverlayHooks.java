package com.dianzhong.lunyi.client.planner;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.client.ClientSettings;
import com.dianzhong.lunyi.compat.ae2.Ae2Compat;
import com.dianzhong.lunyi.compat.ae2.planner.HugeCount;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.jetbrains.annotations.Nullable;

/**
 * 客户端规划器路由挂钩：当玩家在 AE2 终端点击下单打开 {@code CraftAmountScreen} 且启用了轮椅暖白界面时，
 * 自动切换至 {@link LunyiAmountScreen}。
 * <p>
 * 外层类不直接引用任何 AE2 类型，所有对 {@code CraftAmountScreen} 的访问都隔离在内部类 {@link Ae2Bridge} 中。
 */
@EventBusSubscriber(modid = ae2lunyi.MODID, value = Dist.CLIENT)
public final class LunyiPlannerOverlayHooks {
    private LunyiPlannerOverlayHooks() {}

    @SubscribeEvent
    static void onInitPost(ScreenEvent.Init.Post event) {
        if (!Ae2Compat.isAvailable()) return;
        Ae2Bridge.onInitPost(event);
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    static void onRenderPost(ScreenEvent.Render.Post event) {
        if (!Ae2Compat.isAvailable()) return;
        Ae2Bridge.onRenderPost(event);
    }

    private static final class Ae2Bridge {
        private static @Nullable Screen lastObservedScreen;
        private static boolean alreadyAutoRoutedForScreen;

        private static void onInitPost(ScreenEvent.Init.Post event) {
            Screen screen = event.getScreen();
            if (screen != lastObservedScreen) {
                lastObservedScreen = screen;
                alreadyAutoRoutedForScreen = false;
            }
        }

        private static void onRenderPost(ScreenEvent.Render.Post event) {
            Screen screen = event.getScreen();
            if (screen instanceof appeng.client.gui.me.crafting.CraftAmountScreen amountScreen
                    && !alreadyAutoRoutedForScreen
                    && ClientSettings.useLunyiPlannerUi) {
                appeng.api.stacks.GenericStack what = amountScreen.getMenu().getWhatToCraft();
                if (what != null && what.what() != null) {
                    alreadyAutoRoutedForScreen = true;
                    long initial = Math.max(1L, what.amount());
                    LunyiPlannerClientHooks.openAmountScreen(what.what(), HugeCount.of(initial), null);
                }
            }
        }
    }
}
