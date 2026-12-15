package com.dianzhong.lunyi.compat.ae2;

import appeng.api.AECapabilities;
import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.config.PowerUnit;
import appeng.api.implementations.blockentities.IWirelessAccessPoint;
import appeng.api.networking.GridHelper;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IInWorldGridNodeHost;
import appeng.api.networking.IManagedGridNode;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.util.AECableType;
import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.block.PrismCharge;
import com.dianzhong.lunyi.block.PrismCoreBlock;
import com.dianzhong.lunyi.block.PrismPartBlock;
import com.dianzhong.lunyi.registry.ModBlocks;
import java.util.EnumSet;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;

/**
 * 星霓穹仪主核心与底座 ME 端口的双重网格节点宿主：
 * <ul>
 *   <li>主方块（{@link PrismCoreBlock}）六面直接暴露 {@link AECapabilities#IN_WORLD_GRID_NODE_HOST}，
 *       可直接接 AE2 线缆、频率卡或世界权柄无线连网，不再局限于用搭建器绑定；</li>
 *   <li>结构成型后同时激活底座 ME 端口（{@code below(16)}），并与主方块节点通过内部虚拟连线互通。</li>
 * </ul>
 */
final class PrismAeNode implements PrismCharge.Network, IInWorldGridNodeHost, IActionHost {
    private final PrismCoreBlock.Core core;
    private IManagedGridNode coreNode;
    private boolean coreCreated;
    private boolean coreScheduled;
    private IManagedGridNode portNode;
    private boolean portCreated;
    private IGridConnection internalBridge;
    private IGrid grid;
    private IActionHost source;

    private final IInWorldGridNodeHost portHost = new IInWorldGridNodeHost() {
        @Override public IGridNode getGridNode(Direction side) {
            return portNode != null ? portNode.getNode() : null;
        }

        @Override public AECableType getCableConnectionType(Direction side) {
            return AECableType.SMART;
        }
    };

    static void registerCapabilities(IEventBus bus) {
        bus.addListener((RegisterCapabilitiesEvent event) -> {
            event.registerBlockEntity(AECapabilities.IN_WORLD_GRID_NODE_HOST, ModBlocks.PRISM_CORE_BE.get(),
                    (core, side) -> core.ensureNetwork() instanceof PrismAeNode host ? host : null);
            event.registerBlock(AECapabilities.IN_WORLD_GRID_NODE_HOST, (level, pos, state, be, context) -> {
                if (state.getValue(PrismPartBlock.PORT) != 1) return null;
                var core = PrismPartBlock.controller(level, pos, state);
                return core != null && core.ensureNetwork() instanceof PrismAeNode host ? host.portHost : null;
            }, ModBlocks.PRISM_PART.get());
            event.registerBlock(Capabilities.EnergyStorage.BLOCK, (level, pos, state, be, side) -> {
                if (state.getValue(PrismPartBlock.PORT) != 2 || side != null && side != Direction.DOWN) return null;
                var core = PrismPartBlock.controller(level, pos, state);
                return core == null ? null : core.charge();
            }, ModBlocks.PRISM_PART.get());
        });
    }

    PrismAeNode(PrismCoreBlock.Core core) {
        this.core = core;
    }

    private IManagedGridNode createCoreNode() {
        return GridHelper.createManagedNode(this, (owner, n) -> owner.core.setChanged())
                .setInWorldNode(true)
                .setExposedOnSides(EnumSet.allOf(Direction.class))
                .setIdlePowerUsage(0)
                .setFlags()
                .setVisualRepresentation(ModBlocks.PRISM_CORE_ITEM.get());
    }

    private IManagedGridNode createPortNode() {
        return GridHelper.createManagedNode(this, (owner, n) -> owner.core.setChanged())
                .setInWorldNode(true)
                .setExposedOnSides(EnumSet.of(Direction.DOWN))
                .setIdlePowerUsage(0)
                .setFlags()
                .setVisualRepresentation(ModBlocks.PRISM_CORE_ITEM.get());
    }

    @Override
    public void connectCore() {
        if (coreCreated || coreScheduled || core.isRemoved()) return;
        var level = core.getLevel();
        if (level == null || level.isClientSide()) return;
        coreScheduled = true;
        GridHelper.onFirstTick(core, c -> {
            coreScheduled = false;
            if (!c.isRemoved() && c.network() == this) {
                ensureCoreCreated();
            }
        });
    }

    private void ensureCoreCreated() {
        if (coreCreated || core.isRemoved()) return;
        var level = core.getLevel();
        if (level == null || level.isClientSide()) return;
        var pos = core.getBlockPos();
        if (coreNode == null) {
            coreNode = createCoreNode();
        }
        level.invalidateCapabilities(pos);
        coreNode.create(level, pos);
        coreCreated = true;
        level.updateNeighborsAt(pos, ModBlocks.PRISM_CORE.get());
    }

    @Override
    public void connect() {
        ensureCoreCreated();
        var level = core.getLevel();
        if (level == null || level.isClientSide() || core.isRemoved()) return;
        if (!portCreated) {
            var port = core.getBlockPos().below(16);
            if (portNode == null) {
                portNode = createPortNode();
            }
            level.invalidateCapabilities(port);
            portNode.create(level, port);
            portCreated = true;
            level.updateNeighborsAt(port, ModBlocks.PRISM_PART.get());
        }
        ensureInternalBridge();
    }

    private void ensureInternalBridge() {
        IGridNode cNode = coreNode != null ? coreNode.getNode() : null;
        IGridNode pNode = portNode != null ? portNode.getNode() : null;
        if (cNode == null || pNode == null || cNode == pNode) return;
        if (internalBridge != null && hasLiveConnection(cNode, internalBridge)) return;
        for (IGridConnection conn : cNode.getConnections()) {
            if (conn.getOtherSide(cNode) == pNode) {
                internalBridge = conn;
                return;
            }
        }
        try {
            internalBridge = GridHelper.createConnection(cNode, pNode);
        } catch (IllegalStateException ignored) {
            // 已存在连接时忽略
        }
    }

    private static boolean hasLiveConnection(IGridNode node, IGridConnection connection) {
        for (IGridConnection existing : node.getConnections()) {
            if (existing == connection) return true;
        }
        return false;
    }

    @Override
    public void disconnectPorts() {
        destroyInternalBridge();
        if (portNode != null) {
            portNode.destroy();
            portNode = null;
        }
        portCreated = false;
    }

    @Override
    public void destroy() {
        disconnectPorts();
        if (coreNode != null) {
            coreNode.destroy();
            coreNode = null;
        }
        coreCreated = false;
        coreScheduled = false;
    }

    private void destroyInternalBridge() {
        if (internalBridge != null) {
            IGridNode cNode = coreNode != null ? coreNode.getNode() : null;
            if (cNode != null && hasLiveConnection(cNode, internalBridge) && !internalBridge.isInWorld()) {
                internalBridge.destroy();
            }
            internalBridge = null;
        }
    }

    @Override public IGridNode getGridNode(Direction side) {
        return coreNode != null ? coreNode.getNode() : null;
    }

    @Override public IGridNode getActionableNode() {
        if (coreNode != null && coreNode.getNode() != null) return coreNode.getNode();
        return portNode != null ? portNode.getNode() : null;
    }

    @Override public AECableType getCableConnectionType(Direction side) { return AECableType.SMART; }

    static IWirelessAccessPoint accessPoint(MinecraftServer server, GlobalPos wireless) {
        var target = server.getLevel(wireless.dimension());
        if (target == null || !target.isLoaded(wireless.pos())) return null;
        return target.getBlockEntity(wireless.pos()) instanceof IWirelessAccessPoint point && point.isActive()
                ? point : null;
    }

    private boolean resolveFromNode(IManagedGridNode managed) {
        if (managed == null || !managed.isActive()) return false;
        IGridNode n = managed.getNode();
        if (n == null || n.getConnections().isEmpty()) return false;
        IGrid nodeGrid = managed.getGrid();
        if (nodeGrid == null || !nodeGrid.getEnergyService().isNetworkPowered()) return false;
        grid = nodeGrid;
        source = this;
        return true;
    }

    @Override
    public boolean online(GlobalPos wireless) {
        grid = null;
        source = null;
        if (wireless != null && core.getLevel() instanceof ServerLevel serverLevel) {
            var point = accessPoint(serverLevel.getServer(), wireless);
            if (point != null && point.getGrid() != null && point.getGrid().getEnergyService().isNetworkPowered()) {
                grid = point.getGrid();
                source = point;
                return true;
            }
        }
        if (resolveFromNode(coreNode)) {
            return true;
        }
        return resolveFromNode(portNode);
    }

    // AppliedFlux is optional and supplies FE as a storage key rather than AE grid power.
    private static final class Flux {
        static final AEKey FE = resolve();
        private static AEKey resolve() {
            if (!ModList.get().isLoaded("appflux")) return null;
            try {
                var key = Class.forName("com.glodblock.github.appflux.common.me.key.FluxKey");
                var type = Class.forName("com.glodblock.github.appflux.common.me.key.type.EnergyType");
                return (AEKey)key.getMethod("of",type).invoke(null,type.getField("FE").get(null));
            } catch (ReflectiveOperationException | LinkageError | ClassCastException e) {
                ae2lunyi.LOGGER.warn("AppliedFlux FE key unavailable for prism charging",e);
                return null;
            }
        }
    }

    @Override public long extractFe(long limit) {
        if (limit <= 0) return 0;
        var level = core.getLevel();
        var input = core.getBlockPos().below(17).east(3);
        var battery = level.isLoaded(input) ? level.getCapability(Capabilities.EnergyStorage.BLOCK,input,Direction.UP) : null;
        if (battery != null && battery.canExtract()) {
            int fe = battery.extractEnergy((int)limit,false);
            if (fe > 0) return fe;
        }
        return Flux.FE == null ? 0 : grid.getStorageService().getInventory().extract(
                Flux.FE,limit,Actionable.MODULATE,IActionSource.ofMachine(source));
    }

    @Override public double extractAeAsFe(double limit) {
        return draw(grid,limit);
    }

    @Override public long insertItem(Item item, long count, boolean simulate) {
        if (item == null || count <= 0L || grid == null || source == null) return 0L;
        if (!grid.getEnergyService().isNetworkPowered()) return 0L;
        AEItemKey key = AEItemKey.of(item);
        return grid.getStorageService().getInventory().insert(
                key, count, simulate ? Actionable.SIMULATE : Actionable.MODULATE, IActionSource.ofMachine(source));
    }

    static double draw(IGrid grid,double limit) {
        double ae = PowerUnit.FE.convertTo(PowerUnit.AE,limit);
        if (!(ae > 0) || !Double.isFinite(ae)) return 0;
        double consumed = grid.getEnergyService().extractAEPower(ae,Actionable.MODULATE,PowerMultiplier.ONE);
        return consumed >= ae ? limit : PowerUnit.AE.convertTo(PowerUnit.FE,consumed);
    }
}
