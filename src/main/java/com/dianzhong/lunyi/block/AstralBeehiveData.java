package com.dianzhong.lunyi.block;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * 星渊仪无限容量模拟蜂箱 + 蜂箱研究系统的数据模型与持久化容器。
 * <p>
 * 归属于 {@link AstralProjectorBlock.Projector}，同一座星渊仪的 8 个全息矩阵核心共享同一份蜂箱与研究进度。
 */
public final class AstralBeehiveData {
    public static final int BASE_INTERVAL_TICKS = 100;
    public static final int MIN_INTERVAL_TICKS = 1;

    public static final int RESEARCH_SPEED_1 = 0;
    public static final int RESEARCH_SPEED_2 = 1;
    public static final int RESEARCH_COMB_BLOCK = 2;
    public static final int RESEARCH_PROD_2X = 3;
    public static final int RESEARCH_PROD_4X = 4;
    public static final int RESEARCH_PROD_6X = 5;
    public static final int RESEARCH_PROD_10X = 6;
    public static final int RESEARCH_CENTRIFUGE = 7;
    public static final int RESEARCH_COUNT = 8;

    public static final int MAX_SPEED_1 = 8;      // 每个 -5t，最多 -40t -> 60t
    public static final int MAX_SPEED_2 = 10;     // 每个 -10t，叠加最低至 1t
    public static final int REQ_COMB_BLOCK = 16;
    public static final int REQ_PROD = 16;
    public static final int REQ_CENTRIFUGE = 100;

    public static final String ITEM_SPEED_1 = "productivelib:upgrade_time";
    public static final String ITEM_SPEED_2 = "productivelib:upgrade_time_2";
    public static final String ITEM_COMB_BLOCK = "productivelib:upgrade_block";
    public static final String ITEM_PROD_2X = "productivelib:upgrade_productivity";
    public static final String ITEM_PROD_4X = "productivelib:upgrade_productivity_2";
    public static final String ITEM_PROD_6X = "productivelib:upgrade_productivity_3";
    public static final String ITEM_PROD_10X = "productivelib:upgrade_productivity_4";
    public static final String ITEM_CENTRIFUGE = "productivebees:centrifuge";

    /** 蜂箱内同种+同产量基因蜜蜂的聚合条目（无限堆叠）。 */
    public static final class BeeEntry {
        public final String key;
        public final String beeType;
        public final String entityTypeId;
        public final int productivityGene;
        public long count;
        public String displayName;
        public CompoundTag templateEntityNbt;

        public BeeEntry(String key, String beeType, String entityTypeId, int productivityGene,
                        long count, String displayName, CompoundTag templateEntityNbt) {
            this.key = key;
            this.beeType = beeType;
            this.entityTypeId = entityTypeId;
            this.productivityGene = Math.max(0, Math.min(3, productivityGene));
            this.count = Math.max(1L, count);
            this.displayName = displayName == null || displayName.isEmpty() ? beeType : displayName;
            this.templateEntityNbt = templateEntityNbt == null ? new CompoundTag() : templateEntityNbt.copy();
        }

        public static String makeKey(String beeType, int productivityGene) {
            return beeType + "|" + Math.max(0, Math.min(3, productivityGene));
        }
    }

    private final Map<String, BeeEntry> bees = new LinkedHashMap<>();
    private final List<ItemStack> flowers = new ArrayList<>();
    private final int[] researchProgress = new int[RESEARCH_COUNT];
    private boolean autoCentrifugeEnabled = true;
    private int tickCounter;
    private int revision;
    private int flowerRevision;

    public static String researchItemId(int researchId) {
        return switch (researchId) {
            case RESEARCH_SPEED_1 -> ITEM_SPEED_1;
            case RESEARCH_SPEED_2 -> ITEM_SPEED_2;
            case RESEARCH_COMB_BLOCK -> ITEM_COMB_BLOCK;
            case RESEARCH_PROD_2X -> ITEM_PROD_2X;
            case RESEARCH_PROD_4X -> ITEM_PROD_4X;
            case RESEARCH_PROD_6X -> ITEM_PROD_6X;
            case RESEARCH_PROD_10X -> ITEM_PROD_10X;
            case RESEARCH_CENTRIFUGE -> ITEM_CENTRIFUGE;
            default -> "";
        };
    }

    public static int researchMax(int researchId) {
        return switch (researchId) {
            case RESEARCH_SPEED_1 -> MAX_SPEED_1;
            case RESEARCH_SPEED_2 -> MAX_SPEED_2;
            case RESEARCH_COMB_BLOCK -> REQ_COMB_BLOCK;
            case RESEARCH_PROD_2X, RESEARCH_PROD_4X, RESEARCH_PROD_6X, RESEARCH_PROD_10X -> REQ_PROD;
            case RESEARCH_CENTRIFUGE -> REQ_CENTRIFUGE;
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

    public int researchRemaining(int researchId) {
        int max = researchMax(researchId);
        return Math.max(0, max - researchProgress(researchId));
    }

    /** 向指定研究投入 {@code amount} 个材料，返回实际消耗的数量。 */
    public int addResearchProgress(int researchId, int amount) {
        if (researchId < 0 || researchId >= RESEARCH_COUNT || amount <= 0) {
            return 0;
        }
        int remaining = researchRemaining(researchId);
        if (remaining <= 0) {
            return 0;
        }
        int used = Math.min(remaining, amount);
        this.researchProgress[researchId] += used;
        markChanged();
        return used;
    }

    /** 当前实际产出间隔（tick）：默认 100t，普通速度每个 -5t（最多 -40t），速度+ 每个 -10t，最低 1t。 */
    public int intervalTicks() {
        int speed1 = Math.min(MAX_SPEED_1, this.researchProgress[RESEARCH_SPEED_1]);
        int speed2 = Math.min(MAX_SPEED_2, this.researchProgress[RESEARCH_SPEED_2]);
        int ticks = BASE_INTERVAL_TICKS - speed1 * 5 - speed2 * 10;
        return Math.max(MIN_INTERVAL_TICKS, ticks);
    }

    public boolean isCombBlockUnlocked() {
        return this.researchProgress[RESEARCH_COMB_BLOCK] >= REQ_COMB_BLOCK;
    }

    /** 当前已解锁的最高产量倍率（无需前置档，取最高已解锁档：1 / 2 / 4 / 6 / 10）。 */
    public int productivityMultiplier() {
        if (this.researchProgress[RESEARCH_PROD_10X] >= REQ_PROD) {
            return 10;
        }
        if (this.researchProgress[RESEARCH_PROD_6X] >= REQ_PROD) {
            return 6;
        }
        if (this.researchProgress[RESEARCH_PROD_4X] >= REQ_PROD) {
            return 4;
        }
        if (this.researchProgress[RESEARCH_PROD_2X] >= REQ_PROD) {
            return 2;
        }
        return 1;
    }

    public boolean isAutoCentrifugeUnlocked() {
        return this.researchProgress[RESEARCH_CENTRIFUGE] >= REQ_CENTRIFUGE;
    }

    public boolean isAutoCentrifugeActive() {
        return isAutoCentrifugeUnlocked() && this.autoCentrifugeEnabled;
    }

    public boolean isAutoCentrifugeEnabledFlag() {
        return this.autoCentrifugeEnabled;
    }

    public void setAutoCentrifugeEnabled(boolean enabled) {
        if (this.autoCentrifugeEnabled != enabled) {
            this.autoCentrifugeEnabled = enabled;
            markChanged();
        }
    }

    public void toggleAutoCentrifuge() {
        this.autoCentrifugeEnabled = !this.autoCentrifugeEnabled;
        markChanged();
    }

    /** 存入蜜蜂（按蜂种 + 产量基因聚合无限堆叠）。 */
    public void addBee(String beeType, String entityTypeId, int productivityGene,
                       long count, String displayName, CompoundTag templateEntityNbt) {
        if (beeType == null || beeType.isEmpty() || count <= 0L) {
            return;
        }
        String key = BeeEntry.makeKey(beeType, productivityGene);
        BeeEntry existing = this.bees.get(key);
        if (existing != null) {
            existing.count = saturatingAdd(existing.count, count);
            if ((existing.templateEntityNbt == null || existing.templateEntityNbt.isEmpty())
                    && templateEntityNbt != null && !templateEntityNbt.isEmpty()) {
                existing.templateEntityNbt = templateEntityNbt.copy();
            }
        } else {
            this.bees.put(key, new BeeEntry(key, beeType, entityTypeId, productivityGene,
                    count, displayName, templateEntityNbt));
        }
        markChanged();
    }

    @Nullable
    public BeeEntry getBee(String key) {
        return this.bees.get(key);
    }

    /** 移出指定数量蜜蜂（<=0 或 >=现有数量时移除整条），返回实际移出的只数。 */
    public long removeBee(String key, long amount) {
        BeeEntry entry = this.bees.get(key);
        if (entry == null) {
            return 0L;
        }
        if (amount <= 0L || amount >= entry.count) {
            long removed = entry.count;
            this.bees.remove(key);
            markChanged();
            return removed;
        }
        entry.count -= amount;
        markChanged();
        return amount;
    }

    public List<BeeEntry> bees() {
        return List.copyOf(this.bees.values());
    }

    public boolean hasBees() {
        return !this.bees.isEmpty();
    }

    public long totalBeeCount() {
        long total = 0L;
        for (BeeEntry entry : this.bees.values()) {
            total = saturatingAdd(total, entry.count);
        }
        return total;
    }

    public List<ItemStack> flowers() {
        return this.flowers;
    }

    public void flowersChanged() {
        this.flowerRevision++;
        markChanged();
    }

    public int flowerRevision() {
        return this.flowerRevision;
    }

    public int revision() {
        return this.revision;
    }

    public void markChanged() {
        this.revision++;
    }

    /** 每服务端 tick 推进计时器，到达当前产出间隔返回 {@code true}。 */
    public boolean advanceTick() {
        if (this.bees.isEmpty() || this.flowers.isEmpty()) {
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

    public void save(CompoundTag parent, HolderLookup.Provider registries) {
        CompoundTag root = new CompoundTag();
        root.putIntArray("research", this.researchProgress);
        root.putBoolean("autoCentrifuge", this.autoCentrifugeEnabled);
        root.putInt("tickCounter", this.tickCounter);

        ListTag beeList = new ListTag();
        for (BeeEntry entry : this.bees.values()) {
            CompoundTag bt = new CompoundTag();
            bt.putString("beeType", entry.beeType);
            bt.putString("entityType", entry.entityTypeId);
            bt.putInt("gene", entry.productivityGene);
            bt.putLong("count", entry.count);
            bt.putString("name", entry.displayName);
            if (!entry.templateEntityNbt.isEmpty()) {
                bt.put("entityNbt", entry.templateEntityNbt.copy());
            }
            beeList.add(bt);
        }
        root.put("bees", beeList);

        ListTag flowerList = new ListTag();
        for (ItemStack stack : this.flowers) {
            if (stack.isEmpty()) {
                continue;
            }
            try {
                flowerList.add(stack.save(registries));
            } catch (Throwable ignored) {
                // 跳过不可序列化的物品
            }
        }
        root.put("flowers", flowerList);

        parent.put("astralBeehive", root);
    }

    public void load(CompoundTag parent, HolderLookup.Provider registries) {
        this.bees.clear();
        this.flowers.clear();
        java.util.Arrays.fill(this.researchProgress, 0);
        this.autoCentrifugeEnabled = true;
        this.tickCounter = 0;

        if (!parent.contains("astralBeehive", Tag.TAG_COMPOUND)) {
            return;
        }
        CompoundTag root = parent.getCompound("astralBeehive");
        int[] savedResearch = root.getIntArray("research");
        for (int i = 0; i < Math.min(RESEARCH_COUNT, savedResearch.length); i++) {
            this.researchProgress[i] = Math.max(0, Math.min(researchMax(i), savedResearch[i]));
        }
        if (root.contains("autoCentrifuge")) {
            this.autoCentrifugeEnabled = root.getBoolean("autoCentrifuge");
        }
        this.tickCounter = Math.max(0, root.getInt("tickCounter"));

        ListTag beeList = root.getList("bees", Tag.TAG_COMPOUND);
        for (int i = 0; i < beeList.size(); i++) {
            CompoundTag bt = beeList.getCompound(i);
            String beeType = bt.getString("beeType");
            if (beeType.isEmpty()) {
                continue;
            }
            String entityType = bt.getString("entityType");
            if (entityType.isEmpty()) {
                entityType = "productivebees:configurable_bee";
            }
            int gene = bt.getInt("gene");
            long count = Math.max(1L, bt.getLong("count"));
            String name = bt.getString("name");
            CompoundTag nbt = bt.contains("entityNbt", Tag.TAG_COMPOUND)
                    ? bt.getCompound("entityNbt").copy()
                    : new CompoundTag();
            String key = BeeEntry.makeKey(beeType, gene);
            this.bees.put(key, new BeeEntry(key, beeType, entityType, gene, count, name, nbt));
        }

        ListTag flowerList = root.getList("flowers", Tag.TAG_COMPOUND);
        for (int i = 0; i < flowerList.size(); i++) {
            ItemStack stack = ItemStack.parseOptional(registries, flowerList.getCompound(i));
            if (!stack.isEmpty()) {
                this.flowers.add(stack);
            }
        }
        this.flowerRevision++;
        this.revision++;
    }

    private static long saturatingAdd(long a, long b) {
        long r = a + b;
        if (((a ^ r) & (b ^ r)) < 0L) {
            return Long.MAX_VALUE;
        }
        return r;
    }
}
