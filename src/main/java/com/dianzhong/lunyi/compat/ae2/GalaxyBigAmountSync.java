package com.dianzhong.lunyi.compat.ae2;

import java.math.BigInteger;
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
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 银河之心超大数增量终端同步器：
 * <ul>
 *   <li>仅在服务端未安装 {@code ae2_gvt} 时启用，避免与引力科技 {@code BigAmountSync} 冲突；</li>
 *   <li>每 20 tick 仅对打开 {@link MEStorageMenu} 的玩家同步实际发生变动的超大数键（增量同步）。</li>
 * </ul>
 */
final class GalaxyBigAmountSync {
    private static final int SYNC_INTERVAL_TICKS = 20;
    private static final BigInteger MAX_LONG = BigInteger.valueOf(Long.MAX_VALUE);

    private static final class ViewerState {
        int containerId;
        final Map<AEKey, BigInteger> lastSent = new HashMap<>();

        ViewerState(int containerId) {
            this.containerId = containerId;
        }
    }

    private static final Map<UUID, ViewerState> VIEWERS = new HashMap<>();

    private GalaxyBigAmountSync() {}

    static boolean isEnabled() {
        ModList modList = ModList.get();
        return modList != null && modList.isLoaded(Ae2Compat.AE2_MODID) && !modList.isLoaded("ae2_gvt");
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

            List<InfiniteCellData> cells = gridCellsCache.computeIfAbsent(grid, GalaxyBigAmountSync::collectGridCells);
            ViewerState state = VIEWERS.get(playerId);
            boolean isNewSession = state == null || state.containerId != menu.containerId;

            if (isNewSession) {
                ViewerState fresh = new ViewerState(menu.containerId);
                VIEWERS.put(playerId, fresh);
                Map<AEKey, BigInteger> full = aggregateAllBig(cells);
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
                BigInteger total = sumKeyAcrossCells(cells, key);
                BigInteger effective = total.compareTo(MAX_LONG) > 0 ? total : BigInteger.ZERO;
                BigInteger prev = state.lastSent.getOrDefault(key, BigInteger.ZERO);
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

    private static List<InfiniteCellData> collectGridCells(IGrid grid) {
        List<InfiniteCellData> result = new ArrayList<>();
        for (IChestOrDrive drive : grid.getMachines(IChestOrDrive.class)) {
            if (!drive.isPowered()) {
                continue;
            }
            int count = drive.getCellCount();
            for (int i = 0; i < count; i++) {
                StorageCell raw = drive.getOriginalCellInventory(i);
                InfiniteStorageCell cell = TwinStarStorageCompat.unwrapCell(raw);
                if (cell != null) {
                    InfiniteCellData data = cell.peekData();
                    if (data != null && (data.hasBigEntries() || data.hasDirtyBigKeys())) {
                        result.add(data);
                    }
                }
            }
        }
        return result;
    }

    private static Map<AEKey, BigInteger> aggregateAllBig(List<InfiniteCellData> cells) {
        Map<AEKey, BigInteger> totals = new HashMap<>();
        for (InfiniteCellData data : cells) {
            data.forEachBigEntry((k, v) -> totals.merge(k, v, BigInteger::add));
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

    private static BigInteger sumKeyAcrossCells(List<InfiniteCellData> cells, AEKey key) {
        BigInteger total = BigInteger.ZERO;
        for (InfiniteCellData data : cells) {
            BigInteger amt = data.amount(key);
            if (amt.signum() > 0) {
                total = total.add(amt);
            }
        }
        return total;
    }
}
