package com.dianzhong.lunyi.compat.jei;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.block.AstralCatalysisData;
import com.dianzhong.lunyi.compat.crystal.CrystalCatalysisBridge;
import com.dianzhong.lunyi.registry.ModBlocks;
import java.util.ArrayList;
import java.util.List;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.builder.ITooltipBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * 星渊仪「水晶催化」JEI 分类：展示所有支持的水晶块 → 对应水晶无水无闪电催化配方。
 */
public final class AstralCatalysisJeiCategory implements IRecipeCategory<AstralCatalysisJeiCategory.CatalysisRecipe> {
    public static final RecipeType<CatalysisRecipe> TYPE =
            RecipeType.create(ae2lunyi.MODID, "astral_catalysis", CatalysisRecipe.class);

    public static final int WIDTH = 164;
    public static final int HEIGHT = 64;

    private static final int IN_X = 24;
    private static final int IN_Y = 27;
    private static final int OUT_X = 122;
    private static final int OUT_Y = 27;

    public record CatalysisRecipe(String blockItemId, String crystalItemId) {}

    private final Component title;
    private final IDrawable icon;

    public AstralCatalysisJeiCategory(IGuiHelper guiHelper) {
        this.title = Component.translatable("jei.ae2_lunyi.astral_catalysis");
        ItemStack iconStack = ModBlocks.ASTRAL_PROJECTOR_ITEM.isBound()
                ? new ItemStack(ModBlocks.ASTRAL_PROJECTOR_ITEM.get())
                : new ItemStack(ModBlocks.HOLOGRAPHIC_CORE_ITEM.get());
        this.icon = guiHelper.createDrawableItemStack(iconStack);
    }

    public static List<CatalysisRecipe> buildRecipes(@Nullable Level level) {
        var pairs = CrystalCatalysisBridge.allSupportedRecipes(level);
        List<CatalysisRecipe> list = new ArrayList<>(pairs.size());
        for (var pair : pairs) {
            list.add(new CatalysisRecipe(pair.blockItemId(), pair.crystalItemId()));
        }
        return List.copyOf(list);
    }

    @Override
    public RecipeType<CatalysisRecipe> getRecipeType() {
        return TYPE;
    }

    @Override
    public Component getTitle() {
        return title;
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
        return icon;
    }

    @Override
    public ResourceLocation getRegistryName(CatalysisRecipe recipe) {
        ResourceLocation rl = ResourceLocation.tryParse(recipe.blockItemId());
        if (rl != null) {
            if (AstralCatalysisData.ITEM_CONDENSER.equals(recipe.blockItemId())) {
                ResourceLocation outRl = ResourceLocation.tryParse(recipe.crystalItemId());
                String outSuffix = outRl != null
                        ? outRl.getNamespace() + "/" + outRl.getPath()
                        : Integer.toUnsignedString(recipe.crystalItemId().hashCode());
                return ResourceLocation.fromNamespaceAndPath(
                        ae2lunyi.MODID, "astral_catalysis/" + rl.getNamespace() + "/" + rl.getPath() + "/" + outSuffix);
            }
            return ResourceLocation.fromNamespaceAndPath(
                    ae2lunyi.MODID, "astral_catalysis/" + rl.getNamespace() + "/" + rl.getPath());
        }
        return ResourceLocation.fromNamespaceAndPath(
                ae2lunyi.MODID, "astral_catalysis/" + Integer.toUnsignedString(recipe.blockItemId().hashCode()));
    }

    @Override
    public void setRecipe(IRecipeLayoutBuilder builder, CatalysisRecipe recipe, IFocusGroup focuses) {
        ItemStack blockStack = lookupItem(recipe.blockItemId());
        ItemStack crystalStack = lookupItem(recipe.crystalItemId());
        boolean isCondenser = AstralCatalysisData.ITEM_CONDENSER.equals(recipe.blockItemId());
        if (!blockStack.isEmpty()) {
            builder.addSlot(RecipeIngredientRole.INPUT, IN_X, IN_Y)
                    .addItemStack(blockStack)
                    .addRichTooltipCallback((view, tooltip) -> {
                        tooltip.add(Component.translatable("jei.ae2_lunyi.astral_catalysis.tip_catalyst",
                                AstralCatalysisData.MAX_STACK_PER_TYPE).withStyle(ChatFormatting.AQUA));
                        if (isCondenser) {
                            tooltip.add(Component.translatable("jei.ae2_lunyi.astral_catalysis.tip_condenser_toggle")
                                    .withStyle(ChatFormatting.LIGHT_PURPLE));
                        }
                    });
        }
        if (!crystalStack.isEmpty()) {
            builder.addSlot(RecipeIngredientRole.OUTPUT, OUT_X, OUT_Y)
                    .addItemStack(crystalStack)
                    .addRichTooltipCallback((view, tooltip) -> {
                        tooltip.add(Component.translatable("jei.ae2_lunyi.astral_catalysis.tip_output")
                                .withStyle(ChatFormatting.GOLD));
                        tooltip.add(Component.translatable("jei.ae2_lunyi.astral_catalysis.tip_research")
                                .withStyle(ChatFormatting.LIGHT_PURPLE));
                        if (isCondenser) {
                            tooltip.add(Component.translatable("jei.ae2_lunyi.astral_catalysis.tip_condenser_toggle")
                                    .withStyle(ChatFormatting.AQUA));
                        }
                    });
        }
    }

    @Override
    public void draw(CatalysisRecipe recipe, IRecipeSlotsView recipeSlotsView,
                     GuiGraphics graphics, double mouseX, double mouseY) {
        int accent = 0xFF6CE6FF;
        int accentDim = 0x556CE6FF;
        graphics.fill(0, 0, WIDTH, HEIGHT, 0xFF0C121B);
        graphics.fill(0, 0, WIDTH, 1, accentDim);
        graphics.fill(0, HEIGHT - 1, WIDTH, HEIGHT, accentDim);
        graphics.fill(0, 0, 1, HEIGHT, accentDim);
        graphics.fill(WIDTH - 1, 0, WIDTH, HEIGHT, accentDim);

        graphics.fill(1, 1, WIDTH - 1, 16, 0xFF0E1B24);
        graphics.fill(1, 16, WIDTH - 1, 17, accentDim);

        Font font = Minecraft.getInstance().font;
        graphics.drawString(font, Component.translatable("jei.ae2_lunyi.astral_catalysis.header"), 5, 5, accent, false);

        drawSlot(graphics, IN_X - 1, IN_Y - 1, 0xFF28586B);
        drawSlot(graphics, OUT_X - 1, OUT_Y - 1, 0xFF39A87D);

        int ax = 66;
        int ay = 31;
        graphics.fill(ax, ay + 2, ax + 24, ay + 6, accentDim);
        graphics.fill(ax, ay + 3, ax + 24, ay + 5, accent);
        graphics.fill(ax + 24, ay, ax + 26, ay + 8, accent);
        graphics.fill(ax + 26, ay + 1, ax + 28, ay + 7, accent);
        graphics.fill(ax + 28, ay + 2, ax + 30, ay + 6, accent);
        graphics.fill(ax + 30, ay + 3, ax + 32, ay + 5, accent);

        graphics.drawCenteredString(font, Component.literal("100t → 1t"), WIDTH / 2, 20, 0xFFC8F4FF);
        graphics.drawCenteredString(font, Component.translatable("jei.ae2_lunyi.astral_catalysis.footer"),
                WIDTH / 2, 50, 0xFF7F95A8);
    }

    @Override
    public void getTooltip(ITooltipBuilder tooltip, CatalysisRecipe recipe,
                           IRecipeSlotsView recipeSlotsView, double mouseX, double mouseY) {
        if (mouseY >= 0 && mouseY <= 17) {
            tooltip.add(Component.translatable("jei.ae2_lunyi.astral_catalysis.tip_output")
                    .withStyle(ChatFormatting.AQUA));
            tooltip.add(Component.translatable("jei.ae2_lunyi.astral_catalysis.tip_research")
                    .withStyle(ChatFormatting.LIGHT_PURPLE));
        }
    }

    private static void drawSlot(GuiGraphics graphics, int x, int y, int border) {
        graphics.fill(x, y, x + 18, y + 18, border);
        graphics.fill(x + 1, y + 1, x + 17, y + 17, 0xFF131D2B);
    }

    private static ItemStack lookupItem(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl == null || !BuiltInRegistries.ITEM.containsKey(rl)) {
            return ItemStack.EMPTY;
        }
        Item item = BuiltInRegistries.ITEM.get(rl);
        return item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
    }
}
