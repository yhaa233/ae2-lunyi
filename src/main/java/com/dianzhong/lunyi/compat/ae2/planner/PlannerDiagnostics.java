package com.dianzhong.lunyi.compat.ae2.planner;

import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * 将底层规划器与配方校验器的内部英文原因统一转换为普通玩家易懂的中文提示。
 */
public final class PlannerDiagnostics {
    private PlannerDiagnostics() {}

    public static String validationBadge(@Nullable String code) {
        if (code == null || code.isBlank() || "OK".equalsIgnoreCase(code)) {
            return "配方正常";
        }
        return switch (code.toUpperCase(Locale.ROOT)) {
            case "STALE" -> "样板已过期";
            case "FORGED" -> "无效样板";
            case "UNKNOWN" -> "待核验样板";
            case "CYCLE_ERR" -> "死循环样板";
            case "OVERFLOW" -> "数量超限";
            default -> "样板异常";
        };
    }

    public static String classifyReason(@Nullable String rawReason) {
        if (rawReason == null || rawReason.isBlank()) {
            return "OK";
        }
        String lower = rawReason.toLowerCase(Locale.ROOT);
        if (lower.contains("stale")) return "STALE";
        if (lower.contains("not a real recipe") || lower.contains("forged")) return "FORGED";
        if (lower.contains("could not be verified") || lower.contains("unknown")) return "UNKNOWN";
        if (lower.contains("cyclic")) return "CYCLE_ERR";
        if (lower.contains("overflow")) return "OVERFLOW";
        return "ERROR";
    }

    public static String humanizeReason(@Nullable String rawReason) {
        if (rawReason == null || rawReason.isBlank()) {
            return "";
        }
        String lower = rawReason.toLowerCase(Locale.ROOT);
        if (lower.contains("stale")) {
            return "这张样板记录的配方已经变动，请把样板重新编码后再下单。";
        }
        if (lower.contains("not a real recipe") || lower.contains("forged")) {
            return "找不到与这张样板对应的真实配方；如果这是特殊机器处理，请改用普通 AE2 合成核心执行。";
        }
        if (lower.contains("could not be verified") || lower.contains("unknown")) {
            return "该样板的配方暂时无法核验，建议重新编码或改用普通 AE2 核心。";
        }
        if (lower.contains("unresolved input")) {
            return "样板里有无法识别的原料或数量超出范围，请检查样板编码。";
        }
        if (lower.contains("cyclic")) {
            return "配方之间存在无法净增产的死循环，无法自动推导合成步骤。";
        }
        if (lower.contains("exceeded") && lower.contains("nodes")) {
            return "合成树节点过多，超出单次规划限制。";
        }
        if (lower.contains("overflow")) {
            return "本次下单数量过大导致计算溢出，请调小数量后再试。";
        }
        return rawReason;
    }

    public static String friendlyPatternType(@Nullable String simpleClassName) {
        if (simpleClassName == null || simpleClassName.isBlank()) {
            return "普通样板";
        }
        String lower = simpleClassName.toLowerCase(Locale.ROOT);
        if ("stock".equals(lower)) return "直接从库存提取";
        if (lower.contains("crafting")) return "工作台合成样板";
        if (lower.contains("processing")) return "机器处理样板";
        if (lower.contains("stonecutting")) return "切石机样板";
        if (lower.contains("smithing")) return "锻造台样板";
        return "编码样板";
    }
}
