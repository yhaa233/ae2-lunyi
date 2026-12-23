package com.dianzhong.lunyi.client.planner;

import com.dianzhong.lunyi.client.ClientSettings;
import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot;
import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot.CpuOption;
import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot.NodeStatus;
import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot.TreeNode;
import com.dianzhong.lunyi.compat.ae2.planner.StockReservePolicy;
import com.dianzhong.lunyi.network.RequestLunyiPlanPayload;
import com.dianzhong.lunyi.network.SubmitLunyiPlanPayload;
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
 * 轮椅规划器 · Page 2：合成树、物料清单与诊断确认页（圆角暖白简化版）。
 */
public final class LunyiPlannerScreen extends Screen {
    private static final int HEADER_H = 34;
    private static final int SUMMARY_H = 30;
    private static final int FOOTER_H = 36;

    private CraftTreeSnapshot snapshot;
    private final String originExpr;
    private final @Nullable Screen returnScreen;
    private final ResizablePanelHelper resizer = new ResizablePanelHelper();

    private final CraftingTreeCanvas treeCanvas;
    private final MaterialMatrixView matrixView;
    private final LoopsDiagnosticsView diagView;
    private final NodeInspectorPanel inspector;

    private EditBox searchBox;
    private String activeTab; // tree | matrix | diag
    private String selectedCpuId = "auto";
    private boolean submitting = false;

    private String toastText = "";
    private boolean toastError = false;
    private long toastExpireMs = 0L;
    private int lastMouseX = -10000;
    private int lastMouseY = -10000;

    private record Area(int x, int y, int w, int h, Runnable action, @Nullable String tooltip) {}
    private final List<Area> clickAreas = new ArrayList<>();

    public LunyiPlannerScreen(CraftTreeSnapshot snapshot, String originExpr, @Nullable Screen returnScreen) {
        super(Component.literal("轮椅规划器 · 合成规划"));
        this.snapshot = snapshot;
        this.originExpr = (originExpr == null || originExpr.isBlank()) ? "1" : originExpr;
        this.returnScreen = returnScreen;
        this.activeTab = sanitizeTab(ClientSettings.plannerDefaultSubTab);
        this.selectedCpuId = pickInitialCpu(snapshot);
        this.treeCanvas = new CraftingTreeCanvas(snapshot, this::selectNode, msg -> showToast(msg, false));
        this.matrixView = new MaterialMatrixView(snapshot, this::selectNode, msg -> showToast(msg, false));
        this.diagView = new LoopsDiagnosticsView(snapshot, this::selectNode, msg -> showToast(msg, false));
        this.inspector = new NodeInspectorPanel(
                () -> selectNode(null),
                this::requestReplan,
                msg -> showToast(msg, false)
        );
    }

    public Rect2i getPanelBounds() {
        return new Rect2i(resizer.left(), resizer.top(), resizer.width(), resizer.height());
    }

    public void acceptSnapshot(CraftTreeSnapshot next) {
        this.snapshot = next;
        this.submitting = false;
        this.selectedCpuId = pickInitialCpu(next);
        this.treeCanvas.setSnapshot(next);
        this.treeCanvas.resetView(Math.max(200, resizer.width() - 20));
        this.matrixView.setSnapshot(next);
        this.diagView.setSnapshot(next);
        this.inspector.setNode(null);
    }

    public void showToast(String text, boolean error) {
        this.toastText = text == null ? "" : text;
        this.toastError = error;
        this.toastExpireMs = Util.getMillis() + 3400L;
        this.submitting = false;
    }

    public void closeBackToGame() {
        if (minecraft != null) {
            if (minecraft.player != null) {
                minecraft.player.closeContainer();
            }
            minecraft.setScreen(null);
        }
    }

    @Override
    protected void init() {
        resizer.init(this.width, this.height);
        String prev = searchBox != null ? searchBox.getValue() : "";
        searchBox = new EditBox(this.font, 0, 0, 108, 14, Component.literal("搜索节点"));
        searchBox.setBordered(false);
        searchBox.setMaxLength(64);
        searchBox.setTextColor(LunyiPlannerPalette.TEXT_PRIMARY);
        searchBox.setHint(Component.literal("搜索物品 / 拼音…"));
        searchBox.setValue(prev);
        searchBox.setResponder(treeCanvas::setSearchQuery);
        addWidget(searchBox);
        treeCanvas.resetView(Math.max(200, resizer.width() - 20));
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.lastMouseX = mouseX;
        this.lastMouseY = mouseY;
        LunyiPlannerPalette.resetRenderState();
        g.fill(0, 0, this.width, this.height, LunyiPlannerPalette.BACKDROP_DIM);
        clickAreas.clear();

        int x = resizer.left();
        int y = resizer.top();
        int w = resizer.width();
        int h = resizer.height();

        LunyiPlannerPalette.drawWindowShell(g, x, y, w, h, resizer.isResizing());
        renderHeader(g, x, y, w, mouseX, mouseY);
        renderSummaryAndTabs(g, x, y + HEADER_H, w, mouseX, mouseY);

        int bodyY = y + HEADER_H + SUMMARY_H;
        int bodyH = Math.max(80, h - HEADER_H - SUMMARY_H - FOOTER_H);
        int drawerW = inspector.isVisible() ? Math.min(220, Math.max(156, (int) (w * 0.36F))) : 0;
        int contentW = Math.max(120, w - 2 - drawerW);
        int contentMouseX = inspector.isVisible() && mouseX >= x + 1 + contentW ? -10000 : mouseX;

        switch (activeTab) {
            case "matrix" -> matrixView.render(g, font, x + 1, bodyY, contentW, bodyH, contentMouseX, mouseY);
            case "diag" -> diagView.render(g, font, x + 1, bodyY, contentW, bodyH, contentMouseX, mouseY);
            default -> {
                int searchW = Math.min(126, Math.max(76, contentW / 4));
                int sx = x + 9;
                int sy = bodyY + 5;
                treeCanvas.render(g, font, x + 1, bodyY, contentW, bodyH, sx + searchW, contentMouseX, mouseY);
                LunyiPlannerPalette.drawRoundedCard(g, sx, sy, searchW, 16, 5, LunyiPlannerPalette.CARD_BG,
                        searchBox.isFocused() ? LunyiPlannerPalette.BORDER_FOCUS : LunyiPlannerPalette.BORDER_MAIN);
                searchBox.setX(sx + 6);
                searchBox.setY(sy + 4);
                searchBox.setWidth(searchW - 12);
                searchBox.setHeight(11);
                searchBox.render(g, contentMouseX, mouseY, partialTick);
                LunyiPlannerPalette.resetRenderState();
            }
        }

        if (inspector.isVisible()) {
            g.pose().pushPose();
            g.pose().translate(0.0F, 0.0F, 200.0F);
            inspector.render(g, font, x + 1 + contentW, bodyY, w - 2 - contentW, bodyH, mouseX, mouseY);
            g.pose().popPose();
            LunyiPlannerPalette.resetRenderState();
        }

        renderFooter(g, x, y + h - FOOTER_H, w, mouseX, mouseY);
        resizer.drawCornerGrip(g, mouseX, mouseY);

        if (!toastText.isEmpty() && Util.getMillis() < toastExpireMs) {
            g.pose().pushPose();
            g.pose().translate(0.0F, 0.0F, 360.0F);
            int tw = Math.min(w - 28, font.width(toastText) + 22);
            int tx = x + (w - tw) / 2;
            int ty = y + h - FOOTER_H - 22;
            LunyiPlannerPalette.drawRoundedCard(g, tx, ty, tw, 18, 8,
                    toastError ? 0xFFFEE2E2 : 0xFFDCFCE7,
                    toastError ? 0xFFF5A9A2 : 0xFF8BD3AB);
            g.drawString(font, LunyiPlannerPalette.ellipsize(font, toastText, tw - 12),
                    tx + 6, ty + 5, toastError ? 0xFFC0392B : 0xFF1D7A4E, false);
            g.pose().popPose();
        }

        String tip = findHoveredTooltip(mouseX, mouseY);
        if (tip != null && !tip.isBlank()) {
            LunyiPlannerPalette.drawHoverTooltip(g, font, mouseX, mouseY, Component.literal(tip));
        }
    }

    private void renderHeader(GuiGraphics g, int x, int y, int w, int mouseX, int mouseY) {
        LunyiPlannerPalette.fillRoundedRect(g, x + 1, y + 1, w - 2, HEADER_H - 1, 7, LunyiPlannerPalette.HEADER_BG);
        g.fill(x + 1, y + HEADER_H - 6, x + w - 1, y + HEADER_H, LunyiPlannerPalette.HEADER_BG);
        g.fill(x + 1, y + HEADER_H - 1, x + w - 1, y + HEADER_H, LunyiPlannerPalette.BORDER_SOFT);

        LunyiPlannerPalette.drawWarmEmblem(g, x + 10, y + 8, 18);
        String targetName = snapshot.targetKey().getDisplayName().getString();
        String qtyStr = QuantityExprParser.formatCompact(snapshot.netCraftAmount());
        String title = targetName + " × " + qtyStr;

        int rx = x + w - 26;
        boolean closeHov = LunyiPlannerPalette.inRect(mouseX, mouseY, rx, y + 8, 18, 18);
        LunyiPlannerPalette.drawSoftButton(g, font, rx, y + 8, 18, 18, "✕", closeHov, false, true);
        clickAreas.add(new Area(rx, y + 8, 18, 18, this::closeBackToGame, "关闭 (Esc)"));

        int hostW = font.width(snapshot.hostLabel()) + 18;
        int hx = rx - hostW - 6;
        if (hx > x + 180) {
            LunyiPlannerPalette.drawRoundedCard(g, hx, y + 10, hostW, 14, 7, 0xFFEDF9F2, 0xFFBDE6CE);
            LunyiPlannerPalette.fillRoundedRect(g, hx + 6, y + 15, 4, 4, 2, 0xFF2F9E67);
            g.drawString(font, snapshot.hostLabel(), hx + 13, y + 13, 0xFF1D7A4E, false);
        }

        int maxTitleW = Math.max(80, (hx > x + 180 ? hx : rx) - (x + 36) - 8);
        g.drawString(font, LunyiPlannerPalette.ellipsize(font, title, maxTitleW),
                x + 34, y + 13, LunyiPlannerPalette.TEXT_PRIMARY, false);
    }

    private void renderSummaryAndTabs(GuiGraphics g, int x, int y, int w, int mouseX, int mouseY) {
        g.fill(x + 1, y, x + w - 1, y + SUMMARY_H, 0xFFFFFBF4);
        g.fill(x + 1, y + SUMMARY_H - 1, x + w - 1, y + SUMMARY_H, LunyiPlannerPalette.BORDER_SOFT);

        int issueCount = countIssues();
        String statusText = snapshot.readyToStart() ? "✓ 可立即下单" : ("⚠ 缺料/异常 " + issueCount + " 项");
        int sx = x + 10;
        sx += LunyiPlannerPalette.drawPill(g, font, sx, y + 8, statusText,
                snapshot.readyToStart() ? 0xFFDCFCE7 : 0xFFFEE2E2,
                snapshot.readyToStart() ? 0xFFAEDEC2 : 0xFFF5B7B1,
                snapshot.readyToStart() ? 0xFF1D7A4E : 0xFFC0392B) + 6;

        String timeMs = String.format(java.util.Locale.ROOT, "%.1f ms", snapshot.computeTimeMicros() / 1000.0);
        if (w >= 410) {
            String meta = snapshot.nodes().size() + " 节点 · " + timeMs;
            g.drawString(font, meta, sx + 2, y + 11, LunyiPlannerPalette.TEXT_MUTED, false);
        }

        // 右侧圆角分段导航（合成树 / 物料清单 / 问题与循环）
        String[][] tabs = {
                {"tree", "合成树"},
                {"matrix", "物料清单"},
                {"diag", issueCount > 0 ? ("问题 (" + issueCount + ")") : "循环与问题"}
        };
        int totalTabW = 4;
        for (String[] t : tabs) totalTabW += font.width(t[1]) + 14;
        int tx = x + w - totalTabW - 10;
        LunyiPlannerPalette.drawRoundedCard(g, tx, y + 5, totalTabW, 20, 6,
                LunyiPlannerPalette.WELL_BG, LunyiPlannerPalette.BORDER_SOFT);
        int cx = tx + 2;
        for (String[] t : tabs) {
            int bw = font.width(t[1]) + 12;
            boolean act = t[0].equals(activeTab);
            boolean hov = LunyiPlannerPalette.inRect(mouseX, mouseY, cx, y + 7, bw, 16);
            LunyiPlannerPalette.drawSoftButton(g, font, cx, y + 7, bw, 16, t[1], hov, act, true);
            String tid = t[0];
            clickAreas.add(new Area(cx, y + 7, bw, 16, () -> {
                activeTab = tid;
                if (!"tree".equals(tid) && searchBox != null) {
                    searchBox.setFocused(false);
                }
                ClientSettings.plannerDefaultSubTab = tid;
                ClientSettings.save();
            }, null));
            cx += bw + 1;
        }
    }

    private void renderFooter(GuiGraphics g, int x, int y, int w, int mouseX, int mouseY) {
        LunyiPlannerPalette.fillRoundedRect(g, x + 1, y, w - 2, FOOTER_H - 1, 7, LunyiPlannerPalette.FOOTER_BG);
        g.fill(x + 1, y, x + w - 1, y + 7, LunyiPlannerPalette.FOOTER_BG);
        g.fill(x + 1, y, x + w - 1, y + 1, LunyiPlannerPalette.BORDER_SOFT);

        int lx = x + 10;
        // 返回修改数量
        int backW = 62;
        boolean backHov = LunyiPlannerPalette.inRect(mouseX, mouseY, lx, y + 7, backW, 22);
        LunyiPlannerPalette.drawSoftButton(g, font, lx, y + 7, backW, 22, "← 改数量", backHov, false, true);
        clickAreas.add(new Area(lx, y + 7, backW, 22, this::backToAmountScreen, null));
        lx += backW + 5;

        // 重新计算
        int replanW = 54;
        boolean repHov = LunyiPlannerPalette.inRect(mouseX, mouseY, lx, y + 7, replanW, 22);
        LunyiPlannerPalette.drawSoftButton(g, font, lx, y + 7, replanW, 22, "重算", repHov, false, true);
        clickAreas.add(new Area(lx, y + 7, replanW, 22, this::requestReplan, "按最新库存重新规划"));
        lx += replanW + 6;

        // CPU 核心切换胶囊
        CpuOption curCpu = currentCpuOption();
        String cpuTxt = "核心：" + (curCpu != null ? curCpu.displayName() : "自动");
        int cpuMaxW = Math.max(76, w - (lx - x) - 138);
        int cpuW = Math.min(cpuMaxW, font.width(cpuTxt) + 18);
        if (cpuW >= 68) {
            boolean cpuHov = LunyiPlannerPalette.inRect(mouseX, mouseY, lx, y + 7, cpuW, 22);
            LunyiPlannerPalette.drawSoftButton(g, font, lx, y + 7, cpuW, 22, cpuTxt, cpuHov, false, true);
            clickAreas.add(new Area(lx, y + 7, cpuW, 22, this::cycleCpu,
                    curCpu != null ? ("点击切换执行核心 · " + curCpu.speedHint()) : "点击切换执行核心"));
        }

        // 右侧：主 CTA 按钮
        int ctaW = 114;
        int ctaX = x + w - ctaW - 12;
        boolean canStart = snapshot.readyToStart() && !submitting;
        boolean canReduce = !snapshot.readyToStart() && snapshot.maxCraftableEstimate().signum() > 0 && !submitting;
        boolean ctaHov = LunyiPlannerPalette.inRect(mouseX, mouseY, ctaX, y + 7, ctaW, 22);

        if (canStart) {
            LunyiPlannerPalette.drawPrimaryButton(g, font, ctaX, y + 7, ctaW, 22, "确认并开始合成", ctaHov, true);
            clickAreas.add(new Area(ctaX, y + 7, ctaW, 22, this::submitOrder, "按 Enter 立即提交"));
        } else if (canReduce) {
            String redLbl = "降额至 " + QuantityExprParser.formatCompact(snapshot.maxCraftableEstimate());
            LunyiPlannerPalette.drawPrimaryButton(g, font, ctaX, y + 7, ctaW, 22, redLbl, ctaHov, true);
            clickAreas.add(new Area(ctaX, y + 7, ctaW, 22, this::replanToMaxCraftable, "按当前最大可造数量重新规划"));
        } else {
            LunyiPlannerPalette.drawPrimaryButton(g, font, ctaX, y + 7, ctaW, 22,
                    submitting ? "提交中…" : "材料不足", ctaHov, false);
        }
    }

    private void selectNode(@Nullable TreeNode node) {
        inspector.setNode(node);
        int id = node == null ? -1 : node.nodeId();
        treeCanvas.setSelectedNodeId(id);
        matrixView.setSelectedNodeId(id);
    }

    private int countIssues() {
        int c = 0;
        for (TreeNode n : snapshot.nodes()) {
            if (n.status() == NodeStatus.MISSING || n.status() == NodeStatus.ERROR) c++;
        }
        return c;
    }

    private @Nullable CpuOption currentCpuOption() {
        if (snapshot.cpuOptions().isEmpty()) return null;
        for (CpuOption c : snapshot.cpuOptions()) {
            if (c.cpuId().equals(selectedCpuId)) return c;
        }
        return snapshot.cpuOptions().get(0);
    }

    private void cycleCpu() {
        List<CpuOption> list = snapshot.cpuOptions();
        if (list.isEmpty()) return;
        int idx = 0;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).cpuId().equals(selectedCpuId)) {
                idx = i;
                break;
            }
        }
        selectedCpuId = list.get((idx + 1) % list.size()).cpuId();
    }

    private void backToAmountScreen() {
        if (minecraft != null) {
            minecraft.setScreen(new LunyiAmountScreen(snapshot.targetKey(), originExpr, returnScreen));
        }
    }

    private void requestReplan() {
        if (minecraft == null || minecraft.getConnection() == null) return;
        StockReservePolicy policy = StockReservePolicy.of(
                StockReservePolicy.Mode.fromId(ClientSettings.plannerReserveMode),
                64L, 10, ClientSettings.plannerGlobalReserves);
        PacketDistributor.sendToServer(new RequestLunyiPlanPayload(
                snapshot.targetKey(),
                snapshot.netCraftAmount(),
                false,
                "craft_less".equals(ClientSettings.plannerMissingStrategy),
                policy.mode().id(),
                policy.fixedAmount(),
                policy.percent(),
                policy.globalReserves(),
                ClientSettings.plannerEnginePref,
                false
        ));
    }

    private void replanToMaxCraftable() {
        if (minecraft == null || minecraft.getConnection() == null) return;
        StockReservePolicy policy = StockReservePolicy.of(
                StockReservePolicy.Mode.fromId(ClientSettings.plannerReserveMode),
                64L, 10, ClientSettings.plannerGlobalReserves);
        PacketDistributor.sendToServer(new RequestLunyiPlanPayload(
                snapshot.targetKey(),
                snapshot.maxCraftableEstimate(),
                false,
                false,
                policy.mode().id(),
                policy.fixedAmount(),
                policy.percent(),
                policy.globalReserves(),
                ClientSettings.plannerEnginePref,
                false
        ));
    }

    private void submitOrder() {
        if (!snapshot.readyToStart() || submitting || minecraft == null || minecraft.getConnection() == null) return;
        submitting = true;
        PacketDistributor.sendToServer(new SubmitLunyiPlanPayload(snapshot.planId(), selectedCpuId));
    }

    private static String pickInitialCpu(CraftTreeSnapshot snap) {
        String pref = ClientSettings.plannerEnginePref;
        for (CpuOption c : snap.cpuOptions()) {
            if (!c.busy() && c.kind().equals(pref)) return c.cpuId();
        }
        for (CpuOption c : snap.cpuOptions()) {
            if (!c.busy()) return c.cpuId();
        }
        return snap.cpuOptions().isEmpty() ? "auto" : snap.cpuOptions().get(0).cpuId();
    }

    private static String sanitizeTab(@Nullable String tab) {
        if ("matrix".equals(tab) || "diag".equals(tab)) return tab;
        return "tree";
    }

    private @Nullable String findHoveredTooltip(int mx, int my) {
        for (Area a : clickAreas) {
            if (a.tooltip() != null && LunyiPlannerPalette.inRect(mx, my, a.x(), a.y(), a.w(), a.h())) return a.tooltip();
        }
        if ("tree".equals(activeTab)) {
            int x = resizer.left();
            int w = resizer.width();
            int drawerW = inspector.isVisible() ? Math.min(220, Math.max(156, (int) (w * 0.36F))) : 0;
            int contentW = Math.max(120, w - 2 - drawerW);
            if (!inspector.isVisible() || mx < x + 1 + contentW) {
                return treeCanvas.hoveredTooltip(mx, my);
            }
        }
        return null;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            for (Area a : clickAreas) {
                if (LunyiPlannerPalette.inRect(mouseX, mouseY, a.x(), a.y(), a.w(), a.h())) {
                    a.action().run();
                    return true;
                }
            }
        }
        if (resizer.mouseClicked(mouseX, mouseY, button)) return true;

        int x = resizer.left();
        int y = resizer.top();
        int w = resizer.width();
        int h = resizer.height();
        int bodyY = y + HEADER_H + SUMMARY_H;
        int bodyH = Math.max(80, h - HEADER_H - SUMMARY_H - FOOTER_H);
        int drawerW = inspector.isVisible() ? Math.min(220, Math.max(156, (int) (w * 0.36F))) : 0;
        int contentW = Math.max(120, w - 2 - drawerW);

        if (inspector.isVisible()) {
            if (inspector.mouseClicked(mouseX, mouseY, button, x + 1 + contentW, bodyY, w - 2 - contentW, bodyH)) {
                return true;
            }
        }

        if ("tree".equals(activeTab)) {
            if (searchBox.mouseClicked(mouseX, mouseY, button)) {
                setFocused(searchBox);
                searchBox.setFocused(true);
                return true;
            }
            if (treeCanvas.mouseClicked(mouseX, mouseY, button, x + 1, bodyY, contentW, bodyH)) {
                searchBox.setFocused(false);
                return true;
            }
        } else if ("matrix".equals(activeTab)) {
            if (matrixView.mouseClicked(mouseX, mouseY, button, x + 1, bodyY, contentW, bodyH)) return true;
        } else if ("diag".equals(activeTab)) {
            if (diagView.mouseClicked(mouseX, mouseY, button, x + 1, bodyY, contentW, bodyH)) return true;
        }

        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
        if (resizer.mouseDragged(mouseX, mouseY)) return true;
        if ("tree".equals(activeTab) && treeCanvas.mouseDragged(mouseX, mouseY)) return true;
        return super.mouseDragged(mouseX, mouseY, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (resizer.mouseReleased()) return true;
        if (treeCanvas.mouseReleased()) return true;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollYDelta) {
        int x = resizer.left();
        int y = resizer.top();
        int w = resizer.width();
        int h = resizer.height();
        int bodyY = y + HEADER_H + SUMMARY_H;
        int bodyH = Math.max(80, h - HEADER_H - SUMMARY_H - FOOTER_H);
        int drawerW = inspector.isVisible() ? Math.min(220, Math.max(156, (int) (w * 0.36F))) : 0;
        int contentW = Math.max(120, w - 2 - drawerW);

        if (inspector.isVisible()) {
            if (inspector.mouseScrolled(mouseX, mouseY, scrollYDelta, x + 1 + contentW, bodyY, w - 2 - contentW, bodyH)) {
                return true;
            }
        }
        if ("tree".equals(activeTab) && treeCanvas.mouseScrolled(mouseX, mouseY, scrollYDelta, x + 1, bodyY, contentW, bodyH)) {
            return true;
        }
        if ("matrix".equals(activeTab) && matrixView.mouseScrolled(mouseX, mouseY, scrollYDelta, x + 1, bodyY, contentW, bodyH)) {
            return true;
        }
        if ("diag".equals(activeTab) && diagView.mouseScrolled(mouseX, mouseY, scrollYDelta, x + 1, bodyY, contentW, bodyH)) {
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollYDelta);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (inspector.isVisible()) {
                selectNode(null);
                return true;
            }
            closeBackToGame();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            if (!searchBox.isFocused() && snapshot.readyToStart()) {
                submitOrder();
                return true;
            }
        }
        if ("tree".equals(activeTab) && searchBox.keyPressed(keyCode, scanCode, modifiers)) {
            return true;
        }
        if ((!"tree".equals(activeTab) || !searchBox.isFocused()) && PlannerJeiBridge.isAvailable()) {
            TreeNode target = resolveHoveredOrSelectedNode();
            if (target != null) {
                if (PlannerJeiBridge.isBookmarkKey(keyCode, scanCode)) {
                    int added = PlannerJeiBridge.bookmarkKeys(List.of(target.key()));
                    String disp = target.key().getDisplayName().getString();
                    showToast(added > 0 ? "已为「" + disp + "」加入 JEI 书签" : "当前 JEI 版本暂不支持自动写入书签", added <= 0);
                    return true;
                }
                if (PlannerJeiBridge.isRecipeKey(keyCode, scanCode)) {
                    if (!PlannerJeiBridge.showRecipes(target.key())) {
                        showToast("未在 JEI 中找到「" + target.key().getDisplayName().getString() + "」的合成配方", false);
                    }
                    return true;
                }
                if (PlannerJeiBridge.isUsesKey(keyCode, scanCode)) {
                    if (!PlannerJeiBridge.showUses(target.key())) {
                        showToast("未在 JEI 中找到「" + target.key().getDisplayName().getString() + "」的用途", false);
                    }
                    return true;
                }
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private @Nullable TreeNode resolveHoveredOrSelectedNode() {
        int x = resizer.left();
        int y = resizer.top();
        int w = resizer.width();
        int h = resizer.height();
        int bodyY = y + HEADER_H + SUMMARY_H;
        int bodyH = Math.max(80, h - HEADER_H - SUMMARY_H - FOOTER_H);
        int drawerW = inspector.isVisible() ? Math.min(220, Math.max(156, (int) (w * 0.36F))) : 0;
        int contentW = Math.max(120, w - 2 - drawerW);

        if (inspector.isVisible()
                && LunyiPlannerPalette.inRect(lastMouseX, lastMouseY, x + 1 + contentW, bodyY, w - 2 - contentW, bodyH)) {
            return inspector.getNode();
        }
        TreeNode hovered = switch (activeTab) {
            case "matrix" -> matrixView.hoveredNode(lastMouseX, lastMouseY, x + 1, bodyY, contentW, bodyH);
            case "diag" -> diagView.hoveredNode(lastMouseX, lastMouseY, x + 1, bodyY, contentW, bodyH);
            default -> treeCanvas.hoveredNode(lastMouseX, lastMouseY, x + 1, bodyY, contentW, bodyH);
        };
        return hovered != null ? hovered : inspector.getNode();
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        if ("tree".equals(activeTab) && searchBox.charTyped(codePoint, modifiers)) {
            return true;
        }
        return super.charTyped(codePoint, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
