package com.dianzhong.lunyi.compat.ae2;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.Nullable;

/**
 * 持久化保存「世界权柄」建立的 AE2 远程无线连线映射（目标方块坐标 -> 绑定的无线访问点坐标）。
 * <p>
 * 本类不引用任何 AE2 类型，可在未安装 AE2 或单元测试环境下安全加载。
 */
public final class ScepterAeWirelessData extends SavedData {
    public static final String DATA_NAME = "ae2_lunyi_scepter_ae_links";
    private static final String TAG_LINKS = "links";
    private static final String TAG_T_DIM = "t_dim";
    private static final String TAG_T_POS = "t_pos";
    private static final String TAG_AP_DIM = "ap_dim";
    private static final String TAG_AP_POS = "ap_pos";

    private static final Factory<ScepterAeWirelessData> FACTORY =
            new Factory<>(ScepterAeWirelessData::new, ScepterAeWirelessData::load);

    private final Map<GlobalPos, GlobalPos> targetToAccessPoint = new LinkedHashMap<>();

    public ScepterAeWirelessData() {}

    public static ScepterAeWirelessData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    public static ScepterAeWirelessData load(CompoundTag tag, HolderLookup.Provider registries) {
        ScepterAeWirelessData data = new ScepterAeWirelessData();
        ListTag list = tag.getList(TAG_LINKS, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            GlobalPos target = readPos(entry, TAG_T_DIM, TAG_T_POS);
            GlobalPos ap = readPos(entry, TAG_AP_DIM, TAG_AP_POS);
            if (target != null && ap != null && !target.equals(ap)) {
                data.targetToAccessPoint.put(target, ap);
            }
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (var entry : targetToAccessPoint.entrySet()) {
            CompoundTag item = new CompoundTag();
            writePos(item, TAG_T_DIM, TAG_T_POS, entry.getKey());
            writePos(item, TAG_AP_DIM, TAG_AP_POS, entry.getValue());
            list.add(item);
        }
        tag.put(TAG_LINKS, list);
        return tag;
    }

    public boolean putLink(GlobalPos target, GlobalPos accessPoint) {
        if (target == null || accessPoint == null || target.equals(accessPoint)) {
            return false;
        }
        GlobalPos normalizedTarget = GlobalPos.of(target.dimension(), target.pos().immutable());
        GlobalPos normalizedAp = GlobalPos.of(accessPoint.dimension(), accessPoint.pos().immutable());
        GlobalPos prev = targetToAccessPoint.put(normalizedTarget, normalizedAp);
        if (!normalizedAp.equals(prev)) {
            setDirty();
            return true;
        }
        return false;
    }

    @Nullable
    public GlobalPos removeLink(GlobalPos target) {
        if (target == null) return null;
        GlobalPos removed = targetToAccessPoint.remove(target);
        if (removed != null) {
            setDirty();
        }
        return removed;
    }

    @Nullable
    public GlobalPos getAccessPoint(GlobalPos target) {
        return target == null ? null : targetToAccessPoint.get(target);
    }

    public Map<GlobalPos, GlobalPos> getAllLinks() {
        return Collections.unmodifiableMap(targetToAccessPoint);
    }

    public int size() {
        return targetToAccessPoint.size();
    }

    @Nullable
    private static GlobalPos readPos(CompoundTag tag, String dimKey, String posKey) {
        if (!tag.contains(dimKey, Tag.TAG_STRING) || !tag.contains(posKey, Tag.TAG_LONG)) {
            return null;
        }
        ResourceLocation dimId = ResourceLocation.tryParse(tag.getString(dimKey));
        if (dimId == null) return null;
        ResourceKey<Level> dim = ResourceKey.create(Registries.DIMENSION, dimId);
        return GlobalPos.of(dim, BlockPos.of(tag.getLong(posKey)));
    }

    private static void writePos(CompoundTag tag, String dimKey, String posKey, GlobalPos pos) {
        tag.putString(dimKey, pos.dimension().location().toString());
        tag.putLong(posKey, pos.pos().asLong());
    }
}
