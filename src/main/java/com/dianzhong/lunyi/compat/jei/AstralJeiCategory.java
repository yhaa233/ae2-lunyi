package com.dianzhong.lunyi.compat.jei;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.registry.ModBlocks;

import mezz.jei.api.gui.builder.IIngredientAcceptor;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.builder.IRecipeSlotBuilder;
import mezz.jei.api.gui.builder.ITooltipBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.gui.widgets.IRecipeExtrasBuilder;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.runtime.IIngredientManager;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.fml.ModList;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.text.NumberFormat;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * 星渊仪 JEI 配方展示分类（多方块配方与普通配方分别注册为两个独立分类）。
 * <p>
 * 支持物品、流体、Mekanism 化学品与 AppliedFlux FE 电量（通过 AE2 {@code GenericStack} 包装，
 * 使 JEI 的 R/U 查配方与 AE2 样板编码终端 {@code +} 按钮全部可用）。
 */
public final class AstralJeiCategory implements IRecipeCategory<AstralJeiRecipe> {
    public static final RecipeType<AstralJeiRecipe> MULTIBLOCK_TYPE =
            RecipeType.create(ae2lunyi.MODID, "astral_multiblock", AstralJeiRecipe.class);

    public static final RecipeType<AstralJeiRecipe> NORMAL_TYPE =
            RecipeType.create(ae2lunyi.MODID, "astral_normal", AstralJeiRecipe.class);

    public static final int WIDTH = 176;
    public static final int HEIGHT = 122;

    /** 常规模式（输入 <= 12 且输出 <= 9）：左侧 4×3 输入 + 中央箭头 + 右侧 3×3 输出。 */
    private static final int INPUT_COLS = 4;
    private static final int INPUT_ROWS = 3;
    private static final int MAX_STD_INPUTS = INPUT_COLS * INPUT_ROWS;
    private static final int INPUT_X = 4;
    private static final int INPUT_Y = 38;

    private static final int OUTPUT_COLS = 3;
    private static final int OUTPUT_ROWS = 3;
    private static final int MAX_STD_OUTPUTS = OUTPUT_COLS * OUTPUT_ROWS;
    private static final int OUTPUT_X = 117;
    private static final int OUTPUT_Y = 38;

    private static final int SLOT_STEP = 18;
    private static final int ARROW_X = 80;
    private static final int ARROW_Y = 60;

    /** 输入矩阵模式（输入 > 12 且输出 <= 7）：上方 10×5 = 50 格紧凑输入 + 底部输出栏。 */
    private static final int MATRIX_COLS = 10;
    private static final int MATRIX_ROWS = 5;
    private static final int MAX_MATRIX_INPUTS = MATRIX_COLS * MATRIX_ROWS;
    private static final int MATRIX_X = 8;
    private static final int MATRIX_Y = 19;
    private static final int MATRIX_STEP = 16;
    private static final int MATRIX_OUT_X = 48;
    private static final int MATRIX_OUT_Y = 103;
    private static final int MAX_MATRIX_OUTPUTS = 7;

    /** 输出扩展模式（输入 <= 12 且输出 10..36）：左侧 3×4 紧凑输入 + 紧凑箭头 + 右侧 6×6 = 36 格紧凑输出。 */
    private static final int OUT_EXP_IN_COLS = 3;
    private static final int OUT_EXP_IN_MAX_ROWS = 4;
    private static final int OUT_EXP_IN_X = 5;
    private static final int OUT_EXP_OUT_COLS = 6;
    private static final int OUT_EXP_OUT_MAX_ROWS = 6;
    private static final int MAX_OUT_EXP_OUTPUTS = OUT_EXP_OUT_COLS * OUT_EXP_OUT_MAX_ROWS;
    private static final int OUT_EXP_OUT_X = 76;
    private static final int OUT_EXP_TOP_Y = 21;
    private static final int OUT_EXP_AREA_H = OUT_EXP_OUT_MAX_ROWS * MATRIX_STEP;
    private static final int OUT_EXP_ARROW_X = 57;
    private static final int OUT_EXP_ARROW_Y = 65;

    /** 双矩阵 / 滚动输出模式常量（10 列紧凑网格，或 JEI 8 列可滚动输出网格）。 */
    private static final int DUAL_MAX_TOTAL_ROWS = 6;
    private static final int DUAL_SPACIOUS_MAX_ROWS = 5;
    private static final int DUAL_SPACIOUS_DIV_H = 12;
    private static final int DUAL_COMPACT_DIV_H = 2;
    private static final int SCROLL_OUT_COLS = 8;
    private static final int SCROLL_OUT_WIDTH = SCROLL_OUT_COLS * SLOT_STEP + 16;

    enum LayoutMode {
        STANDARD,
        INPUT_MATRIX,
        OUTPUT_EXPANDED,
        DUAL_MATRIX
    }

    record LayoutPlan(
            LayoutMode mode,
            int inCols,
            int inRows,
            int inX,
            int inY,
            int inStep,
            int outCols,
            int outRows,
            int outX,
            int outY,
            int outStep,
            boolean scrollOutputs,
            int scrollCols,
            int scrollRows,
            int scrollX,
            int scrollY,
            int divY,
            int divHeight
    ) {
        int inputCapacity() {
            return inCols * inRows;
        }

        int outputCapacity() {
            return scrollOutputs ? Integer.MAX_VALUE : outCols * outRows;
        }
    }

    static final String COMB_BLOCK_SUFFIX = "__comb_block";

    private static final int MAX_ITEM_STACK_DISPLAY = 999_999;

    // ---- 反射缓存：Mekanism Chemical ----
    private static boolean mekChecked;
    private static Object mekChemicalRegistry;
    private static Method mekRegistryGet;
    private static Constructor<?> mekChemicalStackCtor;

    // ---- 反射缓存：AppliedFlux FE + AE2 GenericStack ----
    private static boolean fluxChecked;
    private static Object fluxFeKey;
    private static Object fluxEuKey;
    private static Method aeWrapGenericStack;

    private final RecipeType<AstralJeiRecipe> recipeType;
    private final boolean multiblock;
    private final Component title;
    private final IDrawable icon;
    private final IIngredientManager ingredientManager;
    private static Boolean scrollGridSupported;

    private AstralJeiCategory(RecipeType<AstralJeiRecipe> recipeType,
                              boolean multiblock,
                              Component title,
                              IDrawable icon,
                              IIngredientManager ingredientManager) {
        this.recipeType = recipeType;
        this.multiblock = multiblock;
        this.title = title;
        this.icon = icon;
        this.ingredientManager = ingredientManager;
    }

    public static AstralJeiCategory multiblock(IGuiHelper guiHelper, IIngredientManager ingredientManager) {
        ItemStack iconStack = ModBlocks.ASTRAL_PROJECTOR_ITEM.isBound()
                ? new ItemStack(ModBlocks.ASTRAL_PROJECTOR_ITEM.get())
                : new ItemStack(ModBlocks.HOLOGRAPHIC_CORE_ITEM.get());
        return new AstralJeiCategory(
                MULTIBLOCK_TYPE,
                true,
                Component.translatable("jei.ae2_lunyi.astral_multiblock"),
                guiHelper.createDrawableItemStack(iconStack),
                ingredientManager);
    }

    public static AstralJeiCategory normal(IGuiHelper guiHelper, IIngredientManager ingredientManager) {
        ItemStack iconStack = ModBlocks.HOLOGRAPHIC_CORE_ITEM.isBound()
                ? new ItemStack(ModBlocks.HOLOGRAPHIC_CORE_ITEM.get())
                : new ItemStack(ModBlocks.ASTRAL_PROJECTOR_ITEM.get());
        return new AstralJeiCategory(
                NORMAL_TYPE,
                false,
                Component.translatable("jei.ae2_lunyi.astral_normal"),
                guiHelper.createDrawableItemStack(iconStack),
                ingredientManager);
    }

    @Override
    public RecipeType<AstralJeiRecipe> getRecipeType() {
        return recipeType;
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
    public ResourceLocation getRegistryName(AstralJeiRecipe recipe) {
        ResourceLocation parsed = ResourceLocation.tryParse(recipe.id());
        if (parsed != null) {
            return ResourceLocation.fromNamespaceAndPath(
                    ae2lunyi.MODID,
                    (multiblock ? "astral_mb/" : "astral_norm/") + parsed.getNamespace() + "/" + parsed.getPath());
        }
        return ResourceLocation.fromNamespaceAndPath(
                ae2lunyi.MODID,
                (multiblock ? "astral_mb/" : "astral_norm/") + Integer.toUnsignedString(recipe.id().hashCode()));
    }

    @Override
    public void setRecipe(IRecipeLayoutBuilder builder, AstralJeiRecipe recipe, IFocusGroup focuses) {
        IIngredientManager manager = activeIngredientManager();
        boolean inputPreferChemical = inputPreferChemical(recipe.type());
        boolean outputPreferChemical = outputPreferChemical(recipe.type());
        RecipeComponents comps = resolveClientRecipeComponents(recipe.id());

        // 若该配方在原版 RecipeManager 中存在多个“同物品 ID 但不同 DataComponents”的输入（如终极奇点 48 种奇点、
        // 永恒奇点 27 种奇点），且已被合并成更少槽位，则按真实组件拆开展示，绝不误覆盖带数量的配方。
        List<ItemStack> distinctItemInputs = comps.distinctInputs();
        int indexedItemSlots = 0;
        for (var entry : recipe.inputs()) {
            if (allIdsAreItems(entry.ids())) {
                indexedItemSlots++;
            }
        }
        boolean useDistinctInputs = !distinctItemInputs.isEmpty() && distinctItemInputs.size() > indexedItemSlots;

        // 收集非物品输入（流体/化学品/能量）在 distinct 模式下也保留
        List<AstralJeiRecipe.SlotEntry> extraNonItemInputs = List.of();
        if (useDistinctInputs) {
            List<AstralJeiRecipe.SlotEntry> nonItems = new java.util.ArrayList<>();
            for (var entry : recipe.inputs()) {
                if (!allIdsAreItems(entry.ids())) {
                    nonItems.add(entry);
                }
            }
            extraNonItemInputs = nonItems;
        }

        int totalInputs = useDistinctInputs
                ? distinctItemInputs.size() + extraNonItemInputs.size()
                : recipe.inputs().size();
        List<AstralJeiRecipe.OutputEntry> outputs = recipe.outputs();
        LayoutPlan plan = computeLayout(totalInputs, outputs.size(), isScrollGridSupported());

        // 1. 放置输入槽
        int inputOffset = plan.mode() == LayoutMode.STANDARD ? 1 : 0;
        int visibleInputCap = plan.inputCapacity();
        if (useDistinctInputs) {
            int idx = 0;
            for (ItemStack st : distinctItemInputs) {
                if (idx < visibleInputCap) {
                    int col = idx % plan.inCols();
                    int row = idx / plan.inCols();
                    IRecipeSlotBuilder slot = builder.addSlot(
                            RecipeIngredientRole.INPUT,
                            plan.inX() + col * plan.inStep() + inputOffset,
                            plan.inY() + row * plan.inStep() + inputOffset);
                    slot.addItemStack(st);
                } else {
                    builder.addInvisibleIngredients(RecipeIngredientRole.INPUT).addItemStack(st);
                }
                idx++;
            }
            for (var entry : extraNonItemInputs) {
                if (idx < visibleInputCap) {
                    int col = idx % plan.inCols();
                    int row = idx / plan.inCols();
                    IRecipeSlotBuilder slot = builder.addSlot(
                            RecipeIngredientRole.INPUT,
                            plan.inX() + col * plan.inStep() + inputOffset,
                            plan.inY() + row * plan.inStep() + inputOffset);
                    populateSlot(slot, entry.ids(), entry.amount(), inputPreferChemical, manager, comps.inputs());
                } else {
                    populateAcceptor(builder.addInvisibleIngredients(RecipeIngredientRole.INPUT),
                            entry.ids(), entry.amount(), inputPreferChemical, manager, comps.inputs());
                }
                idx++;
            }
        } else {
            List<AstralJeiRecipe.SlotEntry> inputs = recipe.inputs();
            int visibleInputs = Math.min(inputs.size(), visibleInputCap);
            for (int i = 0; i < visibleInputs; i++) {
                int col = i % plan.inCols();
                int row = i / plan.inCols();
                IRecipeSlotBuilder slot = builder.addSlot(
                        RecipeIngredientRole.INPUT,
                        plan.inX() + col * plan.inStep() + inputOffset,
                        plan.inY() + row * plan.inStep() + inputOffset);
                AstralJeiRecipe.SlotEntry entry = inputs.get(i);
                populateSlot(slot, entry.ids(), entry.amount(), inputPreferChemical, manager, comps.inputs());
            }
            if (inputs.size() > visibleInputCap) {
                IIngredientAcceptor<?> overflow = builder.addInvisibleIngredients(RecipeIngredientRole.INPUT);
                for (int i = visibleInputCap; i < inputs.size(); i++) {
                    AstralJeiRecipe.SlotEntry entry = inputs.get(i);
                    populateAcceptor(overflow, entry.ids(), entry.amount(), inputPreferChemical, manager, comps.inputs());
                }
            }
        }

        // 2. 放置输出槽（超过 50/40 项时优先使用 JEI 滚动网格，确保全部输出可见且可交互）
        if (plan.scrollOutputs()) {
            boolean addedAll = true;
            for (AstralJeiRecipe.OutputEntry entry : outputs) {
                try {
                    IRecipeSlotBuilder slot = builder.addSlot(RecipeIngredientRole.OUTPUT);
                    populateSlot(slot, List.of(entry.id()), entry.amount(), outputPreferChemical, manager, comps.outputs());
                } catch (Throwable t) {
                    scrollGridSupported = false;
                    addedAll = false;
                    break;
                }
            }
            if (addedAll) {
                return;
            }
            // 极端降级：运行时 JEI 不支持滚动网格时退回静态双矩阵上限
            plan = computeLayout(totalInputs, outputs.size(), false);
        }

        int outputOffset = plan.mode() == LayoutMode.STANDARD ? 1 : 0;
        int visibleOutputCap = plan.outputCapacity();
        int visibleOutputs = Math.min(outputs.size(), visibleOutputCap);
        for (int i = 0; i < visibleOutputs; i++) {
            int col = i % plan.outCols();
            int row = i / plan.outCols();
            IRecipeSlotBuilder slot = builder.addSlot(
                    RecipeIngredientRole.OUTPUT,
                    plan.outX() + col * plan.outStep() + outputOffset,
                    plan.outY() + row * plan.outStep() + outputOffset);
            AstralJeiRecipe.OutputEntry entry = outputs.get(i);
            populateSlot(slot, List.of(entry.id()), entry.amount(), outputPreferChemical, manager, comps.outputs());
        }
        if (outputs.size() > visibleOutputCap) {
            IIngredientAcceptor<?> overflow = builder.addInvisibleIngredients(RecipeIngredientRole.OUTPUT);
            for (int i = visibleOutputCap; i < outputs.size(); i++) {
                AstralJeiRecipe.OutputEntry entry = outputs.get(i);
                populateAcceptor(overflow, List.of(entry.id()), entry.amount(), outputPreferChemical, manager, comps.outputs());
            }
        }
    }

    static LayoutPlan computeLayout(int totalInputs, int totalOutputs, boolean scrollSupported) {
        int safeIn = Math.max(1, totalInputs);
        int safeOut = Math.max(1, totalOutputs);

        if (safeIn <= MAX_STD_INPUTS && safeOut <= MAX_STD_OUTPUTS) {
            return new LayoutPlan(
                    LayoutMode.STANDARD,
                    INPUT_COLS, INPUT_ROWS, INPUT_X, INPUT_Y, SLOT_STEP,
                    OUTPUT_COLS, OUTPUT_ROWS, OUTPUT_X, OUTPUT_Y, SLOT_STEP,
                    false, 0, 0, 0, 0, 0, 0);
        }

        if (safeIn > MAX_STD_INPUTS && safeOut <= MAX_MATRIX_OUTPUTS) {
            return new LayoutPlan(
                    LayoutMode.INPUT_MATRIX,
                    MATRIX_COLS, MATRIX_ROWS, MATRIX_X, MATRIX_Y, MATRIX_STEP,
                    MAX_MATRIX_OUTPUTS, 1, MATRIX_OUT_X, MATRIX_OUT_Y, SLOT_STEP,
                    false, 0, 0, 0, 0, 100, 1);
        }

        if (safeIn <= MAX_STD_INPUTS && safeOut <= MAX_OUT_EXP_OUTPUTS) {
            int inRows = Math.min(OUT_EXP_IN_MAX_ROWS, (safeIn + OUT_EXP_IN_COLS - 1) / OUT_EXP_IN_COLS);
            int inY = OUT_EXP_TOP_Y + (OUT_EXP_AREA_H - inRows * MATRIX_STEP) / 2;
            int outRows = Math.min(OUT_EXP_OUT_MAX_ROWS,
                    Math.max(2, (safeOut + OUT_EXP_OUT_COLS - 1) / OUT_EXP_OUT_COLS));
            int outY = OUT_EXP_TOP_Y + (OUT_EXP_AREA_H - outRows * MATRIX_STEP) / 2;
            return new LayoutPlan(
                    LayoutMode.OUTPUT_EXPANDED,
                    OUT_EXP_IN_COLS, inRows, OUT_EXP_IN_X, inY, MATRIX_STEP,
                    OUT_EXP_OUT_COLS, outRows, OUT_EXP_OUT_X, outY, MATRIX_STEP,
                    false, 0, 0, 0, 0, 0, 0);
        }

        int needInRows = (safeIn + MATRIX_COLS - 1) / MATRIX_COLS;
        int needOutRows = (safeOut + MATRIX_COLS - 1) / MATRIX_COLS;

        if (needInRows + needOutRows <= DUAL_SPACIOUS_MAX_ROWS) {
            int totalH = (needInRows + needOutRows) * MATRIX_STEP + DUAL_SPACIOUS_DIV_H + 2;
            int inY = MATRIX_Y + (100 - totalH) / 2;
            int divY = inY + needInRows * MATRIX_STEP + 1;
            int outY = divY + DUAL_SPACIOUS_DIV_H + 1;
            return new LayoutPlan(
                    LayoutMode.DUAL_MATRIX,
                    MATRIX_COLS, needInRows, MATRIX_X, inY, MATRIX_STEP,
                    MATRIX_COLS, needOutRows, MATRIX_X, outY, MATRIX_STEP,
                    false, 0, 0, 0, 0, divY, DUAL_SPACIOUS_DIV_H);
        }

        if (needInRows + needOutRows == DUAL_MAX_TOTAL_ROWS) {
            int inY = MATRIX_Y;
            int divY = inY + needInRows * MATRIX_STEP + 1;
            int outY = divY + DUAL_COMPACT_DIV_H + 1;
            return new LayoutPlan(
                    LayoutMode.DUAL_MATRIX,
                    MATRIX_COLS, needInRows, MATRIX_X, inY, MATRIX_STEP,
                    MATRIX_COLS, needOutRows, MATRIX_X, outY, MATRIX_STEP,
                    false, 0, 0, 0, 0, divY, DUAL_COMPACT_DIV_H);
        }

        // 输入偏大但输出可在 4 行内完整放下时，优先保证输出全部展示
        if (needOutRows <= 4) {
            int inRows = DUAL_MAX_TOTAL_ROWS - needOutRows;
            int inY = MATRIX_Y;
            int divY = inY + inRows * MATRIX_STEP + 1;
            int outY = divY + DUAL_COMPACT_DIV_H + 1;
            return new LayoutPlan(
                    LayoutMode.DUAL_MATRIX,
                    MATRIX_COLS, inRows, MATRIX_X, inY, MATRIX_STEP,
                    MATRIX_COLS, needOutRows, MATRIX_X, outY, MATRIX_STEP,
                    false, 0, 0, 0, 0, divY, DUAL_COMPACT_DIV_H);
        }

        // 超大量输出（>50 项或与多输入共存 >40 项）：上方输入 + 下方 JEI 可滚动输出网格
        int inRows = safeIn <= MATRIX_COLS ? 1 : 2;
        int inY = MATRIX_Y;
        int divY = inY + inRows * MATRIX_STEP + 1;
        if (scrollSupported) {
            int divH = inRows == 1 ? 8 : 10;
            int scrollRows = inRows == 1 ? 4 : 3;
            int scrollY = inRows == 1 ? 46 : 64;
            return new LayoutPlan(
                    LayoutMode.DUAL_MATRIX,
                    MATRIX_COLS, inRows, MATRIX_X, inY, MATRIX_STEP,
                    SCROLL_OUT_COLS, scrollRows, MATRIX_X, scrollY, SLOT_STEP,
                    true, SCROLL_OUT_COLS, scrollRows, MATRIX_X, scrollY, divY, divH);
        }
        int outRows = DUAL_MAX_TOTAL_ROWS - inRows;
        int outY = divY + DUAL_COMPACT_DIV_H + 1;
        return new LayoutPlan(
                LayoutMode.DUAL_MATRIX,
                MATRIX_COLS, inRows, MATRIX_X, inY, MATRIX_STEP,
                MATRIX_COLS, outRows, MATRIX_X, outY, MATRIX_STEP,
                false, 0, 0, 0, 0, divY, DUAL_COMPACT_DIV_H);
    }

    @Override
    public void createRecipeExtras(IRecipeExtrasBuilder builder, AstralJeiRecipe recipe, IFocusGroup focuses) {
        if (!isScrollGridSupported()) {
            return;
        }
        int displayedInputs = builder.getRecipeSlots().getSlots(RecipeIngredientRole.INPUT).size();
        LayoutPlan plan = computeLayout(displayedInputs, recipe.outputs().size(), true);
        if (!plan.scrollOutputs()) {
            return;
        }
        List<IRecipeSlotDrawable> outputSlots = builder.getRecipeSlots().getSlots(RecipeIngredientRole.OUTPUT);
        if (outputSlots.isEmpty()) {
            return;
        }
        try {
            builder.addScrollGridWidget(outputSlots, plan.scrollCols(), plan.scrollRows())
                    .setPosition(plan.scrollX(), plan.scrollY());
        } catch (Throwable ignored) {
            scrollGridSupported = false;
        }
    }

    private static boolean isScrollGridSupported() {
        if (scrollGridSupported != null) {
            return scrollGridSupported;
        }
        try {
            IRecipeLayoutBuilder.class.getMethod("addSlot", RecipeIngredientRole.class);
            IRecipeExtrasBuilder.class.getMethod("addScrollGridWidget", List.class, int.class, int.class);
            scrollGridSupported = true;
        } catch (Throwable ignored) {
            scrollGridSupported = false;
        }
        return scrollGridSupported;
    }

    @Override
    public void draw(AstralJeiRecipe recipe, IRecipeSlotsView recipeSlotsView,
                     GuiGraphics graphics, double mouseX, double mouseY) {
        int accent = multiblock ? 0xFFE3B34C : 0xFF38D3E8;
        int accentDim = multiblock ? 0x55E3B34C : 0x5538D3E8;
        int headerBg = multiblock ? 0xFF1A1710 : 0xFF0E1B24;
        int outputBorder = multiblock ? 0xFF6B5326 : 0xFF225C6A;

        // 全息暗色底板与边框
        graphics.fill(0, 0, WIDTH, HEIGHT, 0xFF0C121B);
        graphics.fill(0, 0, WIDTH, 1, accentDim);
        graphics.fill(0, HEIGHT - 1, WIDTH, HEIGHT, accentDim);
        graphics.fill(0, 0, 1, HEIGHT, accentDim);
        graphics.fill(WIDTH - 1, 0, WIDTH, HEIGHT, accentDim);

        // 顶部机器来源栏
        graphics.fill(1, 1, WIDTH - 1, 16, headerBg);
        graphics.fill(1, 16, WIDTH - 1, 17, accentDim);

        Font font = Minecraft.getInstance().font;
        Component sourceLabel = formatSourceLabel(recipe.type());
        Component tagLabel = Component.translatable(
                multiblock ? "jei.ae2_lunyi.astral.badge.multiblock" : "jei.ae2_lunyi.astral.badge.normal");
        int tagW = font.width(tagLabel);
        int maxSourceW = WIDTH - tagW - 14;
        var trimmedSource = font.substrByWidth(sourceLabel, Math.max(24, maxSourceW));
        graphics.drawString(font, trimmedSource.getString(), 5, 5, accent, false);
        graphics.drawString(font, tagLabel, WIDTH - tagW - 5, 5, 0xFFB8CADB, false);

        int displayedInputs = recipeSlotsView.getSlotViews(RecipeIngredientRole.INPUT).size();
        int totalOutputs = recipe.outputs().size();
        LayoutPlan plan = computeLayout(displayedInputs, totalOutputs, isScrollGridSupported());

        switch (plan.mode()) {
            case INPUT_MATRIX -> {
                drawCompactGrid(graphics, plan.inX(), plan.inY(),
                        plan.inCols(), plan.inRows(), displayedInputs, 0xFF1E3245);
                graphics.fill(4, 100, WIDTH - 4, 101, accentDim);
                drawArrow(graphics, 12, 106, accent, accentDim);
                graphics.drawString(font, "∞", 4, 107, accent, false);

                int outputCount = Math.min(totalOutputs, MAX_MATRIX_OUTPUTS);
                for (int i = 0; i < MAX_MATRIX_OUTPUTS; i++) {
                    int sx = MATRIX_OUT_X - 1 + i * SLOT_STEP;
                    int sy = MATRIX_OUT_Y - 1;
                    drawSlotFrame(graphics, sx, sy, i < outputCount, outputBorder);
                }
            }
            case OUTPUT_EXPANDED -> {
                drawCompactGrid(graphics, plan.inX(), plan.inY(),
                        plan.inCols(), plan.inRows(), displayedInputs, 0xFF1E3245);
                drawCompactGrid(graphics, plan.outX(), plan.outY(),
                        plan.outCols(), plan.outRows(), totalOutputs, outputBorder);
                drawCompactArrow(graphics, OUT_EXP_ARROW_X, OUT_EXP_ARROW_Y, accent, accentDim);
                String inf = "∞";
                int infW = font.width(inf);
                graphics.drawString(font, inf, OUT_EXP_ARROW_X + (16 - infW) / 2, OUT_EXP_ARROW_Y - 12, accent, false);
            }
            case DUAL_MATRIX -> {
                drawCompactGrid(graphics, plan.inX(), plan.inY(),
                        plan.inCols(), plan.inRows(), displayedInputs, 0xFF1E3245);
                drawDualDivider(graphics, font, plan.divY(), plan.divHeight(), accent, accentDim);
                if (plan.scrollOutputs()) {
                    int scrollH = plan.scrollRows() * SLOT_STEP;
                    graphics.fill(plan.scrollX() - 1, plan.scrollY() - 1,
                            plan.scrollX() + SCROLL_OUT_WIDTH + 1, plan.scrollY() + scrollH + 1, outputBorder);
                    graphics.fill(plan.scrollX(), plan.scrollY(),
                            plan.scrollX() + SCROLL_OUT_WIDTH, plan.scrollY() + scrollH, 0xFF0E1520);
                } else {
                    drawCompactGrid(graphics, plan.outX(), plan.outY(),
                            plan.outCols(), plan.outRows(), totalOutputs, outputBorder);
                }
            }
            case STANDARD -> {
                int inputCount = Math.min(displayedInputs, MAX_STD_INPUTS);
                for (int i = 0; i < MAX_STD_INPUTS; i++) {
                    int sx = INPUT_X + (i % INPUT_COLS) * SLOT_STEP;
                    int sy = INPUT_Y + (i / INPUT_COLS) * SLOT_STEP;
                    drawSlotFrame(graphics, sx, sy, i < inputCount, 0xFF284257);
                }

                int outputCount = Math.min(totalOutputs, MAX_STD_OUTPUTS);
                for (int i = 0; i < MAX_STD_OUTPUTS; i++) {
                    int sx = OUTPUT_X + (i % OUTPUT_COLS) * SLOT_STEP;
                    int sy = OUTPUT_Y + (i / OUTPUT_COLS) * SLOT_STEP;
                    drawSlotFrame(graphics, sx, sy, i < outputCount, outputBorder);
                }

                drawArrow(graphics, ARROW_X, ARROW_Y, accent, accentDim);
                String inf = "∞";
                int infW = font.width(inf);
                graphics.drawString(font, inf, ARROW_X + (32 - infW) / 2, ARROW_Y - 12, accent, false);
            }
        }
    }

    @Override
    public void getTooltip(ITooltipBuilder tooltip, AstralJeiRecipe recipe,
                           IRecipeSlotsView recipeSlotsView, double mouseX, double mouseY) {
        int displayedInputs = recipeSlotsView.getSlotViews(RecipeIngredientRole.INPUT).size();
        LayoutPlan plan = computeLayout(displayedInputs, recipe.outputs().size(), isScrollGridSupported());
        boolean inHeader = mouseY >= 0 && mouseY <= 17;
        boolean inArrow = switch (plan.mode()) {
            case INPUT_MATRIX -> mouseX >= 2 && mouseX <= 46 && mouseY >= 100 && mouseY <= HEIGHT;
            case OUTPUT_EXPANDED -> mouseX >= 54 && mouseX <= 75 && mouseY >= 36 && mouseY <= 102;
            case DUAL_MATRIX -> mouseX >= 6 && mouseX <= WIDTH - 6
                    && mouseY >= plan.divY() - 1 && mouseY <= plan.divY() + plan.divHeight() + 1;
            case STANDARD -> mouseX >= 77 && mouseX <= 115 && mouseY >= 36 && mouseY <= 92;
        };
        if (!inHeader && !inArrow) {
            return;
        }
        tooltip.add(Component.translatable("jei.ae2_lunyi.astral.tooltip.parallel")
                .withStyle(multiblock ? ChatFormatting.GOLD : ChatFormatting.AQUA));
        tooltip.add(Component.translatable("jei.ae2_lunyi.astral.tooltip.type", formatSourceLabel(recipe.type()))
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("jei.ae2_lunyi.astral.tooltip.id", recipe.id())
                .withStyle(ChatFormatting.DARK_GRAY));
        int maxIn = plan.inputCapacity();
        int maxOut = plan.outputCapacity();
        if (recipe.inputs().size() > maxIn) {
            tooltip.add(Component.translatable("jei.ae2_lunyi.astral.tooltip.more_inputs",
                            recipe.inputs().size() - maxIn)
                    .withStyle(ChatFormatting.YELLOW));
        }
        if (recipe.outputs().size() > maxOut) {
            tooltip.add(Component.translatable("jei.ae2_lunyi.astral.tooltip.more_outputs",
                            recipe.outputs().size() - maxOut)
                    .withStyle(ChatFormatting.YELLOW));
        }
    }

    private static void drawSlotFrame(GuiGraphics graphics, int x, int y, boolean occupied, int activeBorder) {
        int bg = occupied ? 0xFF131D2B : 0xFF0E1520;
        int border = occupied ? activeBorder : 0xFF1A2533;
        graphics.fill(x, y, x + 18, y + 18, border);
        graphics.fill(x + 1, y + 1, x + 17, y + 17, bg);
    }

    private static void drawCompactGrid(GuiGraphics graphics, int x, int y,
                                        int cols, int rows, int occupiedCount, int borderColor) {
        int w = cols * MATRIX_STEP;
        int h = rows * MATRIX_STEP;
        graphics.fill(x - 1, y - 1, x + w + 1, y + h + 1, borderColor);
        graphics.fill(x, y, x + w, y + h, 0xFF0E1520);
        int limit = Math.min(occupiedCount, cols * rows);
        for (int i = 0; i < limit; i++) {
            int sx = x + (i % cols) * MATRIX_STEP;
            int sy = y + (i / cols) * MATRIX_STEP;
            graphics.fill(sx, sy, sx + MATRIX_STEP, sy + MATRIX_STEP, 0xFF162231);
            graphics.fill(sx, sy, sx + MATRIX_STEP, sy + 1, 0xFF1E2E40);
            graphics.fill(sx, sy, sx + 1, sy + MATRIX_STEP, 0xFF1E2E40);
        }
    }

    private static void drawArrow(GuiGraphics graphics, int x, int y, int accent, int dim) {
        // 杆身
        graphics.fill(x + 2, y + 3, x + 23, y + 7, dim);
        graphics.fill(x + 2, y + 4, x + 23, y + 6, accent);
        // 箭头尖端
        graphics.fill(x + 23, y + 1, x + 25, y + 9, accent);
        graphics.fill(x + 25, y + 2, x + 27, y + 8, accent);
        graphics.fill(x + 27, y + 3, x + 29, y + 7, accent);
        graphics.fill(x + 29, y + 4, x + 31, y + 6, accent);
    }

    private static void drawCompactArrow(GuiGraphics graphics, int x, int y, int accent, int dim) {
        graphics.fill(x + 1, y + 2, x + 10, y + 6, dim);
        graphics.fill(x + 1, y + 3, x + 10, y + 5, accent);
        graphics.fill(x + 10, y, x + 11, y + 8, accent);
        graphics.fill(x + 11, y + 1, x + 12, y + 7, accent);
        graphics.fill(x + 12, y + 2, x + 13, y + 6, accent);
        graphics.fill(x + 13, y + 3, x + 15, y + 5, accent);
    }

    private static void drawDualDivider(GuiGraphics graphics, Font font, int divY, int divHeight,
                                        int accent, int dim) {
        int centerX = WIDTH / 2;
        if (divHeight < 8) {
            int lineY = divY + Math.max(0, divHeight / 2);
            graphics.fill(8, lineY, WIDTH - 8, lineY + 1, dim);
            graphics.fill(centerX - 8, lineY, centerX + 8, lineY + 1, accent);
            return;
        }
        int midY = divY + divHeight / 2;
        graphics.fill(8, midY, centerX - 12, midY + 1, dim);
        graphics.fill(centerX + 12, midY, WIDTH - 8, midY + 1, dim);
        // 向下小箭头
        graphics.fill(centerX - 1, midY - 3, centerX + 1, midY, accent);
        graphics.fill(centerX - 3, midY, centerX + 3, midY + 1, accent);
        graphics.fill(centerX - 2, midY + 1, centerX + 2, midY + 2, accent);
        graphics.fill(centerX - 1, midY + 2, centerX + 1, midY + 3, accent);
        graphics.drawString(font, "∞", centerX - 20, midY - 4, accent, false);
    }

    private IIngredientManager activeIngredientManager() {
        var runtime = JeiRuntimeHolder.get();
        return runtime != null ? runtime.getIngredientManager() : ingredientManager;
    }

    // ------------------------------------------------------------------
    // 原料解析与校验（物品 / 流体 / Mekanism 化学品 / AppliedFlux FE）
    // ------------------------------------------------------------------

    /** 判断该配方在当前客户端注册表中是否至少有 1 个可渲染输入与 1 个可渲染输出。 */
    public static boolean isDisplayable(AstralJeiRecipe recipe, IIngredientManager manager) {
        if (recipe == null || recipe.inputs().isEmpty() || recipe.outputs().isEmpty()) {
            return false;
        }
        boolean inputPreferChemical = inputPreferChemical(recipe.type());
        boolean outputPreferChemical = outputPreferChemical(recipe.type());
        boolean hasInput = false;
        for (var slot : recipe.inputs()) {
            for (String id : slot.ids()) {
                if (canResolve(id, inputPreferChemical, manager)) {
                    hasInput = true;
                    break;
                }
            }
            if (hasInput) {
                break;
            }
        }
        if (!hasInput) {
            return false;
        }
        for (var out : recipe.outputs()) {
            if (canResolve(out.id(), outputPreferChemical, manager)) {
                return true;
            }
        }
        return false;
    }

    private static boolean canResolve(String id, boolean preferChemical, IIngredientManager manager) {
        if (id == null || id.isEmpty()) {
            return false;
        }
        if (isFluxId(id)) {
            return wrapFluxItem(id, 1L) != null;
        }
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl == null) {
            return false;
        }
        if (hasItem(rl)) {
            return true;
        }
        if (preferChemical) {
            if (createChemicalStack(rl, 1L) != null && supportsChemical(manager)) {
                return true;
            }
            return hasFluid(rl);
        }
        if (hasFluid(rl)) {
            return true;
        }
        return createChemicalStack(rl, 1L) != null && supportsChemical(manager);
    }

    private record RecipeComponents(
            Map<String, ItemStack> inputs,
            Map<String, ItemStack> outputs,
            List<ItemStack> distinctInputs
    ) {
        static final RecipeComponents EMPTY = new RecipeComponents(Map.of(), Map.of(), List.of());
    }

    private static boolean allIdsAreItems(List<String> ids) {
        for (String id : ids) {
            if (isFluxId(id)) {
                return false;
            }
            ResourceLocation rl = ResourceLocation.tryParse(id);
            if (rl == null || !hasItem(rl)) {
                return false;
            }
        }
        return !ids.isEmpty();
    }

    /**
     * 从客户端本地的 {@code RecipeManager} 补全带 DataComponents 的真实物品栈
     * （例如无尽贪婪奇点 {@code singularity_id}、Extended Crafting 奇点、丰产蜜蜂蜜脾与蜜脾块 {@code bee_type} 等）。
     * <p>
     * 当同一配方包含多个「物品 ID 相同但 DataComponents 不同」的输入时（如终极奇点 48 种奇点、永恒奇点 27 种奇点），
     * 会同时在 {@link RecipeComponents#distinctInputs()} 返回按真实组件去重合并后的完整物品列表，避免被合并成单一奇点 × N。
     */
    private static RecipeComponents resolveClientRecipeComponents(String recipeId) {
        if (recipeId == null || recipeId.isEmpty()) {
            return RecipeComponents.EMPTY;
        }
        boolean isCombBlock = recipeId.endsWith(COMB_BLOCK_SUFFIX);
        String lookupId = isCombBlock
                ? recipeId.substring(0, recipeId.length() - COMB_BLOCK_SUFFIX.length())
                : recipeId;
        ResourceLocation rl = ResourceLocation.tryParse(lookupId);
        if (rl == null) {
            return RecipeComponents.EMPTY;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null) {
            return RecipeComponents.EMPTY;
        }
        var holderOpt = mc.level.getRecipeManager().byKey(rl);
        if (holderOpt.isEmpty()) {
            return RecipeComponents.EMPTY;
        }
        var mcRecipe = holderOpt.get().value();
        Map<String, ItemStack> inMap = null;
        Map<String, ItemStack> outMap = null;
        List<ItemStack> distinctInputs = List.of();
        try {
            var mcIngredients = mcRecipe.getIngredients();
            boolean hasCollision = false;
            for (var ing : mcIngredients) {
                if (ing == null || ing.isEmpty()) {
                    continue;
                }
                for (ItemStack stack : ing.getItems()) {
                    if (stack == null || stack.isEmpty() || stack.getComponentsPatch().isEmpty()) {
                        continue;
                    }
                    ResourceLocation itemKey = BuiltInRegistries.ITEM.getKey(stack.getItem());
                    if (itemKey == null) {
                        continue;
                    }
                    String keyStr = itemKey.toString();
                    if (inMap == null) {
                        inMap = new HashMap<>(4);
                    }
                    ItemStack prev = inMap.get(keyStr);
                    if (prev == null) {
                        inMap.put(keyStr, stack.copyWithCount(1));
                    } else if (!ItemStack.isSameItemSameComponents(prev, stack)) {
                        hasCollision = true;
                    }
                }
            }
            if (hasCollision) {
                distinctInputs = extractDistinctComponentInputs(mcIngredients);
            }
            // 丰产蜜蜂离心机：输入在公开字段 ingredient；若为合成的蜜脾块配方，则把 bee_type 组件拷贝到对应的蜜脾块物品上
            if (mcRecipe.getClass().getName().equals("cy.jdkdigital.productivebees.common.recipe.CentrifugeRecipe")) {
                Object rawIng = mcRecipe.getClass().getField("ingredient").get(mcRecipe);
                if (rawIng instanceof net.minecraft.world.item.crafting.Ingredient ing) {
                    if (isCombBlock) {
                        for (ItemStack combStack : ing.getItems()) {
                            ItemStack blockStack = toCombBlockStack(combStack);
                            if (!blockStack.isEmpty()) {
                                inMap = recordComponentStack(blockStack, inMap);
                            }
                        }
                    } else {
                        inMap = collectComponentStacks(ing, inMap);
                    }
                }
                Object rawOut = mcRecipe.getClass().getMethod("getRecipeOutputs").invoke(mcRecipe);
                if (rawOut instanceof Map<?, ?> map) {
                    for (Object k : map.keySet()) {
                        if (k instanceof ItemStack st) {
                            outMap = recordComponentStack(st, outMap);
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
            // 忽略特殊配方反射差异
        }
        try {
            ItemStack result = mcRecipe.getResultItem(mc.level.registryAccess());
            outMap = recordComponentStack(result, outMap);
        } catch (Throwable ignored) {
            // 某些动态配方在无上下文时不支持 getResultItem
        }
        if (inMap == null && outMap == null && distinctInputs.isEmpty()) {
            return RecipeComponents.EMPTY;
        }
        return new RecipeComponents(
                inMap == null ? Map.of() : inMap,
                outMap == null ? Map.of() : outMap,
                distinctInputs);
    }

    /** 将带相同物品 ID 但不同 DataComponents 的输入按 {@code isSameItemSameComponents} 精确合并，保留所有不同奇点。 */
    private static List<ItemStack> extractDistinctComponentInputs(
            List<net.minecraft.world.item.crafting.Ingredient> ingredients) {
        List<ItemStack> merged = new java.util.ArrayList<>();
        for (var ing : ingredients) {
            if (ing == null || ing.isEmpty()) {
                continue;
            }
            ItemStack[] items = ing.getItems();
            if (items.length == 0 || items[0].isEmpty()) {
                continue;
            }
            ItemStack sample = items[0];
            int addCount = Math.max(1, sample.getCount());
            boolean found = false;
            for (int i = 0; i < merged.size(); i++) {
                ItemStack existing = merged.get(i);
                if (ItemStack.isSameItemSameComponents(existing, sample)) {
                    int next = (int) Math.min(MAX_ITEM_STACK_DISPLAY, (long) existing.getCount() + addCount);
                    merged.set(i, existing.copyWithCount(next));
                    found = true;
                    break;
                }
            }
            if (!found) {
                merged.add(sample.copyWithCount(addCount));
            }
        }
        return List.copyOf(merged);
    }

    /** 将单蜜脾物品栈转换为对应的蜜脾块物品栈（保留 bee_type 组件）。 */
    static ItemStack toCombBlockStack(ItemStack singleComb) {
        if (singleComb == null || singleComb.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(singleComb.getItem());
        if (itemId == null) {
            return ItemStack.EMPTY;
        }
        String blockIdStr = singleCombToBlockId(itemId.toString());
        if (blockIdStr == null) {
            return ItemStack.EMPTY;
        }
        ResourceLocation blockRl = ResourceLocation.tryParse(blockIdStr);
        if (blockRl == null || !hasItem(blockRl)) {
            return ItemStack.EMPTY;
        }
        ItemStack blockStack = new ItemStack(BuiltInRegistries.ITEM.get(blockRl), 1);
        if (!singleComb.getComponentsPatch().isEmpty()) {
            blockStack.applyComponents(singleComb.getComponentsPatch());
        }
        return blockStack;
    }

    /** 单蜜脾 ID → 对应蜜脾块 ID；无法映射返回 null。 */
    static String singleCombToBlockId(String singleCombId) {
        if (singleCombId == null) {
            return null;
        }
        return switch (singleCombId) {
            case "minecraft:honeycomb" -> "minecraft:honeycomb_block";
            case "productivebees:configurable_honeycomb" -> "productivebees:configurable_comb";
            case "productivebees:honeycomb_ghostly" -> "productivebees:comb_ghostly";
            case "productivebees:honeycomb_milky" -> "productivebees:comb_milky";
            case "productivebees:honeycomb_powdery" -> "productivebees:comb_powdery";
            default -> null;
        };
    }

    private static Map<String, ItemStack> collectComponentStacks(
            net.minecraft.world.item.crafting.Ingredient ing, Map<String, ItemStack> map) {
        if (ing == null || ing.isEmpty()) {
            return map;
        }
        for (ItemStack stack : ing.getItems()) {
            map = recordComponentStack(stack, map);
        }
        return map;
    }

    private static Map<String, ItemStack> recordComponentStack(ItemStack stack, Map<String, ItemStack> map) {
        if (stack == null || stack.isEmpty() || stack.getComponentsPatch().isEmpty()) {
            return map;
        }
        ResourceLocation key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (key == null) {
            return map;
        }
        if (map == null) {
            map = new HashMap<>(4);
        }
        map.putIfAbsent(key.toString(), stack.copyWithCount(1));
        return map;
    }

    private static ItemStack buildDisplayItemStack(String id, ResourceLocation rl, long amount,
                                                   Map<String, ItemStack> componentTemplates) {
        int displayCount = (int) Math.min(Math.max(1L, amount), MAX_ITEM_STACK_DISPLAY);
        ItemStack template = componentTemplates.get(id);
        if (template != null && !template.isEmpty()) {
            return template.copyWithCount(displayCount);
        }
        Item item = BuiltInRegistries.ITEM.get(rl);
        return new ItemStack(item, displayCount);
    }

    private static void populateSlot(IRecipeSlotBuilder slot,
                                     List<String> ids,
                                     long amount,
                                     boolean preferChemical,
                                     IIngredientManager manager,
                                     Map<String, ItemStack> componentTemplates) {
        boolean hasFluidAdded = false;
        boolean hasLargeItemAmount = false;
        boolean hasFlux = false;

        for (String id : ids) {
            if (isFluxId(id)) {
                ItemStack wrapped = wrapFluxItem(id, amount);
                if (wrapped != null) {
                    slot.addItemStack(wrapped);
                    hasFlux = true;
                }
                continue;
            }
            ResourceLocation rl = ResourceLocation.tryParse(id);
            if (rl == null) {
                continue;
            }
            if (hasItem(rl)) {
                slot.addItemStack(buildDisplayItemStack(id, rl, amount, componentTemplates));
                if (amount > 64L) {
                    hasLargeItemAmount = true;
                }
                continue;
            }
            if (preferChemical) {
                if (tryAddChemical(slot, rl, amount, manager)) {
                    continue;
                }
                if (hasFluid(rl)) {
                    slot.addFluidStack(BuiltInRegistries.FLUID.get(rl), Math.max(1L, amount));
                    hasFluidAdded = true;
                }
            } else {
                if (hasFluid(rl)) {
                    slot.addFluidStack(BuiltInRegistries.FLUID.get(rl), Math.max(1L, amount));
                    hasFluidAdded = true;
                    continue;
                }
                tryAddChemical(slot, rl, amount, manager);
            }
        }

        if (hasFluidAdded) {
            slot.setFluidRenderer(Math.max(1000L, amount), false, 16, 16);
        }
        if (hasLargeItemAmount) {
            long exact = amount;
            slot.addRichTooltipCallback((slotView, tooltip) -> tooltip.add(
                    Component.translatable("jei.ae2_lunyi.astral.tooltip.exact_amount", formatNumber(exact))
                            .withStyle(ChatFormatting.AQUA)));
        } else if (hasFlux) {
            long exact = amount;
            slot.addRichTooltipCallback((slotView, tooltip) -> tooltip.add(
                    Component.translatable("jei.ae2_lunyi.astral.tooltip.energy_amount", formatNumber(exact))
                            .withStyle(ChatFormatting.GOLD)));
        }
    }

    private static void populateAcceptor(IIngredientAcceptor<?> acceptor,
                                         List<String> ids,
                                         long amount,
                                         boolean preferChemical,
                                         IIngredientManager manager,
                                         Map<String, ItemStack> componentTemplates) {
        for (String id : ids) {
            if (isFluxId(id)) {
                ItemStack wrapped = wrapFluxItem(id, amount);
                if (wrapped != null) {
                    acceptor.addItemStack(wrapped);
                }
                continue;
            }
            ResourceLocation rl = ResourceLocation.tryParse(id);
            if (rl == null) {
                continue;
            }
            if (hasItem(rl)) {
                acceptor.addItemStack(buildDisplayItemStack(id, rl, amount, componentTemplates));
                continue;
            }
            if (preferChemical) {
                if (tryAddChemical(acceptor, rl, amount, manager)) {
                    continue;
                }
                if (hasFluid(rl)) {
                    acceptor.addFluidStack(BuiltInRegistries.FLUID.get(rl), Math.max(1L, amount));
                }
            } else {
                if (hasFluid(rl)) {
                    acceptor.addFluidStack(BuiltInRegistries.FLUID.get(rl), Math.max(1L, amount));
                    continue;
                }
                tryAddChemical(acceptor, rl, amount, manager);
            }
        }
    }

    private static boolean hasItem(ResourceLocation rl) {
        if (!BuiltInRegistries.ITEM.containsKey(rl)) {
            return false;
        }
        return BuiltInRegistries.ITEM.get(rl) != Items.AIR;
    }

    private static boolean hasFluid(ResourceLocation rl) {
        if (!BuiltInRegistries.FLUID.containsKey(rl)) {
            return false;
        }
        Fluid fluid = BuiltInRegistries.FLUID.get(rl);
        return fluid != Fluids.EMPTY;
    }

    private static boolean isMekanismType(String type) {
        return type != null && (type.startsWith("mekanism:") || type.startsWith("mekanismgenerators:"));
    }

    static boolean inputPreferChemical(String type) {
        if ("mekanism:rotary_fluid_to_chemical".equals(type)) {
            return false;
        }
        if ("mekanism:rotary_chemical_to_fluid".equals(type)) {
            return true;
        }
        return isMekanismType(type);
    }

    static boolean outputPreferChemical(String type) {
        if ("mekanism:rotary_fluid_to_chemical".equals(type)) {
            return true;
        }
        if ("mekanism:rotary_chemical_to_fluid".equals(type)) {
            return false;
        }
        return isMekanismType(type);
    }

    private static boolean isFluxId(String id) {
        return "appflux:fe".equals(id) || "appflux:eu".equals(id);
    }

    private static boolean supportsChemical(IIngredientManager manager) {
        return manager != null && ModList.get().isLoaded("mekanism");
    }

    private static boolean tryAddChemical(IIngredientAcceptor<?> acceptor,
                                          ResourceLocation rl,
                                          long amount,
                                          IIngredientManager manager) {
        if (manager == null) {
            return false;
        }
        Object chemStack = createChemicalStack(rl, Math.max(1L, amount));
        if (chemStack == null) {
            return false;
        }
        try {
            Optional<ITypedIngredient<Object>> typed = manager.createTypedIngredient(chemStack, false);
            if (typed.isPresent()) {
                acceptor.addTypedIngredient(typed.get());
                return true;
            }
        } catch (Throwable ignored) {
            // JEI 未注册 Mekanism 化学品类型时跳过
        }
        return false;
    }

    private static Object createChemicalStack(ResourceLocation rl, long amount) {
        initMekanism();
        if (mekChemicalRegistry == null || mekRegistryGet == null || mekChemicalStackCtor == null) {
            return null;
        }
        try {
            Object raw = mekRegistryGet.invoke(mekChemicalRegistry, rl);
            Object chemical = raw instanceof Optional<?> opt ? opt.orElse(null) : raw;
            if (chemical == null) {
                return null;
            }
            return mekChemicalStackCtor.newInstance(chemical, amount);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void initMekanism() {
        if (mekChecked) {
            return;
        }
        mekChecked = true;
        if (!ModList.get().isLoaded("mekanism")) {
            return;
        }
        try {
            Class<?> api = Class.forName("mekanism.api.MekanismAPI");
            mekChemicalRegistry = api.getField("CHEMICAL_REGISTRY").get(null);
            mekRegistryGet = mekChemicalRegistry.getClass().getMethod("get", ResourceLocation.class);
            Class<?> stackClass = Class.forName("mekanism.api.chemical.ChemicalStack");
            Class<?> chemClass = Class.forName("mekanism.api.chemical.Chemical");
            mekChemicalStackCtor = stackClass.getConstructor(chemClass, long.class);
        } catch (Throwable ignored) {
            mekChemicalRegistry = null;
        }
    }

    private static ItemStack wrapFluxItem(String id, long amount) {
        initFlux();
        Object key = "appflux:eu".equals(id) ? fluxEuKey : fluxFeKey;
        if (key == null || aeWrapGenericStack == null) {
            return null;
        }
        try {
            Object stack = aeWrapGenericStack.invoke(null, key, Math.max(1L, amount));
            return stack instanceof ItemStack itemStack && !itemStack.isEmpty() ? itemStack : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void initFlux() {
        if (fluxChecked) {
            return;
        }
        fluxChecked = true;
        if (!ModList.get().isLoaded("appflux") || !ModList.get().isLoaded("ae2")) {
            return;
        }
        try {
            Class<?> fluxKeyCls = Class.forName("com.glodblock.github.appflux.common.me.key.FluxKey");
            Class<?> energyTypeCls = Class.forName("com.glodblock.github.appflux.common.me.key.type.EnergyType");
            Method ofMethod = fluxKeyCls.getMethod("of", energyTypeCls);
            Object feEnum = energyTypeCls.getField("FE").get(null);
            fluxFeKey = ofMethod.invoke(null, feEnum);
            try {
                Object euEnum = energyTypeCls.getField("GTEU").get(null);
                fluxEuKey = ofMethod.invoke(null, euEnum);
            } catch (Throwable ignored) {
                fluxEuKey = null;
            }
            Class<?> aeKeyCls = Class.forName("appeng.api.stacks.AEKey");
            Class<?> genericStackCls = Class.forName("appeng.api.stacks.GenericStack");
            aeWrapGenericStack = genericStackCls.getMethod("wrapInItemStack", aeKeyCls, long.class);
        } catch (Throwable ignored) {
            fluxFeKey = null;
            aeWrapGenericStack = null;
        }
    }

    // ------------------------------------------------------------------
    // 机器来源显示文案（优先内置精准汉化 + 动态继承 JEI 全模组已汉化分类标题）
    // ------------------------------------------------------------------

    private static Map<String, Component> jeiTitleCache = Map.of();
    private static String jeiTitleCacheLang = "";
    private static final Map<String, Component> RESOLVED_LABEL_CACHE = new HashMap<>();
    private static String resolvedLabelLang = "";

    public static void invalidateTitleCache() {
        jeiTitleCache = Map.of();
        jeiTitleCacheLang = "";
        RESOLVED_LABEL_CACHE.clear();
        resolvedLabelLang = "";
    }

    static Component formatSourceLabel(String type) {
        if (type == null || type.isEmpty()) {
            return Component.translatable("jei.ae2_lunyi.astral.source.unknown");
        }
        String currentLang = currentLanguageCode();
        if (!currentLang.equals(resolvedLabelLang)) {
            RESOLVED_LABEL_CACHE.clear();
            resolvedLabelLang = currentLang;
        }
        return RESOLVED_LABEL_CACHE.computeIfAbsent(type, AstralJeiCategory::resolveSourceLabelUncached);
    }

    private static Component resolveSourceLabelUncached(String type) {
        // 1. 内置精准翻译（覆盖原版全部序列化器与常见多方块/科技模组）
        String directKey = knownSourceKey(type);
        if (directKey != null) {
            return Component.translatable(directKey);
        }
        if (type.startsWith("minecraft:crafting_special_")
                || "minecraft:crafting_transmute".equals(type)
                || "minecraft:crafting_decorated_pot".equals(type)) {
            return Component.translatable("jei.ae2_lunyi.astral.source.crafting_special");
        }
        if (type.startsWith("mbd2:")) {
            Component machine = lookupJeiOrRegistryTitle(type);
            return machine != null
                    ? Component.translatable("jei.ae2_lunyi.astral.source.mbd2", machine)
                    : Component.translatable("jei.ae2_lunyi.astral.source.mbd2", prettyPath(type));
        }
        if (type.startsWith("modular_machinery_reborn:") || type.startsWith("mmcr:")) {
            Component machine = lookupJeiOrRegistryTitle(type);
            return machine != null
                    ? Component.translatable("jei.ae2_lunyi.astral.source.mmcr", machine)
                    : Component.translatable("jei.ae2_lunyi.astral.source.mmcr", prettyPath(type));
        }

        // 2. 动态继承 JEI 中其他模组已经汉化好的分类标题（自动兼容整合包汉化材质包！）
        Component fromJei = lookupJeiCategoryTitle(type);
        if (fromJei != null) {
            return fromJei;
        }

        // 3. 查询方块/物品注册名（如 modern_industrialization:macerator 等与机器方块同名的配方类型）
        Component fromRegistry = lookupBlockOrItemTitle(type);
        if (fromRegistry != null) {
            return fromRegistry;
        }

        // 4. 查询常见语言键约定（jei.<ns>.<path> / gui.<ns>.category.<path> / recipe.<ns>.<path> 等）
        Component fromI18n = lookupCommonLangKeys(type);
        if (fromI18n != null) {
            return fromI18n;
        }

        // 5. 按路径语义兜底（避免生硬显示英文 serializer 原始名）
        ResourceLocation rl = ResourceLocation.tryParse(type);
        if (rl != null) {
            String ns = rl.getNamespace();
            String path = rl.getPath();
            String modDisplay = resolveModDisplayName(ns);
            if (path.contains("shapeless")) {
                return Component.translatable("jei.ae2_lunyi.astral.source.mod_crafting_shapeless", modDisplay);
            }
            if (path.contains("shaped") || path.contains("crafting")) {
                return Component.translatable("jei.ae2_lunyi.astral.source.mod_crafting", modDisplay);
            }
            if (path.contains("smelt")) {
                return Component.translatable("jei.ae2_lunyi.astral.source.mod_smelting", modDisplay);
            }
            return Component.literal(modDisplay + " · " + humanizePath(path));
        }
        return Component.literal(type);
    }

    /** 公开给单元测试校验常见配方类型的映射键。 */
    static String knownSourceKey(String type) {
        return switch (type) {
            // 原版
            case "minecraft:crafting", "minecraft:crafting_shaped" -> "jei.ae2_lunyi.astral.source.crafting_shaped";
            case "minecraft:crafting_shapeless" -> "jei.ae2_lunyi.astral.source.crafting_shapeless";
            case "minecraft:smelting" -> "jei.ae2_lunyi.astral.source.smelting";
            case "minecraft:blasting" -> "jei.ae2_lunyi.astral.source.blasting";
            case "minecraft:smoking" -> "jei.ae2_lunyi.astral.source.smoking";
            case "minecraft:campfire_cooking" -> "jei.ae2_lunyi.astral.source.campfire";
            case "minecraft:stonecutting" -> "jei.ae2_lunyi.astral.source.stonecutting";
            case "minecraft:smithing", "minecraft:smithing_transform", "minecraft:smithing_trim" ->
                    "jei.ae2_lunyi.astral.source.smithing";
            // Mekanism 多方块
            case "mekanismgenerators:fission" -> "jei.ae2_lunyi.astral.source.mek_fission";
            case "mekanismgenerators:fusion" -> "jei.ae2_lunyi.astral.source.mek_fusion";
            case "mekanismgenerators:turbine" -> "jei.ae2_lunyi.astral.source.mek_turbine";
            case "mekanism:boiler" -> "jei.ae2_lunyi.astral.source.mek_boiler";
            case "mekanism:sps" -> "jei.ae2_lunyi.astral.source.mek_sps";
            // Mekanism 单方块机器
            case "mekanism:metallurgic_infusing" -> "jei.ae2_lunyi.astral.source.mek_infusing";
            case "mekanism:enriching" -> "jei.ae2_lunyi.astral.source.mek_enriching";
            case "mekanism:crushing" -> "jei.ae2_lunyi.astral.source.mek_crushing";
            case "mekanism:combining" -> "jei.ae2_lunyi.astral.source.mek_combining";
            case "mekanism:purifying" -> "jei.ae2_lunyi.astral.source.mek_purifying";
            case "mekanism:injecting" -> "jei.ae2_lunyi.astral.source.mek_injecting";
            case "mekanism:compressing" -> "jei.ae2_lunyi.astral.source.mek_compressing";
            case "mekanism:sawing" -> "jei.ae2_lunyi.astral.source.mek_sawing";
            case "mekanism:smelting" -> "jei.ae2_lunyi.astral.source.mek_smelting";
            case "mekanism:chemical_infusing" -> "jei.ae2_lunyi.astral.source.mek_chem_infusing";
            case "mekanism:oxidizing" -> "jei.ae2_lunyi.astral.source.mek_oxidizing";
            case "mekanism:dissolution" -> "jei.ae2_lunyi.astral.source.mek_dissolution";
            case "mekanism:washing" -> "jei.ae2_lunyi.astral.source.mek_washing";
            case "mekanism:crystallizing" -> "jei.ae2_lunyi.astral.source.mek_crystallizing";
            case "mekanism:reaction" -> "jei.ae2_lunyi.astral.source.mek_reaction";
            case "mekanism:centrifuging" -> "jei.ae2_lunyi.astral.source.mek_centrifuging";
            case "mekanism:activating" -> "jei.ae2_lunyi.astral.source.mek_activating";
            case "mekanism:separating" -> "jei.ae2_lunyi.astral.source.mek_separating";
            case "mekanism:evaporating" -> "jei.ae2_lunyi.astral.source.mek_evaporating";
            case "mekanism:rotary" -> "jei.ae2_lunyi.astral.source.mek_rotary";
            case "mekanism:rotary_fluid_to_chemical" -> "jei.ae2_lunyi.astral.source.mek_rotary_f2c";
            case "mekanism:rotary_chemical_to_fluid" -> "jei.ae2_lunyi.astral.source.mek_rotary_c2f";
            case "mekanism:painting" -> "jei.ae2_lunyi.astral.source.mek_painting";
            case "mekanism:pigment_extracting" -> "jei.ae2_lunyi.astral.source.mek_pigment_extracting";
            case "mekanism:pigment_mixing" -> "jei.ae2_lunyi.astral.source.mek_pigment_mixing";
            case "mekanism:nucleosynthesizing" -> "jei.ae2_lunyi.astral.source.mek_nucleosynthesizing";
            // 极限反应堆
            case "bigreactors:reactor", "biggerreactors:reactor" -> "jei.ae2_lunyi.astral.source.extreme_reactor";
            // AE2
            case "ae2:inscriber" -> "jei.ae2_lunyi.astral.source.ae2_inscriber";
            case "ae2:charger" -> "jei.ae2_lunyi.astral.source.ae2_charger";
            case "ae2:transform" -> "jei.ae2_lunyi.astral.source.ae2_transform";
            case "ae2:entropy" -> "jei.ae2_lunyi.astral.source.ae2_entropy";
            case "ae2cs:crystal_growth" -> "jei.ae2_lunyi.astral.source.ae2cs_crystal_growth";
            // 终极合成 / 无尽 / 等价交换
            case "extendedcrafting:shaped_table", "extendedcrafting:shapeless_table" ->
                    "jei.ae2_lunyi.astral.source.ext_table";
            case "extendedcrafting:compressor" -> "jei.ae2_lunyi.astral.source.ext_compressor";
            case "extendedcrafting:combination" -> "jei.ae2_lunyi.astral.source.ext_combination";
            case "extendedcrafting:shaped_ender_crafter", "extendedcrafting:shapeless_ender_crafter" ->
                    "jei.ae2_lunyi.astral.source.ext_ender_crafter";
            case "extendedcrafting:shaped_flux_crafter", "extendedcrafting:shapeless_flux_crafter" ->
                    "jei.ae2_lunyi.astral.source.ext_flux_crafter";
            case "extendedcrafting:ultimate_singularity" -> "jei.ae2_lunyi.astral.source.ext_ultimate_singularity";
            case "avaritia:shaped_table", "avaritia:shapeless_table", "avaritia:extreme_shaped",
                    "avaritia:extreme_shapeless" -> "jei.ae2_lunyi.astral.source.avaritia_table";
            case "avaritia:eternal_singularity" -> "jei.ae2_lunyi.astral.source.avaritia_eternal_singularity";
            case "avaritia:compressor" -> "jei.ae2_lunyi.astral.source.avaritia_compressor";
            case "draconicevolution:fusion_crafting" -> "jei.ae2_lunyi.astral.source.de_fusion";
            case "oritech:atomic_forge" -> "jei.ae2_lunyi.astral.source.oritech_atomic_forge";
            case "productivebees:centrifuge" -> "jei.ae2_lunyi.astral.source.pb_centrifuge";
            case "productivebees:block_centrifuge" -> "jei.ae2_lunyi.astral.source.pb_block_centrifuge";
            case "projecte:philocraft", "projecte:repair_talisman", "projecte:klein_star_upgrade" ->
                    "jei.ae2_lunyi.astral.source.projecte";
            default -> null;
        };
    }

    private static Component lookupJeiOrRegistryTitle(String type) {
        Component fromJei = lookupJeiCategoryTitle(type);
        return fromJei != null ? fromJei : lookupBlockOrItemTitle(type);
    }

    private static Component lookupJeiCategoryTitle(String type) {
        Map<String, Component> map = ensureJeiTitleCache();
        if (map.isEmpty()) {
            return null;
        }
        Component exact = map.get(type);
        if (exact != null) {
            return exact;
        }
        ResourceLocation rl = ResourceLocation.tryParse(type);
        if (rl == null) {
            return null;
        }
        String ns = rl.getNamespace();
        String path = rl.getPath();
        // 去掉常见的序列化器后缀再匹配 JEI 分类 UID（如 shaped_table / _recipe / _serializer）
        for (String suffix : new String[]{"_recipe", "_recipes", "_serializer", "_shaped", "_shapeless"}) {
            if (path.endsWith(suffix) && path.length() > suffix.length()) {
                Component stripped = map.get(ns + ":" + path.substring(0, path.length() - suffix.length()));
                if (stripped != null) {
                    return stripped;
                }
            }
        }
        for (String prefix : new String[]{"shaped_", "shapeless_"}) {
            if (path.startsWith(prefix) && path.length() > prefix.length()) {
                Component stripped = map.get(ns + ":" + path.substring(prefix.length()));
                if (stripped != null) {
                    return stripped;
                }
            }
        }
        return null;
    }

    private static Map<String, Component> ensureJeiTitleCache() {
        var runtime = JeiRuntimeHolder.get();
        if (runtime == null) {
            return Map.of();
        }
        String lang = currentLanguageCode();
        if (!jeiTitleCache.isEmpty() && lang.equals(jeiTitleCacheLang)) {
            return jeiTitleCache;
        }
        Map<String, Component> built = new HashMap<>();
        try {
            runtime.getRecipeManager().createRecipeCategoryLookup().get().forEach(cat -> {
                var catType = cat.getRecipeType();
                if (MULTIBLOCK_TYPE.equals(catType) || NORMAL_TYPE.equals(catType)) {
                    return;
                }
                Component catTitle = cat.getTitle();
                if (catTitle != null && !catTitle.getString().isBlank()) {
                    built.putIfAbsent(catType.getUid().toString(), catTitle);
                }
            });
        } catch (Throwable ignored) {
            // JEI 尚未就绪时跳过
        }
        jeiTitleCache = built;
        jeiTitleCacheLang = lang;
        return built;
    }

    private static Component lookupBlockOrItemTitle(String type) {
        ResourceLocation rl = ResourceLocation.tryParse(type);
        if (rl == null) {
            return null;
        }
        if (BuiltInRegistries.BLOCK.containsKey(rl)) {
            var block = BuiltInRegistries.BLOCK.get(rl);
            if (block != net.minecraft.world.level.block.Blocks.AIR) {
                return block.getName();
            }
        }
        if (BuiltInRegistries.ITEM.containsKey(rl)) {
            var item = BuiltInRegistries.ITEM.get(rl);
            if (item != Items.AIR) {
                return item.getDescription();
            }
        }
        return null;
    }

    private static Component lookupCommonLangKeys(String type) {
        ResourceLocation rl = ResourceLocation.tryParse(type);
        if (rl == null) {
            return null;
        }
        String ns = rl.getNamespace();
        String path = rl.getPath();
        String[] candidates = new String[]{
                "jei." + ns + "." + path,
                "jei.category." + ns + "." + path,
                "gui." + ns + ".category." + path,
                ns + ".jei.category." + path,
                "recipe." + ns + "." + path,
                "rei_categories." + ns + "." + path,
                "emi.category." + ns + "." + path,
                "block." + ns + "." + path
        };
        for (String key : candidates) {
            if (I18n.exists(key)) {
                return Component.translatable(key);
            }
        }
        return null;
    }

    private static String resolveModDisplayName(String namespace) {
        try {
            var container = ModList.get().getModContainerById(namespace);
            if (container.isPresent()) {
                return container.get().getModInfo().getDisplayName();
            }
        } catch (Throwable ignored) {
            // 单元测试或无 ModList 时退回命名空间
        }
        return namespace;
    }

    private static String humanizePath(String path) {
        String clean = path.replace('/', ' ').replace('_', ' ').trim();
        return clean.isEmpty() ? path : clean;
    }

    private static String currentLanguageCode() {
        try {
            var mc = Minecraft.getInstance();
            if (mc != null && mc.getLanguageManager() != null) {
                return mc.getLanguageManager().getSelected();
            }
        } catch (Throwable ignored) {
            // 忽略
        }
        return "";
    }

    private static String prettyPath(String rl) {
        int colon = rl.indexOf(':');
        return colon >= 0 && colon + 1 < rl.length() ? rl.substring(colon + 1) : rl;
    }

    private static String formatNumber(long value) {
        return NumberFormat.getIntegerInstance(Locale.ROOT).format(value);
    }
}
