package com.dianzhong.lunyi.compat.ae2;

import appeng.api.AECapabilities;
import appeng.api.config.Actionable;
import appeng.api.networking.GridHelper;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IGridNodeListener;
import appeng.api.networking.IInWorldGridNodeHost;
import appeng.api.networking.IManagedGridNode;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.util.AECableType;
import com.dianzhong.lunyi.block.AstralProjectorBlock;
import com.dianzhong.lunyi.block.HolographicCoreBlock;
import com.dianzhong.lunyi.registry.ModBlocks;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.fluids.FluidStack;
import org.jetbrains.annotations.Nullable;

/**
 * 全息矩阵核心的 AE2 网格节点宿主。
 * <p>
 * 仅在所属星渊仪多方块结构成型（{@link HolographicCoreBlock#INTEGRATED} 为 {@code true}）时才对外暴露
 * {@link AECapabilities#IN_WORLD_GRID_NODE_HOST} 并建立网格节点；未成型时无法接入任何 AE2 线缆或网络。
 */
public final class HolographicCoreAeNode implements IInWorldGridNodeHost, SplitCraftingJobs.Host {
    private static final IGridNodeListener<HolographicCoreAeNode> LISTENER = new IGridNodeListener<>() {
        @Override
        public void onSaveChanges(HolographicCoreAeNode nodeOwner, IGridNode node) {
            nodeOwner.owner.setChanged();
        }
    };

    private final HolographicCoreBlock.Core owner;
    private final SplitCraftingJobs splitJobs = new SplitCraftingJobs(this);
    private IManagedGridNode mainNode;
    private boolean nodeInitialized;
    private CompoundTag savedNodeTag = new CompoundTag();
    @Nullable
    private Player pendingOwner;

    HolographicCoreAeNode(HolographicCoreBlock.Core owner) {
        this.owner = owner;
        this.mainNode = createManagedNode();
    }

    private IManagedGridNode createManagedNode() {
        IManagedGridNode node = GridHelper.createManagedNode(this, LISTENER)
                .setInWorldNode(true)
                .setExposedOnSides(EnumSet.allOf(Direction.class))
                .setIdlePowerUsage(0.0)
                .setFlags()
                .setVisualRepresentation(ModBlocks.HOLOGRAPHIC_CORE_ITEM.get())
                .setTagName("holographic_core_node")
                .addService(ICraftingProvider.class, new AstralCraftingProvider(this));
        if (!this.savedNodeTag.isEmpty()) {
            node.loadFromNBT(this.savedNodeTag);
        }
        if (this.pendingOwner != null) {
            node.setOwningPlayer(this.pendingOwner);
        }
        return node;
    }

    static void registerCapabilities(IEventBus modEventBus) {
        modEventBus.addListener((RegisterCapabilitiesEvent event) ->
                event.registerBlockEntity(
                        AECapabilities.IN_WORLD_GRID_NODE_HOST,
                        ModBlocks.HOLOGRAPHIC_CORE_BE.get(),
                        (core, unused) -> core.isIntegrated()
                                && core.aeNodeBridge() instanceof HolographicCoreAeNode node
                                ? node : null));
    }

    HolographicCoreBlock.Core owner() {
        return this.owner;
    }

    public SplitCraftingJobs splitJobs() {
        return this.splitJobs;
    }

    public boolean isPrimaryCore() {
        AstralProjectorBlock.Projector projector = this.owner.findProjector();
        return projector != null && projector.isPrimaryCore(this.owner.getBlockPos());
    }

    public boolean isIntegrated() {
        return this.owner.isIntegrated();
    }

    @Override
    public BlockPos pos() {
        return this.owner.getBlockPos();
    }

    @Nullable
    @Override
    public Level level() {
        return this.owner.getLevel();
    }

    @Override
    public void markHostDirty() {
        this.owner.setChanged();
    }

    @Override
    public int coProcessors() {
        return Integer.MAX_VALUE;
    }

    @Override
    public Component jobName(long id) {
        return Component.translatable("gui.ae2_lunyi.astral_job", id);
    }

    void scheduleInit() {
        if (!isIntegrated()) {
            return;
        }
        GridHelper.onFirstTick(this.owner, core -> {
            if (core.isRemoved() || core.getLevel() == null || core.getLevel().isClientSide() || !core.isIntegrated()) {
                return;
            }
            if (core.aeNodeBridge() instanceof HolographicCoreAeNode node) {
                node.ensureCreated(core.getLevel());
            }
        });
    }

    /**
     * 确保已成型的核心拥有可用的 AE2 网格节点。
     * AE2 的 {@link IManagedGridNode} 是一次性的，调用过 {@code create()} 后再 {@code destroy()} 无法原地复用，
     * 多方块解体再重成型时必须重建新的 {@link IManagedGridNode} 实例。
     */
    void ensureCreated(Level level) {
        if (level == null || level.isClientSide() || this.owner.isRemoved() || !isIntegrated()) {
            return;
        }
        if (this.mainNode.isReady()) {
            return;
        }
        if (this.nodeInitialized) {
            this.mainNode = createManagedNode();
            this.nodeInitialized = false;
        }
        level.invalidateCapabilities(this.owner.getBlockPos());
        this.nodeInitialized = true;
        this.mainNode.create(level, this.owner.getBlockPos());
        this.splitJobs.restore();
        level.updateNeighborsAt(this.owner.getBlockPos(), this.owner.getBlockState().getBlock());
        requestPatternsUpdate();
    }

    void onIntegratedChanged(boolean integrated) {
        Level level = this.owner.getLevel();
        if (level == null || level.isClientSide()) {
            return;
        }
        if (integrated) {
            ensureCreated(level);
        } else {
            this.splitJobs.breakJobs();
            destroy();
            level.invalidateCapabilities(this.owner.getBlockPos());
            level.updateNeighborsAt(this.owner.getBlockPos(), this.owner.getBlockState().getBlock());
        }
    }

    void breakSplitJobs() {
        this.splitJobs.breakJobs();
    }

    void requestPatternsUpdate() {
        if (isIntegrated() && this.mainNode.isReady()) {
            ICraftingProvider.requestUpdate(this.mainNode);
        }
    }

    void destroy() {
        if (this.mainNode.isReady()) {
            this.savedNodeTag = new CompoundTag();
            this.mainNode.saveToNBT(this.savedNodeTag);
        }
        this.mainNode.destroy();
    }

    void setOwner(Player player) {
        this.pendingOwner = player;
        if (!this.nodeInitialized) {
            this.mainNode.setOwningPlayer(player);
        }
    }

    void saveToNbt(CompoundTag tag) {
        saveToNbt(tag, null);
    }

    void saveToNbt(CompoundTag tag, @Nullable HolderLookup.Provider registries) {
        if (this.mainNode.isReady()) {
            this.mainNode.saveToNBT(tag);
        } else if (this.savedNodeTag.contains("holographic_core_node")) {
            tag.put("holographic_core_node", this.savedNodeTag.get("holographic_core_node").copy());
        }
        if (registries != null) {
            this.splitJobs.save(tag, registries);
        }
    }

    void loadFromNbt(CompoundTag tag) {
        this.savedNodeTag = tag.copy();
        this.splitJobs.load(tag);
        if (!this.nodeInitialized) {
            this.mainNode.loadFromNBT(tag);
        }
    }

    /** 采集当前全息矩阵核心在 AE2 网络中的实时连接状态。 */
    Ae2Compat.HolographicCoreNetworkSnapshot snapshot() {
        if (!isIntegrated()) {
            return Ae2Compat.HolographicCoreNetworkSnapshot.unformed();
        }
        IGridNode node = this.mainNode.getNode();
        if (node == null) {
            return Ae2Compat.HolographicCoreNetworkSnapshot.disconnected();
        }
        int sideMask = 0;
        for (Direction side : node.getConnectedSides()) {
            sideMask |= 1 << side.get3DDataValue();
        }
        int connections = Math.min(Short.MAX_VALUE, node.getConnections().size());
        IGrid grid = node.getGrid();
        int gridNodes = grid == null ? 0 : Math.min(Short.MAX_VALUE, grid.size());
        boolean linked = hasExternalNetwork(grid);
        if (!linked) {
            return new Ae2Compat.HolographicCoreNetworkSnapshot(
                    Ae2Compat.HolographicCoreNetworkSnapshot.STATUS_DISCONNECTED,
                    sideMask,
                    connections,
                    gridNodes,
                    -1,
                    0);
        }

        int status;
        if (!node.hasGridBooted()) {
            status = Ae2Compat.HolographicCoreNetworkSnapshot.STATUS_BOOTING;
        } else if (!node.isPowered()) {
            status = Ae2Compat.HolographicCoreNetworkSnapshot.STATUS_NO_POWER;
        } else {
            status = Ae2Compat.HolographicCoreNetworkSnapshot.STATUS_ONLINE;
        }

        int energyPercent = -1;
        var energy = grid.getEnergyService();
        if (energy != null) {
            double max = energy.getMaxStoredPower();
            if (max > 0.0) {
                double ratio = Math.max(0.0, Math.min(1.0, energy.getStoredPower() / max));
                energyPercent = (int) Math.round(ratio * 100.0);
            } else if (energy.isNetworkPowered()) {
                energyPercent = 100;
            }
        }

        int cpuCount = 0;
        var crafting = grid.getCraftingService();
        if (crafting != null) {
            cpuCount = Math.min(Short.MAX_VALUE, crafting.getCpus().size());
        }
        return new Ae2Compat.HolographicCoreNetworkSnapshot(
                status, sideMask, connections, gridNodes, energyPercent, cpuCount);
    }

    /** 只有网格中存在星渊仪内部节点（全息矩阵核心与星渊仪样板仓）以外的 AE2 线缆或设备时，才视为已接入外部 ME 网络。 */
    static boolean hasExternalNetwork(@Nullable IGrid grid) {
        if (grid == null) {
            return false;
        }
        for (IGridNode member : grid.getNodes()) {
            Object owner = member.getOwner();
            if (!(owner instanceof HolographicCoreAeNode) && !(owner instanceof AstralPatternContainer)) {
                return true;
            }
        }
        return false;
    }

    /** 优先选择在线的主核心来保存和执行拆分任务。 */
    @Nullable
    public static HolographicCoreAeNode activeJobHost(IGrid grid) {
        HolographicCoreAeNode chosen = null;
        for (var core : grid.getActiveMachines(HolographicCoreAeNode.class)) {
            if (!core.isIntegrated()) continue;
            var node = core.getActionableNode();
            if (node == null || !node.isActive()) continue;
            if (core.isPrimaryCore()) return core;
            if (chosen == null) chosen = core;
        }
        return chosen;
    }

    /** 检查该 AE2 网络中是否存在已成型的星渊仪全息矩阵核心。 */
    public static boolean hasActiveAstralCore(@Nullable IGrid grid) {
        if (grid == null) {
            return false;
        }
        for (HolographicCoreAeNode node : grid.getMachines(HolographicCoreAeNode.class)) {
            if (node.isIntegrated()) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    public static Level levelOfAstralCore(@Nullable IGrid grid) {
        if (grid == null) {
            return null;
        }
        for (HolographicCoreAeNode node : grid.getMachines(HolographicCoreAeNode.class)) {
            if (node.isIntegrated() && node.owner.getLevel() != null) {
                return node.owner.getLevel();
            }
        }
        return null;
    }

    /** 检查该核心当前是否已成型、联网且供电在线。 */
    boolean isOnlineAndPowered() {
        if (!isIntegrated()) {
            return false;
        }
        IGridNode node = this.mainNode.getNode();
        if (node == null || !node.hasGridBooted() || !node.isPowered()) {
            return false;
        }
        return hasExternalNetwork(node.getGrid());
    }

    /** 将物品写入当前核心接入的 ME 网络（未在线或无电时返回 0）。 */
    long insertItemToNetwork(ItemStack template, long amount) {
        return insertItemToNetwork(template, amount, false);
    }

    /** 将物品写入或模拟写入当前核心接入的 ME 网络（未在线或无电时返回 0）。 */
    long insertItemToNetwork(ItemStack template, long amount, boolean simulate) {
        if (template == null || template.isEmpty() || amount <= 0L || !isOnlineAndPowered()) {
            return 0L;
        }
        IGridNode node = this.mainNode.getNode();
        if (node == null || node.getGrid() == null) {
            return 0L;
        }
        AEItemKey key = AEItemKey.of(template);
        if (key == null) {
            return 0L;
        }
        return node.getGrid().getStorageService().getInventory()
                .insert(key, amount, simulate ? Actionable.SIMULATE : Actionable.MODULATE, IActionSource.ofMachine(this));
    }

    /** 将流体写入当前核心接入的 ME 网络（未在线或无电时返回 0）。 */
    long insertFluidToNetwork(FluidStack template, long amount) {
        if (template == null || template.isEmpty() || amount <= 0L || !isOnlineAndPowered()) {
            return 0L;
        }
        IGridNode node = this.mainNode.getNode();
        if (node == null || node.getGrid() == null) {
            return 0L;
        }
        AEFluidKey key = AEFluidKey.of(template);
        if (key == null) {
            return 0L;
        }
        return node.getGrid().getStorageService().getInventory()
                .insert(key, amount, Actionable.MODULATE, IActionSource.ofMachine(this));
    }

    /** 从当前核心接入的 ME 网络提取指定物品（用于研究材料提交与空蜜蜂笼提取）。 */
    long extractItemFromNetwork(Item item, long amount) {
        if (item == null || amount <= 0L || !isOnlineAndPowered()) {
            return 0L;
        }
        IGridNode node = this.mainNode.getNode();
        if (node == null || node.getGrid() == null) {
            return 0L;
        }
        AEItemKey key = AEItemKey.of(item);
        return node.getGrid().getStorageService().getInventory()
                .extract(key, amount, Actionable.MODULATE, IActionSource.ofMachine(this));
    }

    @Nullable
    @Override
    public IGridNode getGridNode(Direction dir) {
        return isIntegrated() ? this.mainNode.getNode() : null;
    }

    @Override
    public AECableType getCableConnectionType(Direction dir) {
        return isIntegrated() ? AECableType.SMART : AECableType.NONE;
    }

    @Nullable
    @Override
    public IGridNode getActionableNode() {
        return isIntegrated() ? this.mainNode.getNode() : null;
    }
}
