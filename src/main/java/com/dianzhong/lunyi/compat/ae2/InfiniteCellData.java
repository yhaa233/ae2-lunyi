package com.dianzhong.lunyi.compat.ae2;

import java.math.BigInteger;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;

import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.dianzhong.lunyi.compat.ae2.planner.HugeCount;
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
 * 银河之心（InfiniteStorageCell）底层四区无上限写合并存储内核：
 * <ol>
 *   <li>{@code longAmounts}：存量 {@code <= Long.MAX_VALUE} 的键，原生 {@code long} 零装箱；</li>
 *   <li>{@code bigAmounts}：存量 {@code Long.MAX_VALUE < x <= 10^10000} 的大数基数，兼容既有二进制存档、
 *       引力科技 {@code BigAmountsPayload}（UTF-8 上限 32,767 字符）与 {@code BigIntCodec}（16 KB）；</li>
 *   <li>{@code hugeAmounts}：超过 {@code 10^10000}（如 {@code 1e100000}、{@code 1e100000000} 乃至
 *       {@code 10^((6.02e23)^(6.02e23))}）的符号精确无上限存储，O(1) 内存与磁盘占用；</li>
 *   <li>{@code pendingDelta}：大数/超大数键的高频 {@code long} 写合并缓冲，溢出/大数扣减/存盘时才折叠。</li>
 * </ol>
 * 落盘格式与旧版 1.3.2 100% 向后兼容（{@code items} 保存 {@code long}/{@code BigInteger}，新增可选
 * {@code hugeItems} 保存超过 10,000 位的 {@link HugeCount} 符号编码）。
 */
final class InfiniteCellData extends SavedData {
    // Minecraft FriendlyByteBuf.writeUtf 上限 32,767 字符（ae2_gvt BigAmountsPayload 直接 writeUtf(amount.toString())），
    // 引力科技 BigIntCodec 上限 16,384 字节；10,000 位在多盘求和后依然远低于两个硬上限，超过部分统一走 HugeCount 符号同步。
    static final int MAX_INLINE_BIGINT_DIGITS = 10_000;
    static final BigInteger MAX_SAFE_WIRE_BIGINT = BigInteger.TEN.pow(MAX_INLINE_BIGINT_DIGITS);
    private static final int MAX_INLINE_BIGINT_BITS = (int) (MAX_INLINE_BIGINT_DIGITS * 3.321928);

    private static final Factory<InfiniteCellData> FACTORY = new Factory<>(InfiniteCellData::new, InfiniteCellData::load);

    private final Object2LongOpenHashMap<AEKey> longAmounts = new Object2LongOpenHashMap<>();
    private final Object2ObjectOpenHashMap<AEKey, BigInteger> bigAmounts = new Object2ObjectOpenHashMap<>();
    private final Object2ObjectOpenHashMap<AEKey, HugeCount> hugeAmounts = new Object2ObjectOpenHashMap<>();
    private final Object2LongOpenHashMap<AEKey> pendingDelta = new Object2LongOpenHashMap<>();
    private final ObjectOpenHashSet<AEKey> dirtyBigKeys = new ObjectOpenHashSet<>();
    private final ListTag unavailable = new ListTag();

    private long totalLongDelta;
    private HugeCount totalHuge = HugeCount.ZERO;
    @Nullable
    private HugeCount cachedTotalHuge = HugeCount.ZERO;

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

    HugeCount totalHuge() {
        if (this.cachedTotalHuge == null) {
            if (this.totalLongDelta != 0L) {
                this.totalHuge = this.totalHuge.add(this.totalLongDelta);
                this.totalLongDelta = 0L;
            }
            this.cachedTotalHuge = this.totalHuge;
        }
        return this.cachedTotalHuge;
    }

    BigInteger total() {
        HugeCount h = totalHuge();
        BigInteger expanded = h.toBigIntegerOrNull(MAX_INLINE_BIGINT_DIGITS);
        return expanded != null ? expanded : MAX_SAFE_WIRE_BIGINT;
    }

    boolean isEmpty() {
        return this.longAmounts.isEmpty() && this.bigAmounts.isEmpty()
                && this.hugeAmounts.isEmpty() && this.unavailable.isEmpty();
    }

    boolean hasKey(AEKey key) {
        return this.longAmounts.containsKey(key)
                || this.bigAmounts.containsKey(key)
                || this.hugeAmounts.containsKey(key);
    }

    boolean hasBigEntries() {
        return !this.bigAmounts.isEmpty() || !this.hugeAmounts.isEmpty();
    }

    boolean hasHugeEntries() {
        return !this.hugeAmounts.isEmpty();
    }

    boolean isHugeKey(AEKey key) {
        return this.hugeAmounts.containsKey(key);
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

    HugeCount amountHuge(AEKey key) {
        long curLong = this.longAmounts.getLong(key);
        if (curLong > 0L) {
            return HugeCount.of(curLong);
        }
        BigInteger base = this.bigAmounts.get(key);
        if (base != null) {
            long delta = this.pendingDelta.getLong(key);
            return HugeCount.of(delta != 0L ? base.add(BigInteger.valueOf(delta)) : base);
        }
        HugeCount huge = this.hugeAmounts.get(key);
        if (huge == null) {
            return HugeCount.ZERO;
        }
        long delta = this.pendingDelta.getLong(key);
        return delta != 0L ? huge.add(delta) : huge;
    }

    /**
     * 返回外部 {@link BigInteger} 接口可安全读取的数量（不会因超过 16KB 线协议上限导致客户端掉线）。
     * 本模组内部大数存取请优先使用 {@link #amountHuge(AEKey)}。
     */
    BigInteger amount(AEKey key) {
        long curLong = this.longAmounts.getLong(key);
        if (curLong > 0L) {
            return BigInteger.valueOf(curLong);
        }
        BigInteger base = this.bigAmounts.get(key);
        if (base != null) {
            long delta = this.pendingDelta.getLong(key);
            BigInteger exact = delta != 0L ? base.add(BigInteger.valueOf(delta)) : base;
            return exact.bitLength() <= MAX_INLINE_BIGINT_BITS ? exact : MAX_SAFE_WIRE_BIGINT;
        }
        HugeCount huge = this.hugeAmounts.get(key);
        if (huge == null) {
            return BigInteger.ZERO;
        }
        BigInteger expanded = amountHuge(key).toBigIntegerOrNull(MAX_INLINE_BIGINT_DIGITS);
        return expanded != null ? expanded : MAX_SAFE_WIRE_BIGINT;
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
                this.pendingDelta.removeLong(key);
                if (fitsInlineBig(merged)) {
                    this.bigAmounts.put(key, merged);
                } else {
                    this.bigAmounts.remove(key);
                    this.hugeAmounts.put(key, HugeCount.of(merged));
                }
            }
            this.dirtyBigKeys.add(key);
        } else if (this.hugeAmounts.containsKey(key)) {
            long delta = this.pendingDelta.getLong(key);
            if (amount <= Long.MAX_VALUE - delta) {
                this.pendingDelta.put(key, delta + amount);
            } else {
                HugeCount merged = this.hugeAmounts.get(key).add(delta).add(amount);
                this.hugeAmounts.put(key, merged);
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
        if (!fitsInlineBig(amount) || this.hugeAmounts.containsKey(key)) {
            insertHuge(key, HugeCount.of(amount));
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
        if (fitsInlineBig(updated)) {
            this.bigAmounts.put(key, updated);
        } else {
            this.bigAmounts.remove(key);
            this.hugeAmounts.put(key, HugeCount.of(updated));
        }
        this.dirtyBigKeys.add(key);
        addTotalHuge(HugeCount.of(amount));
        setDirty();
    }

    void insertHuge(AEKey key, HugeCount amount) {
        if (key == null || amount == null || amount.signum() <= 0) {
            return;
        }
        if (amount.fitsUnsignedPositiveLong()) {
            insertLong(key, amount.clampToLong());
            return;
        }
        if (!this.hugeAmounts.containsKey(key)) {
            BigInteger inline = amount.toBigIntegerOrNull(MAX_INLINE_BIGINT_DIGITS);
            if (inline != null && fitsInlineBig(inline)) {
                insertBig(key, inline);
                return;
            }
        }
        long curLong = this.longAmounts.removeLong(key);
        BigInteger curBig = this.bigAmounts.remove(key);
        HugeCount curHuge = this.hugeAmounts.get(key);
        long delta = this.pendingDelta.removeLong(key);

        HugeCount updated = amount;
        if (curHuge != null) {
            updated = updated.add(curHuge);
        }
        if (curBig != null) {
            updated = updated.add(curBig);
        }
        if (curLong > 0L) {
            updated = updated.add(curLong);
        }
        if (delta > 0L) {
            updated = updated.add(delta);
        }
        this.hugeAmounts.put(key, updated);
        this.dirtyBigKeys.add(key);
        addTotalHuge(amount);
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
        if (base != null) {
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

        HugeCount hugeBase = this.hugeAmounts.get(key);
        if (hugeBase == null) {
            return 0L;
        }
        // Invariant: hugeBase > 10^36000 >> Long.MAX_VALUE.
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
                HugeCount rem = hugeBase.add(delta - amount);
                this.pendingDelta.removeLong(key);
                storeReducedHuge(key, rem);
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
        if (this.hugeAmounts.containsKey(key) || !fitsInlineBig(amount)) {
            HugeCount got = extractHuge(key, HugeCount.of(amount), simulate);
            BigInteger expanded = got.toBigIntegerOrNull(MAX_INLINE_BIGINT_DIGITS);
            return expanded != null ? expanded : amount;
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
            subtractTotalHuge(HugeCount.of(extracted));
            setDirty();
        }
        return extracted;
    }

    HugeCount extractHuge(AEKey key, HugeCount amount, boolean simulate) {
        if (key == null || amount == null || amount.signum() <= 0) {
            return HugeCount.ZERO;
        }
        if (amount.fitsUnsignedPositiveLong()) {
            long extracted = extractLong(key, amount.clampToLong(), simulate);
            return extracted == 0L ? HugeCount.ZERO : HugeCount.of(extracted);
        }
        long curLong = this.longAmounts.getLong(key);
        if (curLong > 0L) {
            HugeCount extracted = HugeCount.of(curLong);
            if (!simulate) {
                this.longAmounts.removeLong(key);
                subtractTotalLong(curLong);
                setDirty();
            }
            return extracted;
        }
        BigInteger bigBase = this.bigAmounts.get(key);
        if (bigBase != null) {
            long delta = this.pendingDelta.getLong(key);
            HugeCount available = HugeCount.of(delta > 0L ? bigBase.add(BigInteger.valueOf(delta)) : bigBase);
            HugeCount extracted = available.min(amount);
            if (!simulate && extracted.signum() > 0) {
                this.pendingDelta.removeLong(key);
                HugeCount rem = available.subtract(extracted);
                this.bigAmounts.remove(key);
                storeReducedHuge(key, rem);
                this.dirtyBigKeys.add(key);
                subtractTotalHuge(extracted);
                setDirty();
            }
            return extracted;
        }
        HugeCount hugeBase = this.hugeAmounts.get(key);
        if (hugeBase == null) {
            return HugeCount.ZERO;
        }
        long delta = this.pendingDelta.getLong(key);
        HugeCount available = delta > 0L ? hugeBase.add(delta) : hugeBase;
        HugeCount extracted = available.min(amount);
        if (!simulate && extracted.signum() > 0) {
            this.pendingDelta.removeLong(key);
            HugeCount rem = available.subtract(extracted);
            this.hugeAmounts.remove(key);
            storeReducedHuge(key, rem);
            this.dirtyBigKeys.add(key);
            subtractTotalHuge(extracted);
            setDirty();
        }
        return extracted;
    }

    private void storeReducedHuge(AEKey key, HugeCount rem) {
        if (rem.signum() <= 0) {
            this.hugeAmounts.remove(key);
            this.bigAmounts.remove(key);
            this.longAmounts.removeLong(key);
            return;
        }
        if (rem.fitsUnsignedPositiveLong()) {
            this.hugeAmounts.remove(key);
            this.bigAmounts.remove(key);
            this.longAmounts.put(key, rem.clampToLong());
            return;
        }
        BigInteger inline = rem.toBigIntegerOrNull(MAX_INLINE_BIGINT_DIGITS);
        if (inline != null && fitsInlineBig(inline)) {
            this.hugeAmounts.remove(key);
            this.bigAmounts.put(key, inline);
        } else {
            this.bigAmounts.remove(key);
            this.hugeAmounts.put(key, rem);
        }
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
                    BigInteger merged = base.add(BigInteger.valueOf(delta));
                    if (fitsInlineBig(merged)) {
                        this.bigAmounts.put(key, merged);
                    } else {
                        this.bigAmounts.remove(key);
                        this.hugeAmounts.put(key, HugeCount.of(merged));
                    }
                } else {
                    HugeCount huge = this.hugeAmounts.get(key);
                    if (huge != null) {
                        this.hugeAmounts.put(key, huge.add(delta));
                    }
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
        for (AEKey key : this.hugeAmounts.keySet()) {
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
            consumer.accept(key, exact.bitLength() <= MAX_INLINE_BIGINT_BITS ? exact : MAX_SAFE_WIRE_BIGINT);
        }
        for (AEKey key : this.hugeAmounts.keySet()) {
            consumer.accept(key, amount(key));
        }
    }

    void forEachBigEntry(BiConsumer<AEKey, HugeCount> consumer, boolean hugeOnly) {
        if (!hugeOnly) {
            for (Object2ObjectMap.Entry<AEKey, BigInteger> entry : Object2ObjectMaps.fastIterable(this.bigAmounts)) {
                AEKey key = entry.getKey();
                long delta = this.pendingDelta.getLong(key);
                BigInteger exact = delta != 0L ? entry.getValue().add(BigInteger.valueOf(delta)) : entry.getValue();
                consumer.accept(key, HugeCount.of(exact));
            }
        }
        for (Object2ObjectMap.Entry<AEKey, HugeCount> entry : Object2ObjectMaps.fastIterable(this.hugeAmounts)) {
            AEKey key = entry.getKey();
            long delta = this.pendingDelta.getLong(key);
            HugeCount exact = delta != 0L ? entry.getValue().add(delta) : entry.getValue();
            consumer.accept(key, exact);
        }
    }

    private void addTotalLong(long delta) {
        if (this.totalLongDelta > Long.MAX_VALUE - delta) {
            this.totalHuge = this.totalHuge.add(this.totalLongDelta).add(delta);
            this.totalLongDelta = 0L;
        } else {
            this.totalLongDelta += delta;
        }
        this.cachedTotalHuge = null;
    }

    private void subtractTotalLong(long delta) {
        if (this.totalLongDelta < Long.MIN_VALUE + delta) {
            this.totalHuge = this.totalHuge.add(this.totalLongDelta).subtract(delta);
            this.totalLongDelta = 0L;
        } else {
            this.totalLongDelta -= delta;
        }
        this.cachedTotalHuge = null;
    }

    private void addTotalHuge(HugeCount delta) {
        this.totalHuge = this.totalHuge.add(delta);
        this.cachedTotalHuge = null;
    }

    private void subtractTotalHuge(HugeCount delta) {
        this.totalHuge = this.totalHuge.subtract(delta);
        this.cachedTotalHuge = null;
    }

    private static boolean fitsInlineBig(BigInteger value) {
        return value.bitLength() <= MAX_INLINE_BIGINT_BITS;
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
                data.addTotalHuge(HugeCount.of(amount));
            } else {
                data.insertBig(key, amount);
            }
        }
        for (Tag element : tag.getList("hugeItems", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) element;
            String raw = entry.getString("exact");
            if (raw.isEmpty()) {
                continue;
            }
            HugeCount amount;
            try {
                amount = HugeCount.decode(raw);
            } catch (IllegalArgumentException ignored) {
                continue;
            }
            if (amount.signum() <= 0) {
                continue;
            }
            CompoundTag keyTag = entry.getCompound("key");
            AEKey key = keyTag.contains(AEKey.TYPE_FIELD) ? AEKey.fromTagGeneric(registries, keyTag)
                    : AEItemKey.fromTag(registries, keyTag);
            if (key == null) {
                data.unavailable.add(entry.copy());
                data.addTotalHuge(amount);
            } else {
                data.insertHuge(key, amount);
            }
        }
        data.clearDirtyBigKeys();
        data.setDirty(false);
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        flushAllPending();
        ListTag entries = new ListTag();
        ListTag hugeEntries = new ListTag();
        for (Tag u : this.unavailable) {
            CompoundTag ct = (CompoundTag) u;
            if (ct.contains("exact")) {
                hugeEntries.add(ct.copy());
            } else {
                entries.add(ct.copy());
            }
        }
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
        for (Object2ObjectMap.Entry<AEKey, HugeCount> entry : Object2ObjectMaps.fastIterable(this.hugeAmounts)) {
            HugeCount val = entry.getValue();
            if (val == null || val.signum() <= 0) {
                continue;
            }
            CompoundTag itemTag = new CompoundTag();
            itemTag.put("key", entry.getKey().toTagGeneric(registries));
            itemTag.putString("exact", val.encode());
            hugeEntries.add(itemTag);
        }
        tag.put("items", entries);
        if (!hugeEntries.isEmpty()) {
            tag.put("hugeItems", hugeEntries);
        }
        return tag;
    }
}
