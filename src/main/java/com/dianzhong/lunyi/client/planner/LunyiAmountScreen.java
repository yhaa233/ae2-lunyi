package com.dianzhong.lunyi.client.planner;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEKey;
import com.dianzhong.lunyi.client.ClientSettings;
import com.dianzhong.lunyi.compat.ae2.planner.HugeCount;
import com.dianzhong.lunyi.compat.ae2.planner.PlannerDiagnostics;
import com.dianzhong.lunyi.compat.ae2.planner.StockReservePolicy;
import com.dianzhong.lunyi.network.MaxCraftableReplyPayload;
import com.dianzhong.lunyi.network.QueryMaxCraftablePayload;
import com.dianzhong.lunyi.network.RequestLunyiPlanPayload;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * 轮椅规划器 · Page 1：无上限数量选择页（高对比 JEI 协同版）。
 * <p>
 * 默认开启左右 JEI 留边，支持查看 JEI 书签与物品列表、悬停目标物品按 R/U/A 查配方加书签；
 * 直连轮椅无上限 {@link HugeCount} 规划引擎，支持任意超大数、科学计数法与算式输入。
 */
public final class LunyiAmountScreen extends Screen {
    private static final int HEADER_H = 32;
    private static final int FOOTER_H = 34;

    private final AEKey targetKey;
    private final @Nullable Screen returnScreen;
    private final ResizablePanelHelper resizer = new ResizablePanelHelper();

    private EditBox exprInput;
    private String rawExpr;
    private boolean restockMode;
    private String keypadTab = "step"; // step | huge
    private int scrollY = 0;
    private int contentHeight = 0;

    // 目标卡片矩形（供 JEI getClickableIngredientUnderMouse 识别）
    private int targetCardX;
    private int targetCardY;
    private int targetCardW;
    private int targetCardH;

    // 服务端元数据
    private HugeCount currentStock = HugeCount.ZERO;
    private HugeCount maxCraftable = HugeCount.ZERO;
    private boolean unlimitedCraftable = false;
    private long yieldPerCraft = 1L;
    private String hostLabel = "ME 网络 · 连接中";
    private boolean infiniteStock = false;
    private String validationCode = "OK";
    private String validationNote = "";
    private boolean metadataLoaded = false;
    private boolean waitingForPlan = false;

    private String toastText = "";
    private boolean toastError = false;
    private long toastExpireMs = 0L;

    private record ClickArea(int x, int y, int w, int h, Runnable action, @Nullable String tooltip) {}
    private final List<ClickArea> clickAreas = new ArrayList<>();
    private final List<ClickArea> headerClickAreas = new ArrayList<>();
    private final List<ClickArea> footerClickAreas = new ArrayList<>();

    public LunyiAmountScreen(AEKey targetKey, String initialExpr, @Nullable Screen returnScreen) {
        super(Component.literal("轮椅规划器 · 数量选择"));
        this.targetKey = targetKey;
        this.rawExpr = (initialExpr == null || initialExpr.isBlank()) ? "1" : initialExpr.trim();
        this.restockMode = this.rawExpr.startsWith("=");
        this.returnScreen = returnScreen;
    }

    public @Nullable Screen getReturnScreen() { return returnScreen; }
    public String getCurrentExpr() { return exprInput != null ? exprInput.getValue() : rawExpr; }
    public Rect2i getPanelBounds() { return new Rect2i(resizer.left(), resizer.top(), resizer.width(), resizer.height()); }

    /** 供 JEI {@code IScreenHandler#getClickableIngredientUnderMouse} 查询目标物品卡片。 */
    public @Nullable PlannerJeiBridge.HoveredKeyBounds getHoveredKeyForJei(double mouseX, double mouseY) {
        if (exprInput != null && exprInput.isFocused()) {
            return null;
        }
        if (targetCardW > 0 && LunyiPlannerPalette.inRect(mouseX, mouseY, targetCardX, targetCardY, targetCardW, targetCardH)) {
            return new PlannerJeiBridge.HoveredKeyBounds(targetKey, targetCardX, targetCardY, targetCardW, targetCardH);
        }
        return null;
    }

    @Override
    protected void init() {
        resizer.init(this.width, this.height);
        if (LunyiPlannerPalette.isGlass() && ClientSettings.plannerWidth == 0 && ClientSettings.plannerHeight == 0) {
            // 液态玻璃极简数量页去掉了右侧规划选项，自动收窄为精致居中单栏比例
            resizer.applySize(Math.min(resizer.width(), 384), Math.min(resizer.height(), 284), false);
        }
        String prev = exprInput != null ? exprInput.getValue() : rawExpr;
        exprInput = new EditBox(this.font, 0, 0, 120, 16, Component.literal("下单数量"));
        exprInput.setBordered(false);
        exprInput.setMaxLength(256);
        exprInput.setTextColor(LunyiPlannerPalette.textPrimary());
        exprInput.setTextColorUneditable(LunyiPlannerPalette.textMuted());
        exprInput.setValue(prev);
        exprInput.setResponder(text -> {
            this.rawExpr = text;
            this.restockMode = text.trim().startsWith("=");
        });
        addWidget(exprInput);
        setInitialFocus(exprInput);
        exprInput.setFocused(true);

        if (!metadataLoaded) {
            requestMetadata();
        }
    }

    private void openSettings() {
        if (minecraft == null) return;
        minecraft.setScreen(new LunyiPlannerSettingsScreen(this, () -> {
            this.metadataLoaded = false;
        }));
    }

    private void requestMetadata() {
        if (minecraft == null || minecraft.getConnection() == null) return;
        StockReservePolicy policy = buildCurrentReservePolicy();
        PacketDistributor.sendToServer(new QueryMaxCraftablePayload(
                targetKey,
                policy.mode().id(),
                policy.fixedAmount(),
                policy.percent(),
                policy.globalReserves()
        ));
    }

    public void acceptMetadata(MaxCraftableReplyPayload payload) {
        if (!targetKey.equals(payload.targetKey())) return;
        this.currentStock = payload.currentStock();
        this.maxCraftable = payload.maxCraftable();
        this.unlimitedCraftable = payload.unlimitedCraftable();
        this.yieldPerCraft = Math.max(1L, payload.yieldPerCraft());
        this.hostLabel = payload.hostLabel();
        this.infiniteStock = payload.infiniteStock();
        this.validationCode = payload.validationCode();
        this.validationNote = payload.validationNote();
        this.metadataLoaded = true;
    }

    public void showToast(String text, boolean error) {
        this.toastText = text == null ? "" : text;
        this.toastError = error;
        this.toastExpireMs = Util.getMillis() + 3200L;
        this.waitingForPlan = false;
    }

    public void closeBackToGame() {
        if (minecraft != null) {
            if (minecraft.player != null) {
                minecraft.player.closeContainer();
            }
            minecraft.setScreen(null);
        }
    }

    /** 开始合成或返回时切回原终端界面（而非直接退出到游戏主画面）。 */
    public void returnToTerminal() {
        closeOrReturn();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        LunyiPlannerPalette.resetRenderState();
        boolean glass = LunyiPlannerPalette.isGlass();
        if (exprInput != null) {
            exprInput.setTextColor(LunyiPlannerPalette.textPrimary());
            exprInput.setTextColorUneditable(LunyiPlannerPalette.textMuted());
        }
        g.fill(0, 0, this.width, this.height, LunyiPlannerPalette.backdropDim());

        clickAreas.clear();
        headerClickAreas.clear();
        footerClickAreas.clear();

        int x = resizer.left();
        int y = resizer.top();
        int w = resizer.width();
        int h = resizer.height();

        LunyiPlannerPalette.drawWindowShell(g, x, y, w, h, resizer.isResizing());
        renderHeader(g, x, y, w, mouseX, mouseY);

        int bodyY = y + HEADER_H;
        int bodyH = Math.max(60, h - HEADER_H - FOOTER_H);
        renderBody(g, x, bodyY, w, bodyH, mouseX, mouseY, partialTick);

        renderFooter(g, x, y + h - FOOTER_H, w, mouseX, mouseY);
        resizer.drawCornerGrip(g, mouseX, mouseY);

        if (!toastText.isEmpty() && Util.getMillis() < toastExpireMs) {
            g.pose().pushPose();
            g.pose().translate(0.0F, 0.0F, 360.0F);
            int tw = Math.min(w - 24, font.width(toastText) + 20);
            int tx = x + (w - tw) / 2;
            int ty = y + h - FOOTER_H - 22;
            int tBg = toastError ? (glass ? 0xDD4C1219 : 0xFFFEE2E2) : (glass ? 0xDD0B243B : 0xFF1F2937);
            int tBd = toastError ? (glass ? 0xCCF87171 : 0xFFDC3D3D) : (glass ? 0xCC38BDF8 : 0xFFE88422);
            int tTx = toastError ? (glass ? 0xFFFCA5A5 : 0xFFA61B1B) : (glass ? 0xFFE0F2FE : 0xFFFFF8EE);
            LunyiPlannerPalette.drawRoundedCard(g, tx, ty, tw, 18, 8, tBg, tBd);
            g.drawString(font, LunyiPlannerPalette.ellipsize(font, toastText, tw - 12),
                    tx + 6, ty + 5, tTx, false);
            g.pose().popPose();
        }

        String hoveredTip = findHoveredTooltip(mouseX, mouseY);
        if (hoveredTip != null && !hoveredTip.isBlank()) {
            LunyiPlannerPalette.drawHoverTooltip(g, font, mouseX, mouseY, Component.literal(hoveredTip));
        }
    }

    private void renderHeader(GuiGraphics g, int x, int y, int w, int mouseX, int mouseY) {
        boolean glass = LunyiPlannerPalette.isGlass();
        LunyiPlannerPalette.drawDarkHeader(g, x, y, w, HEADER_H);

        LunyiPlannerPalette.drawWarmEmblem(g, x + 9, y + 7, 18);
        String headerTitle = glass ? "选择合成数量" : "轮椅合成规划";
        g.drawString(font, headerTitle, x + 32, y + 12, LunyiPlannerPalette.headerText(), false);

        int stepX = x + 32 + font.width(headerTitle) + 8;
        if (!glass && w >= 430) {
            LunyiPlannerPalette.drawPill(g, font, stepX, y + 9, "1 选数量 → 2 看规划",
                    0xFF4C3727, 0xFF8C6949, 0xFFFDE6C2);
        }

        int rx = x + w - 25;
        boolean closeHover = LunyiPlannerPalette.inRect(mouseX, mouseY, rx, y + 7, 18, 18);
        LunyiPlannerPalette.drawHeaderButton(g, font, rx, y + 7, 18, 18, "✕", closeHover, false);
        headerClickAreas.add(new ClickArea(rx, y + 7, 18, 18, this::closeBackToGame, "关闭 (Esc)"));

        int rightBound = rx - 5;

        // 设置入口按钮（可切换暖白 / 液态玻璃·直角 / 原版 AE2 及规划偏好）
        String setLbl = w >= 330 ? "⚙ 设置" : "⚙";
        int setW = font.width(setLbl) + 10;
        int setX = rightBound - setW;
        if (setX > x + 105) {
            boolean setHov = LunyiPlannerPalette.inRect(mouseX, mouseY, setX, y + 7, setW, 18);
            LunyiPlannerPalette.drawHeaderButton(g, font, setX, y + 7, setW, 18, setLbl, setHov, false);
            headerClickAreas.add(new ClickArea(setX, y + 7, setW, 18, this::openSettings,
                    "打开规划器设置（切换 UI 风格、执行核心、缺料策略与保留规则）"));
            rightBound = setX - 5;
        }

        if (PlannerJeiBridge.isAvailable()) {
            boolean jeiMarginOn = ClientSettings.plannerJeiMargins;
            String jLbl = jeiMarginOn ? "JEI 留边" : "宽屏";
            int jw = font.width(jLbl) + 12;
            int jx = rightBound - jw;
            if (jx > x + 115) {
                boolean jHov = LunyiPlannerPalette.inRect(mouseX, mouseY, jx, y + 7, jw, 18);
                LunyiPlannerPalette.drawHeaderButton(g, font, jx, y + 7, jw, 18, jLbl, jHov, jeiMarginOn);
                headerClickAreas.add(new ClickArea(jx, y + 7, jw, 18, () -> {
                    resizer.toggleJeiMargins();
                    showToast(ClientSettings.plannerJeiMargins
                            ? "已开启 JEI 留边（左右可见书签与配方）"
                            : "已切换为宽屏模式", false);
                }, "切换是否为左侧 JEI 书签与右侧 JEI 物品列表保留边距"));
                rightBound = jx - 5;
            }
        }

        int hostW = font.width(hostLabel) + 16;
        int hx = rightBound - hostW;
        if (!glass && hx > stepX + 108) {
            LunyiPlannerPalette.drawRoundedCardF(g, hx, y + 9, hostW, 14.0F, 7.0F, 0xFF1F3D2D, 0xFF3E8E63);
            LunyiPlannerPalette.fillCircle(g, hx + 7.0F, y + 16.0F, 2.3F, 0xFF4ADE80);
            g.drawString(font, hostLabel, hx + 12, y + 12, 0xFFD1FAE5, false);
        }
    }

    private void renderBody(GuiGraphics g, int x, int y, int w, int h, int mouseX, int mouseY, float partialTick) {
        boolean glass = LunyiPlannerPalette.isGlass();
        LunyiPlannerPalette.fillRectF(g, x + 1, y, x + w - 1, y + h, LunyiPlannerPalette.canvasBg());
        g.enableScissor(x + 1, y, x + w - 1, y + h);

        int pad = 10;
        int innerW = w - pad * 2 - 6;
        // 液态玻璃风格去掉右侧规划选项，始终采用清爽单栏布局
        boolean showOptionsPanel = !glass;
        boolean twoCol = showOptionsPanel && innerW >= 380;
        int curY = y + pad - scrollY;

        QuantityExprParser.ParseResult parsed = QuantityExprParser.parse(getCurrentExpr());
        boolean effectiveRestock = restockMode || parsed.restockMode();
        HugeCount netCraft = parsed.ok()
                ? QuantityExprParser.computeNetAmount(parsed.value(), effectiveRestock, infiniteStock ? null : currentStock)
                : HugeCount.ZERO;

        int leftW = twoCol ? (int) (innerW * 0.60F) : innerW;
        int rightW = twoCol ? (innerW - leftW - 8) : innerW;
        int leftX = x + pad;
        int rightX = twoCol ? (leftX + leftW + 8) : leftX;

        // 1. 目标物品摘要卡
        int targetCardH = 44;
        this.targetCardX = leftX;
        this.targetCardY = curY;
        this.targetCardW = leftW;
        this.targetCardH = targetCardH;
        LunyiPlannerPalette.drawElevatedCardF(g, leftX, curY, leftW, targetCardH, 7.0F,
                LunyiPlannerPalette.cardBg(), LunyiPlannerPalette.borderMain());
        LunyiPlannerPalette.drawRoundedAccentBar(g, leftX + 2.2F, curY + 5.0F, 2.6F, targetCardH - 10.0F,
                glass ? 0xFF38BDF8 : LunyiPlannerPalette.PRIMARY_TOP);
        LunyiPlannerPalette.drawRoundedCardF(g, leftX + 8.0F, curY + 8.0F, 28.0F, 28.0F, 6.0F,
                glass ? 0x5512263C : 0xFFFFF7EB, LunyiPlannerPalette.borderMain());
        LunyiPlannerPalette.drawKeyIcon(g, targetKey, leftX + 14, curY + 14, 16);

        int tx = leftX + 43;
        int cardRight = leftX + leftW - 7;
        if (PlannerJeiBridge.isAvailable()) {
            boolean bm = PlannerJeiBridge.isBookmarked(targetKey);
            int bmX = cardRight - 14;
            boolean bmHov = LunyiPlannerPalette.inRect(mouseX, mouseY, bmX, curY + 7, 14, 13);
            LunyiPlannerPalette.drawTintedButton(g, font, bmX, curY + 7, 14, 13, bm ? "★" : "☆", bmHov,
                    bm ? LunyiPlannerPalette.bookmarkGoldBg() : (glass ? 0x481B314C : 0xFFF5ECE0),
                    glass ? 0x7736547A : 0xFFFDE68A,
                    bm ? LunyiPlannerPalette.bookmarkGold() : LunyiPlannerPalette.borderMain(),
                    bm ? (glass ? 0xFFFDE047 : 0xFFB45309) : LunyiPlannerPalette.textSecondary());
            clickAreas.add(new ClickArea(bmX, curY + 7, 14, 13, () -> {
                var res = PlannerJeiBridge.toggleBookmark(targetKey);
                showToast(res == PlannerJeiBridge.ToggleResult.ADDED
                        ? "★ 已将目标物品加入 JEI 书签"
                        : (res == PlannerJeiBridge.ToggleResult.REMOVED ? "☆ 已移出 JEI 书签" : "当前 JEI 版本暂不支持"), false);
            }, bm ? "从 JEI 书签移出目标物品" : "将目标物品加入 JEI 书签"));
            cardRight = bmX - 3;

            int recX = cardRight - 14;
            boolean recHov = LunyiPlannerPalette.inRect(mouseX, mouseY, recX, curY + 7, 14, 13);
            LunyiPlannerPalette.drawSoftButton(g, font, recX, curY + 7, 14, 13, "R", recHov, false, true);
            clickAreas.add(new ClickArea(recX, curY + 7, 14, 13, () -> {
                if (!PlannerJeiBridge.showRecipes(targetKey)) {
                    showToast("未在 JEI 中找到该物品的配方", false);
                }
            }, "查看目标物品的 JEI 合成配方"));
            cardRight = recX - 4;
        }

        String itemName = targetKey.getDisplayName().getString();
        String validBadge = PlannerDiagnostics.validationBadge(validationCode);
        int vbW = font.width(validBadge) + 10;
        boolean validOk = "OK".equalsIgnoreCase(validationCode);
        if (cardRight - vbW > tx + 46) {
            LunyiPlannerPalette.drawPill(g, font, cardRight - vbW, curY + 7, validBadge,
                    validOk ? (glass ? 0x55104B3A : 0xFFD5F5E3) : (glass ? 0x666B2F12 : 0xFFFFDFC7),
                    validOk ? (glass ? 0xAA34D399 : 0xFF399E6B) : (glass ? 0xCCFB923C : 0xFFDC4D12),
                    validOk ? LunyiPlannerPalette.positiveText() : (glass ? 0xFFFDBA74 : 0xFF9C2E06));
            cardRight -= vbW + 4;
        }
        g.drawString(font, LunyiPlannerPalette.ellipsize(font, itemName, Math.max(30, cardRight - tx)),
                tx, curY + 9, LunyiPlannerPalette.textPrimary(), false);

        String stockTxt = infiniteStock ? "库存 ∞" : ("库存 " + QuantityExprParser.formatCompact(currentStock));
        String maxTxt = !metadataLoaded ? "可造量计算中…"
                : (unlimitedCraftable ? "最大可造 ∞" : ("最大可造 " + QuantityExprParser.formatCompact(maxCraftable)));
        String metaLine = stockTxt + " · " + maxTxt + (yieldPerCraft > 1 ? (" · 单次×" + yieldPerCraft) : "");
        g.drawString(font, LunyiPlannerPalette.ellipsize(font, metaLine, leftW - 50),
                tx, curY + 26, LunyiPlannerPalette.textSecondary(), false);

        int leftY = curY + targetCardH + 8;

        // 2. 无上限数量 / 算式输入主卡
        int inputCardH = 82;
        LunyiPlannerPalette.drawElevatedCard(g, leftX, leftY, leftW, inputCardH, 7,
                LunyiPlannerPalette.cardBg(),
                parsed.ok() ? LunyiPlannerPalette.borderMain() : (glass ? 0xCCF87171 : 0xFFDC3D3D));

        g.drawString(font, LunyiPlannerPalette.ellipsize(font, "目标数量（支持算式与科学计数如 1e12 / 1e100）", leftW - 20),
                leftX + 10, leftY + 8, LunyiPlannerPalette.textSecondary(), false);

        int rowY = leftY + 22;
        int modeW = 42;
        String modeLbl = effectiveRestock ? "=补齐" : "+合成";
        boolean modeHov = LunyiPlannerPalette.inRect(mouseX, mouseY, leftX + 10, rowY, modeW, 22);
        LunyiPlannerPalette.drawSoftButton(g, font, leftX + 10, rowY, modeW, 22, modeLbl, modeHov, effectiveRestock, true);
        clickAreas.add(new ClickArea(leftX + 10, rowY, modeW, 22, this::toggleRestockMode,
                "切换模式：+ 额外合成指定数量 / = 将库存补齐至目标数量"));

        int resetW = 30;
        int maxW = 32;
        int boxX = leftX + 10 + modeW + 4;
        int boxW = Math.max(50, leftW - 20 - modeW - resetW - maxW - 12);
        if (exprInput.isFocused()) {
            LunyiPlannerPalette.fillRoundedRectF(g, boxX - 1.3F, rowY - 1.3F, boxW + 2.6F, 24.6F, 7.0F,
                    glass ? 0x3338BDF8 : 0x30D97706);
        }
        LunyiPlannerPalette.drawRoundedCardF(g, boxX, rowY, boxW, 22.0F, 6.0F,
                LunyiPlannerPalette.cardSoftBg(),
                exprInput.isFocused() ? LunyiPlannerPalette.borderFocus() : LunyiPlannerPalette.borderOuter());
        exprInput.setX(boxX + 6);
        exprInput.setY(rowY + 7);
        exprInput.setWidth(Math.max(28, boxW - 12));
        exprInput.setHeight(12);
        exprInput.render(g, mouseX, mouseY, partialTick);
        LunyiPlannerPalette.resetRenderState();

        int maxBtnX = boxX + boxW + 4;
        boolean canFillMax = metadataLoaded && (unlimitedCraftable || maxCraftable.signum() > 0);
        boolean maxHov = LunyiPlannerPalette.inRect(mouseX, mouseY, maxBtnX, rowY, maxW, 22);
        LunyiPlannerPalette.drawSoftButton(g, font, maxBtnX, rowY, maxW, 22, "最大", maxHov, false, canFillMax);
        if (canFillMax) {
            clickAreas.add(new ClickArea(maxBtnX, rowY, maxW, 22, () -> {
                if (unlimitedCraftable) {
                    restockMode = false;
                    setExprValue("1e12");
                } else if (restockMode && !infiniteStock && currentStock != null && currentStock.signum() > 0) {
                    HugeCount targetStock = currentStock.add(maxCraftable);
                    setExprValue(QuantityExprParser.formatFull(targetStock).replace(",", ""));
                } else {
                    setExprValue(QuantityExprParser.formatFull(maxCraftable).replace(",", ""));
                }
            }, unlimitedCraftable ? "原料无限，填入 1e12（也可手动输入任意更大科学计数）"
                    : "填入当前库存最大可造数量：" + QuantityExprParser.formatFull(maxCraftable)));
        }

        int rstBtnX = maxBtnX + maxW + 4;
        boolean rstHov = LunyiPlannerPalette.inRect(mouseX, mouseY, rstBtnX, rowY, resetW, 22);
        LunyiPlannerPalette.drawSoftButton(g, font, rstBtnX, rowY, resetW, 22, "重置", rstHov, false, true);
        clickAreas.add(new ClickArea(rstBtnX, rowY, resetW, 22, () -> {
            restockMode = false;
            setExprValue("1");
        }, "重置为 1"));

        // 实时解析结果读数栏
        int resY = leftY + 51;
        LunyiPlannerPalette.drawRoundedCard(g, leftX + 10, resY, leftW - 20, 23, 5,
                parsed.ok() ? (glass ? 0x55103452 : 0xFFFFF4E0) : (glass ? 0x664C1219 : 0xFFFFF5F5),
                parsed.ok() ? (glass ? 0xAA38BDF8 : 0xFFD68D33) : (glass ? 0xCCF87171 : 0xFFDC3D3D));
        if (parsed.ok()) {
            boolean isFluid = targetKey instanceof AEFluidKey;
            String qtyStr = QuantityExprParser.formatFull(netCraft);
            String prefix = effectiveRestock ? "预计补齐：" : "本次合成：";
            String leftTxt = prefix + qtyStr;
            String stackTxt = QuantityExprParser.formatStacks(netCraft, isFluid);
            g.drawString(font, LunyiPlannerPalette.ellipsize(font, leftTxt, leftW - 36 - font.width(stackTxt)),
                    leftX + 16, resY + 7, LunyiPlannerPalette.activeSoftText(), false);
            g.drawString(font, stackTxt, leftX + leftW - 16 - font.width(stackTxt), resY + 7,
                    LunyiPlannerPalette.textSecondary(), false);
        } else {
            g.drawString(font, LunyiPlannerPalette.ellipsize(font, parsed.errorMessage(), leftW - 32),
                    leftX + 16, resY + 7, LunyiPlannerPalette.negativeText(), false);
        }

        leftY += inputCardH + 8;

        // 3. 双页签快捷键盘
        int keypadH = 74;
        LunyiPlannerPalette.drawElevatedCard(g, leftX, leftY, leftW, keypadH, 7,
                LunyiPlannerPalette.cardBg(), LunyiPlannerPalette.borderMain());

        int tabBgW = Math.min(leftW - 20, 148);
        LunyiPlannerPalette.drawRoundedCard(g, leftX + 10, leftY + 8, tabBgW, 18, 6,
                LunyiPlannerPalette.wellBg(), LunyiPlannerPalette.borderMain());
        String[][] kTabs = {{"step", "步进增减"}, {"huge", "常用 / 大数"}};
        int kx = leftX + 12;
        int kw1 = (tabBgW - 6) / 2;
        int kw2 = tabBgW - 6 - kw1;
        for (int ti = 0; ti < kTabs.length; ti++) {
            int kw = ti == 0 ? kw1 : kw2;
            boolean act = kTabs[ti][0].equals(keypadTab);
            boolean hov = LunyiPlannerPalette.inRect(mouseX, mouseY, kx, leftY + 10, kw, 14);
            LunyiPlannerPalette.drawSoftButton(g, font, kx, leftY + 10, kw, 14, kTabs[ti][1], hov, act, true);
            String kid = kTabs[ti][0];
            clickAreas.add(new ClickArea(kx, leftY + 10, kw, 14, () -> keypadTab = kid, null));
            kx += kw + 2;
        }

        int gridY = leftY + 32;
        if ("step".equals(keypadTab)) {
            long[] row1 = {1, 10, 64, 512};
            long[] row2 = {-1, -10, -64, 0};
            int cols = 4;
            int btnW = (leftW - 20 - (cols - 1) * 4) / cols;
            for (int i = 0; i < cols; i++) {
                int bx = leftX + 10 + i * (btnW + 4);
                long d1 = row1[i];
                boolean h1 = LunyiPlannerPalette.inRect(mouseX, mouseY, bx, gridY, btnW, 16);
                LunyiPlannerPalette.drawSoftButton(g, font, bx, gridY, btnW, 16, "+" + d1, h1, false, true);
                clickAreas.add(new ClickArea(bx, gridY, btnW, 16, () -> addDelta(d1), null));

                int by2 = gridY + 20;
                boolean h2 = LunyiPlannerPalette.inRect(mouseX, mouseY, bx, by2, btnW, 16);
                if (i < 3) {
                    long d2 = row2[i];
                    LunyiPlannerPalette.drawSoftButton(g, font, bx, by2, btnW, 16, String.valueOf(d2), h2, false, true);
                    clickAreas.add(new ClickArea(bx, by2, btnW, 16, () -> addDelta(d2), null));
                } else {
                    LunyiPlannerPalette.drawSoftButton(g, font, bx, by2, btnW, 16, "×10", h2, false, true);
                    clickAreas.add(new ClickArea(bx, by2, btnW, 16, () -> multiplyCurrent(10L), "将当前数量乘以 10"));
                }
            }
        } else {
            String[] row1 = {"1K", "1M", "1G", "1e12"};
            String[] row2 = {"1e15", "1e18", "1e50", "1e100"};
            int cols = 4;
            int btnW = (leftW - 20 - (cols - 1) * 4) / cols;
            for (int i = 0; i < cols; i++) {
                int bx = leftX + 10 + i * (btnW + 4);
                String s1 = row1[i];
                boolean h1 = LunyiPlannerPalette.inRect(mouseX, mouseY, bx, gridY, btnW, 16);
                LunyiPlannerPalette.drawSoftButton(g, font, bx, gridY, btnW, 16, s1, h1, false, true);
                clickAreas.add(new ClickArea(bx, gridY, btnW, 16, () -> setExprValue(s1), null));

                int by2 = gridY + 20;
                String s2 = row2[i];
                boolean h2 = LunyiPlannerPalette.inRect(mouseX, mouseY, bx, by2, btnW, 16);
                LunyiPlannerPalette.drawSoftButton(g, font, bx, by2, btnW, 16, s2, h2, false, true);
                clickAreas.add(new ClickArea(bx, by2, btnW, 16, () -> setExprValue(s2), null));
            }
        }
        leftY += keypadH;

        // 4. 右侧：规划选项（仅暖白风格保留；液态玻璃风格已移除并统一收纳至「⚙ 设置」页面）
        int bottomContentY = leftY;
        if (showOptionsPanel) {
            int rightY = twoCol ? curY : (leftY + 8);
            int optCardH = Math.max(twoCol ? (leftY - curY) : 156, 156);
            LunyiPlannerPalette.drawElevatedCardF(g, rightX, rightY, rightW, optCardH, 7.0F,
                    LunyiPlannerPalette.cardBg(), LunyiPlannerPalette.borderMain());
            g.drawString(font, "规划选项", rightX + 10, rightY + 9, LunyiPlannerPalette.textPrimary(), false);
            LunyiPlannerPalette.drawHairlineH(g, rightX + 10.0F, rightY + 22.0F, rightX + rightW - 10.0F, LunyiPlannerPalette.borderSoft());

            int oy = rightY + 28;
            g.drawString(font, "执行核心偏好", rightX + 10, oy, LunyiPlannerPalette.textSecondary(), false);
            oy += 12;
            String[][] engines = {{"auto", "自动"}, {"astral", "星渊"}, {"wheelchair", "轮椅"}, {"vanilla", "原版"}};
            int ew = (rightW - 20 - 9) / 4;
            for (int i = 0; i < engines.length; i++) {
                int ex = rightX + 10 + i * (ew + 3);
                boolean act = engines[i][0].equals(ClientSettings.plannerEnginePref);
                boolean hov = LunyiPlannerPalette.inRect(mouseX, mouseY, ex, oy, ew, 17);
                LunyiPlannerPalette.drawSoftButton(g, font, ex, oy, ew, 17, engines[i][1], hov, act, true);
                String eid = engines[i][0];
                clickAreas.add(new ClickArea(ex, oy, ew, 17, () -> {
                    ClientSettings.plannerEnginePref = eid;
                    ClientSettings.save();
                }, null));
            }
            oy += 24;

            g.drawString(font, "缺料时处理方式", rightX + 10, oy, LunyiPlannerPalette.textSecondary(), false);
            oy += 12;
            int mw = (rightW - 24) / 2;
            boolean mReport = !"craft_less".equals(ClientSettings.plannerMissingStrategy);
            boolean hRep = LunyiPlannerPalette.inRect(mouseX, mouseY, rightX + 10, oy, mw, 17);
            boolean hLess = LunyiPlannerPalette.inRect(mouseX, mouseY, rightX + 14 + mw, oy, mw, 17);
            LunyiPlannerPalette.drawSoftButton(g, font, rightX + 10, oy, mw, 17, "标红缺料", hRep, mReport, true);
            LunyiPlannerPalette.drawSoftButton(g, font, rightX + 14 + mw, oy, mw, 17, "自动降额", hLess, !mReport, true);
            clickAreas.add(new ClickArea(rightX + 10, oy, mw, 17, () -> {
                ClientSettings.plannerMissingStrategy = "report";
                ClientSettings.save();
            }, "材料不足时标红提示并支持一键加 JEI 书签"));
            clickAreas.add(new ClickArea(rightX + 14 + mw, oy, mw, 17, () -> {
                ClientSettings.plannerMissingStrategy = "craft_less";
                ClientSettings.save();
            }, "材料不足时自动按最大可造数量降额"));
            oy += 24;

            g.drawString(font, "基础原料安全保留", rightX + 10, oy, LunyiPlannerPalette.textSecondary(), false);
            oy += 12;
            String[][] resModes = {{"none", "无"}, {"fixed", "1组"}, {"percent", "10%"}, {"global", "全局"}};
            int rw = (rightW - 20 - 9) / 4;
            for (int i = 0; i < resModes.length; i++) {
                int rx = rightX + 10 + i * (rw + 3);
                boolean act = resModes[i][0].equals(ClientSettings.plannerReserveMode);
                boolean hov = LunyiPlannerPalette.inRect(mouseX, mouseY, rx, oy, rw, 17);
                LunyiPlannerPalette.drawSoftButton(g, font, rx, oy, rw, 17, resModes[i][1], hov, act, true);
                String rid = resModes[i][0];
                String rTip = "global".equals(rid)
                        ? ("仅保留已标记的全局保护原料（当前 " + ClientSettings.plannerGlobalReserves.size() + " 项）")
                        : null;
                clickAreas.add(new ClickArea(rx, oy, rw, 17, () -> {
                    ClientSettings.plannerReserveMode = rid;
                    ClientSettings.save();
                    requestMetadata();
                }, rTip));
            }
            oy += 25;

            boolean autoHov = LunyiPlannerPalette.inRect(mouseX, mouseY, rightX + 10, oy, rightW - 20, 16);
            LunyiPlannerPalette.drawCheckbox(g, rightX + 10, oy + 1, ClientSettings.plannerAutoStart, autoHov);
            g.drawString(font, LunyiPlannerPalette.ellipsize(font, "材料齐全时直接下单", rightW - 34),
                    rightX + 26, oy + 3, LunyiPlannerPalette.textPrimary(), false);
            clickAreas.add(new ClickArea(rightX + 10, oy, rightW - 20, 16, () -> {
                ClientSettings.plannerAutoStart = !ClientSettings.plannerAutoStart;
                ClientSettings.save();
            }, "勾选后，材料齐全时点击下一步直接开始合成"));

            bottomContentY = Math.max(leftY, rightY + optCardH);
        }

        int bottomY = bottomContentY + pad;
        contentHeight = (bottomY + scrollY) - y;
        scrollY = Math.clamp(scrollY, 0, Math.max(0, contentHeight - h));

        g.disableScissor();
        LunyiPlannerPalette.drawScrollbar(g, x + w - 7, y + 6, h - 12, contentHeight, h, scrollY);
    }

    private void renderFooter(GuiGraphics g, int x, int y, int w, int mouseX, int mouseY) {
        boolean glass = LunyiPlannerPalette.isGlass();
        float bw = LunyiPlannerPalette.borderWidth();
        if (glass) {
            LunyiPlannerPalette.fillGradientF(g, x + bw, y, x + w - bw, y + FOOTER_H - bw,
                    LunyiPlannerPalette.footerBg(), LunyiPlannerPalette.lerpColor(LunyiPlannerPalette.footerBg(), 0xFF040A14, 0.22F));
        } else {
            LunyiPlannerPalette.fillRoundedGradientF(g, x + bw, y, w - bw * 2.0F, FOOTER_H - bw, 7.0F,
                    0xFFFFFCF7, LunyiPlannerPalette.FOOTER_BG);
            LunyiPlannerPalette.fillRectF(g, x + bw, y, x + w - bw, y + 7.0F, 0xFFFFFCF7);
        }
        LunyiPlannerPalette.drawHairlineH(g, x + bw, y, x + w - bw, LunyiPlannerPalette.borderMain());

        int backW = 64;
        boolean backHov = LunyiPlannerPalette.inRect(mouseX, mouseY, x + 10, y + 6, backW, 22);
        LunyiPlannerPalette.drawSoftButton(g, font, x + 10, y + 6, backW, 22, "← 返回", backHov, false, true);
        footerClickAreas.add(new ClickArea(x + 10, y + 6, backW, 22, this::closeOrReturn, null));

        QuantityExprParser.ParseResult parsed = QuantityExprParser.parse(getCurrentExpr());
        boolean canSubmit = parsed.ok() && !waitingForPlan;

        int nextW = 114;
        int nextX = x + w - nextW - 10;
        boolean nextHov = LunyiPlannerPalette.inRect(mouseX, mouseY, nextX, y + 6, nextW, 22);
        String nextLabel = waitingForPlan ? "正在规划…"
                : (ClientSettings.plannerAutoStart ? "直接开始合成 →" : "进入合成规划 →");
        LunyiPlannerPalette.drawPrimaryButton(g, font, nextX, y + 6, nextW, 22, nextLabel, nextHov, canSubmit);
        if (canSubmit) {
            footerClickAreas.add(new ClickArea(nextX, y + 6, nextW, 22, () -> submitPlanRequest(false), "按 Enter 直接确认"));
        }
    }

    private void toggleRestockMode() {
        restockMode = !restockMode;
        String cur = getCurrentExpr().trim();
        if (restockMode && !cur.startsWith("=")) {
            exprInput.setValue("=" + cur);
        } else if (!restockMode && cur.startsWith("=")) {
            exprInput.setValue(cur.substring(1).trim());
        }
    }

    private void setExprValue(String text) {
        String val = restockMode && !text.startsWith("=") ? ("=" + text) : text;
        exprInput.setValue(val);
        rawExpr = val;
    }

    private void addDelta(long delta) {
        HugeCount base = currentParsedOrZero();
        HugeCount next = delta >= 0 ? base.add(delta) : base.subtract(-delta);
        if (next.signum() <= 0) next = HugeCount.ONE;
        setExprValue(QuantityExprParser.formatFull(next).replace(",", ""));
    }

    private void multiplyCurrent(long factor) {
        HugeCount base = currentParsedOrOne();
        HugeCount next = base.multiply(factor);
        setExprValue(QuantityExprParser.formatFull(next).replace(",", ""));
    }

    private HugeCount currentParsedOrZero() {
        var r = QuantityExprParser.parse(getCurrentExpr());
        return r.ok() && r.value() != null ? r.value() : HugeCount.ZERO;
    }

    private HugeCount currentParsedOrOne() {
        var r = QuantityExprParser.parse(getCurrentExpr());
        return r.ok() && r.value() != null && r.value().signum() > 0 ? r.value() : HugeCount.ONE;
    }

    private StockReservePolicy buildCurrentReservePolicy() {
        return StockReservePolicy.of(
                StockReservePolicy.Mode.fromId(ClientSettings.plannerReserveMode),
                64L, 10, ClientSettings.plannerGlobalReserves);
    }

    private void submitPlanRequest(boolean forceAutoStart) {
        if (waitingForPlan) {
            return;
        }
        var parsed = QuantityExprParser.parse(getCurrentExpr());
        if (!parsed.ok() || parsed.value() == null) {
            showToast(parsed.errorMessage() == null ? "请输入合法数量" : parsed.errorMessage(), true);
            return;
        }
        if (minecraft == null || minecraft.getConnection() == null) {
            showToast("未连接到服务端，无法规划", true);
            return;
        }
        waitingForPlan = true;
        StockReservePolicy policy = buildCurrentReservePolicy();
        boolean effectiveRestock = restockMode || parsed.restockMode();
        boolean autoStart = forceAutoStart || ClientSettings.plannerAutoStart;
        PacketDistributor.sendToServer(new RequestLunyiPlanPayload(
                targetKey,
                parsed.value(),
                effectiveRestock,
                "craft_less".equals(ClientSettings.plannerMissingStrategy),
                policy.mode().id(),
                policy.fixedAmount(),
                policy.percent(),
                policy.globalReserves(),
                ClientSettings.plannerEnginePref,
                autoStart
        ));
    }

    private void closeOrReturn() {
        if (minecraft != null) {
            if (returnScreen != null) {
                minecraft.setScreen(returnScreen);
            } else if (minecraft.player != null
                    && minecraft.getConnection() != null
                    && minecraft.player.containerMenu instanceof appeng.menu.ISubMenu) {
                PacketDistributor.sendToServer(appeng.core.network.serverbound.SwitchGuisPacket.returnToParentMenu());
            } else {
                closeBackToGame();
            }
        }
    }

    private @Nullable String findHoveredTooltip(int mx, int my) {
        for (ClickArea a : headerClickAreas) {
            if (a.tooltip() != null && LunyiPlannerPalette.inRect(mx, my, a.x(), a.y(), a.w(), a.h())) return a.tooltip();
        }
        for (ClickArea a : footerClickAreas) {
            if (a.tooltip() != null && LunyiPlannerPalette.inRect(mx, my, a.x(), a.y(), a.w(), a.h())) return a.tooltip();
        }
        for (ClickArea a : clickAreas) {
            if (a.tooltip() != null && LunyiPlannerPalette.inRect(mx, my, a.x(), a.y(), a.w(), a.h())) return a.tooltip();
        }
        return null;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            for (ClickArea a : headerClickAreas) {
                if (LunyiPlannerPalette.inRect(mouseX, mouseY, a.x(), a.y(), a.w(), a.h())) {
                    a.action().run();
                    return true;
                }
            }
            for (ClickArea a : footerClickAreas) {
                if (LunyiPlannerPalette.inRect(mouseX, mouseY, a.x(), a.y(), a.w(), a.h())) {
                    a.action().run();
                    return true;
                }
            }
        }
        if (resizer.mouseClicked(mouseX, mouseY, button)) return true;
        if (!LunyiPlannerPalette.inRect(mouseX, mouseY, resizer.left(), resizer.top(), resizer.width(), resizer.height())) {
            if (exprInput != null) exprInput.setFocused(false);
            return super.mouseClicked(mouseX, mouseY, button);
        }
        if (button == 0) {
            int bodyY = resizer.top() + HEADER_H;
            int bodyH = resizer.height() - HEADER_H - FOOTER_H;
            if (mouseY >= bodyY && mouseY <= bodyY + bodyH) {
                if (exprInput.mouseClicked(mouseX, mouseY, button)) {
                    setFocused(exprInput);
                    exprInput.setFocused(true);
                    return true;
                }
                for (ClickArea a : clickAreas) {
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
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
        if (resizer.mouseDragged(mouseX, mouseY)) return true;
        return super.mouseDragged(mouseX, mouseY, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (resizer.mouseReleased()) return true;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollYDelta) {
        int bodyY = resizer.top() + HEADER_H;
        int bodyH = resizer.height() - HEADER_H - FOOTER_H;
        if (LunyiPlannerPalette.inRect(mouseX, mouseY, resizer.left(), bodyY, resizer.width(), bodyH)
                && contentHeight > bodyH) {
            this.scrollY = Math.clamp(this.scrollY - (int) (scrollYDelta * 18), 0, contentHeight - bodyH);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollYDelta);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            closeBackToGame();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            submitPlanRequest(hasShiftDown());
            return true;
        }
        if (exprInput.keyPressed(keyCode, scanCode, modifiers)) {
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        if (exprInput.charTyped(codePoint, modifiers)) {
            return true;
        }
        return super.charTyped(codePoint, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
