package com.dianzhong.lunyi.compat.ae2;

import appeng.api.AECapabilities;
import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.config.PowerUnit;
import appeng.api.implementations.blockentities.IWirelessAccessPoint;
import appeng.api.networking.GridHelper;
import appeng.api.networking.IGrid;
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

/** The physical grid host sits on the underside of the lens, in the core's own chunk. */
final class PrismAeNode implements PrismCharge.Network, IInWorldGridNodeHost, IActionHost {
    private final PrismCoreBlock.Core core;
    private final IManagedGridNode node;
    private IGrid grid;
    private IActionHost source;

    static void registerCapabilities(IEventBus bus) {
        bus.addListener((RegisterCapabilitiesEvent event) -> {
            event.registerBlock(AECapabilities.IN_WORLD_GRID_NODE_HOST,(level,pos,state,be,context) -> {
                if (state.getValue(PrismPartBlock.PORT) != 1) return null;
                var core = PrismPartBlock.controller(level,pos,state);
                return core != null && core.network() instanceof PrismAeNode host ? host : null;
            },ModBlocks.PRISM_PART.get());
            event.registerBlock(Capabilities.EnergyStorage.BLOCK,(level,pos,state,be,side) -> {
                if (state.getValue(PrismPartBlock.PORT) != 2 || side != null && side != Direction.DOWN) return null;
                var core = PrismPartBlock.controller(level,pos,state);
                return core == null ? null : core.charge();
            },ModBlocks.PRISM_PART.get());
        });
    }

    PrismAeNode(PrismCoreBlock.Core core) {
        this.core = core;
        node = GridHelper.createManagedNode(this,(owner,n) -> owner.core.setChanged())
                .setInWorldNode(true).setExposedOnSides(EnumSet.of(Direction.DOWN))
                .setIdlePowerUsage(0).setFlags().setVisualRepresentation(ModBlocks.PRISM_CORE_ITEM.get());
    }

    @Override public void connect() {
        var level = core.getLevel();
        var port = core.getBlockPos().below(16);
        level.invalidateCapabilities(port);
        node.create(level,port);
        level.updateNeighborsAt(port,ModBlocks.PRISM_PART.get());
    }

    @Override public void destroy() { node.destroy(); }
    @Override public IGridNode getGridNode(Direction side) { return node.getNode(); }
    @Override public IGridNode getActionableNode() { return node.getNode(); }
    @Override public AECableType getCableConnectionType(Direction side) { return AECableType.SMART; }

    static IWirelessAccessPoint accessPoint(MinecraftServer server,GlobalPos wireless) {
        var target = server.getLevel(wireless.dimension());
        if (target == null || !target.isLoaded(wireless.pos())) return null;
        return target.getBlockEntity(wireless.pos()) instanceof IWirelessAccessPoint point && point.isActive()
                ? point : null;
    }

    @Override public boolean online(GlobalPos wireless) {
        grid = null;
        source = null;
        if (wireless != null) {
            var point = accessPoint(((ServerLevel)core.getLevel()).getServer(),wireless);
            if (point == null) return false;
            grid = point.getGrid();
            source = point;
        } else if (node.isActive() && node.getNode() != null && !node.getNode().getConnections().isEmpty()) {
            grid = node.getGrid();
            source = this;
        }
        return grid != null && grid.getEnergyService().isNetworkPowered();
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
