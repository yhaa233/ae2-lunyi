package com.dianzhong.lunyi.client;

import appeng.client.gui.me.crafting.CraftConfirmScreen;
import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.compat.ae2.LongCraftConfirmMenu;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ContainerScreenEvent;

@EventBusSubscriber(modid = ae2lunyi.MODID, value = Dist.CLIENT)
public final class CraftPlannerBadge {
    private static final Component NAME = Component.translatable("gui.ae2_lunyi.planner.lunyi");
    private static final int HEIGHT = 16;
    private static final int ACCENT = 0xFF67F5E1;

    private CraftPlannerBadge() {}

    @SubscribeEvent
    public static void render(ContainerScreenEvent.Render.Foreground event) {
        var container = event.getContainerScreen();
        if (!(container.getMenu() instanceof LongCraftConfirmMenu menu) || !menu.ae2lunyi$usesLunyiPlanner()
                || !(container instanceof CraftConfirmScreen screen) || screen.getMenu().getPlan() == null) {
            return;
        }

        var style = screen.getStyle();
        var bounds = new Rect2i(0, 0, screen.getXSize(), screen.getYSize());
        var start = style.getWidget("start");
        var cancel = style.getWidget("cancel");
        var startPos = start.resolve(bounds);
        int left = cancel.resolve(bounds).getX() + cancel.getWidth() + 4;
        int right = startPos.getX() - 4;
        int y = startPos.getY() + (start.getHeight() - HEIGHT) / 2;

        // AE2LT's expanded report reserves the entire bottom row for buttons.
        if (style.getText().containsKey("bytes_used")) {
            right = startPos.getX() + start.getWidth();
            left = right - 94;
            y = 6;
        }
        if (right - left < 48) return;

        var font = Minecraft.getInstance().font;
        int textWidth = font.width(NAME);
        int width = Math.min(right - left, textWidth + 28);
        int x = left + (right - left - width) / 2;
        var graphics = event.getGuiGraphics();
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0);
        drawPanel(graphics, width);
        float scale = Math.min(1f, (width - 22f) / Math.max(1, textWidth));
        graphics.pose().translate(19, Math.round((HEIGHT - font.lineHeight * scale) / 2), 0);
        graphics.pose().scale(scale, scale, 1);
        graphics.drawString(font, NAME, 0, 0, 0xFFE1FFFA, false);
        graphics.pose().popPose();
    }

    private static void drawPanel(GuiGraphics g, int width) {
        // Recessed pixel bezel with two inputs feeding a single output.
        g.fill(1, 0, width - 1, HEIGHT, 0xFF38384D);
        g.fill(0, 1, width, HEIGHT - 1, 0xFF38384D);
        g.fill(1, HEIGHT - 1, width - 1, HEIGHT, 0xFFF0F0FA);
        g.fillGradient(1, 1, width - 1, HEIGHT - 1, 0xFF212436, 0xFF34455C);
        g.fill(5, 4, 10, 5, 0xFF47ABBA);
        g.fill(5, 10, 10, 11, 0xFF47ABBA);
        g.fill(9, 5, 10, 10, 0xFF47ABBA);
        g.fill(10, 7, 13, 8, 0xFF47ABBA);
        g.fill(4, 3, 7, 6, ACCENT);
        g.fill(4, 9, 7, 12, ACCENT);
        g.fill(12, 6, 15, 9, ACCENT);
        g.fill(13, 7, 14, 8, 0xFFFFFFFF);
    }
}
