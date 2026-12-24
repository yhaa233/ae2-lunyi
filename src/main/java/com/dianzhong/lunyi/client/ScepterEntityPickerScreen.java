package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.item.GoldenScepterItem;
import com.dianzhong.lunyi.item.GoldenScepterItem.SummonEntry;
import com.dianzhong.lunyi.network.ScepterCreationConfigPayload;
import com.dianzhong.lunyi.registry.ModItems;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.math.Axis;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.NoopRenderer;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * 「世界权柄 · 生命权能」实体多选、常驻模组侧栏、生物/非生物分类、悬浮信息与样貌预览、NBT 与召唤数量配置界面：
 * <ul>
 *   <li>最左侧常驻模组分类列表（支持独立滚轮与滚动条，点击即切换模组筛选，无需打开单独页面）；</li>
 *   <li>中间栏列出当前模组/分类下全部可召唤实体（支持拼音/ID/模组名搜索 + 全部/生物/非生物快速切换）；</li>
 *   <li>悬浮任意实体条目时展示实体信息与 3D 样貌预览（无法展示的实体自动跳过预览，仅显示信息卡）；</li>
 *   <li>右侧列出已选条目（支持同一实体配置不同 NBT 与独立召唤数量），点击条目切换编辑，点击 × 移除；</li>
 *   <li>底部 NBT 配置区支持预设/变体选择、副手导入、通用布尔标签快捷开关（无AI/无敌/静音/发光/永不消失/无重力），
 *       并在快捷开关下方提供可手动输入也可直接快捷选择的「召唤数量」控制栏。</li>
 * </ul>
 */
public final class ScepterEntityPickerScreen extends Screen {
    private static final int PAD_X = 10;
    private static final int COL_GAP = 8;
    private static final int ROW_H = 21;
    private static final int MOD_ROW_H = 18;
    private static final int[] COUNT_PRESETS = {1, 2, 4, 8, 16, 32, 64};

    /** 静态缓存各实体类型是否为生物（避免重复创建 MISC 实体探测）。 */
    private static final Map<ResourceLocation, Boolean> LIVING_TYPE_CACHE = new ConcurrentHashMap<>();
    /** 模组本地化名称缓存（按语言代码自动失效）。 */
    private static volatile String cachedModNameLang = "";
    private static final Map<String, String> MOD_NAME_CACHE = new ConcurrentHashMap<>();
    private static volatile @Nullable Map<String, String> creativeTabModNameMap;
    private static final Set<String> PREFERRED_MAIN_TAB_PATHS = Set.of(
            "main", "tab", "general", "default", "all", "items", "creative_tab", "mod", "base", "core"
    );
    /** 渲染或构造失败的实体预览键黑名单：一旦失败立即跳过，绝不反复报错或崩溃。 */
    private static final Set<String> FAILED_PREVIEW_KEYS = ConcurrentHashMap.newKeySet();
    private static final Set<String> NON_VISUAL_ENTITY_IDS = Set.of(
            "minecraft:area_effect_cloud",
            "minecraft:marker",
            "minecraft:interaction",
            "minecraft:lightning_bolt",
            "minecraft:fishing_bobber",
            "minecraft:text_display",
            "minecraft:block_display",
            "minecraft:item_display",
            "minecraft:experience_orb"
    );

    public enum EntityKindFilter {
        ALL("gui.ae2_lunyi.scepter.entity_cat.all"),
        LIVING("gui.ae2_lunyi.scepter.entity_cat.living"),
        NON_LIVING("gui.ae2_lunyi.scepter.entity_cat.non_living");

        public final String translationKey;

        EntityKindFilter(String translationKey) {
            this.translationKey = translationKey;
        }
    }

    record Entry(
            String id,
            String namespace,
            String modName,
            String displayName,
            EntityType<?> entityType,
            boolean living,
            PinyinSearch.Target searchTarget
    ) {}

    private record ModOption(
            String namespace, // "" 表示全部模组
            String displayName,
            int count
    ) {}

    private record HoverTarget(
            Entry entry,
            @Nullable SummonEntry selectedEntry,
            int anchorX,
            int anchorY,
            boolean fromRightColumn
    ) {}

    private final InteractionHand hand;
    private final GoldenScepterItem.CreationSettings initialSettings;
    private final List<Entry> allEntries = new ArrayList<>();
    private final Map<String, Entry> entryById = new LinkedHashMap<>();
    private final List<Entry> filtered = new ArrayList<>();
    private final List<SummonEntry> selectedEntries = new ArrayList<>();
    private final List<ModOption> modOptions = new ArrayList<>();

    /** 当前界面的临时实体预览缓存（LRU 上限 32，关闭界面时释放）。 */
    private final Map<String, Entity> previewEntityCache = new LinkedHashMap<>(32, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Entity> eldest) {
            return size() > 32;
        }
    };

    private EditBox searchBox;
    private EditBox nbtBox;
    private EditBox countBox;
    private EditBox presetSearchBox;

    private EntityKindFilter kindFilter = EntityKindFilter.ALL;
    private String selectedModNamespace = ""; // "" = 全部模组
    private int defaultSummonCount = GoldenScepterItem.MIN_SUMMON_COUNT;

    private int modScroll = 0;
    private int leftScroll = 0;
    private int rightScroll = 0;
    private int editingIndex = -1;
    private boolean syncingNbtBox = false;
    private boolean syncingCountBox = false;

    private boolean presetOverlayOpen = false;
    private final List<EntityNbtCatalog.NbtPreset> activePresets = new ArrayList<>();
    private final List<EntityNbtCatalog.NbtPreset> filteredPresets = new ArrayList<>();
    private int presetScroll = 0;

    public ScepterEntityPickerScreen(InteractionHand hand, ItemStack stack) {
        super(Component.translatable("gui.ae2_lunyi.scepter.life_picker_title"));
        this.hand = hand;
        this.initialSettings = GoldenScepterItem.readCreationSettings(stack);
        this.selectedEntries.addAll(initialSettings.summonEntries());
        if (!selectedEntries.isEmpty()) {
            this.editingIndex = selectedEntries.size() - 1;
            this.defaultSummonCount = selectedEntries.get(this.editingIndex).count();
        }
        loadAllEntities();
    }

    private void loadAllEntities() {
        allEntries.clear();
        entryById.clear();
        Minecraft mc = Minecraft.getInstance();
        Level level = mc != null ? mc.level : null;
        for (ResourceLocation key : BuiltInRegistries.ENTITY_TYPE.keySet()) {
            EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.get(key);
            if (type == EntityType.PLAYER || !type.canSummon()) continue;
            String idStr = key.toString();
            String ns = key.getNamespace();
            String modName = resolveModDisplayName(ns);
            String rawModName = resolveRawModListName(ns);
            String name = type.getDescription().getString();
            boolean living = isLivingEntityType(key, type, level);
            Entry entry = new Entry(idStr, ns, modName, name, type, living,
                    PinyinSearch.compile(name, idStr, modName, rawModName, ns));
            allEntries.add(entry);
            entryById.put(idStr, entry);
        }
        allEntries.sort(Comparator.comparing(Entry::id));
        rebuildModOptions();
    }

    static boolean isLivingEntityType(ResourceLocation key, EntityType<?> type, @Nullable Level level) {
        Boolean cached = LIVING_TYPE_CACHE.get(key);
        if (cached != null) return cached;
        if (type.getCategory() != MobCategory.MISC) {
            LIVING_TYPE_CACHE.put(key, Boolean.TRUE);
            return true;
        }
        try {
            if (SpawnEggItem.byId(type) != null) {
                LIVING_TYPE_CACHE.put(key, Boolean.TRUE);
                return true;
            }
        } catch (Throwable ignored) {
        }
        if (level != null) {
            try {
                Entity sample = type.create(level);
                boolean living = sample instanceof Mob
                        || (sample instanceof LivingEntity && !(sample instanceof ArmorStand));
                LIVING_TYPE_CACHE.put(key, living);
                return living;
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    static String resolveModDisplayName(String namespace) {
        if (namespace == null || namespace.isEmpty()) return "Unknown";
        String curLang = currentLanguageCode();
        if (!curLang.equals(cachedModNameLang)) {
            MOD_NAME_CACHE.clear();
            creativeTabModNameMap = null;
            cachedModNameLang = curLang;
        }
        String cached = MOD_NAME_CACHE.get(namespace);
        if (cached != null) return cached;

        String resolved = computeLocalizedModDisplayName(namespace);
        MOD_NAME_CACHE.put(namespace, resolved);
        return resolved;
    }

    private static String currentLanguageCode() {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.getLanguageManager() != null) {
                String selected = mc.getLanguageManager().getSelected();
                if (selected != null) return selected;
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    /**
     * 自动解析模组本地化显示名（零硬编码模组清单）：
     * 1) 优先读取通用 I18n 模组名翻译键（支持 i18n 汉化包、ModMenu、NeoForge 翻译键）；
     * 2) 若 mods.toml 本身已提供本地化名称则直接使用；
     * 3) 其次读取该模组自带的通用 itemGroup / CreativeModeTab 翻译名称；
     * 4) 最后回退到 ModList displayName 或首字母大写的命名空间。
     */
    private static String computeLocalizedModDisplayName(String namespace) {
        // 1. 通用模组名称 I18n 翻译键
        String[] directKeys = {
                "modmenu.nameTranslation." + namespace,
                "fml.menu.mods.info.displayname." + namespace,
                "mod." + namespace + ".name",
                "mod." + namespace,
                namespace + ".mod_name"
        };
        for (String key : directKeys) {
            String translated = tryI18n(key);
            if (translated != null) return translated;
        }

        if ("minecraft".equals(namespace)) {
            String mcLocal = tryI18n("gui.ae2_lunyi.scepter.entity_mod.minecraft");
            return mcLocal != null ? mcLocal : "Minecraft";
        }

        // 2. ModList displayName（若本身已含非 ASCII 本地化字符如中文则直接使用）
        String rawModName = resolveRawModListName(namespace);
        if (containsNonAscii(rawModName)) {
            return rawModName;
        }

        // 3. 通用物品栏页签 I18n 翻译键
        String[] tabKeys = {
                "itemGroup." + namespace,
                "itemGroup." + namespace + ".main",
                "itemGroup." + namespace + ".tab",
                "item_group." + namespace,
                "item_group." + namespace + ".name",
                "creativetab." + namespace,
                "creative_tab." + namespace,
                "tab." + namespace
        };
        for (String key : tabKeys) {
            String translated = tryI18n(key);
            if (translated != null) return translated;
        }

        // 4. 从已注册的 CreativeModeTab 中提取该模组自带的本地化页签名（新装任意模组均可自动生效）
        String fromTab = lookupCreativeTabModName(namespace);
        if (fromTab != null && !fromTab.isBlank()) {
            return fromTab;
        }

        // 5. 回退到 ModList 原始名称或命名空间
        if (!rawModName.isEmpty()) {
            return rawModName;
        }
        return Character.toUpperCase(namespace.charAt(0)) + namespace.substring(1);
    }

    @Nullable
    private static String tryI18n(String key) {
        try {
            if (I18n.exists(key)) {
                String value = I18n.get(key);
                if (value != null && !value.isBlank() && !value.equals(key)) {
                    return value.trim();
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static String resolveRawModListName(String namespace) {
        if ("minecraft".equals(namespace)) return "Minecraft";
        try {
            ModList modList = ModList.get();
            if (modList != null) {
                var container = modList.getModContainerById(namespace);
                if (container.isPresent()) {
                    String name = container.get().getModInfo().getDisplayName();
                    if (name != null && !name.isBlank()) {
                        return name.trim();
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    @Nullable
    private static String lookupCreativeTabModName(String namespace) {
        Map<String, String> map = creativeTabModNameMap;
        if (map == null) {
            map = buildCreativeTabModNameMap();
            creativeTabModNameMap = map;
        }
        return map.get(namespace);
    }

    private static Map<String, String> buildCreativeTabModNameMap() {
        Map<String, List<Map.Entry<ResourceLocation, String>>> byNs = new LinkedHashMap<>();
        try {
            for (ResourceLocation tabId : BuiltInRegistries.CREATIVE_MODE_TAB.keySet()) {
                String ns = tabId.getNamespace();
                if ("minecraft".equals(ns)) continue;
                CreativeModeTab tab = BuiltInRegistries.CREATIVE_MODE_TAB.get(tabId);
                if (tab == null) continue;
                String disp = tab.getDisplayName().getString();
                if (disp == null || disp.isBlank()) continue;
                // 跳过未翻译的原始 key（形如 itemGroup.xxx.yyy）
                if (disp.contains(".") && !disp.contains(" ") && !containsNonAscii(disp)) continue;
                byNs.computeIfAbsent(ns, k -> new ArrayList<>()).add(Map.entry(tabId, disp.trim()));
            }
        } catch (Throwable ignored) {
        }

        Map<String, String> out = new LinkedHashMap<>();
        for (var entry : byNs.entrySet()) {
            String ns = entry.getKey();
            List<Map.Entry<ResourceLocation, String>> tabs = entry.getValue();
            if (tabs.isEmpty()) continue;
            if (tabs.size() == 1) {
                out.put(ns, tabs.get(0).getValue());
                continue;
            }
            // 多页签模组：优先匹配与命名空间同名或主标签页，其次选最短本地化名称
            String best = null;
            for (var t : tabs) {
                String path = t.getKey().getPath().toLowerCase(Locale.ROOT);
                if (path.equals(ns) || PREFERRED_MAIN_TAB_PATHS.contains(path)) {
                    best = t.getValue();
                    break;
                }
            }
            if (best == null) {
                for (var t : tabs) {
                    if (containsNonAscii(t.getValue())) {
                        if (best == null || t.getValue().length() < best.length()) {
                            best = t.getValue();
                        }
                    }
                }
            }
            if (best != null) {
                out.put(ns, best);
            }
        }
        return out;
    }

    private static boolean containsNonAscii(@Nullable String text) {
        if (text == null || text.isEmpty()) return false;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) > 0x7F) return true;
        }
        return false;
    }

    private void rebuildModOptions() {
        Map<String, Integer> counts = new LinkedHashMap<>();
        Map<String, String> names = new LinkedHashMap<>();
        int totalMatchingKind = 0;
        for (Entry e : allEntries) {
            if (!matchesKindFilter(e, kindFilter)) continue;
            totalMatchingKind++;
            counts.merge(e.namespace, 1, Integer::sum);
            names.putIfAbsent(e.namespace, e.modName);
        }

        List<ModOption> mods = new ArrayList<>();
        for (var kv : counts.entrySet()) {
            String ns = kv.getKey();
            mods.add(new ModOption(ns, names.getOrDefault(ns, ns), kv.getValue()));
        }
        mods.sort((a, b) -> {
            if ("minecraft".equals(a.namespace)) return -1;
            if ("minecraft".equals(b.namespace)) return 1;
            return a.displayName.compareToIgnoreCase(b.displayName);
        });

        modOptions.clear();
        String allLabel = Component.translatable("gui.ae2_lunyi.scepter.entity_mod.all").getString();
        modOptions.add(new ModOption("", allLabel, totalMatchingKind));
        modOptions.addAll(mods);

        if (!selectedModNamespace.isEmpty() && !counts.containsKey(selectedModNamespace)) {
            selectedModNamespace = "";
        }
        int maxModScroll = Math.max(0, modOptions.size() - modVisibleRows());
        modScroll = Mth.clamp(modScroll, 0, maxModScroll);
    }

    static boolean matchesKindFilter(Entry entry, EntityKindFilter filter) {
        return switch (filter) {
            case ALL -> true;
            case LIVING -> entry.living;
            case NON_LIVING -> !entry.living;
        };
    }

    // ------------------------------------------------------------------
    // 三栏响应式布局：最左侧常驻模组栏 (~23%) | 中间实体列表 (~45%) | 右侧已选列表 (~32%)
    // ------------------------------------------------------------------

    private int panelWidth() {
        return Math.min(588, Math.max(456, this.width - 16));
    }

    private int panelHeight() {
        return Math.min(352, Math.max(274, this.height - 14));
    }

    private int panelLeft() {
        return (this.width - panelWidth()) / 2;
    }

    private int panelTop() {
        return (this.height - panelHeight()) / 2;
    }

    private int innerWidth() {
        return panelWidth() - PAD_X * 2;
    }

    private int modColW() {
        return Mth.clamp(Math.round(innerWidth() * 0.23F), 102, 134);
    }

    private int entityColW() {
        return Mth.clamp(Math.round(innerWidth() * 0.45F), 186, 260);
    }

    private int rightColW() {
        return Math.max(120, innerWidth() - modColW() - entityColW() - COL_GAP * 2);
    }

    private int modColX() {
        return panelLeft() + PAD_X;
    }

    private int entityColX() {
        return modColX() + modColW() + COL_GAP;
    }

    private int rightColX() {
        return entityColX() + entityColW() + COL_GAP;
    }

    private int filterRowTop() {
        return panelTop() + 45;
    }

    private int listTop() {
        return filterRowTop() + 20;
    }

    private int listHeight() {
        int bottomReserve = 128; // NBT区 + 快捷开关行 + 召唤数量行 + 底部按钮栏
        int available = panelHeight() - (listTop() - panelTop()) - bottomReserve;
        return Math.max(63, (available / ROW_H) * ROW_H);
    }

    private int visibleRows() {
        return Math.max(1, listHeight() / ROW_H);
    }

    private int modListTop() {
        return panelTop() + 40;
    }

    private int modListHeight() {
        return (listTop() + listHeight()) - modListTop();
    }

    private int modVisibleRows() {
        return Math.max(1, modListHeight() / MOD_ROW_H);
    }

    private int nbtSectionTop() {
        return listTop() + listHeight() + 7;
    }

    private int nbtBoxTop() {
        return nbtSectionTop() + 15;
    }

    private int quickFlagRowTop() {
        return nbtBoxTop() + 21;
    }

    private int countRowTop() {
        return quickFlagRowTop() + 20;
    }

    private int overlayListTop() {
        return panelTop() + 50;
    }

    private int overlayListHeight() {
        return panelHeight() - 92;
    }

    private int overlayVisibleRows() {
        return Math.max(1, overlayListHeight() / ROW_H);
    }

    private int countBoxX() {
        int labelW = this.font.width(Component.translatable("gui.ae2_lunyi.scepter.summon_count_label")) + 6;
        return modColX() + labelW + 17;
    }

    @Override
    protected void init() {
        String prevSearch = searchBox != null ? searchBox.getValue() : "";
        this.searchBox = new EditBox(this.font, entityColX(), panelTop() + 23, entityColW(), 18,
                Component.translatable("gui.ae2_lunyi.scepter.search_entity"));
        this.searchBox.setHint(Component.translatable("gui.ae2_lunyi.scepter.search_entity_hint"));
        this.searchBox.setMaxLength(128);
        this.searchBox.setValue(prevSearch);
        this.searchBox.setResponder(this::rebuildFilter);
        this.addRenderableWidget(this.searchBox);

        this.nbtBox = new EditBox(this.font, modColX(), nbtBoxTop(), innerWidth(), 17,
                Component.translatable("gui.ae2_lunyi.scepter.nbt_input"));
        this.nbtBox.setHint(Component.translatable("gui.ae2_lunyi.scepter.nbt_input_hint"));
        this.nbtBox.setMaxLength(GoldenScepterItem.MAX_ENTITY_NBT_LENGTH);
        this.nbtBox.setResponder(this::onNbtTextChanged);
        this.addRenderableWidget(this.nbtBox);

        this.countBox = new EditBox(this.font, countBoxX(), countRowTop(), 38, 16,
                Component.translatable("gui.ae2_lunyi.scepter.summon_count_label"));
        this.countBox.setHint(Component.translatable("gui.ae2_lunyi.scepter.summon_count_hint"));
        this.countBox.setMaxLength(3);
        this.countBox.setFilter(s -> s.isEmpty() || s.chars().allMatch(Character::isDigit));
        this.countBox.setResponder(this::onCountTextChanged);
        this.addRenderableWidget(this.countBox);

        this.presetSearchBox = new EditBox(this.font, modColX(), panelTop() + 26, innerWidth() - 72, 18,
                Component.translatable("gui.ae2_lunyi.scepter.nbt_preset_search"));
        this.presetSearchBox.setHint(Component.translatable("gui.ae2_lunyi.scepter.nbt_preset_search_hint"));
        this.presetSearchBox.setMaxLength(128);
        this.presetSearchBox.setResponder(this::rebuildPresetFilter);
        this.presetSearchBox.visible = false;
        this.addRenderableWidget(this.presetSearchBox);

        // 最左侧常驻模组列表滚动条
        this.addRenderableWidget(new ScepterListScrollbar(modColX() + modColW(), modListTop(), modListHeight(), modVisibleRows(),
                () -> presetOverlayOpen ? 0 : modOptions.size(), () -> modScroll, value -> modScroll = value));
        // 中间实体列表滚动条
        this.addRenderableWidget(new ScepterListScrollbar(entityColX() + entityColW(), listTop(), listHeight(), visibleRows(),
                () -> presetOverlayOpen ? 0 : filtered.size(), () -> leftScroll, value -> leftScroll = value));
        // 右侧已选列表滚动条
        this.addRenderableWidget(new ScepterListScrollbar(rightColX() + rightColW(), listTop(), listHeight(), visibleRows(),
                () -> presetOverlayOpen ? 0 : selectedEntries.size(), () -> rightScroll, value -> rightScroll = value));
        // NBT 预设弹窗滚动条
        this.addRenderableWidget(new ScepterListScrollbar(modColX() + innerWidth(), overlayListTop(), overlayListHeight(),
                overlayVisibleRows(), () -> presetOverlayOpen ? filteredPresets.size() : 0,
                () -> presetScroll, value -> presetScroll = value));

        syncEditingBoxes();
        updateWidgetVisibility();
        this.setInitialFocus(this.searchBox);
        rebuildModOptions();
        rebuildFilter(prevSearch);
    }

    @Override
    public void removed() {
        previewEntityCache.clear();
        super.removed();
    }

    private void updateWidgetVisibility() {
        boolean mainVisible = !presetOverlayOpen;
        if (searchBox != null) searchBox.visible = mainVisible;
        if (nbtBox != null) nbtBox.visible = mainVisible;
        if (countBox != null) countBox.visible = mainVisible;
        if (presetSearchBox != null) presetSearchBox.visible = presetOverlayOpen;
    }

    private SummonEntry currentEditing() {
        if (editingIndex < 0 || editingIndex >= selectedEntries.size()) return null;
        return selectedEntries.get(editingIndex);
    }

    private int activeSummonCount() {
        SummonEntry cur = currentEditing();
        return cur != null ? cur.count() : defaultSummonCount;
    }

    private void syncEditingBoxes() {
        syncNbtBoxFromEditing();
        syncCountBoxFromEditing();
    }

    private void syncNbtBoxFromEditing() {
        if (nbtBox == null) return;
        syncingNbtBox = true;
        try {
            SummonEntry cur = currentEditing();
            if (cur == null) {
                nbtBox.setValue("");
                nbtBox.setEditable(false);
            } else {
                nbtBox.setEditable(true);
                nbtBox.setValue(cur.nbtSnbt());
            }
        } finally {
            syncingNbtBox = false;
        }
    }

    private void syncCountBoxFromEditing() {
        if (countBox == null) return;
        syncingCountBox = true;
        try {
            countBox.setValue(Integer.toString(activeSummonCount()));
        } finally {
            syncingCountBox = false;
        }
    }

    private void setActiveSummonCount(int rawCount, boolean syncBox) {
        int clamped = GoldenScepterItem.clampSummonCount(rawCount);
        defaultSummonCount = clamped;
        SummonEntry cur = currentEditing();
        if (cur != null) {
            selectedEntries.set(editingIndex, cur.withCount(clamped));
        }
        if (syncBox) {
            syncCountBoxFromEditing();
        }
    }

    private void onNbtTextChanged(String value) {
        if (syncingNbtBox) return;
        SummonEntry cur = currentEditing();
        if (cur == null) return;
        selectedEntries.set(editingIndex, cur.withNbt(value));
    }

    private void onCountTextChanged(String value) {
        if (syncingCountBox) return;
        if (value == null || value.isBlank()) return;
        try {
            int parsed = Integer.parseInt(value.trim());
            int clamped = GoldenScepterItem.clampSummonCount(parsed);
            setActiveSummonCount(clamped, false);
            if (parsed > GoldenScepterItem.MAX_SUMMON_COUNT) {
                syncCountBoxFromEditing();
            }
        } catch (NumberFormatException ignored) {
        }
    }

    private void rebuildFilter(String query) {
        filtered.clear();
        String[] terms = PinyinSearch.splitTerms(query);
        for (Entry e : allEntries) {
            if (!matchesKindFilter(e, kindFilter)) continue;
            if (!selectedModNamespace.isEmpty() && !selectedModNamespace.equals(e.namespace)) continue;
            if (terms.length > 0 && !PinyinSearch.matchesAll(e.searchTarget, terms)) continue;
            filtered.add(e);
        }
        int maxScroll = Math.max(0, filtered.size() - visibleRows());
        leftScroll = Mth.clamp(leftScroll, 0, maxScroll);
    }

    private void rebuildPresetFilter(String query) {
        filteredPresets.clear();
        String[] terms = PinyinSearch.splitTerms(query);
        if (terms.length == 0) {
            filteredPresets.addAll(activePresets);
        } else {
            for (EntityNbtCatalog.NbtPreset p : activePresets) {
                if (PinyinSearch.matchesAll(p.searchTarget(), terms)) {
                    filteredPresets.add(p);
                }
            }
        }
        int maxScroll = Math.max(0, filteredPresets.size() - overlayVisibleRows());
        presetScroll = Mth.clamp(presetScroll, 0, maxScroll);
    }

    private int firstSelectedIndexByEntity(String entityId) {
        for (int i = 0; i < selectedEntries.size(); i++) {
            if (selectedEntries.get(i).entityId().equals(entityId)) return i;
        }
        return -1;
    }

    private void onClickEntity(String id) {
        int existingIdx = firstSelectedIndexByEntity(id);
        if (existingIdx >= 0) {
            if (editingIndex == existingIdx) {
                selectedEntries.remove(existingIdx);
                editingIndex = selectedEntries.isEmpty() ? -1 : Math.min(existingIdx, selectedEntries.size() - 1);
            } else {
                editingIndex = existingIdx;
            }
        } else if (selectedEntries.size() < GoldenScepterItem.MAX_MULTI_SELECT) {
            selectedEntries.add(new SummonEntry(id, "", defaultSummonCount));
            editingIndex = selectedEntries.size() - 1;
        }
        clampRightScroll();
        syncEditingBoxes();
        playClick();
    }

    private void importFromOtherHand() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        SummonEntry imported = EntityNbtCatalog.extractFromOtherHand(mc.player, hand);
        if (imported == null) return;
        if (selectedEntries.size() < GoldenScepterItem.MAX_MULTI_SELECT) {
            selectedEntries.add(imported.withCount(defaultSummonCount));
            editingIndex = selectedEntries.size() - 1;
            clampRightScroll();
            syncEditingBoxes();
            playClick();
        }
    }

    private void openPresetOverlay() {
        SummonEntry cur = currentEditing();
        if (cur == null) return;
        activePresets.clear();
        activePresets.addAll(EntityNbtCatalog.getPresetsFor(cur.entityId(), hand));
        presetOverlayOpen = true;
        presetScroll = 0;
        updateWidgetVisibility();
        if (presetSearchBox != null) {
            presetSearchBox.setValue("");
            this.setFocused(presetSearchBox);
        }
        rebuildPresetFilter("");
        playClick();
    }

    private void closePresetOverlay() {
        presetOverlayOpen = false;
        updateWidgetVisibility();
        if (searchBox != null) {
            this.setFocused(searchBox);
        }
        playClick();
    }

    private void applySelectedPreset(EntityNbtCatalog.NbtPreset preset) {
        SummonEntry cur = currentEditing();
        if (cur != null) {
            String nextNbt = EntityNbtCatalog.applyPreset(cur.nbtSnbt(), preset);
            selectedEntries.set(editingIndex, cur.withNbt(nextNbt));
            syncNbtBoxFromEditing();
        }
        closePresetOverlay();
    }

    private void clampRightScroll() {
        int maxScroll = Math.max(0, selectedEntries.size() - visibleRows());
        rightScroll = Mth.clamp(rightScroll, 0, maxScroll);
    }

    private void playClick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.3F, 1.25F);
        }
    }

    private void confirmAndClose() {
        for (int i = 0; i < selectedEntries.size(); i++) {
            SummonEntry e = selectedEntries.get(i);
            if (!SummonEntry.isValidNbtOrEmpty(e.nbtSnbt())) {
                editingIndex = i;
                syncEditingBoxes();
                Minecraft mc = Minecraft.getInstance();
                if (mc.player != null) {
                    mc.player.displayClientMessage(
                            Component.translatable("message.ae2_lunyi.scepter.life_invalid_nbt",
                                    ScepterCreationRadialScreen.resolveEntityDisplayName(e.entityId()))
                                    .withStyle(ChatFormatting.RED),
                            true);
                }
                playClick();
                return;
            }
        }

        Map<String, SummonEntry> finalMap = new LinkedHashMap<>();
        for (SummonEntry entry : selectedEntries) {
            finalMap.putIfAbsent(entry.uniqueKey(), entry);
        }
        if (finalMap.isEmpty() && searchBox != null) {
            String typed = searchBox.getValue().trim();
            ResourceLocation parsed = ResourceLocation.tryParse(typed);
            if (parsed != null && BuiltInRegistries.ENTITY_TYPE.containsKey(parsed)) {
                EntityType<?> t = BuiltInRegistries.ENTITY_TYPE.get(parsed);
                if (t != EntityType.PLAYER && t.canSummon()) {
                    SummonEntry se = new SummonEntry(parsed.toString(), "", defaultSummonCount);
                    finalMap.put(se.uniqueKey(), se);
                }
            } else if (!typed.isEmpty() && !filtered.isEmpty()) {
                SummonEntry se = new SummonEntry(filtered.get(0).id, "", defaultSummonCount);
                finalMap.put(se.uniqueKey(), se);
            }
        }

        List<SummonEntry> list = List.copyOf(finalMap.values());
        GoldenScepterItem.CreationSettings next = initialSettings.withSummonEntries(list);
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            ItemStack stack = mc.player.getItemInHand(hand);
            if (ModItems.GOLDEN_SCEPTER.isBound() && stack.is(ModItems.GOLDEN_SCEPTER.get())) {
                GoldenScepterItem.writeCreationSettings(stack, next);
            }
            PacketDistributor.sendToServer(ScepterCreationConfigPayload.of(hand == InteractionHand.OFF_HAND, next));
            mc.player.playSound(SoundEvents.AMETHYST_BLOCK_CHIME, 0.7F, 1.3F);
            if (list.size() == 1) {
                SummonEntry only = list.get(0);
                String name = EntityNbtCatalog.resolveEntryDisplayName(only);
                if (only.count() > 1) name = name + " ×" + only.count();
                mc.player.displayClientMessage(
                        Component.translatable("message.ae2_lunyi.scepter.life_ready", name)
                                .withStyle(ChatFormatting.GOLD),
                        true);
            } else if (!list.isEmpty()) {
                mc.player.displayClientMessage(
                        Component.translatable("message.ae2_lunyi.scepter.life_ready_multi", list.size())
                                .withStyle(ChatFormatting.GOLD),
                        true);
            }
        }
        this.onClose();
    }

    private void backToWheel() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            ItemStack stack = mc.player.getItemInHand(hand);
            if (ModItems.GOLDEN_SCEPTER.isBound() && stack.is(ModItems.GOLDEN_SCEPTER.get())) {
                mc.setScreen(new ScepterCreationRadialScreen(hand, stack));
                return;
            }
        }
        this.onClose();
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // 禁用 1.21 原版全屏高斯模糊
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int left = panelLeft();
        int top = panelTop();
        int panelW = panelWidth();
        int panelH = panelHeight();

        graphics.fill(0, 0, this.width, this.height, 0x66120B03);
        graphics.fill(left - 2, top - 2, left + panelW + 2, top + panelH + 2, 0xFFFFCA58);
        graphics.fill(left, top, left + panelW, top + panelH, 0xF0181006);

        if (presetOverlayOpen) {
            renderPresetOverlay(graphics, mouseX, mouseY);
            super.render(graphics, mouseX, mouseY, partialTick);
            return;
        }

        graphics.drawCenteredString(this.font, this.title, left + panelW / 2, top + 8, 0xFFFFE8A6);
        String leftCount = filtered.size() + " / " + allEntries.size();
        graphics.drawString(this.font, leftCount, left + panelW - PAD_X - this.font.width(leftCount), top + 9, 0xFFB89E70, false);

        // =====================================================================
        // 第 1 栏（最左侧常驻）：模组分类列表
        // =====================================================================
        int mx = modColX();
        int mw = modColW();
        int my = modListTop();
        int mh = modListHeight();
        int mRows = modVisibleRows();
        int modCountOnly = Math.max(0, modOptions.size() - 1);
        graphics.drawString(this.font, "模组 (" + modCountOnly + ")", mx, top + 27, 0xFFFFE28A, false);
        if (!selectedModNamespace.isEmpty()) {
            drawSmallButton(graphics, mx + mw - 30, top + 24, 30, 13, Component.literal("重置"), mouseX, mouseY);
        }

        graphics.fill(mx - 1, my - 1, mx + mw + 1, my + mh + 1, 0xFF7A5B2C);
        graphics.fill(mx, my, mx + mw, my + mh, 0xDD110B04);

        int modContentW = mw - 8;
        for (int i = 0; i < mRows; i++) {
            int idx = modScroll + i;
            if (idx >= modOptions.size()) break;
            ModOption opt = modOptions.get(idx);
            int ry = my + i * MOD_ROW_H;
            boolean selected = opt.namespace.equals(selectedModNamespace);
            boolean hover = mouseX >= mx && mouseX < mx + modContentW && mouseY >= ry && mouseY < ry + MOD_ROW_H;

            int rowBg = selected ? 0xEB6A400E : (hover ? 0xD842280B : (i % 2 == 0 ? 0x80181007 : 0x80120C05));
            graphics.fill(mx + 1, ry + 1, mx + modContentW, ry + MOD_ROW_H - 1, rowBg);
            if (selected) {
                graphics.fill(mx + 1, ry + 1, mx + 3, ry + MOD_ROW_H - 1, 0xFFFFEC8E);
            }

            String cntStr = Integer.toString(opt.count);
            int cntW = this.font.width(cntStr);
            graphics.drawString(this.font, cntStr, mx + modContentW - cntW - 3, ry + 5,
                    selected ? 0xFFFFE47A : 0xFF9C845E, false);
            int nameMaxW = Math.max(24, modContentW - cntW - 11);
            graphics.drawString(this.font, trimToWidth(opt.displayName, nameMaxW), mx + 5, ry + 5,
                    selected ? 0xFFFFF8DF : 0xFFE2D0A8, false);
        }

        // =====================================================================
        // 第 2 栏（中间）：全部 / 生物 / 非生物 分类芯片 + 实体列表
        // =====================================================================
        int ex = entityColX();
        int ew = entityColW();
        int ly = listTop();
        int lh = listHeight();
        int rows = visibleRows();

        int fyFilter = filterRowTop();
        int fxFilter = ex;
        for (EntityKindFilter kf : EntityKindFilter.values()) {
            Component lbl = Component.translatable(kf.translationKey);
            int chipW = Math.max(36, this.font.width(lbl) + 12);
            drawSmallGoldChip(graphics, fxFilter, fyFilter, chipW, 15, lbl, kindFilter == kf, mouseX, mouseY);
            fxFilter += chipW + 4;
        }
        String activeModHint = selectedModNamespace.isEmpty() ? "全部模组" : resolveModDisplayName(selectedModNamespace);
        int hintAvail = ex + ew - fxFilter - 2;
        if (hintAvail >= 28) {
            String shownHint = trimToWidth(activeModHint, hintAvail);
            graphics.drawString(this.font, shownHint, ex + ew - this.font.width(shownHint), fyFilter + 4,
                    selectedModNamespace.isEmpty() ? 0xFF9C845E : 0xFFFFD66B, false);
        }

        graphics.fill(ex - 1, ly - 1, ex + ew + 1, ly + lh + 1, 0xFF7A5B2C);
        graphics.fill(ex, ly, ex + ew, ly + lh, 0xDD110B04);

        HoverTarget hoverTarget = null;
        SummonEntry editing = currentEditing();
        int entityContentW = ew - 8;
        if (filtered.isEmpty()) {
            graphics.drawCenteredString(this.font, Component.literal("当前筛选条件下无匹配实体"),
                    ex + entityContentW / 2, ly + lh / 2 - 4, 0xFF8C7856);
        } else {
            for (int i = 0; i < rows; i++) {
                int idx = leftScroll + i;
                if (idx >= filtered.size()) break;
                Entry entry = filtered.get(idx);
                int ry = ly + i * ROW_H;
                boolean isSelected = firstSelectedIndexByEntity(entry.id) >= 0;
                boolean isEditing = editing != null && editing.entityId().equals(entry.id);
                boolean isHover = mouseX >= ex && mouseX < ex + entityContentW && mouseY >= ry && mouseY < ry + ROW_H;
                if (isHover) {
                    hoverTarget = new HoverTarget(entry, null, ex + ew + 6, ry, false);
                }

                int rowBg = isEditing ? 0xE86C420E : (isSelected ? 0xD8482B0A : (isHover ? 0xD036220B : (i % 2 == 0 ? 0x80181007 : 0x80120C05)));
                graphics.fill(ex + 1, ry + 1, ex + entityContentW, ry + ROW_H - 1, rowBg);
                if (isSelected) {
                    graphics.fill(ex + 1, ry + 1, ex + 3, ry + ROW_H - 1, isEditing ? 0xFFFFF0A0 : 0xFFFFD068);
                    graphics.drawString(this.font, "✓", ex + entityContentW - 12, ry + 6, 0xFFFFEA8A, false);
                }
                String kindTag = entry.living ? "生" : "非";
                int kindX = ex + entityContentW - (isSelected ? 24 : 14);
                graphics.drawString(this.font, kindTag, kindX, ry + 2,
                        entry.living ? 0xFF8CFFAC : 0xFF8CD6FF, false);

                int textMaxW = Math.max(40, kindX - (ex + 9));
                graphics.drawString(this.font, trimToWidth(entry.displayName, textMaxW), ex + 7, ry + 2,
                        isSelected ? 0xFFFFF8DF : 0xFFE8D8B4, false);
                String subText = entry.modName + " · " + entry.id;
                graphics.drawString(this.font, trimToWidth(subText, entityContentW - 22), ex + 7, ry + 11,
                        isSelected ? 0xFFFFD66B : 0xFF9C845E, false);
            }
        }

        // =====================================================================
        // 第 3 栏（右侧）：已选实体与 NBT 栏位
        // =====================================================================
        int rx = rightColX();
        int rw = rightColW();
        Component rightTitle = Component.translatable("gui.ae2_lunyi.scepter.selected_panel_title", selectedEntries.size());
        graphics.drawString(this.font, rightTitle, rx, top + 27, 0xFFFFE28A, false);

        Minecraft mc = Minecraft.getInstance();
        boolean hasOffhandImport = mc.player != null && EntityNbtCatalog.extractFromOtherHand(mc.player, hand) != null;
        if (hasOffhandImport) {
            drawSmallButton(graphics, rx + rw - 90, fyFilter, 50, 15,
                    Component.translatable("gui.ae2_lunyi.scepter.nbt.import_offhand"), mouseX, mouseY);
        }
        drawSmallButton(graphics, rx + rw - 36, fyFilter, 36, 15,
                Component.translatable("gui.ae2_lunyi.scepter.clear"), mouseX, mouseY);

        graphics.fill(rx - 1, ly - 1, rx + rw + 1, ly + lh + 1, 0xFF9C7638);
        graphics.fill(rx, ly, rx + rw, ly + lh, 0xDD150E05);

        int rightContentW = rw - 8;
        if (selectedEntries.isEmpty()) {
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.ae2_lunyi.scepter.selected_empty_hint"),
                    rx + rw / 2, ly + lh / 2 - 4, 0xFF8C7856);
        } else {
            for (int i = 0; i < rows; i++) {
                int idx = rightScroll + i;
                if (idx >= selectedEntries.size()) break;
                SummonEntry entry = selectedEntries.get(idx);
                int ry = ly + i * ROW_H;
                boolean isEditing = (idx == editingIndex);
                boolean isHover = mouseX >= rx && mouseX < rx + rightContentW && mouseY >= ry && mouseY < ry + ROW_H;
                boolean hoverClose = isHover && mouseX >= rx + rightContentW - 14;
                if (isHover && !hoverClose) {
                    Entry meta = entryById.get(entry.entityId());
                    if (meta != null) {
                        hoverTarget = new HoverTarget(meta, entry, rx - 6, ry, true);
                    }
                }
                int rowBg = isEditing ? 0xEB6A400E : (isHover ? 0xDC482B0C : (i % 2 == 0 ? 0xB8322009 : 0xB8281907));
                graphics.fill(rx + 1, ry + 1, rx + rightContentW, ry + ROW_H - 1, rowBg);
                if (isEditing) {
                    graphics.fill(rx + 1, ry + 1, rx + 3, ry + ROW_H - 1, 0xFFFFEC8E);
                }

                String name = EntityNbtCatalog.resolveEntryDisplayName(entry);
                String countBadge = entry.count() > 1 ? ("×" + entry.count()) : "";
                int countW = countBadge.isEmpty() ? 0 : (this.font.width(countBadge) + 4);
                boolean validNbt = SummonEntry.isValidNbtOrEmpty(entry.nbtSnbt());
                String subLine = entry.hasNbt()
                        ? (validNbt ? "NBT: " + entry.nbtSnbt() : "✗ NBT 语法错误")
                        : entry.entityId();
                int subColor = entry.hasNbt() ? (validNbt ? 0xFF8CFFD6 : 0xFFFF7A7A) : 0xFFD9B568;
                graphics.drawString(this.font, trimToWidth(name, Math.max(24, rightContentW - 18 - countW)), rx + 6, ry + 2, 0xFFFFF8DF, false);
                if (!countBadge.isEmpty()) {
                    graphics.drawString(this.font, countBadge, rx + rightContentW - 14 - countW, ry + 2, 0xFFFFE47A, false);
                }
                graphics.drawString(this.font, trimToWidth(subLine, Math.max(24, rightContentW - 18)), rx + 6, ry + 11, subColor, false);
                graphics.drawString(this.font, "×", rx + rightContentW - 10, ry + 6,
                        hoverClose ? 0xFFFF6E6E : 0xFFCFA866, false);
            }
        }

        // =====================================================================
        // 底部 NBT 配置区 + 快捷开关 + 召唤数量栏
        // =====================================================================
        int secY = nbtSectionTop();
        int rightEdge = left + panelW - PAD_X;
        if (editing == null) {
            graphics.drawString(this.font, Component.translatable("gui.ae2_lunyi.scepter.nbt_none_selected"),
                    mx, secY + 3, 0xFF9C845E, false);
        } else {
            String curName = EntityNbtCatalog.resolveEntryDisplayName(editing);
            boolean valid = SummonEntry.isValidNbtOrEmpty(editing.nbtSnbt());
            Component statusComp = !editing.hasNbt()
                    ? Component.translatable("gui.ae2_lunyi.scepter.nbt_status_default")
                    : (valid ? Component.translatable("gui.ae2_lunyi.scepter.nbt_status_valid")
                             : Component.translatable("gui.ae2_lunyi.scepter.nbt_status_invalid"));
            int statusColor = !editing.hasNbt() ? 0xFFA89470 : (valid ? 0xFF7BFF9A : 0xFFFF6B6B);
            String titleStr = "NBT · " + trimToWidth(curName, 160) + "  ";
            graphics.drawString(this.font, titleStr, mx, secY + 3, 0xFFFFE28A, false);
            graphics.drawString(this.font, statusComp, mx + this.font.width(titleStr), secY + 3, statusColor, false);

            drawSmallButton(graphics, rightEdge - 46, secY, 46, 14,
                    Component.translatable("gui.ae2_lunyi.scepter.nbt_clear"), mouseX, mouseY);
            drawSmallGoldChip(graphics, rightEdge - 134, secY, 84, 14,
                    Component.translatable("gui.ae2_lunyi.scepter.nbt_choose_preset"),
                    true, mouseX, mouseY);
        }

        // 通用 NBT 快捷布尔标签（无AI / 无敌 / 静音 / 发光 / 永不消失 / 无重力）
        int fx = mx;
        int fy = quickFlagRowTop();
        String curNbt = editing != null ? editing.nbtSnbt() : "";
        for (EntityNbtCatalog.QuickFlag flag : EntityNbtCatalog.QUICK_FLAGS) {
            Component label = Component.translatable(flag.translationKey());
            int chipW = Math.max(46, this.font.width(label) + 12);
            boolean active = editing != null && EntityNbtCatalog.hasBooleanFlag(curNbt, flag.nbtKey());
            drawSmallGoldChip(graphics, fx, fy, chipW, 15, label, active, mouseX, mouseY);
            fx += chipW + 5;
        }

        // 召唤数量选择与手动输入栏（严格位于无AI/无敌/静音/发光/永不消失/无重力下方）
        int cy = countRowTop();
        Component countLabel = Component.translatable("gui.ae2_lunyi.scepter.summon_count_label");
        graphics.drawString(this.font, countLabel, mx, cy + 4, 0xFFFFE28A, false);
        int minusX = countBoxX() - 16;
        drawSmallButton(graphics, minusX, cy, 14, 16, Component.literal("-"), mouseX, mouseY);
        int plusX = countBoxX() + 40;
        drawSmallButton(graphics, plusX, cy, 14, 16, Component.literal("+"), mouseX, mouseY);

        int activeCount = activeSummonCount();
        int px = plusX + 20;
        for (int preset : COUNT_PRESETS) {
            String txt = Integer.toString(preset);
            int chipW = Math.max(24, this.font.width(txt) + 10);
            if (px + chipW > rightEdge) break;
            drawSmallGoldChip(graphics, px, cy, chipW, 16, Component.literal(txt), activeCount == preset, mouseX, mouseY);
            px += chipW + 4;
        }

        // 底部提示与确认/返回按钮
        int btnY = top + panelH - 26;
        int hintMaxW = Math.max(60, (left + panelW - 186) - mx);
        String hintStr = trimToWidth(Component.translatable("gui.ae2_lunyi.scepter.multi_entity_nbt_hint").getString(), hintMaxW);
        graphics.drawString(this.font, hintStr, mx, btnY + 6, 0xFFC0A678, false);
        drawGoldButton(graphics, left + panelW - 178, btnY, 80, 20,
                Component.translatable("gui.ae2_lunyi.scepter.back"), mouseX, mouseY, false);
        drawGoldButton(graphics, left + panelW - 92, btnY, 80, 20,
                Component.translatable("gui.ae2_lunyi.scepter.confirm"), mouseX, mouseY, true);

        super.render(graphics, mouseX, mouseY, partialTick);

        // 悬浮实体信息 + 3D 样貌预览卡（渲染在最顶层）
        if (hoverTarget != null) {
            renderHoverEntityCard(graphics, hoverTarget);
        }
    }

    private void renderHoverEntityCard(GuiGraphics graphics, HoverTarget target) {
        Entry entry = target.entry;
        String nbtSnbt = target.selectedEntry != null ? target.selectedEntry.nbtSnbt() : "";
        Entity previewEntity = resolvePreviewEntitySafely(entry, nbtSnbt);
        boolean canRenderModel = previewEntity != null && isPreviewModelSupported(entry, previewEntity);

        List<String> infoLines = new ArrayList<>();
        String title = target.selectedEntry != null
                ? EntityNbtCatalog.resolveEntryDisplayName(target.selectedEntry)
                : entry.displayName;
        infoLines.add(entry.id);
        infoLines.add("模组: " + entry.modName);
        infoLines.add("分类: " + (entry.living ? "生物" : "非生物") + " · " + mobCategoryLabel(entry.entityType.getCategory()));
        float bbW = previewEntity != null ? previewEntity.getBbWidth() : entry.entityType.getWidth();
        float bbH = previewEntity != null ? previewEntity.getBbHeight() : entry.entityType.getHeight();
        infoLines.add(String.format(Locale.ROOT, "尺寸: %.2f × %.2f", bbW, bbH));
        if (previewEntity instanceof LivingEntity living) {
            float maxHp = living.getMaxHealth();
            if (Float.isFinite(maxHp) && maxHp > 0.0F) {
                String hpLine = "生命: " + formatStat(maxHp);
                int armor = living.getArmorValue();
                if (armor > 0) {
                    hpLine += "  护甲: " + armor;
                }
                infoLines.add(hpLine);
            }
        }
        if (target.selectedEntry != null) {
            infoLines.add("召唤数量: ×" + target.selectedEntry.count());
            if (target.selectedEntry.hasNbt()) {
                infoLines.add("NBT: " + trimToWidth(target.selectedEntry.nbtSnbt(), 126));
            }
        }

        int previewBoxW = canRenderModel ? 66 : 0;
        int previewBoxH = canRenderModel ? 74 : 0;
        int textMaxW = 148;
        int measuredTextW = this.font.width(trimToWidth(title, textMaxW));
        for (String line : infoLines) {
            measuredTextW = Math.max(measuredTextW, this.font.width(trimToWidth(line, textMaxW)));
        }
        int pad = 7;
        int gap = canRenderModel ? 7 : 0;
        int cardW = pad * 2 + previewBoxW + gap + Math.min(textMaxW, measuredTextW + 4);
        int textBlockH = 13 + infoLines.size() * 10;
        int cardH = pad * 2 + Math.max(previewBoxH, textBlockH);

        int cardX = target.fromRightColumn ? (target.anchorX - cardW) : target.anchorX;
        if (cardX + cardW > this.width - 4) {
            cardX = entityColX() - cardW - 6;
        }
        if (cardX < 4) {
            cardX = Math.max(4, Math.min(this.width - cardW - 4, target.anchorX));
        }
        int cardY = Mth.clamp(target.anchorY - 12, 4, Math.max(4, this.height - cardH - 4));

        graphics.pose().pushPose();
        graphics.pose().translate(0.0F, 0.0F, 320.0F);

        graphics.fill(cardX - 1, cardY - 1, cardX + cardW + 1, cardY + cardH + 1, 0xFFFFCA58);
        graphics.fill(cardX, cardY, cardX + cardW, cardY + cardH, 0xF5160E05);

        int textX = cardX + pad;
        if (canRenderModel) {
            int pbx = cardX + pad;
            int pby = cardY + (cardH - previewBoxH) / 2;
            graphics.fill(pbx - 1, pby - 1, pbx + previewBoxW + 1, pby + previewBoxH + 1, 0xFF8C6830);
            graphics.fill(pbx, pby, pbx + previewBoxW, pby + previewBoxH, 0xEE0D0803);
            renderEntityModelSafely(graphics, pbx, pby, previewBoxW, previewBoxH, previewEntity,
                    previewCacheKey(entry.id, nbtSnbt));
            textX = pbx + previewBoxW + gap;
        }

        int ty = cardY + pad;
        graphics.drawString(this.font, trimToWidth(title, textMaxW), textX, ty, 0xFFFFE8A6, false);
        ty += 12;
        for (int i = 0; i < infoLines.size(); i++) {
            String line = infoLines.get(i);
            int color = (i == 0) ? 0xFFB89E70
                    : (line.startsWith("生命:") ? 0xFF8CFFAC
                    : (line.startsWith("召唤数量:") ? 0xFFFFDF73
                    : (line.startsWith("NBT:") ? 0xFF8CFFD6 : 0xFFE5D4B3)));
            graphics.drawString(this.font, trimToWidth(line, textMaxW), textX, ty, color, false);
            ty += 10;
        }

        graphics.pose().popPose();
    }

    private static String previewCacheKey(String entityId, String nbtSnbt) {
        return (nbtSnbt == null || nbtSnbt.isEmpty()) ? entityId : (entityId + "\0" + nbtSnbt);
    }

    @Nullable
    private Entity resolvePreviewEntitySafely(Entry entry, String nbtSnbt) {
        String key = previewCacheKey(entry.id, nbtSnbt);
        if (FAILED_PREVIEW_KEYS.contains(key)) return null;
        Entity cached = previewEntityCache.get(key);
        if (cached != null) return cached;

        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null) return null;
        try {
            Entity entity = entry.entityType.create(mc.level);
            if (entity == null) {
                FAILED_PREVIEW_KEYS.add(key);
                return null;
            }
            if (nbtSnbt != null && !nbtSnbt.isEmpty()) {
                CompoundTag tag = SummonEntry.parseNbtOrNull(nbtSnbt);
                if (tag != null && !tag.isEmpty()) {
                    try {
                        entity.load(SummonEntry.sanitizeEntityNbt(tag));
                    } catch (Throwable ignored) {
                    }
                }
            }
            previewEntityCache.put(key, entity);
            return entity;
        } catch (Throwable t) {
            FAILED_PREVIEW_KEYS.add(key);
            return null;
        }
    }

    private static boolean isPreviewModelSupported(Entry entry, Entity entity) {
        if (NON_VISUAL_ENTITY_IDS.contains(entry.id)) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) return false;
        try {
            EntityRenderDispatcher dispatcher = mc.getEntityRenderDispatcher();
            EntityRenderer<?> renderer = dispatcher.getRenderer(entity);
            return renderer != null && !(renderer instanceof NoopRenderer<?>);
        } catch (Throwable t) {
            return false;
        }
    }

    private static void renderEntityModelSafely(GuiGraphics graphics, int boxX, int boxY, int boxW, int boxH,
                                                Entity entity, String cacheKey) {
        if (FAILED_PREVIEW_KEYS.contains(cacheKey)) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) return;
        EntityRenderDispatcher dispatcher = mc.getEntityRenderDispatcher();
        float width = Math.max(0.45F, entity.getBbWidth());
        float height = Math.max(0.45F, entity.getBbHeight());
        if (!Float.isFinite(width) || !Float.isFinite(height)) {
            width = 0.8F;
            height = 1.6F;
        }
        float maxDim = Math.max(width * 1.25F, height);
        float scale = Mth.clamp(44.0F / maxDim, 5.5F, 34.0F);
        float yawDeg = ((Util.getMillis() % 7200L) / 7200.0F) * 360.0F;

        graphics.flush();
        graphics.enableScissor(boxX, boxY, boxX + boxW, boxY + boxH);
        graphics.pose().pushPose();
        try {
            float centerX = boxX + boxW * 0.5F;
            float baseY = boxY + boxH * 0.5F + (height * 0.5F) * scale;
            baseY = Mth.clamp(baseY, boxY + boxH * 0.55F, boxY + boxH - 5.0F);

            graphics.pose().translate(centerX, baseY, 60.0F);
            graphics.pose().scale(scale, scale, -scale);
            graphics.pose().mulPose(Axis.ZP.rotationDegrees(180.0F));
            graphics.pose().mulPose(Axis.XP.rotationDegrees(-12.0F));
            graphics.pose().mulPose(Axis.YP.rotationDegrees(yawDeg));

            if (entity instanceof LivingEntity living) {
                living.yBodyRot = 180.0F;
                living.yBodyRotO = 180.0F;
                living.setYRot(180.0F);
                living.yRotO = 180.0F;
                living.yHeadRot = 180.0F;
                living.yHeadRotO = 180.0F;
                living.setXRot(0.0F);
                living.xRotO = 0.0F;
            } else {
                entity.setYRot(0.0F);
                entity.yRotO = 0.0F;
                entity.setXRot(0.0F);
                entity.xRotO = 0.0F;
            }

            Lighting.setupForEntityInInventory();
            dispatcher.setRenderShadow(false);
            RenderSystem.runAsFancy(() ->
                    dispatcher.render(entity, 0.0D, 0.0D, 0.0D, 0.0F, 1.0F,
                            graphics.pose(), graphics.bufferSource(), 0xF000F0));
            graphics.flush();
        } catch (Throwable t) {
            FAILED_PREVIEW_KEYS.add(cacheKey);
        } finally {
            try {
                dispatcher.setRenderShadow(true);
            } catch (Throwable ignored) {
            }
            graphics.pose().popPose();
            graphics.disableScissor();
            Lighting.setupFor3DItems();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        }
    }

    private static String mobCategoryLabel(MobCategory cat) {
        if (cat == null) return "杂项";
        return switch (cat) {
            case MONSTER -> "怪物";
            case CREATURE -> "动物";
            case AMBIENT -> "环境";
            case AXOLOTLS -> "美西螈";
            case UNDERGROUND_WATER_CREATURE -> "地下水生";
            case WATER_CREATURE -> "水生生物";
            case WATER_AMBIENT -> "水生环境";
            case MISC -> "杂项";
        };
    }

    private static String formatStat(float val) {
        if (Math.abs(val - Math.round(val)) < 0.05F) {
            return Integer.toString(Math.round(val));
        }
        return String.format(Locale.ROOT, "%.1f", val);
    }

    private void renderPresetOverlay(GuiGraphics graphics, int mouseX, int mouseY) {
        int left = panelLeft();
        int top = panelTop();
        int panelW = panelWidth();
        int panelH = panelHeight();
        int lx = modColX();
        int listW = innerWidth();

        SummonEntry editing = currentEditing();
        String entityName = editing != null
                ? ScepterCreationRadialScreen.resolveEntityDisplayName(editing.entityId()) : "";
        Component overlayTitle = Component.translatable("gui.ae2_lunyi.scepter.nbt_preset_title", entityName);
        graphics.drawCenteredString(this.font, overlayTitle, left + panelW / 2, top + 8, 0xFFFFE8A6);

        String count = filteredPresets.size() + " / " + activePresets.size();
        graphics.drawString(this.font, count, left + panelW - PAD_X - this.font.width(count), top + 10, 0xFFB89E70, false);

        drawSmallButton(graphics, left + panelW - PAD_X - 66, top + 27, 66, 16,
                Component.translatable("gui.ae2_lunyi.scepter.nbt_preset_back"), mouseX, mouseY);

        int ly = overlayListTop();
        int lh = overlayListHeight();
        int rows = overlayVisibleRows();
        graphics.fill(lx - 1, ly - 1, lx + listW + 1, ly + lh + 1, 0xFF9C7638);
        graphics.fill(lx, ly, lx + listW, ly + lh, 0xDD110B04);

        int contentW = listW - 8;
        if (filteredPresets.isEmpty()) {
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.ae2_lunyi.scepter.nbt_preset_empty"),
                    lx + contentW / 2, ly + lh / 2 - 4, 0xFF9C845E);
        } else {
            for (int i = 0; i < rows; i++) {
                int idx = presetScroll + i;
                if (idx >= filteredPresets.size()) break;
                EntityNbtCatalog.NbtPreset preset = filteredPresets.get(idx);
                int ry = ly + i * ROW_H;
                boolean isCurrent = editing != null && editing.nbtSnbt().equals(preset.nbtSnbt());
                boolean isHover = mouseX >= lx && mouseX < lx + contentW && mouseY >= ry && mouseY < ry + ROW_H;

                int rowBg = isCurrent ? 0xE86C420E : (isHover ? 0xD8482B0A : (i % 2 == 0 ? 0x80181007 : 0x80120C05));
                graphics.fill(lx + 1, ry + 1, lx + contentW, ry + ROW_H - 1, rowBg);
                if (isCurrent) {
                    graphics.fill(lx + 1, ry + 1, lx + 3, ry + ROW_H - 1, 0xFFFFEC8E);
                }

                String catTag = "[" + preset.category() + "]";
                int catW = this.font.width(catTag);
                int catX = lx + contentW - catW - 6;
                graphics.drawString(this.font, catTag, catX, ry + 6, 0xFFFFD66B, false);

                graphics.drawString(this.font, trimToWidth(preset.label(), contentW - catW - 18),
                        lx + 7, ry + 2, 0xFFFFF8DF, false);
                graphics.drawString(this.font, trimToWidth(preset.nbtSnbt(), contentW - catW - 18),
                        lx + 7, ry + 11, 0xFF8CFFD6, false);
            }
        }

        int btnY = top + panelH - 27;
        graphics.drawString(this.font, Component.translatable("gui.ae2_lunyi.scepter.nbt_preset_hint"),
                lx, btnY + 6, 0xFFC0A678, false);
        drawGoldButton(graphics, left + panelW - 92, btnY, 80, 20,
                Component.translatable("gui.ae2_lunyi.scepter.nbt_preset_back"), mouseX, mouseY, false);
    }

    private String trimToWidth(String text, int maxW) {
        if (text == null) return "";
        if (this.font.width(text) <= maxW) return text;
        return this.font.plainSubstrByWidth(text, Math.max(8, maxW - 8)) + "…";
    }

    private void drawSmallButton(GuiGraphics graphics, int x, int y, int w, int h, Component label,
                                 int mouseX, int mouseY) {
        boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        graphics.fill(x - 1, y - 1, x + w + 1, y + h + 1, hover ? 0xFFFFD878 : 0xFF7A5B2C);
        graphics.fill(x, y, x + w, y + h, hover ? 0xDC4A2C0E : 0xCC221609);
        graphics.drawCenteredString(this.font, label, x + w / 2, y + (h - 8) / 2, hover ? 0xFFFFFFFF : 0xFFDDC698);
    }

    private void drawSmallGoldChip(GuiGraphics graphics, int x, int y, int w, int h, Component label,
                                   boolean selected, int mouseX, int mouseY) {
        boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        int bg = selected ? 0xEA68400F : (hover ? 0xDC38240C : 0xCC1B1208);
        int border = selected ? 0xFFFFEC8E : (hover ? 0xFFDCA842 : 0xFF6B5028);
        graphics.fill(x - 1, y - 1, x + w + 1, y + h + 1, border);
        graphics.fill(x, y, x + w, y + h, bg);
        graphics.drawCenteredString(this.font, label, x + w / 2, y + (h - 8) / 2, selected ? 0xFFFFFFFF : 0xFFE2D0A4);
    }

    private void drawGoldButton(GuiGraphics graphics, int x, int y, int w, int h, Component label,
                                int mouseX, int mouseY, boolean primary) {
        boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        int bg = primary ? (hover ? 0xEB6E440E : 0xDE4B2D08) : (hover ? 0xDC38240C : 0xCC1E1409);
        int border = primary ? (hover ? 0xFFFFEC8E : 0xFFFFBF42) : (hover ? 0xFFDCA842 : 0xFF6B5028);
        graphics.fill(x - 1, y - 1, x + w + 1, y + h + 1, border);
        graphics.fill(x, y, x + w, y + h, bg);
        graphics.drawCenteredString(this.font, label, x + w / 2, y + 6, primary ? 0xFFFFF8DF : 0xFFE0CCA4);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (button != 0) return false;

        int left = panelLeft();
        int top = panelTop();
        int panelW = panelWidth();
        int panelH = panelHeight();
        int mx = modColX();

        if (presetOverlayOpen) {
            if (mouseX >= left + panelW - PAD_X - 66 && mouseX < left + panelW - PAD_X && mouseY >= top + 27 && mouseY < top + 43) {
                closePresetOverlay();
                return true;
            }
            int btnY = top + panelH - 27;
            if (mouseX >= left + panelW - 92 && mouseX < left + panelW - 12 && mouseY >= btnY && mouseY < btnY + 20) {
                closePresetOverlay();
                return true;
            }
            int ly = overlayListTop();
            int lh = overlayListHeight();
            int contentW = innerWidth() - 8;
            if (mouseX >= mx && mouseX < mx + contentW && mouseY >= ly && mouseY < ly + lh) {
                int idx = presetScroll + (int) ((mouseY - ly) / ROW_H);
                if (idx >= 0 && idx < filteredPresets.size()) {
                    applySelectedPreset(filteredPresets.get(idx));
                    return true;
                }
            }
            return false;
        }

        // 最左侧常驻模组列：重置按钮 + 列表点击
        int mw = modColW();
        if (!selectedModNamespace.isEmpty()
                && mouseX >= mx + mw - 30 && mouseX < mx + mw && mouseY >= top + 24 && mouseY < top + 37) {
            selectedModNamespace = "";
            leftScroll = 0;
            rebuildFilter(searchBox != null ? searchBox.getValue() : "");
            playClick();
            return true;
        }
        int my = modListTop();
        int mh = modListHeight();
        if (mouseX >= mx && mouseX < mx + mw - 8 && mouseY >= my && mouseY < my + mh) {
            int idx = modScroll + (int) ((mouseY - my) / MOD_ROW_H);
            if (idx >= 0 && idx < modOptions.size()) {
                String targetNs = modOptions.get(idx).namespace;
                if (!targetNs.equals(selectedModNamespace)) {
                    selectedModNamespace = targetNs;
                    leftScroll = 0;
                    rebuildFilter(searchBox != null ? searchBox.getValue() : "");
                }
                playClick();
                return true;
            }
        }

        // 中间栏：全部 / 生物 / 非生物 分类芯片
        int ex = entityColX();
        int ew = entityColW();
        int fyFilter = filterRowTop();
        if (mouseY >= fyFilter && mouseY < fyFilter + 15) {
            int fxFilter = ex;
            for (EntityKindFilter kf : EntityKindFilter.values()) {
                Component lbl = Component.translatable(kf.translationKey);
                int chipW = Math.max(36, this.font.width(lbl) + 12);
                if (mouseX >= fxFilter && mouseX < fxFilter + chipW) {
                    if (kindFilter != kf) {
                        kindFilter = kf;
                        leftScroll = 0;
                        rebuildModOptions();
                        rebuildFilter(searchBox != null ? searchBox.getValue() : "");
                        playClick();
                    }
                    return true;
                }
                fxFilter += chipW + 4;
            }
        }

        int btnY = top + panelH - 26;
        if (mouseX >= left + panelW - 92 && mouseX < left + panelW - 12 && mouseY >= btnY && mouseY < btnY + 20) {
            confirmAndClose();
            return true;
        }
        if (mouseX >= left + panelW - 178 && mouseX < left + panelW - 98 && mouseY >= btnY && mouseY < btnY + 20) {
            backToWheel();
            return true;
        }

        // 右侧「导入副手」与「清空」按钮
        int rx = rightColX();
        int rw = rightColW();
        Minecraft mc = Minecraft.getInstance();
        boolean hasOffhandImport = mc.player != null && EntityNbtCatalog.extractFromOtherHand(mc.player, hand) != null;
        if (hasOffhandImport && mouseX >= rx + rw - 90 && mouseX < rx + rw - 40
                && mouseY >= fyFilter && mouseY < fyFilter + 15) {
            importFromOtherHand();
            return true;
        }
        if (mouseX >= rx + rw - 36 && mouseX < rx + rw && mouseY >= fyFilter && mouseY < fyFilter + 15) {
            if (!selectedEntries.isEmpty()) {
                selectedEntries.clear();
                editingIndex = -1;
                rightScroll = 0;
                syncEditingBoxes();
                playClick();
            }
            return true;
        }

        // NBT 配置区按钮（选择 NBT 预设 / 清空 NBT）
        SummonEntry editing = currentEditing();
        int secY = nbtSectionTop();
        int rightEdge = left + panelW - PAD_X;
        if (editing != null && mouseY >= secY && mouseY < secY + 14) {
            if (mouseX >= rightEdge - 46 && mouseX < rightEdge) {
                selectedEntries.set(editingIndex, editing.withNbt(""));
                syncNbtBoxFromEditing();
                playClick();
                return true;
            }
            if (mouseX >= rightEdge - 134 && mouseX < rightEdge - 50) {
                openPresetOverlay();
                return true;
            }
        }

        // 通用 NBT 快捷开关
        int fx = mx;
        int fy = quickFlagRowTop();
        if (editing != null && mouseY >= fy && mouseY < fy + 15) {
            for (EntityNbtCatalog.QuickFlag flag : EntityNbtCatalog.QUICK_FLAGS) {
                Component label = Component.translatable(flag.translationKey());
                int chipW = Math.max(46, this.font.width(label) + 12);
                if (mouseX >= fx && mouseX < fx + chipW) {
                    String nextNbt = EntityNbtCatalog.toggleBooleanFlag(editing.nbtSnbt(), flag.nbtKey());
                    selectedEntries.set(editingIndex, editing.withNbt(nextNbt));
                    syncNbtBoxFromEditing();
                    playClick();
                    return true;
                }
                fx += chipW + 5;
            }
        }

        // 召唤数量：- / + 按钮与快捷选择预设（位于无AI等快捷开关下方）
        int cy = countRowTop();
        if (mouseY >= cy && mouseY < cy + 16) {
            int minusX = countBoxX() - 16;
            if (mouseX >= minusX && mouseX < minusX + 14) {
                int step = hasShiftDown() ? 10 : 1;
                setActiveSummonCount(activeSummonCount() - step, true);
                playClick();
                return true;
            }
            int plusX = countBoxX() + 40;
            if (mouseX >= plusX && mouseX < plusX + 14) {
                int step = hasShiftDown() ? 10 : 1;
                setActiveSummonCount(activeSummonCount() + step, true);
                playClick();
                return true;
            }
            int px = plusX + 20;
            for (int preset : COUNT_PRESETS) {
                String txt = Integer.toString(preset);
                int chipW = Math.max(24, this.font.width(txt) + 10);
                if (px + chipW > rightEdge) break;
                if (mouseX >= px && mouseX < px + chipW) {
                    setActiveSummonCount(preset, true);
                    playClick();
                    return true;
                }
                px += chipW + 4;
            }
        }

        int ly = listTop();
        int lh = listHeight();
        // 中间实体列表：点击添加或聚焦（再次点击当前聚焦项则取消）
        if (mouseX >= ex && mouseX < ex + ew - 8 && mouseY >= ly && mouseY < ly + lh) {
            int idx = leftScroll + (int) ((mouseY - ly) / ROW_H);
            if (idx >= 0 && idx < filtered.size()) {
                onClickEntity(filtered.get(idx).id);
                return true;
            }
        }
        // 右侧已选列表：点击 × 移除，点击条目主体聚焦编辑 NBT 与数量
        int rightContentW = rw - 8;
        if (mouseX >= rx && mouseX < rx + rightContentW && mouseY >= ly && mouseY < ly + lh) {
            int idx = rightScroll + (int) ((mouseY - ly) / ROW_H);
            if (idx >= 0 && idx < selectedEntries.size()) {
                if (mouseX >= rx + rightContentW - 14) {
                    selectedEntries.remove(idx);
                    if (selectedEntries.isEmpty()) {
                        editingIndex = -1;
                    } else if (editingIndex >= selectedEntries.size()) {
                        editingIndex = selectedEntries.size() - 1;
                    } else if (idx < editingIndex) {
                        editingIndex--;
                    }
                    clampRightScroll();
                    syncEditingBoxes();
                } else {
                    editingIndex = idx;
                    syncEditingBoxes();
                }
                playClick();
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollY == 0.0) return false;
        int delta = scrollY > 0 ? -2 : 2;
        if (presetOverlayOpen) {
            int maxP = Math.max(0, filteredPresets.size() - overlayVisibleRows());
            presetScroll = Mth.clamp(presetScroll + delta, 0, maxP);
            return true;
        }
        // 悬停在召唤数量行滚轮微调数量
        int cy = countRowTop();
        if (mouseY >= cy && mouseY < cy + 16 && mouseX >= modColX() && mouseX < panelLeft() + panelWidth() - PAD_X) {
            int step = hasShiftDown() ? 10 : 1;
            setActiveSummonCount(activeSummonCount() + (scrollY > 0 ? step : -step), true);
            return true;
        }
        if (mouseX < entityColX()) {
            int maxM = Math.max(0, modOptions.size() - modVisibleRows());
            modScroll = Mth.clamp(modScroll + delta, 0, maxM);
        } else if (mouseX >= rightColX()) {
            int maxR = Math.max(0, selectedEntries.size() - visibleRows());
            rightScroll = Mth.clamp(rightScroll + delta, 0, maxR);
        } else {
            int maxL = Math.max(0, filtered.size() - visibleRows());
            leftScroll = Mth.clamp(leftScroll + delta, 0, maxL);
        }
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (presetOverlayOpen) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                closePresetOverlay();
                return true;
            }
            if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) && !filteredPresets.isEmpty()) {
                applySelectedPreset(filteredPresets.get(0));
                return true;
            }
            return super.keyPressed(keyCode, scanCode, modifiers);
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            backToWheel();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            if (countBox != null && countBox.isFocused()) {
                syncCountBoxFromEditing();
                countBox.setFocused(false);
                return true;
            }
            if (nbtBox == null || !nbtBox.isFocused()) {
                confirmAndClose();
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
