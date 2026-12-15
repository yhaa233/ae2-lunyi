package com.dianzhong.lunyi.compat.ae2.planner;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.compat.jei.AstralJeiRecipe;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

/**
 * AE2 Crystal Science（{@code ae2cs}）晶体催生仓（种子成长为高纯水晶）配方校验与 JEI 配方导出。
 * <p>
 * AE2CS 的种子成长逻辑直接定义在 {@code io.github.lounode.ae2cs.common.item.CrystalSeedItem#getGrowTo()}，
 * 并不注册在原版 {@code RecipeManager} 中；因此需要专用适配器：
 * <ul>
 *   <li>校验处理样板：{@code N × CrystalSeedItem -> M × growTo}（{@code 1 <= M <= N} 合法，{@code M > N} 拒绝为过期/超领）；</li>
 *   <li>为星渊仪 JEI 普通配方分类导出全部已注册水晶种子的催生配方，支持 R/U 查配方与 AE2 样板终端 {@code +} 编码。</li>
 * </ul>
 */
public final class Ae2csGrowthPatterns {
    public static final String RECIPE_TYPE_ID = "ae2cs:crystal_growth";
    private static final String CRYSTAL_SEED_ITEM_CLASS = "io.github.lounode.ae2cs.common.item.CrystalSeedItem";

    private static volatile boolean reflectionChecked;
    private static volatile @Nullable Class<?> crystalSeedClass;
    private static volatile @Nullable Method getGrowToMethod;

    private Ae2csGrowthPatterns() {}

    public record MatchResult(RecipeValidator.Check verdict, @Nullable ResourceLocation recipeId) {}

    /**
     * 校验一条处理样板是否属于 AE2CS 晶体催生仓配方（种子 → 高纯水晶）。
     * 若输入并非水晶种子或产物不是该种子的成长目标，返回 {@code null} 交由常规配方校验流程继续判断。
     */
    @Nullable
    public static MatchResult match(IPatternDetails pattern) {
        return match(pattern, Ae2csGrowthPatterns::resolveGrowTo);
    }

    /** 包内可见，便于单元测试通过自定义种子映射校验全部边界条件。 */
    @Nullable
    static MatchResult match(IPatternDetails pattern, Function<Item, @Nullable Item> growToResolver) {
        if (pattern == null || growToResolver == null) {
            return null;
        }
        List<GenericStack> outputs = pattern.getOutputs();
        if (outputs.size() != 1) {
            return null;
        }
        GenericStack outStack = outputs.getFirst();
        if (outStack == null || outStack.amount() <= 0L || !(outStack.what() instanceof AEItemKey outItemKey)) {
            return null;
        }
        Item outItem = outItemKey.getItem();
        if (outItem == Items.AIR) {
            return null;
        }

        IPatternDetails.IInput[] inputs = pattern.getInputs();
        if (inputs.length == 0) {
            return null;
        }

        long totalSeeds = 0L;
        Item firstSeedItem = null;
        for (IPatternDetails.IInput input : inputs) {
            GenericStack[] possible = input.getPossibleInputs();
            if (possible.length == 0 || input.getMultiplier() <= 0L) {
                return null;
            }
            long slotAmount = Long.MAX_VALUE;
            for (GenericStack option : possible) {
                if (option == null || option.amount() <= 0L || !(option.what() instanceof AEItemKey inItemKey)) {
                    return null;
                }
                Item seedItem = inItemKey.getItem();
                Item grown = growToResolver.apply(seedItem);
                if (grown == null || grown != outItem) {
                    return null;
                }
                if (firstSeedItem == null) {
                    firstSeedItem = seedItem;
                }
                slotAmount = Math.min(slotAmount, option.amount());
            }
            if (slotAmount == Long.MAX_VALUE) {
                return null;
            }
            try {
                long slotTotal = Math.multiplyExact(slotAmount, input.getMultiplier());
                totalSeeds = Math.addExact(totalSeeds, slotTotal);
            } catch (ArithmeticException ex) {
                return new MatchResult(RecipeValidator.Check.STALE, null);
            }
        }

        if (firstSeedItem == null || totalSeeds <= 0L) {
            return null;
        }
        if (outStack.amount() > totalSeeds) {
            return new MatchResult(RecipeValidator.Check.STALE, null);
        }
        ResourceLocation seedRl = BuiltInRegistries.ITEM.getKey(firstSeedItem);
        ResourceLocation recipeId = ResourceLocation.fromNamespaceAndPath(
                "ae2cs", "crystal_growth/" + (seedRl != null ? seedRl.getPath() : "seed"));
        return new MatchResult(RecipeValidator.Check.OK, recipeId);
    }

    /** 枚举当前游戏注册表中所有 AE2CS 水晶种子的催生配方，用于同步到星渊仪 JEI 普通配方分类。 */
    public static List<AstralJeiRecipe> collectJeiRecipes() {
        return collectJeiRecipes(Ae2csGrowthPatterns::resolveGrowTo);
    }

    /** 包内可见，供单元测试注入模拟种子映射。 */
    static List<AstralJeiRecipe> collectJeiRecipes(Function<Item, @Nullable Item> growToResolver) {
        if (growToResolver == null) {
            return List.of();
        }
        List<AstralJeiRecipe> list = new ArrayList<>();
        for (Item item : BuiltInRegistries.ITEM) {
            if (item == Items.AIR) {
                continue;
            }
            Item grown = growToResolver.apply(item);
            if (grown == null || grown == Items.AIR || grown == item) {
                continue;
            }
            ResourceLocation seedRl = BuiltInRegistries.ITEM.getKey(item);
            ResourceLocation grownRl = BuiltInRegistries.ITEM.getKey(grown);
            if (seedRl == null || grownRl == null) {
                continue;
            }
            list.add(new AstralJeiRecipe(
                    "ae2cs:crystal_growth/" + seedRl.getPath(),
                    RECIPE_TYPE_ID,
                    List.of(new AstralJeiRecipe.SlotEntry(List.of(seedRl.toString()), 1L)),
                    List.of(new AstralJeiRecipe.OutputEntry(grownRl.toString(), 1L)),
                    false));
        }
        return List.copyOf(list);
    }

    @Nullable
    public static Item resolveGrowTo(@Nullable Item item) {
        if (item == null || item == Items.AIR) {
            return null;
        }
        initReflection();
        Class<?> cls = crystalSeedClass;
        Method method = getGrowToMethod;
        if (cls == null || method == null || !cls.isInstance(item)) {
            return null;
        }
        try {
            Object grown = method.invoke(item);
            return grown instanceof Item grownItem && grownItem != Items.AIR ? grownItem : null;
        } catch (Throwable t) {
            ae2lunyi.LOGGER.debug("Failed to invoke CrystalSeedItem#getGrowTo for {}", item, t);
            return null;
        }
    }

    private static void initReflection() {
        if (reflectionChecked) {
            return;
        }
        reflectionChecked = true;
        try {
            Class<?> cls = Class.forName(CRYSTAL_SEED_ITEM_CLASS);
            Method method = cls.getMethod("getGrowTo");
            crystalSeedClass = cls;
            getGrowToMethod = method;
        } catch (Throwable ignored) {
            crystalSeedClass = null;
            getGrowToMethod = null;
        }
    }
}
