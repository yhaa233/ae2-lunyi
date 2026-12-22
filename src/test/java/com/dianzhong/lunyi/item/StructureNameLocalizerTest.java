package com.dianzhong.lunyi.item;

import static org.junit.jupiter.api.Assertions.*;

import com.dianzhong.lunyi.client.PinyinSearch;
import org.junit.jupiter.api.Test;

class StructureNameLocalizerTest {

    @Test
    void translatesCommonModStructurePathsIntoNaturalChinese() {
        assertEquals("蘑菇岛村庄", StructureNameLocalizer.translatePathToChinese("village_mushroom"));
        assertEquals("针叶林前哨站", StructureNameLocalizer.translatePathToChinese("outpost_taiga"));
        assertEquals("冰霜废弃矿井", StructureNameLocalizer.translatePathToChinese("mineshaft_icy"));
        assertEquals("烈焰竞技场", StructureNameLocalizer.translatePathToChinese("burning_arena"));
        assertEquals("唤魔者堡垒", StructureNameLocalizer.translatePathToChinese("evoker_fort"));
        assertEquals("苍穹星舰", StructureNameLocalizer.translatePathToChinese("firmament_starship"));
        assertEquals("月球高塔", StructureNameLocalizer.translatePathToChinese("lunar_tower"));
        assertEquals("火星地牢", StructureNameLocalizer.translatePathToChinese("martian_dungeons"));
        assertEquals("黑森林神殿", StructureNameLocalizer.translatePathToChinese("pyramid_dark_forest"));
        assertEquals("雪原高塔 2", StructureNameLocalizer.translatePathToChinese("snowy_tower_2"));
    }

    @Test
    void returnsNullWhenNoKnownTokensMatch() {
        assertNull(StructureNameLocalizer.translatePathToChinese("xyzzy_quux"));
        assertNull(StructureNameLocalizer.translatePathToChinese(""));
        assertNull(StructureNameLocalizer.translatePathToChinese(null));
    }

    @Test
    void autoTranslatedStructureNamesWorkWithPinyinSearch() {
        String name = StructureNameLocalizer.translatePathToChinese("village_mushroom");
        assertNotNull(name);
        var target = PinyinSearch.compile(name, "repurposed_structures:village_mushroom");
        assertTrue(PinyinSearch.matchesAll(target, PinyinSearch.splitTerms("mgdcz")));
        assertTrue(PinyinSearch.matchesAll(target, PinyinSearch.splitTerms("mogu cz")));
        assertTrue(PinyinSearch.matchesAll(target, PinyinSearch.splitTerms("village")));
    }
}
