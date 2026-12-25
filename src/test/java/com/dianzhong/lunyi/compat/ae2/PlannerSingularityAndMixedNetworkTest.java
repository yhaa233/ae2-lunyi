package com.dianzhong.lunyi.compat.ae2;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.me.service.CraftingService;
import com.dianzhong.lunyi.compat.ae2.planner.CraftPlanner2;
import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot;
import com.dianzhong.lunyi.compat.ae2.planner.HugeCount;
import com.dianzhong.lunyi.compat.ae2.planner.PatternIndex;
import com.dianzhong.lunyi.compat.ae2.planner.StockReservePolicy;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PlannerSingularityAndMixedNetworkTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static AEItemKey singularityVariant(String id) {
        ItemStack stack = new ItemStack(Items.NETHER_STAR);
        CompoundTag tag = new CompoundTag();
        tag.putString("Id", id);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return AEItemKey.of(stack);
    }

    private static IPatternDetails mockPattern(AEKey output, long outAmt, AEKey input, long inAmt) {
        IPatternDetails pat = mock(IPatternDetails.class);
        IPatternDetails.IInput in = mock(IPatternDetails.IInput.class);
        when(in.getPossibleInputs()).thenReturn(new GenericStack[]{new GenericStack(input, inAmt)});
        when(in.getMultiplier()).thenReturn(1L);
        when(in.getRemainingKey(any())).thenReturn(null);
        when(pat.getOutputs()).thenReturn(List.of(new GenericStack(output, outAmt)));
        when(pat.getInputs()).thenReturn(new IPatternDetails.IInput[]{in});
        when(pat.getPrimaryOutput()).thenReturn(new GenericStack(output, outAmt));
        return pat;
    }

    @Test
    void componentIdentityDistinguishesSingularityVariantsAndAllowsDamagedTools() {
        AEItemKey ironPlain = AEItemKey.of(Items.IRON_INGOT);
        assertFalse(AeKeyComponentIdentity.hasIdentityComponents(ironPlain));
        assertEquals("minecraft:iron_ingot", AeKeyComponentIdentity.reserveKey(ironPlain));

        ItemStack damagedPick = new ItemStack(Items.DIAMOND_PICKAXE);
        damagedPick.setDamageValue(25);
        AEItemKey damagedKey = AEItemKey.of(damagedPick);
        assertFalse(AeKeyComponentIdentity.hasIdentityComponents(damagedKey));

        AEItemKey goldSing = singularityVariant("avaritia:gold");
        AEItemKey ironSing = singularityVariant("avaritia:iron");
        assertTrue(AeKeyComponentIdentity.hasIdentityComponents(goldSing));
        assertTrue(AeKeyComponentIdentity.hasIdentityComponents(ironSing));
        assertNotEquals(AeKeyComponentIdentity.reserveKey(goldSing), AeKeyComponentIdentity.reserveKey(ironSing));

        // JEI fuzzy fallback must never cross between different singularity variants
        Map<AEKey, String> group = new LinkedHashMap<>();
        group.put(ironSing, "craftable");
        assertNull(AeKeyComponentIdentity.filterFuzzyFallbackGroup(goldSing, group));
        assertNull(AeKeyComponentIdentity.filterFuzzyFallbackGroup(AEItemKey.of(Items.NETHER_STAR), group));

        // Damaged tool fallback for plain query remains allowed
        Map<AEKey, String> pickGroup = new LinkedHashMap<>();
        pickGroup.put(damagedKey, "stock");
        Map<AEKey, String> kept = AeKeyComponentIdentity.filterFuzzyFallbackGroup(
                AEItemKey.of(Items.DIAMOND_PICKAXE), pickGroup);
        assertNotNull(kept);
        assertEquals(1, kept.size());
    }

    @Test
    void globalReserveIsolatesIndividualSingularityVariants() {
        AEItemKey goldSing = singularityVariant("avaritia:gold");
        AEItemKey ironSing = singularityVariant("avaritia:iron");

        String goldReserveKey = StockReservePolicy.keyFor(goldSing);
        StockReservePolicy policy = StockReservePolicy.global(Map.of(goldReserveKey, 64L));

        assertEquals(BigInteger.valueOf(36L),
                policy.applyReserve(goldSing, BigInteger.valueOf(100L), null));
        assertEquals(BigInteger.valueOf(100L),
                policy.applyReserve(ironSing, BigInteger.valueOf(100L), null));

        assertEquals(HugeCount.of(36L),
                policy.applyReserveHuge(goldSing, HugeCount.of(100L), null));
        assertEquals(HugeCount.of(100L),
                policy.applyReserveHuge(ironSing, HugeCount.of(100L), null));
    }

    @Test
    void allReachableIndexDiscoversExternalSubPatternsAndLabelsProviders() {
        AEItemKey eternal = AEItemKey.of(Items.BEACON);
        AEItemKey goldSing = singularityVariant("avaritia:gold");
        AEItemKey goldBlock = AEItemKey.of(Items.GOLD_BLOCK);

        IPatternDetails eternalPat = mockPattern(eternal, 1L, goldSing, 1L);
        IPatternDetails goldSingPat = mockPattern(goldSing, 1L, goldBlock, 100L);

        IGrid grid = mock(IGrid.class);
        CraftingService service = mock(CraftingService.class);
        CoreCraftingProvider localProvider = mock(CoreCraftingProvider.class);
        ICraftingProvider externalProvider = mock(ICraftingProvider.class);

        when(service.getCraftingFor(eternal)).thenReturn(Set.of(eternalPat));
        when(service.getCraftingFor(goldSing)).thenReturn(Set.of(goldSingPat));
        when(service.getCraftingFor(goldBlock)).thenReturn(Set.of());
        when(service.getProviders(eternalPat)).thenReturn(List.of(localProvider));
        when(service.getProviders(goldSingPat)).thenReturn(List.of(externalProvider));

        PatternIndex index = PatternIndex.fromGridAllReachable(grid, service, eternal);
        assertNotNull(index);
        assertTrue(index.containsOutput(eternal));
        assertTrue(index.containsOutput(goldSing));
        assertTrue(index.hasCoreOutput(eternal));
        assertFalse(index.hasCoreOutput(goldSing));
        assertFalse(index.allFromCore(List.of(eternalPat, goldSingPat)));

        CraftPlanner2.HugeStockView stock = key -> goldBlock.equals(key) ? HugeCount.of(500L) : HugeCount.ZERO;
        var result = CraftPlanner2.planHugeWithTree(
                1L,
                new GenericStack(eternal, 1L),
                HugeCount.ONE,
                HugeCount.ONE,
                stock,
                index,
                null,
                CraftPlanner2.DEFAULT_NODE_LIMIT,
                false,
                "星渊仪 · 在线",
                List.of()
        );

        assertTrue(result.plan().success(), "Mixed local+external plan should succeed when base stock is sufficient");
        CraftTreeSnapshot snap = result.snapshot();
        assertTrue(snap.readyToStart());
        Map<AEKey, CraftTreeSnapshot.TreeNode> byKey = new LinkedHashMap<>();
        for (var n : snap.nodes()) byKey.put(n.key(), n);

        assertEquals("星渊仪 · 在线", byKey.get(eternal).providerLabel());
        assertEquals("外部样板供应器", byKey.get(goldSing).providerLabel());
        assertEquals(CraftTreeSnapshot.NodeStatus.CRAFT, byKey.get(goldSing).status());
    }

    @Test
    void externalFakeCraftingPatternBypassesStrictRecipeValidatorAndMigratorSeparatesSingularities() {
        // 假合成场景：外部样板供应器中用 1 个圆石触发/假合成 1 个铁锭（真实世界存在铁锭配方，但外部假合成不应报 STALE/样板已过期）
        AEItemKey iron = AEItemKey.of(Items.IRON_INGOT);
        AEItemKey cobble = AEItemKey.of(Items.COBBLESTONE);
        IPatternDetails fakePat = mockPattern(iron, 1L, cobble, 1L);

        IGrid grid = mock(IGrid.class);
        CraftingService service = mock(CraftingService.class);
        ICraftingProvider externalProvider = mock(ICraftingProvider.class);

        when(service.getCraftingFor(iron)).thenReturn(Set.of(fakePat));
        when(service.getCraftingFor(cobble)).thenReturn(Set.of());
        when(service.getProviders(fakePat)).thenReturn(List.of(externalProvider));

        PatternIndex index = PatternIndex.fromGridAllReachable(grid, service, iron);
        assertNotNull(index);
        assertFalse(index.hasCoreOutput(iron));

        CraftPlanner2.HugeStockView stock = key -> cobble.equals(key) ? HugeCount.of(10L) : HugeCount.ZERO;
        var result = CraftPlanner2.planHugeWithTree(
                2L,
                new GenericStack(iron, 1L),
                HugeCount.ONE,
                HugeCount.ONE,
                stock,
                index,
                null,
                CraftPlanner2.DEFAULT_NODE_LIMIT,
                true,
                "星渊仪 · 在线",
                List.of()
        );

        assertTrue(result.plan().success(), "External fake-craft pattern must not be blocked as STALE");
        assertTrue(result.plan().errors().isEmpty());
        assertTrue(result.snapshot().readyToStart());
        assertEquals("外部样板供应器", result.snapshot().nodes().get(0).providerLabel());

        // 星渊仪迁移去重指纹必须区分不同组件奇点，不能把不同奇点误判为重复样板
        AEItemKey goldSing = singularityVariant("avaritia:gold");
        AEItemKey ironSing = singularityVariant("avaritia:iron");
        IPatternDetails patGold = mockPattern(goldSing, 1L, cobble, 1L);
        IPatternDetails patIron = mockPattern(ironSing, 1L, cobble, 1L);
        assertNotEquals(AstralPatternMigrator.signatureOf(patGold), AstralPatternMigrator.signatureOf(patIron));
    }

    @Test
    void plannerBridgeHandlesExternalProviderPatternsWithHighestPriority() throws Exception {
        AEItemKey output = AEItemKey.of(Items.DIAMOND_BLOCK);
        AEItemKey diamond = AEItemKey.of(Items.DIAMOND);
        IPatternDetails extPat = mockPattern(output, 1L, diamond, 9L);

        IGrid grid = mock(IGrid.class);
        CraftingService service = mock(CraftingService.class);
        ICraftingProvider externalProvider = mock(ICraftingProvider.class);
        var storageService = mock(appeng.api.networking.storage.IStorageService.class);
        var storage = mock(appeng.api.storage.MEStorage.class);
        var core = mock(com.dianzhong.lunyi.block.WheelchairCpuBlockEntity.class);
        var level = mock(net.minecraft.world.level.Level.class);

        when(grid.getMachines(HolographicCoreAeNode.class)).thenReturn(Set.of());
        when(grid.getMachines(com.dianzhong.lunyi.block.WheelchairCpuBlockEntity.class)).thenReturn(Set.of(core));
        when(grid.getMachines(WheelchairProvider.class)).thenReturn(Set.of());
        when(grid.getStorageService()).thenReturn(storageService);
        when(storageService.getInventory()).thenReturn(storage);
        when(storage.extract(eq(diamond), anyLong(), eq(appeng.api.config.Actionable.SIMULATE), any())).thenReturn(27L);

        when(service.getCraftingFor(output)).thenReturn(Set.of(extPat));
        when(service.getCraftingFor(diamond)).thenReturn(Set.of());
        when(service.getProviders(extPat)).thenReturn(List.of(externalProvider));
        when(service.canEmitFor(any())).thenReturn(false);

        var future = LunyiAe2PlannerBridge.tryPlan(
                grid, service, level, null, output, 2L,
                appeng.api.networking.crafting.CalculationStrategy.CRAFT_LESS);
        assertNotNull(future, "Bridge must plan external-provider orders directly instead of falling back to ECO");
        assertTrue(LunyiAe2PlannerBridge.isLunyiJob(future));
        var plan = future.get();
        assertFalse(plan.simulation());
        assertEquals(2L, plan.finalOutput().amount());
        assertEquals(2L, plan.patternTimes().get(extPat));

        // 缺料时（无发信器）也应由轮椅规划器直接返回精确缺料预览，防止被 ECO 抢走
        var missingFuture = LunyiAe2PlannerBridge.tryPlan(
                grid, service, level, null, output, 5L,
                appeng.api.networking.crafting.CalculationStrategy.REPORT_MISSING_ITEMS);
        assertNotNull(missingFuture);
        assertTrue(LunyiAe2PlannerBridge.isLunyiJob(missingFuture));
        var missingPlan = missingFuture.get();
        assertTrue(missingPlan.simulation());
        assertEquals(18L, missingPlan.missingItems().get(diamond));

        // 缺料且存在发信器（Crafting Emitter）时平滑回退给原版 AE2
        when(service.canEmitFor(diamond)).thenReturn(true);
        var emitterFallback = LunyiAe2PlannerBridge.tryPlan(
                grid, service, level, null, output, 5L,
                appeng.api.networking.crafting.CalculationStrategy.REPORT_MISSING_ITEMS);
        assertNull(emitterFallback);
    }
}
