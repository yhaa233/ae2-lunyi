package com.dianzhong.lunyi.compat.jei;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.compat.extraction.IndustrialForegoingBridge;
import com.dianzhong.lunyi.registry.ModBlocks;
import java.util.ArrayList;
import java.util.List;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.builder.IRecipeSlotBuilder;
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
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * 星渊仪「工业提取」JEI 分类：展示工业先锋及工业先锋拓展（IFEU）的不消耗催化提取配方。
 */
public final class AstralExtractionJeiCategory implements IRecipeCategory<AstralExtractionJeiCategory.ExtractionRecipe> {
    public static final RecipeType<ExtractionRecipe> TYPE =
            RecipeType.create(ae2lunyi.MODID, "astral_extraction", ExtractionRecipe.class);

    public static final int WIDTH = 164;
    public static final int HEIGHT = 64;

    private static final int IN_X = 8;
    private static final int IN_Y = 27;
    private static final int OUT_X = 132;
    private static final int OUT_Y = 27;

    public record ExtractionRecipe(
            int recipeIndex,
            String id,
            String fluidId,
            int baseAmount,
            int accentColor
    ) {}

    private final Component title;
    private final IDrawable icon;

    public AstralExtractionJeiCategory(IGuiHelper guiHelper) {
        this.title = Component.translatable("jei.ae2_lunyi.astral_extraction");
        ItemStack iconStack = ModBlocks.ASTRAL_PROJECTOR_ITEM.isBound()
                ? new ItemStack(ModBlocks.ASTRAL_PROJECTOR_ITEM.get())
                : new ItemStack(ModBlocks.HOLOGRAPHIC_CORE_ITEM.get());
        this.icon = guiHelper.createDrawableItemStack(iconStack);
    }

    public static List<ExtractionRecipe> buildRecipes() {
        if (!IndustrialForegoingBridge.isLoaded()) {
            return List.of();
        }
        boolean ifeu = IndustrialForegoingBridge.isIfeuLoaded();
        List<ExtractionRecipe> list = new ArrayList<>();
        for (var spec : IndustrialForegoingBridge.availableSpecs(ifeu)) {
            FluidStack fluid = IndustrialForegoingBridge.resolveFluidTemplate(spec.fluidId());
            if (!fluid.isEmpty()) {
                list.add(new ExtractionRecipe(spec.index(), spec.id(), spec.fluidId(), spec.baseAmount(), spec.accentColor()));
            }
        }
        return List.copyOf(list);
    }

    @Override
    public RecipeType<ExtractionRecipe> getRecipeType() {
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
    public ResourceLocation getRegistryName(ExtractionRecipe recipe) {
        return ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "astral_extraction/" + recipe.id());
    }

    @Override
    public void setRecipe(IRecipeLayoutBuilder builder, ExtractionRecipe recipe, IFocusGroup focuses) {
        List<List<ItemStack>> inputSlots = resolveInputSlots(recipe.recipeIndex());
        for (int i = 0; i < inputSlots.size() && i < 3; i++) {
            List<ItemStack> stacks = inputSlots.get(i);
            if (stacks.isEmpty()) {
                continue;
            }
            IRecipeSlotBuilder slot = builder.addSlot(RecipeIngredientRole.INPUT, IN_X + i * 20, IN_Y);
            slot.addItemStacks(stacks);
            slot.addRichTooltipCallback((view, tooltip) -> tooltip.add(
                    Component.translatable("jei.ae2_lunyi.astral_extraction.tip_kept")
                            .withStyle(ChatFormatting.AQUA)));
        }

        FluidStack fluid = IndustrialForegoingBridge.resolveFluidTemplate(recipe.fluidId());
        if (!fluid.isEmpty()) {
            builder.addSlot(RecipeIngredientRole.OUTPUT, OUT_X, OUT_Y)
                    .addFluidStack(fluid.getFluid(), recipe.baseAmount())
                    .setFluidRenderer(Math.max(1000L, recipe.baseAmount()), false, 16, 16)
                    .addRichTooltipCallback((view, tooltip) -> {
                        tooltip.add(Component.translatable("jei.ae2_lunyi.astral_extraction.tip_output",
                                recipe.baseAmount()).withStyle(ChatFormatting.GOLD));
                        tooltip.add(Component.translatable("jei.ae2_lunyi.astral_extraction.tip_research")
                                .withStyle(ChatFormatting.LIGHT_PURPLE));
                    });
        }
    }

    @Override
    public void draw(ExtractionRecipe recipe, IRecipeSlotsView recipeSlotsView,
                     GuiGraphics graphics, double mouseX, double mouseY) {
        int accent = recipe.accentColor();
        int accentDim = (accent & 0x00FFFFFF) | 0x55000000;
        graphics.fill(0, 0, WIDTH, HEIGHT, 0xFF0C121B);
        graphics.fill(0, 0, WIDTH, 1, accentDim);
        graphics.fill(0, HEIGHT - 1, WIDTH, HEIGHT, accentDim);
        graphics.fill(0, 0, 1, HEIGHT, accentDim);
        graphics.fill(WIDTH - 1, 0, WIDTH, HEIGHT, accentDim);

        graphics.fill(1, 1, WIDTH - 1, 16, 0xFF1A1220);
        graphics.fill(1, 16, WIDTH - 1, 17, accentDim);

        Font font = Minecraft.getInstance().font;
        graphics.drawString(font, Component.translatable("jei.ae2_lunyi.astral_extraction.header"), 5, 5, accent, false);
        String amountTag = recipe.baseAmount() + " mB";
        graphics.drawString(font, amountTag, WIDTH - 5 - font.width(amountTag), 5, 0xFFFFD884, false);

        int slotCount = recipe.recipeIndex() == IndustrialForegoingBridge.RECIPE_ETHER_GAS ? 3 : 2;
        for (int i = 0; i < slotCount; i++) {
            drawSlot(graphics, IN_X + i * 20 - 1, IN_Y - 1, 0xFF56345C);
        }
        drawSlot(graphics, OUT_X - 1, OUT_Y - 1, accent);

        int ax = 78;
        int ay = 31;
        graphics.fill(ax, ay + 2, ax + 34, ay + 6, accentDim);
        graphics.fill(ax, ay + 3, ax + 34, ay + 5, accent);
        graphics.fill(ax + 34, ay, ax + 36, ay + 8, accent);
        graphics.fill(ax + 36, ay + 1, ax + 38, ay + 7, accent);
        graphics.fill(ax + 38, ay + 2, ax + 40, ay + 6, accent);
        graphics.fill(ax + 40, ay + 3, ax + 42, ay + 5, accent);

        graphics.drawCenteredString(font, Component.literal("100t → 1t"), ax + 21, 20, 0xFFC8F4FF);
        graphics.drawCenteredString(font, Component.translatable("jei.ae2_lunyi.astral_extraction.footer"),
                WIDTH / 2, 50, 0xFF7F95A8);
    }

    @Override
    public void getTooltip(ITooltipBuilder tooltip, ExtractionRecipe recipe,
                           IRecipeSlotsView recipeSlotsView, double mouseX, double mouseY) {
        if (mouseY >= 0 && mouseY <= 17) {
            tooltip.add(Component.translatable("jei.ae2_lunyi.astral_extraction.tip_kept")
                    .withStyle(ChatFormatting.AQUA));
            tooltip.add(Component.translatable("jei.ae2_lunyi.astral_extraction.tip_research")
                    .withStyle(ChatFormatting.LIGHT_PURPLE));
        }
    }

    private static List<List<ItemStack>> resolveInputSlots(int recipeIndex) {
        return switch (recipeIndex) {
            case IndustrialForegoingBridge.RECIPE_ETHER_GAS -> List.of(
                    List.of(new ItemStack(Items.WITHER_SKELETON_SKULL, 3)),
                    List.of(new ItemStack(Items.SOUL_SAND, 4)),
                    singletonItem(IndustrialForegoingBridge.purpleLensId()));
            case IndustrialForegoingBridge.RECIPE_PINK_SLIME -> List.of(
                    collectSpawnEggs(),
                    singletonItem(IndustrialForegoingBridge.pinkLensId()));
            case IndustrialForegoingBridge.RECIPE_LATEX -> List.of(
                    collectLogs(),
                    singletonItem(IndustrialForegoingBridge.whiteLensId()));
            case IndustrialForegoingBridge.RECIPE_SCULK_MATTER -> List.of(
                    List.of(new ItemStack(Items.SCULK_SHRIEKER, 1)),
                    singletonItem(IndustrialForegoingBridge.sculkLensId()));
            case IndustrialForegoingBridge.RECIPE_DRAGON_BREATH -> List.of(
                    List.of(new ItemStack(Items.DRAGON_EGG, 1)),
                    singletonItem(IndustrialForegoingBridge.dragonLensId()));
            default -> List.of();
        };
    }

    private static List<ItemStack> singletonItem(String id) {
        if (id == null || id.isEmpty()) {
            return List.of();
        }
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl == null || !BuiltInRegistries.ITEM.containsKey(rl)) {
            return List.of();
        }
        Item item = BuiltInRegistries.ITEM.get(rl);
        return item == Items.AIR ? List.of() : List.of(new ItemStack(item, 1));
    }

    private static List<ItemStack> collectSpawnEggs() {
        List<ItemStack> eggs = new ArrayList<>();
        for (Item item : BuiltInRegistries.ITEM) {
            if (item instanceof SpawnEggItem) {
                eggs.add(new ItemStack(item, 1));
                if (eggs.size() >= 64) {
                    break;
                }
            }
        }
        return eggs.isEmpty() ? List.of(new ItemStack(Items.PIG_SPAWN_EGG, 1)) : eggs;
    }

    private static List<ItemStack> collectLogs() {
        List<ItemStack> logs = new ArrayList<>();
        for (Item item : BuiltInRegistries.ITEM) {
            ItemStack st = new ItemStack(item, 1);
            if (!st.isEmpty() && st.is(ItemTags.LOGS)) {
                logs.add(st);
                if (logs.size() >= 64) {
                    break;
                }
            }
        }
        return logs.isEmpty() ? List.of(new ItemStack(Items.OAK_LOG, 1)) : logs;
    }

    private static void drawSlot(GuiGraphics graphics, int x, int y, int border) {
        graphics.fill(x, y, x + 18, y + 18, border);
        graphics.fill(x + 1, y + 1, x + 17, y + 17, 0xFF131D2B);
    }
}
