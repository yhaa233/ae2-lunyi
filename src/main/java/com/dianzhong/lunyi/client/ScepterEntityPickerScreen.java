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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * 「世界权柄 · 生命权能」实体多选、分类筛选、悬浮信息与样貌预览、NBT 与召唤数量配置界面：
 * <ul>
 *   <li>左侧列出整合包全部可召唤实体（支持拼音/ID/模组名搜索），支持按「全部 / 生物 / 非生物」与「模组」分类筛选；</li>
 *   <li>悬浮任意实体条目时展示实体信息与 3D 样貌预览（无法展示的实体自动跳过预览，仅显示信息卡）；</li>
 *   <li>右侧列出已选条目（支持同一实体配置不同 NBT 与独立召唤数量），点击条目切换编辑，点击 × 移除；</li>
 *   <li>底部 NBT 配置区支持预设/变体选择、副手导入、通用布尔标签快捷开关（无AI/无敌/静音/发光/永不消失/无重力），
 *       并在快捷开关下方提供可手动输入也可直接快捷选择的「召唤数量」控制栏。</li>
 * </ul>
 */
public final class ScepterEntityPickerScreen extends Screen {
    private static final int PANEL_W = 508;
    private static final int LEFT_W = 276;
    private static final int RIGHT_W = 200;
    private static final int COL_GAP = 10;
    private static final int ROW_H = 21;
    private static final int[] COUNT_PRESETS = {1, 2, 4, 8, 16, 32, 64};

    /** 静态缓存各实体类型是否为生物（避免重复创建 MISC 实体探测）。 */
    private static final Map<ResourceLocation, Boolean> LIVING_TYPE_CACHE = new ConcurrentHashMap<>();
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

    private enum OverlayMode {
        NONE,
        PRESET,
        MOD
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
            int count,
            PinyinSearch.Target searchTarget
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

    private final List<ModOption> allModOptions = new ArrayList<>();
    private final List<ModOption> filteredModOptions = new ArrayList<>();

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
    private EditBox modSearchBox;

    private EntityKindFilter kindFilter = EntityKindFilter.ALL;
    private String selectedModNamespace = ""; // "" = 全部模组
    private int defaultSummonCount = GoldenScepterItem.MIN_SUMMON_COUNT;

    private int leftScroll = 0;
    private int rightScroll = 0;
    private int editingIndex = -1;
    private boolean syncingNbtBox = false;
    private boolean syncingCountBox = false;

    private OverlayMode overlayMode = OverlayMode.NONE;
    private final List<EntityNbtCatalog.NbtPreset> activePresets = new ArrayList<>();
    private final List<EntityNbtCatalog.NbtPreset> filteredPresets = new ArrayList<>();
    private int presetScroll = 0;
    private int modScroll = 0;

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
            String name = type.getDescription().getString();
            boolean living = isLivingEntityType(key, type, level);
            Entry entry = new Entry(idStr, ns, modName, name, type, living,
                    PinyinSearch.compile(name, idStr, modName, ns));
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
        if ("minecraft".equals(namespace)) return "Minecraft";
        try {
            ModList modList = ModList.get();
            if (modList != null) {
                var container = modList.getModContainerById(namespace);
                if (container.isPresent()) {
                    String name = container.get().getModInfo().getDisplayName();
                    if (name != null && !name.isBlank()) {
                        return name;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        if (namespace == null || namespace.isEmpty()) return "Unknown";
        return Character.toUpperCase(namespace.charAt(0)) + namespace.substring(1);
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
            String disp = names.getOrDefault(ns, ns);
            mods.add(new ModOption(ns, disp, kv.getValue(), PinyinSearch.compile(disp, ns)));
        }
        mods.sort((a, b) -> {
            if ("minecraft".equals(a.namespace)) return -1;
            if ("minecraft".equals(b.namespace)) return 1;
            return a.displayName.compareToIgnoreCase(b.displayName);
        });

        allModOptions.clear();
        String allLabel = Component.translatable("gui.ae2_lunyi.scepter.entity_mod.all").getString();
        allModOptions.add(new ModOption("", allLabel, totalMatchingKind, PinyinSearch.compile(allLabel, "all")));
        allModOptions.addAll(mods);

        if (!selectedModNamespace.isEmpty() && !counts.containsKey(selectedModNamespace)) {
            selectedModNamespace = "";
        }
        rebuildModFilter(modSearchBox != null ? modSearchBox.getValue() : "");
    }

    static boolean matchesKindFilter(Entry entry, EntityKindFilter filter) {
        return switch (filter) {
            case ALL -> true;
            case LIVING -> entry.living;
            case NON_LIVING -> !entry.living;
        };
    }

    private int panelHeight() {
        return Math.min(352, Math.max(274, this.height - 14));
    }

    private int panelLeft() {
        return (this.width - PANEL_W) / 2;
    }

    private int panelTop() {
        return (this.height - panelHeight()) / 2;
    }

    private int leftColX() {
        return panelLeft() + 11;
    }

    private int rightColX() {
        return leftColX() + LEFT_W + COL_GAP;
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
        return leftColX() + labelW + 17;
    }

    @Override
    protected void init() {
        String prevSearch = searchBox != null ? searchBox.getValue() : "";
        this.searchBox = new EditBox(this.font, leftColX(), panelTop() + 23, LEFT_W, 18,
                Component.translatable("gui.ae2_lunyi.scepter.search_entity"));
        this.searchBox.setHint(Component.translatable("gui.ae2_lunyi.scepter.search_entity_hint"));
        this.searchBox.setMaxLength(128);
        this.searchBox.setValue(prevSearch);
        this.searchBox.setResponder(this::rebuildFilter);
        this.addRenderableWidget(this.searchBox);

        this.nbtBox = new EditBox(this.font, leftColX(), nbtBoxTop(), PANEL_W - 22, 17,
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

        this.presetSearchBox = new EditBox(this.font, leftColX(), panelTop() + 26, PANEL_W - 92, 18,
                Component.translatable("gui.ae2_lunyi.scepter.nbt_preset_search"));
        this.presetSearchBox.setHint(Component.translatable("gui.ae2_lunyi.scepter.nbt_preset_search_hint"));
        this.presetSearchBox.setMaxLength(128);
        this.presetSearchBox.setResponder(this::rebuildPresetFilter);
        this.presetSearchBox.visible = false;
        this.addRenderableWidget(this.presetSearchBox);

        this.modSearchBox = new EditBox(this.font, leftColX(), panelTop() + 26, PANEL_W - 92, 18,
                Component.translatable("gui.ae2_lunyi.scepter.entity_mod.title"));
        this.modSearchBox.setHint(Component.translatable("gui.ae2_lunyi.scepter.entity_mod.search_hint"));
        this.modSearchBox.setMaxLength(128);
        this.modSearchBox.setResponder(this::rebuildModFilter);
        this.modSearchBox.visible = false;
        this.addRenderableWidget(this.modSearchBox);

        this.addRenderableWidget(new ScepterListScrollbar(leftColX() + LEFT_W, listTop(), listHeight(), visibleRows(),
                () -> overlayMode != OverlayMode.NONE ? 0 : filtered.size(), () -> leftScroll, value -> leftScroll = value));
        this.addRenderableWidget(new ScepterListScrollbar(rightColX() + RIGHT_W, listTop(), listHeight(), visibleRows(),
                () -> overlayMode != OverlayMode.NONE ? 0 : selectedEntries.size(), () -> rightScroll, value -> rightScroll = value));
        this.addRenderableWidget(new ScepterListScrollbar(leftColX() + PANEL_W - 22, overlayListTop(), overlayListHeight(),
                overlayVisibleRows(), () -> switch (overlayMode) {
                    case PRESET -> filteredPresets.size();
                    case MOD -> filteredModOptions.size();
                    case NONE -> 0;
                },
                () -> overlayMode == OverlayMode.MOD ? modScroll : presetScroll,
                value -> {
                    if (overlayMode == OverlayMode.MOD) modScroll = value;
                    else presetScroll = value;
                }));

        syncEditingBoxes();
        updateWidgetVisibility();
        this.setInitialFocus(this.searchBox);
        rebuildFilter(prevSearch);
    }

    @Override
    public void removed() {
        previewEntityCache.clear();
        super.removed();
    }

    private void updateWidgetVisibility() {
        boolean mainVisible = (overlayMode == OverlayMode.NONE);
        if (searchBox != null) searchBox.visible = mainVisible;
        if (nbtBox != null) nbtBox.visible = mainVisible;
        if (countBox != null) countBox.visible = mainVisible;
        if (presetSearchBox != null) presetSearchBox.visible = (overlayMode == OverlayMode.PRESET);
        if (modSearchBox != null) modSearchBox.visible = (overlayMode == OverlayMode.MOD);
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

    private void rebuildModFilter(String query) {
        filteredModOptions.clear();
        String[] terms = PinyinSearch.splitTerms(query);
        if (terms.length == 0) {
            filteredModOptions.addAll(allModOptions);
        } else {
            for (ModOption m : allModOptions) {
                if (PinyinSearch.matchesAll(m.searchTarget(), terms)) {
                    filteredModOptions.add(m);
                }
            }
        }
        int maxScroll = Math.max(0, filteredModOptions.size() - overlayVisibleRows());
        modScroll = Mth.clamp(modScroll, 0, maxScroll);
    }

    private int firstSelectedIndexByEntity(String entityId) {
        for (int i = 0; i < selectedEntries.size(); i++) {
            if (selectedEntries.get(i).entityId().equals(entityId)) return i;
        }
        return -1;
    }

    private void onClickLeftEntity(String id) {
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
        overlayMode = OverlayMode.PRESET;
        presetScroll = 0;
        updateWidgetVisibility();
        if (presetSearchBox != null) {
            presetSearchBox.setValue("");
            this.setFocused(presetSearchBox);
        }
        rebuildPresetFilter("");
        playClick();
    }

    private void openModOverlay() {
        rebuildModOptions();
        overlayMode = OverlayMode.MOD;
        modScroll = 0;
        updateWidgetVisibility();
        if (modSearchBox != null) {
            modSearchBox.setValue("");
            this.setFocused(modSearchBox);
        }
        rebuildModFilter("");
        playClick();
    }

    private void closeOverlay() {
        overlayMode = OverlayMode.NONE;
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
        closeOverlay();
    }

    private void applySelectedMod(ModOption option) {
        selectedModNamespace = option.namespace;
        leftScroll = 0;
        rebuildFilter(searchBox != null ? searchBox.getValue() : "");
        closeOverlay();
    }

    private void cycleModFilter(int delta) {
        if (allModOptions.isEmpty()) return;
        int curIdx = 0;
        for (int i = 0; i < allModOptions.size(); i++) {
            if (allModOptions.get(i).namespace.equals(selectedModNamespace)) {
                curIdx = i;
                break;
            }
        }
        int nextIdx = Math.floorMod(curIdx + delta, allModOptions.size());
        selectedModNamespace = allModOptions.get(nextIdx).namespace;
        leftScroll = 0;
        rebuildFilter(searchBox != null ? searchBox.getValue() : "");
        playClick();
    }

    private String currentModChipLabel() {
        if (selectedModNamespace.isEmpty()) {
            return "模组: 全部 ▾";
        }
        return "模组: " + resolveModDisplayName(selectedModNamespace) + " ▾";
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
        int panelH = panelHeight();

        graphics.fill(0, 0, this.width, this.height, 0x66120B03);
        graphics.fill(left - 2, top - 2, left + PANEL_W + 2, top + panelH + 2, 0xFFFFCA58);
        graphics.fill(left, top, left + PANEL_W, top + panelH, 0xF0181006);

        if (overlayMode == OverlayMode.PRESET) {
            renderPresetOverlay(graphics, mouseX, mouseY);
            super.render(graphics, mouseX, mouseY, partialTick);
            return;
        }
        if (overlayMode == OverlayMode.MOD) {
            renderModOverlay(graphics, mouseX, mouseY);
            super.render(graphics, mouseX, mouseY, partialTick);
            return;
        }

        graphics.drawCenteredString(this.font, this.title, left + PANEL_W / 2, top + 8, 0xFFFFE8A6);

        int lx = leftColX();
        int ly = listTop();
        int lh = listHeight();
        int rows = visibleRows();
        String leftCount = filtered.size() + " / " + allEntries.size();
        graphics.drawString(this.font, leftCount, left + PANEL_W - 12 - this.font.width(leftCount), top + 10, 0xFFB89E70, false);

        // 分类筛选栏：全部 / 生物 / 非生物 + 模组筛选按钮
        int fyFilter = filterRowTop();
        int fxFilter = lx;
        for (EntityKindFilter kf : EntityKindFilter.values()) {
            Component lbl = Component.translatable(kf.translationKey);
            int chipW = Math.max(32, this.font.width(lbl) + 10);
            drawSmallGoldChip(graphics, fxFilter, fyFilter, chipW, 15, lbl, kindFilter == kf, mouseX, mouseY);
            fxFilter += chipW + 4;
        }
        int modChipW = Math.max(60, lx + LEFT_W - fxFilter);
        String modLabel = trimToWidth(currentModChipLabel(), modChipW - 8);
        drawSmallGoldChip(graphics, fxFilter, fyFilter, modChipW, 15,
                Component.literal(modLabel), !selectedModNamespace.isEmpty(), mouseX, mouseY);

        // 左侧：全部实体列表
        graphics.fill(lx - 1, ly - 1, lx + LEFT_W + 1, ly + lh + 1, 0xFF7A5B2C);
        graphics.fill(lx, ly, lx + LEFT_W, ly + lh, 0xDD110B04);

        HoverTarget hoverTarget = null;
        SummonEntry editing = currentEditing();
        int leftContentW = LEFT_W - 8;
        for (int i = 0; i < rows; i++) {
            int idx = leftScroll + i;
            if (idx >= filtered.size()) break;
            Entry entry = filtered.get(idx);
            int ry = ly + i * ROW_H;
            boolean isSelected = firstSelectedIndexByEntity(entry.id) >= 0;
            boolean isEditing = editing != null && editing.entityId().equals(entry.id);
            boolean isHover = mouseX >= lx && mouseX < lx + leftContentW && mouseY >= ry && mouseY < ry + ROW_H;
            if (isHover) {
                hoverTarget = new HoverTarget(entry, null, lx + LEFT_W + 6, ry, false);
            }

            int rowBg = isEditing ? 0xE86C420E : (isSelected ? 0xD8482B0A : (isHover ? 0xD036220B : (i % 2 == 0 ? 0x80181007 : 0x80120C05)));
            graphics.fill(lx + 1, ry + 1, lx + leftContentW, ry + ROW_H - 1, rowBg);
            if (isSelected) {
                graphics.fill(lx + 1, ry + 1, lx + 3, ry + ROW_H - 1, isEditing ? 0xFFFFF0A0 : 0xFFFFD068);
                graphics.drawString(this.font, "✓", lx + leftContentW - 12, ry + 6, 0xFFFFEA8A, false);
            }
            // 右侧小分类徽标（生 / 非）
            String kindTag = entry.living ? "生" : "非";
            int kindX = lx + leftContentW - (isSelected ? 24 : 14);
            graphics.drawString(this.font, kindTag, kindX, ry + 2,
                    entry.living ? 0xFF8CFFAC : 0xFF8CD6FF, false);

            int textMaxW = Math.max(40, kindX - (lx + 9));
            graphics.drawString(this.font, trimToWidth(entry.displayName, textMaxW), lx + 7, ry + 2,
                    isSelected ? 0xFFFFF8DF : 0xFFE8D8B4, false);
            String subText = entry.modName + " · " + entry.id;
            graphics.drawString(this.font, trimToWidth(subText, leftContentW - 22), lx + 7, ry + 11,
                    isSelected ? 0xFFFFD66B : 0xFF9C845E, false);
        }

        // 右侧：已选实体与 NBT 栏位
        int rx = rightColX();
        Component rightTitle = Component.translatable("gui.ae2_lunyi.scepter.selected_panel_title", selectedEntries.size());
        graphics.drawString(this.font, rightTitle, rx, fyFilter + 3, 0xFFFFE28A, false);

        Minecraft mc = Minecraft.getInstance();
        boolean hasOffhandImport = mc.player != null && EntityNbtCatalog.extractFromOtherHand(mc.player, hand) != null;
        if (hasOffhandImport) {
            drawSmallButton(graphics, rx + RIGHT_W - 92, fyFilter, 52, 15,
                    Component.translatable("gui.ae2_lunyi.scepter.nbt.import_offhand"), mouseX, mouseY);
        }
        drawSmallButton(graphics, rx + RIGHT_W - 36, fyFilter, 36, 15,
                Component.translatable("gui.ae2_lunyi.scepter.clear"), mouseX, mouseY);

        graphics.fill(rx - 1, ly - 1, rx + RIGHT_W + 1, ly + lh + 1, 0xFF9C7638);
        graphics.fill(rx, ly, rx + RIGHT_W, ly + lh, 0xDD150E05);

        int rightContentW = RIGHT_W - 8;
        if (selectedEntries.isEmpty()) {
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.ae2_lunyi.scepter.selected_empty_hint"),
                    rx + RIGHT_W / 2, ly + lh / 2 - 4, 0xFF8C7856);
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
                graphics.drawString(this.font, trimToWidth(name, rightContentW - 18 - countW), rx + 6, ry + 2, 0xFFFFF8DF, false);
                if (!countBadge.isEmpty()) {
                    graphics.drawString(this.font, countBadge, rx + rightContentW - 14 - countW, ry + 2, 0xFFFFE47A, false);
                }
                graphics.drawString(this.font, trimToWidth(subLine, rightContentW - 18), rx + 6, ry + 11, subColor, false);
                graphics.drawString(this.font, "×", rx + rightContentW - 10, ry + 6,
                        hoverClose ? 0xFFFF6E6E : 0xFFCFA866, false);
            }
        }

        // 底部 NBT 配置区
        int secY = nbtSectionTop();
        if (editing == null) {
            graphics.drawString(this.font, Component.translatable("gui.ae2_lunyi.scepter.nbt_none_selected"),
                    lx, secY + 3, 0xFF9C845E, false);
        } else {
            String curName = EntityNbtCatalog.resolveEntryDisplayName(editing);
            boolean valid = SummonEntry.isValidNbtOrEmpty(editing.nbtSnbt());
            Component statusComp = !editing.hasNbt()
                    ? Component.translatable("gui.ae2_lunyi.scepter.nbt_status_default")
                    : (valid ? Component.translatable("gui.ae2_lunyi.scepter.nbt_status_valid")
                             : Component.translatable("gui.ae2_lunyi.scepter.nbt_status_invalid"));
            int statusColor = !editing.hasNbt() ? 0xFFA89470 : (valid ? 0xFF7BFF9A : 0xFFFF6B6B);
            String titleStr = "NBT · " + trimToWidth(curName, 140) + "  ";
            graphics.drawString(this.font, titleStr, lx, secY + 3, 0xFFFFE28A, false);
            graphics.drawString(this.font, statusComp, lx + this.font.width(titleStr), secY + 3, statusColor, false);

            int rightEdge = left + PANEL_W - 11;
            drawSmallButton(graphics, rightEdge - 46, secY, 46, 14,
                    Component.translatable("gui.ae2_lunyi.scepter.nbt_clear"), mouseX, mouseY);
            drawSmallGoldChip(graphics, rightEdge - 134, secY, 84, 14,
                    Component.translatable("gui.ae2_lunyi.scepter.nbt_choose_preset"),
                    true, mouseX, mouseY);
        }

        // 通用 NBT 快捷布尔标签（无AI / 无敌 / 静音 / 发光 / 永不消失 / 无重力）
        int fx = lx;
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
        graphics.drawString(this.font, countLabel, lx, cy + 4, 0xFFFFE28A, false);
        int minusX = countBoxX() - 16;
        drawSmallButton(graphics, minusX, cy, 14, 16, Component.literal("-"), mouseX, mouseY);
        int plusX = countBoxX() + 40;
        drawSmallButton(graphics, plusX, cy, 14, 16, Component.literal("+"), mouseX, mouseY);

        int activeCount = activeSummonCount();
        int px = plusX + 20;
        for (int preset : COUNT_PRESETS) {
            String txt = Integer.toString(preset);
            int chipW = Math.max(24, this.font.width(txt) + 10);
            if (px + chipW > left + PANEL_W - 11) break;
            drawSmallGoldChip(graphics, px, cy, chipW, 16, Component.literal(txt), activeCount == preset, mouseX, mouseY);
            px += chipW + 4;
        }

        // 底部提示与确认/返回按钮
        int btnY = top + panelH - 26;
        graphics.drawString(this.font, Component.translatable("gui.ae2_lunyi.scepter.multi_entity_nbt_hint"),
                lx, btnY + 6, 0xFFC0A678, false);
        drawGoldButton(graphics, left + PANEL_W - 178, btnY, 80, 20,
                Component.translatable("gui.ae2_lunyi.scepter.back"), mouseX, mouseY, false);
        drawGoldButton(graphics, left + PANEL_W - 92, btnY, 80, 20,
                Component.translatable("gui.ae2_lunyi.scepter.confirm"), mouseX, mouseY, true);

        super.render(graphics, mouseX, mouseY, partialTick);

        // 悬浮实体信息 + 3D 样貌预览卡（最后渲染在最顶层）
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
            cardX = leftColX() - cardW - 6;
        }
        if (cardX < 4) {
            cardX = Math.max(4, Math.min(this.width - cardW - 4, target.anchorX));
        }
        int cardY = Mth.clamp(target.anchorY - 12, 4, Math.max(4, this.height - cardH - 4));

        graphics.pose().pushPose();
        graphics.pose().translate(0.0F, 0.0F, 320.0F);

        // 金色边框 + 深褐半透明背景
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
        int panelH = panelHeight();
        int lx = leftColX();
        int listW = PANEL_W - 22;

        SummonEntry editing = currentEditing();
        String entityName = editing != null
                ? ScepterCreationRadialScreen.resolveEntityDisplayName(editing.entityId()) : "";
        Component overlayTitle = Component.translatable("gui.ae2_lunyi.scepter.nbt_preset_title", entityName);
        graphics.drawCenteredString(this.font, overlayTitle, left + PANEL_W / 2, top + 8, 0xFFFFE8A6);

        String count = filteredPresets.size() + " / " + activePresets.size();
        graphics.drawString(this.font, count, left + PANEL_W - 12 - this.font.width(count), top + 10, 0xFFB89E70, false);

        drawSmallButton(graphics, left + PANEL_W - 77, top + 27, 66, 16,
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
        drawGoldButton(graphics, left + PANEL_W - 92, btnY, 80, 20,
                Component.translatable("gui.ae2_lunyi.scepter.nbt_preset_back"), mouseX, mouseY, false);
    }

    private void renderModOverlay(GuiGraphics graphics, int mouseX, int mouseY) {
        int left = panelLeft();
        int top = panelTop();
        int panelH = panelHeight();
        int lx = leftColX();
        int listW = PANEL_W - 22;

        graphics.drawCenteredString(this.font,
                Component.translatable("gui.ae2_lunyi.scepter.entity_mod.title"),
                left + PANEL_W / 2, top + 8, 0xFFFFE8A6);

        String count = filteredModOptions.size() + " / " + allModOptions.size();
        graphics.drawString(this.font, count, left + PANEL_W - 12 - this.font.width(count), top + 10, 0xFFB89E70, false);

        drawSmallButton(graphics, left + PANEL_W - 77, top + 27, 66, 16,
                Component.translatable("gui.ae2_lunyi.scepter.nbt_preset_back"), mouseX, mouseY);

        int ly = overlayListTop();
        int lh = overlayListHeight();
        int rows = overlayVisibleRows();
        graphics.fill(lx - 1, ly - 1, lx + listW + 1, ly + lh + 1, 0xFF9C7638);
        graphics.fill(lx, ly, lx + listW, ly + lh, 0xDD110B04);

        int contentW = listW - 8;
        for (int i = 0; i < rows; i++) {
            int idx = modScroll + i;
            if (idx >= filteredModOptions.size()) break;
            ModOption opt = filteredModOptions.get(idx);
            int ry = ly + i * ROW_H;
            boolean isCurrent = opt.namespace.equals(selectedModNamespace);
            boolean isHover = mouseX >= lx && mouseX < lx + contentW && mouseY >= ry && mouseY < ry + ROW_H;

            int rowBg = isCurrent ? 0xE86C420E : (isHover ? 0xD8482B0A : (i % 2 == 0 ? 0x80181007 : 0x80120C05));
            graphics.fill(lx + 1, ry + 1, lx + contentW, ry + ROW_H - 1, rowBg);
            if (isCurrent) {
                graphics.fill(lx + 1, ry + 1, lx + 3, ry + ROW_H - 1, 0xFFFFEC8E);
            }

            String cntTag = opt.count + " 项";
            int cntW = this.font.width(cntTag);
            graphics.drawString(this.font, cntTag, lx + contentW - cntW - 6, ry + 6, 0xFFFFD66B, false);
            graphics.drawString(this.font, trimToWidth(opt.displayName, contentW - cntW - 18),
                    lx + 7, ry + 2, 0xFFFFF8DF, false);
            String nsLabel = opt.namespace.isEmpty() ? "*" : opt.namespace;
            graphics.drawString(this.font, trimToWidth(nsLabel, contentW - cntW - 18),
                    lx + 7, ry + 11, 0xFF9C845E, false);
        }

        int btnY = top + panelH - 27;
        graphics.drawString(this.font, Component.translatable("gui.ae2_lunyi.scepter.entity_mod.hint"),
                lx, btnY + 6, 0xFFC0A678, false);
        drawGoldButton(graphics, left + PANEL_W - 92, btnY, 80, 20,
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

    private int modChipLeftX() {
        int fx = leftColX();
        for (EntityKindFilter kf : EntityKindFilter.values()) {
            Component lbl = Component.translatable(kf.translationKey);
            fx += Math.max(32, this.font.width(lbl) + 10) + 4;
        }
        return fx;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        // 右键模组筛选按钮快速重置为「全部模组」
        if (overlayMode == OverlayMode.NONE && button == 1) {
            int fyFilter = filterRowTop();
            int modX = modChipLeftX();
            if (mouseX >= modX && mouseX < leftColX() + LEFT_W && mouseY >= fyFilter && mouseY < fyFilter + 15) {
                if (!selectedModNamespace.isEmpty()) {
                    selectedModNamespace = "";
                    leftScroll = 0;
                    rebuildFilter(searchBox != null ? searchBox.getValue() : "");
                    playClick();
                }
                return true;
            }
        }

        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (button != 0) return false;

        int left = panelLeft();
        int top = panelTop();
        int panelH = panelHeight();
        int lx = leftColX();

        if (overlayMode == OverlayMode.PRESET) {
            if (mouseX >= left + PANEL_W - 77 && mouseX < left + PANEL_W - 11 && mouseY >= top + 27 && mouseY < top + 43) {
                closeOverlay();
                return true;
            }
            int btnY = top + panelH - 27;
            if (mouseX >= left + PANEL_W - 92 && mouseX < left + PANEL_W - 12 && mouseY >= btnY && mouseY < btnY + 20) {
                closeOverlay();
                return true;
            }
            int ly = overlayListTop();
            int lh = overlayListHeight();
            int contentW = PANEL_W - 30;
            if (mouseX >= lx && mouseX < lx + contentW && mouseY >= ly && mouseY < ly + lh) {
                int idx = presetScroll + (int) ((mouseY - ly) / ROW_H);
                if (idx >= 0 && idx < filteredPresets.size()) {
                    applySelectedPreset(filteredPresets.get(idx));
                    return true;
                }
            }
            return false;
        }

        if (overlayMode == OverlayMode.MOD) {
            if (mouseX >= left + PANEL_W - 77 && mouseX < left + PANEL_W - 11 && mouseY >= top + 27 && mouseY < top + 43) {
                closeOverlay();
                return true;
            }
            int btnY = top + panelH - 27;
            if (mouseX >= left + PANEL_W - 92 && mouseX < left + PANEL_W - 12 && mouseY >= btnY && mouseY < btnY + 20) {
                closeOverlay();
                return true;
            }
            int ly = overlayListTop();
            int lh = overlayListHeight();
            int contentW = PANEL_W - 30;
            if (mouseX >= lx && mouseX < lx + contentW && mouseY >= ly && mouseY < ly + lh) {
                int idx = modScroll + (int) ((mouseY - ly) / ROW_H);
                if (idx >= 0 && idx < filteredModOptions.size()) {
                    applySelectedMod(filteredModOptions.get(idx));
                    return true;
                }
            }
            return false;
        }

        // 分类筛选栏：全部 / 生物 / 非生物 + 模组筛选按钮
        int fyFilter = filterRowTop();
        if (mouseY >= fyFilter && mouseY < fyFilter + 15) {
            int fxFilter = lx;
            for (EntityKindFilter kf : EntityKindFilter.values()) {
                Component lbl = Component.translatable(kf.translationKey);
                int chipW = Math.max(32, this.font.width(lbl) + 10);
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
            if (mouseX >= fxFilter && mouseX < lx + LEFT_W) {
                openModOverlay();
                return true;
            }
        }

        int btnY = top + panelH - 26;
        if (mouseX >= left + PANEL_W - 92 && mouseX < left + PANEL_W - 12 && mouseY >= btnY && mouseY < btnY + 20) {
            confirmAndClose();
            return true;
        }
        if (mouseX >= left + PANEL_W - 178 && mouseX < left + PANEL_W - 98 && mouseY >= btnY && mouseY < btnY + 20) {
            backToWheel();
            return true;
        }

        // 右侧「导入副手」与「清空」按钮
        int rx = rightColX();
        Minecraft mc = Minecraft.getInstance();
        boolean hasOffhandImport = mc.player != null && EntityNbtCatalog.extractFromOtherHand(mc.player, hand) != null;
        if (hasOffhandImport && mouseX >= rx + RIGHT_W - 92 && mouseX < rx + RIGHT_W - 40
                && mouseY >= fyFilter && mouseY < fyFilter + 15) {
            importFromOtherHand();
            return true;
        }
        if (mouseX >= rx + RIGHT_W - 36 && mouseX < rx + RIGHT_W && mouseY >= fyFilter && mouseY < fyFilter + 15) {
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
        int rightEdge = left + PANEL_W - 11;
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
        int fx = lx;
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
                if (px + chipW > left + PANEL_W - 11) break;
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
        // 左侧列表：点击添加或聚焦（再次点击当前聚焦项则取消）
        if (mouseX >= lx && mouseX < lx + LEFT_W - 8 && mouseY >= ly && mouseY < ly + lh) {
            int idx = leftScroll + (int) ((mouseY - ly) / ROW_H);
            if (idx >= 0 && idx < filtered.size()) {
                onClickLeftEntity(filtered.get(idx).id);
                return true;
            }
        }
        // 右侧已选列表：点击 × 移除，点击条目主体聚焦编辑 NBT 与数量
        int rightContentW = RIGHT_W - 8;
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
        if (overlayMode == OverlayMode.PRESET) {
            int maxP = Math.max(0, filteredPresets.size() - overlayVisibleRows());
            presetScroll = Mth.clamp(presetScroll + delta, 0, maxP);
            return true;
        }
        if (overlayMode == OverlayMode.MOD) {
            int maxM = Math.max(0, filteredModOptions.size() - overlayVisibleRows());
            modScroll = Mth.clamp(modScroll + delta, 0, maxM);
            return true;
        }
        // 悬停在模组筛选按钮上滚动滚轮可直接快速切换模组
        int fyFilter = filterRowTop();
        int modX = modChipLeftX();
        if (mouseX >= modX && mouseX < leftColX() + LEFT_W && mouseY >= fyFilter && mouseY < fyFilter + 15) {
            cycleModFilter(scrollY > 0 ? -1 : 1);
            return true;
        }
        // 悬停在召唤数量行滚轮微调数量
        int cy = countRowTop();
        if (mouseY >= cy && mouseY < cy + 16 && mouseX >= leftColX() && mouseX < panelLeft() + PANEL_W - 11) {
            int step = hasShiftDown() ? 10 : 1;
            setActiveSummonCount(activeSummonCount() + (scrollY > 0 ? step : -step), true);
            return true;
        }
        if (mouseX >= rightColX()) {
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
        if (overlayMode == OverlayMode.PRESET) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                closeOverlay();
                return true;
            }
            if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) && !filteredPresets.isEmpty()) {
                applySelectedPreset(filteredPresets.get(0));
                return true;
            }
            return super.keyPressed(keyCode, scanCode, modifiers);
        }
        if (overlayMode == OverlayMode.MOD) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                closeOverlay();
                return true;
            }
            if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) && !filteredModOptions.isEmpty()) {
                applySelectedMod(filteredModOptions.get(0));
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
