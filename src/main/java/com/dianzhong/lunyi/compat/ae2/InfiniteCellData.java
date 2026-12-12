package com.dianzhong.lunyi.compat.ae2;

import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

final class InfiniteCellData extends SavedData {
    private static final Factory<InfiniteCellData> FACTORY = new Factory<>(InfiniteCellData::new, InfiniteCellData::load);
    private static final BigInteger MAX_TRANSFER = BigInteger.valueOf(Long.MAX_VALUE);

    private final Map<AEKey, BigInteger> amounts = new HashMap<>();
    private final ListTag unavailable = new ListTag();
    private BigInteger total = BigInteger.ZERO;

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
        return total;
    }

    BigInteger amount(AEKey key) {
        return amounts.getOrDefault(key, BigInteger.ZERO);
    }

    void change(AEKey key, long delta) {
        BigInteger change = BigInteger.valueOf(delta);
        BigInteger updated = amount(key).add(change);
        if (updated.signum() < 0) {
            throw new IllegalArgumentException("Storage count cannot be negative");
        }
        if (updated.signum() == 0) {
            amounts.remove(key);
        } else {
            amounts.put(key, updated);
        }
        total = total.add(change);
        setDirty();
    }

    void getAvailableStacks(KeyCounter out) {
        amounts.forEach((key, amount) -> out.add(key, amount.min(MAX_TRANSFER).longValueExact()));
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
            } else {
                data.amounts.merge(key, amount, BigInteger::add);
            }
            data.total = data.total.add(amount);
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag entries = unavailable.copy();
        amounts.forEach((key, amount) -> {
            CompoundTag entry = new CompoundTag();
            entry.put("key", key.toTagGeneric(registries));
            entry.putByteArray("amount", amount.toByteArray());
            entries.add(entry);
        });
        tag.put("items", entries);
        return tag;
    }
}
