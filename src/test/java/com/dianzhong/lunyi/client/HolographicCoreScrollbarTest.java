package com.dianzhong.lunyi.client;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class HolographicCoreScrollbarTest {

    @Test
    void thumbHeightAndTopCoverFullScrollRange() {
        int barY = 53;
        int barH = HolographicCoreScreen.BIO_SCROLLBAR_H; // 148
        int totalRows = 24;
        int visibleRows = 6;

        int thumbH = HolographicCoreScreen.scrollbarThumbHeight(barH, totalRows, visibleRows);
        assertEquals(barH * visibleRows / totalRows, thumbH);
        assertEquals(barY, HolographicCoreScreen.scrollbarThumbTop(barY, barH, totalRows, visibleRows, 0), 1e-6);
        assertEquals(barY + barH - thumbH,
                HolographicCoreScreen.scrollbarThumbTop(barY, barH, totalRows, visibleRows, totalRows - visibleRows),
                1e-6);
    }

    @Test
    void minimumThumbHeightIsEnforcedForVeryLargeLists() {
        int barH = HolographicCoreScreen.BIO_SCROLLBAR_H;
        int thumbH = HolographicCoreScreen.scrollbarThumbHeight(barH, 5000, 6);
        assertEquals(HolographicCoreScreen.BIO_SCROLLBAR_MIN_THUMB_H, thumbH);
    }

    @Test
    void draggingThumbPreservesGrabOffsetWithoutSnapping() {
        int barY = 53;
        int barH = HolographicCoreScreen.BIO_SCROLLBAR_H;
        int totalRows = 1006;
        int visibleRows = 6;
        int currentOffset = 503;

        double thumbTop = HolographicCoreScreen.scrollbarThumbTop(barY, barH, totalRows, visibleRows, currentOffset);
        double clickY = Math.round(thumbTop) + 5.0;
        assertTrue(HolographicCoreScreen.isPointOnThumb(clickY, barY, barH, totalRows, visibleRows, currentOffset));

        double grabOffset = clickY - thumbTop;
        // Dragging horizontally with same Y must keep the exact same scroll offset.
        assertEquals(currentOffset,
                HolographicCoreScreen.scrollbarOffsetForMouse(clickY, barY, barH, totalRows, visibleRows, grabOffset));

        // Dragging above top clamps to 0; dragging below bottom clamps to maxScroll.
        assertEquals(0,
                HolographicCoreScreen.scrollbarOffsetForMouse(barY - 50, barY, barH, totalRows, visibleRows, grabOffset));
        assertEquals(totalRows - visibleRows,
                HolographicCoreScreen.scrollbarOffsetForMouse(barY + barH + 50, barY, barH, totalRows, visibleRows, grabOffset));
    }

    @Test
    void clickingTrackJumpsToClickedPosition() {
        int barY = 53;
        int barH = HolographicCoreScreen.BIO_SCROLLBAR_H;
        int totalRows = 30;
        int visibleRows = 6;
        int thumbH = HolographicCoreScreen.scrollbarThumbHeight(barH, totalRows, visibleRows);

        double clickBottomTrack = barY + barH - 2;
        assertFalse(HolographicCoreScreen.isPointOnThumb(clickBottomTrack, barY, barH, totalRows, visibleRows, 0));

        int jumped = HolographicCoreScreen.scrollbarOffsetForMouse(
                clickBottomTrack, barY, barH, totalRows, visibleRows, thumbH / 2.0);
        assertEquals(totalRows - visibleRows, jumped);

        int mid = HolographicCoreScreen.scrollbarOffsetForMouse(
                barY + barH / 2.0, barY, barH, totalRows, visibleRows, thumbH / 2.0);
        assertEquals((totalRows - visibleRows) / 2, mid);
    }

    @Test
    void fitsWithoutScrollReturnsZeroOffset() {
        int barY = 53;
        int barH = HolographicCoreScreen.BIO_SCROLLBAR_H;
        assertEquals(0, HolographicCoreScreen.scrollbarOffsetForMouse(120, barY, barH, 6, 6, 7));
        assertEquals(0, HolographicCoreScreen.scrollbarOffsetForMouse(120, barY, barH, 3, 6, 7));
    }
}
