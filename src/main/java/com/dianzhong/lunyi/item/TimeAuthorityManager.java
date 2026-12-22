package com.dianzhong.lunyi.item;

import com.dianzhong.lunyi.item.GoldenScepterItem.TimeSettings;
import com.dianzhong.lunyi.network.ScepterTimeStatusPayload;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.neoforged.neoforge.network.PacketDistributor;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

/**
 * 「世界权柄 · 时间权能」服务端加速与取消引擎：
 * <ul>
 *   <li>支持对最大 16×5×16 选区施加最高 2048 倍加速（机器 BlockEntity、随机刻作物/母岩、区内实体）；</li>
 *   <li>支持单独 Shift+右键加速单个方块/机器、单个生物或天空（日月昼夜流逝）；</li>
 *   <li>支持 Shift+左键精准取消选区、单个机器、生物或日月的加速；</li>
 *   <li>采用公平轮询步进 + 每 tick CPU 时间预算（≤ 12 ms），确保高速加速时服务器不卡死。</li>
 * </ul>
 */
public final class TimeAuthorityManager {
    private static final long MAX_NANOS_PER_TICK = 12_000_000L;
    private static final long MSPT_SOFT_THRESHOLD_NANOS = 25_000_000L;
    private static final long MSPT_HARD_THRESHOLD_NANOS = 42_000_000L;
    private static final long MSPT_CRITICAL_THRESHOLD_NANOS = 48_000_000L;
    private static final long MIN_BACKPRESSURE_BUDGET_NANOS = 2_000_000L;
    private static final long FLOOR_BUDGET_NANOS = 1_000_000L;
    private static final long SLOW_SINGLE_TICK_NANOS = 500_000L;
    private static final int ROUND_SLICE = 16;
    private static final int MAX_ENTITY_EXTRA_TICKS = 96;
    private static final int MAX_REGION_ENTITY_EXTRA_TICKS = 48;
    private static final int MAX_REGIONS_PER_PLAYER = 16;

    private static final List<RegionTask> REGION_TASKS = new ArrayList<>();
    private static final Map<GlobalPos, BlockTask> BLOCK_TASKS = new LinkedHashMap<>();
    private static final Map<UUID, EntityTask> ENTITY_TASKS = new LinkedHashMap<>();
    private static final Map<ResourceKey<Level>, SkyTask> SKY_TASKS = new LinkedHashMap<>();

    private TimeAuthorityManager() {}

    private static final class RegionTask {
        final UUID ownerId;
        final ResourceKey<Level> dimension;
        final BlockPos min;
        final BlockPos max;
        int rate;
        int remainingTicks;

        RegionTask(UUID ownerId, ResourceKey<Level> dimension, BlockPos min, BlockPos max, int rate, int remainingTicks) {
            this.ownerId = ownerId;
            this.dimension = dimension;
            this.min = min;
            this.max = max;
            this.rate = rate;
            this.remainingTicks = remainingTicks;
        }

        boolean contains(ResourceKey<Level> dim, BlockPos pos) {
            return dimension.equals(dim)
                    && pos.getX() >= min.getX() && pos.getX() <= max.getX()
                    && pos.getY() >= min.getY() && pos.getY() <= max.getY()
                    && pos.getZ() >= min.getZ() && pos.getZ() <= max.getZ();
        }
    }

    private static final class BlockTask {
        final UUID ownerId;
        final GlobalPos pos;
        int rate;
        int remainingTicks;

        BlockTask(UUID ownerId, GlobalPos pos, int rate, int remainingTicks) {
            this.ownerId = ownerId;
            this.pos = pos;
            this.rate = rate;
            this.remainingTicks = remainingTicks;
        }
    }

    private static final class EntityTask {
        final UUID ownerId;
        final ResourceKey<Level> dimension;
        final UUID entityId;
        int rate;
        int remainingTicks;

        EntityTask(UUID ownerId, ResourceKey<Level> dimension, UUID entityId, int rate, int remainingTicks) {
            this.ownerId = ownerId;
            this.dimension = dimension;
            this.entityId = entityId;
            this.rate = rate;
            this.remainingTicks = remainingTicks;
        }
    }

    private static final class SkyTask {
        final UUID ownerId;
        int rate;
        int remainingTicks;

        SkyTask(UUID ownerId, int rate, int remainingTicks) {
            this.ownerId = ownerId;
            this.rate = rate;
            this.remainingTicks = remainingTicks;
        }
    }

    private static int toDurationTicks(int seconds) {
        return seconds < 0 ? -1 : Math.max(20, seconds * 20);
    }

    private static Component formatDurationLabel(int seconds) {
        if (seconds < 0) return Component.translatable("gui.ae2_lunyi.scepter.duration.infinite");
        if (seconds < 60) return Component.literal(seconds + "s");
        return Component.literal((seconds / 60) + "m");
    }

    /** 响应「执行功能」按键：开启选区加速（Shift+执行键快速停止本维度全部加速）。 */
    public static boolean handleExecuteKey(ServerPlayer player, ItemStack scepter, boolean sneaking) {
        ServerLevel level = player.serverLevel();
        if (sneaking) {
            int stopped = cancelAllForPlayer(player.getUUID(), level.dimension());
            syncDimension(level);
            if (stopped > 0) {
                player.displayClientMessage(
                        Component.translatable("message.ae2_lunyi.scepter.time_cancelled_all", stopped)
                                .withStyle(ChatFormatting.YELLOW),
                        true);
            } else {
                player.displayClientMessage(
                        Component.translatable("message.ae2_lunyi.scepter.time_nothing_active")
                                .withStyle(ChatFormatting.YELLOW),
                        true);
            }
            return stopped > 0;
        }

        TimeSettings ts = GoldenScepterItem.readTimeSettings(scepter);
        GlobalPos rawP1 = ts.pos1() != null ? ts.pos1() : ts.pos2();
        GlobalPos rawP2 = ts.pos2() != null ? ts.pos2() : ts.pos1();
        if (rawP1 == null || rawP2 == null || !rawP1.dimension().equals(rawP2.dimension())) {
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.time_no_selection").withStyle(ChatFormatting.YELLOW),
                    true);
            return false;
        }
        TimeSettings effective = ts.withSelection(rawP1, rawP2);
        if (!effective.isSelectionSpanValid()) {
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.time_too_large",
                            effective.selectionSpanX(), effective.selectionSpanY(), effective.selectionSpanZ(),
                            GoldenScepterItem.MAX_TIME_SPAN_X, GoldenScepterItem.MAX_TIME_SPAN_Y,
                            GoldenScepterItem.MAX_TIME_SPAN_Z).withStyle(ChatFormatting.RED),
                    true);
            return false;
        }
        if (!rawP1.dimension().equals(level.dimension())) {
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.destr_wrong_dim").withStyle(ChatFormatting.YELLOW),
                    true);
            return false;
        }

        BlockPos p1 = rawP1.pos();
        BlockPos p2 = rawP2.pos();
        BlockPos min = new BlockPos(Math.min(p1.getX(), p2.getX()), Math.min(p1.getY(), p2.getY()), Math.min(p1.getZ(), p2.getZ()));
        BlockPos max = new BlockPos(Math.max(p1.getX(), p2.getX()), Math.max(p1.getY(), p2.getY()), Math.max(p1.getZ(), p2.getZ()));
        int durTicks = toDurationTicks(ts.durationSeconds());

        // 若同一选区已存在则更新倍率与时间
        for (RegionTask existing : REGION_TASKS) {
            if (existing.dimension.equals(level.dimension()) && existing.min.equals(min) && existing.max.equals(max)) {
                existing.rate = ts.accelRate();
                existing.remainingTicks = durTicks;
                syncDimension(level);
                level.playSound(null, player.blockPosition(), SoundEvents.BEACON_POWER_SELECT, SoundSource.PLAYERS, 0.85F, 1.45F);
                player.displayClientMessage(
                        Component.translatable("message.ae2_lunyi.scepter.time_region_started",
                                effective.selectionSpanX(), effective.selectionSpanY(), effective.selectionSpanZ(),
                                ts.accelRate(), formatDurationLabel(ts.durationSeconds())).withStyle(ChatFormatting.AQUA),
                        true);
                return true;
            }
        }

        // 限制单名玩家同时开启的选区数量，超限时自动淘汰最早一条
        int owned = 0;
        RegionTask oldest = null;
        for (RegionTask task : REGION_TASKS) {
            if (task.ownerId.equals(player.getUUID())) {
                if (oldest == null) oldest = task;
                owned++;
            }
        }
        if (owned >= MAX_REGIONS_PER_PLAYER && oldest != null) {
            REGION_TASKS.remove(oldest);
        }

        REGION_TASKS.add(new RegionTask(player.getUUID(), level.dimension(), min, max, ts.accelRate(), durTicks));
        syncDimension(level);
        level.playSound(null, player.blockPosition(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.85F, 1.45F);
        player.displayClientMessage(
                Component.translatable("message.ae2_lunyi.scepter.time_region_started",
                        effective.selectionSpanX(), effective.selectionSpanY(), effective.selectionSpanZ(),
                        ts.accelRate(), formatDurationLabel(ts.durationSeconds())).withStyle(ChatFormatting.AQUA),
                true);
        return true;
    }

    /** 单独 Shift+右键方块/机器加速。 */
    public static boolean accelerateBlock(ServerPlayer player, ServerLevel level, BlockPos pos, TimeSettings ts) {
        GlobalPos gp = GlobalPos.of(level.dimension(), pos.immutable());
        int durTicks = toDurationTicks(ts.durationSeconds());
        BLOCK_TASKS.put(gp, new BlockTask(player.getUUID(), gp, ts.accelRate(), durTicks));
        syncDimension(level);
        BlockState state = level.getBlockState(pos);
        level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.85F, 1.55F);
        level.sendParticles(ParticleTypes.END_ROD, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                16, 0.4, 0.4, 0.4, 0.03);
        player.displayClientMessage(
                Component.translatable("message.ae2_lunyi.scepter.time_block_started",
                        state.getBlock().getName(), ts.accelRate(), formatDurationLabel(ts.durationSeconds()))
                        .withStyle(ChatFormatting.AQUA),
                true);
        return true;
    }

    /** 单独 Shift+右键生物/实体加速。 */
    public static boolean accelerateEntity(ServerPlayer player, ServerLevel level, Entity target, TimeSettings ts) {
        if (target == null || target instanceof Player || !target.isAlive()) {
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.time_entity_invalid").withStyle(ChatFormatting.YELLOW),
                    true);
            return false;
        }
        int durTicks = toDurationTicks(ts.durationSeconds());
        ENTITY_TASKS.put(target.getUUID(), new EntityTask(player.getUUID(), level.dimension(), target.getUUID(), ts.accelRate(), durTicks));
        syncDimension(level);
        level.playSound(null, target.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.85F, 1.65F);
        level.sendParticles(ParticleTypes.END_ROD, target.getX(), target.getY() + target.getBbHeight() * 0.5, target.getZ(),
                18, 0.4, 0.4, 0.4, 0.04);
        player.displayClientMessage(
                Component.translatable("message.ae2_lunyi.scepter.time_entity_started",
                        target.getDisplayName(), ts.accelRate(), formatDurationLabel(ts.durationSeconds()))
                        .withStyle(ChatFormatting.AQUA),
                true);
        return true;
    }

    /** 单独 Shift+右键天空（太阳/月亮）加速昼夜时间流逝。 */
    public static boolean accelerateSky(ServerPlayer player, ServerLevel level, TimeSettings ts) {
        int durTicks = toDurationTicks(ts.durationSeconds());
        SKY_TASKS.put(level.dimension(), new SkyTask(player.getUUID(), ts.accelRate(), durTicks));
        syncDimension(level);
        level.playSound(null, player.blockPosition(), SoundEvents.BEACON_POWER_SELECT, SoundSource.PLAYERS, 0.85F, 1.7F);
        player.displayClientMessage(
                Component.translatable("message.ae2_lunyi.scepter.time_sky_started",
                        ts.accelRate(), formatDurationLabel(ts.durationSeconds())).withStyle(ChatFormatting.GOLD),
                true);
        return true;
    }

    /** Shift+左键：仅对当前准星指向的目标（生物 / 机器 / 所在选区 / 指向天空时的日月）取消加速，不波及其他目标。 */
    public static boolean cancelTarget(ServerPlayer player, ServerLevel level,
                                       @Nullable UUID targetEntityId, @Nullable BlockPos targetPos) {
        ResourceKey<Level> dim = level.dimension();
        if (targetEntityId != null && ENTITY_TASKS.remove(targetEntityId) != null) {
            syncDimension(level);
            level.playSound(null, player.blockPosition(), SoundEvents.BEACON_DEACTIVATE, SoundSource.PLAYERS, 0.7F, 1.3F);
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.time_cancelled_entity").withStyle(ChatFormatting.YELLOW),
                    true);
            return true;
        }

        if (targetPos != null) {
            boolean removedBlock = BLOCK_TASKS.remove(GlobalPos.of(dim, targetPos)) != null;
            int removedRegions = 0;
            Iterator<RegionTask> it = REGION_TASKS.iterator();
            while (it.hasNext()) {
                if (it.next().contains(dim, targetPos)) {
                    it.remove();
                    removedRegions++;
                }
            }
            if (removedBlock || removedRegions > 0) {
                syncDimension(level);
                level.playSound(null, targetPos, SoundEvents.BEACON_DEACTIVATE, SoundSource.PLAYERS, 0.75F, 1.25F);
                String key = removedRegions > 0
                        ? "message.ae2_lunyi.scepter.time_cancelled_region"
                        : "message.ae2_lunyi.scepter.time_cancelled_block";
                player.displayClientMessage(Component.translatable(key).withStyle(ChatFormatting.YELLOW), true);
                return true;
            }
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.time_target_not_active").withStyle(ChatFormatting.GRAY),
                    true);
            return false;
        }

        // 未指向任何生物或方块（指向天空）时，仅取消日月加速
        if (targetEntityId == null && SKY_TASKS.remove(dim) != null) {
            syncDimension(level);
            level.playSound(null, player.blockPosition(), SoundEvents.BEACON_DEACTIVATE, SoundSource.PLAYERS, 0.75F, 1.15F);
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.time_cancelled_sky").withStyle(ChatFormatting.YELLOW),
                    true);
            return true;
        }

        player.displayClientMessage(
                Component.translatable("message.ae2_lunyi.scepter.time_target_not_active").withStyle(ChatFormatting.GRAY),
                true);
        return false;
    }

    /** Shift+Alt+左键：取消本维度中该玩家开启的全部时间加速。 */
    public static boolean cancelAllByPlayer(ServerPlayer player, ServerLevel level) {
        int stopped = cancelAllForPlayer(player.getUUID(), level.dimension());
        if (stopped > 0) {
            syncDimension(level);
            level.playSound(null, player.blockPosition(), SoundEvents.BEACON_DEACTIVATE, SoundSource.PLAYERS, 0.75F, 1.2F);
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.time_cancelled_all", stopped)
                            .withStyle(ChatFormatting.YELLOW),
                    true);
            return true;
        }
        player.displayClientMessage(
                Component.translatable("message.ae2_lunyi.scepter.time_nothing_active").withStyle(ChatFormatting.GRAY),
                true);
        return false;
    }

    public static int cancelAllForPlayer(UUID playerId, ResourceKey<Level> dim) {
        int count = 0;
        Iterator<RegionTask> rit = REGION_TASKS.iterator();
        while (rit.hasNext()) {
            RegionTask r = rit.next();
            if (r.ownerId.equals(playerId) && r.dimension.equals(dim)) {
                rit.remove();
                count++;
            }
        }
        Iterator<BlockTask> bit = BLOCK_TASKS.values().iterator();
        while (bit.hasNext()) {
            BlockTask b = bit.next();
            if (b.ownerId.equals(playerId) && b.pos.dimension().equals(dim)) {
                bit.remove();
                count++;
            }
        }
        Iterator<EntityTask> eit = ENTITY_TASKS.values().iterator();
        while (eit.hasNext()) {
            EntityTask e = eit.next();
            if (e.ownerId.equals(playerId) && e.dimension.equals(dim)) {
                eit.remove();
                count++;
            }
        }
        SkyTask sky = SKY_TASKS.get(dim);
        if (sky != null && sky.ownerId.equals(playerId)) {
            SKY_TASKS.remove(dim);
            count++;
        }
        return count;
    }

    public static int activeTaskCount() {
        return REGION_TASKS.size() + BLOCK_TASKS.size() + ENTITY_TASKS.size() + SKY_TASKS.size();
    }

    public static boolean isInAcceleratedTick() {
        return TimeAuthorityPacketCoalescer.isInAcceleratedTick();
    }

    /** 根据服务端平均 MSPT 动态计算本 tick 加速预算，避免高负载时拖垮主线程与联机心跳。 */
    static long computeTickBudgetNanos(long avgTickNanos) {
        if (avgTickNanos <= MSPT_SOFT_THRESHOLD_NANOS) {
            return MAX_NANOS_PER_TICK;
        }
        if (avgTickNanos < MSPT_HARD_THRESHOLD_NANOS) {
            long span = MSPT_HARD_THRESHOLD_NANOS - MSPT_SOFT_THRESHOLD_NANOS;
            long excess = avgTickNanos - MSPT_SOFT_THRESHOLD_NANOS;
            return MAX_NANOS_PER_TICK - (MAX_NANOS_PER_TICK - MIN_BACKPRESSURE_BUDGET_NANOS) * excess / span;
        }
        if (avgTickNanos < MSPT_CRITICAL_THRESHOLD_NANOS) {
            return FLOOR_BUDGET_NANOS;
        }
        return 0L;
    }

    public static void clearAll() {
        REGION_TASKS.clear();
        BLOCK_TASKS.clear();
        ENTITY_TASKS.clear();
        SKY_TASKS.clear();
        TimeAuthorityPacketCoalescer.clearAll();
    }

    // ------------------------------------------------------------------
    // 服务端每 tick 驱动（时间预算保护 + 公平轮询）
    // ------------------------------------------------------------------

    public static void tick(MinecraftServer server) {
        if (REGION_TASKS.isEmpty() && BLOCK_TASKS.isEmpty() && ENTITY_TASKS.isEmpty() && SKY_TASKS.isEmpty()) {
            return;
        }
        long budgetNanos = computeTickBudgetNanos(server.getAverageTickTimeNanos());
        long deadline = System.nanoTime() + budgetNanos;
        boolean runExtraWork = budgetNanos > 0L;
        boolean showParticles = (server.getTickCount() % 8) == 0;
        boolean periodicSync = (server.getTickCount() % 10) == 0;
        Set<ResourceKey<Level>> dirtyDims = new HashSet<>();

        try {
            // 1. 日月（天体昼夜）加速
            Iterator<Map.Entry<ResourceKey<Level>, SkyTask>> skyIt = SKY_TASKS.entrySet().iterator();
            while (skyIt.hasNext()) {
                var entry = skyIt.next();
                ServerLevel level = server.getLevel(entry.getKey());
                SkyTask task = entry.getValue();
                if (level == null || tickCountdownExpired(task)) {
                    skyIt.remove();
                    dirtyDims.add(entry.getKey());
                    continue;
                }
                if (periodicSync) dirtyDims.add(entry.getKey());
                level.setDayTime(level.getDayTime() + Math.max(1, task.rate - 1));
            }

            // 2. 单个方块/机器加速
            Iterator<BlockTask> blockIt = BLOCK_TASKS.values().iterator();
            while (blockIt.hasNext()) {
                BlockTask task = blockIt.next();
                ServerLevel level = server.getLevel(task.pos.dimension());
                if (level == null || tickCountdownExpired(task)) {
                    blockIt.remove();
                    dirtyDims.add(task.pos.dimension());
                    continue;
                }
                BlockPos pos = task.pos.pos();
                if (!level.isLoaded(pos)) continue;
                BlockState state = level.getBlockState(pos);
                if (state.isAir()) {
                    blockIt.remove();
                    dirtyDims.add(task.pos.dimension());
                    continue;
                }
                if (periodicSync) dirtyDims.add(task.pos.dimension());
                if (runExtraWork && System.nanoTime() < deadline) {
                    accelerateSinglePos(level, pos, state, task.rate, deadline);
                }
                if (showParticles) {
                    level.sendParticles(ParticleTypes.END_ROD, pos.getX() + 0.5, pos.getY() + 1.05, pos.getZ() + 0.5,
                            1, 0.25, 0.1, 0.25, 0.01);
                }
            }

            // 3. 单个生物/实体加速
            Iterator<EntityTask> entIt = ENTITY_TASKS.values().iterator();
            while (entIt.hasNext()) {
                EntityTask task = entIt.next();
                ServerLevel level = server.getLevel(task.dimension);
                if (level == null || tickCountdownExpired(task)) {
                    entIt.remove();
                    dirtyDims.add(task.dimension);
                    continue;
                }
                Entity entity = level.getEntity(task.entityId);
                if (entity == null || !entity.isAlive() || entity.isRemoved()) {
                    entIt.remove();
                    dirtyDims.add(task.dimension);
                    continue;
                }
                if (periodicSync) dirtyDims.add(task.dimension);
                if (runExtraWork && System.nanoTime() < deadline) {
                    accelerateEntityOnce(entity, task.rate, MAX_ENTITY_EXTRA_TICKS, deadline);
                }
                if (showParticles) {
                    level.sendParticles(ParticleTypes.END_ROD, entity.getX(), entity.getY() + entity.getBbHeight() + 0.2,
                            entity.getZ(), 1, 0.25, 0.1, 0.25, 0.01);
                }
            }

            // 4. 选区加速（最大 16×5×16）
            Iterator<RegionTask> regIt = REGION_TASKS.iterator();
            while (regIt.hasNext()) {
                RegionTask task = regIt.next();
                ServerLevel level = server.getLevel(task.dimension);
                if (level == null || tickCountdownExpired(task)) {
                    regIt.remove();
                    dirtyDims.add(task.dimension);
                    continue;
                }
                if (periodicSync) dirtyDims.add(task.dimension);
                if (!runExtraWork || System.nanoTime() >= deadline) continue;
                tickRegion(level, task, deadline, showParticles);
            }
        } finally {
            TimeAuthorityPacketCoalescer.flushCoalescedPackets();
        }

        for (ResourceKey<Level> dim : dirtyDims) {
            ServerLevel lvl = server.getLevel(dim);
            if (lvl != null) {
                syncDimension(lvl);
            }
        }
    }

    /** 向指定维度所有玩家同步正在运行的时间加速倍率与剩余时间。 */
    public static void syncDimension(ServerLevel level) {
        if (level.players().isEmpty()) return;
        ScepterTimeStatusPayload payload = buildStatusPayload(level);
        PacketDistributor.sendToPlayersInDimension(level, payload);
    }

    public static ScepterTimeStatusPayload buildStatusPayload(ServerLevel level) {
        ResourceKey<Level> dim = level.dimension();
        List<ScepterTimeStatusPayload.RegionInfo> rList = new ArrayList<>();
        for (RegionTask r : REGION_TASKS) {
            if (r.dimension.equals(dim)) {
                rList.add(new ScepterTimeStatusPayload.RegionInfo(r.min, r.max, r.rate, r.remainingTicks));
            }
        }
        List<ScepterTimeStatusPayload.BlockInfo> bList = new ArrayList<>();
        for (BlockTask b : BLOCK_TASKS.values()) {
            if (b.pos.dimension().equals(dim)) {
                String name = level.isLoaded(b.pos.pos())
                        ? level.getBlockState(b.pos.pos()).getBlock().getName().getString()
                        : "方块";
                bList.add(new ScepterTimeStatusPayload.BlockInfo(b.pos.pos(), name, b.rate, b.remainingTicks));
            }
        }
        List<ScepterTimeStatusPayload.EntityInfo> eList = new ArrayList<>();
        for (EntityTask e : ENTITY_TASKS.values()) {
            if (e.dimension.equals(dim)) {
                Entity ent = level.getEntity(e.entityId);
                if (ent != null && ent.isAlive()) {
                    eList.add(new ScepterTimeStatusPayload.EntityInfo(
                            ent.getId(), ent.getDisplayName().getString(), e.rate, e.remainingTicks));
                }
            }
        }
        SkyTask sky = SKY_TASKS.get(dim);
        int skyRate = sky != null ? sky.rate : 0;
        int skyRem = sky != null ? sky.remainingTicks : 0;
        return new ScepterTimeStatusPayload(rList, bList, eList, skyRate, skyRem);
    }

    private static boolean tickCountdownExpired(RegionTask t) {
        if (t.remainingTicks < 0) return false;
        t.remainingTicks--;
        return t.remainingTicks <= 0;
    }

    private static boolean tickCountdownExpired(BlockTask t) {
        if (t.remainingTicks < 0) return false;
        t.remainingTicks--;
        return t.remainingTicks <= 0;
    }

    private static boolean tickCountdownExpired(EntityTask t) {
        if (t.remainingTicks < 0) return false;
        t.remainingTicks--;
        return t.remainingTicks <= 0;
    }

    private static boolean tickCountdownExpired(SkyTask t) {
        if (t.remainingTicks < 0) return false;
        t.remainingTicks--;
        return t.remainingTicks <= 0;
    }

    private record ActiveTicker(BlockPos pos, BlockEntity be, BlockEntityTicker<BlockEntity> ticker) {}

    private static void tickRegion(ServerLevel level, RegionTask task, long deadline, boolean showParticles) {
        int extraTicks = Math.max(0, task.rate - 1);
        if (extraTicks == 0) return;

        int randomTickSpeed = level.getGameRules().getInt(GameRules.RULE_RANDOMTICKING);
        double expectedRandom = randomTickSpeed > 0 ? extraTicks * (randomTickSpeed / 4096.0D) : 0.0D;

        List<ActiveTicker> tickers = new ArrayList<>();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

        for (int y = task.min.getY(); y <= task.max.getY(); y++) {
            for (int z = task.min.getZ(); z <= task.max.getZ(); z++) {
                for (int x = task.min.getX(); x <= task.max.getX(); x++) {
                    cursor.set(x, y, z);
                    if (!level.isLoaded(cursor)) continue;
                    BlockState state = level.getBlockState(cursor);
                    if (state.isAir()) continue;

                    if (state.hasBlockEntity()) {
                        BlockEntity be = level.getBlockEntity(cursor);
                        if (be != null && !be.isRemoved()) {
                            BlockEntityTicker<BlockEntity> ticker = resolveTicker(level, state, be);
                            if (ticker != null) {
                                tickers.add(new ActiveTicker(cursor.immutable(), be, ticker));
                            }
                        }
                    }

                    if (expectedRandom > 0.0D && state.isRandomlyTicking() && System.nanoTime() < deadline) {
                        runScaledRandomTicks(level, cursor.immutable(), expectedRandom);
                    }
                }
            }
        }

        // 公平轮询步进：每轮给区内每个机器执行 ROUND_SLICE 次 tick，避免单个耗时机器饿死其他机器
        if (!tickers.isEmpty()) {
            int remaining = extraTicks;
            while (remaining > 0 && System.nanoTime() < deadline) {
                int batch = Math.min(ROUND_SLICE, remaining);
                for (ActiveTicker at : tickers) {
                    if (System.nanoTime() >= deadline) break;
                    if (at.be().isRemoved()) continue;
                    BlockPos prevPos = TimeAuthorityPacketCoalescer.enterAcceleratedTick(at.pos());
                    try {
                        boolean checkEvery = false;
                        for (int i = 0; i < batch; i++) {
                            if ((checkEvery || (i & 3) == 0) && System.nanoTime() >= deadline) break;
                            if (at.be().isRemoved()) break;
                            BlockState curState = level.getBlockState(at.pos());
                            long t0 = i == 0 ? System.nanoTime() : 0L;
                            at.ticker().tick(level, at.pos(), curState, at.be());
                            if (i == 0 && (System.nanoTime() - t0) > SLOW_SINGLE_TICK_NANOS) {
                                checkEvery = true;
                            }
                        }
                    } catch (Throwable ignored) {
                        // 防御异常第三方机器，避免中断整个选区加速
                    } finally {
                        TimeAuthorityPacketCoalescer.exitAcceleratedTick(prevPos);
                    }
                }
                remaining -= batch;
            }
        }

        // 选区内的非玩家实体加速
        if (System.nanoTime() < deadline) {
            AABB box = new AABB(
                    task.min.getX(), task.min.getY(), task.min.getZ(),
                    task.max.getX() + 1.0, task.max.getY() + 1.0, task.max.getZ() + 1.0);
            List<Entity> entities = level.getEntities((Entity) null, box, e -> !(e instanceof Player) && e.isAlive());
            for (Entity entity : entities) {
                if (System.nanoTime() >= deadline) break;
                accelerateEntityOnce(entity, task.rate, MAX_REGION_ENTITY_EXTRA_TICKS, deadline);
            }
        }

        if (showParticles) {
            level.sendParticles(ParticleTypes.END_ROD,
                    (task.min.getX() + task.max.getX() + 1) * 0.5,
                    task.max.getY() + 0.6,
                    (task.min.getZ() + task.max.getZ() + 1) * 0.5,
                    2,
                    (task.max.getX() - task.min.getX() + 1) * 0.35,
                    0.2,
                    (task.max.getZ() - task.min.getZ() + 1) * 0.35,
                    0.01);
        }
    }

    private static void accelerateSinglePos(ServerLevel level, BlockPos pos, BlockState state, int rate, long deadline) {
        int extraTicks = Math.max(0, rate - 1);
        if (extraTicks == 0 || System.nanoTime() >= deadline) return;

        if (state.hasBlockEntity()) {
            BlockEntity be = level.getBlockEntity(pos);
            if (be != null && !be.isRemoved()) {
                BlockEntityTicker<BlockEntity> ticker = resolveTicker(level, state, be);
                if (ticker != null) {
                    BlockPos prevPos = TimeAuthorityPacketCoalescer.enterAcceleratedTick(pos);
                    try {
                        boolean checkEvery = false;
                        for (int i = 0; i < extraTicks; i++) {
                            if ((checkEvery || (i & 3) == 0) && System.nanoTime() >= deadline) break;
                            if (be.isRemoved()) break;
                            long t0 = i == 0 ? System.nanoTime() : 0L;
                            ticker.tick(level, pos, level.getBlockState(pos), be);
                            if (i == 0 && (System.nanoTime() - t0) > SLOW_SINGLE_TICK_NANOS) {
                                checkEvery = true;
                            }
                        }
                    } catch (Throwable ignored) {
                    } finally {
                        TimeAuthorityPacketCoalescer.exitAcceleratedTick(prevPos);
                    }
                }
            }
        }

        if (state.isRandomlyTicking() && System.nanoTime() < deadline) {
            int rts = level.getGameRules().getInt(GameRules.RULE_RANDOMTICKING);
            if (rts > 0) {
                runScaledRandomTicks(level, pos, extraTicks * (rts / 4096.0D));
            }
        }
    }

    private static void runScaledRandomTicks(ServerLevel level, BlockPos pos, double expectedTicks) {
        int guaranteed = (int) Math.min(32.0D, Math.floor(expectedTicks));
        double frac = expectedTicks - Math.floor(expectedTicks);
        if (frac > 0.0D && level.random.nextDouble() < frac) {
            guaranteed++;
        }
        if (guaranteed <= 0) return;
        BlockPos prevPos = TimeAuthorityPacketCoalescer.enterAcceleratedTick(pos);
        try {
            for (int i = 0; i < guaranteed; i++) {
                BlockState cur = level.getBlockState(pos);
                if (!cur.isRandomlyTicking()) break;
                try {
                    cur.randomTick(level, pos, level.random);
                } catch (Throwable ignored) {
                    break;
                }
            }
        } finally {
            TimeAuthorityPacketCoalescer.exitAcceleratedTick(prevPos);
        }
    }

    private static void accelerateEntityOnce(Entity entity, int rate, int capPerTick, long deadline) {
        int extra = Math.min(Math.max(0, rate - 1), capPerTick);
        if (entity instanceof AgeableMob ageable) {
            int age = ageable.getAge();
            if (age < 0) {
                ageable.setAge(Math.min(0, age + (rate - 1)));
            } else if (age > 0) {
                ageable.setAge(Math.max(0, age - (rate - 1)));
            }
        }
        BlockPos prevPos = TimeAuthorityPacketCoalescer.enterAcceleratedTick(entity.blockPosition());
        try {
            boolean checkEvery = false;
            for (int i = 0; i < extra; i++) {
                if ((checkEvery || (i & 3) == 0) && System.nanoTime() >= deadline) break;
                if (!entity.isAlive() || entity.isRemoved()) break;
                long t0 = i == 0 ? System.nanoTime() : 0L;
                entity.tick();
                if (i == 0 && (System.nanoTime() - t0) > SLOW_SINGLE_TICK_NANOS) {
                    checkEvery = true;
                }
            }
        } catch (Throwable ignored) {
        } finally {
            TimeAuthorityPacketCoalescer.exitAcceleratedTick(prevPos);
        }
    }

    @SuppressWarnings("unchecked")
    @Nullable
    private static BlockEntityTicker<BlockEntity> resolveTicker(ServerLevel level, BlockState state, BlockEntity be) {
        BlockEntityType<BlockEntity> type = (BlockEntityType<BlockEntity>) be.getType();
        return state.getTicker(level, type);
    }
}
