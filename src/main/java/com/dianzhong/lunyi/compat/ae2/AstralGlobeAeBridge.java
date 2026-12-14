package com.dianzhong.lunyi.compat.ae2;

import appeng.api.networking.GridHelper;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IGridNodeListener;
import appeng.api.networking.IManagedGridNode;
import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.block.AstralProjectorBlock;
import com.dianzhong.lunyi.block.HolographicCoreBlock;
import com.dianzhong.lunyi.registry.ModBlocks;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * 星渊仪成型后的内部 AE2 网络广播桥。
 * <p>
 * 星渊仪四个窗口共有 8 个全息矩阵核心（每个窗口 2 块）。多方块成型时，
 * 通过 AE2 虚拟 {@link IGridConnection} 将全部核心以及唯一的 {@link AstralPatternContainer} 节点并入同一张 ME 网络，
 * 任意一个核心接入线缆后，其余核心与样板管理终端入口自动共享该网络；解体、拆毁或区块卸载时自动断开并销毁虚拟节点。
 */
final class AstralGlobeAeBridge {
    private static final IGridNodeListener<AstralPatternContainer> PATTERN_LISTENER = new IGridNodeListener<>() {
        @Override
        public void onSaveChanges(AstralPatternContainer nodeOwner, IGridNode node) {
            nodeOwner.projector().setChanged();
        }
    };

    @Nullable
    private final AstralProjectorBlock.Projector projector;
    private final List<IGridConnection> links = new ArrayList<>();
    @Nullable
    private AstralPatternContainer patternContainer;
    @Nullable
    private IManagedGridNode patternNode;

    AstralGlobeAeBridge(@Nullable AstralProjectorBlock.Projector projector) {
        this.projector = projector;
    }

    void sync(Level level, List<BlockPos> corePositions) {
        pruneDeadLinks();
        if (level.isClientSide() || corePositions.isEmpty()) {
            return;
        }

        List<IGridNode> readyNodes = new ArrayList<>(corePositions.size());
        IGridNode preferredHub = null;
        for (BlockPos pos : corePositions) {
            if (!level.isLoaded(pos)) {
                continue;
            }
            if (!(level.getBlockEntity(pos) instanceof HolographicCoreBlock.Core core)) {
                continue;
            }
            if (!(core.aeNodeBridge() instanceof HolographicCoreAeNode aeNode)) {
                continue;
            }
            if (core.isIntegrated()) {
                aeNode.ensureCreated(level);
            }
            IGridNode node = aeNode.getActionableNode();
            if (node == null || node.getGrid() == null) {
                continue;
            }
            readyNodes.add(node);
            if (preferredHub == null && HolographicCoreAeNode.hasExternalNetwork(node.getGrid())) {
                preferredHub = node;
            }
        }

        if (readyNodes.isEmpty()) {
            return;
        }
        IGridNode hub = preferredHub != null ? preferredHub : readyNodes.get(0);
        for (IGridNode peer : readyNodes) {
            if (peer == hub || peer.getGrid() == hub.getGrid() || areDirectlyConnected(hub, peer)) {
                continue;
            }
            try {
                IGridConnection connection = GridHelper.createConnection(hub, peer);
                this.links.add(connection);
            } catch (RuntimeException ex) {
                ae2lunyi.LOGGER.warn("Skipping virtual AE2 link between holographic cores", ex);
            }
        }

        IGridNode patternRaw = ensurePatternNode(level);
        if (patternRaw != null && patternRaw.getGrid() != hub.getGrid() && !areDirectlyConnected(hub, patternRaw)) {
            try {
                IGridConnection connection = GridHelper.createConnection(hub, patternRaw);
                this.links.add(connection);
            } catch (RuntimeException ex) {
                ae2lunyi.LOGGER.warn("Skipping virtual AE2 link for astral pattern container", ex);
            }
        }
    }

    @Nullable
    private IGridNode ensurePatternNode(Level level) {
        if (this.projector == null || this.projector.isRemoved() || !(level instanceof ServerLevel)) {
            return null;
        }
        if (this.patternNode != null && this.patternNode.isReady()) {
            return this.patternNode.getNode();
        }
        AstralPatternContainer container = new AstralPatternContainer(this.projector);
        IManagedGridNode managed = GridHelper.createManagedNode(container, PATTERN_LISTENER)
                .setInWorldNode(false)
                .setIdlePowerUsage(0.0)
                .setFlags()
                .setVisualRepresentation(ModBlocks.ASTRAL_PROJECTOR_ITEM.get())
                .setTagName("astral_pattern_container");
        container.setNode(managed);
        managed.create(level, this.projector.getBlockPos());
        this.patternContainer = container;
        this.patternNode = managed;
        return managed.getNode();
    }

    @Nullable
    AstralPatternContainer patternContainer() {
        return this.patternContainer;
    }

    void disconnectAll() {
        for (IGridConnection connection : this.links) {
            destroySafely(connection);
        }
        this.links.clear();
        if (this.patternNode != null) {
            try {
                this.patternNode.destroy();
            } catch (RuntimeException ex) {
                ae2lunyi.LOGGER.debug("Ignoring already-destroyed astral pattern container node", ex);
            }
            this.patternNode = null;
        }
        this.patternContainer = null;
    }

    private void pruneDeadLinks() {
        Iterator<IGridConnection> it = this.links.iterator();
        while (it.hasNext()) {
            IGridConnection connection = it.next();
            IGridNode a = connection.a();
            IGridNode b = connection.b();
            if (a == null || b == null || a.getGrid() == null || b.getGrid() == null
                    || !a.getConnections().contains(connection)) {
                it.remove();
            }
        }
    }

    private static boolean areDirectlyConnected(IGridNode a, IGridNode b) {
        for (IGridConnection connection : a.getConnections()) {
            if (connection.getOtherSide(a) == b) {
                return true;
            }
        }
        return false;
    }

    private static void destroySafely(IGridConnection connection) {
        try {
            IGridNode a = connection.a();
            if (a != null && a.getGrid() != null && a.getConnections().contains(connection)) {
                connection.destroy();
            }
        } catch (RuntimeException ex) {
            ae2lunyi.LOGGER.debug("Ignoring already-destroyed virtual AE2 link", ex);
        }
    }
}
