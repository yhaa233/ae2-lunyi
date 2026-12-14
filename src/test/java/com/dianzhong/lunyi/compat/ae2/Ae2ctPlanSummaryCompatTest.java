package com.dianzhong.lunyi.compat.ae2;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.menu.me.crafting.CraftingPlanSummary;
import appeng.menu.me.crafting.CraftingPlanSummaryEntry;
import java.util.List;
import org.junit.jupiter.api.Test;

class Ae2ctPlanSummaryCompatTest {

    private record FakeRecipeHelper(GenericStack output, List<?> recipes) {}

    private static final class FakeBridge implements Ae2ctPlanSummaryCompat.Bridge {
        Object job;
        int setCount;

        FakeBridge(Object initialJob) {
            this.job = initialJob;
        }

        @Override
        public boolean isSupported(Object summary) {
            return true;
        }

        @Override
        public Object getJob(Object summary) {
            return job;
        }

        @Override
        public void setJob(Object summary, Object helper) {
            this.job = helper;
            this.setCount++;
        }

        @Override
        public Object newRecipeHelper(GenericStack output, List<?> recipes) {
            return new FakeRecipeHelper(output, recipes);
        }
    }

    @Test
    void doesNothingWhenJobsAlreadyPopulated() {
        Object existing = new Object();
        FakeBridge bridge = new FakeBridge(existing);
        CraftingPlanSummary summary = new CraftingPlanSummary(0L, false, List.of());

        boolean patched = Ae2ctPlanSummaryCompat.ensureJobsPopulated(summary, null, bridge);

        assertFalse(patched);
        assertEquals(0, bridge.setCount);
        assertSame(existing, bridge.job);
    }

    @Test
    void populatesFromPlanFinalOutputWhenJobsNull() {
        FakeBridge bridge = new FakeBridge(null);
        AEKey key = mock(AEKey.class);
        long bigAmount = 3_000_000_000L;
        GenericStack expected = new GenericStack(key, bigAmount);
        ICraftingPlan plan = mock(ICraftingPlan.class);
        when(plan.finalOutput()).thenReturn(expected);
        CraftingPlanSummary summary = new CraftingPlanSummary(0L, false, List.of());

        boolean patched = Ae2ctPlanSummaryCompat.ensureJobsPopulated(summary, plan, bridge);

        assertTrue(patched);
        assertEquals(1, bridge.setCount);
        assertInstanceOf(FakeRecipeHelper.class, bridge.job);
        FakeRecipeHelper helper = (FakeRecipeHelper) bridge.job;
        assertEquals(expected, helper.output());
        assertTrue(helper.recipes().isEmpty());
    }

    @Test
    void fallsBackToCraftingEntryWhenPlanIsNull() {
        FakeBridge bridge = new FakeBridge(null);
        AEKey storedOnlyKey = mock(AEKey.class);
        AEKey craftedKey = mock(AEKey.class);
        CraftingPlanSummaryEntry storedEntry = new CraftingPlanSummaryEntry(storedOnlyKey, 0L, 500L, 0L);
        CraftingPlanSummaryEntry craftedEntry = new CraftingPlanSummaryEntry(craftedKey, 0L, 0L, 2_500_000_000L);
        CraftingPlanSummary summary = new CraftingPlanSummary(0L, false, List.of(storedEntry, craftedEntry));

        boolean patched = Ae2ctPlanSummaryCompat.ensureJobsPopulated(summary, null, bridge);

        assertTrue(patched);
        assertEquals(1, bridge.setCount);
        FakeRecipeHelper helper = (FakeRecipeHelper) bridge.job;
        assertSame(craftedKey, helper.output().what());
        assertEquals(2_500_000_000L, helper.output().amount());
        assertTrue(helper.recipes().isEmpty());
    }
}
