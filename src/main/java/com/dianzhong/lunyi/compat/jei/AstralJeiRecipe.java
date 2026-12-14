package com.dianzhong.lunyi.compat.jei;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 星渊仪 JEI 配方数据模型（纯数据，不依赖 JEI 或客户端类，服务端与单元测试可直接引用）。
 * <p>
 * 来源于 {@code creat-id} 索引导出的 5 元数组：
 * {@code [id, type, slotsJoinedBySemicolon, outputsJoinedByComma, "1"|"0"(isMultiblock)]}。
 */
public record AstralJeiRecipe(
        String id,
        String type,
        List<SlotEntry> inputs,
        List<OutputEntry> outputs,
        boolean multiblock
) {
    /** 单个输入槽最大候选数（防止巨型标签拖慢 JEI 索引）。 */
    public static final int MAX_ALTERNATIVES_PER_SLOT = 64;

    public record SlotEntry(List<String> ids, long amount) {}

    public record OutputEntry(String id, long amount) {}

    public record SplitResult(List<AstralJeiRecipe> multiblock, List<AstralJeiRecipe> normal) {}

    /**
     * 解析 {@code creat-id} 导出的单条配方记录；无效或缺少输入/输出时返回 {@code null}。
     */
    public static AstralJeiRecipe parse(String[] raw) {
        if (raw == null || raw.length < 5) {
            return null;
        }
        String id = safeTrim(raw[0]);
        String type = safeTrim(raw[1]);
        String slotsRaw = raw[2] == null ? "" : raw[2];
        String outputsRaw = raw[3] == null ? "" : raw[3];
        boolean multiblock = "1".equals(safeTrim(raw[4]));

        if (id.isEmpty()) {
            return null;
        }

        List<SlotEntry> inputs = parseSlots(slotsRaw);
        List<OutputEntry> outputs = parseOutputs(outputsRaw);
        if (inputs.isEmpty() || outputs.isEmpty()) {
            return null;
        }
        return new AstralJeiRecipe(id, type.isEmpty() ? "unknown" : type, inputs, outputs, multiblock);
    }

    /**
     * 将全部原始导出记录按「多方块配方」与「普通配方」拆分为两个互不重叠的列表，并按 id 去重。
     */
    public static SplitResult split(List<String[]> rawList) {
        if (rawList == null || rawList.isEmpty()) {
            return new SplitResult(List.of(), List.of());
        }
        List<AstralJeiRecipe> multi = new ArrayList<>();
        List<AstralJeiRecipe> normal = new ArrayList<>();
        Set<String> seenIds = new HashSet<>(rawList.size());
        for (String[] raw : rawList) {
            AstralJeiRecipe recipe = parse(raw);
            if (recipe == null || !seenIds.add(recipe.id())) {
                continue;
            }
            if (recipe.multiblock()) {
                multi.add(recipe);
            } else {
                normal.add(recipe);
            }
        }
        return new SplitResult(List.copyOf(multi), List.copyOf(normal));
    }

    private static List<SlotEntry> parseSlots(String slotsRaw) {
        if (slotsRaw.isEmpty()) {
            return List.of();
        }
        // 合并完全相同的输入槽，既压缩 3x3 重复原料，也便于 AE2 处理样板直接编码
        Map<List<String>, Long> merged = new LinkedHashMap<>();
        for (String token : slotsRaw.split(";")) {
            String trimmed = token.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            long amount = 1L;
            String idsPart = trimmed;
            int hash = trimmed.lastIndexOf('#');
            if (hash > 0 && isAllDigits(trimmed, hash + 1)) {
                amount = parsePositiveLong(trimmed.substring(hash + 1), 1L);
                idsPart = trimmed.substring(0, hash);
            }
            Set<String> idSet = new LinkedHashSet<>();
            for (String alt : idsPart.split("\\|")) {
                String clean = alt.trim();
                if (clean.isEmpty() || "UNKNOWN".equalsIgnoreCase(clean)) {
                    continue;
                }
                idSet.add(clean);
                if (idSet.size() >= MAX_ALTERNATIVES_PER_SLOT) {
                    break;
                }
            }
            if (idSet.isEmpty()) {
                continue;
            }
            List<String> key = List.copyOf(idSet);
            long add = amount;
            merged.merge(key, add, AstralJeiRecipe::saturatingAdd);
        }
        if (merged.isEmpty()) {
            return List.of();
        }
        List<SlotEntry> result = new ArrayList<>(merged.size());
        for (var entry : merged.entrySet()) {
            result.add(new SlotEntry(entry.getKey(), entry.getValue()));
        }
        return List.copyOf(result);
    }

    private static List<OutputEntry> parseOutputs(String outputsRaw) {
        if (outputsRaw.isEmpty()) {
            return List.of();
        }
        Map<String, Long> merged = new LinkedHashMap<>();
        for (String token : outputsRaw.split(",")) {
            String trimmed = token.trim();
            if (trimmed.isEmpty() || "UNKNOWN".equalsIgnoreCase(trimmed)) {
                continue;
            }
            int sep = lastCountSeparator(trimmed);
            String outId;
            long amount;
            if (sep > 0) {
                outId = trimmed.substring(0, sep).trim();
                amount = parsePositiveLong(trimmed.substring(sep + 1), 1L);
            } else {
                outId = trimmed;
                amount = 1L;
            }
            if (outId.isEmpty() || "UNKNOWN".equalsIgnoreCase(outId)) {
                continue;
            }
            merged.merge(outId, amount, AstralJeiRecipe::saturatingAdd);
        }
        if (merged.isEmpty()) {
            return List.of();
        }
        List<OutputEntry> result = new ArrayList<>(merged.size());
        for (var entry : merged.entrySet()) {
            result.add(new OutputEntry(entry.getKey(), entry.getValue()));
        }
        return List.copyOf(result);
    }

    /**
     * 仅当最后一个 {@code 'x'} 后全为十进制数字时才视为数量分隔符，
     * 避免截断含 {@code 'x'} 的注册名（如 {@code appflux:fe}、{@code mekanism:uranium_hexafluoride}）。
     */
    static int lastCountSeparator(String entry) {
        int idx = entry.lastIndexOf('x');
        if (idx <= 0 || idx + 1 >= entry.length()) {
            return -1;
        }
        return isAllDigits(entry, idx + 1) ? idx : -1;
    }

    private static boolean isAllDigits(String s, int from) {
        if (from >= s.length()) {
            return false;
        }
        for (int i = from; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    private static long parsePositiveLong(String s, long fallback) {
        try {
            long value = Long.parseLong(s);
            return value > 0L ? value : fallback;
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static long saturatingAdd(long a, long b) {
        long r = a + b;
        if (((a ^ r) & (b ^ r)) < 0L) {
            return Long.MAX_VALUE;
        }
        return r;
    }

    private static String safeTrim(String s) {
        return s == null ? "" : s.trim();
    }
}
