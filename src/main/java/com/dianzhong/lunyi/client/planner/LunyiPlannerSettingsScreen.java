package com.dianzhong.lunyi.client.planner;

import com.dianzhong.lunyi.client.ClientSettings;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * 轮椅规划器专属设置页面：
 * <ul>
 *   <li>支持实时切换 UI 风格（暖白圆角 / 液态玻璃·直角 / 原版 AE2），切换后立即预览；</li>
 *   <li>集中管理规划与执行策略（执行核心、缺料处理、原料保留、直下开关、循环求解）与画布偏好；</li>
 *   <li>同时适配暖白圆角与液态玻璃直角两套视觉主题。</li>
 * </ul>
 */
public final class LunyiPlannerSettingsScreen extends Screen {
    private static final int HEADER_H = 30;
    private static final int FOOTER_H = 32;

    private final @Nullable Screen parent;
    private final @Nullable Runnable onReturn;

    private int scrollY = 0;
    private int contentHeight = 0;
    private int panelX;
    private int panelY;
    private int panelW;
    private int panelH;

    private static final int WIDTH_STEP = 24;
    private static final int HEIGHT_STEP = 20;
    private static final int MIN_WIN_W = 320;
    private static final int MAX_WIN_W = 1600;
    private static final int MIN_WIN_H = 220;
    private static final int MAX_WIN_H = 1200;

    private String toastText = "";
    private long toastExpireMs = 0L;

    private record ClickArea(int x, int y, int w, int h, Runnable action, @Nullable String tooltip) {}
    private final List<ClickArea> headerAreas = new ArrayList<>();
    private final List<ClickArea> bodyAreas = new ArrayList<>();
    private final List<ClickArea> footerAreas = new ArrayList<>();

    public LunyiPlannerSettingsScreen(@Nullable Screen parent, @Nullable Runnable onReturn) {
        super(Component.literal("轮椅规划器 · 设置"));
        this.parent = parent;
        this.onReturn = onReturn;
    }

    @Override
    protected void init() {
        int maxW = Math.max(300, this.width - 28);
        int maxH = Math.max(210, this.height - 20);
        this.panelW = Math.min(440, maxW);
        this.panelH = Math.min(340, maxH);
        this.panelX = (this.width - this.panelW) / 2;
        this.panelY = (this.height - this.panelH) / 2;
    }

    private void showToast(String msg) {
        this.toastText = msg == null ? "" : msg;
        this.toastExpireMs = Util.getMillis() + 2600L;
    }

    private void returnToParent() {
        ClientSettings.save();
        if (onReturn != null) {
            onReturn.run();
        }
        if (minecraft != null) {
            minecraft.setScreen(parent);
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        LunyiPlannerPalette.resetRenderState();
        g.fill(0, 0, this.width, this.height, LunyiPlannerPalette.backdropDim());

        headerAreas.clear();
        bodyAreas.clear();
        footerAreas.clear();

        int x = panelX;
        int y = panelY;
        int w = panelW;
        int h = panelH;
        boolean glass = LunyiPlannerPalette.isGlass();

        LunyiPlannerPalette.drawWindowShell(g, x, y, w, h, false);
        renderHeader(g, x, y, w, mouseX, mouseY);

        int bodyY = y + HEADER_H;
        int bodyH = Math.max(60, h - HEADER_H - FOOTER_H);
        renderBody(g, x, bodyY, w, bodyH, mouseX, mouseY, glass);

        renderFooter(g, x, y + h - FOOTER_H, w, mouseX, mouseY, glass);

        if (!toastText.isEmpty() && Util.getMillis() < toastExpireMs) {
            g.pose().pushPose();
            g.pose().translate(0.0F, 0.0F, 360.0F);
            int tw = Math.min(w - 24, font.width(toastText) + 18);
            int tx = x + (w - tw) / 2;
            int ty = y + h - FOOTER_H - 22;
            LunyiPlannerPalette.drawRoundedCard(g, tx, ty, tw, 17, 6,
                    glass ? 0xDD0B243B : 0xFF1F2937,
                    glass ? 0xCC38BDF8 : 0xFFE88422);
            g.drawString(font, LunyiPlannerPalette.ellipsize(font, toastText, tw - 10),
                    tx + 5, ty + 4, glass ? 0xFFE0F2FE : 0xFFFFF8EE, false);
            g.pose().popPose();
        }

        String tip = findHoveredTooltip(mouseX, mouseY);
        if (tip != null && !tip.isBlank()) {
            LunyiPlannerPalette.drawHoverTooltip(g, font, mouseX, mouseY, Component.literal(tip));
        }
    }

    private void renderHeader(GuiGraphics g, int x, int y, int w, int mouseX, int mouseY) {
        LunyiPlannerPalette.drawDarkHeader(g, x, y, w, HEADER_H);
        LunyiPlannerPalette.drawWarmEmblem(g, x + 9, y + 6, 18);
        g.drawString(font, "规划器设置", x + 32, y + 11, LunyiPlannerPalette.headerText(), false);

        String stylePill = ClientSettings.plannerUiStyleLabel();
        int px = x + 32 + font.width("规划器设置") + 8;
        if (px + font.width(stylePill) + 42 < x + w) {
            boolean glass = LunyiPlannerPalette.isGlass();
            LunyiPlannerPalette.drawPill(g, font, px, y + 8, stylePill,
                    glass ? 0x66124B6E : 0xFF4C3727,
                    glass ? 0xAA38BDF8 : 0xFF8C6949,
                    glass ? 0xFFBAE6FD : 0xFFFDE6C2);
        }

        int rx = x + w - 24;
        boolean closeHov = LunyiPlannerPalette.inRect(mouseX, mouseY, rx, y + 6, 18, 18);
        LunyiPlannerPalette.drawHeaderButton(g, font, rx, y + 6, 18, 18, "✕", closeHov, false);
        headerAreas.add(new ClickArea(rx, y + 6, 18, 18, this::returnToParent, "返回规划器 (Esc)"));
    }

    private void renderBody(GuiGraphics g, int x, int y, int w, int h, int mouseX, int mouseY, boolean glass) {
        LunyiPlannerPalette.fillRectF(g, x + 1, y, x + w - 1, y + h, LunyiPlannerPalette.canvasBg());
        g.enableScissor(x + 1, y, x + w - 1, y + h);

        int pad = 10;
        int iw = w - pad * 2 - 6;
        int lx = x + pad;
        int curY = y + pad - scrollY;
        boolean inBody = mouseX >= x + 1 && mouseX < x + w - 1 && mouseY >= y && mouseY < y + h;

        // =====================================================================
        // 分组 1：界面风格与显示布局
        // =====================================================================
        int sec1H = 285;
        drawSectionCard(g, lx, curY, iw, sec1H, "界面风格与布局");
        int ry = curY + 26;

        // 1.1 规划器 UI 风格切换（仅保留暖白圆角 / 液态玻璃·直角，实时预览）
        String curStyle = ClientSettings.isLiquidGlassStyle()
                ? ClientSettings.PLANNER_STYLE_GLASS
                : ClientSettings.PLANNER_STYLE_WARM;
        ry = drawSegmentedRow(g, lx + 10, ry, iw - 20, "界面风格", new String[][]{
                {ClientSettings.PLANNER_STYLE_WARM, "暖白圆角", "经典暖白陶石双页界面，保留完整右侧规划选项"},
                {ClientSettings.PLANNER_STYLE_GLASS, "液态玻璃·直角", "半透明液态玻璃极简直角风格，数量页去冗余选项，规划页更精简"}
        }, curStyle, id -> {
            ClientSettings.setPlannerUiStyle(id);
            showToast("已切换为「" + ClientSettings.plannerUiStyleLabel() + "」");
        }, mouseX, mouseY, inBody);

        // 1.2 液态玻璃透明度
        String curOpacity = ClientSettings.sanitizeGlassOpacity(ClientSettings.plannerGlassOpacity);
        ry = drawSegmentedRow(g, lx + 10, ry, iw - 20, "玻璃通透度", new String[][]{
                {"clear", "通透", "更高透明度的液态玻璃质感"},
                {"balanced", "标准", "均衡通透度与高对比可读性"},
                {"frosted", "磨砂", "更深磨砂底色，复杂场景下文字更锐利"}
        }, curOpacity, id -> {
            ClientSettings.plannerGlassOpacity = id;
            ClientSettings.save();
            showToast("液态玻璃透明度已更新");
        }, mouseX, mouseY, inBody);

        // 1.3 窗口大小预设
        String sizePreset = currentWindowSizePreset();
        ry = drawSegmentedRow(g, lx + 10, ry, iw - 20, "窗口大小", new String[][]{
                {"auto", "自动适配", "按屏幕分辨率与 JEI 留边自动适配窗口大小"},
                {"compact", "紧凑", "较小的精简窗口尺寸"},
                {"standard", "标准", "均衡舒适的中等窗口尺寸"},
                {"large", "大屏", "更宽更高的全景视野窗口"}
        }, sizePreset, this::applyWindowSizePreset, mouseX, mouseY, inBody);

        // 1.4 窗口宽度 / 高度精细微调
        int curW = effectivePreviewWidth();
        int curH = effectivePreviewHeight();
        String wVal = ClientSettings.plannerWidth <= 0 ? ("自动 (" + curW + ")") : (curW + " px");
        String hVal = ClientSettings.plannerHeight <= 0 ? ("自动 (" + curH + ")") : (curH + " px");
        ry = drawStepperRow(g, lx + 10, ry, iw - 20, "窗口宽度", wVal,
                () -> adjustWindowWidth(-(hasShiftDown() ? WIDTH_STEP * 2 : WIDTH_STEP)),
                () -> adjustWindowWidth(hasShiftDown() ? WIDTH_STEP * 2 : WIDTH_STEP),
                "点击 − / + 调节规划器窗口宽度（按住 Shift 步进加倍）", mouseX, mouseY, inBody);
        ry = drawStepperRow(g, lx + 10, ry, iw - 20, "窗口高度", hVal,
                () -> adjustWindowHeight(-(hasShiftDown() ? HEIGHT_STEP * 2 : HEIGHT_STEP)),
                () -> adjustWindowHeight(hasShiftDown() ? HEIGHT_STEP * 2 : HEIGHT_STEP),
                "点击 − / + 调节规划器窗口高度（按住 Shift 步进加倍）", mouseX, mouseY, inBody);

        // 1.5 JEI 留边模式
        ry = drawSegmentedRow(g, lx + 10, ry, iw - 20, "JEI 留边", new String[][]{
                {"on", "开启留边", "左右为 JEI 书签与物品列表留出安全边距"},
                {"off", "宽屏展开", "占满更大屏幕宽度"}
        }, ClientSettings.plannerJeiMargins ? "on" : "off", id -> {
            ClientSettings.plannerJeiMargins = "on".equals(id);
            ClientSettings.save();
        }, mouseX, mouseY, inBody);

        // 1.4 规划页默认视图
        ry = drawSegmentedRow(g, lx + 10, ry, iw - 20, "默认视图", new String[][]{
                {"tree", "合成树", "默认打开合成依赖树画布"},
                {"matrix", "物料清单", "默认打开网格物料清单"},
                {"diag", "问题诊断", "默认打开缺料/循环/副产物诊断页"}
        }, ClientSettings.plannerDefaultSubTab == null ? "tree" : ClientSettings.plannerDefaultSubTab, id -> {
            ClientSettings.plannerDefaultSubTab = id;
            ClientSettings.save();
        }, mouseX, mouseY, inBody);

        // 1.5 合成树排布
        ry = drawSegmentedRow(g, lx + 10, ry, iw - 20, "合成树排布", new String[][]{
                {"topdown", "自顶向下", "经典分层树状排布"},
                {"radial", "中心放射", "最终目标居中，材料向外放射展开"},
                {"auto", "自动放射", "大型复杂树自动切换放射排布"}
        }, CraftingTreeCanvas.sanitizeLayoutPref(ClientSettings.plannerTreeLayout), id -> {
            ClientSettings.plannerTreeLayout = id;
            ClientSettings.save();
        }, mouseX, mouseY, inBody);

        // 1.6 合成树默认隐藏策略
        ry = drawSegmentedRow(g, lx + 10, ry, iw - 20, "默认隐藏线", new String[][]{
                {"non_missing_lines", "非缺料线", "默认隐藏与缺料无关的分支"},
                {"all_craftable", "全可合成", "隐藏所有可合成节点，仅突出缺料"},
                {"none", "不隐藏", "完整展示所有合成节点与连线"}
        }, CraftingTreeCanvas.sanitizeHideMode(ClientSettings.plannerTreeHideMode), id -> {
            ClientSettings.plannerTreeHideMode = id;
            ClientSettings.save();
        }, mouseX, mouseY, inBody);

        // 1.7 紧凑节点 + 底部图例 双开关行
        int halfW = (iw - 28) / 2;
        drawCheckItem(g, lx + 10, ry + 2, halfW, "紧凑节点卡片", ClientSettings.plannerCompactTree,
                () -> {
                    ClientSettings.plannerCompactTree = !ClientSettings.plannerCompactTree;
                    ClientSettings.save();
                }, "精简节点高度以容纳更多合成层级", mouseX, mouseY, inBody);
        drawCheckItem(g, lx + 18 + halfW, ry + 2, halfW, "显示画布图例", ClientSettings.plannerShowTreeLegend,
                () -> {
                    ClientSettings.plannerShowTreeLegend = !ClientSettings.plannerShowTreeLegend;
                    ClientSettings.save();
                }, "在合成树底部显示节点状态颜色图例（液态玻璃模式下默认隐藏以更简洁）", mouseX, mouseY, inBody);

        curY += sec1H + 8;

        // =====================================================================
        // 分组 2：规划与执行策略（替代数量页右侧选项，集中统一配置）
        // =====================================================================
        int sec2H = 148;
        drawSectionCard(g, lx, curY, iw, sec2H, "规划与执行策略");
        ry = curY + 26;

        // 2.1 执行核心偏好
        ry = drawSegmentedRow(g, lx + 10, ry, iw - 20, "执行核心", new String[][]{
                {"auto", "自动", "按优先级自动挑选可用核心"},
                {"astral", "星渊", "优先使用星渊球体"},
                {"wheelchair", "轮椅", "优先使用轮椅核心"},
                {"vanilla", "原版", "优先使用原版 AE2 CPU"}
        }, ClientSettings.plannerEnginePref == null ? "auto" : ClientSettings.plannerEnginePref, id -> {
            ClientSettings.plannerEnginePref = id;
            ClientSettings.save();
        }, mouseX, mouseY, inBody);

        // 2.2 缺料处理策略
        ry = drawSegmentedRow(g, lx + 10, ry, iw - 20, "缺料策略", new String[][]{
                {"report", "标红缺料", "材料不足时标红缺口并支持一键加 JEI 书签"},
                {"craft_less", "自动降额", "材料不足时自动按最大可造数量降额规划"}
        }, "craft_less".equals(ClientSettings.plannerMissingStrategy) ? "craft_less" : "report", id -> {
            ClientSettings.plannerMissingStrategy = id;
            ClientSettings.save();
        }, mouseX, mouseY, inBody);

        // 2.3 基础原料安全保留
        ry = drawSegmentedRow(g, lx + 10, ry, iw - 20, "原料保留", new String[][]{
                {"none", "无", "允许消耗全部库存原料"},
                {"fixed", "固定1组", "每种基础原料保留至少 64 个"},
                {"percent", "保留10%", "每种基础原料保留 10% 库存"},
                {"global", "全局表", "仅保留已加入全局保护表的原料（当前 " + ClientSettings.plannerGlobalReserves.size() + " 项）"}
        }, ClientSettings.plannerReserveMode == null ? "none" : ClientSettings.plannerReserveMode, id -> {
            ClientSettings.plannerReserveMode = id;
            ClientSettings.save();
        }, mouseX, mouseY, inBody);

        // 2.4 直下 + 循环求解
        drawCheckItem(g, lx + 10, ry + 2, halfW, "材料齐全直接下单", ClientSettings.plannerAutoStart,
                () -> {
                    ClientSettings.plannerAutoStart = !ClientSettings.plannerAutoStart;
                    ClientSettings.save();
                }, "数量页确认后若材料齐全则跳过确认页直接开始合成", mouseX, mouseY, inBody);
        drawCheckItem(g, lx + 18 + halfW, ry + 2, halfW, "自动求解增殖闭环", ClientSettings.plannerSolveCycles,
                () -> {
                    ClientSettings.plannerSolveCycles = !ClientSettings.plannerSolveCycles;
                    ClientSettings.save();
                }, "自动展开自递归与多步增殖循环配方", mouseX, mouseY, inBody);

        curY += sec2H + 8;

        // =====================================================================
        // 分组 3：窗口与数据维护
        // =====================================================================
        int sec3H = 74;
        drawSectionCard(g, lx, curY, iw, sec3H, "窗口与数据维护");
        ry = curY + 26;

        int bGap = 5;
        int btnW = (iw - 20 - bGap) / 2;
        String sizeLbl = (ClientSettings.plannerWidth > 0 || ClientSettings.plannerHeight > 0)
                ? ("重置窗口尺寸 (" + ClientSettings.plannerWidth + "×" + ClientSettings.plannerHeight + ")")
                : "重置窗口尺寸 (自动)";
        drawActionButton(g, lx + 10, ry, btnW, 18, sizeLbl, () -> {
            ClientSettings.plannerWidth = 0;
            ClientSettings.plannerHeight = 0;
            ClientSettings.save();
            showToast("已重置规划器窗口尺寸为自动适配");
        }, "清除拖拽保存的宽高，恢复按屏幕比例自动适配", mouseX, mouseY, inBody);

        String reserveLbl = "清空全局保护表 (" + ClientSettings.plannerGlobalReserves.size() + ")";
        drawActionButton(g, lx + 10 + btnW + bGap, ry, btnW, 18, reserveLbl, () -> {
            ClientSettings.plannerGlobalReserves.clear();
            if ("global".equals(ClientSettings.plannerReserveMode)) {
                ClientSettings.plannerReserveMode = "none";
            }
            ClientSettings.save();
            showToast("已清空全局保留原料表");
        }, "清除所有已标记的全局保护原料", mouseX, mouseY, inBody);

        ry += 22;
        String recentLbl = "清空历史记录 (" + ClientSettings.plannerRecentAmounts.size() + ")";
        drawActionButton(g, lx + 10, ry, btnW, 18, recentLbl, () -> {
            ClientSettings.plannerRecentAmounts.clear();
            ClientSettings.save();
            showToast("已清空最近下单历史记录");
        }, "清除保存的最近下单数量记录", mouseX, mouseY, inBody);

        boolean resetHov = inBody && LunyiPlannerPalette.inRect(mouseX, mouseY, lx + 10 + btnW + bGap, ry, btnW, 18);
        LunyiPlannerPalette.drawTintedButton(g, font, lx + 10 + btnW + bGap, ry, btnW, 18, "恢复全部默认设置", resetHov,
                glass ? 0x66581A24 : 0xFFFFEFEF,
                glass ? 0x887A2230 : 0xFFFEE2E2,
                glass ? 0xCCF87171 : 0xFFDC6868,
                glass ? 0xFFFCA5A5 : 0xFFA61B1B);
        bodyAreas.add(new ClickArea(lx + 10 + btnW + bGap, ry, btnW, 18, () -> {
            ClientSettings.resetPlannerDefaults();
            showToast("已恢复全部规划器设置为默认值");
        }, "将所有规划器风格、布局与策略重置为默认配置"));

        curY += sec3H + pad;
        contentHeight = (curY + scrollY) - y;
        scrollY = Math.clamp(scrollY, 0, Math.max(0, contentHeight - h));

        g.disableScissor();
        LunyiPlannerPalette.drawScrollbar(g, x + w - 7, y + 6, h - 12, contentHeight, h, scrollY);
    }

    private int effectivePreviewWidth() {
        if (ClientSettings.plannerWidth > 0) return ClientSettings.plannerWidth;
        int gutter = ResizablePanelHelper.computeSideGutter(this.width, PlannerJeiBridge.isAvailable(), ClientSettings.plannerJeiMargins);
        return Math.max(MIN_WIN_W, this.width - gutter * 2);
    }

    private int effectivePreviewHeight() {
        if (ClientSettings.plannerHeight > 0) return ClientSettings.plannerHeight;
        return Math.max(MIN_WIN_H, Math.round(this.height * 0.88F));
    }

    private String currentWindowSizePreset() {
        if (ClientSettings.plannerWidth <= 0 && ClientSettings.plannerHeight <= 0) return "auto";
        int gutter = ResizablePanelHelper.computeSideGutter(this.width, PlannerJeiBridge.isAvailable(), ClientSettings.plannerJeiMargins);
        int availW = Math.max(MIN_WIN_W, this.width - gutter * 2);
        int compactW = Math.max(MIN_WIN_W, Math.min(availW, Math.round(this.width * 0.62F)));
        int stdW = Math.max(MIN_WIN_W, Math.min(availW, Math.round(this.width * 0.78F)));
        int largeW = Math.max(MIN_WIN_W, Math.round(this.width * 0.94F));
        if (Math.abs(ClientSettings.plannerWidth - compactW) <= 16) return "compact";
        if (Math.abs(ClientSettings.plannerWidth - stdW) <= 16) return "standard";
        if (Math.abs(ClientSettings.plannerWidth - largeW) <= 16) return "large";
        return "";
    }

    private void applyWindowSizePreset(String preset) {
        if ("auto".equals(preset)) {
            ClientSettings.plannerWidth = 0;
            ClientSettings.plannerHeight = 0;
            ClientSettings.save();
            showToast("窗口大小已恢复自动适配");
            return;
        }
        int gutter = ResizablePanelHelper.computeSideGutter(this.width, PlannerJeiBridge.isAvailable(), ClientSettings.plannerJeiMargins);
        int availW = Math.max(MIN_WIN_W, this.width - gutter * 2);
        int w;
        int h;
        switch (preset) {
            case "compact" -> {
                w = Math.min(availW, Math.round(this.width * 0.62F));
                h = Math.round(this.height * 0.72F);
            }
            case "large" -> {
                w = Math.round(this.width * 0.94F);
                h = Math.round(this.height * 0.92F);
            }
            default -> {
                w = Math.min(availW, Math.round(this.width * 0.78F));
                h = Math.round(this.height * 0.84F);
            }
        }
        ClientSettings.plannerWidth = Math.clamp(w, MIN_WIN_W, Math.min(MAX_WIN_W, Math.max(MIN_WIN_W, this.width - 12)));
        ClientSettings.plannerHeight = Math.clamp(h, MIN_WIN_H, Math.min(MAX_WIN_H, Math.max(MIN_WIN_H, this.height - 12)));
        ClientSettings.save();
        showToast("窗口大小已设为 " + ClientSettings.plannerWidth + "×" + ClientSettings.plannerHeight);
    }

    private void adjustWindowWidth(int delta) {
        int base = effectivePreviewWidth();
        int maxW = Math.min(MAX_WIN_W, Math.max(MIN_WIN_W, this.width - 12));
        ClientSettings.plannerWidth = Math.clamp(base + delta, MIN_WIN_W, maxW);
        if (ClientSettings.plannerHeight <= 0) {
            ClientSettings.plannerHeight = Math.clamp(effectivePreviewHeight(), MIN_WIN_H, Math.max(MIN_WIN_H, this.height - 12));
        }
        ClientSettings.save();
    }

    private void adjustWindowHeight(int delta) {
        int base = effectivePreviewHeight();
        int maxH = Math.min(MAX_WIN_H, Math.max(MIN_WIN_H, this.height - 12));
        ClientSettings.plannerHeight = Math.clamp(base + delta, MIN_WIN_H, maxH);
        if (ClientSettings.plannerWidth <= 0) {
            ClientSettings.plannerWidth = Math.clamp(effectivePreviewWidth(), MIN_WIN_W, Math.max(MIN_WIN_W, this.width - 12));
        }
        ClientSettings.save();
    }

    private int drawStepperRow(GuiGraphics g, int x, int y, int w, String label, String valueText,
                               Runnable onMinus, Runnable onPlus, @Nullable String tooltip,
                               int mouseX, int mouseY, boolean inBody) {
        int labelW = Math.min(82, Math.max(58, w / 4));
        g.drawString(font, LunyiPlannerPalette.ellipsize(font, label, labelW - 4),
                x, y + 4, LunyiPlannerPalette.textSecondary(), false);
        int bx = x + labelW;
        int availW = Math.max(80, w - labelW);
        int stepBtnW = 24;
        boolean minusHov = inBody && LunyiPlannerPalette.inRect(mouseX, mouseY, bx, y, stepBtnW, 17);
        LunyiPlannerPalette.drawSoftButton(g, font, bx, y, stepBtnW, 17, "−", minusHov, false, true);
        bodyAreas.add(new ClickArea(bx, y, stepBtnW, 17, onMinus, tooltip));

        int plusX = bx + availW - stepBtnW;
        boolean plusHov = inBody && LunyiPlannerPalette.inRect(mouseX, mouseY, plusX, y, stepBtnW, 17);
        LunyiPlannerPalette.drawSoftButton(g, font, plusX, y, stepBtnW, 17, "+", plusHov, false, true);
        bodyAreas.add(new ClickArea(plusX, y, stepBtnW, 17, onPlus, tooltip));

        int midX = bx + stepBtnW + 4;
        int midW = Math.max(30, plusX - midX - 4);
        LunyiPlannerPalette.drawRoundedCardF(g, midX, y, midW, 17.0F, 5.0F,
                LunyiPlannerPalette.wellBg(), LunyiPlannerPalette.borderMain());
        String shown = LunyiPlannerPalette.ellipsize(font, valueText, midW - 8);
        g.drawString(font, shown, midX + (midW - font.width(shown)) / 2, y + 5,
                LunyiPlannerPalette.textPrimary(), false);
        return y + 23;
    }

    private void drawSectionCard(GuiGraphics g, int x, int y, int w, int h, String title) {
        LunyiPlannerPalette.drawElevatedCardF(g, x, y, w, h, 7.0F,
                LunyiPlannerPalette.cardBg(), LunyiPlannerPalette.borderMain());
        LunyiPlannerPalette.drawRoundedAccentBar(g, x + 2.0F, y + 5.0F, 2.4F, 13.0F,
                LunyiPlannerPalette.borderFocus());
        g.drawString(font, title, x + 10, y + 8, LunyiPlannerPalette.textPrimary(), false);
        LunyiPlannerPalette.drawHairlineH(g, x + 10.0F, y + 21.0F, x + w - 10.0F, LunyiPlannerPalette.borderSoft());
    }

    private int drawSegmentedRow(GuiGraphics g, int x, int y, int w, String label, String[][] options,
                                 String currentId, java.util.function.Consumer<String> onPick,
                                 int mouseX, int mouseY, boolean inBody) {
        int labelW = Math.min(82, Math.max(58, w / 4));
        g.drawString(font, LunyiPlannerPalette.ellipsize(font, label, labelW - 4),
                x, y + 4, LunyiPlannerPalette.textSecondary(), false);
        int bx = x + labelW;
        int availW = Math.max(80, w - labelW);
        int gap = 3;
        int n = options.length;
        int btnW = (availW - gap * (n - 1)) / n;
        for (int i = 0; i < n; i++) {
            int cx = bx + i * (btnW + gap);
            int cw = (i == n - 1) ? (x + w - cx) : btnW;
            boolean act = options[i][0].equals(currentId);
            boolean hov = inBody && LunyiPlannerPalette.inRect(mouseX, mouseY, cx, y, cw, 17);
            LunyiPlannerPalette.drawSoftButton(g, font, cx, y, cw, 17, options[i][1], hov, act, true);
            String optId = options[i][0];
            String tip = options[i].length > 2 ? options[i][2] : null;
            bodyAreas.add(new ClickArea(cx, y, cw, 17, () -> onPick.accept(optId), tip));
        }
        return y + 23;
    }

    private void drawCheckItem(GuiGraphics g, int x, int y, int w, String label, boolean checked,
                               Runnable onToggle, @Nullable String tooltip,
                               int mouseX, int mouseY, boolean inBody) {
        boolean hov = inBody && LunyiPlannerPalette.inRect(mouseX, mouseY, x, y, w, 16);
        LunyiPlannerPalette.drawCheckbox(g, x, y + 2, checked, hov);
        g.drawString(font, LunyiPlannerPalette.ellipsize(font, label, Math.max(20, w - 18)),
                x + 17, y + 4, LunyiPlannerPalette.textPrimary(), false);
        bodyAreas.add(new ClickArea(x, y, w, 16, onToggle, tooltip));
    }

    private void drawActionButton(GuiGraphics g, int x, int y, int w, int h, String label,
                                  Runnable action, @Nullable String tooltip,
                                  int mouseX, int mouseY, boolean inBody) {
        boolean hov = inBody && LunyiPlannerPalette.inRect(mouseX, mouseY, x, y, w, h);
        LunyiPlannerPalette.drawSoftButton(g, font, x, y, w, h, label, hov, false, true);
        bodyAreas.add(new ClickArea(x, y, w, h, action, tooltip));
    }

    private void renderFooter(GuiGraphics g, int x, int y, int w, int mouseX, int mouseY, boolean glass) {
        float bw = LunyiPlannerPalette.borderWidth();
        if (glass) {
            LunyiPlannerPalette.fillGradientF(g, x + bw, y, x + w - bw, y + FOOTER_H - bw,
                    LunyiPlannerPalette.footerBg(), LunyiPlannerPalette.lerpColor(LunyiPlannerPalette.footerBg(), 0xFF040A14, 0.25F));
        } else {
            LunyiPlannerPalette.fillRoundedGradientF(g, x + bw, y, w - bw * 2.0F, FOOTER_H - bw, 7.0F,
                    0xFFFFFCF7, LunyiPlannerPalette.FOOTER_BG);
            LunyiPlannerPalette.fillRectF(g, x + bw, y, x + w - bw, y + 7.0F, 0xFFFFFCF7);
        }
        LunyiPlannerPalette.drawHairlineH(g, x + bw, y, x + w - bw, LunyiPlannerPalette.borderMain());

        String hint = "设置即时保存并自动生效";
        g.drawString(font, hint, x + 10, y + 12, LunyiPlannerPalette.textMuted(), false);

        int doneW = 86;
        int doneX = x + w - doneW - 10;
        boolean doneHov = LunyiPlannerPalette.inRect(mouseX, mouseY, doneX, y + 5, doneW, 22);
        LunyiPlannerPalette.drawPrimaryButton(g, font, doneX, y + 5, doneW, 22, "完成并返回", doneHov, true);
        footerAreas.add(new ClickArea(doneX, y + 5, doneW, 22, this::returnToParent, "保存并返回规划器 (Esc)"));
    }

    private @Nullable String findHoveredTooltip(int mx, int my) {
        for (ClickArea a : headerAreas) {
            if (a.tooltip() != null && LunyiPlannerPalette.inRect(mx, my, a.x(), a.y(), a.w(), a.h())) return a.tooltip();
        }
        for (ClickArea a : footerAreas) {
            if (a.tooltip() != null && LunyiPlannerPalette.inRect(mx, my, a.x(), a.y(), a.w(), a.h())) return a.tooltip();
        }
        int bodyY = panelY + HEADER_H;
        int bodyH = Math.max(60, panelH - HEADER_H - FOOTER_H);
        if (LunyiPlannerPalette.inRect(mx, my, panelX + 1, bodyY, panelW - 2, bodyH)) {
            for (ClickArea a : bodyAreas) {
                if (a.tooltip() != null && LunyiPlannerPalette.inRect(mx, my, a.x(), a.y(), a.w(), a.h())) return a.tooltip();
            }
        }
        return null;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            for (ClickArea a : headerAreas) {
                if (LunyiPlannerPalette.inRect(mouseX, mouseY, a.x(), a.y(), a.w(), a.h())) {
                    a.action().run();
                    return true;
                }
            }
            for (ClickArea a : footerAreas) {
                if (LunyiPlannerPalette.inRect(mouseX, mouseY, a.x(), a.y(), a.w(), a.h())) {
                    a.action().run();
                    return true;
                }
            }
            int bodyY = panelY + HEADER_H;
            int bodyH = Math.max(60, panelH - HEADER_H - FOOTER_H);
            if (LunyiPlannerPalette.inRect(mouseX, mouseY, panelX + 1, bodyY, panelW - 2, bodyH)) {
                for (ClickArea a : bodyAreas) {
                    if (LunyiPlannerPalette.inRect(mouseX, mouseY, a.x(), a.y(), a.w(), a.h())) {
                        a.action().run();
                        return true;
                    }
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollYDelta) {
        int bodyY = panelY + HEADER_H;
        int bodyH = Math.max(60, panelH - HEADER_H - FOOTER_H);
        if (LunyiPlannerPalette.inRect(mouseX, mouseY, panelX, bodyY, panelW, bodyH) && contentHeight > bodyH) {
            this.scrollY = Math.clamp(this.scrollY - (int) (scrollYDelta * 18), 0, contentHeight - bodyH);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollYDelta);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            returnToParent();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
