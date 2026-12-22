package com.dianzhong.lunyi.block;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * 星渊仪「生灵」产线模块（刷怪蛋全产物模拟）+ 四阶通用原版研究系统的数据模型与持久化容器。
 * <p>
 * 归属于 {@link AstralProjectorBlock.Projector}，同一座星渊仪的 8 个全息矩阵核心共享同一份生灵库与研究进度。
 * <ul>
 *   <li>放入任意原版或模组生物的刷怪蛋，单种上限 {@value #MAX_STACK_PER_TYPE} 个，周期性稳定产出该生物的全部掉落物直入 ME 网络；</li>
 *   <li>四阶原版通用研究按顺序从上至下解锁（任何整合包均可用）：
 *       灵魂沙（100）→ 末影之眼（100）→ 凋灵骷髅头颅（100）→ 下界之星（100）；</li>
 *   <li>产出间隔：默认 100t → 75t → 50t → 25t → 1t；</li>
 *   <li>产量倍率：默认 1× → 25× → 50× → 75× → 100×（支持装入迷核获得 ×10,000 超频）。</li>
 * </ul>
 */
public final class AstralMobFarmData {
    public static final int BASE_INTERVAL_TICKS = 100;
    public static final int MAX_STACK_PER_TYPE = 1000;

    public static final int TIER_SOUL_SAND = 0;    // 灵魂沙 x100 -> 25x, 75t
    public static final int TIER_ENDER_EYE = 1;    // 末影之眼 x100 -> 50x, 50t
    public static final int TIER_WITHER_SKULL = 2; // 凋灵骷髅头颅 x100 -> 75x, 25t
    public static final int TIER_NETHER_STAR = 3;  // 下界之星 x100 -> 100x, 1t
    public static final int TIER_COUNT = 4;

    public static final String[] RESEARCH_ITEM_IDS = {
            "minecraft:soul_sand",
            "minecraft:ender_eye",
            "minecraft:wither_skeleton_skull",
            "minecraft:nether_star"
    };

    private static final int[] TIER_COSTS = {100, 100, 100, 100};
    private static final int[] TIER_INTERVALS = {75, 50, 25, 1};
    private static final int[] TIER_MULTIPLIERS = {25, 50, 75, 100};

    /** 同种生物刷怪蛋的聚合条目（单种上限 1,000 个）。 */
    public static final class MobEntry {
        public final String eggItemId;
        public String entityTypeId;
        public String displayName;
        public int count;

        public MobEntry(String eggItemId, String entityTypeId, String displayName, int count) {
            this.eggItemId = eggItemId;
            this.entityTypeId = entityTypeId == null ? "" : entityTypeId;
            this.displayName = displayName == null || displayName.isEmpty() ? eggItemId : displayName;
            this.count = Math.max(1, Math.min(MAX_STACK_PER_TYPE, count));
        }
    }

    private final Map<String, MobEntry> mobs = new LinkedHashMap<>();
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

    /** 必须按顺序逐级研究：第 0 档无前置，第 N 档要求第 N-1 档已完成。 */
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

    /** 存入指定数量的刷怪蛋（单种上限 {@value #MAX_STACK_PER_TYPE}），返回实际接收的数量。 */
    public int addMob(String eggItemId, String entityTypeId, String displayName, int amount) {
        if (eggItemId == null || eggItemId.isEmpty() || amount <= 0) {
            return 0;
        }
        MobEntry existing = this.mobs.get(eggItemId);
        if (existing != null) {
            int space = MAX_STACK_PER_TYPE - existing.count;
            if (space <= 0) {
                return 0;
            }
            int accepted = Math.min(space, amount);
            existing.count += accepted;
            if ((existing.entityTypeId == null || existing.entityTypeId.isEmpty())
                    && entityTypeId != null && !entityTypeId.isEmpty()) {
                existing.entityTypeId = entityTypeId;
            }
            if (displayName != null && !displayName.isEmpty()) {
                existing.displayName = displayName;
            }
            markChanged();
            return accepted;
        }
        int accepted = Math.min(MAX_STACK_PER_TYPE, amount);
        this.mobs.put(eggItemId, new MobEntry(eggItemId, entityTypeId, displayName, accepted));
        markChanged();
        return accepted;
    }

    @Nullable
    public MobEntry getMob(String eggItemId) {
        return this.mobs.get(eggItemId);
    }

    /** 移出指定数量刷怪蛋（<=0 或 >=现有数量时移除整条），返回实际移出的数量。 */
    public int removeMob(String eggItemId, int amount) {
        MobEntry entry = this.mobs.get(eggItemId);
        if (entry == null) {
            return 0;
        }
        if (amount <= 0 || amount >= entry.count) {
            int removed = entry.count;
            this.mobs.remove(eggItemId);
            markChanged();
            return removed;
        }
        entry.count -= amount;
        markChanged();
        return amount;
    }

    public List<MobEntry> mobs() {
        return List.copyOf(this.mobs.values());
    }

    public void clearMobs() {
        if (!this.mobs.isEmpty()) {
            this.mobs.clear();
            markChanged();
        }
    }

    public boolean hasMobs() {
        return !this.mobs.isEmpty();
    }

    public long totalEggCount() {
        long total = 0L;
        for (MobEntry entry : this.mobs.values()) {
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
    public boolean advanceTick() {
        if (this.mobs.isEmpty()) {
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
        for (MobEntry entry : this.mobs.values()) {
            CompoundTag mt = new CompoundTag();
            mt.putString("eggId", entry.eggItemId);
            mt.putString("entityId", entry.entityTypeId);
            mt.putString("name", entry.displayName);
            mt.putInt("count", entry.count);
            list.add(mt);
        }
        root.put("mobs", list);
        parent.put("astralMobFarm", root);
    }

    public void load(CompoundTag parent) {
        this.mobs.clear();
        java.util.Arrays.fill(this.researchProgress, 0);
        this.tickCounter = 0;

        if (!parent.contains("astralMobFarm", Tag.TAG_COMPOUND)) {
            return;
        }
        CompoundTag root = parent.getCompound("astralMobFarm");
        int[] savedResearch = root.getIntArray("research");
        for (int i = 0; i < Math.min(TIER_COUNT, savedResearch.length); i++) {
            this.researchProgress[i] = Math.max(0, Math.min(TIER_COSTS[i], savedResearch[i]));
        }
        this.tickCounter = Math.max(0, root.getInt("tickCounter"));

        ListTag list = root.getList("mobs", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag mt = list.getCompound(i);
            String eggId = mt.getString("eggId");
            if (eggId.isEmpty()) {
                continue;
            }
            String entityId = mt.getString("entityId");
            String name = mt.getString("name");
            int count = Math.max(1, Math.min(MAX_STACK_PER_TYPE, mt.getInt("count")));
            this.mobs.put(eggId, new MobEntry(eggId, entityId, name, count));
        }
        this.revision++;
    }
}
