package com.dianzhong.lunyi.compat.ae2.planner;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PlannerDiagnosticsTest {

    @Test
    void humanizesInternalValidatorCodesIntoPlainChinese() {
        String stale = PlannerDiagnostics.humanizeReason("STALE: recipe modified");
        assertTrue(stale.contains("重新编码"));
        assertFalse(stale.contains("STALE"));

        String forged = PlannerDiagnostics.humanizeReason("not a real recipe (FORGED)");
        assertTrue(forged.contains("真实配方"));
        assertFalse(forged.contains("FORGED"));

        String unknown = PlannerDiagnostics.humanizeReason("could not be verified");
        assertTrue(unknown.contains("核验"));

        assertEquals("样板已过期", PlannerDiagnostics.validationBadge("STALE"));
        assertEquals("配方正常", PlannerDiagnostics.validationBadge("OK"));
    }

    @Test
    void friendlyPatternTypesTranslateEnglishClassNamesToChinese() {
        assertEquals("工作台合成样板", PlannerDiagnostics.friendlyPatternType("AECraftingPattern"));
        assertEquals("机器处理样板", PlannerDiagnostics.friendlyPatternType("AEProcessingPattern"));
        assertEquals("锻造台样板", PlannerDiagnostics.friendlyPatternType("AESmithingTablePattern"));
    }
}
