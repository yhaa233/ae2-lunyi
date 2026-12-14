package com.dianzhong.lunyi.compat.ae2;

import appeng.api.config.Actionable;
import appeng.api.features.GridLinkables;
import appeng.api.features.IGridLinkableHandler;
import appeng.api.networking.GridHelper;
import appeng.api.networking.IGrid;
import appeng.api.networking.IInWorldGridNodeHost;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.blockentity.networking.WirelessAccessPointBlockEntity;
import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.item.GoldenScepterItem;
import com.dianzhong.lunyi.item.MultiblockBuilderItem;
import com.dianzhong.lunyi.item.BuilderMaterials;
import com.dianzhong.lunyi.registry.ModItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

/**
 * 「世界权柄」的 AE2 无线连接点原生绑定与跨维度入库实现。
 * <p>
 * 仅在确认 AE2 已加载时经由 {@link Ae2Compat} 调用。
 */
final class Ae2ScepterLink {
    private static final IGridLinkableHandler LINKABLE_HANDLER = new IGridLinkableHandler() {
        @Override
        public boolean canLink(ItemStack stack) {
            return stack.getItem() instanceof MultiblockBuilderItem
                    || ModItems.GOLDEN_SCEPTER.isBound() && stack.is(ModItems.GOLDEN_SCEPTER.get());
        }

        @Override
        public void link(ItemStack stack, GlobalPos pos) {
            if (canLink(stack)) {
                GoldenScepterItem.setAeLinkPos(stack, pos);
            }
        }

        @Override
        public void unlink(ItemStack stack) {
            if (canLink(stack)) {
                GoldenScepterItem.clearAeLinkPos(stack);
            }
        }
    };

    private Ae2ScepterLink() {}

    @Nullable
    static BuilderMaterials.Stock builderStock(ServerPlayer player, GlobalPos link) {
        var point = PrismAeNode.accessPoint(player.serverLevel().getServer(),link);
        var grid = point == null ? null : point.getGrid();
        if (grid == null || !grid.getEnergyService().isNetworkPowered()) return null;
        var storage = grid.getStorageService().getInventory();
        var source = IActionSource.ofPlayer(player);
        return new BuilderMaterials.Stock() {
            public int take(Item item, int count, boolean simulate) {
                if (!point.isActive() || point.getGrid() != grid || !grid.getEnergyService().isNetworkPowered()) return 0;
                return (int)storage.extract(AEItemKey.of(item),count,
                        simulate ? Actionable.SIMULATE : Actionable.MODULATE,source);
            }

            public int putBack(Item item, int count) {
                return (int)storage.insert(AEItemKey.of(item),count,Actionable.MODULATE,source);
            }
        };
    }

    /** 向 AE2 注册「世界权柄」可放入原版 ME 无线访问点进行绑定。 */
    static void registerGridLinkable() {
        if (ModItems.PRISM_BUILDER.isBound()) GridLinkables.register(ModItems.PRISM_BUILDER.get(), LINKABLE_HANDLER);
        if (ModItems.MULTIBLOCK_BUILDER.isBound()) GridLinkables.register(ModItems.MULTIBLOCK_BUILDER.get(), LINKABLE_HANDLER);
        if (ModItems.GOLDEN_SCEPTER.isBound()) {
            GridLinkables.register(ModItems.GOLDEN_SCEPTER.get(), LINKABLE_HANDLER);
            ae2lunyi.LOGGER.info("Registered Authority of the World with AE2 GridLinkables");
        }
    }

    /** 潜行右键 AE2 原版无线访问点时直接绑定。 */
    static boolean tryBindBlock(Level level, BlockPos pos, ItemStack stack) {
        if (!LINKABLE_HANDLER.canLink(stack)) return false;
        BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof appeng.api.implementations.blockentities.IWirelessAccessPoint)) {
            return false;
        }
        if (!level.isClientSide()) {
            GoldenScepterItem.setAeLinkPos(stack, GlobalPos.of(level.dimension(), pos.immutable()));
        }
        return true;
    }

    /**
     * 将物品跨维度无线写入已绑定的 AE2 网络，返回成功写入的数量（剩余部分由调用方安全回退，绝不吞物品）。
     */
    static int insertToLinkedNetwork(ServerPlayer player, ItemStack scepter, ItemStack drop) {
        if (drop.isEmpty()) return 0;
        long inserted = insertToLinkedNetworkLong(player, scepter, drop, drop.getCount());
        return (int) Math.min(drop.getCount(), Math.max(0L, inserted));
    }

    /**
     * 将聚合运算后的大批量物品一次性跨维度写入已绑定的 AE2 网络，返回成功写入的数量。
     */
    static long insertToLinkedNetworkLong(ServerPlayer player, ItemStack scepter, ItemStack template, long amount) {
        if (template.isEmpty() || amount <= 0L) return 0L;
        GlobalPos linked = GoldenScepterItem.getAeLinkPos(scepter);
        if (linked == null) return 0L;

        IGrid grid = resolveGrid(player.getServer(), linked);
        if (grid == null) return 0L;

        AEItemKey key = AEItemKey.of(template);
        if (key == null) return 0L;

        long inserted = grid.getStorageService().getInventory().insert(
                key, amount, Actionable.MODULATE, IActionSource.ofPlayer(player));
        return Math.min(amount, Math.max(0L, inserted));
    }

    /**
     * 原子化从「世界权柄」绑定的 AE2 终端网络批量扣除物品（用于破坏权能回溯挖掘）。
     * 先对全部需求执行 {@link Actionable#SIMULATE} 校验；全部满足后再执行 {@link Actionable#MODULATE}，
     * 如扣除中途发生并发不足则自动全额回滚已扣除的物品，保证绝不丢物品、不半扣。
     */
    static Ae2Compat.LinkedExtractResult extractBatchFromLinkedNetwork(
            ServerPlayer player, ItemStack scepter, java.util.List<Ae2Compat.ItemRequirement> requirements) {
        GlobalPos linked = GoldenScepterItem.getAeLinkPos(scepter);
        if (linked == null) {
            return Ae2Compat.LinkedExtractResult.unbound();
        }
        IGrid grid = resolveGrid(player.getServer(), linked);
        if (grid == null || !grid.getEnergyService().isNetworkPowered()) {
            return Ae2Compat.LinkedExtractResult.offline();
        }
        if (requirements == null || requirements.isEmpty()) {
            return Ae2Compat.LinkedExtractResult.success();
        }

        var storage = grid.getStorageService().getInventory();
        var source = IActionSource.ofPlayer(player);

        // 将相同 AEItemKey 合并计数，防止重复条目在 simulate 阶段重复计入同一份库存
        var merged = new java.util.LinkedHashMap<AEItemKey, Long>();
        var templates = new java.util.HashMap<AEItemKey, ItemStack>();
        for (var req : requirements) {
            if (req == null || req.template().isEmpty() || req.amount() <= 0L) continue;
            AEItemKey key = AEItemKey.of(req.template());
            if (key == null) continue;
            merged.merge(key, req.amount(), Long::sum);
            templates.putIfAbsent(key, req.template());
        }
        if (merged.isEmpty()) {
            return Ae2Compat.LinkedExtractResult.success();
        }

        // 第一阶段：全量模拟扣除校验
        for (var entry : merged.entrySet()) {
            long needed = entry.getValue();
            long sim = storage.extract(entry.getKey(), needed, Actionable.SIMULATE, source);
            if (sim < needed) {
                return Ae2Compat.LinkedExtractResult.insufficient(templates.get(entry.getKey()), needed - sim);
            }
        }

        // 第二阶段：实际扣除，如发生并发短缺则全额退回
        var deducted = new java.util.ArrayList<java.util.Map.Entry<AEItemKey, Long>>(merged.size());
        for (var entry : merged.entrySet()) {
            long needed = entry.getValue();
            long got = storage.extract(entry.getKey(), needed, Actionable.MODULATE, source);
            if (got > 0L) {
                deducted.add(java.util.Map.entry(entry.getKey(), got));
            }
            if (got < needed) {
                for (var prev : deducted) {
                    storage.insert(prev.getKey(), prev.getValue(), Actionable.MODULATE, source);
                }
                return Ae2Compat.LinkedExtractResult.insufficient(templates.get(entry.getKey()), needed - got);
            }
        }
        return Ae2Compat.LinkedExtractResult.success();
    }

    @Nullable
    private static IGrid resolveGrid(@Nullable MinecraftServer server, GlobalPos linked) {
        if (server == null) return null;
        ServerLevel targetLevel = server.getLevel(linked.dimension());
        if (targetLevel == null || !targetLevel.isLoaded(linked.pos())) {
            return null;
        }
        BlockEntity be = targetLevel.getBlockEntity(linked.pos());
        if (be instanceof WirelessAccessPointBlockEntity wap) {
            return wap.getGrid();
        }
        IInWorldGridNodeHost host = GridHelper.getNodeHost(targetLevel, linked.pos());
        if (host != null) {
            var node = host.getGridNode(null);
            if (node != null && node.getGrid() != null) {
                return node.getGrid();
            }
            for (var dir : net.minecraft.core.Direction.values()) {
                var dirNode = host.getGridNode(dir);
                if (dirNode != null && dirNode.getGrid() != null) {
                    return dirNode.getGrid();
                }
            }
        }
        return null;
    }
}
