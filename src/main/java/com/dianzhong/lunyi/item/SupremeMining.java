package com.dianzhong.lunyi.item;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.registry.ModItems;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Tier;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.SimpleTier;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * 暮初与世界权柄（工具模式）的最高级挖掘权重支持：
 * <ul>
 *   <li>使用空的 {@code incorrect_for_supreme_tool} 标签构建最高等级 {@link #SUPREME_TIER}，永不被任何模组挖掘等级标签拦截；</li>
 *   <li>在 {@link PlayerEvent.HarvestCheck} 最低优先级强制允许采集任何非空气方块并正常掉落；</li>
 *   <li>在 {@link #computeDestroySpeed} 与 {@link PlayerEvent.BreakSpeed} 最低优先级按方块硬度动态等比放大挖掘速度，
 *       无视等价交换（ProjectE / ProjectExpansion 渐消物质收集器 15 型等）超高硬度与飞行/水下减速惩罚。</li>
 * </ul>
 */
@EventBusSubscriber(modid = ae2lunyi.MODID)
public final class SupremeMining {
    public static final float SUPREME_BASE_SPEED = 16.0F;
    /** 硬度超过该参考值时按 {@code hardness / HARDNESS_REFERENCE} 等比提升挖掘速度，保证百万/亿级硬度也可轻松挖动。 */
    public static final float HARDNESS_REFERENCE = 3.0F;

    /** 永远为空的方块标签：任何方块都不会被判定为「工具等级不足」。 */
    public static final TagKey<Block> INCORRECT_FOR_SUPREME_TOOL = TagKey.create(
            Registries.BLOCK,
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "incorrect_for_supreme_tool"));

    public static final Tier SUPREME_TIER = new SimpleTier(
            INCORRECT_FOR_SUPREME_TOOL,
            1_000_000,
            SUPREME_BASE_SPEED,
            4.0F,
            255,
            () -> Ingredient.EMPTY);

    private SupremeMining() {}

    /** 判断该物品堆当前是否享有最高挖掘权重（暮初，或处于工具模式的世界权柄）。 */
    public static boolean isSupremeMiningTool(ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (ModItems.MUCHU.isBound() && stack.is(ModItems.MUCHU.get())) {
            return true;
        }
        return ModItems.GOLDEN_SCEPTER.isBound()
                && stack.is(ModItems.GOLDEN_SCEPTER.get())
                && GoldenScepterItem.readSettings(stack).isToolMode();
    }

    /**
     * 计算工具自身的基础挖掘速度：所有非空气方块均享有最高基础速度，且对超高硬度方块按硬度比例自动拉高。
     */
    public static float computeDestroySpeed(float currentBase, BlockState state) {
        if (state == null || state.isAir()) {
            return 1.0F;
        }
        float speed = Math.max(currentBase, SUPREME_BASE_SPEED);
        float hardness = safeDefaultHardness(state);
        return scaleSpeedForHardness(speed, hardness);
    }

    /** 按方块实际硬度等比放大速度，同时防止 float 溢出为 Infinity / NaN。 */
    public static float scaleSpeedForHardness(float baseSpeed, float hardness) {
        if (!Float.isFinite(baseSpeed) || baseSpeed <= 0.0F) {
            baseSpeed = SUPREME_BASE_SPEED;
        }
        if (!Float.isFinite(hardness) || hardness <= HARDNESS_REFERENCE) {
            return baseSpeed;
        }
        double scaled = (double) baseSpeed * ((double) hardness / (double) HARDNESS_REFERENCE);
        if (scaled >= Float.MAX_VALUE) {
            return Float.MAX_VALUE;
        }
        return (float) Math.max(baseSpeed, scaled);
    }

    private static float safeDefaultHardness(BlockState state) {
        Block block = state.getBlock();
        return block != null ? block.defaultDestroyTime() : 0.0F;
    }

    /** 最低优先级强制通过采集等级检查，确保高阶模组方块（如 ProjectExpansion 渐消收集器 15 型）可正常掉落。 */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void onHarvestCheck(PlayerEvent.HarvestCheck event) {
        Player player = event.getEntity();
        BlockState state = event.getTargetBlock();
        if (player == null || state == null || state.isAir()) return;
        if (isSupremeMiningTool(player.getMainHandItem())) {
            event.setCanHarvest(true);
        }
    }

    /**
     * 最低优先级抬升挖掘速度：
     * 1. 补偿飞行/水下减速与其它模组对挖掘速度的压制；
     * 2. 将效率附魔（{@link Attributes#MINING_EFFICIENCY}）与基础速度一同按方块实际硬度比例放大，
     *    超高硬度方块未开效率也能迅速掘开，开启效率后瞬间破除。
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void onBreakSpeed(PlayerEvent.BreakSpeed event) {
        if (event.isCanceled()) return;
        Player player = event.getEntity();
        BlockState state = event.getState();
        if (player == null || state == null || state.isAir()) return;
        if (!isSupremeMiningTool(player.getMainHandItem())) return;

        float hardness = event.getPosition()
                .map(pos -> state.getDestroySpeed(player.level(), pos))
                .orElseGet(() -> safeDefaultHardness(state));
        if (hardness < 0.0F) {
            return;
        }

        double effBonus = 0.0D;
        if (player.getAttribute(Attributes.MINING_EFFICIENCY) != null) {
            effBonus = Math.max(0.0D, player.getAttributeValue(Attributes.MINING_EFFICIENCY));
        }
        float effectiveBase = (float) Math.min((double) Float.MAX_VALUE, (double) SUPREME_BASE_SPEED + effBonus);
        float targetSpeed = scaleSpeedForHardness(effectiveBase, hardness);

        float current = Math.max(event.getNewSpeed(), event.getOriginalSpeed());
        if (!Float.isFinite(current) || targetSpeed > current) {
            event.setNewSpeed(targetSpeed);
        } else if (current > event.getNewSpeed()) {
            event.setNewSpeed(current);
        }
    }
}
