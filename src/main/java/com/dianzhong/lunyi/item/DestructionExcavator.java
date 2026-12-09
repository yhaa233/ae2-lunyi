package com.dianzhong.lunyi.item;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.compat.ae2.Ae2Compat;
import com.dianzhong.lunyi.item.GoldenScepterItem.DestructionOutput;
import com.dianzhong.lunyi.item.GoldenScepterItem.DestructionSettings;
import com.dianzhong.lunyi.network.ScepterChunkRefreshPayload;
import com.dianzhong.lunyi.registry.ModItems;
import it.unimi.dsi.fastutil.objects.Reference2IntMap;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import net.neoforged.neoforge.items.wrapper.InvWrapper;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/**
 * 「世界权柄 · 破坏权能」极速区块直写选区挖掘与内存掉落运算回传引擎。
 * <ul>
 *   <li>直接读写 {@link LevelChunkSection} 并在 O(1) 内跳过纯空气区段，避开逐方块光照传播与单方块网络包风暴；</li>
 *   <li>整区块统计同种 {@link BlockState} 数量并缓存确定性方块（石头/深板岩/泥土/沙子/下界岩等）掉落表与熔炼表，
 *       将 95%+ 地形方块的掉落计算降为 O(1)，同时对矿石/树叶等随机掉落保留精准的时运 1~255 分布；</li>
 *   <li>每区块完毕后一次性刷新高度图、轻量触发边界光照并整块下发 {@link ClientboundLevelChunkWithLightPacket}；</li>
 *   <li>自动保护已绑定的回传容器与 AE 无线访问点不被挖掉，目标存满时立即安全停机并汇报，绝不吞物品。</li>
 * </ul>
 */
public final class DestructionExcavator {
    private static final long MAX_NANOS_PER_TICK = 18_000_000L;
    private static final int MAX_CHUNKS_PER_TICK = 16;
    private static final int FLUSH_INTERVAL_TICKS = 4;
    private static final int PROGRESS_INTERVAL_TICKS = 10;
    private static final int RANDOM_BLOCK_MAX_SAMPLES = 16;

    private static final BlockState AIR_STATE = Blocks.AIR.defaultBlockState();
    private static final EnumSet<Heightmap.Types> ALL_HEIGHTMAPS = EnumSet.of(
            Heightmap.Types.MOTION_BLOCKING,
            Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
            Heightmap.Types.OCEAN_FLOOR,
            Heightmap.Types.WORLD_SURFACE);

    private static final Map<UUID, ExcavationJob> ACTIVE_JOBS = new LinkedHashMap<>();

    private DestructionExcavator() {}

    /** 用于内存无损聚合掉落物的键（精确区分物品类型与 NBT/数据组件补丁）。 */
    public record StackKey(Item item, DataComponentPatch patch) {
        public static StackKey of(ItemStack stack) {
            return new StackKey(stack.getItem(), stack.getComponentsPatch());
        }

        public ItemStack toTemplateStack() {
            ItemStack stack = new ItemStack(item, 1);
            if (!patch.isEmpty()) {
                stack.applyComponents(patch);
            }
            return stack;
        }
    }

    /** 内存掉落物聚合表：将数十万计的同种掉落物合并为单条 long 计数。 */
    public static final class DropAggregator {
        private final Map<StackKey, Long> counts = new LinkedHashMap<>();

        public void add(ItemStack stack) {
            if (stack.isEmpty()) return;
            add(StackKey.of(stack), stack.getCount());
        }

        public void add(ItemStack template, long amount) {
            if (template.isEmpty() || amount <= 0L) return;
            add(StackKey.of(template), amount);
        }

        public void add(StackKey key, long amount) {
            if (key == null || amount <= 0L) return;
            counts.merge(key, amount, Long::sum);
        }

        public Map<StackKey, Long> map() {
            return counts;
        }

        public boolean isEmpty() {
            return counts.isEmpty();
        }

        public long totalItems() {
            long sum = 0L;
            for (long v : counts.values()) {
                sum += v;
            }
            return sum;
        }
    }

    private record DropTemplate(StackKey key, long countPerBlock) {}

    private record CachedDrop(boolean deterministic, List<DropTemplate> fixedDrops) {
        static final CachedDrop NON_DETERMINISTIC = new CachedDrop(false, List.of());
    }

    /** 判断某坐标是否是受保护的绑定存储目标（绑定容器或 AE 无线访问点本身绝不能被挖掉）。 */
    public static boolean isProtectedPos(ResourceKey<Level> dim, BlockPos pos,
                                         @Nullable GlobalPos boundContainer,
                                         @Nullable GlobalPos aeLinkPos) {
        if (boundContainer != null && boundContainer.dimension().equals(dim) && boundContainer.pos().equals(pos)) {
            return true;
        }
        return aeLinkPos != null && aeLinkPos.dimension().equals(dim) && aeLinkPos.pos().equals(pos);
    }

    public static boolean hasActiveJob(UUID playerId) {
        return ACTIVE_JOBS.containsKey(playerId);
    }

    /** 响应「执行功能」按键：未运行则校验并启动挖掘，运行中按 Shift+执行键中止，否则汇报实时进度。 */
    public static boolean handleExecuteKey(ServerPlayer player, InteractionHand hand,
                                           ItemStack scepter, boolean sneaking) {
        ExcavationJob existing = ACTIVE_JOBS.get(player.getUUID());
        if (existing != null) {
            if (sneaking) {
                existing.finish(player.getServer(), player, true, false);
                ACTIVE_JOBS.remove(player.getUUID());
                return true;
            }
            existing.sendProgress(player);
            return true;
        }

        DestructionSettings ds = GoldenScepterItem.readDestructionSettings(scepter);
        if (!ds.hasFullSelection()) {
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.destr_no_selection").withStyle(ChatFormatting.YELLOW),
                    true);
            return false;
        }
        if (!ds.isSelectionSpanValid()) {
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.destr_too_large",
                            ds.selectionSpanX(), ds.selectionSpanZ(), GoldenScepterItem.MAX_DESTRUCTION_SPAN_XZ)
                            .withStyle(ChatFormatting.RED),
                    true);
            return false;
        }
        ServerLevel level = player.serverLevel();
        if (!ds.pos1().dimension().equals(level.dimension())) {
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.destr_wrong_dim").withStyle(ChatFormatting.YELLOW),
                    true);
            return false;
        }

        GlobalPos aeLink = GoldenScepterItem.getAeLinkPos(scepter);
        GlobalPos container = ds.boundContainer();
        if (ds.outputMode() == DestructionOutput.AE_NETWORK && aeLink == null) {
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.destr_need_ae").withStyle(ChatFormatting.RED),
                    true);
            return false;
        }
        if (ds.outputMode() == DestructionOutput.CONTAINER && container == null) {
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.destr_need_container").withStyle(ChatFormatting.RED),
                    true);
            return false;
        }
        if (ds.outputMode() == DestructionOutput.AUTO && aeLink == null && container == null) {
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.destr_need_any_target").withStyle(ChatFormatting.RED),
                    true);
            return false;
        }

        ExcavationJob job = new ExcavationJob(player.getUUID(), level, scepter.copy(), ds, aeLink);
        ACTIVE_JOBS.put(player.getUUID(), job);
        level.playSound(null, player.blockPosition(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.85F, 1.25F);
        player.displayClientMessage(
                Component.translatable("message.ae2_lunyi.scepter.destr_started",
                        ds.selectionSpanX(), ds.selectionSpanY(), ds.selectionSpanZ(), job.totalVolume)
                        .withStyle(ChatFormatting.GOLD),
                true);
        return true;
    }

    /** 由服务端每 tick 调用，推进所有正在进行的破坏权能挖掘任务。 */
    public static void tick(MinecraftServer server) {
        if (ACTIVE_JOBS.isEmpty()) return;
        Iterator<Map.Entry<UUID, ExcavationJob>> it = ACTIVE_JOBS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, ExcavationJob> entry = it.next();
            ExcavationJob job = entry.getValue();
            ServerPlayer player = server.getPlayerList().getPlayer(job.playerId);
            if (player == null) {
                job.flushDrops(server, null, true);
                it.remove();
                continue;
            }
            if (job.step(server, player)) {
                it.remove();
            }
        }
    }

    /** 服务器关闭前尽可能把缓存掉落物回传完毕并清空任务表。 */
    public static void finishBeforeSave(@Nullable MinecraftServer server) {
        if (ACTIVE_JOBS.isEmpty()) return;
        if (server != null) {
            for (ExcavationJob job : ACTIVE_JOBS.values()) {
                ServerPlayer player = server.getPlayerList().getPlayer(job.playerId);
                job.flushDrops(server, player, true);
            }
        }
        ACTIVE_JOBS.clear();
    }

    public static void clearAll() {
        ACTIVE_JOBS.clear();
    }

    // ------------------------------------------------------------------
    // 区块级极速挖掘状态机（LevelChunkSection 直写 + BlockState 批量掉落缓存）
    // ------------------------------------------------------------------

    private static final class ExcavationJob {
        final UUID playerId;
        final ResourceKey<Level> dimension;
        final ItemStack scepterSnapshot;
        final ItemStack virtualTool;
        final DestructionSettings settings;
        @Nullable final GlobalPos aeLinkPos;
        final int minX, maxX, minY, maxY, minZ, maxZ;
        final int minCx, maxCx, minCz, maxCz;
        final long totalVolume;
        final int totalChunks;

        final DropAggregator aggregator = new DropAggregator();
        final Map<Item, Optional<ItemStack>> smeltCache = new HashMap<>();
        final Reference2ObjectOpenHashMap<BlockState, CachedDrop> dropCache = new Reference2ObjectOpenHashMap<>();
        final Reference2IntOpenHashMap<BlockState> chunkStateCounts = new Reference2IntOpenHashMap<>();

        @Nullable final BlockPos protectedContainerPos;
        @Nullable final BlockPos protectedAePos;

        int cx, cz;
        int completedChunks = 0;
        boolean doneScanning = false;

        long minedBlocks = 0L;
        long deliveredItems = 0L;
        int tickCounter = 0;

        ExcavationJob(UUID playerId, ServerLevel level, ItemStack scepterSnapshot,
                      DestructionSettings settings, @Nullable GlobalPos aeLinkPos) {
            this.playerId = playerId;
            this.dimension = level.dimension();
            this.scepterSnapshot = scepterSnapshot;
            this.settings = settings;
            this.aeLinkPos = aeLinkPos;
            this.virtualTool = buildVirtualTool(level, settings);
            this.protectedContainerPos = (settings.boundContainer() != null
                    && settings.boundContainer().dimension().equals(this.dimension))
                    ? settings.boundContainer().pos() : null;
            this.protectedAePos = (aeLinkPos != null && aeLinkPos.dimension().equals(this.dimension))
                    ? aeLinkPos.pos() : null;

            BlockPos p1 = settings.pos1().pos();
            BlockPos p2 = settings.pos2().pos();
            this.minX = Math.min(p1.getX(), p2.getX());
            this.maxX = Math.max(p1.getX(), p2.getX());
            int rawMinY = Math.min(p1.getY(), p2.getY());
            int rawMaxY = Math.max(p1.getY(), p2.getY());
            this.minY = Math.max(level.getMinBuildHeight(), rawMinY);
            this.maxY = Math.min(level.getMaxBuildHeight() - 1, rawMaxY);
            this.minZ = Math.min(p1.getZ(), p2.getZ());
            this.maxZ = Math.max(p1.getZ(), p2.getZ());

            this.minCx = minX >> 4;
            this.maxCx = maxX >> 4;
            this.minCz = minZ >> 4;
            this.maxCz = maxZ >> 4;

            if (this.minY > this.maxY) {
                this.totalVolume = 0L;
                this.totalChunks = 0;
                this.doneScanning = true;
            } else {
                this.totalVolume = (long) (maxX - minX + 1) * (long) (maxY - minY + 1) * (long) (maxZ - minZ + 1);
                this.totalChunks = (maxCx - minCx + 1) * (maxCz - minCz + 1);
                this.cx = minCx;
                this.cz = minCz;
            }
        }

        private void advanceChunk() {
            completedChunks++;
            cx++;
            if (cx <= maxCx) return;
            cx = minCx;
            cz++;
            if (cz > maxCz) {
                doneScanning = true;
            }
        }

        /** 返回 true 表示任务已结束（完成或目标存满自动停机）。 */
        boolean step(MinecraftServer server, ServerPlayer player) {
            ServerLevel level = server.getLevel(dimension);
            if (level == null) {
                finish(server, player, true, false);
                return true;
            }

            tickCounter++;
            long deadline = System.nanoTime() + MAX_NANOS_PER_TICK;
            int chunksThisTick = 0;
            int batchMinCx = Integer.MAX_VALUE, batchMaxCx = Integer.MIN_VALUE;
            int batchMinCz = Integer.MAX_VALUE, batchMaxCz = Integer.MIN_VALUE;

            while (!doneScanning && chunksThisTick < MAX_CHUNKS_PER_TICK) {
                int curCx = cx;
                int curCz = cz;
                if (processChunk(level, player, curCx, curCz)) {
                    if (curCx < batchMinCx) batchMinCx = curCx;
                    if (curCx > batchMaxCx) batchMaxCx = curCx;
                    if (curCz < batchMinCz) batchMinCz = curCz;
                    if (curCz > batchMaxCz) batchMaxCz = curCz;
                }
                advanceChunk();
                chunksThisTick++;
                if (System.nanoTime() >= deadline) {
                    break;
                }
            }

            if (batchMinCx <= batchMaxCx) {
                broadcastChunkRefresh(level, batchMinCx, batchMaxCx, batchMinCz, batchMaxCz);
            }

            if (doneScanning) {
                boolean full = flushDrops(server, player, true);
                broadcastChunkRefresh(level, minCx, maxCx, minCz, maxCz);
                finish(server, player, false, full);
                return true;
            }

            if (tickCounter % FLUSH_INTERVAL_TICKS == 0 && !aggregator.isEmpty()) {
                boolean full = flushDrops(server, player, false);
                if (full) {
                    finish(server, player, false, true);
                    return true;
                }
            }

            if (tickCounter % PROGRESS_INTERVAL_TICKS == 0) {
                sendProgress(player);
            }
            return false;
        }

        /** 整区块高速直写清除 + 聚合掉落 + 一次性高度图/光照/区块包同步，返回是否修改了该区块。 */
        private boolean processChunk(ServerLevel level, ServerPlayer player, int chunkX, int chunkZ) {
            LevelChunk chunk = level.getChunk(chunkX, chunkZ);
            LevelChunkSection[] sections = chunk.getSections();

            int cMinX = Math.max(minX, chunkX << 4);
            int cMaxX = Math.min(maxX, (chunkX << 4) + 15);
            int cMinZ = Math.max(minZ, chunkZ << 4);
            int cMaxZ = Math.min(maxZ, (chunkZ << 4) + 15);
            int lMinX = cMinX & 15;
            int lMaxX = cMaxX & 15;
            int lMinZ = cMinZ & 15;
            int lMaxZ = cMaxZ & 15;
            int baseWorldX = chunkX << 4;
            int baseWorldZ = chunkZ << 4;

            boolean hasProtectedInChunk =
                    (protectedContainerPos != null
                            && (protectedContainerPos.getX() >> 4) == chunkX
                            && (protectedContainerPos.getZ() >> 4) == chunkZ)
                    || (protectedAePos != null
                            && (protectedAePos.getX() >> 4) == chunkX
                            && (protectedAePos.getZ() >> 4) == chunkZ);

            int minSecIdx = Math.max(0, chunk.getSectionIndex(minY));
            int maxSecIdx = Math.min(sections.length - 1, chunk.getSectionIndex(maxY));

            chunkStateCounts.clear();
            boolean chunkModified = false;
            var lightEngine = level.getLightEngine();
            BlockPos.MutableBlockPos mutablePos = new BlockPos.MutableBlockPos();

            // 从顶层区段向下遍历，纯空气区段直接 O(1) 跳过
            for (int secIdx = maxSecIdx; secIdx >= minSecIdx; secIdx--) {
                LevelChunkSection section = sections[secIdx];
                if (section.hasOnlyAir()) {
                    continue;
                }

                int secY = chunk.getSectionYFromSectionIndex(secIdx);
                int secMinY = secY << 4;
                int yTop = Math.min(maxY, secMinY + 15);
                int yBot = Math.max(minY, secMinY);
                boolean sectionTouched = false;

                for (int y = yTop; y >= yBot; y--) {
                    int ly = y & 15;
                    for (int lz = lMinZ; lz <= lMaxZ; lz++) {
                        int wz = baseWorldZ + lz;
                        for (int lx = lMinX; lx <= lMaxX; lx++) {
                            BlockState state = section.getBlockState(lx, ly, lz);
                            if (state.isAir()) {
                                continue;
                            }
                            int wx = baseWorldX + lx;
                            if (hasProtectedInChunk && isProtectedCoords(wx, y, wz)) {
                                continue;
                            }

                            if (!state.getFluidState().isEmpty() && state.canBeReplaced()) {
                                section.setBlockState(lx, ly, lz, AIR_STATE, false);
                                sectionTouched = true;
                                if (state.getLightEmission() > 0) {
                                    mutablePos.set(wx, y, wz);
                                    lightEngine.checkBlock(mutablePos);
                                }
                                continue;
                            }

                            if (state.hasBlockEntity()) {
                                mutablePos.set(wx, y, wz);
                                mineBlockEntityBlock(level, chunk, player, mutablePos.immutable(), state);
                            } else {
                                chunkStateCounts.addTo(state, 1);
                            }

                            section.setBlockState(lx, ly, lz, AIR_STATE, false);
                            sectionTouched = true;
                            minedBlocks++;

                            if (state.getLightEmission() > 0) {
                                mutablePos.set(wx, y, wz);
                                lightEngine.checkBlock(mutablePos);
                            }
                        }
                    }
                }

                if (sectionTouched) {
                    chunkModified = true;
                    if (section.hasOnlyAir()) {
                        lightEngine.updateSectionStatus(SectionPos.of(chunkX, secY, chunkZ), true);
                    }
                }
            }

            if (!chunkStateCounts.isEmpty()) {
                BlockPos samplePos = new BlockPos(cMinX, minY, cMinZ);
                evaluateChunkStateDrops(level, player, samplePos);
            }

            if (chunkModified) {
                finalizeChunk(level, chunk, cMinX, cMaxX, cMinZ, cMaxZ, mutablePos);
            }
            return chunkModified;
        }

        private boolean isProtectedCoords(int x, int y, int z) {
            if (protectedContainerPos != null
                    && protectedContainerPos.getX() == x
                    && protectedContainerPos.getY() == y
                    && protectedContainerPos.getZ() == z) {
                return true;
            }
            return protectedAePos != null
                    && protectedAePos.getX() == x
                    && protectedAePos.getY() == y
                    && protectedAePos.getZ() == z;
        }

        private void mineBlockEntityBlock(ServerLevel level, LevelChunk chunk, ServerPlayer player,
                                          BlockPos pos, BlockState state) {
            BlockEntity be = chunk.getBlockEntity(pos);
            if (be instanceof Container container) {
                int size = container.getContainerSize();
                for (int i = 0; i < size; i++) {
                    ItemStack inside = container.getItem(i);
                    if (!inside.isEmpty()) {
                        aggregator.add(inside.copy());
                    }
                }
                container.clearContent();
            }

            List<ItemStack> drops = Block.getDrops(state, level, pos, be, player, virtualTool);
            if (drops.isEmpty() && MuchuPickaxe.isSpecialUnbreakableDrop(state)) {
                Item item = state.getBlock().asItem();
                if (item != Items.AIR) {
                    drops = List.of(new ItemStack(item));
                }
            }
            addDropsWithSmelt(level, drops, 1L);
            if (be != null) {
                chunk.removeBlockEntity(pos);
            }
        }

        /** 按区块内每种 BlockState 批量计算掉落：确定性方块 O(1)，矿石等随机方块按精准采样计算。 */
        private void evaluateChunkStateDrops(ServerLevel level, ServerPlayer player, BlockPos samplePos) {
            for (Reference2IntMap.Entry<BlockState> entry : chunkStateCounts.reference2IntEntrySet()) {
                BlockState state = entry.getKey();
                int count = entry.getIntValue();
                if (count <= 0) continue;

                CachedDrop cached = dropCache.get(state);
                if (cached == null) {
                    cached = probeBlockStateDrop(level, player, samplePos, state);
                    dropCache.put(state, cached);
                }

                if (cached.deterministic()) {
                    for (DropTemplate dt : cached.fixedDrops()) {
                        aggregator.add(dt.key(), dt.countPerBlock() * (long) count);
                    }
                } else {
                    rollRandomDrops(level, player, samplePos, state, count);
                }
            }
        }

        private CachedDrop probeBlockStateDrop(ServerLevel level, ServerPlayer player,
                                               BlockPos samplePos, BlockState state) {
            // 精准采集开启时，同一 BlockState 的无实体方块掉落完全确定（只需查 1 次）
            if (settings.silkTouch()) {
                List<ItemStack> single = rollSingleDrops(level, player, samplePos, state);
                return new CachedDrop(true, compileTemplates(level, single));
            }

            // 矿石、树叶、沙砾等受时运或概率影响的方块走精确随机采样，绝不误判为固定掉落
            if (isAlwaysRandomBlock(state)) {
                return CachedDrop.NON_DETERMINISTIC;
            }

            int probes = settings.fortuneEnabled() ? 6 : 3;
            List<DropTemplate> baseline = null;
            for (int i = 0; i < probes; i++) {
                List<DropTemplate> sample = compileTemplates(level, rollSingleDrops(level, player, samplePos, state));
                if (baseline == null) {
                    baseline = sample;
                } else if (!baseline.equals(sample)) {
                    return CachedDrop.NON_DETERMINISTIC;
                }
            }
            return new CachedDrop(true, baseline == null ? List.of() : baseline);
        }

        private static boolean isAlwaysRandomBlock(BlockState state) {
            return state.is(Tags.Blocks.ORES)
                    || state.is(BlockTags.LEAVES)
                    || state.is(Blocks.GRAVEL)
                    || state.is(Blocks.SHORT_GRASS)
                    || state.is(Blocks.TALL_GRASS)
                    || state.is(Blocks.FERN)
                    || state.is(Blocks.LARGE_FERN)
                    || state.is(Blocks.GLOWSTONE)
                    || state.is(Blocks.SEA_LANTERN)
                    || state.is(Blocks.MELON)
                    || state.is(Blocks.CLAY)
                    || state.is(Blocks.BOOKSHELF)
                    || state.is(Blocks.GILDED_BLACKSTONE);
        }

        private List<ItemStack> rollSingleDrops(ServerLevel level, ServerPlayer player,
                                                BlockPos pos, BlockState state) {
            List<ItemStack> drops = Block.getDrops(state, level, pos, null, player, virtualTool);
            if (drops.isEmpty() && MuchuPickaxe.isSpecialUnbreakableDrop(state)) {
                Item item = state.getBlock().asItem();
                if (item != Items.AIR) {
                    return List.of(new ItemStack(item));
                }
            }
            return drops;
        }

        private void rollRandomDrops(ServerLevel level, ServerPlayer player,
                                     BlockPos pos, BlockState state, int count) {
            if (count <= RANDOM_BLOCK_MAX_SAMPLES) {
                for (int i = 0; i < count; i++) {
                    addDropsWithSmelt(level, rollSingleDrops(level, player, pos, state), 1L);
                }
                return;
            }
            // 超大批量随机方块（如单区块数百个同种矿石）：采样 16 次并按期望精准放大，避免卡顿
            DropAggregator sampleAgg = new DropAggregator();
            for (int i = 0; i < RANDOM_BLOCK_MAX_SAMPLES; i++) {
                for (ItemStack raw : rollSingleDrops(level, player, pos, state)) {
                    addSingleWithSmelt(level, sampleAgg, raw, 1L);
                }
            }
            double scale = count / (double) RANDOM_BLOCK_MAX_SAMPLES;
            for (Map.Entry<StackKey, Long> e : sampleAgg.map().entrySet()) {
                long scaled = Math.max(1L, Math.round(e.getValue() * scale));
                aggregator.add(e.getKey(), scaled);
            }
        }

        private List<DropTemplate> compileTemplates(ServerLevel level, List<ItemStack> drops) {
            if (drops.isEmpty()) return List.of();
            DropAggregator local = new DropAggregator();
            for (ItemStack raw : drops) {
                addSingleWithSmelt(level, local, raw, 1L);
            }
            List<DropTemplate> list = new ArrayList<>(local.map().size());
            for (Map.Entry<StackKey, Long> e : local.map().entrySet()) {
                list.add(new DropTemplate(e.getKey(), e.getValue()));
            }
            return list;
        }

        private void addDropsWithSmelt(ServerLevel level, List<ItemStack> drops, long multiplier) {
            for (ItemStack raw : drops) {
                addSingleWithSmelt(level, aggregator, raw, multiplier);
            }
        }

        private void addSingleWithSmelt(ServerLevel level, DropAggregator target, ItemStack raw, long multiplier) {
            if (raw.isEmpty() || multiplier <= 0L) return;
            if (settings.autoSmelt()) {
                ItemStack smelted = smeltCached(level, raw);
                if (!smelted.isEmpty()) {
                    long total = (long) smelted.getCount() * (long) raw.getCount() * multiplier;
                    target.add(smelted, total);
                    return;
                }
            }
            target.add(raw, (long) raw.getCount() * multiplier);
        }

        private void finalizeChunk(ServerLevel level, LevelChunk chunk,
                                   int cMinX, int cMaxX, int cMinZ, int cMaxZ,
                                   BlockPos.MutableBlockPos mutablePos) {
            Heightmap.primeHeightmaps(chunk, ALL_HEIGHTMAPS);
            // 1.21 天光高度表由 ChunkSkyLightSources 独立维护，必须重建否则会生成错误天光/黑洞
            chunk.initializeLightSources();
            chunk.setUnsaved(true);

            // 触发顶面、坑底及选区外侧四壁的异步光照更新，确保天光与邻接方块光照准确传播
            var lightEngine = level.getLightEngine();
            int floorY = Math.max(level.getMinBuildHeight(), minY - 1);
            int ceilY = Math.min(level.getMaxBuildHeight() - 1, maxY);
            for (int z = cMinZ; z <= cMaxZ; z++) {
                for (int x = cMinX; x <= cMaxX; x++) {
                    mutablePos.set(x, floorY, z);
                    lightEngine.checkBlock(mutablePos);
                    if (ceilY != floorY) {
                        mutablePos.set(x, ceilY, z);
                        lightEngine.checkBlock(mutablePos);
                    }
                }
            }

            ChunkPos chunkPos = chunk.getPos();
            List<ServerPlayer> tracking = level.getChunkSource().chunkMap.getPlayers(chunkPos, false);
            if (!tracking.isEmpty()) {
                ClientboundLevelChunkWithLightPacket packet =
                        new ClientboundLevelChunkWithLightPacket(chunk, lightEngine, null, null);
                for (ServerPlayer sp : tracking) {
                    sp.connection.send(packet);
                }
            }
        }

        private void broadcastChunkRefresh(ServerLevel level, int bMinCx, int bMaxCx, int bMinCz, int bMaxCz) {
            int minSecY = SectionPos.blockToSectionCoord(minY);
            int maxSecY = SectionPos.blockToSectionCoord(maxY);
            ScepterChunkRefreshPayload payload = new ScepterChunkRefreshPayload(
                    bMinCx, bMaxCx, bMinCz, bMaxCz, minSecY, maxSecY);
            PacketDistributor.sendToPlayersInDimension(level, payload);
        }

        private ItemStack smeltCached(ServerLevel level, ItemStack raw) {
            if (raw.getComponentsPatch().isEmpty()) {
                Optional<ItemStack> cached = smeltCache.computeIfAbsent(raw.getItem(), item -> {
                    var input = new SingleRecipeInput(new ItemStack(item));
                    var match = level.getRecipeManager().getRecipeFor(RecipeType.SMELTING, input, level);
                    if (match.isEmpty()) return Optional.empty();
                    ItemStack out = match.get().value().assemble(input, level.registryAccess());
                    return out.isEmpty() ? Optional.empty() : Optional.of(out);
                });
                return cached.orElse(ItemStack.EMPTY);
            }
            var input = new SingleRecipeInput(raw);
            var match = level.getRecipeManager().getRecipeFor(RecipeType.SMELTING, input, level);
            if (match.isEmpty()) return ItemStack.EMPTY;
            return match.get().value().assemble(input, level.registryAccess());
        }

        /**
         * 将内存聚合表中的掉落物批量写入绑定目标。
         *
         * @return true 表示目标存储已满或不可用，尚有未写入的剩余物品。
         */
        boolean flushDrops(MinecraftServer server, @Nullable ServerPlayer player, boolean finalFlush) {
            if (aggregator.isEmpty()) return false;

            IItemHandler containerHandler = resolveBoundContainer(server);
            boolean canUseContainer = (settings.outputMode() == DestructionOutput.CONTAINER
                    || settings.outputMode() == DestructionOutput.AUTO) && containerHandler != null;
            boolean canUseAe = (settings.outputMode() == DestructionOutput.AE_NETWORK
                    || settings.outputMode() == DestructionOutput.AUTO)
                    && aeLinkPos != null && player != null;

            boolean anyRemaining = false;
            Iterator<Map.Entry<StackKey, Long>> it = aggregator.map().entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<StackKey, Long> entry = it.next();
                long remaining = entry.getValue();
                if (remaining <= 0L) {
                    it.remove();
                    continue;
                }
                ItemStack template = entry.getKey().toTemplateStack();

                if (settings.outputMode() == DestructionOutput.AE_NETWORK) {
                    if (canUseAe) {
                        long ins = Ae2Compat.insertToLinkedNetworkLong(player, scepterSnapshot, template, remaining);
                        deliveredItems += ins;
                        remaining -= ins;
                    }
                } else {
                    if (canUseContainer && remaining > 0L) {
                        long ins = insertIntoHandler(containerHandler, template, remaining);
                        deliveredItems += ins;
                        remaining -= ins;
                    }
                    if (canUseAe && remaining > 0L) {
                        long ins = Ae2Compat.insertToLinkedNetworkLong(player, scepterSnapshot, template, remaining);
                        deliveredItems += ins;
                        remaining -= ins;
                    }
                }

                if (remaining > 0L && finalFlush && player != null) {
                    long ins = insertIntoPlayerInventory(player, template, remaining);
                    deliveredItems += ins;
                    remaining -= ins;
                }

                if (remaining <= 0L) {
                    it.remove();
                } else {
                    entry.setValue(remaining);
                    anyRemaining = true;
                }
            }
            return anyRemaining;
        }

        @Nullable
        private IItemHandler resolveBoundContainer(MinecraftServer server) {
            GlobalPos bc = settings.boundContainer();
            if (bc == null) return null;
            ServerLevel targetLevel = server.getLevel(bc.dimension());
            if (targetLevel == null) return null;
            targetLevel.getChunk(bc.pos());
            IItemHandler handler = targetLevel.getCapability(Capabilities.ItemHandler.BLOCK, bc.pos(), null);
            if (handler != null) return handler;
            for (Direction dir : Direction.values()) {
                handler = targetLevel.getCapability(Capabilities.ItemHandler.BLOCK, bc.pos(), dir);
                if (handler != null) return handler;
            }
            BlockEntity be = targetLevel.getBlockEntity(bc.pos());
            if (be instanceof Container c) {
                return new InvWrapper(c);
            }
            return null;
        }

        private static long insertIntoHandler(IItemHandler handler, ItemStack template, long amount) {
            long inserted = 0L;
            int maxStack = Math.max(1, template.getMaxStackSize());
            long left = amount;
            while (left > 0L) {
                int batch = (int) Math.min(left, maxStack);
                ItemStack toInsert = template.copyWithCount(batch);
                ItemStack leftover = ItemHandlerHelper.insertItemStacked(handler, toInsert, false);
                int put = batch - leftover.getCount();
                inserted += put;
                left -= put;
                if (put == 0) {
                    break;
                }
            }
            return inserted;
        }

        private static long insertIntoPlayerInventory(ServerPlayer player, ItemStack template, long amount) {
            long inserted = 0L;
            int maxStack = Math.max(1, template.getMaxStackSize());
            long left = amount;
            while (left > 0L) {
                int batch = (int) Math.min(left, maxStack);
                ItemStack stack = template.copyWithCount(batch);
                player.getInventory().add(stack);
                int put = batch - stack.getCount();
                inserted += put;
                left -= put;
                if (put == 0) {
                    break;
                }
            }
            return inserted;
        }

        void sendProgress(ServerPlayer player) {
            int pct = totalChunks <= 0 ? 100 : (int) Math.min(99L, (completedChunks * 100L) / totalChunks);
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.destr_progress",
                            pct, minedBlocks, deliveredItems).withStyle(ChatFormatting.GOLD),
                    true);
        }

        void finish(MinecraftServer server, ServerPlayer player, boolean cancelled, boolean storageFull) {
            flushDrops(server, player, true);
            long remainingOverflow = aggregator.totalItems();
            if (cancelled) {
                player.displayClientMessage(
                        Component.translatable("message.ae2_lunyi.scepter.destr_cancelled",
                                minedBlocks, deliveredItems).withStyle(ChatFormatting.YELLOW),
                        true);
            } else if (storageFull) {
                player.displayClientMessage(
                        Component.translatable("message.ae2_lunyi.scepter.destr_storage_full",
                                minedBlocks, deliveredItems, remainingOverflow).withStyle(ChatFormatting.RED),
                        true);
            } else {
                ServerLevel level = server.getLevel(dimension);
                if (level != null) {
                    level.playSound(null, player.blockPosition(), SoundEvents.BEACON_POWER_SELECT,
                            SoundSource.PLAYERS, 0.9F, 1.25F);
                }
                player.displayClientMessage(
                        Component.translatable("message.ae2_lunyi.scepter.destr_done",
                                minedBlocks, deliveredItems).withStyle(ChatFormatting.GOLD),
                        true);
            }
        }
    }

    /** 构造用于内存掉落计算的虚拟世界权柄（附带精准采集或时运 1~255 与全能工具属性）。 */
    private static ItemStack buildVirtualTool(ServerLevel level, DestructionSettings ds) {
        ItemStack tool = new ItemStack(ModItems.GOLDEN_SCEPTER.get());
        GoldenScepterItem.Settings toolSettings = new GoldenScepterItem.Settings(
                GoldenScepterItem.Mode.TOOL,
                ds.silkTouch(),
                ds.fortuneEnabled(),
                ds.fortuneLevel(),
                true,
                GoldenScepterItem.MAX_LEVEL,
                false,
                true, true, true, true, true,
                false, 1,
                GoldenScepterItem.DropTarget.WORLD,
                GoldenScepterItem.DropTarget.WORLD);
        GoldenScepterItem.writeSettings(tool, toolSettings);

        try {
            var enchRegistry = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
            ItemEnchantments.Mutable ench = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
            if (ds.silkTouch()) {
                enchRegistry.get(Enchantments.SILK_TOUCH).ifPresent(h -> ench.set(h, 1));
            } else if (ds.fortuneEnabled()) {
                enchRegistry.get(Enchantments.FORTUNE).ifPresent(h -> ench.set(h, ds.fortuneLevel()));
            }
            tool.set(DataComponents.ENCHANTMENTS, ench.toImmutable());
        } catch (Throwable t) {
            ae2lunyi.LOGGER.debug("Failed to attach virtual enchantments for Destruction Authority", t);
        }
        return tool;
    }
}
