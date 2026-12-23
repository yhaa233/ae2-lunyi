package com.dianzhong.lunyi.compat.jei;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.client.ArmillaryRenderer;
import com.dianzhong.lunyi.client.AstralPackRenderer;
import com.dianzhong.lunyi.client.PrismRenderer;
import com.dianzhong.lunyi.item.BuilderPlan;
import com.dianzhong.lunyi.registry.ModBlocks;
import com.dianzhong.lunyi.registry.ModItems;
import com.mojang.blaze3d.platform.Lighting;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.builder.IRecipeSlotBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.ingredients.IIngredientRenderer;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/**
 * 星渊仪与星霓穹仪多方块结构 JEI 展示分类。
 * <p>
 * 顶部左侧实时渲染 3D 多方块旋转预览，右侧显示尺寸、方块总数、核心与一键搭建器，
 * 下方 9×3 网格列出搭建所需的全部方块及其精确数量。
 */
public final class MultiblockStructureJeiCategory
        implements IRecipeCategory<MultiblockStructureJeiCategory.StructureRecipe> {

    public static final RecipeType<StructureRecipe> TYPE =
            RecipeType.create(ae2lunyi.MODID, "multiblock_structure", StructureRecipe.class);

    public static final ResourceLocation ASTRAL_ID =
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "multiblock/astral_globe");
    public static final ResourceLocation PRISM_ID =
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "multiblock/prism_ascent");
    public static final ResourceLocation ARMILLARY_ID =
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "multiblock/solar_armillary");

    public static final int WIDTH = 176;
    public static final int HEIGHT = 142;

    private static final int GRID_COLS = 9;
    private static final int GRID_ROWS = 3;
    private static final int MAX_SLOTS = GRID_COLS * GRID_ROWS;
    private static final int GRID_X = 7;
    private static final int GRID_Y = 84;
    private static final int SLOT_STEP = 18;

    public record StructureRecipe(
            ResourceLocation id,
            boolean prism,
            Component name,
            String dimensions,
            int totalBlocks,
            ItemStack builderItem,
            ItemStack coreItem,
            List<BuilderPlan.MaterialRequirement> materials
    ) {}

    private final Component title;
    private final IDrawable icon;

    public MultiblockStructureJeiCategory(IGuiHelper guiHelper) {
        ItemStack iconStack = ModItems.MULTIBLOCK_BUILDER.isBound()
                ? new ItemStack(ModItems.MULTIBLOCK_BUILDER.get())
                : new ItemStack(ModBlocks.ASTRAL_PROJECTOR_ITEM.get());
        this.title = Component.translatable("jei.ae2_lunyi.multiblock_structure");
        this.icon = guiHelper.createDrawableItemStack(iconStack);
    }

    public static List<StructureRecipe> buildRecipes() {
        List<StructureRecipe> out = new ArrayList<>(3);
        StructureRecipe astral = buildAstralRecipe();
        if (astral != null) {
            out.add(astral);
        }
        StructureRecipe prism = buildPrismRecipe();
        if (prism != null) {
            out.add(prism);
        }
        StructureRecipe armillary = buildArmillaryRecipe();
        if (armillary != null) {
            out.add(armillary);
        }
        return List.copyOf(out);
    }

    public static StructureRecipe buildArmillaryRecipe() {
        BuilderPlan plan = BuilderPlan.armillary(Direction.NORTH);
        if (plan == null) {
            return null;
        }
        var mats = plan.materials();
        int total = mats.stream().mapToInt(BuilderPlan.MaterialRequirement::count).sum();
        ItemStack builder = ModItems.ARMILLARY_BUILDER.isBound()
                ? new ItemStack(ModItems.ARMILLARY_BUILDER.get())
                : ItemStack.EMPTY;
        ItemStack core = ModBlocks.ARMILLARY_KEYSTONE_ITEM.isBound()
                ? new ItemStack(ModBlocks.ARMILLARY_KEYSTONE_ITEM.get())
                : ItemStack.EMPTY;
        return new StructureRecipe(
                ARMILLARY_ID,
                false,
                Component.translatable("jei.ae2_lunyi.multiblock.solar_armillary"),
                "49 × 59 × 49",
                total,
                builder,
                core,
                mats);
    }

    public static StructureRecipe buildAstralRecipe() {
        BuilderPlan plan = BuilderPlan.globe(Direction.NORTH);
        if (plan == null) {
            return null;
        }
        var mats = plan.materials();
        int total = mats.stream().mapToInt(BuilderPlan.MaterialRequirement::count).sum();
        ItemStack builder = ModItems.MULTIBLOCK_BUILDER.isBound()
                ? new ItemStack(ModItems.MULTIBLOCK_BUILDER.get())
                : ItemStack.EMPTY;
        ItemStack core = ModBlocks.ASTRAL_PROJECTOR_ITEM.isBound()
                ? new ItemStack(ModBlocks.ASTRAL_PROJECTOR_ITEM.get())
                : ItemStack.EMPTY;
        return new StructureRecipe(
                ASTRAL_ID,
                false,
                Component.translatable("jei.ae2_lunyi.multiblock.astral_globe"),
                "37 × 46 × 37",
                total,
                builder,
                core,
                mats);
    }

    public static StructureRecipe buildPrismRecipe() {
        BuilderPlan plan = BuilderPlan.prism(Direction.NORTH);
        if (plan == null) {
            return null;
        }
        var mats = plan.materials();
        int total = mats.stream().mapToInt(BuilderPlan.MaterialRequirement::count).sum();
        ItemStack builder = ModItems.PRISM_BUILDER.isBound()
                ? new ItemStack(ModItems.PRISM_BUILDER.get())
                : ItemStack.EMPTY;
        ItemStack core = ModBlocks.PRISM_CORE_ITEM.isBound()
                ? new ItemStack(ModBlocks.PRISM_CORE_ITEM.get())
                : ItemStack.EMPTY;
        return new StructureRecipe(
                PRISM_ID,
                true,
                Component.translatable("jei.ae2_lunyi.multiblock.prism_ascent"),
                "117 × 122 × 117",
                total,
                builder,
                core,
                mats);
    }

    @Override
    public RecipeType<StructureRecipe> getRecipeType() {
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
    public ResourceLocation getRegistryName(StructureRecipe recipe) {
        return recipe.id();
    }

    @Override
    public void setRecipe(IRecipeLayoutBuilder builder, StructureRecipe recipe, IFocusGroup focuses) {
        if (!recipe.coreItem().isEmpty()) {
            builder.addSlot(RecipeIngredientRole.OUTPUT, 102, 56)
                    .addItemStack(recipe.coreItem());
        }
        if (!recipe.builderItem().isEmpty()) {
            builder.addSlot(RecipeIngredientRole.OUTPUT, 134, 56)
                    .addItemStack(recipe.builderItem());
        }

        List<BuilderPlan.MaterialRequirement> mats = recipe.materials();
        int visible = Math.min(mats.size(), MAX_SLOTS);
        for (int i = 0; i < visible; i++) {
            BuilderPlan.MaterialRequirement req = mats.get(i);
            int col = i % GRID_COLS;
            int row = i / GRID_COLS;
            int exact = req.count();
            ItemStack stack = new ItemStack(req.item(), Math.max(1, Math.min(exact, 999_999)));
            IRecipeSlotBuilder slot = builder.addSlot(
                    RecipeIngredientRole.INPUT,
                    GRID_X + col * SLOT_STEP + 1,
                    GRID_Y + row * SLOT_STEP + 1);
            slot.addItemStack(stack);
            slot.setCustomRenderer(VanillaTypes.ITEM_STACK, new CompactCountRenderer(exact));
            slot.addRichTooltipCallback((slotView, tooltip) -> tooltip.add(
                    Component.translatable("jei.ae2_lunyi.multiblock.need_count", formatNumber(exact))
                            .withStyle(ChatFormatting.GOLD)));
        }
        if (mats.size() > MAX_SLOTS) {
            var extra = builder.addInvisibleIngredients(RecipeIngredientRole.INPUT);
            for (int i = MAX_SLOTS; i < mats.size(); i++) {
                BuilderPlan.MaterialRequirement req = mats.get(i);
                extra.addItemStack(new ItemStack(req.item(), Math.max(1, Math.min(req.count(), 999_999))));
            }
        }
    }

    @Override
    public void draw(StructureRecipe recipe, IRecipeSlotsView recipeSlotsView,
                     GuiGraphics graphics, double mouseX, double mouseY) {
        boolean armillary = ARMILLARY_ID.equals(recipe.id());
        int accent = armillary ? 0xFFE3A43B : (recipe.prism() ? 0xFFD99BF6 : 0xFF67D8E8);
        int accentDim = armillary ? 0x55E3A43B : (recipe.prism() ? 0x55D99BF6 : 0x5567D8E8);
        int headerBg = armillary ? 0xFF241A12 : (recipe.prism() ? 0xFF171326 : 0xFF0E1B24);

        graphics.fill(0, 0, WIDTH, HEIGHT, 0xFF0C121B);
        graphics.fill(0, 0, WIDTH, 1, accentDim);
        graphics.fill(0, HEIGHT - 1, WIDTH, HEIGHT, accentDim);
        graphics.fill(0, 0, 1, HEIGHT, accentDim);
        graphics.fill(WIDTH - 1, 0, WIDTH, HEIGHT, accentDim);

        // 顶部标题栏
        graphics.fill(1, 1, WIDTH - 1, 16, headerBg);
        graphics.fill(1, 16, WIDTH - 1, 17, accentDim);

        Font font = Minecraft.getInstance().font;
        graphics.drawString(font, recipe.name(), 5, 5, accent, false);
        Component totalTag = Component.translatable("jei.ae2_lunyi.multiblock.total_blocks",
                formatNumber(recipe.totalBlocks()));
        graphics.drawString(font, totalTag, WIDTH - font.width(totalTag) - 5, 5, 0xFFFFE69A, false);

        // 左侧 3D 结构预览视口
        int vx = 5;
        int vy = 20;
        int vw = 76;
        int vh = 56;
        graphics.fill(vx, vy, vx + vw, vy + vh, 0xFF080D14);
        drawOutline(graphics, vx, vy, vw, vh, accentDim);
        if (armillary) {
            renderPreview3D(graphics, false, true, vx, vy, vw, vh);
        } else {
            renderPreview3D(graphics, recipe.prism(), false, vx, vy, vw, vh);
        }

        // 右侧结构规格 + 核心 / 搭建器槽位
        int ix = 85;
        int iy = 20;
        int iw = 86;
        int ih = 56;
        graphics.fill(ix, iy, ix + iw, iy + ih, 0xFF101824);
        drawOutline(graphics, ix, iy, iw, ih, 0xFF233548);

        graphics.drawString(font, Component.translatable("jei.ae2_lunyi.multiblock.size", recipe.dimensions()),
                ix + 4, iy + 4, 0xFFDCE8F0, false);
        graphics.drawString(font, Component.translatable("jei.ae2_lunyi.multiblock.types", recipe.materials().size()),
                ix + 4, iy + 15, 0xFF8EB2C9, false);
        graphics.drawString(font, Component.translatable("jei.ae2_lunyi.multiblock.core_builder"),
                ix + 4, iy + 26, 0xFF7F95A8, false);

        drawSlotFrame(graphics, 101, 55, accent);
        drawSlotFrame(graphics, 133, 55, 0xFFE3B34C);

        // 下方 9×3 材料清单网格底框
        graphics.fill(5, 79, WIDTH - 5, 80, accentDim);
        int matCount = Math.min(recipe.materials().size(), MAX_SLOTS);
        for (int i = 0; i < MAX_SLOTS; i++) {
            int col = i % GRID_COLS;
            int row = i / GRID_COLS;
            int sx = GRID_X + col * SLOT_STEP;
            int sy = GRID_Y + row * SLOT_STEP;
            drawSlotFrame(graphics, sx, sy, i < matCount ? 0xFF284257 : 0xFF18222F);
        }
    }

    private static void renderPreview3D(GuiGraphics graphics, boolean prism, boolean armillary, int vx, int vy, int vw, int vh) {
        Minecraft mc = Minecraft.getInstance();
        long gameTime = mc != null && mc.level != null ? mc.level.getGameTime() : Util.getMillis() / 50L;
        float partial = mc != null ? mc.getTimer().getGameTimeDeltaPartialTick(true) : 0.0F;
        float cx = vx + vw * 0.5F;
        float cy = vy + vh * 0.54F;
        try {
            var mat = graphics.pose().last().pose();
            var p1 = new org.joml.Vector3f(vx + 1, vy + 1, 0).mulPosition(mat);
            var p2 = new org.joml.Vector3f(vx + vw - 1, vy + vh - 1, 0).mulPosition(mat);
            int sx1 = Math.round(Math.min(p1.x, p2.x));
            int sy1 = Math.round(Math.min(p1.y, p2.y));
            int sx2 = Math.round(Math.max(p1.x, p2.x));
            int sy2 = Math.round(Math.max(p1.y, p2.y));
            graphics.flush();
            graphics.enableScissor(sx1, sy1, sx2, sy2);
            Lighting.setupFor3DItems();
            if (armillary) {
                ArmillaryRenderer.drawGuiArmillary(graphics.pose(), graphics.bufferSource(), gameTime, partial,
                        cx, cy + 4.0F, 0.72F);
            } else if (prism) {
                PrismRenderer.drawGuiPrism(graphics.pose(), graphics.bufferSource(), gameTime, partial,
                        cx, cy + 4.0F, 0.36F);
            } else {
                AstralPackRenderer.drawGuiAstral(graphics.pose(), graphics.bufferSource(), gameTime, partial,
                        cx, cy + 4.0F, 1.05F);
            }
            graphics.flush();
            graphics.disableScissor();
        } catch (Throwable t) {
            ae2lunyi.LOGGER.debug("JEI multiblock 3D preview fallback", t);
        }
    }

    private static void drawOutline(GuiGraphics graphics, int x, int y, int w, int h, int color) {
        graphics.fill(x, y, x + w, y + 1, color);
        graphics.fill(x, y + h - 1, x + w, y + h, color);
        graphics.fill(x, y, x + 1, y + h, color);
        graphics.fill(x + w - 1, y, x + w, y + h, color);
    }

    private static void drawSlotFrame(GuiGraphics graphics, int x, int y, int border) {
        graphics.fill(x, y, x + 18, y + 18, border);
        graphics.fill(x + 1, y + 1, x + 17, y + 17, 0xFF131D2B);
    }

    private static String formatNumber(int value) {
        return NumberFormat.getIntegerInstance(Locale.US).format(value);
    }

    private static String formatCompact(int value) {
        if (value >= 10_000) {
            return String.format(Locale.ROOT, "%.0fK", value / 1000.0);
        }
        if (value >= 1_000) {
            return String.format(Locale.ROOT, "%.1fK", value / 1000.0);
        }
        return String.valueOf(value);
    }

    /** 渲染方块图标并在右下角绘制紧凑缩放数量，避免四位数挤出槽位。 */
    private record CompactCountRenderer(int count) implements IIngredientRenderer<ItemStack> {
        @Override
        public void render(GuiGraphics graphics, ItemStack ingredient) {
            if (ingredient == null || ingredient.isEmpty()) {
                return;
            }
            graphics.renderFakeItem(ingredient, 0, 0);
            String label = formatCompact(this.count);
            Font font = Minecraft.getInstance().font;
            var pose = graphics.pose();
            pose.pushPose();
            pose.translate(0.0F, 0.0F, 200.0F);
            float scale = label.length() >= 4 ? 0.65F : (label.length() == 3 ? 0.75F : 0.85F);
            pose.scale(scale, scale, 1.0F);
            int x = Math.round(16.0F / scale) - font.width(label);
            int y = Math.round(16.0F / scale) - 8;
            graphics.drawString(font, label, x, y, 0xFFFFFFFF, true);
            pose.popPose();
        }

        @Override
        public List<Component> getTooltip(ItemStack ingredient, TooltipFlag tooltipFlag) {
            Minecraft mc = Minecraft.getInstance();
            return ingredient.getTooltipLines(
                    net.minecraft.world.item.Item.TooltipContext.of(mc != null ? mc.level : null),
                    mc != null ? mc.player : null,
                    tooltipFlag);
        }
    }
}
