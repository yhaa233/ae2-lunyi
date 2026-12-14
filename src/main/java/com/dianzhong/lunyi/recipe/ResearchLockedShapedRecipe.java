package com.dianzhong.lunyi.recipe;

import com.dianzhong.lunyi.block.AstralResearchData;
import com.dianzhong.lunyi.registry.ModRecipes;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapedRecipePattern;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * 需完成指定星渊仪研究后才可合成的有序合成配方。
 * <p>
 * 继承 {@link ShapedRecipe} 以原生兼容 JEI 3×3 展示与配方转移，
 * 同时在 {@link #matches(CraftingInput, Level)} 中校验世界级研究解锁状态。
 */
public final class ResearchLockedShapedRecipe extends ShapedRecipe {
    private final String researchId;
    private final ShapedRecipePattern shapedPattern;
    private final ItemStack recipeResult;

    public ResearchLockedShapedRecipe(String researchId,
                                      String group,
                                      CraftingBookCategory category,
                                      ShapedRecipePattern pattern,
                                      ItemStack result,
                                      boolean showNotification) {
        super(group, category, pattern, result, showNotification);
        this.researchId = researchId == null ? "" : researchId;
        this.shapedPattern = pattern;
        this.recipeResult = result;
    }

    public String researchId() {
        return this.researchId;
    }

    public ShapedRecipePattern shapedPattern() {
        return this.shapedPattern;
    }

    public ItemStack recipeResult() {
        return this.recipeResult;
    }

    public boolean isUnlocked(@Nullable Level level) {
        return AstralResearchData.isResearchUnlocked(level, this.researchId);
    }

    @Override
    public boolean matches(CraftingInput input, Level level) {
        if (!isUnlocked(level)) {
            return false;
        }
        return super.matches(input, level);
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return ModRecipes.RESEARCH_SHAPED_SERIALIZER.get();
    }

    public static final class Serializer implements RecipeSerializer<ResearchLockedShapedRecipe> {
        public static final MapCodec<ResearchLockedShapedRecipe> CODEC = RecordCodecBuilder.mapCodec(instance ->
                instance.group(
                        Codec.STRING.fieldOf("research").forGetter(ResearchLockedShapedRecipe::researchId),
                        Codec.STRING.optionalFieldOf("group", "").forGetter(ResearchLockedShapedRecipe::getGroup),
                        CraftingBookCategory.CODEC.fieldOf("category").orElse(CraftingBookCategory.MISC)
                                .forGetter(ResearchLockedShapedRecipe::category),
                        ShapedRecipePattern.MAP_CODEC.forGetter(ResearchLockedShapedRecipe::shapedPattern),
                        ItemStack.STRICT_CODEC.fieldOf("result").forGetter(ResearchLockedShapedRecipe::recipeResult),
                        Codec.BOOL.optionalFieldOf("show_notification", true)
                                .forGetter(ResearchLockedShapedRecipe::showNotification)
                ).apply(instance, ResearchLockedShapedRecipe::new));

        public static final StreamCodec<RegistryFriendlyByteBuf, ResearchLockedShapedRecipe> STREAM_CODEC =
                StreamCodec.of(Serializer::toNetwork, Serializer::fromNetwork);

        @Override
        public MapCodec<ResearchLockedShapedRecipe> codec() {
            return CODEC;
        }

        @Override
        public StreamCodec<RegistryFriendlyByteBuf, ResearchLockedShapedRecipe> streamCodec() {
            return STREAM_CODEC;
        }

        private static ResearchLockedShapedRecipe fromNetwork(RegistryFriendlyByteBuf buf) {
            String research = buf.readUtf();
            String group = buf.readUtf();
            CraftingBookCategory category = buf.readEnum(CraftingBookCategory.class);
            ShapedRecipePattern pattern = ShapedRecipePattern.STREAM_CODEC.decode(buf);
            ItemStack result = ItemStack.STREAM_CODEC.decode(buf);
            boolean showNotification = buf.readBoolean();
            return new ResearchLockedShapedRecipe(research, group, category, pattern, result, showNotification);
        }

        private static void toNetwork(RegistryFriendlyByteBuf buf, ResearchLockedShapedRecipe recipe) {
            buf.writeUtf(recipe.researchId());
            buf.writeUtf(recipe.getGroup());
            buf.writeEnum(recipe.category());
            ShapedRecipePattern.STREAM_CODEC.encode(buf, recipe.shapedPattern());
            ItemStack.STREAM_CODEC.encode(buf, recipe.recipeResult());
            buf.writeBoolean(recipe.showNotification());
        }
    }
}
