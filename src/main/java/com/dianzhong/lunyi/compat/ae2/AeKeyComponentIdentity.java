package com.dianzhong.lunyi.compat.ae2;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 识别携带身份型 {@code DataComponent} 的 {@link AEKey}（例如无尽贪婪/合成拓展奇点、药水、附魔书、
 * 蜜蜂基因等共享同一注册名但按组件区分不同物品的变体），防止模糊匹配把不同变体混为一谈。
 */
public final class AeKeyComponentIdentity {
    private AeKeyComponentIdentity() {}

    /**
     * 判断给定 {@link AEKey} 是否带有影响物品身份的 DataComponent（排除纯耐久损耗 {@link DataComponents#DAMAGE}）。
     */
    public static boolean hasIdentityComponents(@Nullable AEKey key) {
        if (key == null) return false;
        if (key instanceof AEItemKey itemKey) {
            DataComponentPatch patch = itemKey.getReadOnlyStack().getComponentsPatch();
            if (patch.isEmpty()) return false;
            for (Map.Entry<DataComponentType<?>, java.util.Optional<?>> entry : patch.entrySet()) {
                DataComponentType<?> type = entry.getKey();
                if (type != DataComponents.DAMAGE) {
                    return true;
                }
            }
            return false;
        }
        if (key instanceof AEFluidKey fluidKey) {
            return !fluidKey.toStack(1).getComponentsPatch().isEmpty();
        }
        return false;
    }

    /**
     * 为 {@link AEKey} 生成稳定且区分身份组件的唯一键：
     * 普通无身份组件物品保持原注册名（例如 {@code minecraft:iron_ingot}，完全兼容既有配置），
     * 奇点/药水/附魔书等组件变体则附加规范化组件指纹，避免保留某一种奇点时误锁全部奇点。
     */
    public static String reserveKey(@Nullable AEKey key) {
        if (key == null) return "";
        String baseId = String.valueOf(key.getId());
        if (!hasIdentityComponents(key)) {
            return baseId;
        }
        if (key instanceof AEItemKey itemKey) {
            return baseId + "#" + canonicalPatchFingerprint(itemKey.getReadOnlyStack().getComponentsPatch());
        }
        if (key instanceof AEFluidKey fluidKey) {
            return baseId + "#" + canonicalPatchFingerprint(fluidKey.toStack(1).getComponentsPatch());
        }
        return baseId + "#" + key;
    }

    private static String canonicalPatchFingerprint(DataComponentPatch patch) {
        List<String> parts = new ArrayList<>();
        for (Map.Entry<DataComponentType<?>, java.util.Optional<?>> entry : patch.entrySet()) {
            DataComponentType<?> type = entry.getKey();
            if (type == DataComponents.DAMAGE) continue;
            parts.add(type + "=" + entry.getValue().map(String::valueOf).orElse("<removed>"));
        }
        parts.sort(Comparator.naturalOrder());
        return Integer.toHexString(String.join(";", parts).hashCode());
    }

    /**
     * 供 ExtendedAE Plus 的 {@code NetworkItemCache.find(AEKey)} 模糊回退使用：
     * <ul>
     *   <li>若查询键本身带有身份组件（如 {@code avaritia:singularity[singularity_id=...]}），直接禁止跨组件回退；</li>
     *   <li>若查询键无身份组件，仅保留组内同样不带身份组件的条目（如损坏工具），剔除奇点/附魔书等变体。</li>
     * </ul>
     */
    @SuppressWarnings("unchecked")
    public static <V> @Nullable Map<AEKey, V> filterFuzzyFallbackGroup(
            @Nullable AEKey queryKey,
            @Nullable Map<AEKey, V> primaryGroup
    ) {
        if (primaryGroup == null || primaryGroup.isEmpty()) {
            return null;
        }
        if (hasIdentityComponents(queryKey)) {
            return null;
        }
        boolean anyFiltered = false;
        for (AEKey candidate : primaryGroup.keySet()) {
            if (hasIdentityComponents(candidate)) {
                anyFiltered = true;
                break;
            }
        }
        if (!anyFiltered) {
            return primaryGroup;
        }
        Map<AEKey, V> filtered = new LinkedHashMap<>();
        for (Map.Entry<AEKey, V> entry : primaryGroup.entrySet()) {
            if (!hasIdentityComponents(entry.getKey())) {
                filtered.put(entry.getKey(), entry.getValue());
            }
        }
        return filtered.isEmpty() ? null : filtered;
    }
}
