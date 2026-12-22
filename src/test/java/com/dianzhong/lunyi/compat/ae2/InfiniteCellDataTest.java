package com.dianzhong.lunyi.compat.ae2;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;

import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.Test;

class InfiniteCellDataTest {

    @Test
    void smallLongConservationAndZeroKeyCleanup() {
        var data = new InfiniteCellData();
        var iron = AEItemKey.of(Items.IRON_INGOT);
        var gold = AEItemKey.of(Items.GOLD_INGOT);

        assertTrue(data.isEmpty());
        assertFalse(data.hasKey(iron));
        assertEquals(BigInteger.ZERO, data.total());

        data.insertLong(iron, 64L);
        data.insertLong(iron, 36L);
        data.insertLong(gold, 50L);

        assertFalse(data.isEmpty());
        assertTrue(data.hasKey(iron));
        assertEquals(BigInteger.valueOf(100L), data.amount(iron));
        assertEquals(BigInteger.valueOf(150L), data.total());

        assertEquals(40L, data.extractLong(iron, 40L, true));
        assertEquals(BigInteger.valueOf(100L), data.amount(iron));

        assertEquals(100L, data.extractLong(iron, 200L, false));
        assertFalse(data.hasKey(iron));
        assertEquals(BigInteger.ZERO, data.amount(iron));
        assertEquals(BigInteger.valueOf(50L), data.total());

        assertEquals(50L, data.extractLong(gold, 50L, false));
        assertTrue(data.isEmpty());
        assertEquals(BigInteger.ZERO, data.total());
    }

    @Test
    void crossLongMaxUpgradePendingOverflowAndDowngrade() {
        var data = new InfiniteCellData();
        var stone = AEItemKey.of(Items.STONE);

        // Upgrade from longAmounts to bigAmounts
        data.insertLong(stone, Long.MAX_VALUE - 10L);
        assertFalse(data.hasBigEntries());
        data.insertLong(stone, 100L);
        assertTrue(data.hasBigEntries());
        BigInteger expected = BigInteger.valueOf(Long.MAX_VALUE).add(BigInteger.valueOf(90L));
        assertEquals(expected, data.amount(stone));
        assertEquals(expected, data.total());

        // Write-coalescing overflow in pendingDelta
        data.insertLong(stone, Long.MAX_VALUE - 5L);
        data.insertLong(stone, 20L);
        expected = expected.add(BigInteger.valueOf(Long.MAX_VALUE)).add(BigInteger.valueOf(15L));
        assertEquals(expected, data.amount(stone));
        assertEquals(expected, data.total());

        // Extract back down to Long.MAX_VALUE + 50, then downgrade across boundary
        BigInteger dropTo = BigInteger.valueOf(Long.MAX_VALUE).add(BigInteger.valueOf(50L));
        BigInteger toExtract = expected.subtract(dropTo);
        assertEquals(toExtract, data.extractBig(stone, toExtract, false));
        assertEquals(dropTo, data.amount(stone));
        assertTrue(data.hasBigEntries());

        assertEquals(100L, data.extractLong(stone, 100L, false));
        BigInteger afterDowngrade = BigInteger.valueOf(Long.MAX_VALUE - 50L);
        assertEquals(afterDowngrade, data.amount(stone));
        assertEquals(afterDowngrade, data.total());
        assertFalse(data.hasBigEntries());
    }

    @Test
    void extractInteractsAccuratelyWithPendingDelta() {
        var data = new InfiniteCellData();
        var diamond = AEItemKey.of(Items.DIAMOND);
        BigInteger base = BigInteger.TEN.pow(25);

        data.insertBig(diamond, base);
        data.insertLong(diamond, 500L);
        assertEquals(base.add(BigInteger.valueOf(500L)), data.amount(diamond));

        // Partial extract satisfied purely by pendingDelta
        assertEquals(200L, data.extractLong(diamond, 200L, false));
        assertEquals(base.add(BigInteger.valueOf(300L)), data.amount(diamond));

        // Extract exceeding pendingDelta folds delta cleanly
        assertEquals(1000L, data.extractLong(diamond, 1000L, false));
        assertEquals(base.subtract(BigInteger.valueOf(700L)), data.amount(diamond));
        assertEquals(base.subtract(BigInteger.valueOf(700L)), data.total());
    }

    @Test
    void hugeBigIntegerAndLongMixedConservationAndNbtRoundTrip() {
        var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        var data = new InfiniteCellData();
        var k50 = AEItemKey.of(Items.EMERALD);
        var k200 = AEItemKey.of(Items.NETHERITE_INGOT);
        var kSmall = AEItemKey.of(Items.REDSTONE);

        BigInteger a50 = BigInteger.TEN.pow(50);
        BigInteger a200 = BigInteger.TEN.pow(200);

        data.insertBig(k50, a50);
        data.insertLong(k50, 12345L); // leaves unflushed pendingDelta
        data.insertBig(k200, a200);
        data.insertLong(k200, 999L);  // leaves unflushed pendingDelta
        data.insertLong(kSmall, 777L);

        BigInteger expected50 = a50.add(BigInteger.valueOf(12345L));
        BigInteger expected200 = a200.add(BigInteger.valueOf(999L));
        BigInteger expectedTotal = expected50.add(expected200).add(BigInteger.valueOf(777L));

        assertEquals(expectedTotal, data.total());

        // KeyCounter saturates big entries to Long.MAX_VALUE
        KeyCounter kc = new KeyCounter();
        data.getAvailableStacks(kc);
        assertEquals(Long.MAX_VALUE, kc.get(k50));
        assertEquals(Long.MAX_VALUE, kc.get(k200));
        assertEquals(777L, kc.get(kSmall));

        // forEachStored sees logical balances including unflushed pendingDelta
        Map<AEKey, BigInteger> snapshot = new HashMap<>();
        data.forEachStored(snapshot::put);
        assertEquals(expected50, snapshot.get(k50));
        assertEquals(expected200, snapshot.get(k200));
        assertEquals(BigInteger.valueOf(777L), snapshot.get(kSmall));

        // Save must auto-flush pendingDelta and preserve unavailable entries
        CompoundTag saved = data.save(new CompoundTag(), registries);
        ListTag items = saved.getList("items", 10);
        CompoundTag unavailableEntry = new CompoundTag();
        CompoundTag fakeKey = new CompoundTag();
        fakeKey.putString("#t", "ae2:i");
        fakeKey.putString("id", "nonexistent_mod:ghost_item");
        unavailableEntry.put("key", fakeKey);
        unavailableEntry.putByteArray("amount", BigInteger.valueOf(42L).toByteArray());
        items.add(unavailableEntry);

        var reloaded = InfiniteCellData.load(saved, registries);
        assertEquals(expected50, reloaded.amount(k50));
        assertEquals(expected200, reloaded.amount(k200));
        assertEquals(BigInteger.valueOf(777L), reloaded.amount(kSmall));
        assertEquals(expectedTotal.add(BigInteger.valueOf(42L)), reloaded.total());
        assertFalse(reloaded.isDirty());

        // Extracting everything known still leaves cell non-empty due to unavailable item
        assertEquals(expected50, reloaded.extractBig(k50, expected50, false));
        assertEquals(expected200, reloaded.extractBig(k200, expected200, false));
        assertEquals(777L, reloaded.extractLong(kSmall, 777L, false));
        assertFalse(reloaded.isEmpty());
        assertEquals(BigInteger.valueOf(42L), reloaded.total());
    }
}
