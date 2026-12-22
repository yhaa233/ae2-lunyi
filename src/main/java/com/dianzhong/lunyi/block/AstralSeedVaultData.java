package com.dianzhong.lunyi.block;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * 星渊仪种子库（单种上限 1,000 颗）+ 六阶顺序研究系统的数据模型与持久化容器。
 * <p>
 * 归属于 {@link AstralProjectorBlock.Projector}，同一座星渊仪的 8 个全息矩阵核心共享同一份种子库与研究进度。
 * <ul>
 *   <li>每种可生长物（种子/树苗/作物）独立堆叠上限为 {@value #MAX_STACK_PER_TYPE} 颗，无需核心方块；</li>
 *   <li>六阶研究需按顺序逐级解锁，每阶消耗 100 个：安装神秘农业时使用下级→究极六种耕地，
 *       未安装神秘农业时自动使用原版草方块→泥土→紫水晶块→苔藓块→骨块→干草捆平替；</li>
 *   <li>产出间隔：默认 100t → 80t → 60t → 40t → 20t → 10t → 1t；</li>
 *   <li>产量倍率：默认 100%（1×）→ 400%（4×）→ 800%（8×）→ 1600%（16×）→ 3200%（32×）→ 6400%（64×）→ 12800%（128×）。</li>
 * </ul>
 */
public final class AstralSeedVaultData {
    public static final int BASE_INTERVAL_TICKS = 100;
    public static final int REQ_PER_TIER = 100;
    public static final long MAX_STACK_PER_TYPE = 1000L;

    public static final int TIER_INFERIUM = 0;    // 下级耕地 / 草方块 -> 400% (4x), 80t
    public static final int TIER_PRUDENTIUM = 1;  // 初级耕地 / 泥土 -> 800% (8x), 60t
    public static final int TIER_TERTIUM = 2;     // 中级耕地 / 紫水晶块 -> 1600% (16x), 40t
    public static final int TIER_IMPERIUM = 3;    // 高级耕地 / 苔藓块 -> 3200% (32x), 20t
    public static final int TIER_SUPREMIUM = 4;   // 终极耕地 / 骨块 -> 6400% (64x), 10t
    public static final int TIER_INSANIUM = 5;    // 究极耕地 / 干草捆 -> 12800% (128x), 1t
    public static final int TIER_COUNT = 6;

    public static final String[] FARMLAND_ITEM_IDS = {
            "mysticalagriculture:inferium_farmland",
            "mysticalagriculture:prudentium_farmland",
            "mysticalagriculture:tertium_farmland",
            "mysticalagriculture:imperium_farmland",
            "mysticalagriculture:supremium_farmland",
            "mysticalagradditions:insanium_farmland"
    };

    public static final String[] FALLBACK_ITEM_IDS = {
            "minecraft:grass_block",
            "minecraft:dirt",
            "minecraft:amethyst_block",
            "minecraft:moss_block",
            "minecraft:bone_block",
            "minecraft:hay_block"
    };

    private static final int[] TIER_INTERVALS = {80, 60, 40, 20, 10, 1};
    private static final int[] TIER_MULTIPLIERS = {4, 8, 16, 32, 64, 128};

    /** 种子库内同种可生长物（神秘农业种子、树苗、作物种子等）的聚合条目（单种上限 1,000 颗）。 */
    public static final class SeedEntry {
        public final String seedItemId;
        public String essenceItemId;
        public String displayName;
        public long count;
        public boolean outputSeed;

        public SeedEntry(String seedItemId, String essenceItemId, String displayName, long count) {
            this(seedItemId, essenceItemId, displayName, count, false);
        }

        public SeedEntry(String seedItemId, String essenceItemId, String displayName, long count, boolean outputSeed) {
            this.seedItemId = seedItemId;
            this.essenceItemId = essenceItemId == null ? "" : essenceItemId;
            this.displayName = displayName == null || displayName.isEmpty() ? seedItemId : displayName;
            this.count = Math.max(1L, Math.min(MAX_STACK_PER_TYPE, count));
            this.outputSeed = outputSeed;
        }
    }

    private final Map<String, SeedEntry> seeds = new LinkedHashMap<>();
    private final int[] researchProgress = new int[TIER_COUNT];
    private int tickCounter;
    private int revision;

    public static String farmlandItemId(int tier) {
        return farmlandItemId(tier, true);
    }

    public static String farmlandItemId(int tier, boolean mysticalAgricultureLoaded) {
        if (tier < 0 || tier >= TIER_COUNT) {
            return "";
        }
        return mysticalAgricultureLoaded ? FARMLAND_ITEM_IDS[tier] : FALLBACK_ITEM_IDS[tier];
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

    public static int tierYieldPercent(int tier) {
        return tierYieldMultiplier(tier) * 100;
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
        return tier >= 0 && tier < TIER_COUNT && this.researchProgress[tier] >= REQ_PER_TIER;
    }

    /** 必须按顺序逐级研究：第 0 档无前置，第 N 档要求第 N-1 档已满 100/100。 */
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
        return Math.max(0, REQ_PER_TIER - researchProgress(tier));
    }

    /** 向指定耕地档位投入材料（前置未满足时返回 0），返回实际消耗数量。 */
    public int addResearchProgress(int tier, int amount) {
        if (tier < 0 || tier >= TIER_COUNT || amount <= 0 || !isPrerequisiteMet(tier)) {
            return 0;
        }
        int remaining = Math.max(0, REQ_PER_TIER - this.researchProgress[tier]);
        if (remaining <= 0) {
            return 0;
        }
        int used = Math.min(remaining, amount);
        this.researchProgress[tier] += used;
        markChanged();
        return used;
    }

    /** 当前连续解锁的最高耕地档位索引（-1 表示尚未解锁任何耕地）。 */
    public int highestUnlockedTier() {
        int highest = -1;
        for (int i = 0; i < TIER_COUNT; i++) {
            if (this.researchProgress[i] >= REQ_PER_TIER) {
                highest = i;
            } else {
                break;
            }
        }
        return highest;
    }

    /** 当前实际产出间隔（tick）：默认 100t，下级到究极逐档为 80/60/40/20/10/1t。 */
    public int intervalTicks() {
        int tier = highestUnlockedTier();
        return tier < 0 ? BASE_INTERVAL_TICKS : TIER_INTERVALS[tier];
    }

    /** 当前产量倍率：默认 1（100%），下级到究极逐档为 4/8/16/32/64/128（400%~12800%）。 */
    public int yieldMultiplier() {
        int tier = highestUnlockedTier();
        return tier < 0 ? 1 : TIER_MULTIPLIERS[tier];
    }

    public int yieldPercent() {
        return yieldMultiplier() * 100;
    }

    /** 放入指定数量的种子（单种上限 {@value #MAX_STACK_PER_TYPE}），返回实际接收的数量。 */
    public long addSeed(String seedItemId, String essenceItemId, String displayName, long count) {
        return addSeed(seedItemId, essenceItemId, displayName, count, false);
    }

    public long addSeed(String seedItemId, String essenceItemId, String displayName, long count,
                        boolean defaultOutputSeed) {
        if (seedItemId == null || seedItemId.isEmpty() || count <= 0L) {
            return 0L;
        }
        SeedEntry existing = this.seeds.get(seedItemId);
        if (existing != null) {
            long space = MAX_STACK_PER_TYPE - existing.count;
            if (space <= 0L) {
                return 0L;
            }
            long accepted = Math.min(space, count);
            existing.count += accepted;
            if ((existing.essenceItemId == null || existing.essenceItemId.isEmpty())
                    && essenceItemId != null && !essenceItemId.isEmpty()) {
                existing.essenceItemId = essenceItemId;
            }
            markChanged();
            return accepted;
        }
        long accepted = Math.min(MAX_STACK_PER_TYPE, count);
        this.seeds.put(seedItemId,
                new SeedEntry(seedItemId, essenceItemId, displayName, accepted, defaultOutputSeed));
        markChanged();
        return accepted;
    }

    public boolean toggleOutputSeed(String seedItemId) {
        SeedEntry entry = this.seeds.get(seedItemId);
        if (entry == null) {
            return false;
        }
        entry.outputSeed = !entry.outputSeed;
        markChanged();
        return true;
    }

    @Nullable
    public SeedEntry getSeed(String seedItemId) {
        return this.seeds.get(seedItemId);
    }

    /** 移出指定数量种子（<=0 或 >=现有数量时移除整条），返回实际移出的数量。 */
    public long removeSeed(String seedItemId, long amount) {
        SeedEntry entry = this.seeds.get(seedItemId);
        if (entry == null) {
            return 0L;
        }
        if (amount <= 0L || amount >= entry.count) {
            long removed = entry.count;
            this.seeds.remove(seedItemId);
            markChanged();
            return removed;
        }
        entry.count -= amount;
        markChanged();
        return amount;
    }

    public List<SeedEntry> seeds() {
        return List.copyOf(this.seeds.values());
    }

    public boolean hasSeeds() {
        return !this.seeds.isEmpty();
    }

    public long totalSeedCount() {
        long total = 0L;
        for (SeedEntry entry : this.seeds.values()) {
            total = saturatingAdd(total, entry.count);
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
        if (this.seeds.isEmpty()) {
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

        ListTag seedList = new ListTag();
        for (SeedEntry entry : this.seeds.values()) {
            CompoundTag st = new CompoundTag();
            st.putString("seedId", entry.seedItemId);
            st.putString("essenceId", entry.essenceItemId);
            st.putString("name", entry.displayName);
            st.putLong("count", entry.count);
            st.putBoolean("output_seed", entry.outputSeed);
            seedList.add(st);
        }
        root.put("seeds", seedList);
        parent.put("astralSeedVault", root);
    }

    public void load(CompoundTag parent) {
        this.seeds.clear();
        java.util.Arrays.fill(this.researchProgress, 0);
        this.tickCounter = 0;

        if (!parent.contains("astralSeedVault", Tag.TAG_COMPOUND)) {
            return;
        }
        CompoundTag root = parent.getCompound("astralSeedVault");
        int[] savedResearch = root.getIntArray("research");
        for (int i = 0; i < Math.min(TIER_COUNT, savedResearch.length); i++) {
            this.researchProgress[i] = Math.max(0, Math.min(REQ_PER_TIER, savedResearch[i]));
        }
        this.tickCounter = Math.max(0, root.getInt("tickCounter"));

        ListTag seedList = root.getList("seeds", Tag.TAG_COMPOUND);
        for (int i = 0; i < seedList.size(); i++) {
            CompoundTag st = seedList.getCompound(i);
            String seedId = st.getString("seedId");
            if (seedId.isEmpty()) {
                continue;
            }
            String essenceId = st.getString("essenceId");
            String name = st.getString("name");
            long count = Math.max(1L, Math.min(MAX_STACK_PER_TYPE, st.getLong("count")));
            boolean outputSeed = st.contains("output_seed") && st.getBoolean("output_seed");
            this.seeds.put(seedId, new SeedEntry(seedId, essenceId, name, count, outputSeed));
        }
        this.revision++;
    }

    public static long saturatingAdd(long a, long b) {
        long r = a + b;
        if (((a ^ r) & (b ^ r)) < 0L) {
            return Long.MAX_VALUE;
        }
        return r;
    }

    public static long saturatingMul(long a, long b) {
        if (a <= 0L || b <= 0L) {
            return 0L;
        }
        if (a > Long.MAX_VALUE / b) {
            return Long.MAX_VALUE;
        }
        return a * b;
    }
}
