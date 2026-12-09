package com.dianzhong.lunyi.client;

import java.util.Collections;
import java.util.List;
import net.minecraft.client.Minecraft;

/**
 * 客户端缓存服务端同步过来的全整合包结构 ID 列表。
 */
public final class ScepterStructureCache {
    private static volatile List<String> structures = Collections.emptyList();
    private static volatile boolean loaded = false;

    private ScepterStructureCache() {}

    public static List<String> getStructures() {
        return structures;
    }

    public static boolean isLoaded() {
        return loaded;
    }

    public static void accept(List<String> list) {
        structures = List.copyOf(list);
        loaded = true;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof ScepterStructurePickerScreen picker) {
            picker.onStructuresUpdated();
        }
    }

    public static void clear() {
        structures = Collections.emptyList();
        loaded = false;
    }
}
