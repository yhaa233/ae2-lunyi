package com.dianzhong.lunyi.compat;

import com.dianzhong.lunyi.ae2lunyi;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;

/**
 * 查询必需前置 creat-id 的配方索引。轮椅在启动时检查依赖，
 * 索引尚未就绪或接口不兼容时，调用方仍可回退到原有逻辑。
 */
public final class CreatIdCompat {
    public static final String MOD_ID = "creat_id";
    public static final String MISSING_MESSAGE = "杂鱼，去下载前置creat-id";

    private static boolean checked;
    private static boolean available;
    private static Method producesMethod;
    private static Method producersMethod;
    private static Method isReadyMethod;
    private static Method inputsMethod;
    private static Method slotsMethod;
    private static Method outputsMethod;
    private static Method outputAmountsMethod;
    private static Method exportAllMethod;
    private static Method revisionMethod;

    private CreatIdCompat() {
    }

    private static void init() {
        if (checked) {
            return;
        }
        checked = true;
        try {
            Class<?> index = Class.forName("com.dianzhong.creatid.RecipeIndex");
            isReadyMethod = index.getMethod("isReady");
            producesMethod = index.getMethod("produces", String.class);
            producersMethod = index.getMethod("producersOf", String.class);
            inputsMethod = index.getMethod("inputsOf", String.class);
            slotsMethod = index.getMethod("slotsOf", String.class);
            outputsMethod = index.getMethod("outputsOf", String.class);
            outputAmountsMethod = index.getMethod("outputAmountsOf", String.class);
            try {
                exportAllMethod = index.getMethod("exportAll");
            } catch (NoSuchMethodException ignored) {
                exportAllMethod = null;
            }
            try {
                revisionMethod = index.getMethod("revision");
            } catch (NoSuchMethodException ignored) {
                revisionMethod = null;
            }
            available = true;
            ae2lunyi.LOGGER.info("creat-id detected: recipe index will be used for pattern validation");
        } catch (Throwable t) {
            ae2lunyi.LOGGER.warn("creat-id present but unusable, falling back", t);
        }
    }

    /** 索引是否可用且已经建立完成。 */
    public static boolean usable() {
        init();
        if (!available) {
            return false;
        }
        try {
            Object ready = isReadyMethod.invoke(null);
            return ready instanceof Boolean b && b;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 索引版本号（creat-id 重建或应用 JEI 补全后递增）；旧版 creat-id 返回 0。 */
    public static long revision() {
        if (!usable() || revisionMethod == null) {
            return 0L;
        }
        try {
            Object result = revisionMethod.invoke(null);
            return result instanceof Number n ? n.longValue() : 0L;
        } catch (Throwable t) {
            return 0L;
        }
    }

    /** 批量导出全部索引配方：[id, type, slots(分号分隔), outputs(逗号分隔), "1"|"0"(是否多方块)]。 */
    @SuppressWarnings("unchecked")
    public static List<String[]> exportAll() {
        if (!usable() || exportAllMethod == null) {
            return Collections.emptyList();
        }
        try {
            Object result = exportAllMethod.invoke(null);
            return result instanceof List<?> list ? (List<String[]>) list : Collections.emptyList();
        } catch (Throwable t) {
            return Collections.emptyList();
        }
    }

    /** Output entries WITH counts; empty when unavailable. */
    @SuppressWarnings("unchecked")
    public static java.util.List<String> outputAmountsOf(String recipeId) {
        if (!usable() || outputAmountsMethod == null) {
            return Collections.emptyList();
        }
        try {
            Object result = outputAmountsMethod.invoke(null, recipeId);
            return result instanceof java.util.List<?> list
                    ? (java.util.List<String>) list
                    : Collections.emptyList();
        } catch (Throwable t) {
            return Collections.emptyList();
        }
    }
    /** Output ids of one recipe; empty when unavailable. */
    @SuppressWarnings("unchecked")
    public static java.util.List<String> outputsOf(String recipeId) {
        if (!usable() || outputsMethod == null) {
            return Collections.emptyList();
        }
        try {
            Object result = outputsMethod.invoke(null, recipeId);
            return result instanceof java.util.List<?> list
                    ? (java.util.List<String>) list
                    : Collections.emptyList();
        } catch (Throwable t) {
            return Collections.emptyList();
        }
    }
    /** 某条配方的输入槽；索引不可用或没有该配方时返回空表。 */
    @SuppressWarnings("unchecked")
    public static java.util.List<String> slotsOf(String recipeId) {
        if (!usable() || slotsMethod == null) {
            return Collections.emptyList();
        }
        try {
            Object result = slotsMethod.invoke(null, recipeId);
            return result instanceof java.util.List<?> list
                    ? (java.util.List<String>) list
                    : Collections.emptyList();
        } catch (Throwable t) {
            return Collections.emptyList();
        }
    }
    /** 某条配方在索引里声明的输入 id；索引不可用时返回空表。 */
    @SuppressWarnings("unchecked")
    public static java.util.List<String> inputsOf(String recipeId) {
        if (!usable() || inputsMethod == null) {
            return Collections.emptyList();
        }
        try {
            Object result = inputsMethod.invoke(null, recipeId);
            return result instanceof java.util.List<?> list
                    ? (java.util.List<String>) list
                    : Collections.emptyList();
        } catch (Throwable t) {
            return Collections.emptyList();
        }
    }

    /** null 表示无法判断（索引不可用），true/false 表示有/没有真实配方。 */
    public static Boolean produces(String id) {
        if (!usable()) {
            return null;
        }
        try {
            Object result = producesMethod.invoke(null, id);
            return result instanceof Boolean b ? b : null;
        } catch (Throwable t) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public static List<String> producersOf(String id) {
        if (!usable()) {
            return Collections.emptyList();
        }
        try {
            Object result = producersMethod.invoke(null, id);
            return result instanceof List<?> list ? (List<String>) list : Collections.emptyList();
        } catch (Throwable t) {
            return Collections.emptyList();
        }
    }
}
