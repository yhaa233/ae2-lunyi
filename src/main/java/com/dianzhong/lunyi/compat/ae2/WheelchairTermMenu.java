package com.dianzhong.lunyi.compat.ae2;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.compat.ae2.planner.CraftPlan;
import com.dianzhong.lunyi.compat.ae2.planner.CraftPlanner2;
import com.dianzhong.lunyi.compat.ae2.planner.PatternIndex;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.inventories.ISegmentedInventory;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.storage.ITerminalHost;
import appeng.helpers.ICraftingGridMenu;
import appeng.menu.SlotSemantics;
import appeng.menu.me.items.CraftingTermMenu;
import appeng.menu.slot.AppEngSlot;

import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 在 AE2 合成终端的基础上，把"下单"换成轮椅自己的分配：
 * <ul>
 *   <li>不排队、不进任何合成 CPU；</li>
 *   <li>直接通过 {@link CraftPlanner2} 展开整棵合成树（无深度/节点上限，支持递归与循环配方以及 ME 无限元件）；</li>
 *   <li>材料够就一次性事务扣料并交付全部产物与余量。</li>
 * </ul>
 * 因为没有中间产物、没有逐个派发，所以容量/并行/分裂都是"无限"的。
 */
public class WheelchairTermMenu extends CraftingTermMenu {
    public static final MenuType<WheelchairTermMenu> TYPE = appeng.menu.implementations.MenuTypeBuilder
            .<WheelchairTermMenu, ITerminalHost>create(WheelchairTermMenu::new, ITerminalHost.class)
            .buildUnregistered(net.minecraft.resources.ResourceLocation
                    .fromNamespaceAndPath("ae2_lunyi", "wheelchair_terminal"));

    private final Slot keySlot;
    private final Ae2Terminal.Host aeHost;

    public WheelchairTermMenu(int id, Inventory playerInventory, ITerminalHost host) {
        super(TYPE, id, playerInventory, host, true);
        this.aeHost = host instanceof Ae2Terminal.Host h ? h : null;
        var segmented = (ISegmentedInventory) host;
        // 终端右侧只有一个槽：缠绕奇点
        this.keySlot = this.addSlot(new AppEngSlot(segmented.getSubInventory(Ae2Terminal.KEY_SLOT_ID), 0),
                SlotSemantics.UPGRADE);
    }

    /** 这个终端所属的轮椅（客户端也拿得到）。 */
    public com.dianzhong.lunyi.entity.WheelchairEntity getOwnerEntity() {
        return this.aeHost == null ? null : this.aeHost.getOwner();
    }

    public Slot getKeySlot() {
        return this.keySlot;
    }

    @Override
    public void startAutoCrafting(List<ICraftingGridMenu.AutoCraftEntry> toCraft) {
        try {
            for (ICraftingGridMenu.AutoCraftEntry entry : toCraft) {
                if (this.craftOne(entry.what())) {
                    return;
                }
            }
        } catch (Throwable t) {
            ae2lunyi.LOGGER.error("Wheelchair instant crafting failed, falling back to AE2", t);
        }

        try {
            if (this.instantCraftFromGrid()) {
                return;
            }
        } catch (Throwable t) {
            ae2lunyi.LOGGER.error("Wheelchair grid crafting failed, falling back to AE2", t);
        }

        super.startAutoCrafting(toCraft);
    }

    /**
     * 用样板仓通过 {@link CraftPlanner2} 瞬时合成目标物品（支持递归、循环、大深度、ME 无限元件）。
     */
    private boolean craftOne(AEKey requested) {
        if (requested == null || this.aeHost == null || this.storage == null) {
            return false;
        }
        Level level = this.getPlayer().level();

        List<IPatternDetails> patterns = new ArrayList<>();
        for (ItemStack encoded : new ArrayList<>(this.aeHost.patterns())) {
            if (encoded.isEmpty()) {
                continue;
            }
            IPatternDetails details = PatternDetailsHelper.decodePattern(encoded, level);
            if (details != null) {
                patterns.add(details);
            }
        }
        PatternIndex index = PatternIndex.ofPatterns(patterns);
        if (!index.containsOutput(requested)) {
            return false;
        }

        IActionSource source = this.getActionSource();
        IGrid grid = this.aeHost.getActionableNode() != null ? this.aeHost.getActionableNode().getGrid() : null;
        MeInfiniteCellBridge.Session cellSession = MeInfiniteCellBridge.openSession(grid, this.storage, source);
        CraftPlanner2.BigStockView stockView = cellSession::queryStock;

        CraftPlan plan = CraftPlanner2.plan(
                new GenericStack(requested, 1L),
                1L,
                stockView,
                index,
                level,
                CraftPlanner2.DEFAULT_NODE_LIMIT
        );
        if (!plan.success()) {
            return false;
        }

        // 事务性扣除基础材料（支持无限元件与大数提取，失败回滚）
        Map<AEKey, BigInteger> extracted = new LinkedHashMap<>();
        for (Map.Entry<AEKey, BigInteger> need : plan.bigBaseNeeds().entrySet()) {
            BigInteger qty = need.getValue();
            if (qty == null || qty.signum() <= 0) continue;
            BigInteger got = cellSession.extractBig(need.getKey(), qty);
            if (got.signum() > 0) extracted.put(need.getKey(), got);
            if (got.compareTo(qty) < 0) {
                extracted.forEach(cellSession::rollbackBig);
                return false;
            }
        }

        // 交付最终产物与余量
        BigInteger maxLong = BigInteger.valueOf(Long.MAX_VALUE);
        for (Map.Entry<AEKey, BigInteger> del : plan.bigDeliveries().entrySet()) {
            AEKey key = del.getKey();
            BigInteger remaining = del.getValue();
            if (remaining == null || remaining.signum() <= 0) continue;
            if (remaining.compareTo(maxLong) > 0 && grid != null) {
                PendingDeliveries.addBig(grid, key, remaining, 0L);
                continue;
            }
            while (remaining.signum() > 0) {
                long chunk = remaining.min(maxLong).longValueExact();
                long inserted = this.storage.insert(key, chunk, Actionable.MODULATE, source);
                if (inserted <= 0L) break;
                remaining = remaining.subtract(BigInteger.valueOf(inserted));
            }
            if (remaining.signum() > 0 && key instanceof AEItemKey itemKey) {
                int drop = (int) Math.min(remaining.longValue(), Integer.MAX_VALUE);
                if (drop > 0) {
                    this.getPlayer().getInventory().placeItemBackInInventory(itemKey.toStack(drop));
                }
            }
        }
        ae2lunyi.LOGGER.info("Wheelchair crafted {} from {} base ingredients", requested, plan.bigBaseNeeds().size());
        return true;
    }

    /** 合成格里的普通配方（没有样板时用）。 */
    private boolean instantCraftFromGrid() {
        RecipeHolder<CraftingRecipe> holder = this.getCurrentRecipe();
        if (holder == null) {
            return false;
        }

        var matrix = this.getCraftingMatrix();
        List<ItemStack> stacks = new ArrayList<>(9);
        for (int i = 0; i < 9; i++) {
            stacks.add(matrix.getStackInSlot(i));
        }

        ItemStack result = holder.value().assemble(CraftingInput.of(3, 3, stacks),
                this.getPlayer().level().registryAccess());
        if (result.isEmpty()) {
            return false;
        }

        IActionSource source = this.getActionSource();
        AEItemKey resultKey = AEItemKey.of(result);
        if (resultKey == null) {
            return false;
        }
        long accepted = this.storage.insert(resultKey, result.getCount(), Actionable.SIMULATE, source);
        if (accepted < result.getCount()) {
            return false;
        }

        for (int i = 0; i < 9; i++) {
            ItemStack stack = matrix.getStackInSlot(i);
            if (!stack.isEmpty()) {
                stack.shrink(1);
                matrix.setItemDirect(i, stack.isEmpty() ? ItemStack.EMPTY : stack);
            }
        }

        long inserted = this.storage.insert(resultKey, result.getCount(), Actionable.MODULATE, source);
        if (inserted < result.getCount()) {
            ItemStack leftover = result.copyWithCount((int) (result.getCount() - inserted));
            this.getPlayer().getInventory().placeItemBackInInventory(leftover);
        }
        return true;
    }
}
