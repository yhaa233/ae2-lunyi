package com.dianzhong.lunyi.item;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;

/**
 * 创世模式「创造权能」结构名称本地化工具：
 * <ol>
 *   <li>优先读取模组或汉化资源包提供的标准翻译键（{@code structure.<ns>.<path>} 等）；</li>
 *   <li>其次读取本模组内置的中文结构译名键（{@code gui.ae2_lunyi.scepter.structure_name.<ns>.<path>}）；</li>
 *   <li>若客户端当前语言为中文且仍未命中，则按词组与地形/建筑词典对英文结构路径进行可读汉化，
 *       确保未提供翻译键的整合包结构也能以中文显示并支持拼音搜索。</li>
 * </ol>
 */
public final class StructureNameLocalizer {
    private static final String AUTO_TRANSLATE_FLAG_KEY = "gui.ae2_lunyi.scepter.structure_auto_translate";
    private static final String BUILTIN_PREFIX = "gui.ae2_lunyi.scepter.structure_name.";

    /** 优先匹配的多词固定译名（按两词/三词短语归并，键用下划线连接）。 */
    private static final Map<String, String> PHRASES = buildPhrases();
    /** 结构主体名词（在中文中放在修饰词之后，如 village_plains -> 平原村庄）。 */
    private static final Map<String, String> HEAD_NOUNS = buildHeadNouns();
    /** 地形、材质、生物、阵营、状态等修饰词（在中文中放在主体名词之前）。 */
    private static final Map<String, String> MODIFIERS = buildModifiers();
    /** 无实义虚词或版本号前缀。 */
    private static final Map<String, Boolean> FILLER_WORDS = Map.of(
            "the", Boolean.TRUE,
            "of", Boolean.TRUE,
            "a", Boolean.TRUE,
            "an", Boolean.TRUE,
            "in", Boolean.TRUE,
            "on", Boolean.TRUE,
            "at", Boolean.TRUE,
            "and", Boolean.TRUE,
            "with", Boolean.TRUE,
            "structure", Boolean.TRUE
    );

    private StructureNameLocalizer() {}

    /**
     * 解析结构的本地化显示名（供客户端界面与拼音搜索使用）。
     */
    public static String displayName(String idStr) {
        if (idStr == null || idStr.isEmpty()) return "";
        int colon = idStr.indexOf(':');
        String ns = colon >= 0 ? idStr.substring(0, colon) : "minecraft";
        String path = colon >= 0 ? idStr.substring(colon + 1) : idStr;
        String normPath = path.replace('/', '.');

        Language lang = Language.getInstance();
        String direct = lookupLang(lang, ns, path, normPath);
        if (direct != null) {
            return direct;
        }

        if (lang.has(AUTO_TRANSLATE_FLAG_KEY)) {
            String auto = translatePathToChinese(path);
            if (auto != null && !auto.isEmpty()) {
                return auto;
            }
        }
        return path;
    }

    /**
     * 构造可供服务端发往客户端渲染的 {@link Component}（优先交由客户端语言文件解析）。
     */
    public static Component displayComponent(String idStr) {
        if (idStr == null || idStr.isEmpty()) return Component.empty();
        int colon = idStr.indexOf(':');
        String ns = colon >= 0 ? idStr.substring(0, colon) : "minecraft";
        String path = colon >= 0 ? idStr.substring(colon + 1) : idStr;
        String normPath = path.replace('/', '.');

        Language lang = Language.getInstance();
        String modKey = "structure." + ns + "." + normPath;
        if (lang.has(modKey)) {
            return Component.translatable(modKey);
        }
        String builtinKey = BUILTIN_PREFIX + ns + "." + normPath;
        if (lang.has(builtinKey)) {
            return Component.translatable(builtinKey);
        }
        // 在服务端（通常只有 en_us）下也把内置键发给客户端，让中文客户端自行查 zh_cn.json
        if ("minecraft".equals(ns) || "ae2_lunyi".equals(ns) || "ae2".equals(ns) || "ae2lt".equals(ns)) {
            return Component.translatableWithFallback(builtinKey, path);
        }
        return Component.translatableWithFallback(modKey, path);
    }

    private static String lookupLang(Language lang, String ns, String path, String normPath) {
        String[] keys = {
                "structure." + ns + "." + normPath,
                "structure." + ns + "/" + path,
                "structures." + ns + "." + normPath,
                "worldgen.structure." + ns + "." + normPath,
                BUILTIN_PREFIX + ns + "." + normPath
        };
        for (String key : keys) {
            if (lang.has(key)) {
                return lang.getOrDefault(key);
            }
        }
        return null;
    }

    /**
     * 将英文结构路径（如 {@code village_mushroom}、{@code burning_arena}、{@code dungeons/ice_tower}）
     * 翻译为自然顺序的中文名称。若没有任何词元命中词典，则返回 {@code null}。
     */
    static String translatePathToChinese(String path) {
        if (path == null || path.isEmpty()) return null;
        String[] rawTokens = path.toLowerCase(Locale.ROOT).split("[_/\\-]+");
        List<String> tokens = new ArrayList<>(rawTokens.length);
        for (String t : rawTokens) {
            if (!t.isEmpty() && !FILLER_WORDS.containsKey(t)) {
                tokens.add(t);
            }
        }
        if (tokens.isEmpty()) return null;

        List<String> prefixMods = new ArrayList<>();
        List<String> heads = new ArrayList<>();
        List<String> trailingNums = new ArrayList<>();
        int matched = 0;

        int i = 0;
        while (i < tokens.size()) {
            // 尝试 3 词与 2 词固定短语
            String phraseHit = null;
            int phraseLen = 0;
            if (i + 2 < tokens.size()) {
                String k3 = tokens.get(i) + "_" + tokens.get(i + 1) + "_" + tokens.get(i + 2);
                phraseHit = PHRASES.get(k3);
                if (phraseHit != null) phraseLen = 3;
            }
            if (phraseHit == null && i + 1 < tokens.size()) {
                String k2 = tokens.get(i) + "_" + tokens.get(i + 1);
                phraseHit = PHRASES.get(k2);
                if (phraseHit != null) phraseLen = 2;
            }
            if (phraseHit != null) {
                matched += phraseLen;
                // 若短语以常见建筑名结尾则归入主体，否则视为地形/修饰短语
                String lastWord = tokens.get(i + phraseLen - 1);
                if (HEAD_NOUNS.containsKey(lastWord)) {
                    addIfNotDuplicate(heads, phraseHit);
                } else {
                    addIfNotDuplicate(prefixMods, phraseHit);
                }
                i += phraseLen;
                continue;
            }

            String tok = tokens.get(i);
            i++;

            if (tok.matches("\\d+")) {
                trailingNums.add(tok);
                continue;
            }

            String mod = MODIFIERS.get(tok);
            if (mod != null) {
                matched++;
                if (!mod.isEmpty()) {
                    addIfNotDuplicate(prefixMods, mod);
                }
                continue;
            }

            String head = HEAD_NOUNS.get(tok);
            if (head != null) {
                matched++;
                if (!head.isEmpty()) {
                    addIfNotDuplicate(heads, head);
                }
                continue;
            }

            // 尝试去复数 s/es 再查一次
            String singular = toSingular(tok);
            if (singular != null) {
                mod = MODIFIERS.get(singular);
                if (mod != null) {
                    matched++;
                    if (!mod.isEmpty()) addIfNotDuplicate(prefixMods, mod);
                    continue;
                }
                head = HEAD_NOUNS.get(singular);
                if (head != null) {
                    matched++;
                    if (!head.isEmpty()) addIfNotDuplicate(heads, head);
                    continue;
                }
            }

            // 未命中的专有名词原样保留，放在主体前作为标识
            prefixMods.add(tok);
        }

        if (matched == 0) {
            return null;
        }

        StringBuilder out = new StringBuilder();
        for (String p : prefixMods) {
            appendSmart(out, p);
        }
        for (String h : heads) {
            appendSmart(out, h);
        }
        for (String num : trailingNums) {
            if (out.length() > 0) out.append(' ');
            out.append(num);
        }
        return out.length() == 0 ? null : out.toString();
    }

    private static String toSingular(String tok) {
        if (tok.length() <= 3) return null;
        if (tok.endsWith("ies")) return tok.substring(0, tok.length() - 3) + "y";
        if (tok.endsWith("es")) return tok.substring(0, tok.length() - 2);
        if (tok.endsWith("s")) return tok.substring(0, tok.length() - 1);
        return null;
    }

    private static void addIfNotDuplicate(List<String> list, String value) {
        if (list.isEmpty() || !list.get(list.size() - 1).equals(value)) {
            list.add(value);
        }
    }

    private static void appendSmart(StringBuilder sb, String part) {
        if (part.isEmpty()) return;
        if (sb.length() > 0) {
            char prev = sb.charAt(sb.length() - 1);
            char next = part.charAt(0);
            boolean prevAscii = prev < 128;
            boolean nextAscii = next < 128;
            if (prevAscii || nextAscii) {
                sb.append(' ');
            }
        }
        sb.append(part);
    }

    private static Map<String, String> buildPhrases() {
        Map<String, String> m = new HashMap<>();
        // 原版与常见整合包复合地形/结构短语
        m.put("dark_forest", "黑森林");
        m.put("flower_forest", "繁花森林");
        m.put("birch_forest", "白桦森林");
        m.put("bamboo_jungle", "竹林");
        m.put("cherry_grove", "樱花树林");
        m.put("mangrove_swamp", "红树林沼泽");
        m.put("mushroom_fields", "蘑菇岛");
        m.put("mushroom_island", "蘑菇岛");
        m.put("sunflower_plains", "向日葵平原");
        m.put("ice_spikes", "冰刺之地");
        m.put("frozen_ocean", "冻洋");
        m.put("deep_ocean", "深海");
        m.put("deep_dark", "深暗之域");
        m.put("lush_caves", "繁茂洞穴");
        m.put("dripstone_caves", "溶洞");
        m.put("crimson_forest", "绯红森林");
        m.put("warped_forest", "诡异森林");
        m.put("basalt_deltas", "玄武岩三角洲");
        m.put("nether_wastes", "下界荒地");
        m.put("soul_sand", "灵魂沙");
        m.put("soul_sand_valley", "灵魂沙峡谷");
        m.put("old_growth", "原始");
        m.put("giant_tree", "巨型树");
        m.put("stony_peaks", "裸岩山峰");
        m.put("jagged_peaks", "尖峭山峰");
        m.put("frozen_peaks", "冰封山峰");
        m.put("snowy_slopes", "积雪山坡");
        m.put("snowy_plains", "积雪平原");
        m.put("snowy_taiga", "积雪针叶林");
        m.put("windswept_hills", "风袭丘陵");
        m.put("wooded_badlands", "繁茂恶地");
        m.put("eroded_badlands", "风蚀恶地");
        m.put("warm_ocean", "暖水海洋");
        m.put("cold_ocean", "冷水海洋");

        // 常见复合结构名
        m.put("pillager_outpost", "掠夺者前哨站");
        m.put("woodland_mansion", "林地府邸");
        m.put("desert_pyramid", "沙漠神殿");
        m.put("desert_temple", "沙漠神殿");
        m.put("jungle_pyramid", "丛林神庙");
        m.put("jungle_temple", "丛林神庙");
        m.put("ocean_monument", "海底神殿");
        m.put("ocean_ruin", "海底废墟");
        m.put("ocean_ruins", "海底废墟");
        m.put("swamp_hut", "沼泽小屋");
        m.put("witch_hut", "女巫小屋");
        m.put("nether_fortress", "下界要塞");
        m.put("nether_fossil", "下界化石");
        m.put("bastion_remnant", "堡垒遗迹");
        m.put("end_city", "末地城");
        m.put("ancient_city", "古代城市");
        m.put("buried_treasure", "埋藏的宝藏");
        m.put("ruined_portal", "废弃传送门");
        m.put("trail_ruins", "古迹废墟");
        m.put("trial_chambers", "试炼密室");
        m.put("desert_well", "沙漠水井");
        m.put("monster_room", "刷怪笼地牢");
        m.put("soul_blacksmith", "灵魂铁匠铺");
        m.put("soul_black_smith", "灵魂铁匠铺");
        m.put("burning_arena", "烈焰竞技场");
        m.put("sunken_city", "沉没之城");
        m.put("cursed_pyramid", "诅咒金字塔");
        m.put("ancient_factory", "古代工厂");
        m.put("frosted_prison", "寒霜监狱");
        m.put("ruined_citadel", "破败要塞");
        m.put("acropolis", "卫城");
        m.put("alien_starship", "外星飞船");
        m.put("firmament_starship", "苍穹星舰");
        m.put("prism_impact", "虹彩行星撞击坑");
        m.put("dark_tower", "暮色高塔");
        m.put("lich_tower", "巫妖塔");
        m.put("hydra_lair", "九头蛇巢穴");
        m.put("naga_courtyard", "娜迦庭院");
        m.put("knight_stronghold", "地精骑士要塞");
        m.put("yeti_cave", "雪怪洞穴");
        m.put("aurora_palace", "冰雪女王宫殿");
        m.put("troll_cave", "巨魔洞穴");
        m.put("final_castle", "终焉城堡");
        m.put("hedge_maze", "树篱迷宫");
        m.put("hollow_hill", "空心矿丘");
        m.put("quest_grove", "任务林地");
        m.put("mushroom_tower", "蘑菇高塔");
        m.put("evoker_fort", "唤魔者堡垒");
        m.put("pyromancer_tower", "烈焰术士塔");
        m.put("mountain_tower", "山地法师塔");
        m.put("catacombs", "地下墓穴");
        m.put("impaled_icebreaker", "破冰船遗骸");
        m.put("mangrove_hut", "红树林小屋");
        m.put("heavenly_conqueror", "天界征服者");
        m.put("heavenly_challenger", "天界挑战者");
        m.put("heavenly_rider", "天界骑手");
        m.put("foundry", "大型锻造厂");
        m.put("shiraz_palace", "设拉子宫殿");
        m.put("thornborn_towers", "荆棘双塔");
        m.put("infested_temple", "虫蚀神庙");
        m.put("monastery", "修道院");
        m.put("plague_asylum", "瘟疫收容所");
        m.put("undead_pirate_ship", "亡灵海盗船");
        m.put("mechanical_nest", "机械蜂巢");
        m.put("bronze_dungeon", "青铜地牢");
        m.put("silver_dungeon", "白银地牢");
        m.put("gold_dungeon", "黄金地牢");
        m.put("oil_well", "油井");
        m.put("meteor_crater", "陨石坑");
        return m;
    }

    private static Map<String, String> buildHeadNouns() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("village", "村庄");
        m.put("town", "城镇");
        m.put("city", "城市");
        m.put("metropolis", "都市");
        m.put("settlement", "定居点");
        m.put("colony", "殖民地");
        m.put("tower", "高塔");
        m.put("watchtower", "瞭望塔");
        m.put("spire", "尖塔");
        m.put("keep", "要塞");
        m.put("castle", "城堡");
        m.put("fortress", "要塞");
        m.put("fort", "堡垒");
        m.put("stronghold", "要塞");
        m.put("citadel", "要塞");
        m.put("bastion", "堡垒");
        m.put("palace", "宫殿");
        m.put("mansion", "府邸");
        m.put("manor", "庄园");
        m.put("estate", "庄园");
        m.put("villa", "别墅");
        m.put("dungeon", "地牢");
        m.put("temple", "神庙");
        m.put("pyramid", "神殿");
        m.put("monument", "神殿");
        m.put("shrine", "神社");
        m.put("sanctuary", "圣所");
        m.put("sanctum", "圣殿");
        m.put("altar", "祭坛");
        m.put("cathedral", "大教堂");
        m.put("church", "教堂");
        m.put("chapel", "礼拜堂");
        m.put("monastery", "修道院");
        m.put("abbey", "修道院");
        m.put("ruin", "废墟");
        m.put("ruins", "废墟");
        m.put("remnant", "遗迹");
        m.put("remnants", "遗迹");
        m.put("relic", "遗迹");
        m.put("outpost", "前哨站");
        m.put("garrison", "驻军营");
        m.put("barracks", "兵营");
        m.put("camp", "营地");
        m.put("campsite", "营地");
        m.put("encampment", "营地");
        m.put("hut", "小屋");
        m.put("house", "房屋");
        m.put("cabin", "木屋");
        m.put("cottage", "农舍");
        m.put("lodge", "旅社");
        m.put("shack", "棚屋");
        m.put("shed", "棚屋");
        m.put("igloo", "雪屋");
        m.put("tent", "帐篷");
        m.put("tavern", "酒馆");
        m.put("inn", "旅馆");
        m.put("market", "集市");
        m.put("bazaar", "集市");
        m.put("shop", "商店");
        m.put("library", "图书馆");
        m.put("academy", "学院");
        m.put("school", "学院");
        m.put("lab", "实验室");
        m.put("laboratory", "实验室");
        m.put("observatory", "天文台");
        m.put("workshop", "工坊");
        m.put("forge", "锻造厂");
        m.put("foundry", "锻造厂");
        m.put("blacksmith", "铁匠铺");
        m.put("smithy", "铁匠铺");
        m.put("factory", "工厂");
        m.put("mill", "磨坊");
        m.put("windmill", "风车");
        m.put("watermill", "水车");
        m.put("sawmill", "锯木厂");
        m.put("farm", "农场");
        m.put("farmstead", "农庄");
        m.put("barn", "谷仓");
        m.put("stable", "马厩");
        m.put("greenhouse", "温室");
        m.put("garden", "花园");
        m.put("orchard", "果园");
        m.put("well", "水井");
        m.put("fountain", "喷泉");
        m.put("bridge", "桥梁");
        m.put("gate", "大门");
        m.put("gateway", "大门");
        m.put("arch", "拱门");
        m.put("archway", "拱门");
        m.put("wall", "城墙");
        m.put("portal", "传送门");
        m.put("mineshaft", "废弃矿井");
        m.put("mine", "矿场");
        m.put("quarry", "采石场");
        m.put("excavation", "挖掘场");
        m.put("fossil", "化石");
        m.put("shipwreck", "沉船");
        m.put("ship", "船只");
        m.put("vessel", "船只");
        m.put("galleon", "帆船");
        m.put("frigate", "护卫舰");
        m.put("boat", "小船");
        m.put("airship", "飞艇");
        m.put("blimp", "飞艇");
        m.put("starship", "星舰");
        m.put("spaceship", "飞船");
        m.put("station", "空间站");
        m.put("base", "基地");
        m.put("bunker", "地堡");
        m.put("harbor", "港口");
        m.put("harbour", "港口");
        m.put("port", "港口");
        m.put("dock", "码头");
        m.put("pier", "码头");
        m.put("lighthouse", "灯塔");
        m.put("crypt", "地穴");
        m.put("tomb", "陵墓");
        m.put("mausoleum", "陵墓");
        m.put("catacomb", "地下墓穴");
        m.put("graveyard", "墓地");
        m.put("cemetery", "墓地");
        m.put("vault", "宝库");
        m.put("treasury", "宝库");
        m.put("treasure", "宝藏");
        m.put("chamber", "密室");
        m.put("chambers", "密室");
        m.put("hall", "大厅");
        m.put("arena", "竞技场");
        m.put("colosseum", "斗兽场");
        m.put("coliseum", "斗兽场");
        m.put("maze", "迷宫");
        m.put("labyrinth", "迷宫");
        m.put("lair", "巢穴");
        m.put("den", "巢穴");
        m.put("nest", "巢穴");
        m.put("cave", "洞穴");
        m.put("cavern", "洞穴");
        m.put("crater", "陨坑");
        m.put("impact", "撞击坑");
        m.put("pit", "深坑");
        m.put("island", "岛屿");
        m.put("isle", "岛屿");
        m.put("statue", "雕像");
        m.put("monolith", "方尖碑");
        m.put("obelisk", "方尖碑");
        m.put("pillar", "石柱");
        m.put("beacon", "信标");
        m.put("treehouse", "树屋");
        m.put("tree", "巨树");
        m.put("hive", "蜂巢");
        m.put("beehive", "蜂箱");
        m.put("prison", "监狱");
        m.put("jail", "监狱");
        m.put("sewer", "下水道");
        m.put("aqueduct", "水渠");
        m.put("dam", "水坝");
        m.put("platform", "平台");
        m.put("rig", "钻井平台");
        m.put("meteor", "陨石");
        m.put("meteorite", "陨石");
        m.put("balloon", "热气球");
        m.put("wagon", "篷车");
        m.put("caravan", "商队");
        m.put("gazebo", "凉亭");
        m.put("pavilion", "凉亭");
        m.put("pagoda", "宝塔");
        m.put("dojo", "道场");
        m.put("depot", "仓库");
        m.put("warehouse", "仓库");
        m.put("storehouse", "仓库");
        m.put("silo", "筒仓");
        m.put("refinery", "精炼厂");
        m.put("reactor", "反应堆");
        m.put("generator", "发电机");
        m.put("turret", "炮塔");
        m.put("courtyard", "庭院");
        m.put("plaza", "广场");
        m.put("oasis", "绿洲");
        m.put("spring", "温泉");
        m.put("volcano", "火山");
        m.put("grove", "林地");
        m.put("hill", "矿丘");
        m.put("asylum", "收容所");
        m.put("hideout", "藏身处");
        return m;
    }

    private static Map<String, String> buildModifiers() {
        Map<String, String> m = new HashMap<>();
        // 生物群系与地形
        m.put("plains", "平原");
        m.put("plain", "平原");
        m.put("desert", "沙漠");
        m.put("jungle", "丛林");
        m.put("swamp", "沼泽");
        m.put("taiga", "针叶林");
        m.put("savanna", "热带草原");
        m.put("savannah", "热带草原");
        m.put("snow", "雪原");
        m.put("snowy", "雪原");
        m.put("ice", "冰霜");
        m.put("icy", "冰霜");
        m.put("frozen", "冰封");
        m.put("frost", "寒霜");
        m.put("frosted", "寒霜");
        m.put("glacial", "冰川");
        m.put("badlands", "恶地");
        m.put("mesa", "恶地");
        m.put("mountain", "山地");
        m.put("mountains", "山地");
        m.put("alpine", "高山");
        m.put("peak", "山峰");
        m.put("forest", "森林");
        m.put("woodland", "林地");
        m.put("woods", "森林");
        m.put("birch", "白桦");
        m.put("oak", "橡木");
        m.put("spruce", "云杉");
        m.put("acacia", "金合欢");
        m.put("cherry", "樱花");
        m.put("mangrove", "红树林");
        m.put("bamboo", "竹林");
        m.put("mushroom", "蘑菇岛");
        m.put("meadow", "草甸");
        m.put("flower", "繁花");
        m.put("beach", "海滩");
        m.put("beached", "搁浅");
        m.put("coast", "海岸");
        m.put("coastal", "海岸");
        m.put("ocean", "海洋");
        m.put("sea", "海洋");
        m.put("marine", "海洋");
        m.put("aquatic", "水下");
        m.put("underwater", "海底");
        m.put("sunken", "沉没");
        m.put("submerged", "水下");
        m.put("river", "河流");
        m.put("cold", "冷水");
        m.put("warm", "暖水");
        m.put("nether", "下界");
        m.put("hell", "地狱");
        m.put("crimson", "绯红");
        m.put("warped", "诡异");
        m.put("soul", "灵魂");
        m.put("basalt", "玄武岩");
        m.put("blackstone", "黑石");
        m.put("end", "末地");
        m.put("ender", "末影");
        m.put("overworld", "主世界");
        m.put("sky", "天空");
        m.put("cloud", "云端");
        m.put("floating", "浮空");
        m.put("heavenly", "天界");
        m.put("celestial", "天界");
        m.put("astral", "星界");
        m.put("deep", "深渊");
        m.put("abyss", "深渊");
        m.put("abyssal", "深渊");
        m.put("void", "虚空");
        m.put("underground", "地下");
        m.put("subterranean", "地下");
        m.put("surface", "地表");
        m.put("lush", "繁茂");
        m.put("dripstone", "溶洞");
        m.put("sculk", "幽匿");
        m.put("twilight", "暮色");
        m.put("aether", "天境");
        m.put("lunar", "月球");
        m.put("moon", "月球");
        m.put("mars", "火星");
        m.put("martian", "火星");
        m.put("venus", "金星");
        m.put("mercury", "水星");
        m.put("glacio", "霜星");
        m.put("space", "星际");
        m.put("cosmic", "星际");

        // 状态与年代
        m.put("ancient", "古代");
        m.put("old", "古老");
        m.put("elder", "远古");
        m.put("forgotten", "被遗忘的");
        m.put("lost", "失落");
        m.put("abandoned", "废弃");
        m.put("ruined", "废弃");
        m.put("broken", "破败");
        m.put("decayed", "腐朽");
        m.put("overgrown", "荒芜");
        m.put("mossy", "苔藓");
        m.put("crumbled", "坍塌");
        m.put("buried", "埋藏");
        m.put("hidden", "隐秘");
        m.put("secret", "隐秘");
        m.put("cursed", "诅咒");
        m.put("haunted", "闹鬼");
        m.put("corrupted", "腐化");
        m.put("infested", "虫蚀");
        m.put("trial", "试炼");
        m.put("trail", "古迹");
        m.put("modern", "现代");
        m.put("industrial", "工业");
        m.put("mechanical", "机械");
        m.put("clockwork", "发条");
        m.put("alien", "外星");
        m.put("firmament", "苍穹");

        // 元素、材质与颜色
        m.put("burning", "烈焰");
        m.put("fire", "火焰");
        m.put("flame", "烈焰");
        m.put("lava", "熔岩");
        m.put("volcanic", "火山");
        m.put("magma", "岩浆");
        m.put("infernal", "炼狱");
        m.put("molten", "熔融");
        m.put("crystal", "水晶");
        m.put("amethyst", "紫水晶");
        m.put("prism", "星霓");
        m.put("iron", "铁");
        m.put("gold", "黄金");
        m.put("golden", "黄金");
        m.put("silver", "白银");
        m.put("bronze", "青铜");
        m.put("copper", "铜");
        m.put("diamond", "钻石");
        m.put("emerald", "绿宝石");
        m.put("netherite", "下界合金");
        m.put("stone", "石质");
        m.put("sandstone", "砂岩");
        m.put("obsidian", "黑曜石");
        m.put("red", "红");
        m.put("blue", "蓝");
        m.put("green", "绿");
        m.put("black", "黑");
        m.put("white", "白");
        m.put("purple", "紫");
        m.put("dark", "暗影");
        m.put("shadow", "暗影");
        m.put("light", "光辉");
        m.put("sun", "烈日");
        m.put("solar", "烈日");
        m.put("star", "星辰");
        m.put("stellar", "星辰");
        m.put("storm", "风暴");
        m.put("thunder", "雷霆");
        m.put("lightning", "闪电");
        m.put("blood", "鲜血");
        m.put("bone", "骸骨");
        m.put("oil", "石油");
        m.put("water", "水");
        m.put("wind", "风");

        // 尺寸
        m.put("small", "小型");
        m.put("mini", "微型");
        m.put("tiny", "微型");
        m.put("little", "小型");
        m.put("medium", "中型");
        m.put("large", "大型");
        m.put("big", "大型");
        m.put("giant", "巨型");
        m.put("mega", "巨型");
        m.put("great", "宏伟");
        m.put("grand", "宏伟");
        m.put("colossal", "巨型");

        // 生物与阵营
        m.put("pillager", "掠夺者");
        m.put("illager", "灾厄村民");
        m.put("witch", "女巫");
        m.put("evoker", "唤魔者");
        m.put("vindicator", "卫道士");
        m.put("piglin", "猪灵");
        m.put("wither", "凋灵");
        m.put("skeleton", "骷髅");
        m.put("zombie", "僵尸");
        m.put("undead", "亡灵");
        m.put("spider", "蜘蛛");
        m.put("creeper", "苦力怕");
        m.put("goblin", "哥布林");
        m.put("dragon", "巨龙");
        m.put("pirate", "海盗");
        m.put("bandit", "强盗");
        m.put("knight", "骑士");
        m.put("royal", "皇家");
        m.put("king", "王者");
        m.put("wizard", "法师");
        m.put("mage", "法师");
        m.put("magic", "魔法");
        m.put("arcane", "奥术");
        m.put("mystic", "神秘");
        m.put("pyromancer", "烈焰术士");
        m.put("necromancer", "死灵法师");
        m.put("miner", "矿工");
        m.put("villager", "村民");
        m.put("merchant", "商队");
        m.put("trader", "流浪商人");
        m.put("boss", "首领");
        m.put("plague", "瘟疫");
        m.put("aurora", "极光");
        m.put("naga", "娜迦");
        m.put("lich", "巫妖");
        m.put("hydra", "九头蛇");
        m.put("yeti", "雪怪");
        m.put("troll", "巨魔");
        m.put("final", "终焉");

        // 忽略前缀词（不产生多余噪音）
        m.put("better", "");
        m.put("repurposed", "");
        return m;
    }
}
