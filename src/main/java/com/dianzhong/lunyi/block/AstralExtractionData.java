package com.dianzhong.lunyi.block;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.SimpleContainer;

/**
 * 星渊仪工业先锋提取模块 +「先锋？先锋！」研究系统的数据模型与持久化容器。
 * <p>
 * 归属于 {@link AstralProjectorBlock.Projector}，同一座星渊仪的 8 个全息矩阵核心共享同一份提取催化槽与研究进度。
 * <ul>
 *   <li>内含 18 格（9×2）提取催化槽，放入对应组合的催化物与聚焦透镜后不消耗，周期性向 ME 网络输出对应流体；</li>
 *   <li>默认每 {@value #BASE_INTERVAL_TICKS} tick 产出一次；</li>
 *   <li>研究「先锋？先锋！」：每投入 100 个工业先锋镭射钻（{@code industrialforegoing:laser_drill}）提升 2× 产出与 10 tick 速度，
 *       满 1,000 个达到 20× 产出与 1 tick 间隔；</li>
 *   <li>支持装入迷核，获得额外 ×10,000 超频倍率。</li>
 * </ul>
 */
public final class AstralExtractionData {
    public static final int BASE_INTERVAL_TICKS = 100;
    public static final int MIN_INTERVAL_TICKS = 1;

    public static final int REQ_PER_TIER = 100;
    public static final int MAX_TIERS = 10;
    public static final int MAX_LASER_DRILLS = REQ_PER_TIER * MAX_TIERS; // 1000
    public static final String ITEM_LASER_DRILL = "industrialforegoing:laser_drill";

    public static final int CATALYST_COLS = 9;
    public static final int CATALYST_ROWS = 2;
    public static final int CATALYST_SLOTS = CATALYST_COLS * CATALYST_ROWS; // 18

    private final SimpleContainer catalysts = new SimpleContainer(CATALYST_SLOTS);
    private int laserDrillProgress;
    private int tickCounter;
    private int revision;
    private int catalystRevision;

    public AstralExtractionData() {
        this.catalysts.addListener(ignored -> {
            this.catalystRevision++;
            this.revision++;
        });
    }

    public SimpleContainer catalysts() {
        return this.catalysts;
    }

    public int laserDrillProgress() {
        return this.laserDrillProgress;
    }

    public int laserDrillRemaining() {
        return Math.max(0, MAX_LASER_DRILLS - this.laserDrillProgress);
    }

    public int unlockedTiers() {
        return Math.min(MAX_TIERS, this.laserDrillProgress / REQ_PER_TIER);
    }

    /** 向「先锋？先锋！」研究投入镭射钻，返回实际消耗数量。 */
    public int addLaserDrillProgress(int amount) {
        if (amount <= 0) {
            return 0;
        }
        int remaining = laserDrillRemaining();
        if (remaining <= 0) {
            return 0;
        }
        int used = Math.min(remaining, amount);
        this.laserDrillProgress += used;
        markChanged();
        return used;
    }

    /** 当前实际产出间隔（tick）：默认 100t，每 100 个镭射钻 -10t，满 1000 个降至 1t。 */
    public int intervalTicks() {
        int tiers = unlockedTiers();
        return Math.max(MIN_INTERVAL_TICKS, BASE_INTERVAL_TICKS - tiers * 10);
    }

    /** 当前研究产量倍率（不含迷核）：默认 1×，每 100 个镭射钻提升至 2×/4×/.../20×。 */
    public int yieldMultiplier() {
        int tiers = unlockedTiers();
        return tiers <= 0 ? 1 : tiers * 2;
    }

    public boolean hasCatalysts() {
        return !this.catalysts.isEmpty();
    }

    public int revision() {
        return this.revision;
    }

    public int catalystRevision() {
        return this.catalystRevision;
    }

    public void markChanged() {
        this.revision++;
    }

    /** 每服务端 tick 推进计时器，到达当前产出间隔返回 {@code true}。 */
    public boolean advanceTick() {
        if (this.catalysts.isEmpty()) {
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
        root.putInt("laserDrills", this.laserDrillProgress);
        root.putInt("tickCounter", this.tickCounter);
        root.put("catalysts", ContainerHelper.saveAllItems(new CompoundTag(), this.catalysts.getItems(), registries));
        parent.put("astralExtraction", root);
    }

    public void load(CompoundTag parent, HolderLookup.Provider registries) {
        this.catalysts.clearContent();
        this.laserDrillProgress = 0;
        this.tickCounter = 0;

        if (!parent.contains("astralExtraction", Tag.TAG_COMPOUND)) {
            return;
        }
        CompoundTag root = parent.getCompound("astralExtraction");
        this.laserDrillProgress = Math.max(0, Math.min(MAX_LASER_DRILLS, root.getInt("laserDrills")));
        this.tickCounter = Math.max(0, root.getInt("tickCounter"));
        if (root.contains("catalysts", Tag.TAG_COMPOUND)) {
            ContainerHelper.loadAllItems(root.getCompound("catalysts"), this.catalysts.getItems(), registries);
        }
        this.catalystRevision++;
        this.revision++;
    }
}
