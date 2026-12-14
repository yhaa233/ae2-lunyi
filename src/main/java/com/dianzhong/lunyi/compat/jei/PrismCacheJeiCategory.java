package com.dianzhong.lunyi.compat.jei;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.registry.ModItems;
import java.util.ArrayList;
import java.util.List;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * 虹屿星海「星铃庭院宝箱」稀有掉落 JEI 展示分类。
 * <p>
 * 展示「银河之心（0.05%）」与「虚质相O（0.02%）」的获取途径与刷新概率。
 */
public final class PrismCacheJeiCategory implements IRecipeCategory<PrismCacheJeiCategory.LootRecipe> {
    public static final RecipeType<LootRecipe> TYPE =
            RecipeType.create(ae2lunyi.MODID, "prism_cache_loot", LootRecipe.class);

    public static final int WIDTH = 176;
    public static final int HEIGHT = 72;

    public record LootRecipe(ResourceLocation id, ItemStack output, String chanceText) {}

    private final Component title;
    private final IDrawable icon;
    private final ItemStack chestIcon = new ItemStack(Items.CHEST);

    public PrismCacheJeiCategory(IGuiHelper guiHelper) {
        this.title = Component.translatable("jei.ae2_lunyi.prism_cache");
        this.icon = guiHelper.createDrawableItemStack(this.chestIcon);
    }

    public static List<LootRecipe> buildRecipes() {
        List<LootRecipe> list = new ArrayList<>(2);
        if (ModItems.INFINITE_STORAGE_CELL.isBound()) {
            list.add(new LootRecipe(
                    ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "prism_cache/infinite_storage_cell"),
                    new ItemStack(ModItems.INFINITE_STORAGE_CELL.get()),
                    "0.05%"));
        }
        if (ModItems.VOID_PHASE_O.isBound()) {
            list.add(new LootRecipe(
                    ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "prism_cache/void_phase_o"),
                    new ItemStack(ModItems.VOID_PHASE_O.get()),
                    "0.02%"));
        }
        return List.copyOf(list);
    }

    @Override
    public RecipeType<LootRecipe> getRecipeType() {
        return TYPE;
    }

    @Override
    public Component getTitle() {
        return this.title;
    }

    @Override
    public int getWidth() {
        return WIDTH;
    }

    @Override
    public int getHeight() {
        return HEIGHT;
    }

    @Override
    public IDrawable getIcon() {
        return this.icon;
    }

    @Override
    public ResourceLocation getRegistryName(LootRecipe recipe) {
        return recipe.id();
    }

    @Override
    public void setRecipe(IRecipeLayoutBuilder builder, LootRecipe recipe, IFocusGroup focuses) {
        builder.addSlot(RecipeIngredientRole.OUTPUT, 134, 26)
                .addItemStack(recipe.output());
    }

    @Override
    public void draw(LootRecipe recipe, IRecipeSlotsView recipeSlotsView,
                     GuiGraphics graphics, double mouseX, double mouseY) {
        int accent = 0xFFD99BF6;
        int accentDim = 0x55D99BF6;

        graphics.fill(0, 0, WIDTH, HEIGHT, 0xFF0C121B);
        graphics.fill(0, 0, WIDTH, 1, accentDim);
        graphics.fill(0, HEIGHT - 1, WIDTH, HEIGHT, accentDim);
        graphics.fill(0, 0, 1, HEIGHT, accentDim);
        graphics.fill(WIDTH - 1, 0, WIDTH, HEIGHT, accentDim);

        graphics.fill(1, 1, WIDTH - 1, 16, 0xFF171326);
        graphics.fill(1, 16, WIDTH - 1, 17, accentDim);

        Font font = Minecraft.getInstance().font;
        graphics.drawString(font, Component.translatable("jei.ae2_lunyi.prism_cache.header"), 5, 5, accent, false);
        Component dimTag = Component.translatable("dimension.ae2_lunyi.prism_sea");
        graphics.drawString(font, dimTag, WIDTH - font.width(dimTag) - 5, 5, 0xFF84D8FB, false);

        // 左侧宝箱图标框
        drawSlotFrame(graphics, 18, 25, 0xFF6B539A);
        graphics.renderItem(this.chestIcon, 19, 26);

        // 中央箭头与概率徽章
        int arrowX = 56;
        int arrowY = 30;
        graphics.fill(arrowX, arrowY + 3, arrowX + 50, arrowY + 5, accentDim);
        graphics.fill(arrowX, arrowY + 4, arrowX + 48, arrowY + 5, accent);
        graphics.fill(arrowX + 48, arrowY + 1, arrowX + 50, arrowY + 8, accent);
        graphics.fill(arrowX + 50, arrowY + 2, arrowX + 52, arrowY + 7, accent);
        graphics.fill(arrowX + 52, arrowY + 3, arrowX + 54, arrowY + 6, accent);

        Component chanceLabel = Component.translatable("jei.ae2_lunyi.prism_cache.chance", recipe.chanceText());
        graphics.drawCenteredString(font, chanceLabel, 84, 21, 0xFFFFE69A);

        // 右侧产物槽框
        drawSlotFrame(graphics, 133, 25, accent);

        // 底部说明
        Component footer = Component.translatable("jei.ae2_lunyi.prism_cache.desc");
        graphics.drawCenteredString(font, footer, WIDTH / 2, 55, 0xFF9EB4C8);
    }

    private static void drawSlotFrame(GuiGraphics graphics, int x, int y, int border) {
        graphics.fill(x, y, x + 18, y + 18, border);
        graphics.fill(x + 1, y + 1, x + 17, y + 17, 0xFF131D2B);
    }
}
