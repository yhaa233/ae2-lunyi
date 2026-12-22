package com.dianzhong.lunyi.item;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class TimeAuthorityCoalescerTest {

    public record FakeGeckoAnimPacket(BlockPos pos, String controllerName, String animName)
            implements CustomPacketPayload {
        static final Type<FakeGeckoAnimPacket> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath("geckolib", "blockentity_anim_trigger"));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    @AfterEach
    void cleanup() {
        TimeAuthorityPacketCoalescer.clearAll();
        TimeAuthorityPacketCoalescer.setDispatcherForTest(null);
    }

    @Test
    void coalesces2048IdenticalAnimPacketsToOneWhilePreservingDistinctBlocksAndControllers() {
        ServerLevel level = mock(ServerLevel.class);
        when(level.dimension()).thenReturn(Level.OVERWORLD);

        List<CustomPacketPayload> flushed = new ArrayList<>();
        TimeAuthorityPacketCoalescer.setDispatcherForTest(new TimeAuthorityPacketCoalescer.PacketDispatcher() {
            @Override
            public void sendChunk(ServerLevel lvl, ChunkPos chunkPos, CustomPacketPayload payload) {
                assertFalse(TimeAuthorityPacketCoalescer.isInAcceleratedTick());
                flushed.add(payload);
            }

            @Override
            public void sendNear(ServerLevel lvl, ServerPlayer excluded, double x, double y, double z,
                                 double radius, CustomPacketPayload payload) {
                flushed.add(payload);
            }

            @Override
            public void sendEntity(Entity entity, boolean includeSelf, CustomPacketPayload payload) {
                flushed.add(payload);
            }
        });

        BlockPos posA = new BlockPos(2, 64, 2);
        BlockPos posB = new BlockPos(4, 64, 4);
        ChunkPos sameChunk = new ChunkPos(posA);
        assertEquals(sameChunk, new ChunkPos(posB));

        BlockPos prev = TimeAuthorityPacketCoalescer.enterAcceleratedTick(posA);
        try {
            assertTrue(TimeAuthorityPacketCoalescer.isInAcceleratedTick());
            for (int i = 0; i < 2048; i++) {
                TimeAuthorityPacketCoalescer.enqueueChunkPacket(
                        level, sameChunk, new FakeGeckoAnimPacket(posA, "main", "anim_" + i));
            }
            // Different controller on same BlockPos must NOT clobber "main"
            TimeAuthorityPacketCoalescer.enqueueChunkPacket(
                    level, sameChunk, new FakeGeckoAnimPacket(posA, "aux", "aux_anim"));
            // Different BlockPos in same chunk must NOT clobber posA
            TimeAuthorityPacketCoalescer.enqueueChunkPacket(
                    level, sameChunk, new FakeGeckoAnimPacket(posB, "main", "other_machine"));
        } finally {
            TimeAuthorityPacketCoalescer.exitAcceleratedTick(prev);
        }

        assertFalse(TimeAuthorityPacketCoalescer.isInAcceleratedTick());
        assertEquals(3, TimeAuthorityPacketCoalescer.pendingPacketCount());

        TimeAuthorityPacketCoalescer.flushCoalescedPackets();
        assertEquals(0, TimeAuthorityPacketCoalescer.pendingPacketCount());
        assertEquals(3, flushed.size());
        assertEquals(new FakeGeckoAnimPacket(posA, "main", "anim_2047"), flushed.get(0));
        assertEquals(new FakeGeckoAnimPacket(posA, "aux", "aux_anim"), flushed.get(1));
        assertEquals(new FakeGeckoAnimPacket(posB, "main", "other_machine"), flushed.get(2));
    }

    @Test
    void contextResetsCleanlyOnExceptionAndNonAcceleratedPassthrough() {
        assertFalse(TimeAuthorityPacketCoalescer.isInAcceleratedTick());
        assertFalse(TimeAuthorityManager.isInAcceleratedTick());

        BlockPos pos = new BlockPos(10, 70, 10);
        assertThrows(IllegalStateException.class, () -> {
            BlockPos prev = TimeAuthorityPacketCoalescer.enterAcceleratedTick(pos);
            try {
                assertTrue(TimeAuthorityPacketCoalescer.isInAcceleratedTick());
                throw new IllegalStateException("boom");
            } finally {
                TimeAuthorityPacketCoalescer.exitAcceleratedTick(prev);
            }
        });

        assertFalse(TimeAuthorityPacketCoalescer.isInAcceleratedTick());
    }

    @Test
    void throttlesParticlesAndSoundsPerBlockPerTickAndResetsOnFlush() {
        ServerLevel level = mock(ServerLevel.class);
        when(level.dimension()).thenReturn(Level.OVERWORLD);

        assertTrue(TimeAuthorityPacketCoalescer.shouldAllowParticle(level, ParticleTypes.SMOKE, 1.2, 64.5, 3.8));
        assertFalse(TimeAuthorityPacketCoalescer.shouldAllowParticle(level, ParticleTypes.SMOKE, 1.9, 64.1, 3.1));
        assertTrue(TimeAuthorityPacketCoalescer.shouldAllowParticle(level, ParticleTypes.SMOKE, 2.1, 64.5, 3.8));

        Holder<net.minecraft.sounds.SoundEvent> sound = Holder.direct(SoundEvents.AMETHYST_BLOCK_CHIME);
        assertTrue(TimeAuthorityPacketCoalescer.shouldAllowSound(level, 5.1, 64.2, 5.9, sound));
        assertFalse(TimeAuthorityPacketCoalescer.shouldAllowSound(level, 5.8, 64.7, 5.2, sound));

        TimeAuthorityPacketCoalescer.flushCoalescedPackets();
        assertTrue(TimeAuthorityPacketCoalescer.shouldAllowParticle(level, ParticleTypes.SMOKE, 1.2, 64.5, 3.8));
        assertTrue(TimeAuthorityPacketCoalescer.shouldAllowSound(level, 5.1, 64.2, 5.9, sound));
    }

    @Test
    void msptBackpressureScalesBudgetSmoothlyAndProtectsOverloadedServer() {
        assertEquals(12_000_000L, TimeAuthorityManager.computeTickBudgetNanos(10_000_000L));
        assertEquals(12_000_000L, TimeAuthorityManager.computeTickBudgetNanos(25_000_000L));
        long mid = TimeAuthorityManager.computeTickBudgetNanos(33_500_000L);
        assertTrue(mid > 2_000_000L && mid < 12_000_000L);
        assertEquals(1_000_000L, TimeAuthorityManager.computeTickBudgetNanos(42_000_000L));
        assertEquals(1_000_000L, TimeAuthorityManager.computeTickBudgetNanos(47_000_000L));
        assertEquals(0L, TimeAuthorityManager.computeTickBudgetNanos(48_000_000L));
        assertEquals(0L, TimeAuthorityManager.computeTickBudgetNanos(60_000_000L));
    }
}
