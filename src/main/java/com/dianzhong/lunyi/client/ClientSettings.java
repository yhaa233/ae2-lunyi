package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.ae2lunyi;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;

import net.minecraft.client.Minecraft;

import org.lwjgl.glfw.GLFW;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 客户端设置（只影响本机表现，不写入服务端配置）。
 * <p>
 * 存放在 {@code config/ae2_lunyi-client.json}，由 {@link WheelchairConfigScreen} 读写。
 */
public final class ClientSettings {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path PATH = Path.of("config", "ae2_lunyi-client.json");

    /** 飞行速度（绝对值，0.05 ~ 1.50，默认 0.30）。 */
    public static double flightSpeed = 0.30D;
    /** 切换飞行的双击按键（GLFW 键码，默认空格）。 */
    public static int flightToggleKey = GLFW.GLFW_KEY_SPACE;
    /** 打开配置界面的组合键之一。 */
    public static int menuKeyL = GLFW.GLFW_KEY_L;
    /** 打开配置界面的组合键之二。 */
    public static int menuKeyC = GLFW.GLFW_KEY_C;
    /** 骑在轮椅上按物品栏键（默认 E）时是否打开轮椅终端；false 时打开原版物品栏。 */
    public static boolean inventoryKeyOpensTerminal = true;
    /** 创世模式「执行功能」按键（默认 X，按下执行破坏/时间/空间/创造权能）。 */
    public static int scepterExecuteKey = GLFW.GLFW_KEY_X;

    public static int scepterRotateKey = GLFW.GLFW_KEY_V;
    public static int scepterModeKey = GLFW.GLFW_KEY_LEFT_CONTROL;
    /** 连锁挖掘按键（按住触发，默认 ~ / Grave Accent）。 */
    public static int veinMineKey = GLFW.GLFW_KEY_GRAVE_ACCENT;
    /** 连锁挖掘单次最大方块数（1 ~ 2048，默认 64）。 */
    public static int veinMineSize = 64;

    // -----------------------------------------------------------------------
    // 轮椅规划器 UI 尺寸与偏好设置
    // -----------------------------------------------------------------------
    public static final String PLANNER_STYLE_WARM = "warm";
    public static final String PLANNER_STYLE_GLASS = "glass";
    public static final String PLANNER_STYLE_VANILLA = "vanilla";

    /** 是否启用轮椅规划器界面（兼容旧配置，非原版风格时为 true）。 */
    public static boolean useLunyiPlannerUi = true;
    /** 规划器界面风格：warm（暖白圆角）/ glass（液态玻璃·直角极简）/ vanilla（原版 AE2）。 */
    public static String plannerUiStyle = PLANNER_STYLE_WARM;
    /** 液态玻璃风格透明度：clear（通透）/ balanced（标准）/ frosted（磨砂）。 */
    public static String plannerGlassOpacity = "balanced";
    /** 是否在合成树底部显示状态图例栏（暖白默认开启，液态玻璃默认隐藏以保持极简）。 */
    public static boolean plannerShowTreeLegend = true;
    /** 规划器窗口偏好宽度（逻辑像素；0 表示按屏幕舒适尺寸自动适配）。 */
    public static int plannerWidth = 0;
    /** 规划器窗口偏好高度（逻辑像素；0 表示按屏幕舒适尺寸自动适配）。 */
    public static int plannerHeight = 0;
    /** 合成树是否使用紧凑节点模式。 */
    public static boolean plannerCompactTree = false;
    /** 是否为左右两侧 JEI 书签栏与物品列表自动留出安全边距。 */
    public static boolean plannerJeiMargins = true;
    /** 合成树布局模式：topdown（默认自顶向下树状） / radial（中心放射状） / auto（大树自动放射）。 */
    public static String plannerTreeLayout = "topdown";
    /** 合成树隐藏模式：non_missing_lines（默认隐藏缺材料连线以外的线） / all_craftable（隐藏全部可合成） / none（不隐藏）。 */
    public static String plannerTreeHideMode = "non_missing_lines";
    /** 规划页默认子视图：tree / matrix / diag。 */
    public static String plannerDefaultSubTab = "tree";
    /** 执行中枢偏好：auto / astral / wheelchair / vanilla。 */
    public static String plannerEnginePref = "auto";
    /** 缺料策略：report / craft_less。 */
    public static String plannerMissingStrategy = "report";
    /** 原料安全保留线：none / fixed / percent / global。 */
    public static String plannerReserveMode = "none";
    /** 是否自动展开自递归/多步增殖闭环。 */
    public static boolean plannerSolveCycles = true;
    /** 就绪时是否直接下单跳过确认页。 */
    public static boolean plannerAutoStart = false;
    /** 全局保留原料表（物品注册 ID -> 保留数量）。 */
    public static final java.util.Map<String, Long> plannerGlobalReserves = new java.util.LinkedHashMap<>();
    /** 最近下单记录（物品注册 ID -> 最近 6 条表达式）。 */
    public static final java.util.Map<String, java.util.List<String>> plannerRecentAmounts = new java.util.LinkedHashMap<>();

    public static final int DEFAULT_VEIN_MINE_SIZE = 64;
    public static final int MIN_VEIN_MINE_SIZE = 1;
    public static final int MAX_VEIN_MINE_SIZE = 2048;
    public static final double MIN_SPEED = 0.05D;
    public static final double MAX_SPEED = 1.50D;
    public static final double SPEED_STEP = 0.05D;

    private ClientSettings() {
    }

    /** 空绑定/无效键回落到默认值，避免把自己锁在界面外面。 */
    public static void sanitizeKeys() {
        if (flightToggleKey <= 0) {
            flightToggleKey = GLFW.GLFW_KEY_SPACE;
        }
        if (menuKeyL <= 0) {
            menuKeyL = GLFW.GLFW_KEY_L;
        }
        if (menuKeyC <= 0) {
            menuKeyC = GLFW.GLFW_KEY_C;
        }
        if (scepterRotateKey <= 0 || scepterRotateKey > GLFW.GLFW_KEY_LAST) scepterRotateKey = GLFW.GLFW_KEY_V;
        if (scepterModeKey <= 0 || scepterModeKey > GLFW.GLFW_KEY_LAST) scepterModeKey = GLFW.GLFW_KEY_LEFT_CONTROL;
        if (scepterExecuteKey <= 0) {
            scepterExecuteKey = GLFW.GLFW_KEY_X;
        }
        if (veinMineKey <= 0 || veinMineKey > GLFW.GLFW_KEY_LAST) {
            veinMineKey = GLFW.GLFW_KEY_GRAVE_ACCENT;
        }
        veinMineSize = clampVeinMineSize(veinMineSize);
    }

    /** 清空某一项绑定 → 恢复默认。slot: 1 飞行键, 2/3 配置组合键, 4 执行, 5 旋转, 6 模式, 7 连锁挖掘。 */
    public static void restoreDefault(int slot) {
        switch (slot) {
            case 1 -> flightToggleKey = GLFW.GLFW_KEY_SPACE;
            case 2, 3 -> {
                menuKeyL = GLFW.GLFW_KEY_L;
                menuKeyC = GLFW.GLFW_KEY_C;
            }
            case 4 -> scepterExecuteKey = GLFW.GLFW_KEY_X;
            case 5 -> scepterRotateKey = GLFW.GLFW_KEY_V;
            case 6 -> scepterModeKey = GLFW.GLFW_KEY_LEFT_CONTROL;
            case 7 -> veinMineKey = GLFW.GLFW_KEY_GRAVE_ACCENT;
            default -> {
            }
        }
        save();
    }

    public static void load() {
        try {
            if (!Files.exists(PATH)) {
                save();
                return;
            }
            String json = Files.readString(PATH);
            JsonObject object = GSON.fromJson(json, JsonObject.class);
            if (object == null) {
                return;
            }
            if (object.has("flightSpeed")) {
                flightSpeed = clamp(object.get("flightSpeed").getAsDouble());
            }
            if (object.has("flightToggleKey")) {
                flightToggleKey = object.get("flightToggleKey").getAsInt();
            }
            if (object.has("menuKeyL")) {
                menuKeyL = object.get("menuKeyL").getAsInt();
            }
            if (object.has("menuKeyC")) {
                menuKeyC = object.get("menuKeyC").getAsInt();
            }
            if (object.has("inventoryKeyOpensTerminal")) {
                inventoryKeyOpensTerminal = object.get("inventoryKeyOpensTerminal").getAsBoolean();
            }
            if (object.has("scepterExecuteKey")) {
                scepterExecuteKey = object.get("scepterExecuteKey").getAsInt();
            }
            if (object.has("scepterRotateKey")) scepterRotateKey = object.get("scepterRotateKey").getAsInt();
            if (object.has("scepterModeKey")) scepterModeKey = object.get("scepterModeKey").getAsInt();
            if (object.has("veinMineKey")) veinMineKey = object.get("veinMineKey").getAsInt();
            if (object.has("veinMineSize")) veinMineSize = clampVeinMineSize(object.get("veinMineSize").getAsInt());
            if (object.has("useLunyiPlannerUi")) useLunyiPlannerUi = object.get("useLunyiPlannerUi").getAsBoolean();
            if (object.has("plannerUiStyle")) {
                plannerUiStyle = sanitizePlannerUiStyle(object.get("plannerUiStyle").getAsString());
                useLunyiPlannerUi = !PLANNER_STYLE_VANILLA.equals(plannerUiStyle);
            } else {
                plannerUiStyle = useLunyiPlannerUi ? PLANNER_STYLE_WARM : PLANNER_STYLE_VANILLA;
            }
            if (object.has("plannerGlassOpacity")) {
                plannerGlassOpacity = sanitizeGlassOpacity(object.get("plannerGlassOpacity").getAsString());
            }
            if (object.has("plannerShowTreeLegend")) {
                plannerShowTreeLegend = object.get("plannerShowTreeLegend").getAsBoolean();
            }
            if (object.has("plannerWidth")) {
                int w = object.get("plannerWidth").getAsInt();
                plannerWidth = w <= 0 ? 0 : Math.max(320, Math.min(1600, w));
            }
            if (object.has("plannerHeight")) {
                int h = object.get("plannerHeight").getAsInt();
                plannerHeight = h <= 0 ? 0 : Math.max(220, Math.min(1200, h));
            }
            if (object.has("plannerCompactTree")) plannerCompactTree = object.get("plannerCompactTree").getAsBoolean();
            if (object.has("plannerJeiMargins")) plannerJeiMargins = object.get("plannerJeiMargins").getAsBoolean();
            if (object.has("plannerTreeLayout")) plannerTreeLayout = object.get("plannerTreeLayout").getAsString();
            if (object.has("plannerTreeHideMode")) plannerTreeHideMode = object.get("plannerTreeHideMode").getAsString();
            if (object.has("plannerDefaultSubTab")) plannerDefaultSubTab = object.get("plannerDefaultSubTab").getAsString();
            if (object.has("plannerEnginePref")) plannerEnginePref = object.get("plannerEnginePref").getAsString();
            if (object.has("plannerMissingStrategy")) plannerMissingStrategy = object.get("plannerMissingStrategy").getAsString();
            if (object.has("plannerReserveMode")) plannerReserveMode = object.get("plannerReserveMode").getAsString();
            if (object.has("plannerSolveCycles")) plannerSolveCycles = object.get("plannerSolveCycles").getAsBoolean();
            if (object.has("plannerAutoStart")) plannerAutoStart = object.get("plannerAutoStart").getAsBoolean();
            if (object.has("plannerGlobalReserves") && object.get("plannerGlobalReserves").isJsonObject()) {
                plannerGlobalReserves.clear();
                for (var entry : object.getAsJsonObject("plannerGlobalReserves").entrySet()) {
                    try {
                        long v = entry.getValue().getAsLong();
                        if (v > 0L) plannerGlobalReserves.put(entry.getKey(), v);
                    } catch (Exception ignored) {}
                }
            }
            if (object.has("plannerRecentAmounts") && object.get("plannerRecentAmounts").isJsonObject()) {
                plannerRecentAmounts.clear();
                for (var entry : object.getAsJsonObject("plannerRecentAmounts").entrySet()) {
                    if (!entry.getValue().isJsonArray()) continue;
                    var list = new java.util.ArrayList<String>();
                    for (var el : entry.getValue().getAsJsonArray()) {
                        String s = el.getAsString();
                        if (s != null && !s.isBlank() && list.size() < 6) list.add(s);
                    }
                    if (!list.isEmpty()) plannerRecentAmounts.put(entry.getKey(), list);
                }
            }
            sanitizeKeys();
            applyToEntity();
        } catch (Throwable t) {
            ae2lunyi.LOGGER.warn("Failed to load client settings", t);
        }
    }

    public static void save() {
        try {
            sanitizeKeys();
            JsonObject object = new JsonObject();
            object.addProperty("flightSpeed", flightSpeed);
            object.addProperty("flightToggleKey", flightToggleKey);
            object.addProperty("menuKeyL", menuKeyL);
            object.addProperty("menuKeyC", menuKeyC);
            object.addProperty("inventoryKeyOpensTerminal", inventoryKeyOpensTerminal);
            object.addProperty("scepterExecuteKey", scepterExecuteKey);
            object.addProperty("scepterRotateKey", scepterRotateKey);
            object.addProperty("scepterModeKey", scepterModeKey);
            object.addProperty("veinMineKey", veinMineKey);
            object.addProperty("veinMineSize", clampVeinMineSize(veinMineSize));
            object.addProperty("useLunyiPlannerUi", isLunyiPlannerEnabled());
            object.addProperty("plannerUiStyle", sanitizePlannerUiStyle(plannerUiStyle));
            object.addProperty("plannerGlassOpacity", sanitizeGlassOpacity(plannerGlassOpacity));
            object.addProperty("plannerShowTreeLegend", plannerShowTreeLegend);
            object.addProperty("plannerWidth", plannerWidth);
            object.addProperty("plannerHeight", plannerHeight);
            object.addProperty("plannerCompactTree", plannerCompactTree);
            object.addProperty("plannerJeiMargins", plannerJeiMargins);
            object.addProperty("plannerTreeLayout", plannerTreeLayout == null ? "topdown" : plannerTreeLayout);
            object.addProperty("plannerTreeHideMode", plannerTreeHideMode == null ? "non_missing_lines" : plannerTreeHideMode);
            object.addProperty("plannerDefaultSubTab", plannerDefaultSubTab == null ? "tree" : plannerDefaultSubTab);
            object.addProperty("plannerEnginePref", plannerEnginePref == null ? "auto" : plannerEnginePref);
            object.addProperty("plannerMissingStrategy", plannerMissingStrategy == null ? "report" : plannerMissingStrategy);
            object.addProperty("plannerReserveMode", plannerReserveMode == null ? "none" : plannerReserveMode);
            object.addProperty("plannerSolveCycles", plannerSolveCycles);
            object.addProperty("plannerAutoStart", plannerAutoStart);
            JsonObject resObj = new JsonObject();
            plannerGlobalReserves.forEach(resObj::addProperty);
            object.add("plannerGlobalReserves", resObj);
            JsonObject recObj = new JsonObject();
            plannerRecentAmounts.forEach((k, list) -> {
                var arr = new com.google.gson.JsonArray();
                for (String s : list) arr.add(s);
                recObj.add(k, arr);
            });
            object.add("plannerRecentAmounts", recObj);
            Files.createDirectories(PATH.getParent());
            Files.writeString(PATH, GSON.toJson(object));
            applyToEntity();
        } catch (Throwable t) {
            ae2lunyi.LOGGER.warn("Failed to save client settings", t);
        }
    }

    /** 把速度同步给实体（客户端侧只影响本机飞行手感）。 */
    private static void applyToEntity() {
        com.dianzhong.lunyi.entity.WheelchairEntity.clientFlightSpeed = (float) flightSpeed;
    }

    public static double clamp(double value) {
        double clamped = Math.max(MIN_SPEED, Math.min(MAX_SPEED, value));
        // 对齐到步进，避免出现 0.30000000000000004 这类数值
        return Math.round(clamped / SPEED_STEP) * SPEED_STEP;
    }

    public static int clampVeinMineSize(int value) {
        return Math.max(MIN_VEIN_MINE_SIZE, Math.min(MAX_VEIN_MINE_SIZE, value));
    }

    public static boolean isVeinMineKeyDown(long window) {
        return veinMineKey > 0
                && veinMineKey <= GLFW.GLFW_KEY_LAST
                && GLFW.glfwGetKey(window, veinMineKey) == GLFW.GLFW_PRESS;
    }

    static boolean isModeKey(int key) {
        return key == scepterModeKey || (scepterModeKey == GLFW.GLFW_KEY_LEFT_CONTROL && key == GLFW.GLFW_KEY_RIGHT_CONTROL);
    }

    /** 按键显示名，例如 "Space" / "L" / "~"。 */
    public static String keyName(int keyCode) {
        if (keyCode == GLFW.GLFW_KEY_GRAVE_ACCENT) {
            return "~";
        }
        try {
            return com.mojang.blaze3d.platform.InputConstants.Type.KEYSYM
                    .getOrCreate(keyCode).getDisplayName().getString();
        } catch (Throwable t) {
            return "键 " + keyCode;
        }
    }

    /** 是否处于“可以接收按键”的状态（没有开界面、没有聊天）。 */
    public static boolean canHandleKeys() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.screen == null && minecraft.player != null;
    }

    public static void recordRecentAmount(String itemId, String expr) {
        if (itemId == null || itemId.isBlank() || expr == null || expr.isBlank()) return;
        String clean = expr.trim();
        var list = new java.util.ArrayList<>(plannerRecentAmounts.getOrDefault(itemId, java.util.List.of()));
        list.remove(clean);
        list.add(0, clean);
        while (list.size() > 6) list.remove(list.size() - 1);
        plannerRecentAmounts.put(itemId, list);
        if (plannerRecentAmounts.size() > 128) {
            var it = plannerRecentAmounts.keySet().iterator();
            if (it.hasNext()) {
                it.next();
                it.remove();
            }
        }
        save();
    }

    public static void toggleGlobalReserve(String itemId, long defaultAmount) {
        if (itemId == null || itemId.isBlank()) return;
        if (plannerGlobalReserves.containsKey(itemId)) {
            plannerGlobalReserves.remove(itemId);
        } else {
            plannerGlobalReserves.put(itemId, Math.max(1L, defaultAmount));
        }
        save();
    }

    public static String sanitizePlannerUiStyle(String style) {
        if (PLANNER_STYLE_GLASS.equals(style)) return PLANNER_STYLE_GLASS;
        if (PLANNER_STYLE_VANILLA.equals(style)) return PLANNER_STYLE_VANILLA;
        return PLANNER_STYLE_WARM;
    }

    public static String sanitizeGlassOpacity(String opacity) {
        if ("clear".equals(opacity) || "frosted".equals(opacity)) return opacity;
        return "balanced";
    }

    public static boolean isLunyiPlannerEnabled() {
        if (!useLunyiPlannerUi) return false;
        return !PLANNER_STYLE_VANILLA.equals(sanitizePlannerUiStyle(plannerUiStyle));
    }

    public static boolean isLiquidGlassStyle() {
        return isLunyiPlannerEnabled() && PLANNER_STYLE_GLASS.equals(sanitizePlannerUiStyle(plannerUiStyle));
    }

    public static void setPlannerUiStyle(String style) {
        plannerUiStyle = sanitizePlannerUiStyle(style);
        useLunyiPlannerUi = !PLANNER_STYLE_VANILLA.equals(plannerUiStyle);
        save();
    }

    public static void cyclePlannerUiStyle() {
        String cur = isLunyiPlannerEnabled() ? sanitizePlannerUiStyle(plannerUiStyle) : PLANNER_STYLE_VANILLA;
        String next = switch (cur) {
            case PLANNER_STYLE_WARM -> PLANNER_STYLE_GLASS;
            case PLANNER_STYLE_GLASS -> PLANNER_STYLE_VANILLA;
            default -> PLANNER_STYLE_WARM;
        };
        setPlannerUiStyle(next);
    }

    public static String plannerUiStyleLabel() {
        String cur = isLunyiPlannerEnabled() ? sanitizePlannerUiStyle(plannerUiStyle) : PLANNER_STYLE_VANILLA;
        return switch (cur) {
            case PLANNER_STYLE_GLASS -> "液态玻璃 · 直角";
            case PLANNER_STYLE_VANILLA -> "原版 AE2 界面";
            default -> "暖白圆角界面";
        };
    }

    public static void resetPlannerDefaults() {
        plannerUiStyle = PLANNER_STYLE_WARM;
        useLunyiPlannerUi = true;
        plannerGlassOpacity = "balanced";
        plannerShowTreeLegend = true;
        plannerWidth = 0;
        plannerHeight = 0;
        plannerCompactTree = false;
        plannerJeiMargins = true;
        plannerTreeLayout = "topdown";
        plannerTreeHideMode = "non_missing_lines";
        plannerDefaultSubTab = "tree";
        plannerEnginePref = "auto";
        plannerMissingStrategy = "report";
        plannerReserveMode = "none";
        plannerSolveCycles = true;
        plannerAutoStart = false;
        save();
    }
}
