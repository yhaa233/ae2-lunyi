package com.dianzhong.lunyi.compat.ae2;

import java.math.BigInteger;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;

import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongMaps;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMaps;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.Nullable;

/**
 * 银河之心（InfiniteStorageCell）底层三区写合并存储内核：
 * <ol>
 *   <li>{@code longAmounts}：存量 {@code <= Long.MAX_VALUE} 的键，原生 {@code long} 零装箱；</li>
 *   <li>{@code bigAmounts}：存量 {@code > Long.MAX_VALUE} 的大数基数；</li>
 *   <li>{@code pendingDelta}：大数键的高频 {@code long} 写合并缓冲，溢出/大数扣减/存盘时才折叠；</li>
 *   <li>{@code totalLongDelta + totalBig}：全局总量惰性折叠，避免热路径重复 {@link BigInteger#add}。</li>
 * </ol>
 * 落盘格式与旧版 1.3.2 100% 兼容（{@code ae2_lunyi_cell_<uuid>}、{@code items}、{@code key}、二进制 {@code amount}）。
 */
final class InfiniteCellData extends SavedData {
    private static final Factory<InfiniteCellData> FACTORY = new Factory<>(InfiniteCellData::new, InfiniteCellData::load);

    private final Object2LongOpenHashMap<AEKey> longAmounts = new Object2LongOpenHashMap<>();
    private final Object2ObjectOpenHashMap<AEKey, BigInteger> bigAmounts = new Object2ObjectOpenHashMap<>();
    private final Object2LongOpenHashMap<AEKey> pendingDelta = new Object2LongOpenHashMap<>();
    private final ObjectOpenHashSet<AEKey> dirtyBigKeys = new ObjectOpenHashSet<>();
    private final ListTag unavailable = new ListTag();

    private long totalLongDelta;
    private BigInteger totalBig = BigInteger.ZERO;
    @Nullable
    private BigInteger cachedTotal = BigInteger.ZERO;

    InfiniteCellData() {
        this.longAmounts.defaultReturnValue(0L);
        this.pendingDelta.defaultReturnValue(0L);
    }

    static InfiniteCellData get(MinecraftServer server, UUID id) {
        return server.overworld().getDataStorage().get(FACTORY, fileName(id));
    }

    static InfiniteCellData create(MinecraftServer server, UUID id) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, fileName(id));
    }

    private static String fileName(UUID id) {
        return "ae2_lunyi_cell_" + id;
    }

    BigInteger total() {
        if (this.cachedTotal == null) {
            if (this.totalLongDelta != 0L) {
                this.totalBig = this.totalBig.add(BigInteger.valueOf(this.totalLongDelta));
                this.totalLongDelta = 0L;
            }
            this.cachedTotal = this.totalBig;
        }
        return this.cachedTotal;
    }

    boolean isEmpty() {
        return this.longAmounts.isEmpty() && this.bigAmounts.isEmpty() && this.unavailable.isEmpty();
    }

    boolean hasKey(AEKey key) {
        return this.longAmounts.containsKey(key) || this.bigAmounts.containsKey(key);
    }

    boolean hasBigEntries() {
        return !this.bigAmounts.isEmpty();
    }

    boolean hasDirtyBigKeys() {
        return !this.dirtyBigKeys.isEmpty();
    }

    Set<AEKey> copyDirtyBigKeys() {
        return this.dirtyBigKeys.isEmpty() ? Set.of() : Set.copyOf(this.dirtyBigKeys);
    }

    void clearDirtyBigKeys() {
        this.dirtyBigKeys.clear();
    }

    BigInteger amount(AEKey key) {
        long curLong = this.longAmounts.getLong(key);
        if (curLong > 0L) {
            return BigInteger.valueOf(curLong);
        }
        BigInteger base = this.bigAmounts.get(key);
        if (base == null) {
            return BigInteger.ZERO;
        }
        long delta = this.pendingDelta.getLong(key);
        return delta != 0L ? base.add(BigInteger.valueOf(delta)) : base;
    }

    void insertLong(AEKey key, long amount) {
        if (amount <= 0L) {
            return;
        }
        long cur = this.longAmounts.getLong(key);
        if (cur > 0L) {
            if (amount <= Long.MAX_VALUE - cur) {
                this.longAmounts.put(key, cur + amount);
            } else {
                this.longAmounts.removeLong(key);
                this.bigAmounts.put(key, BigInteger.valueOf(cur).add(BigInteger.valueOf(amount)));
                this.dirtyBigKeys.add(key);
            }
        } else if (this.bigAmounts.containsKey(key)) {
            long delta = this.pendingDelta.getLong(key);
            if (amount <= Long.MAX_VALUE - delta) {
                this.pendingDelta.put(key, delta + amount);
            } else {
                BigInteger merged = this.bigAmounts.get(key)
                        .add(BigInteger.valueOf(delta))
                        .add(BigInteger.valueOf(amount));
                this.bigAmounts.put(key, merged);
                this.pendingDelta.removeLong(key);
            }
            this.dirtyBigKeys.add(key);
        } else {
            this.longAmounts.put(key, amount);
        }
        addTotalLong(amount);
        setDirty();
    }

    void insertBig(AEKey key, BigInteger amount) {
        if (amount == null || amount.signum() <= 0) {
            return;
        }
        if (amount.bitLength() <= 63) {
            insertLong(key, amount.longValueExact());
            return;
        }
        long curLong = this.longAmounts.removeLong(key);
        BigInteger curBig = this.bigAmounts.get(key);
        long delta = this.pendingDelta.removeLong(key);

        BigInteger updated = amount;
        if (curBig != null) {
            updated = updated.add(curBig);
        }
        if (curLong > 0L) {
            updated = updated.add(BigInteger.valueOf(curLong));
        }
        if (delta > 0L) {
            updated = updated.add(BigInteger.valueOf(delta));
        }
        this.bigAmounts.put(key, updated);
        this.dirtyBigKeys.add(key);
        addTotalBig(amount);
        setDirty();
    }

    long extractLong(AEKey key, long amount, boolean simulate) {
        if (amount <= 0L) {
            return 0L;
        }
        long cur = this.longAmounts.getLong(key);
        if (cur > 0L) {
            long extracted = Math.min(cur, amount);
            if (!simulate) {
                long rem = cur - extracted;
                if (rem == 0L) {
                    this.longAmounts.removeLong(key);
                } else {
                    this.longAmounts.put(key, rem);
                }
                subtractTotalLong(extracted);
                setDirty();
            }
            return extracted;
        }

        BigInteger base = this.bigAmounts.get(key);
        if (base == null) {
            return 0L;
        }
        // Invariant: base > Long.MAX_VALUE and pendingDelta >= 0, so logical balance always >= amount.
        if (!simulate) {
            long delta = this.pendingDelta.getLong(key);
            if (delta >= amount) {
                long remDelta = delta - amount;
                if (remDelta == 0L) {
                    this.pendingDelta.removeLong(key);
                } else {
                    this.pendingDelta.put(key, remDelta);
                }
            } else {
                // 0 <= delta < amount <= Long.MAX_VALUE => (delta - amount) fits cleanly in signed long.
                BigInteger rem = base.add(BigInteger.valueOf(delta - amount));
                this.pendingDelta.removeLong(key);
                if (rem.signum() <= 0) {
                    this.bigAmounts.remove(key);
                } else if (rem.bitLength() <= 63) {
                    this.bigAmounts.remove(key);
                    this.longAmounts.put(key, rem.longValueExact());
                } else {
                    this.bigAmounts.put(key, rem);
                }
            }
            this.dirtyBigKeys.add(key);
            subtractTotalLong(amount);
            setDirty();
        }
        return amount;
    }

    BigInteger extractBig(AEKey key, BigInteger amount, boolean simulate) {
        if (amount == null || amount.signum() <= 0) {
            return BigInteger.ZERO;
        }
        if (amount.bitLength() <= 63) {
            long extracted = extractLong(key, amount.longValueExact(), simulate);
            return extracted == 0L ? BigInteger.ZERO : BigInteger.valueOf(extracted);
        }
        long curLong = this.longAmounts.getLong(key);
        if (curLong > 0L) {
            BigInteger extracted = BigInteger.valueOf(curLong);
            if (!simulate) {
                this.longAmounts.removeLong(key);
                subtractTotalLong(curLong);
                setDirty();
            }
            return extracted;
        }
        BigInteger base = this.bigAmounts.get(key);
        if (base == null) {
            return BigInteger.ZERO;
        }
        long delta = this.pendingDelta.getLong(key);
        BigInteger available = delta > 0L ? base.add(BigInteger.valueOf(delta)) : base;
        BigInteger extracted = available.min(amount);
        if (!simulate && extracted.signum() > 0) {
            this.pendingDelta.removeLong(key);
            BigInteger rem = available.subtract(extracted);
            if (rem.signum() <= 0) {
                this.bigAmounts.remove(key);
            } else if (rem.bitLength() <= 63) {
                this.bigAmounts.remove(key);
                this.longAmounts.put(key, rem.longValueExact());
            } else {
                this.bigAmounts.put(key, rem);
            }
            this.dirtyBigKeys.add(key);
            subtractTotalBig(extracted);
            setDirty();
        }
        return extracted;
    }

    void change(AEKey key, long delta) {
        if (delta > 0L) {
            insertLong(key, delta);
        } else if (delta < 0L) {
            BigInteger toRemove = BigInteger.valueOf(delta).negate();
            BigInteger extracted = extractBig(key, toRemove, false);
            if (!extracted.equals(toRemove)) {
                throw new IllegalArgumentException("Storage count cannot be negative");
            }
        }
    }

    void flushAllPending() {
        if (this.pendingDelta.isEmpty()) {
            return;
        }
        for (Object2LongMap.Entry<AEKey> entry : Object2LongMaps.fastIterable(this.pendingDelta)) {
            long delta = entry.getLongValue();
            if (delta != 0L) {
                AEKey key = entry.getKey();
                BigInteger base = this.bigAmounts.get(key);
                if (base != null) {
                    this.bigAmounts.put(key, base.add(BigInteger.valueOf(delta)));
                }
            }
        }
        this.pendingDelta.clear();
    }

    void getAvailableStacks(KeyCounter out) {
        for (Object2LongMap.Entry<AEKey> entry : Object2LongMaps.fastIterable(this.longAmounts)) {
            long val = entry.getLongValue();
            if (val > 0L) {
                out.add(entry.getKey(), val);
            }
        }
        for (AEKey key : this.bigAmounts.keySet()) {
            out.add(key, Long.MAX_VALUE);
        }
    }

    void forEachStored(BiConsumer<AEKey, BigInteger> consumer) {
        for (Object2LongMap.Entry<AEKey> entry : Object2LongMaps.fastIterable(this.longAmounts)) {
            long val = entry.getLongValue();
            if (val > 0L) {
                consumer.accept(entry.getKey(), BigInteger.valueOf(val));
            }
        }
        for (Object2ObjectMap.Entry<AEKey, BigInteger> entry : Object2ObjectMaps.fastIterable(this.bigAmounts)) {
            AEKey key = entry.getKey();
            long delta = this.pendingDelta.getLong(key);
            BigInteger exact = delta != 0L ? entry.getValue().add(BigInteger.valueOf(delta)) : entry.getValue();
            consumer.accept(key, exact);
        }
    }

    void forEachBigEntry(BiConsumer<AEKey, BigInteger> consumer) {
        for (Object2ObjectMap.Entry<AEKey, BigInteger> entry : Object2ObjectMaps.fastIterable(this.bigAmounts)) {
            AEKey key = entry.getKey();
            long delta = this.pendingDelta.getLong(key);
            BigInteger exact = delta != 0L ? entry.getValue().add(BigInteger.valueOf(delta)) : entry.getValue();
            consumer.accept(key, exact);
        }
    }

    private void addTotalLong(long delta) {
        if (this.totalLongDelta > Long.MAX_VALUE - delta) {
            this.totalBig = this.totalBig
                    .add(BigInteger.valueOf(this.totalLongDelta))
                    .add(BigInteger.valueOf(delta));
            this.totalLongDelta = 0L;
        } else {
            this.totalLongDelta += delta;
        }
        this.cachedTotal = null;
    }

    private void subtractTotalLong(long delta) {
        if (this.totalLongDelta < Long.MIN_VALUE + delta) {
            this.totalBig = this.totalBig
                    .add(BigInteger.valueOf(this.totalLongDelta))
                    .subtract(BigInteger.valueOf(delta));
            this.totalLongDelta = 0L;
        } else {
            this.totalLongDelta -= delta;
        }
        this.cachedTotal = null;
    }

    private void addTotalBig(BigInteger delta) {
        this.totalBig = this.totalBig.add(delta);
        this.cachedTotal = null;
    }

    private void subtractTotalBig(BigInteger delta) {
        this.totalBig = this.totalBig.subtract(delta);
        this.cachedTotal = null;
    }

    static InfiniteCellData load(CompoundTag tag, HolderLookup.Provider registries) {
        InfiniteCellData data = new InfiniteCellData();
        for (Tag element : tag.getList("items", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) element;
            byte[] encoded = entry.getByteArray("amount");
            if (encoded.length == 0) {
                continue;
            }
            BigInteger amount = new BigInteger(1, encoded);
            if (amount.signum() == 0) {
                continue;
            }
            CompoundTag keyTag = entry.getCompound("key");
            // Original disks saved untyped AEItemKey tags.
            AEKey key = keyTag.contains(AEKey.TYPE_FIELD) ? AEKey.fromTagGeneric(registries, keyTag)
                    : AEItemKey.fromTag(registries, keyTag);
            if (key == null) {
                // Keep entries for removed mods so the items return if the mod is reinstalled.
                data.unavailable.add(entry.copy());
                data.addTotalBig(amount);
            } else {
                data.insertBig(key, amount);
            }
        }
        data.clearDirtyBigKeys();
        data.setDirty(false);
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        flushAllPending();
        ListTag entries = this.unavailable.copy();
        for (Object2LongMap.Entry<AEKey> entry : Object2LongMaps.fastIterable(this.longAmounts)) {
            long val = entry.getLongValue();
            if (val <= 0L) {
                continue;
            }
            CompoundTag itemTag = new CompoundTag();
            itemTag.put("key", entry.getKey().toTagGeneric(registries));
            itemTag.putByteArray("amount", BigInteger.valueOf(val).toByteArray());
            entries.add(itemTag);
        }
        for (Object2ObjectMap.Entry<AEKey, BigInteger> entry : Object2ObjectMaps.fastIterable(this.bigAmounts)) {
            BigInteger val = entry.getValue();
            if (val == null || val.signum() <= 0) {
                continue;
            }
            CompoundTag itemTag = new CompoundTag();
            itemTag.put("key", entry.getKey().toTagGeneric(registries));
            itemTag.putByteArray("amount", val.toByteArray());
            entries.add(itemTag);
        }
        tag.put("items", entries);
        return tag;
    }
}
