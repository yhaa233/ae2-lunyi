package com.dianzhong.lunyi.client;

import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;

final class ScepterListScrollbar extends AbstractWidget {
    private static final int WIDTH = 8;
    private final int visibleRows;
    private final IntSupplier totalRows;
    private final IntSupplier offset;
    private final IntConsumer scrollTo;
    private boolean dragging;
    private double grabOffset;

    ScepterListScrollbar(int right, int top, int listHeight, int visibleRows,
                         IntSupplier totalRows, IntSupplier offset, IntConsumer scrollTo) {
        super(right - WIDTH, top + 1, WIDTH, listHeight - 2, Component.empty());
        this.visibleRows = visibleRows;
        this.totalRows = totalRows;
        this.offset = offset;
        this.scrollTo = scrollTo;
    }

    private int maxScroll() {
        return Math.max(0, totalRows.getAsInt() - visibleRows);
    }

    private int thumbHeight(int max) {
        return Math.max(16, height * visibleRows / (visibleRows + max));
    }

    private double thumbTop(int max) {
        return getY() + (height - thumbHeight(max)) * (double) offset.getAsInt() / max;
    }

    @Override
    protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int max = maxScroll();
        active = max > 0;
        if (!active) {
            dragging = false;
            return;
        }
        int x = getX() + 2;
        int y = (int) Math.round(thumbTop(max));
        graphics.fill(x, getY(), x + 4, getY() + height, 0x88241809);
        graphics.fill(x, y, x + 4, y + thumbHeight(max), dragging || isHovered() ? 0xFFFFD878 : 0xFFDCA842);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int max = maxScroll();
        if (button != 0 || max == 0 || !clicked(mouseX, mouseY)) return false;

        dragging = true;
        double top = thumbTop(max);
        int thumb = thumbHeight(max);
        if (mouseY >= Math.round(top) && mouseY < Math.round(top) + thumb) {
            // Preserve the fractional position when many rows share a single pixel.
            grabOffset = mouseY - top;
        } else {
            grabOffset = thumb / 2.0;
            moveThumb(mouseY, max);
        }
        return true;
    }

    private void moveThumb(double mouseY, int max) {
        double fraction = (mouseY - getY() - grabOffset) / (height - thumbHeight(max));
        scrollTo.accept(Math.clamp(Math.round(fraction * max), 0, max));
    }

    @Override
    protected void onDrag(double mouseX, double mouseY, double dragX, double dragY) {
        int max = maxScroll();
        if (max == 0) dragging = false;
        if (dragging) moveThumb(mouseY, max);
    }

    @Override
    public void onRelease(double mouseX, double mouseY) {
        dragging = false;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        output.add(NarratedElementType.TITLE, Component.literal((offset.getAsInt() + 1) + " / " + totalRows.getAsInt()));
    }
}
