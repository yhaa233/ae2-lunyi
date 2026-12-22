package com.dianzhong.lunyi.item;

import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/**
 * 世界权柄时间加速上下文与单 tick 广播包合并/去重引擎。
 * <p>
 * 仅在 {@link TimeAuthorityManager} 执行额外加速 tick 期间生效：
 * <ul>
 *   <li>将同一加速 tick 内同一位置、同一类型的区块/附近/实体广播包（含 GeckoLib 动画触发包）合并为最新 1 条，
 *       在该 tick 末尾统一发出，防止高速加速打爆联机通道或卡死客户端渲染队列；</li>
 *   <li>对加速期间同一位置同类型的粒子与音效每 tick 最多放行 1 次；</li>
 *   <li>非加速期间零拦截、零额外对象分配；绝不触碰心跳包、容器同步包或玩家直接发包。</li>
 * </ul>
 */
public final class TimeAuthorityPacketCoalescer {
    private static final int MAX_COALESCED_ENTRIES = 4096;
    private static final int MAX_VISUAL_ENTRIES = 4096;
    private static final CustomPacketPayload[] EMPTY_PAYLOADS = new CustomPacketPayload[0];

    private static final ThreadLocal<Integer> ACCEL_DEPTH = ThreadLocal.withInitial(() -> 0);
    private static final ThreadLocal<BlockPos> CURRENT_BLOCK_POS = new ThreadLocal<>();

    private record ChunkPacketKey(
            ResourceKey<Level> dimension,
            long chunkPos,
            long blockPos,
            ResourceLocation payloadId,
            String subKey
    ) {}

    private record NearPacketKey(
            ResourceKey<Level> dimension,
            int bx,
            int by,
            int bz,
            ResourceLocation payloadId,
            String subKey
    ) {}

    private record EntityPacketKey(
            ResourceKey<Level> dimension,
            int entityId,
            boolean includeSelf,
            ResourceLocation payloadId,
            String subKey
    ) {}

    private record VisualKey(
            ResourceKey<Level> dimension,
            int bx,
            int by,
            int bz,
            ResourceLocation id
    ) {}

    private record PayloadMeta(@Nullable Method posMethod, @Nullable Method controllerMethod) {
        static final PayloadMeta NONE = new PayloadMeta(null, null);
    }

    private static final ConcurrentHashMap<Class<?>, PayloadMeta> PAYLOAD_META_CACHE = new ConcurrentHashMap<>();

    private static final Map<ChunkPacketKey, Runnable> CHUNK_PACKETS = new LinkedHashMap<>();
    private static final Map<NearPacketKey, Runnable> NEAR_PACKETS = new LinkedHashMap<>();
    private static final Map<EntityPacketKey, Runnable> ENTITY_PACKETS = new LinkedHashMap<>();
    private static final Set<VisualKey> SEEN_PARTICLES = new HashSet<>();
    private static final Set<VisualKey> SEEN_SOUNDS = new HashSet<>();

    interface PacketDispatcher {
        void sendChunk(ServerLevel level, ChunkPos chunkPos, CustomPacketPayload payload);
        void sendNear(ServerLevel level, @Nullable ServerPlayer excluded, double x, double y, double z,
                      double radius, CustomPacketPayload payload);
        void sendEntity(Entity entity, boolean includeSelf, CustomPacketPayload payload);
    }

    private static final PacketDispatcher DEFAULT_DISPATCHER = new PacketDispatcher() {
        @Override
        public void sendChunk(ServerLevel level, ChunkPos chunkPos, CustomPacketPayload payload) {
            PacketDistributor.sendToPlayersTrackingChunk(level, chunkPos, payload, EMPTY_PAYLOADS);
        }

        @Override
        public void sendNear(ServerLevel level, @Nullable ServerPlayer excluded, double x, double y, double z,
                             double radius, CustomPacketPayload payload) {
            PacketDistributor.sendToPlayersNear(level, excluded, x, y, z, radius, payload, EMPTY_PAYLOADS);
        }

        @Override
        public void sendEntity(Entity entity, boolean includeSelf, CustomPacketPayload payload) {
            if (includeSelf) {
                PacketDistributor.sendToPlayersTrackingEntityAndSelf(entity, payload, EMPTY_PAYLOADS);
            } else {
                PacketDistributor.sendToPlayersTrackingEntity(entity, payload, EMPTY_PAYLOADS);
            }
        }
    };

    private static volatile PacketDispatcher dispatcher = DEFAULT_DISPATCHER;

    private TimeAuthorityPacketCoalescer() {}

    public static boolean isInAcceleratedTick() {
        return ACCEL_DEPTH.get() > 0;
    }

    @Nullable
    public static BlockPos enterAcceleratedTick(@Nullable BlockPos pos) {
        BlockPos previous = CURRENT_BLOCK_POS.get();
        ACCEL_DEPTH.set(ACCEL_DEPTH.get() + 1);
        if (pos != null) {
            CURRENT_BLOCK_POS.set(pos);
        }
        return previous;
    }

    public static void exitAcceleratedTick(@Nullable BlockPos previousPos) {
        int next = ACCEL_DEPTH.get() - 1;
        if (next <= 0) {
            ACCEL_DEPTH.remove();
            CURRENT_BLOCK_POS.remove();
        } else {
            ACCEL_DEPTH.set(next);
            if (previousPos != null) {
                CURRENT_BLOCK_POS.set(previousPos);
            } else {
                CURRENT_BLOCK_POS.remove();
            }
        }
    }

    public static void enqueueChunkPacket(ServerLevel level, ChunkPos chunkPos,
                                          CustomPacketPayload payload, CustomPacketPayload... payloads) {
        if (level == null || chunkPos == null) {
            return;
        }
        recordChunkPayload(level, chunkPos, payload);
        if (payloads != null) {
            for (CustomPacketPayload extra : payloads) {
                recordChunkPayload(level, chunkPos, extra);
            }
        }
    }

    private static void recordChunkPayload(ServerLevel level, ChunkPos chunkPos, @Nullable CustomPacketPayload payload) {
        if (payload == null) {
            return;
        }
        ResourceLocation id = payload.type().id();
        long blockKey = resolveBlockPosKey(payload);
        String subKey = resolveSubKey(payload);
        ChunkPacketKey key = new ChunkPacketKey(level.dimension(), chunkPos.toLong(), blockKey, id, subKey);
        if (CHUNK_PACKETS.containsKey(key) || CHUNK_PACKETS.size() < MAX_COALESCED_ENTRIES) {
            CHUNK_PACKETS.put(key, () -> dispatcher.sendChunk(level, chunkPos, payload));
        }
    }

    public static void enqueueNearPacket(ServerLevel level, @Nullable ServerPlayer excluded,
                                         double x, double y, double z, double radius,
                                         CustomPacketPayload payload, CustomPacketPayload... payloads) {
        if (level == null) {
            return;
        }
        recordNearPayload(level, excluded, x, y, z, radius, payload);
        if (payloads != null) {
            for (CustomPacketPayload extra : payloads) {
                recordNearPayload(level, excluded, x, y, z, radius, extra);
            }
        }
    }

    private static void recordNearPayload(ServerLevel level, @Nullable ServerPlayer excluded,
                                          double x, double y, double z, double radius,
                                          @Nullable CustomPacketPayload payload) {
        if (payload == null) {
            return;
        }
        NearPacketKey key = new NearPacketKey(
                level.dimension(), Mth.floor(x), Mth.floor(y), Mth.floor(z),
                payload.type().id(), resolveSubKey(payload));
        if (NEAR_PACKETS.containsKey(key) || NEAR_PACKETS.size() < MAX_COALESCED_ENTRIES) {
            NEAR_PACKETS.put(key, () -> dispatcher.sendNear(level, excluded, x, y, z, radius, payload));
        }
    }

    public static void enqueueEntityPacket(Entity entity, boolean includeSelf,
                                           CustomPacketPayload payload, CustomPacketPayload... payloads) {
        if (entity == null || entity.level() == null) {
            return;
        }
        recordEntityPayload(entity, includeSelf, payload);
        if (payloads != null) {
            for (CustomPacketPayload extra : payloads) {
                recordEntityPayload(entity, includeSelf, extra);
            }
        }
    }

    private static void recordEntityPayload(Entity entity, boolean includeSelf, @Nullable CustomPacketPayload payload) {
        if (payload == null) {
            return;
        }
        EntityPacketKey key = new EntityPacketKey(
                entity.level().dimension(), entity.getId(), includeSelf,
                payload.type().id(), resolveSubKey(payload));
        if (ENTITY_PACKETS.containsKey(key) || ENTITY_PACKETS.size() < MAX_COALESCED_ENTRIES) {
            ENTITY_PACKETS.put(key, () -> dispatcher.sendEntity(entity, includeSelf, payload));
        }
    }

    public static boolean shouldAllowParticle(ServerLevel level, ParticleOptions options, double x, double y, double z) {
        if (level == null || options == null) {
            return true;
        }
        if (SEEN_PARTICLES.size() >= MAX_VISUAL_ENTRIES) {
            return false;
        }
        ResourceLocation id = BuiltInRegistries.PARTICLE_TYPE.getKey(options.getType());
        if (id == null) {
            return true;
        }
        return SEEN_PARTICLES.add(new VisualKey(level.dimension(), Mth.floor(x), Mth.floor(y), Mth.floor(z), id));
    }

    public static boolean shouldAllowSound(ServerLevel level, double x, double y, double z, Holder<SoundEvent> sound) {
        if (level == null || sound == null) {
            return true;
        }
        if (SEEN_SOUNDS.size() >= MAX_VISUAL_ENTRIES) {
            return false;
        }
        ResourceLocation id = sound.unwrapKey()
                .map(ResourceKey::location)
                .orElseGet(() -> sound.value().getLocation());
        return SEEN_SOUNDS.add(new VisualKey(level.dimension(), Mth.floor(x), Mth.floor(y), Mth.floor(z), id));
    }

    /** 在服务端加速 tick 结束后统一冲刷所有合并后的广播包，并清空本 tick 去重表。 */
    public static void flushCoalescedPackets() {
        // 防御：确保冲刷期间不会重新被加速上下文拦截
        ACCEL_DEPTH.remove();
        CURRENT_BLOCK_POS.remove();
        try {
            if (!CHUNK_PACKETS.isEmpty()) {
                for (Runnable task : CHUNK_PACKETS.values()) {
                    runSafe(task);
                }
            }
            if (!NEAR_PACKETS.isEmpty()) {
                for (Runnable task : NEAR_PACKETS.values()) {
                    runSafe(task);
                }
            }
            if (!ENTITY_PACKETS.isEmpty()) {
                for (Runnable task : ENTITY_PACKETS.values()) {
                    runSafe(task);
                }
            }
        } finally {
            CHUNK_PACKETS.clear();
            NEAR_PACKETS.clear();
            ENTITY_PACKETS.clear();
            SEEN_PARTICLES.clear();
            SEEN_SOUNDS.clear();
        }
    }

    public static void clearAll() {
        ACCEL_DEPTH.remove();
        CURRENT_BLOCK_POS.remove();
        CHUNK_PACKETS.clear();
        NEAR_PACKETS.clear();
        ENTITY_PACKETS.clear();
        SEEN_PARTICLES.clear();
        SEEN_SOUNDS.clear();
    }

    static int pendingPacketCount() {
        return CHUNK_PACKETS.size() + NEAR_PACKETS.size() + ENTITY_PACKETS.size();
    }

    static void setDispatcherForTest(@Nullable PacketDispatcher custom) {
        dispatcher = custom != null ? custom : DEFAULT_DISPATCHER;
    }

    private static void runSafe(Runnable task) {
        try {
            task.run();
        } catch (Throwable ignored) {
        }
    }

    private static long resolveBlockPosKey(CustomPacketPayload payload) {
        PayloadMeta meta = payloadMeta(payload.getClass());
        if (meta.posMethod() != null) {
            try {
                Object val = meta.posMethod().invoke(payload);
                if (val instanceof BlockPos bp) {
                    return bp.asLong();
                }
            } catch (Throwable ignored) {
            }
        }
        BlockPos current = CURRENT_BLOCK_POS.get();
        return current != null ? current.asLong() : Long.MIN_VALUE;
    }

    private static String resolveSubKey(CustomPacketPayload payload) {
        PayloadMeta meta = payloadMeta(payload.getClass());
        if (meta.controllerMethod() != null) {
            try {
                Object val = meta.controllerMethod().invoke(payload);
                if (val != null) {
                    return val.toString();
                }
            } catch (Throwable ignored) {
            }
        }
        return "";
    }

    private static PayloadMeta payloadMeta(Class<?> clazz) {
        return PAYLOAD_META_CACHE.computeIfAbsent(clazz, c -> {
            Method posM = null;
            Method ctrlM = null;
            try {
                Method m = c.getMethod("pos");
                if (BlockPos.class.isAssignableFrom(m.getReturnType())) {
                    posM = m;
                }
            } catch (NoSuchMethodException ignored) {
            }
            try {
                Method m = c.getMethod("controllerName");
                if (CharSequence.class.isAssignableFrom(m.getReturnType())) {
                    ctrlM = m;
                }
            } catch (NoSuchMethodException ignored) {
            }
            return (posM == null && ctrlM == null) ? PayloadMeta.NONE : new PayloadMeta(posM, ctrlM);
        });
    }
}
