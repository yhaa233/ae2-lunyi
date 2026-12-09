package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.network.ScepterTimeStatusPayload;
import com.dianzhong.lunyi.network.ScepterTimeStatusPayload.BlockInfo;
import com.dianzhong.lunyi.network.ScepterTimeStatusPayload.EntityInfo;
import com.dianzhong.lunyi.network.ScepterTimeStatusPayload.RegionInfo;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;

/** 客户端缓存：实时维护当前维度活跃的时间权能加速倍率与平滑倒计时。 */
public final class ScepterTimeStatusCache {
    private static List<RegionInfo> regions = List.of();
    private static List<BlockInfo> blocks = List.of();
    private static List<EntityInfo> entities = List.of();
    private static int skyRate = 0;
    private static int skyRemainingTicks = 0;

    private ScepterTimeStatusCache() {}

    public static void accept(ScepterTimeStatusPayload payload) {
        if (payload == null || payload.isEmpty()) {
            clear();
            return;
        }
        regions = new ArrayList<>(payload.regions());
        blocks = new ArrayList<>(payload.blocks());
        entities = new ArrayList<>(payload.entities());
        skyRate = payload.skyRate();
        skyRemainingTicks = payload.skyRemainingTicks();
    }

    /** 每客户端 tick 平滑递减本地倒计时，无需高频发包即可顺滑显示剩余秒数。 */
    public static void clientTick() {
        if (isEmpty()) return;
        if (skyRate > 0 && skyRemainingTicks > 0) {
            skyRemainingTicks--;
            if (skyRemainingTicks == 0) skyRate = 0;
        }
        if (!regions.isEmpty()) {
            List<RegionInfo> next = new ArrayList<>(regions.size());
            for (RegionInfo r : regions) {
                if (r.remainingTicks() < 0) {
                    next.add(r);
                } else if (r.remainingTicks() > 1) {
                    next.add(new RegionInfo(r.min(), r.max(), r.rate(), r.remainingTicks() - 1));
                }
            }
            regions = next;
        }
        if (!blocks.isEmpty()) {
            List<BlockInfo> next = new ArrayList<>(blocks.size());
            for (BlockInfo b : blocks) {
                if (b.remainingTicks() < 0) {
                    next.add(b);
                } else if (b.remainingTicks() > 1) {
                    next.add(new BlockInfo(b.pos(), b.label(), b.rate(), b.remainingTicks() - 1));
                }
            }
            blocks = next;
        }
        if (!entities.isEmpty()) {
            List<EntityInfo> next = new ArrayList<>(entities.size());
            for (EntityInfo e : entities) {
                if (e.remainingTicks() < 0) {
                    next.add(e);
                } else if (e.remainingTicks() > 1) {
                    next.add(new EntityInfo(e.entityId(), e.label(), e.rate(), e.remainingTicks() - 1));
                }
            }
            entities = next;
        }
    }

    public static boolean isEmpty() {
        return regions.isEmpty() && blocks.isEmpty() && entities.isEmpty() && skyRate <= 0;
    }

    public static List<RegionInfo> regions() {
        return regions;
    }

    public static List<BlockInfo> blocks() {
        return blocks;
    }

    public static List<EntityInfo> entities() {
        return entities;
    }

    public static int skyRate() {
        return skyRate;
    }

    public static int skyRemainingTicks() {
        return skyRemainingTicks;
    }

    public static String formatRemaining(int remainingTicks) {
        if (remainingTicks < 0) {
            return Component.translatable("gui.ae2_lunyi.scepter.duration.infinite").getString();
        }
        int totalSec = Math.max(0, (remainingTicks + 19) / 20);
        int min = totalSec / 60;
        int sec = totalSec % 60;
        if (min > 0) {
            return String.format("%d:%02d", min, sec);
        }
        return totalSec + "s";
    }

    public static void clear() {
        regions = List.of();
        blocks = List.of();
        entities = List.of();
        skyRate = 0;
        skyRemainingTicks = 0;
    }
}
