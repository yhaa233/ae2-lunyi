package com.dianzhong.lunyi.client.planner;

import appeng.api.client.AEKeyRendering;
import appeng.api.stacks.AEKey;
import com.dianzhong.lunyi.client.ClientSettings;
import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot.NodeStatus;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import org.joml.Matrix4f;

/**
 * 高对比度温润陶石 + 深胡桃木顶栏 + 蜂蜜琥珀金 ARGB 色板与高分辨率抗锯齿矢量绘制工具。
 * <p>
 * 全部几何原语（圆角矩形、渐变卡片、细描边、贝塞尔连线、放射弧线、同心环、圆点徽标与复选框）
 * 均直接通过 {@link RenderType#gui()} 以物理像素亚像素浮点精度 + 1px 抗锯齿羽化边缘绘制，
 * 在 1080p / 2K / 4K 及任意 GUI 缩放比例下均呈现细腻无锯齿的高清界面质感，
 * 且完全不依赖原版贴图，避免被第三方 UI 资源包覆盖。
 */
public final class LunyiPlannerPalette {
    private LunyiPlannerPalette() {}

    // 窗口与基础层次（温润细腻层次与高可读边界）
    public static final int BACKDROP_DIM      = 0xA4130F0B;
    public static final int WINDOW_TOP        = 0xFFFFFEFA;
    public static final int WINDOW_BOTTOM     = 0xFFFAF2E4;
    public static final int HEADER_TOP        = 0xFF281D15;
    public static final int HEADER_BOTTOM     = 0xFF3A2B1F;
    public static final int HEADER_BG         = 0xFF32241A;
    public static final int HEADER_BORDER     = 0xFF5B4533;
    public static final int HEADER_TEXT       = 0xFFFFF8EE;
    public static final int HEADER_SUBTEXT    = 0xFFD9C3AC;
    public static final int FOOTER_BG         = 0xFFFFFAF2;
    public static final int SUMMARY_BG        = 0xFFFFFCF7;
    public static final int SUBBAR_BG         = 0xFFF6EEE2;
    public static final int CANVAS_BG         = 0xFFEDE3D6;
    public static final int CANVAS_DOT        = 0xFFC4AE93;
    public static final int CANVAS_GRID_LINE  = 0x168A6E4E;
    public static final int RING_GUIDE        = 0x528A6A4A;
    public static final int CARD_BG           = 0xFFFFFFFF;
    public static final int CARD_SOFT_BG      = 0xFFFFFCF7;
    public static final int WELL_BG           = 0xFFEDE2D3;
    public static final int BORDER_OUTER      = 0xFF9C7F60;
    public static final int BORDER_MAIN       = 0xFFCEB79C;
    public static final int BORDER_SOFT       = 0xFFE0CFC0;
    public static final int BORDER_FOCUS      = 0xFFD97706;
    public static final int SHADOW_OUTER      = 0x343A220C;

    // 强调色（高对比蜂蜜琥珀金）
    public static final int PRIMARY_TOP       = 0xFFEC8A26;
    public static final int PRIMARY_BOTTOM    = 0xFFC55710;
    public static final int PRIMARY_HOVER_TOP = 0xFFF69A38;
    public static final int PRIMARY_HOVER_BOT = 0xFFD46318;
    public static final int DISABLED_BG       = 0xFFE3D8CA;
    public static final int DISABLED_TEXT     = 0xFF7D6D5E;
    public static final int ACTIVE_PILL_BG    = 0xFFD97706;
    public static final int ACTIVE_PILL_TOP   = 0xFFE8861A;
    public static final int ACTIVE_PILL_BOT   = 0xFFC46208;
    public static final int ACTIVE_PILL_TEXT  = 0xFFFFFFFF;
    public static final int ACTIVE_SOFT_BG    = 0xFFFFEDD2;
    public static final int ACTIVE_SOFT_TEXT  = 0xFF8C3F05;
    public static final int HOVER_SOFT_BG     = 0xFFFCECD6;
    public static final int BOOKMARK_GOLD     = 0xFFD97706;
    public static final int BOOKMARK_GOLD_BG  = 0xFFFEF0C7;

    // 文字色阶（WCAG AA/AAA 高可读深焙咖色）
    public static final int TEXT_PRIMARY      = 0xFF1E150E;
    public static final int TEXT_SECONDARY    = 0xFF473729;
    public static final int TEXT_MUTED        = 0xFF6B5644;
    public static final int TEXT_WHITE        = 0xFFFFFFFF;

    // 七大节点状态色（边框 / 卡片底 / 徽章底 / 徽章文字 / 连线 / 左侧强调条 / 是否脉冲虚线）
    public record StatusColors(int border, int cardBg, int badgeBg, int text, int edge, int accent, boolean animated) {}

    public static final StatusColors ST_CRAFT    = new StatusColors(0xFFD68D33, 0xFFFFFFFF, 0xFFFEF0D4, 0xFF964206, 0xFFC87216, 0xFFE0821B, false);
    public static final StatusColors ST_STOCK    = new StatusColors(0xFF399E6B, 0xFFF4FCF7, 0xFFD5F5E3, 0xFF145E39, 0xFF288B59, 0xFF228B57, false);
    public static final StatusColors ST_MISSING  = new StatusColors(0xFFDC3D3D, 0xFFFFF5F5, 0xFFFCD8D8, 0xFFA61B1B, 0xFFD43030, 0xFFD92D20, true);
    public static final StatusColors ST_INFINITE = new StatusColors(0xFF128BA3, 0xFFF0FBFC, 0xFFD1F2F7, 0xFF0A5B6B, 0xFF0E8299, 0xFF0E8FA6, false);
    public static final StatusColors ST_CYCLE    = new StatusColors(0xFFA83E78, 0xFFFDF3F8, 0xFFF9D8EA, 0xFF781F50, 0xFF9C326C, 0xFF9E2B6B, true);
    public static final StatusColors ST_CATALYST = new StatusColors(0xFFB88812, 0xFFFFFCEB, 0xFFFDF0B5, 0xFF7D5904, 0xFFA67809, 0xFFB8860B, false);
    public static final StatusColors ST_ERROR    = new StatusColors(0xFFDC4D12, 0xFFFFF5EE, 0xFFFFDFC7, 0xFF9C2E06, 0xFFD9480F, 0xFFE0480D, true);

    // 液态玻璃 · 直角极简 主题语义色（透亮冷蓝玻璃底 + 清晰霓虹冰晶描边 + 高可读冷白/亮色文字）
    public static final StatusColors GL_CRAFT    = new StatusColors(0xAA38BDF8, 0x6210283B, 0x55124B6E, 0xFF7DD3FC, 0xCC38BDF8, 0xFF38BDF8, false);
    public static final StatusColors GL_STOCK    = new StatusColors(0xAA34D399, 0x5E0D2C25, 0x55104B3A, 0xFF6EE7B7, 0xCC34D399, 0xFF34D399, false);
    public static final StatusColors GL_MISSING  = new StatusColors(0xCCF87171, 0x723B131B, 0x666E1A26, 0xFFFCA5A5, 0xE6F87171, 0xFFFB7185, true);
    public static final StatusColors GL_INFINITE = new StatusColors(0xAA22D3EE, 0x5E0C2D38, 0x550D4F63, 0xFF67E8F9, 0xCC22D3EE, 0xFF22D3EE, false);
    public static final StatusColors GL_CYCLE    = new StatusColors(0xAAE879F9, 0x642D143B, 0x55581C6E, 0xFFF0ABFC, 0xCCE879F9, 0xFFE879F9, true);
    public static final StatusColors GL_CATALYST = new StatusColors(0xAAFACC15, 0x622E260D, 0x555A4910, 0xFFFDE047, 0xCCFACC15, 0xFFFACC15, false);
    public static final StatusColors GL_ERROR    = new StatusColors(0xCCFB923C, 0x703B1D0F, 0x666B2F12, 0xFFFDBA74, 0xE6FB923C, 0xFFFB923C, true);

    public static boolean isGlass() {
        return ClientSettings.isLiquidGlassStyle();
    }

    public static float effectiveRadius(float radius) {
        return isGlass() ? 0.0F : radius;
    }

    private static int glassAlphaOffset() {
        String op = ClientSettings.sanitizeGlassOpacity(ClientSettings.plannerGlassOpacity);
        return switch (op) {
            case "clear" -> -28;
            case "frosted" -> 28;
            default -> 0;
        };
    }

    private static int glassTint(int argb) {
        int a = ((argb >>> 24) & 0xFF) + glassAlphaOffset();
        return withAlpha(argb, Math.clamp(a, 42, 245));
    }

    public static int backdropDim()      { return isGlass() ? 0x54060C16 : BACKDROP_DIM; }
    public static int canvasBg()         { return isGlass() ? glassTint(0x64091220) : CANVAS_BG; }
    public static int cardBg()           { return isGlass() ? glassTint(0x76122136) : CARD_BG; }
    public static int cardSoftBg()       { return isGlass() ? glassTint(0x800D1A2B) : CARD_SOFT_BG; }
    public static int wellBg()           { return isGlass() ? glassTint(0x780B1626) : WELL_BG; }
    public static int subbarBg()         { return isGlass() ? glassTint(0x900E1B2D) : SUBBAR_BG; }
    public static int summaryBg()        { return isGlass() ? glassTint(0x980D192B) : SUMMARY_BG; }
    public static int footerBg()         { return isGlass() ? glassTint(0xAA0A1422) : FOOTER_BG; }
    public static int borderOuter()      { return isGlass() ? 0x998DD2FA : BORDER_OUTER; }
    public static int borderMain()       { return isGlass() ? 0x667CC0EA : BORDER_MAIN; }
    public static int borderSoft()       { return isGlass() ? 0x3D8ECDF8 : BORDER_SOFT; }
    public static int borderFocus()      { return isGlass() ? 0xFF38BDF8 : BORDER_FOCUS; }
    public static int ringGuide()        { return isGlass() ? 0x487DD3FC : RING_GUIDE; }
    public static int textPrimary()      { return isGlass() ? 0xFFF0F7FF : TEXT_PRIMARY; }
    public static int textSecondary()    { return isGlass() ? 0xFFBED8F0 : TEXT_SECONDARY; }
    public static int textMuted()        { return isGlass() ? 0xFF7FA2C4 : TEXT_MUTED; }
    public static int headerText()       { return isGlass() ? 0xFFF5FAFF : HEADER_TEXT; }
    public static int activeSoftBg()     { return isGlass() ? 0x66114266 : ACTIVE_SOFT_BG; }
    public static int activeSoftText()   { return isGlass() ? 0xFF7DD3FC : ACTIVE_SOFT_TEXT; }
    public static int hoverSoftBg()      { return isGlass() ? 0x7A1B3A5C : HOVER_SOFT_BG; }
    public static int bookmarkGold()     { return isGlass() ? 0xFFFBBF24 : BOOKMARK_GOLD; }
    public static int bookmarkGoldBg()   { return isGlass() ? 0x66583E0A : BOOKMARK_GOLD_BG; }
    public static int positiveText()     { return isGlass() ? 0xFF6EE7B7 : 0xFF145E39; }
    public static int negativeText()     { return isGlass() ? 0xFFFCA5A5 : 0xFFA61B1B; }
    public static int accentText()       { return isGlass() ? 0xFF7DD3FC : 0xFF964206; }

    public static StatusColors forStatus(NodeStatus status) {
        boolean glass = isGlass();
        if (status == null) return glass ? GL_CRAFT : ST_CRAFT;
        return switch (status) {
            case CRAFT -> glass ? GL_CRAFT : ST_CRAFT;
            case STOCK -> glass ? GL_STOCK : ST_STOCK;
            case MISSING -> glass ? GL_MISSING : ST_MISSING;
            case INFINITE -> glass ? GL_INFINITE : ST_INFINITE;
            case CYCLE -> glass ? GL_CYCLE : ST_CYCLE;
            case CATALYST -> glass ? GL_CATALYST : ST_CATALYST;
            case ERROR -> glass ? GL_ERROR : ST_ERROR;
        };
    }

    /** 当前显示器的 1 个物理像素对应的逻辑 GUI 像素大小（如 GUI Scale 4 下为 0.25F）。 */
    public static float physicalPixel() {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.getWindow() != null) {
                double scale = mc.getWindow().getGuiScale();
                if (scale >= 1.0D) {
                    return (float) (1.0D / scale);
                }
            }
        } catch (Throwable ignored) {}
        return 0.5F;
    }

    /** 精细分隔线厚度（约 1~1.15 物理像素，告别粗重块状黑线）。 */
    public static float hairlineWidth() {
        return Math.max(0.35F, physicalPixel() * 1.15F);
    }

    /** 精细卡片/控件描边厚度（约 1.35 物理像素，高分屏下依然清脆锐利）。 */
    public static float borderWidth() {
        return Math.max(0.50F, physicalPixel() * 1.35F);
    }

    /** 在每个渲染段前重置 GL/RenderSystem 状态，防止光影、HUD 或其他 UI 资源包染色穿透。 */
    public static void resetRenderState() {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
    }

    // -----------------------------------------------------------------------
    // 亚像素物理级抗锯齿矢量原语（基于 RenderType.gui() 批量合批）
    // -----------------------------------------------------------------------

    private static void putVertex(VertexConsumer vc, Matrix4f pose, float x, float y, int argb) {
        int a = (argb >>> 24) & 0xFF;
        int r = (argb >>> 16) & 0xFF;
        int g = (argb >>> 8) & 0xFF;
        int b = argb & 0xFF;
        vc.addVertex(pose, x, y, 0.0F).setColor(r, g, b, a);
    }

    /**
     * 校验屏幕空间（Y 轴向下）四边形有向面积是否满足 {@link RenderType#gui()} 正面绕序（<= 0，与 {@code GuiGraphics.fill} 一致）。
     */
    static float signedQuadArea2(float x0, float y0, float x1, float y1,
                                 float x2, float y2, float x3, float y3) {
        return (x1 - x0) * (y2 - y0) - (y1 - y0) * (x2 - x0)
                + (x2 - x0) * (y3 - y0) - (y2 - y0) * (x3 - x0);
    }

    private static void emitQuad(VertexConsumer vc, Matrix4f pose,
                                 float x0, float y0, int c0,
                                 float x1, float y1, int c1,
                                 float x2, float y2, int c2,
                                 float x3, float y3, int c3) {
        if (signedQuadArea2(x0, y0, x1, y1, x2, y2, x3, y3) > 0.0F) {
            putVertex(vc, pose, x0, y0, c0);
            putVertex(vc, pose, x3, y3, c3);
            putVertex(vc, pose, x2, y2, c2);
            putVertex(vc, pose, x1, y1, c1);
        } else {
            putVertex(vc, pose, x0, y0, c0);
            putVertex(vc, pose, x1, y1, c1);
            putVertex(vc, pose, x2, y2, c2);
            putVertex(vc, pose, x3, y3, c3);
        }
    }

    /** 绘制任意浮点坐标纯色矩形（亚像素精度）。 */
    public static void fillRectF(GuiGraphics g, float x1, float y1, float x2, float y2, int argb) {
        if (x2 <= x1 || y2 <= y1 || (argb >>> 24) == 0) return;
        VertexConsumer vc = g.bufferSource().getBuffer(RenderType.gui());
        Matrix4f pose = g.pose().last().pose();
        emitQuad(vc, pose, x1, y1, argb, x1, y2, argb, x2, y2, argb, x2, y1, argb);
    }

    /** 绘制任意浮点坐标垂直渐变矩形。 */
    public static void fillGradientF(GuiGraphics g, float x1, float y1, float x2, float y2, int topArgb, int botArgb) {
        if (x2 <= x1 || y2 <= y1) return;
        if ((topArgb >>> 24) == 0 && (botArgb >>> 24) == 0) return;
        VertexConsumer vc = g.bufferSource().getBuffer(RenderType.gui());
        Matrix4f pose = g.pose().last().pose();
        emitQuad(vc, pose, x1, y1, topArgb, x1, y2, botArgb, x2, y2, botArgb, x2, y1, topArgb);
    }

    /** 绘制精细水平分隔线（1 物理像素级，替代粗大 1 逻辑像素色块）。 */
    public static void drawHairlineH(GuiGraphics g, float x1, float y, float x2, int argb) {
        float h = hairlineWidth();
        fillRectF(g, x1, y, x2, y + h, argb);
    }

    /** 绘制精细垂直分隔线（1 物理像素级）。 */
    public static void drawHairlineV(GuiGraphics g, float x, float y1, float y2, int argb) {
        float w = hairlineWidth();
        fillRectF(g, x, y1, x + w, y2, argb);
    }

    /** 绘制高精度抗锯齿圆角矩形（实心）。 */
    public static void fillRoundedRect(GuiGraphics g, int x, int y, int w, int h, int radius, int argb) {
        fillRoundedGradientF(g, x, y, w, h, radius, argb, argb);
    }

    /** 绘制高精度抗锯齿圆角矩形（浮点坐标，实心）。 */
    public static void fillRoundedRectF(GuiGraphics g, float x, float y, float w, float h, float radius, int argb) {
        fillRoundedGradientF(g, x, y, w, h, radius, argb, argb);
    }

    /** 绘制高精度抗锯齿垂直渐变圆角矩形。 */
    public static void fillRoundedGradient(GuiGraphics g, int x, int y, int w, int h, int radius, int topArgb, int botArgb) {
        fillRoundedGradientF(g, x, y, w, h, radius, topArgb, botArgb);
    }

    /** 绘制高精度亚像素抗锯齿垂直渐变圆角矩形（圆角逐弧平滑插值 + 1 物理像素外缘抗锯齿羽化）。 */
    public static void fillRoundedGradientF(GuiGraphics g, float x, float y, float w, float h,
                                            float radius, int topArgb, int botArgb) {
        if (w <= 0.0F || h <= 0.0F) return;
        if ((topArgb >>> 24) == 0 && (botArgb >>> 24) == 0) return;
        float r = Math.min(Math.max(0.0F, effectiveRadius(radius)), Math.min(w * 0.5F, h * 0.5F));
        if (r <= 0.15F) {
            fillGradientF(g, x, y, x + w, y + h, topArgb, botArgb);
            return;
        }

        VertexConsumer vc = g.bufferSource().getBuffer(RenderType.gui());
        Matrix4f pose = g.pose().last().pose();
        float px = physicalPixel();
        float aa = Math.min(0.65F, px * 0.85F);
        int segs = Math.clamp((int) Math.ceil(r * 2.4F / Math.max(0.25F, px)), 8, 16);
        float invH = 1.0F / Math.max(0.001F, h);

        // 1. 中间主体水平带
        if (h > r * 2.0F) {
            float midY0 = y + r;
            float midY1 = y + h - r;
            int cTop = lerpColor(topArgb, botArgb, r * invH);
            int cBot = lerpColor(topArgb, botArgb, (h - r) * invH);
            emitQuad(vc, pose, x, midY0, cTop, x, midY1, cBot, x + w, midY1, cBot, x + w, midY0, cTop);
        }

        // 2. 上下圆角高密度水平梯形条带 + 两侧 1 物理像素抗锯齿羽化
        float prevCos = 0.0F;
        float prevSin = 1.0F;
        for (int i = 1; i <= segs; i++) {
            double ang = (Math.PI * 0.5D * i) / segs;
            float curCos = (float) Math.sin(ang); // 从 0 -> 1（水平展开）
            float curSin = (float) Math.cos(ang); // 从 1 -> 0（高度下降）

            float dy0 = r * (1.0F - prevSin);
            float dy1 = r * (1.0F - curSin);
            float dx0 = r * (1.0F - prevCos);
            float dx1 = r * (1.0F - curCos);

            // 顶部梯形条
            float ty0 = y + dy0;
            float ty1 = y + dy1;
            int tc0 = lerpColor(topArgb, botArgb, dy0 * invH);
            int tc1 = lerpColor(topArgb, botArgb, dy1 * invH);
            float lx0 = x + dx0;
            float rx0 = x + w - dx0;
            float lx1 = x + dx1;
            float rx1 = x + w - dx1;
            emitQuad(vc, pose, lx0, ty0, tc0, lx1, ty1, tc1, rx1, ty1, tc1, rx0, ty0, tc0);

            // 顶部左右弧段抗锯齿羽化条
            if (aa > 0.05F) {
                int tc0z = tc0 & 0x00FFFFFF;
                int tc1z = tc1 & 0x00FFFFFF;
                float n0x = -prevCos * aa;
                float n0y = -prevSin * aa;
                float n1x = -curCos * aa;
                float n1y = -curSin * aa;
                emitQuad(vc, pose,
                        lx0 + n0x, ty0 + n0y, tc0z,
                        lx1 + n1x, ty1 + n1y, tc1z,
                        lx1, ty1, tc1,
                        lx0, ty0, tc0);
                emitQuad(vc, pose,
                        rx0, ty0, tc0,
                        rx1, ty1, tc1,
                        rx1 - n1x, ty1 + n1y, tc1z,
                        rx0 - n0x, ty0 + n0y, tc0z);
            }

            // 底部镜像梯形条
            float by0 = y + h - dy0;
            float by1 = y + h - dy1;
            int bc0 = lerpColor(topArgb, botArgb, (h - dy0) * invH);
            int bc1 = lerpColor(topArgb, botArgb, (h - dy1) * invH);
            emitQuad(vc, pose, lx1, by1, bc1, lx0, by0, bc0, rx0, by0, bc0, rx1, by1, bc1);

            // 底部左右弧段抗锯齿羽化条
            if (aa > 0.05F) {
                int bc0z = bc0 & 0x00FFFFFF;
                int bc1z = bc1 & 0x00FFFFFF;
                float n0x = -prevCos * aa;
                float n0y = prevSin * aa;
                float n1x = -curCos * aa;
                float n1y = curSin * aa;
                emitQuad(vc, pose,
                        lx1 + n1x, by1 + n1y, bc1z,
                        lx0 + n0x, by0 + n0y, bc0z,
                        lx0, by0, bc0,
                        lx1, by1, bc1);
                emitQuad(vc, pose,
                        rx1, by1, bc1,
                        rx0, by0, bc0,
                        rx0 - n0x, by0 + n0y, bc0z,
                        rx1 - n1x, by1 + n1y, bc1z);
            }

            prevCos = curCos;
            prevSin = curSin;
        }
    }

    /** 绘制高精度亚像素抗锯齿圆角描边环（精确物理像素线宽，不吞噬卡片内部空间）。 */
    public static void strokeRoundedRectF(GuiGraphics g, float x, float y, float w, float h,
                                          float radius, float strokeW, int argb) {
        if (w <= 0.5F || h <= 0.5F || strokeW <= 0.05F || (argb >>> 24) == 0) return;
        float r = Math.min(Math.max(0.0F, effectiveRadius(radius)), Math.min(w * 0.5F, h * 0.5F));
        if (r <= 0.15F) {
            float sw = Math.min(strokeW, Math.min(w * 0.5F, h * 0.5F));
            fillRectF(g, x, y, x + w, y + sw, argb);
            fillRectF(g, x, y + h - sw, x + w, y + h, argb);
            fillRectF(g, x, y + sw, x + sw, y + h - sw, argb);
            fillRectF(g, x + w - sw, y + sw, x + w, y + h - sw, argb);
            return;
        }
        float px = physicalPixel();
        int segs = Math.clamp((int) Math.ceil(r * 2.2F / Math.max(0.25F, px)), 8, 16);
        int count = 4 * (segs + 1);
        float[] ox = new float[count];
        float[] oy = new float[count];
        float[] nx = new float[count];
        float[] ny = new float[count];

        int idx = 0;
        // 顺时针构建四个圆角采样点及其精确单位外法线
        float[] cxs = {x + w - r, x + w - r, x + r, x + r};
        float[] cys = {y + r,     y + h - r, y + h - r, y + r};
        double[] starts = {-Math.PI * 0.5D, 0.0D, Math.PI * 0.5D, Math.PI};
        for (int c = 0; c < 4; c++) {
            float ccx = cxs[c];
            float ccy = cys[c];
            double sa = starts[c];
            for (int i = 0; i <= segs; i++) {
                double a = sa + (Math.PI * 0.5D * i) / segs;
                float cos = (float) Math.cos(a);
                float sin = (float) Math.sin(a);
                ox[idx] = ccx + cos * r;
                oy[idx] = ccy + sin * r;
                nx[idx] = cos;
                ny[idx] = sin;
                idx++;
            }
        }

        VertexConsumer vc = g.bufferSource().getBuffer(RenderType.gui());
        Matrix4f pose = g.pose().last().pose();
        float aa = Math.min(0.55F, px * 0.75F);
        int zeroCol = argb & 0x00FFFFFF;

        for (int i = 0; i < count; i++) {
            int j = (i + 1) % count;
            float ax = ox[i], ay = oy[i];
            float bx = ox[j], by = oy[j];
            if (Math.abs(ax - bx) < 1e-4F && Math.abs(ay - by) < 1e-4F) continue;

            float iax = ax - nx[i] * strokeW;
            float iay = ay - ny[i] * strokeW;
            float ibx = bx - nx[j] * strokeW;
            float iby = by - ny[j] * strokeW;

            // 主描边带
            emitQuad(vc, pose, ax, ay, argb, iax, iay, argb, ibx, iby, argb, bx, by, argb);

            // 外缘 1 物理像素抗锯齿羽化
            if (aa > 0.05F) {
                float eax = ax + nx[i] * aa;
                float eay = ay + ny[i] * aa;
                float ebx = bx + nx[j] * aa;
                float eby = by + ny[j] * aa;
                emitQuad(vc, pose, eax, eay, zeroCol, ax, ay, argb, bx, by, argb, ebx, eby, zeroCol);
            }
        }
    }

    /** 绘制平滑抗锯齿实心圆。 */
    public static void fillCircle(GuiGraphics g, float cx, float cy, float radius, int argb) {
        if (radius <= 0.1F || (argb >>> 24) == 0) return;
        float px = physicalPixel();
        float aa = Math.min(0.65F, px * 0.85F);
        int segs = Math.clamp((int) Math.ceil(radius * 4.0F / Math.max(0.25F, px)), 12, 40);
        VertexConsumer vc = g.bufferSource().getBuffer(RenderType.gui());
        Matrix4f pose = g.pose().last().pose();
        int zeroCol = argb & 0x00FFFFFF;

        for (int i = 0; i < segs; i++) {
            double a0 = (Math.PI * 2.0D * i) / segs;
            double a1 = (Math.PI * 2.0D * (i + 1)) / segs;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
            float x0 = cx + c0 * radius, y0 = cy + s0 * radius;
            float x1 = cx + c1 * radius, y1 = cy + s1 * radius;
            // 正面绕序（Y 轴向下时逆时针）扇面 + 抗锯齿外环
            emitQuad(vc, pose, cx, cy, argb, x1, y1, argb, x0, y0, argb, cx, cy, argb);
            if (aa > 0.05F) {
                float ox0 = cx + c0 * (radius + aa), oy0 = cy + s0 * (radius + aa);
                float ox1 = cx + c1 * (radius + aa), oy1 = cy + s1 * (radius + aa);
                emitQuad(vc, pose, x1, y1, argb, ox1, oy1, zeroCol, ox0, oy0, zeroCol, x0, y0, argb);
            }
        }
    }

    /** 绘制精细圆角卡片（精准物理描边 + 柔和内高光）。 */
    public static void drawRoundedCard(GuiGraphics g, int x, int y, int w, int h, int radius, int bg, int border) {
        drawRoundedCardF(g, x, y, w, h, radius, bg, border);
    }

    public static void drawRoundedCardF(GuiGraphics g, float x, float y, float w, float h, float radius, int bg, int border) {
        if (w <= 1.0F || h <= 1.0F) return;
        float r = Math.min(radius, Math.min(w * 0.5F, h * 0.5F));
        fillRoundedRectF(g, x, y, w, h, r, bg);
        strokeRoundedRectF(g, x, y, w, h, r, borderWidth(), border);
    }

    /** 绘制带多层柔和暖底投影与顶部微光高光的精细圆角卡片。 */
    public static void drawElevatedCard(GuiGraphics g, int x, int y, int w, int h, int radius, int bg, int border) {
        drawElevatedCardF(g, x, y, w, h, radius, bg, border);
    }

    public static void drawElevatedCardF(GuiGraphics g, float x, float y, float w, float h, float radius, int bg, int border) {
        if (w <= 2.0F || h <= 2.0F) return;
        if (isGlass()) {
            // 液态玻璃直角卡片：轻微冷影 + 通透玻璃底 + 顶部折光微高光 + 锐利直角描边
            fillRectF(g, x + 1.0F, y + 1.5F, x + w + 1.0F, y + h + 1.5F, 0x24020812);
            int botBg = lerpColor(bg, 0xFF06101E, 0.18F);
            fillGradientF(g, x, y, x + w, y + h, bg, botBg);
            float glossH = Math.min(h * 0.42F, 14.0F);
            fillGradientF(g, x, y, x + w, y + glossH, 0x1EE0F4FF, 0x00E0F4FF);
            strokeRoundedRectF(g, x, y, w, h, 0.0F, borderWidth(), border);
            drawHairlineH(g, x + borderWidth(), y + borderWidth(), x + w - borderWidth(), 0x4CE4F6FF);
            return;
        }
        // 多层柔和羽化投影
        fillRoundedRectF(g, x - 0.5F, y + 2.2F, w + 1.0F, h + 0.8F, radius + 1.0F, 0x104A2B0E);
        fillRoundedRectF(g, x, y + 1.2F, w, h + 0.4F, radius + 0.4F, 0x1A4A2B0E);
        fillRoundedRectF(g, x, y + 0.6F, w, h, radius, 0x144A2B0E);
        drawRoundedCardF(g, x, y, w, h, radius, bg, border);
        // 顶部 1 物理像素柔和陶瓷微高光
        int bgAlpha = (bg >>> 24) & 0xFF;
        if (bgAlpha > 180 && w > radius * 2.0F + 4.0F) {
            float hl = hairlineWidth();
            float inset = Math.max(2.0F, radius * 0.7F);
            fillRectF(g, x + inset, y + borderWidth(), x + w - inset, y + borderWidth() + hl,
                    withAlpha(0xFFFFFF, Math.min(110, bgAlpha / 2)));
        }
    }

    /** 绘制卡片左侧平滑圆角状态强调条。 */
    public static void drawRoundedAccentBar(GuiGraphics g, float x, float y, float w, float h, int argb) {
        if (w <= 0.1F || h <= 1.0F || (argb >>> 24) == 0) return;
        fillRoundedRectF(g, x, y, w, h, isGlass() ? 0.0F : Math.min(w * 0.5F, 1.5F), argb);
    }

    /** 绘制卡片底部微缩三段式进度条（库存绿 / 合成琥珀 / 缺料红）。 */
    public static void drawMiniRatioBar(GuiGraphics g, float x, float y, float w, float h,
                                        float stockFrac, float craftFrac, float missingFrac, int alpha) {
        if (w <= 4.0F || h <= 0.5F) return;
        float r = isGlass() ? 0.0F : h * 0.5F;
        int trackBg = isGlass() ? withAlpha(0x3888C0E8, alpha) : withAlpha(0xFFE7DAC9, alpha);
        fillRoundedRectF(g, x, y, w, h, r, trackBg);
        float s = Math.clamp(stockFrac, 0.0F, 1.0F);
        float c = Math.clamp(craftFrac, 0.0F, Math.max(0.0F, 1.0F - s));
        float m = Math.clamp(missingFrac, 0.0F, Math.max(0.0F, 1.0F - s - c));
        float curX = x;
        StatusColors stStock = forStatus(NodeStatus.STOCK);
        StatusColors stCraft = forStatus(NodeStatus.CRAFT);
        StatusColors stMiss = forStatus(NodeStatus.MISSING);
        if (s > 0.01F) {
            float sw = Math.max(h, w * s);
            fillRoundedRectF(g, curX, y, Math.min(sw, x + w - curX), h, r, withAlpha(stStock.accent(), alpha));
            curX += sw;
        }
        if (c > 0.01F && curX < x + w) {
            float cw = Math.max(h, w * c);
            fillRoundedRectF(g, curX, y, Math.min(cw, x + w - curX), h, r, withAlpha(stCraft.accent(), alpha));
            curX += cw;
        }
        if (m > 0.01F && curX < x + w) {
            float mw = Math.min(x + w - curX, Math.max(h, w * m));
            fillRoundedRectF(g, curX, y, mw, h, r, withAlpha(stMiss.accent(), alpha));
        }
    }

    /** 绘制深色顶栏背景（暖白为深胡桃木渐变，液态玻璃为冷光透亮直角顶栏）。 */
    public static void drawDarkHeader(GuiGraphics g, int x, int y, int w, int h) {
        float bw = borderWidth();
        if (isGlass()) {
            fillGradientF(g, x + bw, y + bw, x + w - bw, y + h, glassTint(0xC20B1728), glassTint(0xB4102238));
            // 顶部液态玻璃折射亮线与微光带
            fillGradientF(g, x + bw, y + bw, x + w - bw, y + Math.min(h * 0.55F, 14.0F), 0x26D8F3FF, 0x00D8F3FF);
            drawHairlineH(g, x + bw, y + bw, x + w - bw, 0x77C8EEFF);
            drawHairlineH(g, x + bw, y + h - hairlineWidth(), x + w - bw, 0x667CC8F8);
            return;
        }
        fillRoundedGradientF(g, x + bw, y + bw, w - bw * 2.0F, h - bw, 7.0F, HEADER_TOP, HEADER_BOTTOM);
        fillRectF(g, x + bw, y + h - 7.0F, x + w - bw, y + h, HEADER_BOTTOM);
        // 顶缘柔和琥珀微光
        drawHairlineH(g, x + 8.0F, y + bw, x + w - 8.0F, 0x38FFE8C8);
        // 底缘深胡桃木收边 + 微金分隔线
        drawHairlineH(g, x + bw, y + h - hairlineWidth() * 2.0F, x + w - bw, 0x2AE88422);
        drawHairlineH(g, x + bw, y + h - hairlineWidth(), x + w - bw, 0xFF1A120C);
    }

    /** 绘制主窗口外框（暖白圆角陶瓷 / 液态玻璃直角折射壳）。 */
    public static void drawWindowShell(GuiGraphics g, int x, int y, int w, int h, boolean resizing) {
        resetRenderState();
        if (isGlass()) {
            // 直角深空投影
            fillRectF(g, x - 4.0F, y - 1.0F, x + w + 4.0F, y + h + 6.0F, 0x1602060D);
            fillRectF(g, x - 2.0F, y, x + w + 2.0F, y + h + 3.0F, 0x2402060D);
            // 液态玻璃透亮渐变主体
            fillGradientF(g, x, y, x + w, y + h, glassTint(0xB60C1829), glassTint(0xC408111F));
            // 玻璃折射光泽层（顶部冷白反光 + 底部微青回光）
            fillGradientF(g, x + 1, y + 1, x + w - 1, y + Math.min(h * 0.30F, 72.0F), 0x1CD8F3FF, 0x00D8F3FF);
            fillGradientF(g, x + 1, y + h - Math.min(h * 0.18F, 40.0F), x + w - 1, y + h - 1, 0x0038BDF8, 0x1638BDF8);
            int border = resizing ? 0xFF38BDF8 : 0x999AD8FF;
            float stroke = Math.max(0.75F, borderWidth() * 1.15F);
            strokeRoundedRectF(g, x, y, w, h, 0.0F, stroke, border);
            // 内缘 1px 玻璃高光折射框
            drawHairlineH(g, x + stroke, y + stroke, x + w - stroke, 0x5EE8F7FF);
            drawHairlineV(g, x + stroke, y + stroke, y + h - stroke, 0x28D4F0FF);
            if (resizing) {
                strokeRoundedRectF(g, x - 1.2F, y - 1.2F, w + 2.4F, h + 2.4F, 0.0F, borderWidth(), 0x8838BDF8);
            }
            return;
        }
        fillRoundedRectF(g, x - 6.0F, y - 2.0F, w + 12.0F, h + 10.0F, 13.0F, 0x10140B04);
        fillRoundedRectF(g, x - 4.0F, y - 1.0F, w + 8.0F, h + 7.0F, 11.0F, 0x1B1F1107);
        fillRoundedRectF(g, x - 2.0F, y, w + 4.0F, h + 3.5F, 9.5F, 0x2628160A);
        fillRoundedRectF(g, x - 0.8F, y + 0.5F, w + 1.6F, h + 1.5F, 8.5F, SHADOW_OUTER);

        fillRoundedGradientF(g, x, y, w, h, 8.0F, WINDOW_TOP, WINDOW_BOTTOM);
        int border = resizing ? BORDER_FOCUS : BORDER_OUTER;
        strokeRoundedRectF(g, x, y, w, h, 8.0F, Math.max(0.7F, borderWidth() * 1.15F), border);
        if (resizing) {
            strokeRoundedRectF(g, x - 1.2F, y - 1.2F, w + 2.4F, h + 2.4F, 9.2F, borderWidth(), 0x88E08524);
        }
    }

    /** 绘制标准卡片（暖白 5px 圆角 / 液态玻璃直角）。 */
    public static void drawCard(GuiGraphics g, int x, int y, int w, int h, int bg, int border) {
        drawRoundedCardF(g, x, y, w, h, 5.0F, bg, border);
    }

    public static void drawBorder(GuiGraphics g, int x, int y, int w, int h, int color) {
        strokeRoundedRectF(g, x, y, w, h, 0.0F, borderWidth(), color);
    }

    /** 绘制深色顶栏专用高对比按钮。 */
    public static void drawHeaderButton(GuiGraphics g, Font font, int x, int y, int w, int h,
                                        String label, boolean hover, boolean active) {
        if (isGlass()) {
            int topBg;
            int botBg;
            int border;
            int textColor;
            if (active) {
                topBg = hover ? 0xE638BDF8 : 0xCC0EA5E9;
                botBg = hover ? 0xEB0284C7 : 0xD40369A1;
                border = 0xCCBAE6FD;
                textColor = TEXT_WHITE;
            } else if (hover) {
                topBg = 0x7A2B4C73;
                botBg = 0x841D3554;
                border = 0xBB93D5FF;
                textColor = TEXT_WHITE;
            } else {
                topBg = 0x4C1C324E;
                botBg = 0x5813243B;
                border = 0x667CC0EA;
                textColor = 0xFFE5F2FF;
            }
            fillGradientF(g, x, y, x + w, y + h, topBg, botBg);
            strokeRoundedRectF(g, x, y, w, h, 0.0F, borderWidth(), border);
            drawHairlineH(g, x + borderWidth(), y + borderWidth(), x + w - borderWidth(), active ? 0x66FFFFFF : 0x33D8F3FF);
            String shown = ellipsize(font, label, Math.max(8, w - 6));
            g.drawString(font, shown, x + (w - font.width(shown)) / 2, y + (h - font.lineHeight) / 2, textColor, false);
            return;
        }
        float r = Math.min(5.0F, h / 3.0F);
        int topBg;
        int botBg;
        int border;
        int textColor;
        if (active) {
            topBg = hover ? PRIMARY_HOVER_TOP : ACTIVE_PILL_TOP;
            botBg = hover ? PRIMARY_HOVER_BOT : ACTIVE_PILL_BOT;
            border = 0xFFF7B96A;
            textColor = TEXT_WHITE;
        } else if (hover) {
            topBg = 0xFF5D4635;
            botBg = 0xFF4B3728;
            border = 0xFFA68464;
            textColor = TEXT_WHITE;
        } else {
            topBg = 0xFF493628;
            botBg = 0xFF3C2C20;
            border = HEADER_BORDER;
            textColor = HEADER_TEXT;
        }
        fillRoundedGradientF(g, x, y, w, h, r, topBg, botBg);
        strokeRoundedRectF(g, x, y, w, h, r, borderWidth(), border);
        if (w > r * 2.0F + 2.0F) {
            drawHairlineH(g, x + r, y + borderWidth(), x + w - r, active ? 0x55FFFFFF : 0x22FFFFFF);
        }
        String shown = ellipsize(font, label, Math.max(8, w - 6));
        g.drawString(font, shown, x + (w - font.width(shown)) / 2, y + (h - font.lineHeight) / 2, textColor, false);
    }

    /** 绘制高对比按钮（暖白圆角 / 液态玻璃直角）。 */
    public static void drawSoftButton(GuiGraphics g, Font font, int x, int y, int w, int h,
                                      String label, boolean hover, boolean active, boolean enabled) {
        if (isGlass()) {
            int topBg;
            int botBg;
            int border;
            int textColor;
            if (!enabled) {
                topBg = 0x3A162233;
                botBg = 0x42101A28;
                border = 0x38587494;
                textColor = 0xFF607B98;
            } else if (active) {
                topBg = hover ? 0xE638BDF8 : 0xD40EA5E9;
                botBg = hover ? 0xEB0284C7 : 0xDC0369A1;
                border = 0xDDBAE6FD;
                textColor = TEXT_WHITE;
            } else if (hover) {
                topBg = 0x78284B72;
                botBg = 0x841B3654;
                border = 0xCC93D5FF;
                textColor = 0xFFF5FAFF;
            } else {
                topBg = 0x541B314C;
                botBg = 0x6213243B;
                border = 0x667CC0EA;
                textColor = 0xFFD4E8FA;
            }
            fillGradientF(g, x, y, x + w, y + h, topBg, botBg);
            strokeRoundedRectF(g, x, y, w, h, 0.0F, borderWidth(), border);
            if (enabled) {
                drawHairlineH(g, x + borderWidth(), y + borderWidth(), x + w - borderWidth(), active ? 0x66FFFFFF : 0x38D8F3FF);
            }
            String shown = ellipsize(font, label, Math.max(8, w - 6));
            int tx = x + (w - font.width(shown)) / 2;
            int ty = y + (h - font.lineHeight) / 2;
            g.drawString(font, shown, tx, ty, textColor, false);
            return;
        }
        int topBg;
        int botBg;
        int border;
        int textColor;
        if (!enabled) {
            topBg = DISABLED_BG;
            botBg = 0xFFDAD0C1;
            border = BORDER_SOFT;
            textColor = DISABLED_TEXT;
        } else if (active) {
            topBg = hover ? PRIMARY_HOVER_TOP : ACTIVE_PILL_TOP;
            botBg = hover ? PRIMARY_HOVER_BOT : ACTIVE_PILL_BOT;
            border = 0xFFA84D06;
            textColor = ACTIVE_PILL_TEXT;
        } else if (hover) {
            topBg = 0xFFFFF4E6;
            botBg = HOVER_SOFT_BG;
            border = 0xFFCE8B45;
            textColor = TEXT_PRIMARY;
        } else {
            topBg = 0xFFFFFFFF;
            botBg = 0xFFFAF4EB;
            border = BORDER_MAIN;
            textColor = TEXT_SECONDARY;
        }
        float r = Math.min(5.0F, h / 3.0F);
        if (enabled && (active || hover)) {
            fillRoundedRectF(g, x, y + 0.8F, w, h, r, active ? 0x26A84D06 : 0x144A2B0E);
        }
        fillRoundedGradientF(g, x, y, w, h, r, topBg, botBg);
        strokeRoundedRectF(g, x, y, w, h, r, borderWidth(), border);
        if (enabled && w > r * 2.0F + 2.0F) {
            drawHairlineH(g, x + r, y + borderWidth(), x + w - r, active ? 0x52FFFFFF : 0x88FFFFFF);
        }
        String shown = ellipsize(font, label, Math.max(8, w - 6));
        int tx = x + (w - font.width(shown)) / 2;
        int ty = y + (h - font.lineHeight) / 2;
        g.drawString(font, shown, tx, ty, textColor, false);
    }

    /** 绘制带语义底色的高对比微强调按钮（如缺料书签/危险清除操作）。 */
    public static void drawTintedButton(GuiGraphics g, Font font, int x, int y, int w, int h,
                                        String label, boolean hover, int bg, int hoverBg, int border, int textColor) {
        float r = isGlass() ? 0.0F : Math.min(5.0F, h / 3.0F);
        int fill = hover ? hoverBg : bg;
        fillRoundedGradientF(g, x, y, w, h, r, fill, lerpColor(fill, 0xFF000000, isGlass() ? 0.10F : 0.035F));
        strokeRoundedRectF(g, x, y, w, h, r, borderWidth(), border);
        if (w > r * 2.0F + 2.0F) {
            drawHairlineH(g, x + r + borderWidth(), y + borderWidth(), x + w - r - borderWidth(), isGlass() ? 0x44E0F4FF : 0x55FFFFFF);
        }
        String shown = ellipsize(font, label, Math.max(8, w - 6));
        int tx = x + (w - font.width(shown)) / 2;
        int ty = y + (h - font.lineHeight) / 2;
        g.drawString(font, shown, tx, ty, textColor, false);
    }

    /** 绘制主 CTA 按钮（暖白琥珀金 / 液态玻璃冰蓝直角）。 */
    public static void drawPrimaryButton(GuiGraphics g, Font font, int x, int y, int w, int h,
                                         String label, boolean hover, boolean enabled) {
        if (isGlass()) {
            if (!enabled) {
                fillGradientF(g, x, y, x + w, y + h, 0x48162233, 0x52101A28);
                strokeRoundedRectF(g, x, y, w, h, 0.0F, borderWidth(), 0x48587494);
                String shown = ellipsize(font, label, Math.max(8, w - 8));
                g.drawString(font, shown, x + (w - font.width(shown)) / 2, y + (h - font.lineHeight) / 2, 0xFF6B85A1, false);
                return;
            }
            int top = hover ? 0xF038BDF8 : 0xE00EA5E9;
            int bot = hover ? 0xF20284C7 : 0xE80369A1;
            fillGradientF(g, x, y, x + w, y + h, top, bot);
            strokeRoundedRectF(g, x, y, w, h, 0.0F, borderWidth(), hover ? 0xFFE0F2FE : 0xCC7DD3FC);
            drawHairlineH(g, x + borderWidth(), y + borderWidth(), x + w - borderWidth(), 0x88E0F7FF);
            String shown = ellipsize(font, label, Math.max(8, w - 8));
            g.drawString(font, shown, x + (w - font.width(shown)) / 2, y + (h - font.lineHeight) / 2, TEXT_WHITE, false);
            return;
        }
        float r = Math.min(6.0F, h / 3.0F);
        if (!enabled) {
            fillRoundedGradientF(g, x, y, w, h, r, DISABLED_BG, 0xFFD9CEC0);
            strokeRoundedRectF(g, x, y, w, h, r, borderWidth(), BORDER_MAIN);
            String shown = ellipsize(font, label, Math.max(8, w - 8));
            g.drawString(font, shown, x + (w - font.width(shown)) / 2, y + (h - font.lineHeight) / 2, DISABLED_TEXT, false);
            return;
        }
        fillRoundedRectF(g, x, y + 1.2F, w, h + 0.5F, r, 0x309A440C);
        int top = hover ? PRIMARY_HOVER_TOP : PRIMARY_TOP;
        int bot = hover ? PRIMARY_HOVER_BOT : PRIMARY_BOTTOM;
        fillRoundedGradientF(g, x, y, w, h, r, top, bot);
        strokeRoundedRectF(g, x, y, w, h, r, borderWidth(), 0xFF9E440C);
        if (w > r * 2.0F + 2.0F) {
            drawHairlineH(g, x + r, y + borderWidth(), x + w - r, 0x70FFFFFF);
        }
        String shown = ellipsize(font, label, Math.max(8, w - 8));
        g.drawString(font, shown, x + (w - font.width(shown)) / 2, y + (h - font.lineHeight) / 2, TEXT_WHITE, false);
    }

    /** 绘制状态标签（暖白全圆角胶囊 / 液态玻璃直角铭牌）。 */
    public static int drawPill(GuiGraphics g, Font font, int x, int y, String text, int bg, int border, int textColor) {
        int tw = font.width(text);
        int w = tw + 10;
        int h = 13;
        drawRoundedCardF(g, x, y, w, h, isGlass() ? 0.0F : 6.5F, bg, border);
        g.drawString(font, text, x + 5, y + 2, textColor, false);
        return w;
    }

    /** 绘制复选框开关（暖白圆角 / 液态玻璃直角）。 */
    public static void drawCheckbox(GuiGraphics g, int x, int y, boolean checked, boolean hover) {
        float size = 12.0F;
        if (isGlass()) {
            int bgTop = checked ? 0xE00EA5E9 : (hover ? 0x7025466B : 0x5215263B);
            int bgBot = checked ? 0xE80369A1 : (hover ? 0x7C1B3554 : 0x600E1B2C);
            int border = checked ? 0xCC7DD3FC : (hover ? 0xCC93D5FF : 0x777CC0EA);
            fillGradientF(g, x, y, x + size, y + size, bgTop, bgBot);
            strokeRoundedRectF(g, x, y, size, size, 0.0F, borderWidth(), border);
            if (checked) {
                float t = Math.max(1.15F, physicalPixel() * 3.0F);
                drawAntiAliasedSegment(g, x + 3.0F, y + 6.3F, x + 5.2F, y + 8.6F, t, TEXT_WHITE);
                drawAntiAliasedSegment(g, x + 5.0F, y + 8.6F, x + 9.2F, y + 3.7F, t, TEXT_WHITE);
            }
            return;
        }
        int bgTop = checked ? PRIMARY_TOP : (hover ? 0xFFFFF4E6 : CARD_BG);
        int bgBot = checked ? PRIMARY_BOTTOM : (hover ? HOVER_SOFT_BG : 0xFFFAF3E9);
        int border = checked ? 0xFFA4470C : (hover ? BORDER_FOCUS : BORDER_OUTER);
        fillRoundedGradientF(g, x, y, size, size, 3.5F, bgTop, bgBot);
        strokeRoundedRectF(g, x, y, size, size, 3.5F, borderWidth(), border);
        if (checked) {
            float t = Math.max(1.15F, physicalPixel() * 3.0F);
            drawAntiAliasedSegment(g, x + 3.0F, y + 6.3F, x + 5.2F, y + 8.6F, t, TEXT_WHITE);
            drawAntiAliasedSegment(g, x + 5.0F, y + 8.6F, x + 9.2F, y + 3.7F, t, TEXT_WHITE);
        }
    }

    /** 绘制轮椅规划器徽标（暖白琥珀圆角 / 液态玻璃冰蓝直角）。 */
    public static void drawWarmEmblem(GuiGraphics g, int x, int y, int size) {
        if (isGlass()) {
            fillGradientF(g, x, y, x + size, y + size, 0xCC38BDF8, 0xDD0369A1);
            strokeRoundedRectF(g, x, y, size, size, 0.0F, borderWidth(), 0xCCBAE6FD);
            float m = size * 0.5F;
            float stroke = Math.max(1.1F, physicalPixel() * 2.5F);
            drawAntiAliasedSegment(g, x + 4.0F, y + 5.0F, x + m - 0.5F, y + 5.0F, stroke, 0xF5FFFFFF);
            drawAntiAliasedSegment(g, x + 4.0F, y + size - 5.0F, x + m - 0.5F, y + size - 5.0F, stroke, 0xF5FFFFFF);
            drawAntiAliasedSegment(g, x + m - 0.5F, y + 5.0F, x + m - 0.5F, y + size - 5.0F, stroke, 0xF5FFFFFF);
            drawAntiAliasedSegment(g, x + m - 0.5F, y + m, x + size - 4.0F, y + m, stroke * 1.15F, 0xFFFFFFFF);
            fillRectF(g, x + 2.5F, y + 3.5F, x + 5.5F, y + 6.5F, 0xFFE0F2FE);
            fillRectF(g, x + 2.5F, y + size - 6.5F, x + 5.5F, y + size - 3.5F, 0xFFE0F2FE);
            fillRectF(g, x + size - 5.8F, y + m - 1.8F, x + size - 2.2F, y + m + 1.8F, 0xFFFFFFFF);
            return;
        }
        fillRoundedGradientF(g, x, y, size, size, 5.5F, 0xFFF7B55C, 0xFFC55710);
        strokeRoundedRectF(g, x, y, size, size, 5.5F, borderWidth(), 0xFFFFD494);
        float m = size * 0.5F;
        float stroke = Math.max(1.1F, physicalPixel() * 2.5F);
        drawAntiAliasedSegment(g, x + 4.2F, y + 5.2F, x + m - 0.5F, y + 5.2F, stroke, 0xF2FFFFFF);
        drawAntiAliasedSegment(g, x + 4.2F, y + size - 5.2F, x + m - 0.5F, y + size - 5.2F, stroke, 0xF2FFFFFF);
        drawAntiAliasedSegment(g, x + m - 0.5F, y + 5.2F, x + m - 0.5F, y + size - 5.2F, stroke, 0xF2FFFFFF);
        drawAntiAliasedSegment(g, x + m - 0.5F, y + m, x + size - 4.2F, y + m, stroke * 1.15F, 0xFFFFFFFF);
        fillCircle(g, x + 4.2F, y + 5.2F, 1.85F, 0xFFFFF7ED);
        fillCircle(g, x + 4.2F, y + size - 5.2F, 1.85F, 0xFFFFF7ED);
        fillCircle(g, x + size - 4.2F, y + m, 2.35F, 0xFFFFFFFF);
        fillCircle(g, x + size - 4.2F, y + m, 1.1F, 0xFFD97706);
    }

    /** 绘制右下角 3 道精细抗锯齿斜纹抓手。 */
    public static void drawCornerGrip(GuiGraphics g, float rightX, float bottomY, int argb) {
        float w = Math.max(0.65F, physicalPixel() * 1.4F);
        drawAntiAliasedSegment(g, rightX - 6.5F, bottomY, rightX, bottomY - 6.5F, w, argb);
        drawAntiAliasedSegment(g, rightX - 4.0F, bottomY, rightX, bottomY - 4.0F, w, argb);
        drawAntiAliasedSegment(g, rightX - 1.5F, bottomY, rightX, bottomY - 1.5F, w, argb);
    }

    /** 绘制制图网格 + 细密点阵画布背景（暖白陶石 / 液态玻璃冷光网格）。 */
    public static void drawDotGrid(GuiGraphics g, int x, int y, int w, int h, float offsetX, float offsetY, int spacing) {
        boolean glass = isGlass();
        fillRectF(g, x, y, x + w, y + h, canvasBg());
        int gridLineCol = glass ? 0x1A7DD3FC : CANVAS_GRID_LINE;
        int dotCol = glass ? 0x3A93D5FF : CANVAS_DOT;
        float step = Math.max(12.0F, spacing);
        float majorStep = step * 4.0F;
        float px = physicalPixel();
        float lineW = hairlineWidth();
        float dotSize = Math.max(0.65F, px * 1.65F);

        VertexConsumer vc = g.bufferSource().getBuffer(RenderType.gui());
        Matrix4f pose = g.pose().last().pose();

        // 柔和主制图网格线（每 4 格一条，低透明度提升空间秩序感）
        float mStartX = x + (((offsetX % majorStep) + majorStep) % majorStep);
        float mStartY = y + (((offsetY % majorStep) + majorStep) % majorStep);
        for (float gx = mStartX; gx < x + w; gx += majorStep) {
            emitQuad(vc, pose, gx, y, gridLineCol, gx, y + h, gridLineCol,
                    gx + lineW, y + h, gridLineCol, gx + lineW, y, gridLineCol);
        }
        for (float gy = mStartY; gy < y + h; gy += majorStep) {
            emitQuad(vc, pose, x, gy, gridLineCol, x, gy + lineW, gridLineCol,
                    x + w, gy + lineW, gridLineCol, x + w, gy, gridLineCol);
        }

        // 精细亚像素点阵
        float startX = x + (((offsetX % step) + step) % step);
        float startY = y + (((offsetY % step) + step) % step);
        float half = dotSize * 0.5F;
        for (float gx = startX; gx < x + w; gx += step) {
            for (float gy = startY; gy < y + h; gy += step) {
                emitQuad(vc, pose,
                        gx - half, gy - half, dotCol,
                        gx - half, gy + half, dotCol,
                        gx + half, gy + half, dotCol,
                        gx + half, gy - half, dotCol);
            }
        }
    }

    /** 绘制放射状合成树的连续抗锯齿同心引导环。 */
    public static void drawRingOutline(GuiGraphics g, float cx, float cy, float radius, int argb) {
        if (radius < 12.0F || (argb >>> 24) == 0) return;
        float px = physicalPixel();
        float halfW = Math.max(0.45F, px * 0.90F);
        float aa = Math.min(0.65F, px * 0.95F);
        int segments = Math.clamp((int) (radius * 0.9F), 64, 180);
        VertexConsumer vc = g.bufferSource().getBuffer(RenderType.gui());
        Matrix4f pose = g.pose().last().pose();
        int zero = argb & 0x00FFFFFF;

        float rIn = radius - halfW;
        float rOut = radius + halfW;
        float rInAa = rIn - aa;
        float rOutAa = rOut + aa;
        for (int i = 0; i < segments; i++) {
            double a0 = (Math.PI * 2.0D * i) / segments;
            double a1 = (Math.PI * 2.0D * (i + 1)) / segments;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);

            // 主环带
            emitQuad(vc, pose,
                    cx + c0 * rOut, cy + s0 * rOut, argb,
                    cx + c0 * rIn,  cy + s0 * rIn,  argb,
                    cx + c1 * rIn,  cy + s1 * rIn,  argb,
                    cx + c1 * rOut, cy + s1 * rOut, argb);
            // 内外抗锯齿羽化
            emitQuad(vc, pose,
                    cx + c0 * rOutAa, cy + s0 * rOutAa, zero,
                    cx + c0 * rOut,   cy + s0 * rOut,   argb,
                    cx + c1 * rOut,   cy + s1 * rOut,   argb,
                    cx + c1 * rOutAa, cy + s1 * rOutAa, zero);
            emitQuad(vc, pose,
                    cx + c0 * rIn,   cy + s0 * rIn,   argb,
                    cx + c0 * rInAa, cy + s0 * rInAa, zero,
                    cx + c1 * rInAa, cy + s1 * rInAa, zero,
                    cx + c1 * rIn,   cy + s1 * rIn,   argb);
        }
    }

    /** 绘制精细细滚动条（暖白圆角 / 液态玻璃直角）。 */
    public static void drawScrollbar(GuiGraphics g, int x, int y, int h, int contentHeight, int viewHeight, int scrollY) {
        if (contentHeight <= viewHeight || h <= 8) return;
        float r = isGlass() ? 0.0F : 1.8F;
        fillRoundedRectF(g, x, y, 3.6F, h, r, isGlass() ? 0x3A6AA8D8 : 0xFFE3D4C0);
        float thumbH = Math.max(18.0F, (float) h * viewHeight / contentHeight);
        int maxScroll = Math.max(1, contentHeight - viewHeight);
        float thumbY = y + (h - thumbH) * Math.clamp(scrollY, 0, maxScroll) / maxScroll;
        fillRoundedGradientF(g, x, thumbY, 3.6F, thumbH, r,
                isGlass() ? 0xAA7DD3FC : 0xFFB89978,
                isGlass() ? 0xBB38BDF8 : 0xFF9C7D5E);
    }

    /** 安全渲染任意 AEKey 图标（支持物品、流体、Mekanism 化学品与 AppliedFlux FE），隔离光照与矩阵。 */
    public static void drawKeyIcon(GuiGraphics g, AEKey key, int x, int y, int size) {
        if (key == null) return;
        Minecraft mc = Minecraft.getInstance();
        g.pose().pushPose();
        try {
            g.pose().translate(x, y, 0.0F);
            if (size != 16) {
                float scale = size / 16.0F;
                g.pose().scale(scale, scale, 1.0F);
            }
            Lighting.setupFor3DItems();
            AEKeyRendering.drawInGui(mc, g, 0, 0, key);
        } catch (Throwable ignored) {
            fillRoundedRect(g, 0, 0, 16, 16, 3, ACTIVE_SOFT_BG);
        } finally {
            g.pose().popPose();
            resetRenderState();
        }
    }

    /** 绘制自顶向下平滑抗锯齿三次贝塞尔连线（可选流动虚线动画用于缺料/循环路径）。 */
    public static void drawBezierEdge(GuiGraphics g, float x1, float y1, float x2, float y2,
                                      int argb, float thickness, boolean dashed, float phase) {
        float midY = (y1 + y2) * 0.5F;
        drawCubicEdge(g, x1, y1, x1, midY, x2, midY, x2, y2, argb, thickness, dashed, phase);
    }

    /** 绘制放射状平滑抗锯齿连线（沿父→子径向平滑过渡并带终点箭头圆点）。 */
    public static void drawRadialEdge(GuiGraphics g, float x1, float y1, float x2, float y2,
                                      float rootX, float rootY,
                                      int argb, float thickness, boolean dashed, float phase) {
        float vx = x2 - x1;
        float vy = y2 - y1;
        float dist = (float) Math.hypot(vx, vy);
        if (dist < 1.0F) return;

        float r1x = x1 - rootX;
        float r1y = y1 - rootY;
        float r1Len = (float) Math.hypot(r1x, r1y);
        float c1x;
        float c1y;
        if (r1Len > 1.0F) {
            float pull = dist * 0.34F;
            c1x = x1 + (r1x / r1Len) * pull;
            c1y = y1 + (r1y / r1Len) * pull;
        } else {
            c1x = x1 + vx * 0.35F;
            c1y = y1 + vy * 0.35F;
        }
        float c2x = x2 - vx * 0.30F;
        float c2y = y2 - vy * 0.30F;
        drawCubicEdge(g, x1, y1, c1x, c1y, c2x, c2y, x2, y2, argb, thickness, dashed, phase);
    }

    private static void drawCubicEdge(GuiGraphics g,
                                      float x1, float y1, float c1x, float c1y,
                                      float c2x, float c2y, float x2, float y2,
                                      int argb, float thickness, boolean dashed, float phase) {
        if ((argb >>> 24) == 0) return;
        float approxLen = (float) (Math.hypot(c1x - x1, c1y - y1)
                + Math.hypot(c2x - c1x, c2y - c1y)
                + Math.hypot(x2 - c2x, y2 - c2y));
        int steps = Math.clamp((int) (approxLen / 5.5F), 22, 52);

        float[] px = new float[steps + 1];
        float[] py = new float[steps + 1];
        for (int i = 0; i <= steps; i++) {
            float t = (float) i / steps;
            float u = 1.0F - t;
            float uu = u * u;
            float tt = t * t;
            px[i] = uu * u * x1 + 3.0F * uu * t * c1x + 3.0F * u * tt * c2x + tt * t * x2;
            py[i] = uu * u * y1 + 3.0F * uu * t * c1y + 3.0F * u * tt * c2y + tt * t * y2;
        }

        // 计算每顶点平滑单位法线，保证折点连续无裂隙
        float[] nx = new float[steps + 1];
        float[] ny = new float[steps + 1];
        for (int i = 0; i <= steps; i++) {
            float tx;
            float ty;
            if (i == 0) {
                tx = px[1] - px[0];
                ty = py[1] - py[0];
            } else if (i == steps) {
                tx = px[steps] - px[steps - 1];
                ty = py[steps] - py[steps - 1];
            } else {
                tx = px[i + 1] - px[i - 1];
                ty = py[i + 1] - py[i - 1];
            }
            float len = (float) Math.hypot(tx, ty);
            if (len > 1e-4F) {
                nx[i] = -ty / len;
                ny[i] = tx / len;
            } else {
                nx[i] = 1.0F;
                ny[i] = 0.0F;
            }
        }

        VertexConsumer vc = g.bufferSource().getBuffer(RenderType.gui());
        Matrix4f pose = g.pose().last().pose();
        float phys = physicalPixel();
        float aa = Math.max(0.45F, phys * 1.05F);
        float halfW = Math.max(0.55F, thickness * 0.52F);

        // 虚线动画路径先铺一层柔和底轨，视觉连贯不中断
        if (dashed) {
            int underCol = withAlpha(argb, Math.min(72, ((argb >>> 24) & 0xFF) / 3));
            emitRibbonPolyline(vc, pose, px, py, nx, ny, steps, halfW * 1.35F, aa, underCol);
        }

        if (!dashed) {
            emitRibbonPolyline(vc, pose, px, py, nx, ny, steps, halfW, aa, argb);
        } else {
            float accum = 0.0F;
            int zero = argb & 0x00FFFFFF;
            for (int i = 0; i < steps; i++) {
                float segLen = (float) Math.hypot(px[i + 1] - px[i], py[i + 1] - py[i]);
                float cycle = (accum + phase * 1.15F) % 10.0F;
                if (cycle < 5.8F) {
                    emitRibbonSegment(vc, pose,
                            px[i], py[i], nx[i], ny[i],
                            px[i + 1], py[i + 1], nx[i + 1], ny[i + 1],
                            halfW, aa, argb, zero);
                }
                accum += segLen;
            }
        }

        // 终点柔和光晕圆点 + 精细方向小箭头
        float endTx = px[steps] - px[Math.max(0, steps - 2)];
        float endTy = py[steps] - py[Math.max(0, steps - 2)];
        float endLen = (float) Math.hypot(endTx, endTy);
        if (endLen > 1e-4F) {
            float ux = endTx / endLen;
            float uy = endTy / endLen;
            float vx = -uy;
            float vy = ux;
            float arrowLen = Math.max(3.2F, thickness * 2.1F);
            float arrowHalf = Math.max(2.0F, thickness * 1.3F);
            float tipX = x2;
            float tipY = y2;
            float baseX = x2 - ux * arrowLen;
            float baseY = y2 - uy * arrowLen;
            emitQuad(vc, pose,
                    tipX, tipY, argb,
                    baseX - vx * arrowHalf, baseY - vy * arrowHalf, argb,
                    baseX + ux * (arrowLen * 0.28F), baseY + uy * (arrowLen * 0.28F), argb,
                    baseX + vx * arrowHalf, baseY + vy * arrowHalf, argb);
        }
        fillCircle(g, x1, y1, Math.max(1.5F, thickness * 0.9F), argb);
    }

    private static void emitRibbonPolyline(VertexConsumer vc, Matrix4f pose,
                                           float[] px, float[] py, float[] nx, float[] ny,
                                           int steps, float halfW, float aa, int argb) {
        int zero = argb & 0x00FFFFFF;
        for (int i = 0; i < steps; i++) {
            emitRibbonSegment(vc, pose,
                    px[i], py[i], nx[i], ny[i],
                    px[i + 1], py[i + 1], nx[i + 1], ny[i + 1],
                    halfW, aa, argb, zero);
        }
    }

    private static void emitRibbonSegment(VertexConsumer vc, Matrix4f pose,
                                          float x0, float y0, float nx0, float ny0,
                                          float x1, float y1, float nx1, float ny1,
                                          float halfW, float aa, int argb, int zero) {
        float lx0 = x0 + nx0 * halfW, ly0 = y0 + ny0 * halfW;
        float rx0 = x0 - nx0 * halfW, ry0 = y0 - ny0 * halfW;
        float lx1 = x1 + nx1 * halfW, ly1 = y1 + ny1 * halfW;
        float rx1 = x1 - nx1 * halfW, ry1 = y1 - ny1 * halfW;
        // 实心主线芯（正面绕序：lx0 -> lx1 -> rx1 -> rx0）
        emitQuad(vc, pose, lx0, ly0, argb, lx1, ly1, argb, rx1, ry1, argb, rx0, ry0, argb);
        // 两侧 1 物理像素抗锯齿羽化带
        float outerW = halfW + aa;
        float olx0 = x0 + nx0 * outerW, oly0 = y0 + ny0 * outerW;
        float orx0 = x0 - nx0 * outerW, ory0 = y0 - ny0 * outerW;
        float olx1 = x1 + nx1 * outerW, oly1 = y1 + ny1 * outerW;
        float orx1 = x1 - nx1 * outerW, ory1 = y1 - ny1 * outerW;
        emitQuad(vc, pose, olx0, oly0, zero, olx1, oly1, zero, lx1, ly1, argb, lx0, ly0, argb);
        emitQuad(vc, pose, rx0, ry0, argb, rx1, ry1, argb, orx1, ory1, zero, orx0, ory0, zero);
    }

    /** 绘制单段抗锯齿矢量线段。 */
    public static void drawAntiAliasedSegment(GuiGraphics g, float x0, float y0, float x1, float y1,
                                              float thickness, int argb) {
        if ((argb >>> 24) == 0) return;
        float dx = x1 - x0;
        float dy = y1 - y0;
        float len = (float) Math.hypot(dx, dy);
        if (len < 1e-4F) return;
        float nx = -dy / len;
        float ny = dx / len;
        VertexConsumer vc = g.bufferSource().getBuffer(RenderType.gui());
        Matrix4f pose = g.pose().last().pose();
        float aa = Math.max(0.35F, physicalPixel() * 0.9F);
        emitRibbonSegment(vc, pose, x0, y0, nx, ny, x1, y1, nx, ny,
                Math.max(0.3F, thickness * 0.48F), aa, argb, argb & 0x00FFFFFF);
    }

    public static int lerpColor(int a, int b, float t) {
        float k = Math.clamp(t, 0.0F, 1.0F);
        int aa = (a >>> 24) & 0xFF, ar = (a >>> 16) & 0xFF, ag = (a >>> 8) & 0xFF, ab = a & 0xFF;
        int ba = (b >>> 24) & 0xFF, br = (b >>> 16) & 0xFF, bg = (b >>> 8) & 0xFF, bb = b & 0xFF;
        int ca = Math.round(aa + (ba - aa) * k);
        int cr = Math.round(ar + (br - ar) * k);
        int cg = Math.round(ag + (bg - ag) * k);
        int cb = Math.round(ab + (bb - ab) * k);
        return (ca << 24) | (cr << 16) | (cg << 8) | cb;
    }

    public static int withAlpha(int rgbOrArgb, int alpha0to255) {
        return ((Math.clamp(alpha0to255, 0, 255)) << 24) | (rgbOrArgb & 0x00FFFFFF);
    }

    public static String ellipsize(Font font, String text, int maxWidth) {
        if (text == null) return "";
        if (maxWidth <= 6) return "";
        if (font.width(text) <= maxWidth) return text;
        int ellW = font.width("…");
        if (maxWidth <= ellW) return "…";
        return font.plainSubstrByWidth(text, maxWidth - ellW) + "…";
    }

    public static boolean inRect(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    public static void drawHoverTooltip(GuiGraphics g, Font font, int mouseX, int mouseY, Component... lines) {
        if (lines == null || lines.length == 0) return;
        g.renderComponentTooltip(font, java.util.List.of(lines), mouseX, mouseY);
    }
}
