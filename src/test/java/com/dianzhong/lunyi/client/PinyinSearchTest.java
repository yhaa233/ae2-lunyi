package com.dianzhong.lunyi.client;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class PinyinSearchTest {

    @Test
    void matchesEntityNamesByFullPinyinInitialsAndMixed() {
        var dragon = PinyinSearch.compile("末影龙", "minecraft:ender_dragon");
        assertTrue(PinyinSearch.matchesBuiltIn(dragon, "末影龙"));
        assertTrue(PinyinSearch.matchesBuiltIn(dragon, "ender"));
        assertTrue(PinyinSearch.matchesBuiltIn(dragon, "moyinglong"));
        assertTrue(PinyinSearch.matchesBuiltIn(dragon, "moying"));
        assertTrue(PinyinSearch.matchesBuiltIn(dragon, "moyin"));
        assertTrue(PinyinSearch.matchesBuiltIn(dragon, "yinglong"));
        assertTrue(PinyinSearch.matchesBuiltIn(dragon, "myl"));
        assertTrue(PinyinSearch.matchesBuiltIn(dragon, "yl"));
        assertTrue(PinyinSearch.matchesBuiltIn(dragon, "moyl"));
        assertTrue(PinyinSearch.matchesBuiltIn(dragon, "myingl"));
        assertTrue(PinyinSearch.matchesBuiltIn(dragon, "末yl"));
        assertTrue(PinyinSearch.matchesBuiltIn(dragon, "m影l"));
        assertFalse(PinyinSearch.matchesBuiltIn(dragon, "jiangshi"));
        assertFalse(PinyinSearch.matchesBuiltIn(dragon, "kl"));

        var piglin = PinyinSearch.compile("猪灵蛮兵", "minecraft:piglin_brute");
        assertTrue(PinyinSearch.matchesBuiltIn(piglin, "zlmb"));
        assertTrue(PinyinSearch.matchesBuiltIn(piglin, "zhlmb"));
        assertTrue(PinyinSearch.matchesBuiltIn(piglin, "zhuling"));
        assertTrue(PinyinSearch.matchesBuiltIn(piglin, "zhl"));
    }

    @Test
    void matchesPotionsEnchantsAndStructures() {
        var strength = PinyinSearch.compile("力量", "minecraft:strength");
        assertTrue(PinyinSearch.matchesBuiltIn(strength, "ll"));
        assertTrue(PinyinSearch.matchesBuiltIn(strength, "liliang"));
        assertTrue(PinyinSearch.matchesBuiltIn(strength, "lilia"));
        assertTrue(PinyinSearch.matchesBuiltIn(strength, "strength"));

        var sharpness = PinyinSearch.compile("锋利", "minecraft:sharpness");
        assertTrue(PinyinSearch.matchesBuiltIn(sharpness, "fl"));
        assertTrue(PinyinSearch.matchesBuiltIn(sharpness, "fengli"));
        assertTrue(PinyinSearch.matchesBuiltIn(sharpness, "fengl"));
        assertTrue(PinyinSearch.matchesBuiltIn(sharpness, "feng利"));

        var mending = PinyinSearch.compile("经验修补", "minecraft:mending");
        assertTrue(PinyinSearch.matchesBuiltIn(mending, "jyxb"));
        assertTrue(PinyinSearch.matchesBuiltIn(mending, "jingyanxiubu"));
        assertTrue(PinyinSearch.matchesBuiltIn(mending, "xiubu"));
        assertTrue(PinyinSearch.matchesBuiltIn(mending, "xb"));

        var ancientCity = PinyinSearch.compile("古代城市", "minecraft:ancient_city");
        assertTrue(PinyinSearch.matchesBuiltIn(ancientCity, "gdcs"));
        assertTrue(PinyinSearch.matchesBuiltIn(ancientCity, "gudaichengshi"));
        assertTrue(PinyinSearch.matchesBuiltIn(ancientCity, "gdchsh"));
        assertTrue(PinyinSearch.matchesBuiltIn(ancientCity, "ancient"));
    }

    @Test
    void supportsVAndUForUmlautAndPolyphones() {
        var witch = PinyinSearch.compile("女巫", "minecraft:witch");
        assertTrue(PinyinSearch.matchesBuiltIn(witch, "nvwu"));
        assertTrue(PinyinSearch.matchesBuiltIn(witch, "nuwu"));
        assertTrue(PinyinSearch.matchesBuiltIn(witch, "nw"));

        var looting = PinyinSearch.compile("掠夺", "minecraft:looting");
        assertTrue(PinyinSearch.matchesBuiltIn(looting, "lueduo"));
        assertTrue(PinyinSearch.matchesBuiltIn(looting, "lveduo"));
        assertTrue(PinyinSearch.matchesBuiltIn(looting, "ld"));

        var efficiency = PinyinSearch.compile("效率", "minecraft:efficiency");
        assertTrue(PinyinSearch.matchesBuiltIn(efficiency, "xiaolv"));
        assertTrue(PinyinSearch.matchesBuiltIn(efficiency, "xiaolu"));
        assertTrue(PinyinSearch.matchesBuiltIn(efficiency, "xl"));

        var bastion = PinyinSearch.compile("堡垒遗迹", "minecraft:bastion_remnant");
        assertTrue(PinyinSearch.matchesBuiltIn(bastion, "blyj"));
        assertTrue(PinyinSearch.matchesBuiltIn(bastion, "baolei"));

        var rebirth = PinyinSearch.compile("重生", "test:rebirth");
        assertTrue(PinyinSearch.matchesBuiltIn(rebirth, "chongsheng"));
        assertTrue(PinyinSearch.matchesBuiltIn(rebirth, "cs"));
        assertTrue(PinyinSearch.matchesBuiltIn(rebirth, "zhongsheng"));
        assertTrue(PinyinSearch.matchesBuiltIn(rebirth, "zs"));
    }

    @Test
    void matchesMultiTermQueries() {
        var plainsVillage = PinyinSearch.compile("平原村庄", "minecraft:village_plains");
        assertTrue(PinyinSearch.matchesAll(plainsVillage, PinyinSearch.splitTerms("pingyuan cz")));
        assertTrue(PinyinSearch.matchesAll(plainsVillage, PinyinSearch.splitTerms("minecraft cz")));
        assertTrue(PinyinSearch.matchesAll(plainsVillage, PinyinSearch.splitTerms("   ")));
        assertFalse(PinyinSearch.matchesAll(plainsVillage, PinyinSearch.splitTerms("shamo cz")));
    }
}
