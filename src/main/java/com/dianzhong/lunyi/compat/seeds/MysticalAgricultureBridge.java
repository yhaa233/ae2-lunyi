package com.dianzhong.lunyi.compat.seeds;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.block.AstralSeedVaultData;
import java.lang.reflect.Method;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;

/**
 * 神秘农业（Mystical Agriculture / Mystical Agradditions / Mystical Customization）无编译依赖反射桥。
 * <p>
 * 仅在安装 {@code mysticalagriculture} 时激活：
 * <ul>
 *   <li>识别所有实现 {@code ICropProvider} 的神秘农业种子物品（含所有附属与自定义种子）；</li>
 *   <li>通过 {@code Crop.getEssenceItem()} 直接解析对应产出精华，无需核心方块；</li>
 *   <li>校验每档耕地物品是否存在于注册表（未安装 Mystical Agradditions 时安全屏蔽第 6 档究极耕地）。</li>
 * </ul>
 */
public final class MysticalAgricultureBridge {
    public record ParsedSeed(
            String seedItemId,
            String essenceItemId,
            String displayName
    ) {}

    private static boolean checked;
    private static boolean maLoaded;
    private static Class<?> cropProviderClass;
    private static Method getCropMethod;
    private static Method getEssenceItemMethod;

    private MysticalAgricultureBridge() {}

    public static boolean isLoaded() {
        init();
        return maLoaded;
    }

    private static void init() {
        if (checked) {
            return;
        }
        checked = true;
        maLoaded = ModList.get() != null && ModList.get().isLoaded("mysticalagriculture");
        if (!maLoaded) {
            return;
        }
        try {
            cropProviderClass = Class.forName("com.blakebr0.mysticalagriculture.api.crop.ICropProvider");
            getCropMethod = cropProviderClass.getMethod("getCrop");
            Class<?> cropClass = Class.forName("com.blakebr0.mysticalagriculture.api.crop.Crop");
            getEssenceItemMethod = cropClass.getMethod("getEssenceItem");
        } catch (Throwable t) {
            ae2lunyi.LOGGER.warn("MysticalAgriculture bridge reflection init failed", t);
        }
    }

    /** 判断物品是否为可放入星渊仪种子库的神秘农业种子。 */
    public static boolean isAcceptableSeed(ItemStack stack) {
        init();
        if (!maLoaded || stack == null || stack.isEmpty() || cropProviderClass == null) {
            return false;
        }
        Item item = stack.getItem();
        if (!cropProviderClass.isInstance(item)) {
            return false;
        }
        return resolveEssenceItem(item) != null;
    }

    /** 解析神秘农业种子，提取种子 ID、精华产物 ID 与显示名。 */
    @Nullable
    public static ParsedSeed parseSeed(ItemStack stack) {
        init();
        if (!maLoaded || stack == null || stack.isEmpty() || cropProviderClass == null) {
            return null;
        }
        Item item = stack.getItem();
        if (!cropProviderClass.isInstance(item)) {
            return null;
        }
        ResourceLocation seedRl = BuiltInRegistries.ITEM.getKey(item);
        if (seedRl == null || item == Items.AIR) {
            return null;
        }
        Item essence = resolveEssenceItem(item);
        if (essence == null || essence == Items.AIR) {
            return null;
        }
        ResourceLocation essenceRl = BuiltInRegistries.ITEM.getKey(essence);
        if (essenceRl == null) {
            return null;
        }
        String displayName = stack.getHoverName().getString();
        return new ParsedSeed(seedRl.toString(), essenceRl.toString(), displayName);
    }

    /** 解析已存入条目对应的产出精华 ItemStack 模板（数量=1）；支持旧存档兜底回查 Crop。 */
    public static ItemStack resolveEssenceTemplate(AstralSeedVaultData.SeedEntry entry) {
        if (entry == null) {
            return ItemStack.EMPTY;
        }
        if (entry.essenceItemId != null && !entry.essenceItemId.isEmpty()) {
            ResourceLocation rl = ResourceLocation.tryParse(entry.essenceItemId);
            if (rl != null && BuiltInRegistries.ITEM.containsKey(rl)) {
                Item item = BuiltInRegistries.ITEM.get(rl);
                if (item != Items.AIR) {
                    return new ItemStack(item, 1);
                }
            }
        }
        ResourceLocation seedRl = ResourceLocation.tryParse(entry.seedItemId);
        if (seedRl != null && BuiltInRegistries.ITEM.containsKey(seedRl)) {
            Item seedItem = BuiltInRegistries.ITEM.get(seedRl);
            Item essence = resolveEssenceItem(seedItem);
            if (essence != null && essence != Items.AIR) {
                ResourceLocation essenceRl = BuiltInRegistries.ITEM.getKey(essence);
                if (essenceRl != null) {
                    entry.essenceItemId = essenceRl.toString();
                }
                return new ItemStack(essence, 1);
            }
        }
        return ItemStack.EMPTY;
    }

    /** 根据种子 ID 构造可返还给玩家的种子物品栈。 */
    public static ItemStack createSeedStack(String seedItemId, int count) {
        if (seedItemId == null || seedItemId.isEmpty() || count <= 0) {
            return ItemStack.EMPTY;
        }
        ResourceLocation rl = ResourceLocation.tryParse(seedItemId);
        if (rl == null || !BuiltInRegistries.ITEM.containsKey(rl)) {
            return ItemStack.EMPTY;
        }
        Item item = BuiltInRegistries.ITEM.get(rl);
        if (item == Items.AIR) {
            return ItemStack.EMPTY;
        }
        return new ItemStack(item, Math.min(count, item.getDefaultMaxStackSize()));
    }

    /** 返回当前环境（有无神秘农业）下指定种子研究档位对应的材料物品 ID。 */
    public static String researchItemId(int tier) {
        return AstralSeedVaultData.farmlandItemId(tier, isLoaded());
    }

    /** 判断某档种子研究对应的材料物品是否已在当前整合包中注册（无神秘农业时使用原版方块平替，均可用）。 */
    public static boolean isFarmlandTierPresent(int tier) {
        String id = researchItemId(tier);
        ResourceLocation rl = ResourceLocation.tryParse(id);
        return rl != null && BuiltInRegistries.ITEM.containsKey(rl) && BuiltInRegistries.ITEM.get(rl) != Items.AIR;
    }

    @Nullable
    private static Item resolveEssenceItem(Item seedItem) {
        init();
        if (!maLoaded || cropProviderClass == null || !cropProviderClass.isInstance(seedItem)) {
            return null;
        }
        try {
            Object crop = getCropMethod.invoke(seedItem);
            if (crop == null) {
                return null;
            }
            Object essence = getEssenceItemMethod.invoke(crop);
            if (essence instanceof Item item && item != Items.AIR) {
                return item;
            }
        } catch (Throwable t) {
            ae2lunyi.LOGGER.debug("Failed to resolve MysticalAgriculture crop essence for {}", seedItem, t);
        }
        return null;
    }
}
