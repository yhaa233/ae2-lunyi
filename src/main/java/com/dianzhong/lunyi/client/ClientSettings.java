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
}
