package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.Config;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.common.ModConfigSpec;

import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 轮椅配置界面（Tweakeroo 风格的列表）。
 * <p>
 * 打开方式：同时按住 {@link ClientSettings#menuKeyL} 与 {@link ClientSettings#menuKeyC}。
 * 前七项是本机设置，后面各项对应服务端的公共配置，只在单人游戏里允许修改。
 */
public final class WheelchairConfigScreen extends Screen {
    private static final int CLIENT_ROW_COUNT = 11;
    private static final int VEIN_MINE_SIZE_ROW_INDEX = 8;
    private static final int CPU_THREADS_ROW_INDEX = CLIENT_ROW_COUNT;
    private static final int[] VEIN_MINE_SIZE_PRESETS = {
            1, 8, 16, 32, 48, 64, 96, 128, 192, 256, 512, 1024, 2048
    };
    private static final long[] CPU_THREAD_PRESETS = {
            16L, 64L, 256L, 1024L, 4096L, 65536L,
            1_000_000L, 1_000_000_000L, 1_000_000_000_000L, 1_000_000_000_000_000L,
            Long.MAX_VALUE
    };
    private static final int ROW_HEIGHT = 22;
    private static final int PANEL_WIDTH = 360;
    private static final int LABEL_COLOR = 0xFFE8E8E8;
    private static final int VALUE_COLOR = 0xFF9CDCFE;
    private static final int DISABLED_COLOR = 0xFF808080;
    private static final int HOVER_COLOR = 0x40FFFFFF;

    /** 正在等待玩家按键的项，-1 表示没有。 */
    private int capturing = -1;
    private int hoveredRow = -1;

    private final List<Row> rows = new ArrayList<>();
    private final Screen parent;
    private int panelLeft;
    private int panelTop;
    private int firstRow;
    private int visibleRows;

    public WheelchairConfigScreen() {
        this(null);
    }

    public WheelchairConfigScreen(Screen parent) {
        super(Component.literal("轮椅设置"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        rows.clear();
        panelLeft = (this.width - PANEL_WIDTH) / 2;

        rows.add(new Row(() -> Component.literal("飞行速度"), this::speedText, () -> { }, true));
        rows.add(new Row(() -> Component.literal("飞行开关按键（双击）"),
                () -> Component.literal(captureOrValue(1, ClientSettings.flightToggleKey)),
                () -> startCapture(1), true));
        rows.add(new Row(() -> Component.literal("配置界面快捷键"),
                this::menuComboText,
                () -> startCapture(2), true));
        rows.add(new Row(() -> Component.literal("骑乘按 E 打开"),
                () -> Component.literal(ClientSettings.inventoryKeyOpensTerminal ? "轮椅终端" : "原版物品栏"),
                this::toggleInventoryKeyBehavior, true));
        rows.add(new Row(() -> Component.literal("执行功能"),
                () -> Component.literal(captureOrValue(4, ClientSettings.scepterExecuteKey)),
                () -> startCapture(4), true));

        rows.add(new Row(() -> Component.literal("旋转投影（按住连续旋转）"),
                () -> Component.literal(captureOrValue(5, ClientSettings.scepterRotateKey)),
                () -> startCapture(5), true));
        rows.add(new Row(() -> Component.literal("权柄模式切换（按住）"),
                () -> Component.literal(captureOrValue(6, ClientSettings.scepterModeKey)),
                () -> startCapture(6), true));
        rows.add(new Row(() -> Component.literal("连锁挖掘按键（按住）"),
                () -> Component.literal(captureOrValue(7, ClientSettings.veinMineKey)),
                () -> startCapture(7), true));
        rows.add(new Row(() -> Component.literal("连锁挖掘大小"),
                this::veinMineSizeText, () -> { }, true));
        rows.add(new Row(() -> Component.literal("轮椅规划器界面"),
                () -> Component.literal(ClientSettings.useLunyiPlannerUi ? "暖白双页界面" : "原版 AE2 界面"),
                this::togglePlannerUi, true));

        rows.add(new Row(() -> Component.literal("普通任务并发上限"),
                this::cpuThreadsText, () -> { }, true));
        addToggle("自动接管合成", Config.AUTO_INTERCEPT_CRAFTING);
        addToggle("启用样板校验", Config.STRICT_PATTERN_VALIDATION);
        addToggle("乘坐清除负面效果", Config.RIDER_IMMUNE_HARMFUL);
        addToggle("样板仓收录全部样板", Config.PATTERN_STORE_ALL_PATTERNS);
        addToggle("无备用 CPU 时提示", Config.NOTIFY_NO_FALLBACK_CPU);
        addToggle("输出校验日志", Config.LOG_VALIDATION);
        addToggle("曜日抢夺 255", Config.YAORI_LOOTING_ENABLED);
        visibleRows = Math.clamp((height - 60) / ROW_HEIGHT, 1, rows.size());
        firstRow = Math.min(firstRow, rows.size() - visibleRows);
        panelTop = Math.max(30, (this.height - (visibleRows * ROW_HEIGHT + 60)) / 2);
    }

    private void toggleInventoryKeyBehavior() {
        ClientSettings.inventoryKeyOpensTerminal = !ClientSettings.inventoryKeyOpensTerminal;
        ClientSettings.save();
    }

    private void togglePlannerUi() {
        ClientSettings.useLunyiPlannerUi = !ClientSettings.useLunyiPlannerUi;
        ClientSettings.save();
    }

    private void addToggle(String label, ModConfigSpec.BooleanValue option) {
        rows.add(new Row(() -> Component.literal(label),
                () -> Component.literal(option.get() ? "开" : "关"),
                () -> toggle(option), true));
    }

    private Component speedText() {
        return Component.literal(String.format("%.2f", ClientSettings.flightSpeed));
    }

    private Component veinMineSizeText() {
        return Component.literal(String.valueOf(ClientSettings.veinMineSize));
    }

    static int stepVeinMineSize(int current, boolean decrease, boolean fineStep) {
        int clamped = ClientSettings.clampVeinMineSize(current);
        if (fineStep) {
            return ClientSettings.clampVeinMineSize(clamped + (decrease ? -1 : 1));
        }
        if (decrease) {
            for (int i = VEIN_MINE_SIZE_PRESETS.length - 1; i >= 0; i--) {
                if (VEIN_MINE_SIZE_PRESETS[i] < clamped) {
                    return VEIN_MINE_SIZE_PRESETS[i];
                }
            }
            return ClientSettings.MIN_VEIN_MINE_SIZE;
        }
        for (int preset : VEIN_MINE_SIZE_PRESETS) {
            if (preset > clamped) {
                return preset;
            }
        }
        return ClientSettings.MAX_VEIN_MINE_SIZE;
    }

    private void clickVeinMineSize(boolean leftHalf) {
        int next = stepVeinMineSize(ClientSettings.veinMineSize, leftHalf, Screen.hasShiftDown());
        if (next != ClientSettings.veinMineSize) {
            ClientSettings.veinMineSize = next;
            ClientSettings.save();
        }
    }

    private Component cpuThreadsText() {
        return Component.literal(formatCpuThreads(Config.getWheelchairCpuThreads()));
    }

    private static String formatCpuThreads(long value) {
        if (value == Long.MAX_VALUE) {
            return "无限";
        }
        if (value >= 1_000_000_000_000_000_000L) {
            return String.format("%.2fE", value / 1e18D);
        }
        if (value >= 1_000_000_000_000_000L) {
            return formatCompact(value, 1_000_000_000_000_000L, "P");
        }
        if (value >= 1_000_000_000_000L) {
            return formatCompact(value, 1_000_000_000_000L, "T");
        }
        if (value >= 1_000_000_000L) {
            return formatCompact(value, 1_000_000_000L, "G");
        }
        if (value >= 1_000_000L) {
            return formatCompact(value, 1_000_000L, "M");
        }
        return String.valueOf(value);
    }

    private static String formatCompact(long value, long unit, String suffix) {
        if (value % unit == 0L) {
            return (value / unit) + suffix;
        }
        return String.format("%.2f%s", (double) value / unit, suffix);
    }

    private void clickCpuThreads(boolean leftHalf) {
        if (!canEditServerConfig()) {
            return;
        }
        long current = Config.getWheelchairCpuThreads();
        long next = current;
        if (leftHalf) {
            for (int i = CPU_THREAD_PRESETS.length - 1; i >= 0; i--) {
                if (CPU_THREAD_PRESETS[i] < current) {
                    next = CPU_THREAD_PRESETS[i];
                    break;
                }
            }
        } else {
            for (long preset : CPU_THREAD_PRESETS) {
                if (preset > current) {
                    next = preset;
                    break;
                }
            }
        }
        if (next != current) {
            Config.WHEELCHAIR_CPU_THREADS.set(next);
            Config.save();
        }
    }

    private Component menuComboText() {
        if (capturing == 2) {
            return Component.literal("[按下第 1 键…] + " + ClientSettings.keyName(ClientSettings.menuKeyC));
        }
        if (capturing == 3) {
            return Component.literal(ClientSettings.keyName(ClientSettings.menuKeyL) + " + [按下第 2 键…]");
        }
        return Component.literal(ClientSettings.keyName(ClientSettings.menuKeyL)
                + " + " + ClientSettings.keyName(ClientSettings.menuKeyC));
    }

    private String captureOrValue(int id, int keyCode) {
        if (capturing == id) {
            return "按下按键…";
        }
        return ClientSettings.keyName(keyCode);
    }

    private void startCapture(int id) {
        capturing = id;
    }

    private void clickSpeed(boolean leftHalf) {
        double next = ClientSettings.flightSpeed + (leftHalf ? -ClientSettings.SPEED_STEP
                : ClientSettings.SPEED_STEP);
        ClientSettings.flightSpeed = ClientSettings.clamp(next);
        ClientSettings.save();
    }

    private void toggle(ModConfigSpec.BooleanValue option) {
        if (!canEditServerConfig()) {
            return;
        }
        option.set(!option.get());
        Config.save();
    }

    private boolean canEditServerConfig() {
        var minecraft = net.minecraft.client.Minecraft.getInstance();
        return minecraft.hasSingleplayerServer() && minecraft.getSingleplayerServer() != null;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics, mouseX, mouseY, partialTick);

        int right = panelLeft + PANEL_WIDTH;
        graphics.fill(panelLeft - 6, panelTop - 26, right + 6, panelTop + visibleRows * ROW_HEIGHT + 10,
                0xC0101014);
        graphics.drawCenteredString(this.font, this.title, this.width / 2, panelTop - 20, 0xFFFFFFFF);

        hoveredRow = -1;
        for (int i = firstRow; i < firstRow + visibleRows; i++) {
            Row row = rows.get(i);
            int y = panelTop + (i - firstRow) * ROW_HEIGHT;
            boolean hover = mouseX >= panelLeft && mouseX <= right && mouseY >= y && mouseY < y + ROW_HEIGHT;
            if (hover) {
                hoveredRow = i;
                graphics.fill(panelLeft, y, right, y + ROW_HEIGHT, HOVER_COLOR);
            }
            boolean editable = row.editable().get() && (i < CLIENT_ROW_COUNT || canEditServerConfig());
            graphics.drawString(this.font, row.label().get(), panelLeft + 6, y + 7,
                    editable ? LABEL_COLOR : DISABLED_COLOR, false);

            Component value = row.value().get();
            int color = editable ? VALUE_COLOR : DISABLED_COLOR;
            if (i == 0 || i == VEIN_MINE_SIZE_ROW_INDEX || i == CPU_THREADS_ROW_INDEX) {
                // 步进行：把 "<  数值  >" 作为一个整体居中放在右半区
                drawSpeedGroup(graphics, y, value, color, editable ? LABEL_COLOR : DISABLED_COLOR);
            } else {
                int valueWidth = this.font.width(value);
                graphics.drawString(this.font, value, right - valueWidth - 8, y + 7, color, false);
            }
        }

        String hint = capturing >= 0 ? "按 ESC / Delete 清空并恢复默认" : "点击行修改；ESC 关闭";
        if (visibleRows < rows.size()) hint += "  ·  滚轮翻页 " + (firstRow + 1) + "–" + (firstRow + visibleRows) + "/" + rows.size();
        graphics.drawCenteredString(this.font, Component.literal(hint),
                this.width / 2, panelTop + visibleRows * ROW_HEIGHT + 16, 0xFFAAAAAA);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (dy == 0 || capturing >= 0) return false;
        firstRow = Math.clamp(firstRow - (int) Math.signum(dy), 0, rows.size() - visibleRows);
        return true;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        int index = rowAt(mouseX, mouseY);
        if (index < 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        if (index == 0) {
            clickSpeed(mouseX < speedGroupCenterX());
            return true;
        }
        if (index == VEIN_MINE_SIZE_ROW_INDEX) {
            clickVeinMineSize(mouseX < speedGroupCenterX());
            return true;
        }
        if (index == CPU_THREADS_ROW_INDEX) {
            clickCpuThreads(mouseX < speedGroupCenterX());
            return true;
        }
        rows.get(index).action().run();
        return true;
    }


    /** 速度控件组的水平中心（面板宽度的 72% 处）。 */
    private int speedGroupCenterX() {
        return panelLeft + PANEL_WIDTH * 72 / 100;
    }

    /** 绘制 "< 数值 >"，整体居中于 speedGroupCenterX。 */
    private void drawSpeedGroup(GuiGraphics graphics, int y, Component value, int color, int arrowColor) {
        String leftArrow = "<";
        String rightArrow = ">";
        int spacing = 12;
        int leftWidth = this.font.width(leftArrow);
        int valueWidth = this.font.width(value);
        int rightWidth = this.font.width(rightArrow);
        int total = leftWidth + spacing + valueWidth + spacing + rightWidth;
        int startX = speedGroupCenterX() - total / 2;
        graphics.drawString(this.font, leftArrow, startX, y + 7, arrowColor, false);
        graphics.drawString(this.font, value, startX + leftWidth + spacing, y + 7, color, false);
        graphics.drawString(this.font, rightArrow,
                startX + leftWidth + spacing + valueWidth + spacing, y + 7, arrowColor, false);
    }

    private int rowAt(double mouseX, double mouseY) {
        if (mouseX < panelLeft || mouseX > panelLeft + PANEL_WIDTH) {
            return -1;
        }
        for (int i = firstRow; i < firstRow + visibleRows; i++) {
            int y = panelTop + (i - firstRow) * ROW_HEIGHT;
            if (mouseY >= y && mouseY < y + ROW_HEIGHT) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (capturing >= 0) {
            // ESC / Delete / Backspace：清空该绑定并恢复默认，避免把界面锁死
            if (keyCode == GLFW.GLFW_KEY_ESCAPE
                    || keyCode == GLFW.GLFW_KEY_DELETE
                    || keyCode == GLFW.GLFW_KEY_BACKSPACE) {
                ClientSettings.restoreDefault(capturing);
                capturing = -1;
                return true;
            }
            switch (capturing) {
                case 1 -> {
                    ClientSettings.flightToggleKey = keyCode;
                    capturing = -1;
                }
                case 2 -> {
                    ClientSettings.menuKeyL = keyCode;
                    // 组合键连续录入第 2 键
                    capturing = 3;
                }
                case 3 -> {
                    ClientSettings.menuKeyC = keyCode;
                    capturing = -1;
                }
                case 4 -> {
                    ClientSettings.scepterExecuteKey = keyCode;
                    capturing = -1;
                }
                case 5 -> {
                    ClientSettings.scepterRotateKey = keyCode;
                    capturing = -1;
                }
                case 6 -> {
                    ClientSettings.scepterModeKey = keyCode;
                    capturing = -1;
                }
                case 7 -> {
                    ClientSettings.veinMineKey = keyCode;
                    capturing = -1;
                }
                default -> capturing = -1;
            }
            ClientSettings.save();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            this.onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void onClose() {
        ClientSettings.save();
        if (this.parent != null && this.minecraft != null) {
            this.minecraft.setScreen(this.parent);
        } else {
            super.onClose();
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private record Row(Supplier<Component> label, Supplier<Component> value,
                       Runnable action, Supplier<Boolean> editable) {
        Row(Supplier<Component> label, Supplier<Component> value, Runnable action, boolean editable) {
            this(label, value, action, () -> editable);
        }
    }
}
