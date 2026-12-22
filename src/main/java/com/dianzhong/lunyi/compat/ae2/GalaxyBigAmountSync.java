package com.dianzhong.lunyi.compat.ae2;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import appeng.api.implementations.blockentities.IChestOrDrive;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.stacks.AEKey;
import appeng.api.storage.cells.StorageCell;
import appeng.menu.me.common.MEStorageMenu;
import com.dianzhong.lunyi.compat.ae2.planner.HugeCount;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 银河之心超大数增量终端同步器：
 * <ul>
 *   <li>未安装 {@code ae2_gvt} 时同步全部超过 {@code Long.MAX_VALUE} 的银河之心大数与无上限符号数；</li>
 *   <li>已安装 {@code ae2_gvt} 时仅同步超过引力科技 16KB 线协议上限（{@code > 10^36000}）的无上限符号数，
 *       避免与引力科技 {@code BigAmountSync} 冲突，同时保证 {@code 1e100000} 等超高数量正确显示。</li>
 * </ul>
 */
final class GalaxyBigAmountSync {
    private static final int SYNC_INTERVAL_TICKS = 20;
    private static final HugeCount MAX_LONG = HugeCount.LONG_MAX;

    private static final class ViewerState {
        int containerId;
        final Map<AEKey, HugeCount> lastSent = new HashMap<>();

        ViewerState(int containerId) {
            this.containerId = containerId;
        }
    }

    private static final Map<UUID, ViewerState> VIEWERS = new HashMap<>();

    private GalaxyBigAmountSync() {}

    static boolean isEnabled() {
        ModList modList = ModList.get();
        return modList != null && modList.isLoaded(Ae2Compat.AE2_MODID);
    }

    private static boolean hugeOnlyMode() {
        ModList modList = ModList.get();
        return modList != null && modList.isLoaded("ae2_gvt");
    }

    static void tick(MinecraftServer server) {
        if (!isEnabled() || (server.getTickCount() % SYNC_INTERVAL_TICKS) != 0) {
            return;
        }
        List<ServerPlayer> players = server.getPlayerList().getPlayers();
        if (players.isEmpty()) {
            if (!VIEWERS.isEmpty()) {
                VIEWERS.clear();
            }
            return;
        }

        boolean hugeOnly = hugeOnlyMode();
        Set<UUID> activePlayerIds = new HashSet<>();
        Map<IGrid, List<InfiniteCellData>> gridCellsCache = new IdentityHashMap<>();
        Set<InfiniteCellData> syncedDirtyCells = new HashSet<>();

        for (ServerPlayer player : players) {
            if (!(player.containerMenu instanceof MEStorageMenu menu)) {
                continue;
            }
            IGridNode node = menu.getGridNode();
            if (node == null || node.getGrid() == null) {
                continue;
            }
            IGrid grid = node.getGrid();
            UUID playerId = player.getUUID();
            activePlayerIds.add(playerId);

            List<InfiniteCellData> cells = gridCellsCache.computeIfAbsent(grid,
                    g -> collectGridCells(g, hugeOnly));
            ViewerState state = VIEWERS.get(playerId);
            boolean isNewSession = state == null || state.containerId != menu.containerId;

            if (isNewSession) {
                ViewerState fresh = new ViewerState(menu.containerId);
                VIEWERS.put(playerId, fresh);
                Map<AEKey, HugeCount> full = aggregateAllBig(cells, hugeOnly);
                if (!full.isEmpty()) {
                    List<GalaxyBigAmountSyncPayload.Entry> list = new ArrayList<>(full.size());
                    full.forEach((k, v) -> {
                        list.add(new GalaxyBigAmountSyncPayload.Entry(k, v));
                        fresh.lastSent.put(k, v);
                    });
                    PacketDistributor.sendToPlayer(player,
                            new GalaxyBigAmountSyncPayload(menu.containerId, true, list));
                } else {
                    PacketDistributor.sendToPlayer(player,
                            new GalaxyBigAmountSyncPayload(menu.containerId, true, List.of()));
                }
                continue;
            }

            Set<AEKey> dirtyKeys = collectDirtyBigKeys(cells, syncedDirtyCells);
            if (dirtyKeys.isEmpty()) {
                continue;
            }
            List<GalaxyBigAmountSyncPayload.Entry> delta = new ArrayList<>();
            for (AEKey key : dirtyKeys) {
                HugeCount total = sumKeyAcrossCells(cells, key, hugeOnly);
                HugeCount effective = total.compareTo(MAX_LONG) > 0 ? total : HugeCount.ZERO;
                HugeCount prev = state.lastSent.getOrDefault(key, HugeCount.ZERO);
                if (!effective.equals(prev)) {
                    delta.add(new GalaxyBigAmountSyncPayload.Entry(key, effective));
                    if (effective.signum() == 0) {
                        state.lastSent.remove(key);
                    } else {
                        state.lastSent.put(key, effective);
                    }
                }
            }
            if (!delta.isEmpty()) {
                PacketDistributor.sendToPlayer(player,
                        new GalaxyBigAmountSyncPayload(menu.containerId, false, delta));
            }
        }

        VIEWERS.keySet().removeIf(id -> !activePlayerIds.contains(id));
        for (InfiniteCellData cell : syncedDirtyCells) {
            cell.clearDirtyBigKeys();
        }
    }

    static void clearAll() {
        VIEWERS.clear();
    }

    private static List<InfiniteCellData> collectGridCells(IGrid grid, boolean hugeOnly) {
        List<InfiniteCellData> result = new ArrayList<>();
        for (IChestOrDrive drive : MeInfiniteCellBridge.collectMachinesOfType(grid, IChestOrDrive.class, false)) {
            if (!drive.isPowered()) {
                continue;
            }
            int count = drive.getCellCount();
            for (int i = 0; i < count; i++) {
                StorageCell raw = drive.getOriginalCellInventory(i);
                InfiniteStorageCell cell = TwinStarStorageCompat.unwrapCell(raw);
                if (cell != null) {
                    InfiniteCellData data = cell.peekData();
                    if (data != null && ((hugeOnly ? data.hasHugeEntries() : data.hasBigEntries()) || data.hasDirtyBigKeys())) {
                        result.add(data);
                    }
                }
            }
        }
        return result;
    }

    private static Map<AEKey, HugeCount> aggregateAllBig(List<InfiniteCellData> cells, boolean hugeOnly) {
        Map<AEKey, HugeCount> totals = new HashMap<>();
        for (InfiniteCellData data : cells) {
            data.forEachBigEntry((k, v) -> totals.merge(k, v, HugeCount::add), hugeOnly);
        }
        totals.entrySet().removeIf(e -> e.getValue().compareTo(MAX_LONG) <= 0);
        return totals;
    }

    private static Set<AEKey> collectDirtyBigKeys(List<InfiniteCellData> cells, Set<InfiniteCellData> touched) {
        Set<AEKey> dirty = new HashSet<>();
        for (InfiniteCellData data : cells) {
            if (data.hasDirtyBigKeys()) {
                dirty.addAll(data.copyDirtyBigKeys());
                touched.add(data);
            }
        }
        return dirty;
    }

    private static HugeCount sumKeyAcrossCells(List<InfiniteCellData> cells, AEKey key, boolean hugeOnly) {
        boolean anyHuge = false;
        HugeCount total = HugeCount.ZERO;
        for (InfiniteCellData data : cells) {
            if (data.isHugeKey(key)) {
                anyHuge = true;
            }
            HugeCount amt = data.amountHuge(key);
            if (amt.signum() > 0) {
                total = total.add(amt);
            }
        }
        if (hugeOnly && !anyHuge) {
            return HugeCount.ZERO;
        }
        return total;
    }
}
