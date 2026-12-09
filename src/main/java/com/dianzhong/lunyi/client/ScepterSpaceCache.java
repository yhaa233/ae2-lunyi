package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.item.SpacePocketStorage.SpaceSnapshotMeta;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/** 客户端缓存：保存服务端同步的「空间权能」已收纳选区样本列表。 */
public final class ScepterSpaceCache {
    private static List<SpaceSnapshotMeta> cached = List.of();
    private static boolean loaded = false;

    private ScepterSpaceCache() {}

    public static void accept(List<SpaceSnapshotMeta> list) {
        cached = (list == null) ? List.of() : List.copyOf(list);
        loaded = true;
    }

    public static List<SpaceSnapshotMeta> get() {
        return cached;
    }

    public static boolean isLoaded() {
        return loaded;
    }

    @Nullable
    public static SpaceSnapshotMeta findById(String id) {
        if (id == null || id.isEmpty()) return null;
        for (SpaceSnapshotMeta m : cached) {
            if (m.id().equals(id)) return m;
        }
        return null;
    }

    public static void clear() {
        cached = List.of();
        loaded = false;
    }
}
