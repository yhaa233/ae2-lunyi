package com.dianzhong.lunyi.item;

import com.dianzhong.lunyi.ae2lunyi;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

/**
 * 连锁挖掘（默认按住 {@code ~} 键触发，默认大小 64，可在 L+C 界面调整）：
 * <ul>
 *   <li>26 邻域广度优先（面相邻优先于棱/角相邻）搜索相连的同种方块；</li>
 *   <li>通过 {@code ServerPlayerGameMode#destroyBlock} 挖掘连锁方块，原生兼容时运、精准、自动熔炼、
 *       权柄掉落直入背包/AE、领地保护及普通工具耐久；</li>
 *   <li>未路由进背包/AE 的世界掉落物会自动聚拢至起始挖掘位置，避免卡墙分散；</li>
 *   <li>同时兼容暮初/权柄的基岩/末地传送门框架瞬破与 Alt+左键 NBT 强挖。</li>
 * </ul>
 */
@EventBusSubscriber(modid = ae2lunyi.MODID)
public final class VeinMining {
    public static final int DEFAULT_MAX_BLOCKS = 64;
    public static final int MIN_MAX_BLOCKS = 1;
    public static final int MAX_MAX_BLOCKS = 2048;
    public static final int MAX_SEARCH_RADIUS = 32;

    private static final int[][] NEIGHBOR_OFFSETS = buildSortedNeighborOffsets();

    private record PlayerState(boolean active, int maxBlocks) {}

    private record ActiveContext(BlockPos originPos) {}

    private static final Map<UUID, PlayerState> PLAYER_STATES = new ConcurrentHashMap<>();
    private static final Map<UUID, ActiveContext> ACTIVE_CONTEXTS = new ConcurrentHashMap<>();

    private VeinMining() {}

    private static int[][] buildSortedNeighborOffsets() {
        List<int[]> list = new ArrayList<>(26);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dy == 0 && dz == 0) continue;
                    list.add(new int[]{dx, dy, dz});
                }
            }
        }
        // 面相邻 (距离1) 优先于 棱相邻 (距离2) 优先于 角相邻 (距离3)
        list.sort(Comparator.comparingInt(o -> Math.abs(o[0]) + Math.abs(o[1]) + Math.abs(o[2])));
        return list.toArray(new int[0][]);
    }

    public static int clampMaxBlocks(int value) {
        return Math.max(MIN_MAX_BLOCKS, Math.min(MAX_MAX_BLOCKS, value));
    }

    public static void setPlayerState(UUID playerId, boolean active, int maxBlocks) {
        if (playerId == null) return;
        PLAYER_STATES.put(playerId, new PlayerState(active, clampMaxBlocks(maxBlocks)));
    }

    public static void clearPlayerState(UUID playerId) {
        if (playerId == null) return;
        PLAYER_STATES.remove(playerId);
        ACTIVE_CONTEXTS.remove(playerId);
    }

    public static boolean isActive(UUID playerId) {
        PlayerState state = playerId != null ? PLAYER_STATES.get(playerId) : null;
        return state != null && state.active();
    }

    public static int getMaxBlocks(UUID playerId) {
        PlayerState state = playerId != null ? PLAYER_STATES.get(playerId) : null;
        return state != null ? state.maxBlocks() : DEFAULT_MAX_BLOCKS;
    }

    public static boolean isChainMining(UUID playerId) {
        return playerId != null && ACTIVE_CONTEXTS.containsKey(playerId);
    }

    public static boolean matchesBlock(BlockState originState, BlockState candidate) {
        if (originState == null || candidate == null || originState.isAir() || candidate.isAir()) {
            return false;
        }
        return candidate.getBlock() == originState.getBlock();
    }

    /**
     * 从 {@code origin} 出发按 26 邻域 BFS 收集相连同种方块（不含起始方块本身，最多返回 {@code maxBlocks - 1} 个）。
     */
    public static List<BlockPos> collectConnected(Level level, BlockPos origin, BlockState originState,
                                                  int maxBlocks, Predicate<BlockPos> extraCheck) {
        int clamped = clampMaxBlocks(maxBlocks);
        if (level == null || origin == null || originState == null || originState.isAir() || clamped <= 1) {
            return List.of();
        }
        return bfs(level, origin.immutable(), originState, clamped - 1, false, extraCheck);
    }

    /**
     * 供客户端预览高亮使用：返回包含起始方块在内的相连同种方块列表（最多 {@code maxBlocks} 个）。
     */
    public static List<BlockPos> collectPreview(Level level, BlockPos origin, BlockState originState,
                                                int maxBlocks, Predicate<BlockPos> extraCheck) {
        int clamped = clampMaxBlocks(maxBlocks);
        if (level == null || origin == null || originState == null || originState.isAir()) {
            return List.of();
        }
        BlockPos start = origin.immutable();
        if (clamped <= 1) {
            return List.of(start);
        }
        return bfs(level, start, originState, clamped, true, extraCheck);
    }

    private static List<BlockPos> bfs(Level level, BlockPos origin, BlockState originState,
                                      int limit, boolean includeOrigin, Predicate<BlockPos> extraCheck) {
        List<BlockPos> results = new ArrayList<>(Math.min(limit, 128));
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        Set<BlockPos> visited = new HashSet<>();

        visited.add(origin);
        queue.add(origin);
        if (includeOrigin) {
            results.add(origin);
            if (results.size() >= limit) {
                return results;
            }
        }

        int ox = origin.getX();
        int oy = origin.getY();
        int oz = origin.getZ();

        while (!queue.isEmpty() && results.size() < limit) {
            BlockPos current = queue.poll();
            for (int[] offset : NEIGHBOR_OFFSETS) {
                int nx = current.getX() + offset[0];
                int ny = current.getY() + offset[1];
                int nz = current.getZ() + offset[2];
                if (Math.abs(nx - ox) > MAX_SEARCH_RADIUS
                        || Math.abs(ny - oy) > MAX_SEARCH_RADIUS
                        || Math.abs(nz - oz) > MAX_SEARCH_RADIUS) {
                    continue;
                }
                BlockPos next = new BlockPos(nx, ny, nz);
                if (!visited.add(next)) continue;
                if (!level.isLoaded(next)) continue;
                BlockState candidate = level.getBlockState(next);
                if (!matchesBlock(originState, candidate)) continue;
                if (extraCheck != null && !extraCheck.test(next)) continue;

                results.add(next);
                queue.add(next);
                if (results.size() >= limit) {
                    break;
                }
            }
        }
        return results;
    }

    @SubscribeEvent
    static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() != null) {
            clearPlayerState(event.getEntity().getUUID());
        }
    }

    /** 普通挖掘触发连锁：按住连锁键破坏方块时同步连锁破坏相连的同种方块。 */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (event.isCanceled()) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!(event.getPlayer() instanceof ServerPlayer player)) return;
        if (player.isFakePlayer() || player.isSpectator()) return;

        UUID playerId = player.getUUID();
        if (playerId == null || ACTIVE_CONTEXTS.containsKey(playerId)) return;

        PlayerState state = PLAYER_STATES.get(playerId);
        if (state == null || !state.active() || state.maxBlocks() <= 1) return;

        BlockPos origin = event.getPos().immutable();
        BlockState originState = event.getState();
        if (originState == null || originState.isAir()) return;

        boolean creative = player.isCreative();
        if (!creative && originState.getDestroySpeed(level, origin) < 0.0F) {
            return;
        }
        boolean requireHarvest = !creative && originState.requiresCorrectToolForDrops();
        if (requireHarvest && !originState.canHarvestBlock(level, origin, player)) {
            return;
        }

        List<BlockPos> targets = collectConnected(level, origin, originState, state.maxBlocks(), pos -> {
            BlockState candidate = level.getBlockState(pos);
            if (!creative && candidate.getDestroySpeed(level, pos) < 0.0F) {
                return false;
            }
            return !requireHarvest || candidate.canHarvestBlock(level, pos, player);
        });
        if (targets.isEmpty()) return;

        ItemStack initialTool = player.getMainHandItem();
        boolean hadTool = !initialTool.isEmpty();
        Item toolItem = initialTool.getItem();

        ACTIVE_CONTEXTS.put(playerId, new ActiveContext(origin));
        try {
            for (BlockPos target : targets) {
                if (!level.isLoaded(target)) continue;
                BlockState curState = level.getBlockState(target);
                if (!matchesBlock(originState, curState)) continue;

                if (!creative) {
                    ItemStack held = player.getMainHandItem();
                    if (hadTool && (held.isEmpty() || !held.is(toolItem))) {
                        break;
                    }
                    if (held.isDamageableItem() && held.getMaxDamage() - held.getDamageValue() <= 1) {
                        break;
                    }
                    if (curState.getDestroySpeed(level, target) < 0.0F) {
                        continue;
                    }
                    if (requireHarvest && !curState.canHarvestBlock(level, target, player)) {
                        continue;
                    }
                }
                player.gameMode.destroyBlock(target);
            }
        } finally {
            ACTIVE_CONTEXTS.remove(playerId);
        }
    }

    /** 连锁挖掘期间，将未路由进背包/AE 的剩余世界掉落物聚拢至起始挖掘点。 */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void onBlockDrops(BlockDropsEvent event) {
        if (!(event.getBreaker() instanceof ServerPlayer player)) return;
        UUID playerId = player.getUUID();
        if (playerId == null) return;
        ActiveContext ctx = ACTIVE_CONTEXTS.get(playerId);
        if (ctx == null || event.getPos().equals(ctx.originPos())) return;

        double ox = ctx.originPos().getX() + 0.5D;
        double oy = ctx.originPos().getY() + 0.5D;
        double oz = ctx.originPos().getZ() + 0.5D;
        for (ItemEntity entity : event.getDrops()) {
            entity.setPos(ox, oy, oz);
            entity.setDeltaMovement(0.0D, 0.1D, 0.0D);
        }
    }

    /**
     * 暮初 / 世界权柄对基岩与末地传送门框架的瞬破连锁支持。
     */
    public static int chainSpecialInstantBreak(ServerPlayer player, ServerLevel level,
                                               BlockPos origin, BlockState originState,
                                               Consumer<ItemStack> dropConsumer) {
        UUID playerId = player.getUUID();
        if (playerId == null || ACTIVE_CONTEXTS.containsKey(playerId)) return 0;
        PlayerState state = PLAYER_STATES.get(playerId);
        if (state == null || !state.active() || state.maxBlocks() <= 1) return 0;

        List<BlockPos> targets = collectConnected(level, origin, originState, state.maxBlocks(), null);
        if (targets.isEmpty()) return 0;

        int broken = 0;
        ACTIVE_CONTEXTS.put(playerId, new ActiveContext(origin.immutable()));
        try {
            for (BlockPos target : targets) {
                if (!level.isLoaded(target)) continue;
                BlockState cur = level.getBlockState(target);
                if (!matchesBlock(originState, cur)) continue;
                BlockEvent.BreakEvent breakEvent = new BlockEvent.BreakEvent(level, target, cur, player);
                if (NeoForge.EVENT_BUS.post(breakEvent).isCanceled()) continue;

                level.levelEvent(2001, target, Block.getId(cur));
                level.setBlock(target, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                dropConsumer.accept(new ItemStack(cur.getBlock()));
                broken++;
            }
        } finally {
            ACTIVE_CONTEXTS.remove(playerId);
        }
        return broken;
    }

    /**
     * 暮初 / 世界权柄精准采集下 Alt+左键 NBT 强挖的连锁支持。
     */
    public static int chainForceMineWithNbt(ServerPlayer player, ServerLevel level,
                                            BlockPos origin, BlockState originState,
                                            Consumer<ItemStack> dropConsumer) {
        UUID playerId = player.getUUID();
        if (playerId == null || ACTIVE_CONTEXTS.containsKey(playerId)) return 0;
        PlayerState state = PLAYER_STATES.get(playerId);
        if (state == null || !state.active() || state.maxBlocks() <= 1) return 0;

        List<BlockPos> targets = collectConnected(level, origin, originState, state.maxBlocks(), null);
        if (targets.isEmpty()) return 0;

        int broken = 0;
        ACTIVE_CONTEXTS.put(playerId, new ActiveContext(origin.immutable()));
        try {
            for (BlockPos target : targets) {
                if (!level.isLoaded(target)) continue;
                BlockState cur = level.getBlockState(target);
                if (!matchesBlock(originState, cur)) continue;
                Item blockItem = cur.getBlock().asItem();
                if (blockItem == Items.AIR) continue;

                BlockEvent.BreakEvent breakEvent = new BlockEvent.BreakEvent(level, target, cur, player);
                if (NeoForge.EVENT_BUS.post(breakEvent).isCanceled()) continue;

                ItemStack drop = new ItemStack(blockItem);
                BlockEntity be = level.getBlockEntity(target);
                if (be != null) {
                    be.saveToItem(drop, level.registryAccess());
                    level.removeBlockEntity(target);
                }
                level.levelEvent(2001, target, Block.getId(cur));
                level.setBlock(target, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                dropConsumer.accept(drop);
                broken++;
            }
        } finally {
            ACTIVE_CONTEXTS.remove(playerId);
        }
        return broken;
    }
}
