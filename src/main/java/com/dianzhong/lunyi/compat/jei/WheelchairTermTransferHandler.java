package com.dianzhong.lunyi.compat.jei;

import appeng.integration.modules.itemlists.CraftingHelper;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.compat.ae2.WheelchairTermMenu;

import mezz.jei.api.constants.RecipeTypes;
import mezz.jei.api.gui.ingredient.IRecipeSlotView;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.transfer.IRecipeTransferError;
import mezz.jei.api.recipe.transfer.IRecipeTransferHandler;
import mezz.jei.api.recipe.transfer.IRecipeTransferHandlerHelper;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 让 JEI 的「+」把合成配方填进轮椅终端的 3×3 合成格。
 * <p>
 * 行为对齐 AE2 合成终端：
 * <ul>
 *   <li>材料在 ME 网络里 → 直接拉到合成格；</li>
 *   <li>缺材料 → 显示红色缺料提示，不做无声失败；</li>
 *   <li>按住 Ctrl → 允许顺带合成缺失的中间材料。</li>
 * </ul>
 */
public final class WheelchairTermTransferHandler
        implements IRecipeTransferHandler<WheelchairTermMenu, RecipeHolder<CraftingRecipe>> {

    private final IRecipeTransferHandlerHelper helper;

    public WheelchairTermTransferHandler(IRecipeTransferHandlerHelper helper) {
        this.helper = helper;
    }

    @Override
    public Class<? extends WheelchairTermMenu> getContainerClass() {
        return WheelchairTermMenu.class;
    }

    @Override
    public Optional<MenuType<WheelchairTermMenu>> getMenuType() {
        return Optional.of(WheelchairTermMenu.TYPE);
    }

    @Override
    public RecipeType<RecipeHolder<CraftingRecipe>> getRecipeType() {
        return RecipeTypes.CRAFTING;
    }

    @Override
    public IRecipeTransferError transferRecipe(WheelchairTermMenu menu,
                                               RecipeHolder<CraftingRecipe> holder,
                                               IRecipeSlotsView slots, Player player,
                                               boolean maxTransfer, boolean doTransfer) {
        if (holder == null) {
            return helper.createInternalError();
        }
        if (holder.value() instanceof com.dianzhong.lunyi.recipe.ResearchLockedShapedRecipe locked
                && !locked.isUnlocked(player.level())) {
            return helper.createUserErrorWithTooltip(Component.translatable("jei.ae2_lunyi.research_locked"));
        }
        Map<Integer, Ingredient> guiMap = helper.getGuiSlotIndexToIngredientMap(holder);
        if (guiMap.isEmpty()) {
            return helper.createInternalError();
        }

        CraftingTermMenuMissing missing = new CraftingTermMenuMissing(menu, guiMap);
        boolean craftMissing = Screen.hasControlDown();

        if (missing.allMissing()) {
            return helper.createUserErrorWithTooltip(Component.literal("网络里没有这些材料"));
        }
        // 缺的材料里如果「有配方可做」，就自动合成它们；只有真正没配方的才报错
        java.util.Set<Integer> trulyMissing = new java.util.HashSet<>(missing.missingSlots());
        trulyMissing.removeAll(missing.craftableSlots());
        if (!trulyMissing.isEmpty()) {
            return helper.createUserErrorForMissingSlots(
                    Component.literal("缺少无法合成的材料"),
                    missingViews(slots, trulyMissing));
        }
        if (missing.anyMissing()) {
            // 全部缺失项都能合成：自动补做，不需要玩家按 Ctrl
            craftMissing = true;
        }

        if (!doTransfer) {
            return null;
        }
        try {
            CraftingHelper.performTransfer(menu, holder.id(), holder.value(), craftMissing);
            return null;
        } catch (Throwable t) {
            ae2lunyi.LOGGER.error("JEI: failed to transfer a crafting recipe into the wheelchair terminal", t);
            return helper.createInternalError();
        }
    }

    private static List<IRecipeSlotView> missingViews(IRecipeSlotsView slots, java.util.Set<Integer> missing) {
        List<IRecipeSlotView> views = slots.getSlotViews();
        List<IRecipeSlotView> out = new ArrayList<>();
        for (int index : missing) {
            if (index >= 0 && index < views.size()) {
                out.add(views.get(index));
            }
        }
        return out;
    }

    /** 对 AE2 缺料查询的轻量包装，避免直接依赖 record 的内部结构。 */
    private record CraftingTermMenuMissing(boolean anyMissing, boolean allMissing,
                                           java.util.Set<Integer> missingSlots,
                                           java.util.Set<Integer> craftableSlots) {
        CraftingTermMenuMissing(WheelchairTermMenu menu, Map<Integer, Ingredient> guiMap) {
            this(menu.findMissingIngredients(guiMap));
        }

        CraftingTermMenuMissing(WheelchairTermMenu.MissingIngredientSlots slots) {
            this(slots.anyMissing(),
                    slots.missingSlots().size() == slots.totalSize(),
                    slots.missingSlots(),
                    slots.craftableSlots());
        }
    }
}