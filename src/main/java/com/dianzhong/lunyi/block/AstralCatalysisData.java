package com.dianzhong.lunyi.block;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * 星渊仪水晶催化模块 + 水晶研究系统的数据模型与持久化容器。
 * <p>
 * 归属于 {@link AstralProjectorBlock.Projector}，同一座星渊仪的 8 个全息矩阵核心共享同一份催化仓与研究进度。
 * <ul>
 *   <li>支持放入各类由母岩水晶簇掉落水晶合成的水晶块（免水、免闪电），1 个同种水晶块每次产出 1 个对应水晶；</li>
 *   <li>每种水晶块独立堆叠上限为 {@value #MAX_STACK_PER_TYPE} 个；</li>
 *   <li>默认每 {@value #BASE_INTERVAL_TICKS} tick 产出一次；</li>
 *   <li>水晶研究阶段 1：投入 AE2 催生器（{@code ae2:growth_accelerator}），每 100 个 +1× 产出且 -10 tick 间隔，
 *       满 700 个时达到 8× 产出与 30 tick 间隔；</li>
 *   <li>水晶研究阶段 2（安装闪电科技 {@code ae2lt} 时开放，前置为催生器 700/700）：投入闪电坍缩矩阵
 *       （{@code ae2lt:lightning_collapse_matrix}），每 8 个 +1× 产出（最高 16×），放满 64 个后速度直接提升至 1 tick；</li>
 *   <li>支持装入迷核，获得额外 ×10,000 超频倍率。</li>
 * </ul>
 */
public final class AstralCatalysisData {
    public static final int BASE_INTERVAL_TICKS = 100;
    public static final int MIN_INTERVAL_TICKS = 1;
    public static final int MAX_STACK_PER_TYPE = 1000;

    public static final int RESEARCH_ACCELERATOR = 0;
    public static final int RESEARCH_COLLAPSE_MATRIX = 1;
    public static final int RESEARCH_COUNT = 2;

    public static final int ACCELERATOR_STEP = 100;
    public static final int ACCELERATOR_TIERS = 7; // 1x -> 8x, 100t -> 30t
    public static final int MAX_ACCELERATOR = ACCELERATOR_STEP * ACCELERATOR_TIERS; // 700

    public static final int MATRIX_STEP = 8;
    public static final int MATRIX_TIERS = 8; // 8x -> 16x
    public static final int MAX_COLLAPSE_MATRIX = MATRIX_STEP * MATRIX_TIERS; // 64

    public static final String ITEM_ACCELERATOR = "ae2:growth_accelerator";
    public static final String ITEM_COLLAPSE_MATRIX = "ae2lt:lightning_collapse_matrix";
    public static final String ITEM_CONDENSER = "ae2:condenser";
    public static final String ITEM_SINGULARITY = "ae2:singularity";
    public static final String ITEM_MATTER_BALL = "ae2:matter_ball";

    /** 催化仓内同种水晶块/物质聚合器的聚合条目（单种上限 1000 个）。 */
    public static final class CrystalEntry {
        public final String blockItemId;
        public String crystalItemId;
        public String displayName;
        public int count;
        /** 仅对物质聚合器（{@value #ITEM_CONDENSER}）生效：false = 奇点（默认），true = 物质球。 */
        public boolean outputMatterBall;

        public CrystalEntry(String blockItemId, String crystalItemId, String displayName, int count) {
            this(blockItemId, crystalItemId, displayName, count, false);
        }

        public CrystalEntry(String blockItemId, String crystalItemId, String displayName, int count,
                            boolean outputMatterBall) {
            this.blockItemId = blockItemId;
            this.outputMatterBall = ITEM_CONDENSER.equals(blockItemId) && outputMatterBall;
            this.crystalItemId = ITEM_CONDENSER.equals(blockItemId)
                    ? (this.outputMatterBall ? ITEM_MATTER_BALL : ITEM_SINGULARITY)
                    : (crystalItemId == null ? "" : crystalItemId);
            this.displayName = displayName == null || displayName.isEmpty() ? blockItemId : displayName;
            this.count = Math.max(1, Math.min(MAX_STACK_PER_TYPE, count));
        }

        public boolean isMatterCondenser() {
            return ITEM_CONDENSER.equals(this.blockItemId);
        }

        public String effectiveOutputId() {
            if (isMatterCondenser()) {
                return this.outputMatterBall ? ITEM_MATTER_BALL : ITEM_SINGULARITY;
            }
            return this.crystalItemId;
        }
    }

    private final Map<String, CrystalEntry> crystals = new LinkedHashMap<>();
    private final int[] researchProgress = new int[RESEARCH_COUNT];
    private int tickCounter;
    private int revision;

    public static String researchItemId(int researchId) {
        return switch (researchId) {
            case RESEARCH_ACCELERATOR -> ITEM_ACCELERATOR;
            case RESEARCH_COLLAPSE_MATRIX -> ITEM_COLLAPSE_MATRIX;
            default -> "";
        };
    }

    public static int researchMax(int researchId) {
        return switch (researchId) {
            case RESEARCH_ACCELERATOR -> MAX_ACCELERATOR;
            case RESEARCH_COLLAPSE_MATRIX -> MAX_COLLAPSE_MATRIX;
            default -> 0;
        };
    }

    public int researchProgress(int researchId) {
        if (researchId < 0 || researchId >= RESEARCH_COUNT) {
            return 0;
        }
        return this.researchProgress[researchId];
    }

    public int[] researchProgressSnapshot() {
        return this.researchProgress.clone();
    }

    public boolean isAcceleratorComplete() {
        return this.researchProgress[RESEARCH_ACCELERATOR] >= MAX_ACCELERATOR;
    }

    public boolean isMatrixComplete() {
        return this.researchProgress[RESEARCH_COLLAPSE_MATRIX] >= MAX_COLLAPSE_MATRIX;
    }

    /** 闪电坍缩矩阵研究需在催生器 700/700 完成后才可投入。 */
    public boolean isPrerequisiteMet(int researchId) {
        if (researchId == RESEARCH_ACCELERATOR) {
            return true;
        }
        if (researchId == RESEARCH_COLLAPSE_MATRIX) {
            return isAcceleratorComplete();
        }
        return false;
    }

    public int researchRemaining(int researchId) {
        if (!isPrerequisiteMet(researchId)) {
            return 0;
        }
        return Math.max(0, researchMax(researchId) - researchProgress(researchId));
    }

    /** 向指定水晶研究条目投入数量（前置未满足时返回 0），返回实际消耗数量。 */
    public int addResearchProgress(int researchId, int amount) {
        if (researchId < 0 || researchId >= RESEARCH_COUNT || amount <= 0 || !isPrerequisiteMet(researchId)) {
            return 0;
        }
        int remaining = Math.max(0, researchMax(researchId) - this.researchProgress[researchId]);
        if (remaining <= 0) {
            return 0;
        }
        int used = Math.min(remaining, amount);
        this.researchProgress[researchId] += used;
        markChanged();
        return used;
    }

    /** 当前实际产出间隔（tick）：默认 100t，每 100 个催生器 -10t（满 700 降至 30t）；闪电科技放满 64 个坍缩矩阵后直接降至 1t。 */
    public int intervalTicks(boolean ae2ltLoaded) {
        if (ae2ltLoaded && isAcceleratorComplete() && isMatrixComplete()) {
            return MIN_INTERVAL_TICKS;
        }
        int accelTiers = Math.min(ACCELERATOR_TIERS, this.researchProgress[RESEARCH_ACCELERATOR] / ACCELERATOR_STEP);
        return Math.max(MIN_INTERVAL_TICKS, BASE_INTERVAL_TICKS - accelTiers * 10);
    }

    /** 当前研究产量倍率（不含迷核）：默认 1×，催生器每 100 个 +1× 至 8×；有闪电科技时每 8 个坍缩矩阵 +1× 至 16×。 */
    public int yieldMultiplier(boolean ae2ltLoaded) {
        int accelTiers = Math.min(ACCELERATOR_TIERS, this.researchProgress[RESEARCH_ACCELERATOR] / ACCELERATOR_STEP);
        int mult = 1 + accelTiers;
        if (ae2ltLoaded && isAcceleratorComplete()) {
            int matrixTiers = Math.min(MATRIX_TIERS, this.researchProgress[RESEARCH_COLLAPSE_MATRIX] / MATRIX_STEP);
            mult += matrixTiers;
        }
        return mult;
    }

    /**
     * 放入指定数量的水晶块（单种上限 {@value #MAX_STACK_PER_TYPE}），返回实际接收的数量。
     */
    public int addCrystal(String blockItemId, String crystalItemId, String displayName, int amount) {
        if (blockItemId == null || blockItemId.isEmpty() || amount <= 0) {
            return 0;
        }
        CrystalEntry existing = this.crystals.get(blockItemId);
        if (existing != null) {
            int space = MAX_STACK_PER_TYPE - existing.count;
            if (space <= 0) {
                return 0;
            }
            int accepted = Math.min(space, amount);
            existing.count += accepted;
            if (existing.isMatterCondenser()) {
                existing.crystalItemId = existing.effectiveOutputId();
            } else if ((existing.crystalItemId == null || existing.crystalItemId.isEmpty())
                    && crystalItemId != null && !crystalItemId.isEmpty()) {
                existing.crystalItemId = crystalItemId;
            }
            markChanged();
            return accepted;
        }
        int accepted = Math.min(MAX_STACK_PER_TYPE, amount);
        this.crystals.put(blockItemId, new CrystalEntry(blockItemId, crystalItemId, displayName, accepted));
        markChanged();
        return accepted;
    }

    /** 切换物质聚合器产出模式（奇点 ↔ 物质球），仅对 {@value #ITEM_CONDENSER} 生效；返回是否切换成功。 */
    public boolean toggleCondenserOutput(String blockItemId) {
        if (!ITEM_CONDENSER.equals(blockItemId)) {
            return false;
        }
        CrystalEntry entry = this.crystals.get(blockItemId);
        if (entry == null) {
            return false;
        }
        entry.outputMatterBall = !entry.outputMatterBall;
        entry.crystalItemId = entry.effectiveOutputId();
        markChanged();
        return true;
    }

    @Nullable
    public CrystalEntry getCrystal(String blockItemId) {
        return this.crystals.get(blockItemId);
    }

    /** 移出指定数量水晶块（<=0 或 >=现有数量时移除整条），返回实际移出的数量。 */
    public int removeCrystal(String blockItemId, int amount) {
        CrystalEntry entry = this.crystals.get(blockItemId);
        if (entry == null) {
            return 0;
        }
        if (amount <= 0 || amount >= entry.count) {
            int removed = entry.count;
            this.crystals.remove(blockItemId);
            markChanged();
            return removed;
        }
        entry.count -= amount;
        markChanged();
        return amount;
    }

    public List<CrystalEntry> crystals() {
        return List.copyOf(this.crystals.values());
    }

    public void clearCrystals() {
        if (!this.crystals.isEmpty()) {
            this.crystals.clear();
            markChanged();
        }
    }

    public boolean hasCrystals() {
        return !this.crystals.isEmpty();
    }

    public long totalCrystalBlocks() {
        long total = 0L;
        for (CrystalEntry entry : this.crystals.values()) {
            total += entry.count;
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
    public boolean advanceTick(boolean ae2ltLoaded) {
        if (this.crystals.isEmpty()) {
            return false;
        }
        int interval = intervalTicks(ae2ltLoaded);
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
        for (CrystalEntry entry : this.crystals.values()) {
            CompoundTag ct = new CompoundTag();
            ct.putString("blockId", entry.blockItemId);
            ct.putString("crystalId", entry.effectiveOutputId());
            ct.putString("name", entry.displayName);
            ct.putInt("count", entry.count);
            if (entry.outputMatterBall) {
                ct.putBoolean("outputMatterBall", true);
            }
            list.add(ct);
        }
        root.put("crystals", list);
        parent.put("astralCatalysis", root);
    }

    public void load(CompoundTag parent) {
        this.crystals.clear();
        java.util.Arrays.fill(this.researchProgress, 0);
        this.tickCounter = 0;

        if (!parent.contains("astralCatalysis", Tag.TAG_COMPOUND)) {
            return;
        }
        CompoundTag root = parent.getCompound("astralCatalysis");
        int[] savedResearch = root.getIntArray("research");
        for (int i = 0; i < Math.min(RESEARCH_COUNT, savedResearch.length); i++) {
            this.researchProgress[i] = Math.max(0, Math.min(researchMax(i), savedResearch[i]));
        }
        this.tickCounter = Math.max(0, root.getInt("tickCounter"));

        ListTag list = root.getList("crystals", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag ct = list.getCompound(i);
            String blockId = ct.getString("blockId");
            if (blockId.isEmpty()) {
                continue;
            }
            String crystalId = ct.getString("crystalId");
            String name = ct.getString("name");
            int count = Math.max(1, Math.min(MAX_STACK_PER_TYPE, ct.getInt("count")));
            boolean outputMatterBall = ITEM_CONDENSER.equals(blockId) && ct.getBoolean("outputMatterBall");
            this.crystals.put(blockId, new CrystalEntry(blockId, crystalId, name, count, outputMatterBall));
        }
        this.revision++;
    }
}
