package com.dianzhong.lunyi.compat.ae2;

import appeng.api.implementations.blockentities.IWirelessAccessPoint;
import appeng.api.networking.GridHelper;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IInWorldGridNodeHost;
import appeng.api.networking.events.GridChannelRequirementChanged;
import appeng.api.networking.security.IActionHost;
import appeng.api.parts.IPart;
import appeng.api.parts.IPartHost;
import appeng.api.parts.IPartItem;
import appeng.blockentity.networking.ControllerBlockEntity;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;

/**
 * 「世界权柄」AE2 远程无线连接管理器：
 * <ul>
 *   <li>玩家放置任意支持 AE2 的方块/线缆部件时，自动远程桥接至权杖绑定的 ME 无线访问点；</li>
 *   <li>关闭自动连接后，可在工具模式下潜行右键指定方块手动建立远程连接；</li>
 *   <li>所有通过本管理器连接的节点配合 {@code ScepterGridNodeChannelMixin} 完全无视 AE2 频道上限，
 *       且在区块重载与重启后自动恢复。</li>
 * </ul>
 */
public final class ScepterAeWirelessLinks {
    /** Jade / WTHIT / TOP 服务端同步标记：该设备当前通过「世界权柄」无线连接。 */
    public static final String TAG_JADE_SCEPTER_LINKED = "ae2LunyiScepterLinked";

    private static final int AUTO_CONNECT_MAX_TICKS = 20;
    private static final int HEARTBEAT_INTERVAL_TICKS = 20;

    /** 被「世界权柄」远程托管、免除 AE2 频道需求的网格节点集合（按对象标识判等）。 */
    private static final Set<IGridNode> CHANNEL_FREE_NODES =
            Collections.newSetFromMap(new IdentityHashMap<>());

    private static final Map<GlobalPos, LiveLink> LIVE_LINKS = new HashMap<>();
    private static final Map<GlobalPos, PendingAutoLink> PENDING_AUTO = new LinkedHashMap<>();
    private static final Set<GlobalPos> PENDING_RECONCILE = new LinkedHashSet<>();

    private static boolean eventsRegistered;
    private static int heartbeatTicks;

    private static final class LiveLink {
        final GlobalPos accessPoint;
        final List<IGridConnection> connections = new ArrayList<>();
        final Set<IGridNode> nodes = Collections.newSetFromMap(new IdentityHashMap<>());

        LiveLink(GlobalPos accessPoint) {
            this.accessPoint = accessPoint;
        }
    }

    private static final class PendingAutoLink {
        final GlobalPos targetPos;
        final GlobalPos accessPoint;
        @Nullable final UUID playerUuid;
        int ticksRemaining;

        PendingAutoLink(GlobalPos targetPos, GlobalPos accessPoint, @Nullable UUID playerUuid, int ticksRemaining) {
            this.targetPos = targetPos;
            this.accessPoint = accessPoint;
            this.playerUuid = playerUuid;
            this.ticksRemaining = ticksRemaining;
        }
    }

    private ScepterAeWirelessLinks() {}

    public static boolean isChannelFree(@Nullable IGridNode node) {
        return node != null && CHANNEL_FREE_NODES.contains(node);
    }

    /** 判断指定方块实体当前是否正由「世界权柄」远程无线连接。 */
    public static boolean isBlockEntityScepterLinked(@Nullable BlockEntity be) {
        if (be == null) return false;
        if (be instanceof IActionHost actionHost && isChannelFree(actionHost.getActionableNode())) {
            return true;
        }
        if (be instanceof IInWorldGridNodeHost host) {
            if (isChannelFree(host.getGridNode(null))) return true;
            for (Direction dir : Direction.values()) {
                if (isChannelFree(host.getGridNode(dir))) return true;
            }
        }
        if (be.getLevel() instanceof ServerLevel level) {
            GlobalPos targetPos = GlobalPos.of(level.dimension(), be.getBlockPos().immutable());
            LiveLink live = LIVE_LINKS.get(targetPos);
            if (live != null && !live.nodes.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /** 判断指定 AE2 线缆部件当前是否正由「世界权柄」远程无线连接。 */
    public static boolean isPartScepterLinked(@Nullable IPart part) {
        return part != null && isChannelFree(part.getGridNode());
    }

    /** 在 Jade / WTHIT / TOP 的“设备在线”行右侧追加“ (由权柄连接)”标注。 */
    public static MutableComponent appendScepterLinkedBadge(MutableComponent baseLine) {
        return baseLine.append(Component.literal(" "))
                .append(Component.translatable("gui.ae2_lunyi.jade.scepter_linked")
                        .withStyle(ChatFormatting.GOLD));
    }

    public static void onNodeDestroyed(@Nullable IGridNode node) {
        if (node != null) {
            CHANNEL_FREE_NODES.remove(node);
        }
    }

    static void markChannelFree(IGridNode node) {
        if (node != null) {
            CHANNEL_FREE_NODES.add(node);
        }
    }

    static void unmarkChannelFree(IGridNode node) {
        if (node == null) return;
        if (CHANNEL_FREE_NODES.remove(node)) {
            IGrid grid = node.getGrid();
            if (grid != null) {
                grid.postEvent(new GridChannelRequirementChanged(node));
            }
        }
    }

    static void registerEvents(IEventBus forgeBus) {
        if (eventsRegistered) return;
        eventsRegistered = true;
        forgeBus.addListener(ScepterAeWirelessLinks::onServerTickPost);
        forgeBus.addListener(ScepterAeWirelessLinks::onChunkLoad);
        forgeBus.addListener(ScepterAeWirelessLinks::onBlockBreak);
    }

    static void clearAll() {
        for (LiveLink link : LIVE_LINKS.values()) {
            teardownLink(link);
        }
        LIVE_LINKS.clear();
        PENDING_AUTO.clear();
        PENDING_RECONCILE.clear();
        CHANNEL_FREE_NODES.clear();
        heartbeatTicks = 0;
    }

    static boolean isAePartItem(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() instanceof IPartItem<?>;
    }

    static void queueAutoConnect(@Nullable ServerPlayer player, ServerLevel level, BlockPos pos, GlobalPos accessPoint) {
        GlobalPos targetPos = GlobalPos.of(level.dimension(), pos.immutable());
        if (targetPos.equals(accessPoint)) return;
        PENDING_AUTO.put(targetPos, new PendingAutoLink(
                targetPos, accessPoint, player != null ? player.getUUID() : null, AUTO_CONNECT_MAX_TICKS));
    }

    /** 清理指定坐标的无线连线记录（供空间权能收纳、破坏权能挖掘等直接修改区块的操作调用）。 */
    static void removeLinkAt(ServerLevel level, BlockPos pos) {
        MinecraftServer server = level.getServer();
        var dim = level.dimension();
        if (server == null || dim == null || server.overworld() == null) return;
        GlobalPos target = GlobalPos.of(dim, pos.immutable());
        PENDING_AUTO.remove(target);
        PENDING_RECONCILE.remove(target);

        ScepterAeWirelessData data = ScepterAeWirelessData.get(server);
        if (data.removeLink(target) != null) {
            LiveLink live = LIVE_LINKS.remove(target);
            if (live != null) {
                teardownLink(live);
            }
        }
    }

    static Ae2Compat.ManualConnectResult manualConnect(ServerPlayer player,
                                                       ServerLevel level,
                                                       BlockPos pos,
                                                       @Nullable Direction face,
                                                       GlobalPos accessPoint) {
        GlobalPos targetPos = GlobalPos.of(level.dimension(), pos.immutable());
        if (targetPos.equals(accessPoint)) {
            return Ae2Compat.ManualConnectResult.SELF_LINK;
        }
        if (!isPotentialAeHost(level, pos)) {
            return Ae2Compat.ManualConnectResult.NOT_AE_BLOCK;
        }
        MinecraftServer server = level.getServer();
        ConnectOutcome outcome = tryEstablishLink(server, targetPos, accessPoint, true);
        if (outcome == ConnectOutcome.NOT_READY) {
            // 部分 AE2 方块在首 tick 尚未初始化节点时排入短时队列，并同步返回连接结果
            PENDING_AUTO.put(targetPos, new PendingAutoLink(targetPos, accessPoint, player.getUUID(), AUTO_CONNECT_MAX_TICKS));
            return Ae2Compat.ManualConnectResult.CONNECTED;
        }
        return switch (outcome) {
            case CONNECTED -> Ae2Compat.ManualConnectResult.CONNECTED;
            case ALREADY_CONNECTED -> Ae2Compat.ManualConnectResult.ALREADY_CONNECTED;
            case NOT_AE_BLOCK -> Ae2Compat.ManualConnectResult.NOT_AE_BLOCK;
            case LINK_OFFLINE -> Ae2Compat.ManualConnectResult.LINK_OFFLINE;
            case CONTROLLER_CONFLICT -> Ae2Compat.ManualConnectResult.CONTROLLER_CONFLICT;
            case SELF_LINK -> Ae2Compat.ManualConnectResult.SELF_LINK;
            case NOT_READY -> Ae2Compat.ManualConnectResult.NOT_AE_BLOCK;
        };
    }

    private enum ConnectOutcome {
        CONNECTED,
        ALREADY_CONNECTED,
        NOT_AE_BLOCK,
        NOT_READY,
        LINK_OFFLINE,
        CONTROLLER_CONFLICT,
        SELF_LINK
    }

    private static void onServerTickPost(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        processPendingAuto(server);
        processPendingReconcile(server);
        heartbeatTicks++;
        if (heartbeatTicks >= HEARTBEAT_INTERVAL_TICKS) {
            heartbeatTicks = 0;
            reconcileLoadedLinks(server);
        }
    }

    private static void onChunkLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        MinecraftServer server = level.getServer();
        var dim = level.dimension();
        if (server == null || dim == null || server.overworld() == null) return;
        ScepterAeWirelessData data = ScepterAeWirelessData.get(server);
        if (data.size() == 0) return;

        ChunkPos loadedChunk = event.getChunk().getPos();
        for (var entry : data.getAllLinks().entrySet()) {
            GlobalPos target = entry.getKey();
            GlobalPos ap = entry.getValue();
            boolean targetInChunk = target.dimension().equals(dim)
                    && (target.pos().getX() >> 4) == loadedChunk.x
                    && (target.pos().getZ() >> 4) == loadedChunk.z;
            boolean apInChunk = ap.dimension().equals(dim)
                    && (ap.pos().getX() >> 4) == loadedChunk.x
                    && (ap.pos().getZ() >> 4) == loadedChunk.z;
            if (targetInChunk || apInChunk) {
                PENDING_RECONCILE.add(target);
            }
        }
    }

    private static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (event.isCanceled() || !(event.getLevel() instanceof ServerLevel level)) return;
        MinecraftServer server = level.getServer();
        var dim = level.dimension();
        if (server == null || dim == null || server.overworld() == null) return;
        GlobalPos broken = GlobalPos.of(dim, event.getPos().immutable());
        PENDING_AUTO.remove(broken);
        PENDING_RECONCILE.remove(broken);

        ScepterAeWirelessData data = ScepterAeWirelessData.get(server);
        if (data.removeLink(broken) != null) {
            LiveLink live = LIVE_LINKS.remove(broken);
            if (live != null) {
                teardownLink(live);
            }
        }

        // 若被破坏的是作为源头的无线访问点，断开并清理所有指向它的无线连线
        List<GlobalPos> affectedTargets = null;
        for (var entry : data.getAllLinks().entrySet()) {
            if (entry.getValue().equals(broken)) {
                if (affectedTargets == null) affectedTargets = new ArrayList<>();
                affectedTargets.add(entry.getKey());
            }
        }
        if (affectedTargets != null) {
            for (GlobalPos target : affectedTargets) {
                data.removeLink(target);
                LiveLink live = LIVE_LINKS.remove(target);
                if (live != null) {
                    teardownLink(live);
                }
            }
        }
    }

    private static void processPendingAuto(MinecraftServer server) {
        if (PENDING_AUTO.isEmpty()) return;
        Iterator<Map.Entry<GlobalPos, PendingAutoLink>> it = PENDING_AUTO.entrySet().iterator();
        while (it.hasNext()) {
            PendingAutoLink pending = it.next().getValue();
            ConnectOutcome outcome = tryEstablishLink(server, pending.targetPos, pending.accessPoint, false);
            if (outcome == ConnectOutcome.CONNECTED) {
                notifyAutoConnected(server, pending);
                it.remove();
            } else if (outcome == ConnectOutcome.ALREADY_CONNECTED
                    || outcome == ConnectOutcome.NOT_AE_BLOCK
                    || outcome == ConnectOutcome.SELF_LINK
                    || outcome == ConnectOutcome.CONTROLLER_CONFLICT) {
                it.remove();
            } else {
                pending.ticksRemaining--;
                if (pending.ticksRemaining <= 0) {
                    it.remove();
                }
            }
        }
    }

    private static void notifyAutoConnected(MinecraftServer server, PendingAutoLink pending) {
        if (pending.playerUuid == null) return;
        ServerPlayer player = server.getPlayerList().getPlayer(pending.playerUuid);
        ServerLevel level = server.getLevel(pending.targetPos.dimension());
        if (player == null || level == null || !level.isLoaded(pending.targetPos.pos())) return;
        Component blockName = level.getBlockState(pending.targetPos.pos()).getBlock().getName();
        level.playSound(null, pending.targetPos.pos(), SoundEvents.AMETHYST_BLOCK_CHIME,
                SoundSource.BLOCKS, 0.45F, 1.45F);
        player.displayClientMessage(
                Component.translatable("message.ae2_lunyi.scepter.ae_auto_connected", blockName)
                        .withStyle(ChatFormatting.AQUA),
                true);
    }

    private static void processPendingReconcile(MinecraftServer server) {
        if (PENDING_RECONCILE.isEmpty()) return;
        ScepterAeWirelessData data = ScepterAeWirelessData.get(server);
        List<GlobalPos> batch = new ArrayList<>(PENDING_RECONCILE);
        PENDING_RECONCILE.clear();
        for (GlobalPos target : batch) {
            GlobalPos ap = data.getAccessPoint(target);
            if (ap == null) continue;
            ConnectOutcome outcome = tryEstablishLink(server, target, ap, false);
            if (outcome == ConnectOutcome.NOT_READY) {
                // 等待 chunk 内 BlockEntity 首 tick 完成节点初始化
                PENDING_AUTO.putIfAbsent(target, new PendingAutoLink(target, ap, null, 10));
            }
        }
    }

    private static void reconcileLoadedLinks(MinecraftServer server) {
        ScepterAeWirelessData data = ScepterAeWirelessData.get(server);
        if (data.size() == 0) return;

        List<GlobalPos> staleTargets = null;
        List<Map.Entry<GlobalPos, GlobalPos>> snapshot = new ArrayList<>(data.getAllLinks().entrySet());
        for (var entry : snapshot) {
            GlobalPos targetPos = entry.getKey();
            GlobalPos apPos = entry.getValue();

            ServerLevel targetLevel = server.getLevel(targetPos.dimension());
            ServerLevel apLevel = server.getLevel(apPos.dimension());
            boolean targetLoaded = targetLevel != null && targetLevel.isLoaded(targetPos.pos());
            boolean apLoaded = apLevel != null && apLevel.isLoaded(apPos.pos());

            if (targetLoaded && !isPotentialAeHost(targetLevel, targetPos.pos())) {
                if (staleTargets == null) staleTargets = new ArrayList<>();
                staleTargets.add(targetPos);
                continue;
            }
            if (apLoaded && !(apLevel.getBlockEntity(apPos.pos()) instanceof IWirelessAccessPoint)) {
                if (staleTargets == null) staleTargets = new ArrayList<>();
                staleTargets.add(targetPos);
                continue;
            }
            if (!targetLoaded || !apLoaded) {
                continue;
            }

            LiveLink live = LIVE_LINKS.get(targetPos);
            IGridNode apNode = resolveAccessPointNode(server, apPos);
            List<IGridNode> targetNodes = collectTargetNodes(targetLevel, targetPos.pos());
            if (apNode == null || targetNodes.isEmpty()) {
                continue;
            }
            if (live == null || !isLiveLinkHealthy(live, apPos, apNode, targetNodes)) {
                tryEstablishLink(server, targetPos, apPos, false);
            }
        }

        if (staleTargets != null) {
            for (GlobalPos target : staleTargets) {
                data.removeLink(target);
                LiveLink live = LIVE_LINKS.remove(target);
                if (live != null) {
                    teardownLink(live);
                }
            }
        }
    }

    private static ConnectOutcome tryEstablishLink(MinecraftServer server,
                                                   GlobalPos targetPos,
                                                   GlobalPos apPos,
                                                   boolean persist) {
        if (targetPos.equals(apPos)) {
            return ConnectOutcome.SELF_LINK;
        }
        ServerLevel targetLevel = server.getLevel(targetPos.dimension());
        if (targetLevel == null || !targetLevel.isLoaded(targetPos.pos())) {
            return ConnectOutcome.NOT_READY;
        }

        List<IGridNode> targetNodes = collectTargetNodes(targetLevel, targetPos.pos());
        if (targetNodes.isEmpty()) {
            return isPotentialAeHost(targetLevel, targetPos.pos())
                    ? ConnectOutcome.NOT_READY
                    : ConnectOutcome.NOT_AE_BLOCK;
        }

        IGridNode apNode = resolveAccessPointNode(server, apPos);
        if (apNode == null) {
            return ConnectOutcome.LINK_OFFLINE;
        }

        for (IGridNode node : targetNodes) {
            if (node == apNode) {
                return ConnectOutcome.SELF_LINK;
            }
            if (hasControllerConflict(apNode, node)) {
                return ConnectOutcome.CONTROLLER_CONFLICT;
            }
        }

        LiveLink existing = LIVE_LINKS.get(targetPos);
        if (existing != null && isLiveLinkHealthy(existing, apPos, apNode, targetNodes)) {
            for (IGridNode node : targetNodes) {
                markChannelFree(node);
            }
            if (persist) {
                ScepterAeWirelessData.get(server).putLink(targetPos, apPos);
            }
            return ConnectOutcome.ALREADY_CONNECTED;
        }

        if (existing != null) {
            LIVE_LINKS.remove(targetPos);
            teardownLink(existing);
        }

        LiveLink created = new LiveLink(apPos);
        for (IGridNode node : targetNodes) {
            markChannelFree(node);
            created.nodes.add(node);
        }

        // 为目标方块的每个连通分量建立至少一条直达无线访问点的虚拟连线
        for (IGridNode node : targetNodes) {
            IGridConnection existingConn = findDirectConnection(apNode, node);
            if (existingConn != null) {
                if (!existingConn.isInWorld()) {
                    created.connections.add(existingConn);
                }
                refreshNodeChannelRequirement(node);
                continue;
            }
            boolean needBridge = created.connections.isEmpty()
                    || node.getGrid() == null
                    || node.getGrid() != apNode.getGrid();
            if (needBridge) {
                try {
                    IGridConnection conn = GridHelper.createConnection(apNode, node);
                    created.connections.add(conn);
                } catch (IllegalStateException ignored) {
                    // 并发或已存在同对连接时跳过
                }
            }
            refreshNodeChannelRequirement(node);
        }

        LIVE_LINKS.put(targetPos, created);
        ScepterAeWirelessData.get(server).putLink(targetPos, apPos);
        return ConnectOutcome.CONNECTED;
    }

    private static void refreshNodeChannelRequirement(IGridNode node) {
        IGrid grid = node.getGrid();
        if (grid != null) {
            grid.postEvent(new GridChannelRequirementChanged(node));
        }
    }

    private static boolean isLiveLinkHealthy(LiveLink live,
                                             GlobalPos expectedAp,
                                             IGridNode apNode,
                                             List<IGridNode> currentNodes) {
        if (!live.accessPoint.equals(expectedAp)) return false;
        if (currentNodes.isEmpty()) return false;
        for (IGridNode node : currentNodes) {
            if (!live.nodes.contains(node) || !CHANNEL_FREE_NODES.contains(node)) {
                return false;
            }
            if (node.getGrid() == null || apNode.getGrid() == null || node.getGrid() != apNode.getGrid()) {
                return false;
            }
        }
        // 至少保持一条指向访问点的活跃连线（虚拟桥或物理直连）
        for (IGridConnection conn : live.connections) {
            if (hasLiveConnection(apNode, conn)) {
                return true;
            }
        }
        for (IGridNode node : currentNodes) {
            if (findDirectConnection(apNode, node) != null) {
                return true;
            }
        }
        return false;
    }

    private static void teardownLink(LiveLink link) {
        for (IGridConnection conn : link.connections) {
            try {
                if (!conn.isInWorld() && isConnectionStillAttached(conn)) {
                    conn.destroy();
                }
            } catch (RuntimeException ignored) {
                // 节点已销毁时忽略
            }
        }
        link.connections.clear();
        for (IGridNode node : link.nodes) {
            unmarkChannelFree(node);
        }
        link.nodes.clear();
    }

    private static boolean isConnectionStillAttached(IGridConnection conn) {
        IGridNode a = conn.a();
        return a != null && hasLiveConnection(a, conn);
    }

    private static boolean hasLiveConnection(IGridNode node, IGridConnection conn) {
        for (IGridConnection existing : node.getConnections()) {
            if (existing == conn) return true;
        }
        return false;
    }

    @Nullable
    private static IGridConnection findDirectConnection(IGridNode a, IGridNode b) {
        for (IGridConnection existing : a.getConnections()) {
            if (existing.getOtherSide(a) == b) {
                return existing;
            }
        }
        return null;
    }

    static boolean hasControllerConflict(IGridNode apNode, IGridNode targetNode) {
        if (targetNode.getOwner() instanceof ControllerBlockEntity) {
            return true;
        }
        IGrid apGrid = apNode.getGrid();
        IGrid targetGrid = targetNode.getGrid();
        if (apGrid == null || targetGrid == null || apGrid == targetGrid) {
            return false;
        }
        return hasController(apGrid) && hasController(targetGrid);
    }

    private static boolean hasController(IGrid grid) {
        return grid.getMachineNodes(ControllerBlockEntity.class).iterator().hasNext();
    }

    static boolean isPotentialAeHost(Level level, BlockPos pos) {
        if (GridHelper.getNodeHost(level, pos) != null) {
            return true;
        }
        BlockEntity be = level.getBlockEntity(pos);
        return be instanceof IInWorldGridNodeHost
                || be instanceof IPartHost
                || be instanceof IActionHost;
    }

    static List<IGridNode> collectTargetNodes(ServerLevel level, BlockPos pos) {
        Set<IGridNode> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        List<IGridNode> result = new ArrayList<>();

        IInWorldGridNodeHost host = GridHelper.getNodeHost(level, pos);
        if (host != null) {
            addHostNodes(host, seen, result);
        }

        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof IInWorldGridNodeHost beHost && beHost != host) {
            addHostNodes(beHost, seen, result);
        }
        if (be instanceof IPartHost partHost) {
            addPartNode(partHost.getPart(null), seen, result);
            for (Direction dir : Direction.values()) {
                addPartNode(partHost.getPart(dir), seen, result);
            }
        }
        if (be instanceof IActionHost actionHost) {
            addNode(actionHost.getActionableNode(), seen, result);
        }
        return result;
    }

    private static void addHostNodes(IInWorldGridNodeHost host, Set<IGridNode> seen, List<IGridNode> out) {
        addNode(host.getGridNode(null), seen, out);
        for (Direction dir : Direction.values()) {
            addNode(host.getGridNode(dir), seen, out);
        }
    }

    private static void addPartNode(@Nullable IPart part, Set<IGridNode> seen, List<IGridNode> out) {
        if (part != null) {
            addNode(part.getGridNode(), seen, out);
        }
    }

    private static void addNode(@Nullable IGridNode node, Set<IGridNode> seen, List<IGridNode> out) {
        if (node != null && seen.add(node)) {
            out.add(node);
        }
    }

    @Nullable
    static IGridNode resolveAccessPointNode(MinecraftServer server, GlobalPos apPos) {
        ServerLevel apLevel = server.getLevel(apPos.dimension());
        if (apLevel == null || !apLevel.isLoaded(apPos.pos())) {
            return null;
        }
        BlockEntity be = apLevel.getBlockEntity(apPos.pos());
        if (!(be instanceof IWirelessAccessPoint wap)) {
            return null;
        }
        IGridNode node = wap.getActionableNode();
        if (node != null) {
            return node;
        }
        IInWorldGridNodeHost host = GridHelper.getNodeHost(apLevel, apPos.pos());
        if (host != null) {
            IGridNode center = host.getGridNode(null);
            if (center != null) return center;
            for (Direction dir : Direction.values()) {
                IGridNode sideNode = host.getGridNode(dir);
                if (sideNode != null) return sideNode;
            }
        }
        return null;
    }
}
