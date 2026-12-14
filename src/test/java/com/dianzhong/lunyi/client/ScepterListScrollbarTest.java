package com.dianzhong.lunyi.client;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import net.minecraft.client.gui.components.events.AbstractContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import org.junit.jupiter.api.Test;

class ScepterListScrollbarTest {
    private int total = 100;
    private int left;
    private int right;
    private final ScepterListScrollbar first = new ScepterListScrollbar(100, 9, 102, 10,
            () -> total, () -> left, value -> left = value);
    private final ScepterListScrollbar second = new ScepterListScrollbar(200, 9, 102, 10,
            () -> total, () -> right, value -> right = value);
    private final AbstractContainerEventHandler panel = new AbstractContainerEventHandler() {
        @Override
        public List<? extends GuiEventListener> children() {
            return List.of(first, second);
        }
    };

    @Test
    void dragStaysInOriginalColumnUntilReleasedOutside() {
        assertTrue(panel.mouseClicked(96, 18, 0));
        assertTrue(panel.mouseDragged(196, 60, 0, 100, 42));
        assertEquals(45, left);
        assertEquals(0, right);
        panel.mouseDragged(196, 160, 0, 0, 100);
        assertEquals(90, left);
        assertTrue(panel.mouseReleased(196, 160, 0));
        assertFalse(panel.mouseDragged(96, 18, 0, -100, -142));
        assertEquals(90, left);
    }

    @Test
    void clickingTrackSeeksThenAllowsDraggingToTop() {
        assertTrue(panel.mouseClicked(196, 60, 0));
        assertEquals(45, right);
        panel.mouseDragged(196, -10, 0, 0, -70);
        assertEquals(0, right);
        assertEquals(0, left);
    }

    @Test
    void grabbingThumbDoesNotSnapWhenManyRowsShareAPixel() {
        total = 10010;
        left = 5017;
        assertTrue(panel.mouseClicked(96, 66, 0));
        assertEquals(5017, left);
        panel.mouseDragged(110, 66, 0, 14, 0);
        assertEquals(5017, left);
    }

    @Test
    void ignoresOtherButtonsAndListsThatFitAfterFiltering() {
        assertFalse(panel.mouseClicked(96, 60, 1));
        assertFalse(panel.mouseClicked(91, 60, 0));
        total = 10;
        assertFalse(panel.mouseClicked(96, 60, 0));
        total = 11;
        assertTrue(panel.mouseClicked(96, 109, 0));
        assertEquals(1, left);
    }
}
