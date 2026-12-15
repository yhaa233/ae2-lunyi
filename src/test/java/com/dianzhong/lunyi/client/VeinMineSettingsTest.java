package com.dianzhong.lunyi.client;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.lwjgl.glfw.GLFW;

class VeinMineSettingsTest {

    @Test
    void veinMineDefaultsAndKeyDisplayWorkCleanly() {
        assertEquals(GLFW.GLFW_KEY_GRAVE_ACCENT, ClientSettings.veinMineKey);
        assertEquals(64, ClientSettings.DEFAULT_VEIN_MINE_SIZE);
        assertEquals("~", ClientSettings.keyName(GLFW.GLFW_KEY_GRAVE_ACCENT));
        assertEquals(ClientSettings.MIN_VEIN_MINE_SIZE, ClientSettings.clampVeinMineSize(-10));
        assertEquals(ClientSettings.MAX_VEIN_MINE_SIZE, ClientSettings.clampVeinMineSize(99999));
        assertEquals(64, ClientSettings.clampVeinMineSize(64));
    }

    @Test
    void configScreenStepsVeinMineSizePresetsAndFineSteps() {
        assertEquals(96, WheelchairConfigScreen.stepVeinMineSize(64, false, false));
        assertEquals(48, WheelchairConfigScreen.stepVeinMineSize(64, true, false));
        assertEquals(128, WheelchairConfigScreen.stepVeinMineSize(96, false, false));
        assertEquals(ClientSettings.MIN_VEIN_MINE_SIZE, WheelchairConfigScreen.stepVeinMineSize(1, true, false));
        assertEquals(ClientSettings.MAX_VEIN_MINE_SIZE, WheelchairConfigScreen.stepVeinMineSize(2048, false, false));

        // Shift 精细微调 ±1
        assertEquals(65, WheelchairConfigScreen.stepVeinMineSize(64, false, true));
        assertEquals(63, WheelchairConfigScreen.stepVeinMineSize(64, true, true));
        assertEquals(1, WheelchairConfigScreen.stepVeinMineSize(1, true, true));
        assertEquals(2048, WheelchairConfigScreen.stepVeinMineSize(2048, false, true));
    }
}
