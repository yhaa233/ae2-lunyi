package com.dianzhong.lunyi.compat.jei;

import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.runtime.IJeiRuntime;

import net.minecraft.resources.ResourceLocation;

/**
 * JEI 插件：
 * <ol>
 *   <li>注册星渊仪「多方块配方」与「普通配方」两个独立 JEI 分类及催化剂；</li>
 *   <li>注册权柄铁砧合成配方与轮椅终端配方转移处理器；</li>
 *   <li>保存 {@link IJeiRuntime} 供服务端兜底查询与动态配方同步使用。</li>
 * </ol>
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
    public void registerCategories(mezz.jei.api.registration.IRecipeCategoryRegistration registration) {
        try {
            var guiHelper = registration.getJeiHelpers().getGuiHelper();
            var ingredientManager = registration.getJeiHelpers().getIngredientManager();
            AstralJeiSync.setIngredientManager(ingredientManager);
            registration.addRecipeCategories(
                    AstralJeiCategory.multiblock(guiHelper, ingredientManager),
                    AstralJeiCategory.normal(guiHelper, ingredientManager),
                    new AstralCatalysisJeiCategory(guiHelper),
                    new AstralExtractionJeiCategory(guiHelper),
                    new PrismCacheJeiCategory(guiHelper),
                    new MultiblockStructureJeiCategory(guiHelper));
        } catch (Throwable t) {
            com.dianzhong.lunyi.ae2lunyi.LOGGER.warn("JEI: failed to register Astral Globe categories", t);
        }
    }

    @Override
    public void registerRecipeCatalysts(mezz.jei.api.registration.IRecipeCatalystRegistration registration) {
        try {
            if (com.dianzhong.lunyi.registry.ModBlocks.ASTRAL_PROJECTOR_ITEM.isBound()) {
                var projector = new net.minecraft.world.item.ItemStack(
                        com.dianzhong.lunyi.registry.ModBlocks.ASTRAL_PROJECTOR_ITEM.get());
                registration.addRecipeCatalyst(projector,
                        AstralJeiCategory.MULTIBLOCK_TYPE,
                        AstralJeiCategory.NORMAL_TYPE,
                        AstralCatalysisJeiCategory.TYPE,
                        AstralExtractionJeiCategory.TYPE,
                        MultiblockStructureJeiCategory.TYPE);
            }
            if (com.dianzhong.lunyi.registry.ModBlocks.HOLOGRAPHIC_CORE_ITEM.isBound()) {
                var core = new net.minecraft.world.item.ItemStack(
                        com.dianzhong.lunyi.registry.ModBlocks.HOLOGRAPHIC_CORE_ITEM.get());
                registration.addRecipeCatalyst(core,
                        AstralJeiCategory.MULTIBLOCK_TYPE,
                        AstralJeiCategory.NORMAL_TYPE,
                        AstralCatalysisJeiCategory.TYPE,
                        AstralExtractionJeiCategory.TYPE,
                        MultiblockStructureJeiCategory.TYPE);
            }
            if (com.dianzhong.lunyi.registry.ModItems.MULTIBLOCK_BUILDER.isBound()) {
                registration.addRecipeCatalyst(
                        new net.minecraft.world.item.ItemStack(com.dianzhong.lunyi.registry.ModItems.MULTIBLOCK_BUILDER.get()),
                        MultiblockStructureJeiCategory.TYPE);
            }
            if (com.dianzhong.lunyi.registry.ModItems.ARMILLARY_BUILDER.isBound()) {
                registration.addRecipeCatalyst(
                        new net.minecraft.world.item.ItemStack(com.dianzhong.lunyi.registry.ModItems.ARMILLARY_BUILDER.get()),
                        MultiblockStructureJeiCategory.TYPE);
            }
            if (com.dianzhong.lunyi.registry.ModBlocks.ARMILLARY_KEYSTONE_ITEM.isBound()) {
                registration.addRecipeCatalyst(
                        new net.minecraft.world.item.ItemStack(com.dianzhong.lunyi.registry.ModBlocks.ARMILLARY_KEYSTONE_ITEM.get()),
                        MultiblockStructureJeiCategory.TYPE);
            }
            if (com.dianzhong.lunyi.registry.ModBlocks.PRISM_CORE_ITEM.isBound()) {
                var prismCore = new net.minecraft.world.item.ItemStack(
                        com.dianzhong.lunyi.registry.ModBlocks.PRISM_CORE_ITEM.get());
                registration.addRecipeCatalyst(prismCore,
                        PrismCacheJeiCategory.TYPE,
                        MultiblockStructureJeiCategory.TYPE);
            }
            registration.addRecipeCatalyst(
                    new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.CHEST),
                    PrismCacheJeiCategory.TYPE);
        } catch (Throwable t) {
            com.dianzhong.lunyi.ae2lunyi.LOGGER.warn("JEI: failed to register Astral Globe catalysts", t);
        }
    }

    @Override
    public void registerRecipes(mezz.jei.api.registration.IRecipeRegistration registration) {
        try {
            AstralJeiSync.setIngredientManager(registration.getIngredientManager());
            var multiblockRecipes = AstralJeiSync.initialRecipes(true);
            if (!multiblockRecipes.isEmpty()) {
                registration.addRecipes(AstralJeiCategory.MULTIBLOCK_TYPE, multiblockRecipes);
            }
            var normalRecipes = AstralJeiSync.initialRecipes(false);
            if (!normalRecipes.isEmpty()) {
                registration.addRecipes(AstralJeiCategory.NORMAL_TYPE, normalRecipes);
            }
            var clientLevel = net.minecraft.client.Minecraft.getInstance().level;
            var catalysisRecipes = AstralCatalysisJeiCategory.buildRecipes(clientLevel);
            if (!catalysisRecipes.isEmpty()) {
                registration.addRecipes(AstralCatalysisJeiCategory.TYPE, catalysisRecipes);
            }
            var extractionRecipes = AstralExtractionJeiCategory.buildRecipes();
            if (!extractionRecipes.isEmpty()) {
                registration.addRecipes(AstralExtractionJeiCategory.TYPE, extractionRecipes);
            }
        } catch (Throwable t) {
            com.dianzhong.lunyi.ae2lunyi.LOGGER.warn("JEI: failed to register initial Astral Globe recipes", t);
        }
        try {
            var cacheRecipes = PrismCacheJeiCategory.buildRecipes();
            if (!cacheRecipes.isEmpty()) {
                registration.addRecipes(PrismCacheJeiCategory.TYPE, cacheRecipes);
            }
            var multiblockStructures = MultiblockStructureJeiCategory.buildRecipes();
            if (!multiblockStructures.isEmpty()) {
                registration.addRecipes(MultiblockStructureJeiCategory.TYPE, multiblockStructures);
                for (var st : multiblockStructures) {
                    if (st.prism()) {
                        AstralJeiSync.setPrismMultiblockRecipe(st);
                    }
                }
            }
        } catch (Throwable t) {
            com.dianzhong.lunyi.ae2lunyi.LOGGER.warn("JEI: failed to register Prism Cache / Multiblock recipes", t);
        }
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
    public void registerGuiHandlers(mezz.jei.api.registration.IGuiHandlerRegistration registration) {
        if (!com.dianzhong.lunyi.compat.ae2.Ae2Compat.isAvailable()) {
            return;
        }
        try {
            registerPlannerGuiExclusion(registration);
        } catch (Throwable t) {
            com.dianzhong.lunyi.ae2lunyi.LOGGER.warn("JEI: failed to register Lunyi planner GUI handlers", t);
        }
    }

    private record PlannerGuiProperties(
            Class<? extends net.minecraft.client.gui.screens.Screen> screenClass,
            int guiLeft,
            int guiTop,
            int guiXSize,
            int guiYSize,
            int screenWidth,
            int screenHeight
    ) implements mezz.jei.api.gui.handlers.IGuiProperties {}

    private static void registerPlannerGuiExclusion(mezz.jei.api.registration.IGuiHandlerRegistration registration) {
        registration.addGuiScreenHandler(
                com.dianzhong.lunyi.client.planner.LunyiAmountScreen.class,
                new mezz.jei.api.gui.handlers.IScreenHandler<com.dianzhong.lunyi.client.planner.LunyiAmountScreen>() {
                    @Override
                    public @org.jetbrains.annotations.Nullable mezz.jei.api.gui.handlers.IGuiProperties apply(
                            com.dianzhong.lunyi.client.planner.LunyiAmountScreen screen) {
                        var b = screen.getPanelBounds();
                        if (b.getWidth() <= 0 || b.getHeight() <= 0 || screen.width <= 0 || screen.height <= 0) {
                            return null;
                        }
                        return new PlannerGuiProperties(
                                com.dianzhong.lunyi.client.planner.LunyiAmountScreen.class,
                                Math.max(0, b.getX()),
                                Math.max(0, b.getY()),
                                Math.max(1, b.getWidth()),
                                Math.max(1, b.getHeight()),
                                screen.width,
                                screen.height);
                    }

                    @Override
                    public java.util.Optional<? extends mezz.jei.api.runtime.IClickableIngredient<?>> getClickableIngredientUnderMouse(
                            mezz.jei.api.gui.builder.IClickableIngredientFactory builder,
                            com.dianzhong.lunyi.client.planner.LunyiAmountScreen screen,
                            double mouseX,
                            double mouseY) {
                        return com.dianzhong.lunyi.client.planner.PlannerJeiBridge.createClickableIngredient(
                                builder, screen.getHoveredKeyForJei(mouseX, mouseY));
                    }
                });
        registration.addGuiScreenHandler(
                com.dianzhong.lunyi.client.planner.LunyiPlannerScreen.class,
                new mezz.jei.api.gui.handlers.IScreenHandler<com.dianzhong.lunyi.client.planner.LunyiPlannerScreen>() {
                    @Override
                    public @org.jetbrains.annotations.Nullable mezz.jei.api.gui.handlers.IGuiProperties apply(
                            com.dianzhong.lunyi.client.planner.LunyiPlannerScreen screen) {
                        var b = screen.getPanelBounds();
                        if (b.getWidth() <= 0 || b.getHeight() <= 0 || screen.width <= 0 || screen.height <= 0) {
                            return null;
                        }
                        return new PlannerGuiProperties(
                                com.dianzhong.lunyi.client.planner.LunyiPlannerScreen.class,
                                Math.max(0, b.getX()),
                                Math.max(0, b.getY()),
                                Math.max(1, b.getWidth()),
                                Math.max(1, b.getHeight()),
                                screen.width,
                                screen.height);
                    }

                    @Override
                    public java.util.Optional<? extends mezz.jei.api.runtime.IClickableIngredient<?>> getClickableIngredientUnderMouse(
                            mezz.jei.api.gui.builder.IClickableIngredientFactory builder,
                            com.dianzhong.lunyi.client.planner.LunyiPlannerScreen screen,
                            double mouseX,
                            double mouseY) {
                        return com.dianzhong.lunyi.client.planner.PlannerJeiBridge.createClickableIngredient(
                                builder, screen.getHoveredKeyForJei(mouseX, mouseY));
                    }
                });
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime jeiRuntime) {
        JeiRuntimeHolder.set(jeiRuntime);
        AstralJeiSync.onRuntimeAvailable(jeiRuntime);
    }

    @Override
    public void onRuntimeUnavailable() {
        JeiRuntimeHolder.set(null);
        AstralJeiSync.onRuntimeUnavailable();
    }
}
