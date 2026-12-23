package com.dianzhong.lunyi.client.planner;

import appeng.api.stacks.AEKey;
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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 轮椅规划器 · Page 2：合成树、物料清单与诊断确认页（高对比 JEI 协同版）。
 * <p>
 * 默认开启 JEI 左右留边模式，左侧可见 JEI 书签、右侧可见 JEI 物品/配方列表；
 * 出现缺失/异常材料时自动展示快捷操作条，支持一键全部加 JEI 书签、一键清理缺料书签、逐项定位缺料与复制缺料清单。
 */
public final class LunyiPlannerScreen extends Screen {
    private static final int HEADER_H = 32;
    private static final int SUMMARY_H = 28;
    private static final int MISSING_BAR_H = 24;
    private static final int FOOTER_H = 34;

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
        this.diagView = new LoopsDiagnosticsView(snapshot, this::selectNode, this::locateNodeInTree, msg -> showToast(msg, false));
        this.inspector = new NodeInspectorPanel(
                () -> selectNode(null),
                this::requestReplan,
                this::locateNodeInTree,
                msg -> showToast(msg, false)
        );
    }

    public Rect2i getPanelBounds() {
        return new Rect2i(resizer.left(), resizer.top(), resizer.width(), resizer.height());
    }

    /** 供 JEI {@code IScreenHandler#getClickableIngredientUnderMouse} 查询当前鼠标悬停的物品/流体。 */
    public @Nullable PlannerJeiBridge.HoveredKeyBounds getHoveredKeyForJei(double mouseX, double mouseY) {
        if ("tree".equals(activeTab) && searchBox != null && searchBox.isFocused()) {
            return null;
        }
        int mx = (int) Math.round(mouseX);
        int my = (int) Math.round(mouseY);
        int x = resizer.left();
        int y = resizer.top();
        int w = resizer.width();
        int h = resizer.height();
        if (!LunyiPlannerPalette.inRect(mx, my, x, y, w, h)) {
            return null;
        }
        int bodyY = computeBodyY(y);
        int bodyH = computeBodyH(h);
        int drawerW = computeDrawerWidth(w);
        int contentW = Math.max(120, w - 2 - drawerW);

        if (inspector.isVisible()
                && LunyiPlannerPalette.inRect(mx, my, x + 1 + contentW, bodyY, w - 2 - contentW, bodyH)) {
            return inspector.hoveredKeyBounds(mx, my);
        }
        return switch (activeTab) {
            case "matrix" -> matrixView.hoveredKeyBounds(mx, my, x + 1, bodyY, contentW, bodyH);
            case "diag" -> diagView.hoveredKeyBounds(mx, my, x + 1, bodyY, contentW, bodyH);
            default -> treeCanvas.hoveredKeyBounds(mx, my, x + 1, bodyY, contentW, bodyH);
        };
    }

    public void acceptSnapshot(CraftTreeSnapshot next) {
        this.snapshot = next;
        this.submitting = false;
        this.selectedCpuId = pickInitialCpu(next);
        this.treeCanvas.setSnapshot(next);
        int bodyH = computeBodyH(resizer.height());
        this.treeCanvas.resetView(Math.max(180, resizer.width() - 4), Math.max(120, bodyH - treeCanvas.toolbarHeight()));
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

    /** 开始合成或无需合成后切回原终端界面（而非直接退出到游戏主画面）。 */
    public void returnToTerminal() {
        if (minecraft == null) return;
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
        // 仅首次初始化时重置视角；从 JEI 配方页返回时保留原缩放与视角位置
        if (!treeCanvas.isViewInitialized()) {
            int bodyH = computeBodyH(resizer.height());
            treeCanvas.resetView(Math.max(180, resizer.width() - 4), Math.max(120, bodyH - treeCanvas.toolbarHeight()));
        }
    }

    private boolean hasMissingBar() {
        return countIssues() > 0;
    }

    private int computeBodyY(int windowY) {
        return windowY + HEADER_H + SUMMARY_H + (hasMissingBar() ? MISSING_BAR_H : 0);
    }

    private int computeBodyH(int windowH) {
        return Math.max(72, windowH - HEADER_H - SUMMARY_H - (hasMissingBar() ? MISSING_BAR_H : 0) - FOOTER_H);
    }

    private int computeDrawerWidth(int windowW) {
        return inspector.isVisible() ? Math.min(206, Math.max(148, (int) (windowW * 0.40F))) : 0;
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
        if (hasMissingBar()) {
            renderMissingActionBar(g, x, y + HEADER_H + SUMMARY_H, w, mouseX, mouseY);
        }

        int bodyY = computeBodyY(y);
        int bodyH = computeBodyH(h);
        int drawerW = computeDrawerWidth(w);
        int contentW = Math.max(120, w - 2 - drawerW);
        int contentMouseX = inspector.isVisible() && mouseX >= x + 1 + contentW ? -10000 : mouseX;

        switch (activeTab) {
            case "matrix" -> matrixView.render(g, font, x + 1, bodyY, contentW, bodyH, contentMouseX, mouseY);
            case "diag" -> diagView.render(g, font, x + 1, bodyY, contentW, bodyH, contentMouseX, mouseY);
            default -> {
                int searchW = Math.min(104, Math.max(60, contentW / 5));
                int sx = x + 7;
                int sy = bodyY + 5;
                treeCanvas.render(g, font, x + 1, bodyY, contentW, bodyH, sx + searchW, contentMouseX, mouseY);
                if (searchBox.isFocused()) {
                    LunyiPlannerPalette.fillRoundedRectF(g, sx - 1.2F, sy - 1.2F, searchW + 2.4F, 18.4F, 6.2F, 0x33D97706);
                }
                LunyiPlannerPalette.drawRoundedCardF(g, sx, sy, searchW, 16.0F, 5.0F, LunyiPlannerPalette.CARD_BG,
                        searchBox.isFocused() ? LunyiPlannerPalette.BORDER_FOCUS : LunyiPlannerPalette.BORDER_OUTER);
                searchBox.setX(sx + 5);
                searchBox.setY(sy + 4);
                searchBox.setWidth(searchW - 10);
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
            int tw = Math.min(w - 24, font.width(toastText) + 20);
            int tx = x + (w - tw) / 2;
            int ty = y + h - FOOTER_H - 22;
            LunyiPlannerPalette.drawRoundedCard(g, tx, ty, tw, 18, 8,
                    toastError ? 0xFFFEE2E2 : 0xFF1F2937,
                    toastError ? 0xFFDC3D3D : 0xFFE88422);
            g.drawString(font, LunyiPlannerPalette.ellipsize(font, toastText, tw - 12),
                    tx + 6, ty + 5, toastError ? 0xFFA61B1B : 0xFFFFF8EE, false);
            g.pose().popPose();
        }

        String tip = findHoveredTooltip(mouseX, mouseY);
        if (tip != null && !tip.isBlank()) {
            LunyiPlannerPalette.drawHoverTooltip(g, font, mouseX, mouseY, Component.literal(tip));
        }
    }

    private void renderHeader(GuiGraphics g, int x, int y, int w, int mouseX, int mouseY) {
        LunyiPlannerPalette.drawDarkHeader(g, x, y, w, HEADER_H);

        LunyiPlannerPalette.drawWarmEmblem(g, x + 9, y + 7, 18);
        String targetName = snapshot.targetKey().getDisplayName().getString();
        String qtyStr = QuantityExprParser.formatCompact(snapshot.netCraftAmount());
        String title = targetName + " × " + qtyStr;

        // 右侧：关闭按钮
        int rx = x + w - 25;
        boolean closeHov = LunyiPlannerPalette.inRect(mouseX, mouseY, rx, y + 7, 18, 18);
        LunyiPlannerPalette.drawHeaderButton(g, font, rx, y + 7, 18, 18, "✕", closeHov, false);
        clickAreas.add(new Area(rx, y + 7, 18, 18, this::closeBackToGame, "关闭 (Esc)"));

        // JEI 左右留边切换按钮
        int rightBound = rx - 5;
        if (PlannerJeiBridge.isAvailable()) {
            boolean jeiMarginOn = ClientSettings.plannerJeiMargins;
            String jLbl = jeiMarginOn ? "JEI 留边" : "宽屏";
            int jw = font.width(jLbl) + 12;
            int jx = rightBound - jw;
            if (jx > x + 135) {
                boolean jHov = LunyiPlannerPalette.inRect(mouseX, mouseY, jx, y + 7, jw, 18);
                LunyiPlannerPalette.drawHeaderButton(g, font, jx, y + 7, jw, 18, jLbl, jHov, jeiMarginOn);
                clickAreas.add(new Area(jx, y + 7, jw, 18, () -> {
                    resizer.toggleJeiMargins();
                    int bh = computeBodyH(resizer.height());
                    treeCanvas.resetView(Math.max(160, resizer.width() - 4), Math.max(120, bh - treeCanvas.toolbarHeight()));
                    showToast(ClientSettings.plannerJeiMargins
                            ? "已开启 JEI 留边（左右可见书签与配方）"
                            : "已切换为宽屏模式（点击可恢复 JEI 留边）", false);
                }, jeiMarginOn
                        ? "当前已为左侧 JEI 书签与右侧 JEI 列表留出边距（点击切换宽屏）"
                        : "点击恢复 JEI 左右留边，便于同时查看 JEI 书签与物品列表"));
                rightBound = jx - 5;
            }
        }

        // 在线主机胶囊（宽窗时展示）
        int hostW = font.width(snapshot.hostLabel()) + 16;
        int hx = rightBound - hostW;
        if (hx > x + 195) {
            LunyiPlannerPalette.drawRoundedCardF(g, hx, y + 9, hostW, 14.0F, 7.0F, 0xFF1F3D2D, 0xFF3E8E63);
            LunyiPlannerPalette.fillCircle(g, hx + 7.0F, y + 16.0F, 2.3F, 0xFF4ADE80);
            g.drawString(font, snapshot.hostLabel(), hx + 12, y + 12, 0xFFD1FAE5, false);
            rightBound = hx - 6;
        }

        int maxTitleW = Math.max(60, rightBound - (x + 33));
        g.drawString(font, LunyiPlannerPalette.ellipsize(font, title, maxTitleW),
                x + 32, y + 12, LunyiPlannerPalette.HEADER_TEXT, false);
    }

    private void renderSummaryAndTabs(GuiGraphics g, int x, int y, int w, int mouseX, int mouseY) {
        float borderW = LunyiPlannerPalette.borderWidth();
        LunyiPlannerPalette.fillGradientF(g, x + borderW, y, x + w - borderW, y + SUMMARY_H,
                0xFFFFFEFA, LunyiPlannerPalette.SUMMARY_BG);
        LunyiPlannerPalette.drawHairlineH(g, x + borderW, y + SUMMARY_H - LunyiPlannerPalette.hairlineWidth(),
                x + w - borderW, LunyiPlannerPalette.BORDER_MAIN);

        int issueCount = countIssues();
        String statusText = snapshot.readyToStart() ? "✓ 可立即下单" : ("⚠ 缺料/异常 " + issueCount + " 项");
        int sx = x + 8;
        sx += LunyiPlannerPalette.drawPill(g, font, sx, y + 7, statusText,
                snapshot.readyToStart() ? 0xFFD5F5E3 : 0xFFFCD8D8,
                snapshot.readyToStart() ? 0xFF399E6B : 0xFFDC3D3D,
                snapshot.readyToStart() ? 0xFF145E39 : 0xFFA61B1B) + 6;

        String timeMs = String.format(java.util.Locale.ROOT, "%.1fms", snapshot.computeTimeMicros() / 1000.0);

        // 右侧圆角分段导航（合成树 / 物料清单 / 问题）
        String[][] tabs = {
                {"tree", "合成树"},
                {"matrix", "物料清单"},
                {"diag", issueCount > 0 ? ("问题(" + issueCount + ")") : "诊断"}
        };
        int totalTabW = 4;
        for (String[] t : tabs) totalTabW += font.width(t[1]) + 12;
        int tx = x + w - totalTabW - 8;

        if (tx - sx > 78) {
            String meta = snapshot.nodes().size() + " 节点 · " + timeMs;
            g.drawString(font, LunyiPlannerPalette.ellipsize(font, meta, tx - sx - 6),
                    sx, y + 10, LunyiPlannerPalette.TEXT_MUTED, false);
        }

        LunyiPlannerPalette.drawRoundedCard(g, tx, y + 4, totalTabW, 20, 6,
                LunyiPlannerPalette.WELL_BG, LunyiPlannerPalette.BORDER_MAIN);
        int cx = tx + 2;
        for (String[] t : tabs) {
            int bw = font.width(t[1]) + 10;
            boolean act = t[0].equals(activeTab);
            boolean hov = LunyiPlannerPalette.inRect(mouseX, mouseY, cx, y + 6, bw, 16);
            LunyiPlannerPalette.drawSoftButton(g, font, cx, y + 6, bw, 16, t[1], hov, act, true);
            String tid = t[0];
            clickAreas.add(new Area(cx, y + 6, bw, 16, () -> {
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

    /** 缺失/异常材料专属快捷操作条（一键加 JEI 书签 / 清缺料书签 / 逐个定位缺料 / 复制清单）。 */
    private void renderMissingActionBar(GuiGraphics g, int x, int y, int w, int mouseX, int mouseY) {
        float bw = LunyiPlannerPalette.borderWidth();
        LunyiPlannerPalette.fillGradientF(g, x + bw, y, x + w - bw, y + MISSING_BAR_H, 0xFFFFF4F0, 0xFFFFECE6);
        LunyiPlannerPalette.drawHairlineH(g, x + bw, y + MISSING_BAR_H - LunyiPlannerPalette.hairlineWidth(),
                x + w - bw, 0xFFE5A49B);

        List<TreeNode> issueNodes = collectIssueNodes();
        List<AEKey> issueKeys = new ArrayList<>(issueNodes.size());
        Set<AEKey> unique = new LinkedHashSet<>();
        for (TreeNode n : issueNodes) {
            if (unique.add(n.key())) issueKeys.add(n.key());
        }
        int totalUnique = issueKeys.size();

        int lx = x + 8;
        int rightLimit = x + w - 8;

        if (PlannerJeiBridge.isAvailable() && totalUnique > 0) {
            int alreadyBm = PlannerJeiBridge.countBookmarked(issueKeys);
            boolean allBookmarked = alreadyBm >= totalUnique;
            String addLbl = allBookmarked
                    ? ("✓ 缺料已全在书签 (" + totalUnique + ")")
                    : (alreadyBm > 0
                    ? ("★ 一键加缺料书签 (" + alreadyBm + "/" + totalUnique + ")")
                    : ("★ 一键加缺料书签 (" + totalUnique + ")"));
            int addW = Math.min(rightLimit - lx - 4, font.width(addLbl) + 12);
            boolean addHov = LunyiPlannerPalette.inRect(mouseX, mouseY, lx, y + 4, addW, 16);
            if (allBookmarked) {
                LunyiPlannerPalette.drawTintedButton(g, font, lx, y + 4, addW, 16, addLbl, addHov,
                        0xFFD5F5E3, 0xFFC2EED5, 0xFF399E6B, 0xFF145E39);
            } else {
                LunyiPlannerPalette.drawPrimaryButton(g, font, lx, y + 4, addW, 16, addLbl, addHov, true);
            }
            clickAreas.add(new Area(lx, y + 4, addW, 16, () -> {
                var res = PlannerJeiBridge.bookmarkKeysDetailed(issueKeys);
                if (res.newlyAdded() > 0) {
                    showToast("★ 已新增 " + res.newlyAdded() + " 项缺料到左侧 JEI 书签"
                            + (res.alreadyPresent() > 0 ? "（另有 " + res.alreadyPresent() + " 项已在书签）" : ""), false);
                } else if (res.alreadyPresent() > 0) {
                    showToast("全部 " + res.alreadyPresent() + " 项缺料均已在左侧 JEI 书签中", false);
                } else {
                    showToast("当前 JEI 版本暂不支持自动写入书签", true);
                }
            }, "将全部 " + totalUnique + " 种缺失/异常材料一键加入左侧 JEI 书签并自动展开书签栏"));
            lx += addW + 4;

            if (alreadyBm > 0) {
                String clrLbl = "✕ 清缺料书签";
                int clrW = font.width(clrLbl) + 10;
                if (lx + clrW <= rightLimit) {
                    boolean clrHov = LunyiPlannerPalette.inRect(mouseX, mouseY, lx, y + 4, clrW, 16);
                    LunyiPlannerPalette.drawTintedButton(g, font, lx, y + 4, clrW, 16, clrLbl, clrHov,
                            0xFFFFFFFF, 0xFFFEE2E2, 0xFFDC6868, 0xFFA61B1B);
                    clickAreas.add(new Area(lx, y + 4, clrW, 16, () -> {
                        var res = PlannerJeiBridge.removeBookmarks(issueKeys);
                        showToast(res.removed() > 0
                                ? "已从 JEI 书签清理 " + res.removed() + " 项本次缺料"
                                : "JEI 书签中未找到本次缺料条目", false);
                    }, "从 JEI 书签中一键移出本次规划涉及的缺失材料"));
                    lx += clrW + 4;
                }
            }
        }

        // 右侧便捷操作：定位下一个缺料 + 复制缺料清单
        String copyLbl = "复制清单";
        int copyW = font.width(copyLbl) + 10;
        if (rightLimit - copyW > lx + 4) {
            int cx = rightLimit - copyW;
            boolean copyHov = LunyiPlannerPalette.inRect(mouseX, mouseY, cx, y + 4, copyW, 16);
            LunyiPlannerPalette.drawSoftButton(g, font, cx, y + 4, copyW, 16, copyLbl, copyHov, false, true);
            clickAreas.add(new Area(cx, y + 4, copyW, 16, () -> {
                String text = PlannerJeiBridge.formatMissingChecklist(issueNodes);
                boolean ok = PlannerJeiBridge.copyToClipboard(text);
                showToast(ok ? "已复制 " + totalUnique + " 项缺料清单到剪贴板" : "复制失败", !ok);
            }, "复制全部缺失材料的名称、缺口数量与注册 ID 到剪贴板"));
            rightLimit = cx - 4;
        }

        String locLbl = "定位缺料";
        int locW = font.width(locLbl) + 10;
        if (rightLimit - locW > lx + 4) {
            int locX = rightLimit - locW;
            boolean locHov = LunyiPlannerPalette.inRect(mouseX, mouseY, locX, y + 4, locW, 16);
            LunyiPlannerPalette.drawSoftButton(g, font, locX, y + 4, locW, 16, locLbl, locHov, false, true);
            clickAreas.add(new Area(locX, y + 4, locW, 16, () -> {
                activeTab = "tree";
                TreeNode hit = treeCanvas.focusNextMissingNode();
                if (hit != null) {
                    showToast("已定位缺料：「" + hit.key().getDisplayName().getString() + "」", false);
                }
            }, "在合成树画布中逐个聚焦并选中缺失/异常材料节点"));
        }
    }

    private void renderFooter(GuiGraphics g, int x, int y, int w, int mouseX, int mouseY) {
        float bw = LunyiPlannerPalette.borderWidth();
        LunyiPlannerPalette.fillRoundedGradientF(g, x + bw, y, w - bw * 2.0F, FOOTER_H - bw, 7.0F,
                0xFFFFFCF7, LunyiPlannerPalette.FOOTER_BG);
        LunyiPlannerPalette.fillRectF(g, x + bw, y, x + w - bw, y + 7.0F, 0xFFFFFCF7);
        LunyiPlannerPalette.drawHairlineH(g, x + bw, y, x + w - bw, LunyiPlannerPalette.BORDER_MAIN);

        int lx = x + 8;
        int backW = 58;
        boolean backHov = LunyiPlannerPalette.inRect(mouseX, mouseY, lx, y + 6, backW, 22);
        LunyiPlannerPalette.drawSoftButton(g, font, lx, y + 6, backW, 22, "← 改数量", backHov, false, true);
        clickAreas.add(new Area(lx, y + 6, backW, 22, this::backToAmountScreen, null));
        lx += backW + 4;

        int replanW = 46;
        boolean repHov = LunyiPlannerPalette.inRect(mouseX, mouseY, lx, y + 6, replanW, 22);
        LunyiPlannerPalette.drawSoftButton(g, font, lx, y + 6, replanW, 22, "重算", repHov, false, true);
        clickAreas.add(new Area(lx, y + 6, replanW, 22, this::requestReplan, "按最新库存重新规划"));
        lx += replanW + 5;

        int ctaW = Math.min(116, Math.max(88, w / 4));
        int ctaX = x + w - ctaW - 8;

        CpuOption curCpu = currentCpuOption();
        String cpuTxt = "核心:" + (curCpu != null ? curCpu.displayName() : "自动");
        int cpuMaxW = ctaX - lx - 6;
        int cpuW = Math.min(cpuMaxW, font.width(cpuTxt) + 14);
        if (cpuW >= 54) {
            boolean cpuHov = LunyiPlannerPalette.inRect(mouseX, mouseY, lx, y + 6, cpuW, 22);
            LunyiPlannerPalette.drawSoftButton(g, font, lx, y + 6, cpuW, 22, cpuTxt, cpuHov, false, true);
            clickAreas.add(new Area(lx, y + 6, cpuW, 22, this::cycleCpu,
                    curCpu != null ? ("点击切换执行核心 · " + curCpu.speedHint()) : "点击切换执行核心"));
        }

        boolean canStart = snapshot.readyToStart() && !submitting;
        boolean canReduce = !snapshot.readyToStart() && snapshot.maxCraftableEstimate().signum() > 0 && !submitting;
        boolean ctaHov = LunyiPlannerPalette.inRect(mouseX, mouseY, ctaX, y + 6, ctaW, 22);

        if (canStart) {
            LunyiPlannerPalette.drawPrimaryButton(g, font, ctaX, y + 6, ctaW, 22, "确认并开始合成", ctaHov, true);
            clickAreas.add(new Area(ctaX, y + 6, ctaW, 22, this::submitOrder, "按 Enter 立即提交"));
        } else if (canReduce) {
            String redLbl = "降额至 " + QuantityExprParser.formatCompact(snapshot.maxCraftableEstimate());
            LunyiPlannerPalette.drawPrimaryButton(g, font, ctaX, y + 6, ctaW, 22, redLbl, ctaHov, true);
            clickAreas.add(new Area(ctaX, y + 6, ctaW, 22, this::replanToMaxCraftable, "按当前最大可造数量重新规划"));
        } else {
            LunyiPlannerPalette.drawPrimaryButton(g, font, ctaX, y + 6, ctaW, 22,
                    submitting ? "提交中…" : "材料不足", ctaHov, false);
        }
    }

    private void selectNode(@Nullable TreeNode node) {
        inspector.setNode(node);
        int id = node == null ? -1 : node.nodeId();
        treeCanvas.setSelectedNodeId(id);
        matrixView.setSelectedNodeId(id);
    }

    private void locateNodeInTree(@Nullable TreeNode node) {
        if (node == null) return;
        activeTab = "tree";
        if (searchBox != null) searchBox.setFocused(false);
        selectNode(node);
        if (treeCanvas.focusNode(node.nodeId())) {
            showToast("已在合成树中居中定位「" + node.key().getDisplayName().getString() + "」", false);
        }
    }

    private List<TreeNode> collectIssueNodes() {
        List<TreeNode> list = new ArrayList<>();
        for (TreeNode n : snapshot.nodes()) {
            if (n.status() == NodeStatus.ERROR || n.status() == NodeStatus.MISSING) {
                list.add(n);
            }
        }
        return list;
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
        int x = resizer.left();
        int w = resizer.width();
        int drawerW = computeDrawerWidth(w);
        int contentW = Math.max(120, w - 2 - drawerW);
        if (inspector.isVisible() && mx >= x + 1 + contentW) {
            return null;
        }
        return switch (activeTab) {
            case "matrix" -> matrixView.hoveredTooltip(mx, my);
            case "diag" -> diagView.hoveredTooltip(mx, my);
            default -> treeCanvas.hoveredTooltip(mx, my);
        };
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
        if (!LunyiPlannerPalette.inRect(mouseX, mouseY, x, y, w, h)) {
            if (searchBox != null) searchBox.setFocused(false);
            return super.mouseClicked(mouseX, mouseY, button);
        }

        int bodyY = computeBodyY(y);
        int bodyH = computeBodyH(h);
        int drawerW = computeDrawerWidth(w);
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
        if (!LunyiPlannerPalette.inRect(mouseX, mouseY, x, y, w, h)) {
            return super.mouseScrolled(mouseX, mouseY, scrollX, scrollYDelta);
        }
        int bodyY = computeBodyY(y);
        int bodyH = computeBodyH(h);
        int drawerW = computeDrawerWidth(w);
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
                String disp = target.key().getDisplayName().getString();
                if (PlannerJeiBridge.isBookmarkKey(keyCode, scanCode)) {
                    var res = PlannerJeiBridge.toggleBookmark(target.key());
                    switch (res) {
                        case ADDED -> showToast("★ 已加入 JEI 书签：「" + disp + "」", false);
                        case REMOVED -> showToast("☆ 已从 JEI 书签移出：「" + disp + "」", false);
                        case UNSUPPORTED -> showToast("当前 JEI 版本暂不支持自动修改书签", true);
                    }
                    return true;
                }
                if (PlannerJeiBridge.isRecipeKey(keyCode, scanCode)) {
                    if (!PlannerJeiBridge.showRecipes(target.key())) {
                        showToast("未在 JEI 中找到「" + disp + "」的合成配方", false);
                    }
                    return true;
                }
                if (PlannerJeiBridge.isUsesKey(keyCode, scanCode)) {
                    if (!PlannerJeiBridge.showUses(target.key())) {
                        showToast("未在 JEI 中找到「" + disp + "」的用途", false);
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
        int bodyY = computeBodyY(y);
        int bodyH = computeBodyH(h);
        int drawerW = computeDrawerWidth(w);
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
