package com.dianzhong.lunyi.client;

import com.ibm.icu.text.Transliterator;
import java.lang.reflect.Method;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 创世模式各权能选择界面的中文拼音搜索工具。
 * <ul>
 *   <li>优先走原文子串匹配（支持中文、英文、资源 ID）；</li>
 *   <li>若整合包安装了 Just Enough Characters ({@code jecharacters})，自动调用其 {@code Match.contains}
 *       以完整兼容玩家自配的双拼、模糊音等方案；</li>
 *   <li>未安装 JEC 时内置基于 Minecraft 自带 ICU4J ({@code Han-Latin}) 的拼音匹配器，
 *       支持全拼、首字母简拼、声母前缀（含 {@code zh/ch/sh}）、拼音+中文混输、{@code v/u} 互通及常见多音字。</li>
 * </ul>
 */
public final class PinyinSearch {
    private static final String[] EMPTY_ARRAY = new String[0];
    private static final ConcurrentHashMap<Character, String[]> PINYIN_CACHE = new ConcurrentHashMap<>();
    private static final Map<Character, String[]> POLYPHONES = buildPolyphones();

    private static volatile Transliterator transliterator;
    private static volatile boolean transliteratorInitDone;

    private static volatile Method jecContains;
    private static volatile boolean jecInitDone;

    private PinyinSearch() {}

    /**
     * 预构建单个搜索条目的索引，避免每次按键重复做汉字转拼音。
     */
    public static final class Target {
        final String lowerText;
        final char[] chars;
        final String[][] pinyins;
        final boolean hasHan;

        private Target(String lowerText, char[] chars, String[][] pinyins, boolean hasHan) {
            this.lowerText = lowerText;
            this.chars = chars;
            this.pinyins = pinyins;
            this.hasHan = hasHan;
        }
    }

    public static Target compile(String... parts) {
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            if (part == null || part.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(part);
        }
        String lower = sb.toString().toLowerCase(Locale.ROOT);
        char[] chars = lower.toCharArray();
        String[][] pinyins = new String[chars.length][];
        boolean hasHan = false;
        for (int i = 0; i < chars.length; i++) {
            if (isHan(chars[i])) {
                String[] py = pinyinsFor(chars[i]);
                if (py.length > 0) {
                    pinyins[i] = py;
                    hasHan = true;
                }
            }
        }
        return new Target(lower, chars, pinyins, hasHan);
    }

    public static String[] splitTerms(String query) {
        if (query == null) return EMPTY_ARRAY;
        String q = query.trim().toLowerCase(Locale.ROOT);
        return q.isEmpty() ? EMPTY_ARRAY : q.split("\\s+");
    }

    public static boolean matchesAll(Target target, String[] terms) {
        if (terms == null || terms.length == 0) return true;
        for (String term : terms) {
            if (term == null || term.isEmpty()) continue;
            if (!matchesTerm(target, term)) return false;
        }
        return true;
    }

    public static boolean matchesTerm(Target target, String term) {
        if (term == null || term.isEmpty()) return true;
        if (target.lowerText.contains(term)) return true;
        if (!target.hasHan) return false;

        Boolean jecResult = tryJecContains(target.lowerText, term);
        if (jecResult != null) {
            return jecResult;
        }
        return matchesBuiltIn(target, term);
    }

    static boolean matchesBuiltIn(Target target, String term) {
        if (term == null || term.isEmpty()) return true;
        if (target.lowerText.contains(term)) return true;
        if (!target.hasHan || !containsAsciiLetter(term)) return false;

        int n = target.chars.length;
        int m = term.length();
        boolean[] dead = new boolean[n * m];
        for (int start = 0; start < n; start++) {
            if (matchFrom(target, term, start, 0, m, dead)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchFrom(Target target, String term, int pos, int ti, int m, boolean[] dead) {
        if (ti == m) return true;
        if (pos >= target.chars.length) return false;

        int key = pos * m + ti;
        if (dead[key]) return false;

        char tc = term.charAt(ti);
        if (target.chars[pos] == tc) {
            if (matchFrom(target, term, pos + 1, ti + 1, m, dead)) {
                return true;
            }
        }

        String[] readings = target.pinyins[pos];
        if (readings != null && tc >= 'a' && tc <= 'z') {
            int rem = m - ti;
            for (String py : readings) {
                int maxK = commonPrefixLen(py, term, ti, rem);
                if (maxK == 0) continue;

                // 查询词正好作为当前汉字拼音的前缀结束（适配边打边搜）
                if (maxK == rem) {
                    return true;
                }

                // 完整音节匹配
                if (maxK == py.length() && matchFrom(target, term, pos + 1, ti + maxK, m, dead)) {
                    return true;
                }
                // 双字母声母匹配（zh / ch / sh）
                if (maxK >= 2 && isDigraphInitial(py) && matchFrom(target, term, pos + 1, ti + 2, m, dead)) {
                    return true;
                }
                // 首字母简拼匹配
                if (matchFrom(target, term, pos + 1, ti + 1, m, dead)) {
                    return true;
                }
            }
        }

        dead[key] = true;
        return false;
    }

    private static int commonPrefixLen(String py, String term, int ti, int rem) {
        int limit = Math.min(py.length(), rem);
        int k = 0;
        while (k < limit && py.charAt(k) == term.charAt(ti + k)) {
            k++;
        }
        return k;
    }

    private static boolean isDigraphInitial(String py) {
        if (py.length() < 2 || py.charAt(1) != 'h') return false;
        char c0 = py.charAt(0);
        return c0 == 'z' || c0 == 'c' || c0 == 's';
    }

    private static boolean containsAsciiLetter(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 'a' && c <= 'z') return true;
        }
        return false;
    }

    private static boolean isHan(char c) {
        return Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN;
    }

    static String[] pinyinsFor(char c) {
        return PINYIN_CACHE.computeIfAbsent(c, PinyinSearch::computePinyins);
    }

    private static String[] computePinyins(char c) {
        LinkedHashSet<String> set = new LinkedHashSet<>(4);

        Transliterator tr = getTransliterator();
        if (tr != null) {
            try {
                String nfd = tr.transliterate(String.valueOf(c));
                addNormalizedReadings(nfd, set);
            } catch (Throwable ignored) {
            }
        }

        String[] extra = POLYPHONES.get(c);
        if (extra != null) {
            for (String s : extra) {
                if (!s.isEmpty()) set.add(s);
            }
        }

        return set.isEmpty() ? EMPTY_ARRAY : set.toArray(String[]::new);
    }

    private static void addNormalizedReadings(String nfd, LinkedHashSet<String> out) {
        if (nfd == null || nfd.isEmpty()) return;
        StringBuilder uForm = new StringBuilder(nfd.length());
        StringBuilder vForm = new StringBuilder(nfd.length());
        boolean hasDiaeresis = false;

        for (int i = 0; i < nfd.length(); i++) {
            char ch = nfd.charAt(i);
            if (ch == '\u0308') {
                // NFD 分解中 ü 变为 u + \u0308；在 vForm 中替换为 v（如 lv / nv / lve / nve）
                int len = vForm.length();
                if (len > 0 && vForm.charAt(len - 1) == 'u') {
                    vForm.setCharAt(len - 1, 'v');
                    hasDiaeresis = true;
                }
                continue;
            }
            if (Character.getType(ch) == Character.NON_SPACING_MARK) {
                continue;
            }
            char low = Character.toLowerCase(ch);
            if (low >= 'a' && low <= 'z') {
                uForm.append(low);
                vForm.append(low);
            }
        }

        if (uForm.length() > 0) {
            out.add(uForm.toString());
        }
        if (hasDiaeresis && vForm.length() > 0) {
            out.add(vForm.toString());
        }
    }

    private static Transliterator getTransliterator() {
        if (!transliteratorInitDone) {
            synchronized (PinyinSearch.class) {
                if (!transliteratorInitDone) {
                    try {
                        transliterator = Transliterator.getInstance("Han-Latin; NFD");
                    } catch (Throwable ignored) {
                        transliterator = null;
                    }
                    transliteratorInitDone = true;
                }
            }
        }
        return transliterator;
    }

    private static Boolean tryJecContains(String text, String term) {
        Method method = getJecContainsMethod();
        if (method == null) return null;
        try {
            Object res = method.invoke(null, text, term);
            return res instanceof Boolean b ? b : null;
        } catch (Throwable ignored) {
            jecContains = null;
            return null;
        }
    }

    private static Method getJecContainsMethod() {
        if (!jecInitDone) {
            synchronized (PinyinSearch.class) {
                if (!jecInitDone) {
                    try {
                        Class<?> matchClass = Class.forName("me.towdium.jecharacters.utils.Match");
                        jecContains = matchClass.getMethod("contains", String.class, CharSequence.class);
                    } catch (Throwable ignored) {
                        jecContains = null;
                    }
                    jecInitDone = true;
                }
            }
        }
        return jecContains;
    }

    /**
     * 常见多音字补充表（ICU4J 单字转写仅返回一个默认读音，这里补全游戏中高频多音字的其他读音）。
     */
    private static Map<Character, String[]> buildPolyphones() {
        return Map.ofEntries(
                Map.entry('重', new String[]{"zhong", "chong"}),
                Map.entry('长', new String[]{"chang", "zhang"}),
                Map.entry('行', new String[]{"xing", "hang"}),
                Map.entry('血', new String[]{"xue", "xie"}),
                Map.entry('弹', new String[]{"dan", "tan"}),
                Map.entry('地', new String[]{"di", "de"}),
                Map.entry('藏', new String[]{"cang", "zang"}),
                Map.entry('朝', new String[]{"chao", "zhao"}),
                Map.entry('乐', new String[]{"le", "yue"}),
                Map.entry('落', new String[]{"luo", "la"}),
                Map.entry('觉', new String[]{"jue", "jiao"}),
                Map.entry('恶', new String[]{"e", "wu"}),
                Map.entry('暴', new String[]{"bao", "pu"}),
                Map.entry('传', new String[]{"chuan", "zhuan"}),
                Map.entry('调', new String[]{"tiao", "diao"}),
                Map.entry('度', new String[]{"du", "duo"}),
                Map.entry('解', new String[]{"jie", "xie"}),
                Map.entry('壳', new String[]{"ke", "qiao"}),
                Map.entry('着', new String[]{"zhe", "zhao", "zhuo"}),
                Map.entry('爪', new String[]{"zhua", "zhao"}),
                Map.entry('削', new String[]{"xue", "xiao"}),
                Map.entry('降', new String[]{"jiang", "xiang"}),
                Map.entry('强', new String[]{"qiang", "jiang"}),
                Map.entry('模', new String[]{"mo", "mu"}),
                Map.entry('角', new String[]{"jiao", "jue"}),
                Map.entry('粘', new String[]{"nian", "zhan"}),
                Map.entry('黏', new String[]{"nian", "zhan"}),
                Map.entry('辟', new String[]{"bi", "pi"}),
                Map.entry('秘', new String[]{"mi", "bi"}),
                Map.entry('露', new String[]{"lu", "lou"}),
                Map.entry('塞', new String[]{"sai", "se"}),
                Map.entry('单', new String[]{"dan", "shan", "chan"}),
                Map.entry('石', new String[]{"shi", "dan"}),
                Map.entry('龟', new String[]{"gui", "jun", "qiu"}),
                Map.entry('堡', new String[]{"bao", "pu", "bu"}),
                Map.entry('栖', new String[]{"qi", "xi"}),
                Map.entry('率', new String[]{"lv", "lu", "shuai"}),
                Map.entry('刹', new String[]{"sha", "cha"}),
                Map.entry('参', new String[]{"can", "shen", "cen"}),
                Map.entry('差', new String[]{"cha", "chai", "ci"}),
                Map.entry('称', new String[]{"chen", "cheng"}),
                Map.entry('乘', new String[]{"cheng", "sheng"}),
                Map.entry('畜', new String[]{"chu", "xu"}),
                Map.entry('得', new String[]{"de", "dei"}),
                Map.entry('的', new String[]{"de", "di"}),
                Map.entry('都', new String[]{"dou", "du"}),
                Map.entry('还', new String[]{"hai", "huan"}),
                Map.entry('和', new String[]{"he", "huo", "hu"}),
                Map.entry('会', new String[]{"hui", "kuai"}),
                Map.entry('奇', new String[]{"qi", "ji"}),
                Map.entry('系', new String[]{"xi", "ji"}),
                Map.entry('劲', new String[]{"jin", "jing"}),
                Map.entry('卡', new String[]{"ka", "qia"}),
                Map.entry('埋', new String[]{"mai", "man"}),
                Map.entry('没', new String[]{"mei", "mo"}),
                Map.entry('迫', new String[]{"po", "pai"}),
                Map.entry('圈', new String[]{"quan", "juan"}),
                Map.entry('色', new String[]{"se", "shai"}),
                Map.entry('折', new String[]{"zhe", "she"}),
                Map.entry('什', new String[]{"shen", "shi"}),
                Map.entry('盛', new String[]{"sheng", "cheng"}),
                Map.entry('省', new String[]{"sheng", "xing"}),
                Map.entry('识', new String[]{"shi", "zhi"}),
                Map.entry('似', new String[]{"si", "shi"}),
                Map.entry('说', new String[]{"shuo", "shui"}),
                Map.entry('宿', new String[]{"su", "xiu"}),
                Map.entry('提', new String[]{"ti", "di"}),
                Map.entry('校', new String[]{"xiao", "jiao"}),
                Map.entry('择', new String[]{"ze", "zhai"}),
                Map.entry('扎', new String[]{"zha", "za"}),
                Map.entry('绿', new String[]{"lv", "lu"}),
                Map.entry('女', new String[]{"nv", "nu"}),
                Map.entry('掠', new String[]{"lve", "lue"}),
                Map.entry('略', new String[]{"lve", "lue"}),
                Map.entry('铝', new String[]{"lv", "lu"}),
                Map.entry('缕', new String[]{"lv", "lu"}),
                Map.entry('驴', new String[]{"lv", "lu"}),
                Map.entry('旅', new String[]{"lv", "lu"}),
                Map.entry('滤', new String[]{"lv", "lu"}),
                Map.entry('虐', new String[]{"nve", "nue"})
        );
    }
}
