package com.dianzhong.lunyi.block;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * 星渊仪敌对神经网络（Hostile Neural Networks）模拟模块 + 四阶顺序研究系统的数据模型与持久化容器。
 * <p>
 * 归属于 {@link AstralProjectorBlock.Projector}，同一座星渊仪的 8 个全息矩阵核心共享同一份模型库与研究进度。
 * <ul>
 *   <li>每种数据模型独立容纳上限为 {@value #MAX_MODELS_PER_TYPE} 个，无需输入预测矩阵；</li>
 *   <li>放入的数据模型（含故障等级）每周期自动 +1 数据升级至自我意识，并按当前准确率将预测产物直接转化为战利品制造器的全部掉落物；</li>
 *   <li>每种数据模型带独立预测产物开关：关闭时仅产出战利品，开启时同时产出对应生物预测产物与通用维度预测产物；</li>
 *   <li>四阶研究按顺序从上至下解锁：模拟室（100）→ 战利品制造器（100）→ 数据中心（100）→ 预测矩阵（1000）；</li>
 *   <li>产出间隔：默认 100t → 75t → 50t → 25t → 1t；</li>
 *   <li>产量倍率：默认 1× → 25× → 50× → 75× → 100×（支持迷核 ×10,000 超频）。</li>
 * </ul>
 */
public final class AstralNeuralData {
    public static final int BASE_INTERVAL_TICKS = 100;
    public static final int MAX_MODELS_PER_TYPE = 10;

    public static final int TIER_SIM_CHAMBER = 0;       // 模拟室 x100 -> 25x, 75t
    public static final int TIER_LOOT_FABRICATOR = 1;   // 战利品制造器 x100 -> 50x, 50t
    public static final int TIER_DATA_CENTER = 2;       // 数据中心 x100 -> 75x, 25t
    public static final int TIER_PREDICTION_MATRIX = 3; // 预测矩阵 x1000 -> 100x, 1t
    public static final int TIER_COUNT = 4;

    public static final String[] RESEARCH_ITEM_IDS = {
            "hostilenetworks:sim_chamber",
            "hostilenetworks:loot_fabricator",
            "hostilenetworks:data_center",
            "hostilenetworks:prediction_matrix"
    };

    private static final int[] TIER_COSTS = {100, 100, 100, 1000};
    private static final int[] TIER_INTERVALS = {75, 50, 25, 1};
    private static final int[] TIER_MULTIPLIERS = {25, 50, 75, 100};

    /** 同种数据模型的聚合条目（最多 10 个，逐个保存各自当前数据值以便自动升级与完整取出）。 */
    public static final class ModelEntry {
        public final String modelId;
        public String displayName;
        public final List<Integer> dataValues = new ArrayList<>();
        public boolean outputPrediction;

        public ModelEntry(String modelId, String displayName, int initialData, boolean outputPrediction) {
            this.modelId = modelId;
            this.displayName = displayName == null || displayName.isEmpty() ? modelId : displayName;
            this.dataValues.add(Math.max(0, initialData));
            this.outputPrediction = outputPrediction;
        }

        public ModelEntry(String modelId, String displayName, List<Integer> savedData, boolean outputPrediction) {
            this.modelId = modelId;
            this.displayName = displayName == null || displayName.isEmpty() ? modelId : displayName;
            if (savedData != null) {
                for (int d : savedData) {
                    if (this.dataValues.size() >= MAX_MODELS_PER_TYPE) {
                        break;
                    }
                    this.dataValues.add(Math.max(0, d));
                }
            }
            if (this.dataValues.isEmpty()) {
                this.dataValues.add(0);
            }
            sortDescending();
            this.outputPrediction = outputPrediction;
        }

        public int count() {
            return this.dataValues.size();
        }

        public int maxData() {
            return this.dataValues.isEmpty() ? 0 : this.dataValues.getFirst();
        }

        public int minData() {
            return this.dataValues.isEmpty() ? 0 : this.dataValues.getLast();
        }

        public void sortDescending() {
            this.dataValues.sort(Comparator.reverseOrder());
        }
    }

    private final Map<String, ModelEntry> models = new LinkedHashMap<>();
    private final int[] researchProgress = new int[TIER_COUNT];
    private int tickCounter;
    private int revision;

    public static String researchItemId(int tier) {
        if (tier < 0 || tier >= TIER_COUNT) {
            return "";
        }
        return RESEARCH_ITEM_IDS[tier];
    }

    public static int researchMax(int tier) {
        if (tier < 0 || tier >= TIER_COUNT) {
            return 0;
        }
        return TIER_COSTS[tier];
    }

    public static int tierIntervalTicks(int tier) {
        if (tier < 0 || tier >= TIER_COUNT) {
            return BASE_INTERVAL_TICKS;
        }
        return TIER_INTERVALS[tier];
    }

    public static int tierYieldMultiplier(int tier) {
        if (tier < 0 || tier >= TIER_COUNT) {
            return 1;
        }
        return TIER_MULTIPLIERS[tier];
    }

    public int researchProgress(int tier) {
        if (tier < 0 || tier >= TIER_COUNT) {
            return 0;
        }
        return this.researchProgress[tier];
    }

    public int[] researchProgressSnapshot() {
        return this.researchProgress.clone();
    }

    public boolean isTierUnlocked(int tier) {
        return tier >= 0 && tier < TIER_COUNT && this.researchProgress[tier] >= TIER_COSTS[tier];
    }

    /** 必须从上至下顺序解锁：第 0 档无前置，第 N 档要求第 N-1 档已完成。 */
    public boolean isPrerequisiteMet(int tier) {
        if (tier < 0 || tier >= TIER_COUNT) {
            return false;
        }
        return tier == 0 || isTierUnlocked(tier - 1);
    }

    public int researchRemaining(int tier) {
        if (!isPrerequisiteMet(tier)) {
            return 0;
        }
        return Math.max(0, TIER_COSTS[tier] - researchProgress(tier));
    }

    /** 向指定档位投入材料（前置未满足时返回 0），返回实际消耗数量。 */
    public int addResearchProgress(int tier, int amount) {
        if (tier < 0 || tier >= TIER_COUNT || amount <= 0 || !isPrerequisiteMet(tier)) {
            return 0;
        }
        int remaining = Math.max(0, TIER_COSTS[tier] - this.researchProgress[tier]);
        if (remaining <= 0) {
            return 0;
        }
        int used = Math.min(remaining, amount);
        this.researchProgress[tier] += used;
        markChanged();
        return used;
    }

    /** 当前连续解锁的最高档位索引（-1 表示尚未解锁任何档位）。 */
    public int highestUnlockedTier() {
        int highest = -1;
        for (int i = 0; i < TIER_COUNT; i++) {
            if (this.researchProgress[i] >= TIER_COSTS[i]) {
                highest = i;
            } else {
                break;
            }
        }
        return highest;
    }

    /** 当前实际产出间隔（tick）：默认 100t → 75t → 50t → 25t → 1t。 */
    public int intervalTicks() {
        int tier = highestUnlockedTier();
        return tier < 0 ? BASE_INTERVAL_TICKS : TIER_INTERVALS[tier];
    }

    /** 当前产量倍率（不含迷核）：默认 1× → 25× → 50× → 75× → 100×。 */
    public int yieldMultiplier() {
        int tier = highestUnlockedTier();
        return tier < 0 ? 1 : TIER_MULTIPLIERS[tier];
    }

    /** 存入 1 个数据模型（每种最多 {@value #MAX_MODELS_PER_TYPE} 个），成功返回 {@code true}。 */
    public boolean addModel(String modelId, String displayName, int modelData) {
        return addModel(modelId, displayName, modelData, false);
    }

    public boolean addModel(String modelId, String displayName, int modelData, boolean defaultOutputPrediction) {
        if (modelId == null || modelId.isEmpty()) {
            return false;
        }
        int safeData = Math.max(0, modelData);
        ModelEntry existing = this.models.get(modelId);
        if (existing != null) {
            if (existing.dataValues.size() >= MAX_MODELS_PER_TYPE) {
                return false;
            }
            existing.dataValues.add(safeData);
            existing.sortDescending();
            if (displayName != null && !displayName.isEmpty()) {
                existing.displayName = displayName;
            }
            markChanged();
            return true;
        }
        this.models.put(modelId, new ModelEntry(modelId, displayName, safeData, defaultOutputPrediction));
        markChanged();
        return true;
    }

    public boolean toggleOutputPrediction(String modelId) {
        ModelEntry entry = this.models.get(modelId);
        if (entry == null) {
            return false;
        }
        entry.outputPrediction = !entry.outputPrediction;
        markChanged();
        return true;
    }

    @Nullable
    public ModelEntry getModel(String modelId) {
        return this.models.get(modelId);
    }

    /** 移出指定数量数据模型（<=0 或 >=现有数量时移除整条），优先返回高数据模型，返回被移出模型的 data 列表。 */
    public List<Integer> removeModels(String modelId, int amount) {
        ModelEntry entry = this.models.get(modelId);
        if (entry == null || entry.dataValues.isEmpty()) {
            return List.of();
        }
        int take = (amount <= 0 || amount >= entry.dataValues.size())
                ? entry.dataValues.size()
                : amount;
        List<Integer> removed = new ArrayList<>(take);
        for (int i = 0; i < take; i++) {
            removed.add(entry.dataValues.removeFirst());
        }
        if (entry.dataValues.isEmpty()) {
            this.models.remove(modelId);
        }
        markChanged();
        return removed;
    }

    public List<ModelEntry> models() {
        return List.copyOf(this.models.values());
    }

    public void clearModels() {
        if (!this.models.isEmpty()) {
            this.models.clear();
            markChanged();
        }
    }

    public boolean hasModels() {
        return !this.models.isEmpty();
    }

    public int totalModelCount() {
        int total = 0;
        for (ModelEntry entry : this.models.values()) {
            total += entry.count();
        }
        return total;
    }

    public int revision() {
        return this.revision;
    }

    public void markChanged() {
        this.revision++;
    }

    /** 每服务端 tick 推进计时器，到达当前产出间隔返回 {@code true}。 */
    public boolean advanceTick() {
        if (this.models.isEmpty()) {
            return false;
        }
        int interval = intervalTicks();
        this.tickCounter++;
        if (this.tickCounter >= interval) {
            this.tickCounter = 0;
            return true;
        }
        return false;
    }

    public void save(CompoundTag parent) {
        CompoundTag root = new CompoundTag();
        root.putIntArray("research", this.researchProgress);
        root.putInt("tickCounter", this.tickCounter);

        ListTag list = new ListTag();
        for (ModelEntry entry : this.models.values()) {
            CompoundTag mt = new CompoundTag();
            mt.putString("modelId", entry.modelId);
            mt.putString("name", entry.displayName);
            int[] arr = new int[entry.dataValues.size()];
            for (int i = 0; i < entry.dataValues.size(); i++) {
                arr[i] = entry.dataValues.get(i);
            }
            mt.putIntArray("dataValues", arr);
            mt.putBoolean("output_prediction", entry.outputPrediction);
            list.add(mt);
        }
        root.put("models", list);
        parent.put("astralNeural", root);
    }

    public void load(CompoundTag parent) {
        this.models.clear();
        java.util.Arrays.fill(this.researchProgress, 0);
        this.tickCounter = 0;

        if (!parent.contains("astralNeural", Tag.TAG_COMPOUND)) {
            return;
        }
        CompoundTag root = parent.getCompound("astralNeural");
        int[] savedResearch = root.getIntArray("research");
        for (int i = 0; i < Math.min(TIER_COUNT, savedResearch.length); i++) {
            this.researchProgress[i] = Math.max(0, Math.min(TIER_COSTS[i], savedResearch[i]));
        }
        this.tickCounter = Math.max(0, root.getInt("tickCounter"));

        ListTag list = root.getList("models", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag mt = list.getCompound(i);
            String modelId = mt.getString("modelId");
            if (modelId.isEmpty()) {
                continue;
            }
            String name = mt.getString("name");
            int[] arr = mt.getIntArray("dataValues");
            List<Integer> values = new ArrayList<>(Math.max(1, Math.min(MAX_MODELS_PER_TYPE, arr.length)));
            for (int j = 0; j < Math.min(MAX_MODELS_PER_TYPE, arr.length); j++) {
                values.add(Math.max(0, arr[j]));
            }
            if (values.isEmpty()) {
                values.add(0);
            }
            boolean outputPred = mt.contains("output_prediction") && mt.getBoolean("output_prediction");
            this.models.put(modelId, new ModelEntry(modelId, name, values, outputPred));
        }
        this.revision++;
    }
}
