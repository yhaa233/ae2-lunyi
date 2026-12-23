package com.dianzhong.lunyi.compat.ae2;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.security.IActionSource;
import appeng.api.networking.storage.IStorageService;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.storage.IStorageMounts;
import appeng.api.storage.IStorageProvider;
import appeng.api.storage.MEStorage;
import appeng.api.storage.StorageCells;
import appeng.api.storage.cells.StorageCell;
import appeng.blockentity.storage.DriveBlockEntity;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.me.service.CraftingService;
import appeng.me.storage.CompositeStorage;
import com.dianzhong.lunyi.block.WheelchairCpuBlockEntity;
import com.dianzhong.lunyi.compat.ae2.planner.CraftPlanner2;
import com.dianzhong.lunyi.compat.ae2.planner.HugeCount;
import com.dianzhong.lunyi.compat.ae2.planner.HugeCraftPlan;
import com.dianzhong.lunyi.compat.ae2.planner.PatternIndex;
import com.dianzhong.lunyi.compat.ae2.planner.RecipeValidator;
import com.dianzhong.lunyi.registry.ModItems;
import com.google.common.collect.ImmutableSet;
import java.math.BigInteger;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Future;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.storage.WorldData;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * 验证 Lunyi 自主无上限符号引擎（{@link HugeCount}）、无上限规划器（{@link CraftPlanner2#planHuge}）、
 * 4 层银河之心存储（{@link InfiniteCellData}）、虚质相O（{@link VoidPhaseCell}）全类型无限供应
 * 以及 AE2TS 超大数端到端（{@code 1e100000} / {@code 1e100000000} / 阿伏伽德罗塔）1 tick 瞬时闭环。
 */
class HugeUnboundedCraftTest {

    @AfterEach
    void cleanup() {
        PendingDeliveries.clear();
        CraftExecutor.clearAll();
        VoidPhaseCell.clearCatalog();
    }

    @Test
    void hugeCountSymbolicArithmeticDivisionAndWireCompatibility() throws Exception {
        HugeCount e100k = HugeCount.powerOfTen(100_000L);
        HugeCount e100m = HugeCount.powerOfTen(100_000_000L);
        HugeCount hugeExp = HugeCount.powerOfTen(BigInteger.TEN.pow(50));
        HugeCount tower = HugeCount.avogadroTower();

        assertTrue(e100k.compareTo(HugeCount.LONG_MAX) > 0);
        assertTrue(e100m.compareTo(e100k) > 0);
        assertTrue(hugeExp.compareTo(e100m) > 0);
        assertTrue(tower.compareTo(hugeExp) > 0);

        // Exact division by 8 (2^3 cancels cleanly with 10^e!)
        HugeCount q8 = e100k.divideFloor(8L);
        HugeCount c8 = e100k.divideCeiling(8L);
        assertEquals(q8, c8);
        assertEquals(0L, e100k.remainder(8L));
        assertEquals(e100k, q8.multiply(8L));
        assertEquals(HugeCount.powerOfTen(99_997L).multiply(125L), q8);

        // Exact division by 3 (non-terminating decimal -> stays exact rational-integer)
        HugeCount q3 = e100k.divideFloor(3L);
        HugeCount c3 = e100k.divideCeiling(3L);
        assertEquals(1L, e100k.remainder(3L));
        assertEquals(q3.add(1L), c3);
        assertEquals(e100k, q3.multiply(3L).add(1L));

        // Exact division on 1e100000000 and avogadroTower!
        for (HugeCount sample : new HugeCount[]{e100m, hugeExp, tower}) {
            for (long d : new long[]{2L, 3L, 7L, 8L, 9L, 64L}) {
                long rem = sample.remainder(d);
                HugeCount fl = sample.divideFloor(d);
                HugeCount ce = sample.divideCeiling(d);
                assertTrue(rem >= 0 && rem < d);
                assertEquals(sample, fl.multiply(d).add(rem),
                        "q*d + r must equal original for " + sample.formatShort() + " / " + d);
                assertEquals(rem == 0L ? fl : fl.add(1L), ce);
            }
        }

        // Encode/decode roundtrip (self)
        for (HugeCount sample : new HugeCount[]{
                HugeCount.ZERO, HugeCount.of(42L), e100k, e100k.multiply(3L).add(7L),
                e100m, hugeExp, tower, tower.divideFloor(3L), e100k.negate()
        }) {
            assertEquals(sample, HugeCount.decode(sample.encode()), "Roundtrip failed for " + sample.formatShort());
        }

        // Formatting must be O(1) and compact
        assertTrue(e100k.formatShort().contains("e100000"));
        assertTrue(e100m.formatShort().contains("e100000000"));
        assertTrue(tower.formatShort().contains("6.02e23"));

        // Wire compatibility with REAL AE2TS ExactCount when AE2TS_TEST_JAR is provided
        String jar = System.getenv("AE2TS_TEST_JAR");
        if (jar != null) {
            try (var loader = new URLClassLoader(new URL[]{Path.of(jar).toUri().toURL()}, getClass().getClassLoader())) {
                Class<?> exactCountClass = loader.loadClass("org.ae2ts.ae2ts.crafting.amount.ExactCount");
                var encode = exactCountClass.getMethod("encode");
                var decode = exactCountClass.getMethod("decode", String.class);

                Object aeE100k = decode.invoke(null, "|1:n:100000,");
                Object aeE100m = decode.invoke(null, "|1:n:100000000,");
                Object aeTower = decode.invoke(null, "|1:m:0,");

                assertEquals(e100k, HugeCount.decode((String) encode.invoke(aeE100k)));
                assertEquals(e100m, HugeCount.decode((String) encode.invoke(aeE100m)));
                assertEquals(tower, HugeCount.decode((String) encode.invoke(aeTower)));

                // Lunyi -> AE2TS -> Lunyi roundtrip for composite rational-integer terms too!
                for (HugeCount sample : new HugeCount[]{e100k, q3, e100m, tower, tower.divideFloor(7L)}) {
                    Object aeCount = decode.invoke(null, sample.encode());
                    HugeCount back = HugeCount.decode((String) encode.invoke(aeCount));
                    assertEquals(sample, back, "AE2TS roundtrip mismatch for " + sample.formatShort());
                }
            }
        }
    }

    @Test
    void craftPlanner2PlanHugeHandlesUnboundedDagSelfRecursionAndCycle() {
        var level = mock(Level.class);
        var cobble = AEItemKey.of(Items.COBBLESTONE);
        var water = AEFluidKey.of(Fluids.WATER);
        var furnace = AEItemKey.of(Items.FURNACE);
        var iron = AEItemKey.of(Items.IRON_INGOT);
        var gold = AEItemKey.of(Items.GOLD_INGOT);
        var diamond = AEItemKey.of(Items.DIAMOND);
        var emerald = AEItemKey.of(Items.EMERALD);

        // 1. Multi-step DAG: 8 cobble + 1000 mB water -> 1 furnace; 9 furnace -> 1 diamond
        var pFurnace = simplePattern(Map.of(cobble, 8L, water, 1000L), Map.of(furnace, 1L));
        var pDiamond = simplePattern(Map.of(furnace, 9L), Map.of(diamond, 1L));
        var dagIndex = PatternIndex.ofPatterns(List.of(pFurnace, pDiamond));

        try (var validation = mockStatic(RecipeValidator.class)) {
            validation.when(() -> RecipeValidator.check(eq(level), any())).thenReturn(RecipeValidator.Check.OK);

            // Infinite VoidPhaseCell stock for both item & fluid
            CraftPlanner2.HugeStockView infiniteStock = key -> (key.equals(cobble) || key.equals(water)) ? null : HugeCount.ZERO;

            for (HugeCount targetAmt : new HugeCount[]{
                    HugeCount.powerOfTen(100_000L),
                    HugeCount.powerOfTen(100_000_000L),
                    HugeCount.avogadroTower()
            }) {
                HugeCraftPlan plan = CraftPlanner2.planHuge(
                        new GenericStack(diamond, Long.MAX_VALUE), targetAmt, infiniteStock, dagIndex, level, 1024);
                assertTrue(plan.success(), "DAG planHuge must succeed for " + targetAmt.formatShort());
                assertEquals(targetAmt, plan.patternCrafts().get(pDiamond));
                assertEquals(targetAmt.multiply(9L), plan.patternCrafts().get(pFurnace));
                assertEquals(targetAmt.multiply(72L), plan.baseNeeds().get(cobble));
                assertEquals(targetAmt.multiply(9000L), plan.baseNeeds().get(water));
                assertTrue(plan.infiniteNeeds().contains(cobble));
                assertTrue(plan.infiniteNeeds().contains(water));
                assertEquals(targetAmt, plan.deliveries().get(diamond));
            }

            // 2. Self-recursive amplifying recipe: dup (1 gold + 1 cobble -> 2 gold), seed (10 iron -> 1 gold)
            var pSeed = simplePattern(Map.of(iron, 10L), Map.of(gold, 1L));
            var pDup = simplePattern(Map.of(gold, 1L, cobble, 1L), Map.of(gold, 2L));
            var recIndex = PatternIndex.ofPatterns(List.of(pDup, pSeed));
            CraftPlanner2.HugeStockView recStock = key -> {
                if (key.equals(cobble)) return null; // infinite
                if (key.equals(iron)) return HugeCount.of(10L);
                return HugeCount.ZERO;
            };
            HugeCount target100k = HugeCount.powerOfTen(100_000L);
            HugeCraftPlan recPlan = CraftPlanner2.planHuge(
                    new GenericStack(gold, Long.MAX_VALUE), target100k, recStock, recIndex, level, 1024);
            assertTrue(recPlan.success(), "Self-recursive 1e100000 must succeed");
            assertEquals(HugeCount.ONE, recPlan.patternCrafts().get(pSeed));
            assertEquals(target100k.subtract(1L), recPlan.patternCrafts().get(pDup));
            assertEquals(HugeCount.of(10L), recPlan.baseNeeds().get(iron));
            assertEquals(target100k.subtract(1L), recPlan.baseNeeds().get(cobble));

            // 3. Multi-step amplifying cycle: cycle (1 gold + 1 water -> 1 emerald; 1 emerald -> 2 gold), seed (5 iron -> 1 gold)
            var pCycSeed = simplePattern(Map.of(iron, 5L), Map.of(gold, 1L));
            var pStep1 = simplePattern(Map.of(gold, 1L, water, 1L), Map.of(emerald, 1L));
            var pStep2 = simplePattern(Map.of(emerald, 1L), Map.of(gold, 2L));
            var cycIndex = PatternIndex.ofPatterns(List.of(pStep2, pStep1, pCycSeed));
            CraftPlanner2.HugeStockView cycStock = key -> {
                if (key.equals(water)) return null; // infinite fluid!
                if (key.equals(iron)) return HugeCount.of(5L);
                return HugeCount.ZERO;
            };
            HugeCraftPlan cycPlan = CraftPlanner2.planHuge(
                    new GenericStack(gold, Long.MAX_VALUE), target100k, cycStock, cycIndex, level, 1024);
            assertTrue(cycPlan.success(), "Multi-step amplifying cycle 1e100000 must succeed");
            assertEquals(HugeCount.ONE, cycPlan.patternCrafts().get(pCycSeed));
            assertEquals(target100k, cycPlan.patternCrafts().get(pStep1));
            assertEquals(target100k, cycPlan.patternCrafts().get(pStep2));
            assertEquals(target100k, cycPlan.baseNeeds().get(water));
            assertEquals(target100k.add(1L), cycPlan.deliveries().get(gold));

            // 4. Multi-branch Certus-style diamond cycle at 1e100000, 1e100000000, and Avogadro's tower + CraftTreeSnapshot
            var pCharge = simplePattern(Map.of(iron, 1L, water, 1000L), Map.of(gold, 1L));
            var pCrush = simplePattern(Map.of(gold, 1L), Map.of(emerald, 1L));
            var pGrow = simplePattern(Map.of(emerald, 16L, gold, 16L, water, 500L), Map.of(iron, 64L));
            var diamondIdx = PatternIndex.ofPatterns(List.of(pCharge, pCrush, pGrow));
            CraftPlanner2.HugeStockView diamondStock = key -> {
                if (key.equals(water)) return null; // infinite water
                if (key.equals(iron)) return HugeCount.of(32L); // 32 base Certus seed
                return HugeCount.ZERO;
            };
            for (HugeCount targetAmt : new HugeCount[]{
                    HugeCount.of(16L),
                    HugeCount.powerOfTen(100_000L),
                    HugeCount.powerOfTen(100_000_000L),
                    HugeCount.avogadroTower()
            }) {
                var res = CraftPlanner2.planHugeWithTree(
                        1L, new GenericStack(gold, Long.MAX_VALUE), targetAmt, targetAmt,
                        diamondStock, diamondIdx, level, CraftPlanner2.DEFAULT_NODE_LIMIT,
                        false, "星渊仪", List.of());
                assertTrue(res.plan().success(), "Diamond cycle must succeed for " + targetAmt.formatShort());
                assertTrue(res.plan().errors().isEmpty());
                assertTrue(res.snapshot().readyToStart());
                assertEquals(HugeCount.of(32L), res.plan().baseNeeds().get(iron));
                assertTrue(res.plan().deliveries().get(gold).compareTo(targetAmt) >= 0);
                // Tree snapshot must have ZERO ERROR nodes and recognize all 3 members as CYCLE
                long errCount = res.snapshot().nodes().stream()
                        .filter(n -> n.status() == com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot.NodeStatus.ERROR)
                        .count();
                long cycCount = res.snapshot().nodes().stream()
                        .filter(n -> n.status() == com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot.NodeStatus.CYCLE)
                        .count();
                assertEquals(0L, errCount, "No node should be marked ERROR / 死循环样板");
                assertEquals(3L, cycCount, "All 3 members of the diamond loop must be CYCLE");
            }
        }
    }

    @Test
    void infiniteCellDataFourTierUnboundedPersistenceAndBigIntCodecSafety() {
        var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        var data = new InfiniteCellData();
        var iron = AEItemKey.of(Items.IRON_INGOT);
        var diamond = AEItemKey.of(Items.DIAMOND);
        var emerald = AEItemKey.of(Items.EMERALD);
        var netherite = AEItemKey.of(Items.NETHERITE_INGOT);

        HugeCount e100k = HugeCount.powerOfTen(100_000L);
        HugeCount e100m = HugeCount.powerOfTen(100_000_000L);
        HugeCount tower = HugeCount.avogadroTower();

        data.insertLong(iron, 64L);
        data.insertHuge(diamond, e100k);
        data.insertHuge(emerald, e100m);
        data.insertHuge(netherite, tower);

        assertTrue(data.hasHugeEntries());
        assertTrue(data.isHugeKey(diamond));
        assertTrue(data.isHugeKey(emerald));
        assertTrue(data.isHugeKey(netherite));
        assertFalse(data.isHugeKey(iron));

        // Exact unbounded amounts preserved
        assertEquals(HugeCount.of(64L), data.amountHuge(iron));
        assertEquals(e100k, data.amountHuge(diamond));
        assertEquals(e100m, data.amountHuge(emerald));
        assertEquals(tower, data.amountHuge(netherite));

        // Legacy BigInteger amount() MUST stay safely <= 16384 bytes (TwinStar BigIntCodec limit)
        // AND <= 32767 chars (Minecraft FriendlyByteBuf.writeUtf limit used by ae2_gvt:big_amounts),
        // even when summed across 100 Galaxy Heart cells!
        for (AEKey k : new AEKey[]{diamond, emerald, netherite}) {
            BigInteger wire = data.amount(k);
            assertTrue(wire.toByteArray().length <= 16_384);
            assertTrue(wire.toString().length() <= 32_767);
            assertTrue(wire.multiply(BigInteger.valueOf(100)).toString().length() <= 32_767);
        }

        // Exact huge & small extraction
        HugeCount half = e100k.divideFloor(2L);
        assertEquals(half, data.extractHuge(diamond, half, false));
        assertEquals(half, data.amountHuge(diamond));

        assertEquals(123L, data.extractLong(emerald, 123L, false));
        assertEquals(e100m.subtract(123L), data.amountHuge(emerald));

        // NBT save -> load roundtrip preserves ALL 4 tiers losslessly
        CompoundTag saved = data.save(new CompoundTag(), registries);
        InfiniteCellData loaded = InfiniteCellData.load(saved, registries);
        assertEquals(HugeCount.of(64L), loaded.amountHuge(iron));
        assertEquals(half, loaded.amountHuge(diamond));
        assertEquals(e100m.subtract(123L), loaded.amountHuge(emerald));
        assertEquals(tower, loaded.amountHuge(netherite));
        assertTrue(loaded.hasHugeEntries());
    }

    @Test
    void voidPhaseCellOffThreadSafeAndCompositeStorageBusDiscovery() {
        var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        var server = mock(MinecraftServer.class);
        var worldData = mock(WorldData.class);
        when(server.registryAccess()).thenReturn(registries);
        when(server.isSameThread()).thenReturn(true);
        when(server.getWorldData()).thenReturn(worldData);
        when(worldData.enabledFeatures()).thenReturn(FeatureFlags.DEFAULT_FLAGS);

        try (var hooks = mockStatic(ServerLifecycleHooks.class)) {
            hooks.when(ServerLifecycleHooks::getCurrentServer).thenReturn(server);
            var cell = StorageCells.getCellInventory(ModItems.VOID_PHASE_O.toStack(), null);
            assertInstanceOf(VoidPhaseCell.class, cell);
            VoidPhaseCell voidCell = (VoidPhaseCell) cell;

            var cobble = AEItemKey.of(Items.COBBLESTONE);
            var water = AEFluidKey.of(Fluids.WATER);

            // Warm up on server thread
            assertTrue(voidCell.supplies(cobble));
            assertTrue(voidCell.supplies(water));

            // Off-thread queries (e.g. planner worker thread) MUST STILL report true!
            when(server.isSameThread()).thenReturn(false);
            assertTrue(voidCell.supplies(cobble), "VoidPhaseCell must supply items off-thread after warmup");
            assertTrue(voidCell.supplies(water), "VoidPhaseCell must supply fluids off-thread after warmup");

            // Mount VoidPhaseCell inside a CompositeStorage via an IStorageProvider (simulating Storage Bus / subnetwork)
            var grid = mock(IGrid.class);
            var storageService = mock(IStorageService.class);
            var netStorage = mock(MEStorage.class);
            when(grid.getStorageService()).thenReturn(storageService);
            when(storageService.getInventory()).thenReturn(netStorage);

            var busProvider = mock(IStorageProvider.class);
            var composite = new CompositeStorage(Map.of(
                    appeng.api.stacks.AEKeyType.items(), voidCell,
                    appeng.api.stacks.AEKeyType.fluids(), voidCell
            ));
            doAnswer(inv -> {
                IStorageMounts sink = inv.getArgument(0);
                sink.mount(composite, 0);
                return null;
            }).when(busProvider).mountInventories(any());

            when(grid.getMachines(any())).thenReturn(Set.of());
            when(grid.getMachineClasses()).thenReturn(Set.of(busProvider.getClass()));
            doReturn(Set.of(busProvider)).when(grid).getActiveMachines(busProvider.getClass());

            var session = MeInfiniteCellBridge.openSession(grid, netStorage, IActionSource.empty());
            assertTrue(session.isInfiniteSupply(cobble), "VoidPhaseCell behind CompositeStorage must be infinite for items");
            assertTrue(session.isInfiniteSupply(water), "VoidPhaseCell behind CompositeStorage must be infinite for fluids");
            assertNull(session.queryHugeStock(cobble));
            assertNull(session.queryHugeStock(water));
        }
    }

    @Test
    void asyncStockSnapshotReadsMainThreadGuardedCellsAndPlans64BatchCertusCycleOffThread() {
        var certus = AEItemKey.of(Items.QUARTZ);
        var charged = AEItemKey.of(Items.AMETHYST_SHARD);
        var dust = AEItemKey.of(Items.SUGAR);
        var water = AEFluidKey.of(Fluids.WATER);

        // Exact 64-batch Reaction Chamber style Certus diamond loop:
        // 64 Certus + 1000 Water -> 64 Charged
        // 1 Charged -> 1 Dust
        // 16 Dust + 16 Charged + 500 Water -> 64 Certus
        var pCharge64 = simplePattern(Map.of(certus, 64L, water, 1000L), Map.of(charged, 64L));
        var pCrush = simplePattern(Map.of(charged, 1L), Map.of(dust, 1L));
        var pGrow = simplePattern(Map.of(dust, 16L, charged, 16L, water, 500L), Map.of(certus, 64L));
        var index = PatternIndex.ofPatterns(List.of(pCharge64, pCrush, pGrow));

        // Simulate a main-thread-guarded storage (just like InfiniteStorageCell / external storage buses):
        // returns 64 on Server thread, returns 0 if queried off-thread!
        boolean[] onServerThread = {true};
        for (AEKey stockedSeed : new AEKey[]{certus, charged}) {
            onServerThread[0] = true;
            MEStorage guardedStorage = mock(MEStorage.class);
            when(guardedStorage.extract(any(), anyLong(), eq(Actionable.SIMULATE), any())).thenAnswer(inv -> {
                if (!onServerThread[0]) return 0L; // simulates server.isSameThread() == false!
                AEKey k = inv.getArgument(0);
                long req = inv.getArgument(1);
                if (k.equals(stockedSeed)) return Math.min(req, 64L);
                if (k.equals(water)) return req;
                return 0L;
            });

            var grid = mock(IGrid.class);
            var drive = mock(DriveBlockEntity.class);
            var fakeWaterInf = new TestInfinityWaterCell(water);
            when(drive.isPowered()).thenReturn(true);
            when(drive.getCellCount()).thenReturn(1);
            when(drive.getOriginalCellInventory(0)).thenReturn(fakeWaterInf);
            when(grid.getMachines(any())).thenReturn(Set.of());
            when(grid.getMachineClasses()).thenReturn(Set.of(DriveBlockEntity.class));
            when(grid.getMachines(DriveBlockEntity.class)).thenReturn(Set.of(drive));
            when(grid.getActiveMachines(DriveBlockEntity.class)).thenReturn(Set.of(drive));

            // 1. Capture snapshot on server thread (same flow as LunyiPlannerSessionManager)
            var session = MeInfiniteCellBridge.openSession(grid, guardedStorage, IActionSource.empty());
            var probeKeys = index.collectReachableKeys(charged, 8192);
            assertEquals(Set.of(charged, certus, dust, water), probeKeys);
            CraftPlanner2.HugeStockView snap = session.snapshotHugeStock(probeKeys);

            // 2. Switch to off-thread planner worker (where direct storage.extract would return 0!)
            onServerThread[0] = false;
            assertEquals(0L, guardedStorage.extract(stockedSeed, Long.MAX_VALUE, Actionable.SIMULATE, IActionSource.empty()));
            assertEquals(HugeCount.of(64L), snap.countHuge(stockedSeed),
                    "Pre-snapshotted stock must still read 64 off-thread for " + stockedSeed);

            var level = mock(Level.class);
            try (var validation = mockStatic(RecipeValidator.class)) {
                validation.when(() -> RecipeValidator.check(eq(level), any())).thenReturn(RecipeValidator.Check.OK);

                for (HugeCount orderAmt : new HugeCount[]{HugeCount.ONE, HugeCount.of(1000L), HugeCount.powerOfTen(100_000L)}) {
                    var res = CraftPlanner2.planHugeWithTree(
                            1L, new GenericStack(charged, Math.max(1L, orderAmt.clampToLong())),
                            orderAmt, orderAmt, snap, index, level, CraftPlanner2.DEFAULT_NODE_LIMIT,
                            false, "星渊仪 · 在线", List.of());
                    assertTrue(res.plan().success(), "64-batch Certus cycle must succeed off-thread with 64 "
                            + stockedSeed + " for order " + orderAmt.formatShort());
                    assertTrue(res.snapshot().readyToStart());
                    assertTrue(res.plan().missing().isEmpty());
                    assertTrue(res.plan().errors().isEmpty());
                }
            }
        }
    }

    @Test
    void endToEndAe2tsLunyiPlannerAndInstantSameTickDeliveryForUnboundedOrders() throws Exception {
        String jar = System.getenv("AE2TS_TEST_JAR");
        if (jar == null) {
            return; // Only runs full AE2TS ExactCount/ExactCraftingPlan integration when AE2TS_TEST_JAR is supplied
        }

        var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        var server = mock(MinecraftServer.class);
        var worldData = mock(WorldData.class);
        when(server.registryAccess()).thenReturn(registries);
        when(server.isSameThread()).thenReturn(true);
        when(server.getWorldData()).thenReturn(worldData);
        when(worldData.enabledFeatures()).thenReturn(FeatureFlags.DEFAULT_FLAGS);

        try (var hooks = mockStatic(ServerLifecycleHooks.class);
             var validation = mockStatic(RecipeValidator.class);
             var loader = new URLClassLoader(new URL[]{Path.of(jar).toUri().toURL()}, getClass().getClassLoader())) {
            hooks.when(ServerLifecycleHooks::getCurrentServer).thenReturn(server);
            validation.when(() -> RecipeValidator.check(any(), any())).thenReturn(RecipeValidator.Check.OK);

            var voidCell = (VoidPhaseCell) StorageCells.getCellInventory(ModItems.VOID_PHASE_O.toStack(), null);
            assertNotNull(voidCell);

            // Real InfiniteCellData wired through a mock InfiniteStorageCell
            var galaxyData = new InfiniteCellData();
            var galaxyCell = mock(InfiniteStorageCell.class);
            when(galaxyCell.getHugeAmount(any())).thenAnswer(inv -> galaxyData.amountHuge(inv.getArgument(0)));
            when(galaxyCell.insertHuge(any(), any(), anyBoolean())).thenAnswer(inv -> {
                AEKey k = inv.getArgument(0);
                HugeCount amt = inv.getArgument(1);
                boolean sim = inv.getArgument(2);
                if (!sim) galaxyData.insertHuge(k, amt);
                return amt;
            });
            when(galaxyCell.extractHuge(any(), any(), anyBoolean())).thenAnswer(inv ->
                    galaxyData.extractHuge(inv.getArgument(0), inv.getArgument(1), inv.getArgument(2)));
            when(galaxyCell.isPreferredStorageFor(any(), any())).thenReturn(true);

            var cobble = AEItemKey.of(Items.COBBLESTONE);
            var water = AEFluidKey.of(Fluids.WATER);
            var output = AEItemKey.of(Items.FURNACE);
            // Warm up VoidPhaseCell catalog
            assertTrue(voidCell.supplies(cobble));
            assertTrue(voidCell.supplies(water));

            // Pattern requiring BOTH item (8 cobble) AND fluid (1000 mB water) -> 1 furnace
            var pattern = simplePattern(Map.of(cobble, 8L, water, 1000L), Map.of(output, 1L));

            var grid = mock(IGrid.class);
            var service = mock(CraftingService.class);
            var storageService = mock(IStorageService.class);
            var netStorage = mock(MEStorage.class);
            var level = mock(Level.class);
            var drive = mock(DriveBlockEntity.class);
            var source = IActionSource.empty();

            when(grid.getCraftingService()).thenReturn(service);
            when(grid.getStorageService()).thenReturn(storageService);
            when(storageService.getInventory()).thenReturn(netStorage);
            when(grid.getMachines(any())).thenReturn(Set.of());
            when(grid.getMachineClasses()).thenReturn(Set.of(DriveBlockEntity.class));
            when(grid.getMachines(DriveBlockEntity.class)).thenReturn(Set.of(drive));
            when(grid.getActiveMachines(DriveBlockEntity.class)).thenReturn(Set.of(drive));
            when(drive.isPowered()).thenReturn(true);
            when(drive.getCellCount()).thenReturn(2);
            when(drive.getOriginalCellInventory(0)).thenReturn(voidCell);
            when(drive.getOriginalCellInventory(1)).thenReturn(galaxyCell);

            when(service.getCraftingFor(output)).thenReturn(List.of(pattern));
            when(service.getCraftingFor(cobble)).thenReturn(List.of());
            when(service.getCraftingFor(water)).thenReturn(List.of());
            when(service.getProviders(pattern)).thenReturn(List.of(mock(AstralCraftingProvider.class)));

            var wheel = mock(WheelchairCpuBlockEntity.class);
            var astral = mock(HolographicCoreAeNode.class);
            var node = mock(IGridNode.class);
            when(node.isActive()).thenReturn(true);
            when(astral.getActionableNode()).thenReturn(node);
            when(astral.isIntegrated()).thenReturn(true);
            when(astral.level()).thenReturn(level);
            when(wheel.getCluster()).thenReturn(mock(CraftingCPUCluster.class));
            when(wheel.getLevel()).thenReturn(level);
            when(grid.getMachines(WheelchairCpuBlockEntity.class)).thenReturn(Set.of(wheel));
            when(grid.getActiveMachines(WheelchairCpuBlockEntity.class)).thenReturn(Set.of(wheel));
            when(grid.getMachines(HolographicCoreAeNode.class)).thenReturn(Set.of(astral));
            when(grid.getActiveMachines(HolographicCoreAeNode.class)).thenReturn(Set.of(astral));

            var wheelCpu = WheelchairCpu.pool(grid).available();
            var astralCpu = AstralCpu.pool(grid).available();
            var cpus = ImmutableSet.<ICraftingCPU>of(wheelCpu, astralCpu);
            when(service.getCpus()).thenReturn(cpus);

            Class<?> exactCountClass = loader.loadClass("org.ae2ts.ae2ts.crafting.amount.ExactCount");
            var decodeCount = exactCountClass.getMethod("decode", String.class);

            Object[] rawTargets = new Object[]{
                    decodeCount.invoke(null, "|1:n:100000,"),
                    decodeCount.invoke(null, "|1:n:100000000,"),
                    decodeCount.invoke(null, "|1:m:0,")
            };
            HugeCount[] expectedTargets = new HugeCount[]{
                    HugeCount.powerOfTen(100_000L),
                    HugeCount.powerOfTen(100_000_000L),
                    HugeCount.avogadroTower()
            };

            HugeCount expectedStored = HugeCount.ZERO;
            for (int i = 0; i < rawTargets.length; i++) {
                HugeCount targetHuge = expectedTargets[i];
                Future<Object> planFuture = Ae2tsExactOrders.tryPlanWithLunyi(
                        grid, source, level, output, rawTargets[i], Map.of());
                assertNotNull(planFuture, "Lunyi planner must plan " + targetHuge.formatShort());
                Object exactPlan = planFuture.get();
                assertEquals(false, exactPlan.getClass().getMethod("simulation").invoke(exactPlan),
                        "VoidPhaseCell (item + fluid) must produce a complete non-simulation plan");

                for (ICraftingCPU cpu : cpus) {
                    var res = Ae2tsExactOrders.submit(cpu, grid, exactPlan, source, null,
                            child -> fail("Unbounded order " + targetHuge.formatShort()
                                    + " must execute in ONE Lunyi batch, never fall back to 64/tick AE2TS dispatch!"));
                    assertTrue(res.successful(), "Submit must succeed on " + cpu.getClass().getSimpleName());
                    expectedStored = expectedStored.add(targetHuge);
                }

                // Instant 1-tick delivery directly into Galaxy Heart!
                PendingDeliveries.flush(0, msg -> fail(msg));
                assertTrue(WheelchairCpu.pool(grid).jobs().isEmpty());
                assertTrue(AstralCpu.pool(grid).jobs().isEmpty());
                assertEquals(expectedStored, galaxyData.amountHuge(output),
                        "Exact unbounded amount must be stored immediately in Galaxy Heart");
            }

            // Never called chunked network extract on VoidPhaseCell resources
            verify(netStorage, never()).extract(eq(cobble), anyLong(), eq(Actionable.MODULATE), any());
            verify(netStorage, never()).extract(eq(water), anyLong(), eq(Actionable.MODULATE), any());
        }
    }

    private static IPatternDetails simplePattern(Map<AEKey, Long> inputs, Map<AEKey, Long> outputs) {
        var pattern = mock(IPatternDetails.class);
        IPatternDetails.IInput[] inArr = new IPatternDetails.IInput[inputs.size()];
        int idx = 0;
        for (var e : inputs.entrySet()) {
            var in = mock(IPatternDetails.IInput.class);
            when(in.getPossibleInputs()).thenReturn(new GenericStack[]{new GenericStack(e.getKey(), 1)});
            when(in.getMultiplier()).thenReturn(e.getValue());
            when(in.isValid(eq(e.getKey()), any())).thenReturn(true);
            inArr[idx++] = in;
        }
        List<GenericStack> outList = outputs.entrySet().stream()
                .map(e -> new GenericStack(e.getKey(), e.getValue()))
                .toList();
        when(pattern.getInputs()).thenReturn(inArr);
        when(pattern.getOutputs()).thenReturn(outList);
        when(pattern.getPrimaryOutput()).thenReturn(outList.getFirst());
        return pattern;
    }

    private static final class TestInfinityWaterCell implements StorageCell {
        private final AEKey key;

        TestInfinityWaterCell(AEKey key) {
            this.key = key;
        }

        @Override
        public long extract(AEKey what, long amount, Actionable mode, IActionSource source) {
            return key.equals(what) ? amount : 0L;
        }

        @Override
        public void getAvailableStacks(appeng.api.stacks.KeyCounter out) {
            out.add(key, Integer.MAX_VALUE);
        }

        @Override
        public appeng.api.storage.cells.CellState getStatus() {
            return appeng.api.storage.cells.CellState.NOT_EMPTY;
        }

        @Override
        public double getIdleDrain() {
            return 0.0;
        }

        @Override
        public void persist() {}

        @Override
        public net.minecraft.network.chat.Component getDescription() {
            return net.minecraft.network.chat.Component.empty();
        }
    }
}
