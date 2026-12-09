package com.dianzhong.lunyi.compat.jei;

import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.runtime.IJeiRuntime;

import net.minecraft.resources.ResourceLocation;

/**
 * JEI 插件：只用来拿到 {@link IJeiRuntime}，不注册任何分类。
 * <p>
 * 通过它，服务端的“查不到配方”兜底逻辑可以请客户端去 JEI 里查一次。
 */
@JeiPlugin
public final class JeiFallbackPlugin implements IModPlugin {
    private static final ResourceLocation ID =
            ResourceLocation.fromNamespaceAndPath("ae2_lunyi", "jei_fallback");

    @Override
    public ResourceLocation getPluginUid() {
        return ID;
    }

    @Override
    public void registerRecipes(mezz.jei.api.registration.IRecipeRegistration registration) {
        try {
            if (com.dianzhong.lunyi.registry.ModItems.YAORI.isBound()
                    && com.dianzhong.lunyi.registry.ModItems.MUCHU.isBound()
                    && com.dianzhong.lunyi.registry.ModItems.GOLDEN_SCEPTER.isBound()) {
                var factory = registration.getVanillaRecipeFactory();
                var yaori = new net.minecraft.world.item.ItemStack(
                        com.dianzhong.lunyi.registry.ModItems.YAORI.get());
                var muchu = new net.minecraft.world.item.ItemStack(
                        com.dianzhong.lunyi.registry.ModItems.MUCHU.get());
                var scepter = new net.minecraft.world.item.ItemStack(
                        com.dianzhong.lunyi.registry.ModItems.GOLDEN_SCEPTER.get());
                var recipe = factory.createAnvilRecipe(
                        yaori,
                        java.util.List.of(muchu),
                        java.util.List.of(scepter),
                        ResourceLocation.fromNamespaceAndPath("ae2_lunyi", "anvil/golden_scepter"));
                registration.addRecipes(mezz.jei.api.constants.RecipeTypes.ANVIL, java.util.List.of(recipe));
            }
        } catch (Throwable t) {
            com.dianzhong.lunyi.ae2lunyi.LOGGER.warn("JEI: failed to register Authority of the World anvil recipe", t);
        }
    }

    @Override
    public void registerRecipeTransferHandlers(
            mezz.jei.api.registration.IRecipeTransferRegistration registration) {
        try {
            registration.addRecipeTransferHandler(
                    new WheelchairTermTransferHandler(registration.getTransferHelper()),
                    mezz.jei.api.constants.RecipeTypes.CRAFTING);
        } catch (Throwable t) {
            com.dianzhong.lunyi.ae2lunyi.LOGGER.warn(
                    "JEI: failed to register the wheelchair terminal recipe transfer handler", t);
        }
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime jeiRuntime) {
        JeiRuntimeHolder.set(jeiRuntime);
    }

    @Override
    public void onRuntimeUnavailable() {
        JeiRuntimeHolder.set(null);
    }
}
