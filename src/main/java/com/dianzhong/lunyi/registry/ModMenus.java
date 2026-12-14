package com.dianzhong.lunyi.registry;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.block.HolographicCoreMenu;
import com.dianzhong.lunyi.block.PrismMenu;
import com.dianzhong.lunyi.compat.ae2.PatternStoreMenu;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.inventory.MenuType;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 菜单注册。样板仓与全息矩阵核心菜单均独立注册，不强依赖 AE2。
 */
public final class ModMenus {
    private ModMenus() {}

    public static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(Registries.MENU, ae2lunyi.MODID);

    public static final DeferredHolder<MenuType<?>, MenuType<PatternStoreMenu>> PATTERN_STORE =
            MENUS.register("pattern_store", () -> IMenuTypeExtension.create(PatternStoreMenu::new));

    public static final DeferredHolder<MenuType<?>, MenuType<HolographicCoreMenu>> HOLOGRAPHIC_CORE =
            MENUS.register("holographic_core", () -> IMenuTypeExtension.create(HolographicCoreMenu::new));
    public static final DeferredHolder<MenuType<?>, MenuType<PrismMenu>> PRISM =
            MENUS.register("prism_jump", () -> IMenuTypeExtension.create(PrismMenu::new));
}
