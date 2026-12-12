package com.dianzhong.lunyi.item;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.dianzhong.lunyi.network.RequestScepterPreviewPayload;
import com.dianzhong.lunyi.network.ScepterPreviewPayload;
import com.dianzhong.lunyi.network.SpacePreviewPayload;
import io.netty.buffer.Unpooled;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import com.dianzhong.lunyi.network.PlaceProjectionPayload;
import net.minecraft.world.level.storage.LevelResource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ScepterPreviewTest {
    @Test
    void rotatedSpaceIndicesAndEntityCentresAgreeWithTheAnchor() {
        int[] cells = java.util.stream.IntStream.range(0, 30).toArray();
        var origin = new BlockPos(-342, 253, 295);
        for (var rotation : Rotation.values()) {
            int[] rotated = SpacePocketStorage.rotateIndices(cells, 3, 2, 5, rotation);
            var corner = new BlockPos(2, 0, 4).rotate(rotation);
            for (int i : cells) {
                var p = new BlockPos(i % 3, i / 15, (i / 3) % 5);
                var spun = p.rotate(rotation);
                int row = spun.getZ() - Math.min(0, corner.getZ());
                int col = spun.getX() - Math.min(0, corner.getX());
                assertEquals(i, rotated[p.getY() * 15 + row * (Math.abs(corner.getX()) + 1) + col]);
                assertEquals(origin.offset(spun).getCenter(), SpacePocketStorage.rotateEntity(origin,
                        p.getX() + .5, p.getY() + .5, p.getZ() + .5, rotation));
            }
        }
    }


    @Test
    void snapshotUsesStoredDimensionsAndReleaseOrigin(@TempDir Path world) throws IOException {
        ServerLevel level = mock(ServerLevel.class);
        MinecraftServer server = mock(MinecraftServer.class);
        when(level.getServer()).thenReturn(server);
        when(server.getWorldPath(LevelResource.ROOT)).thenReturn(world);
        when(level.holderLookup(Registries.BLOCK)).thenReturn(BuiltInRegistries.BLOCK.asLookup());

        String id = UUID.randomUUID().toString();
        Path dir = Files.createDirectories(world.resolve("data/ae2_lunyi_space"));
        var snapshot = new CompoundTag();
        snapshot.putInt("sx", 4);
        snapshot.putInt("sy", 3);
        snapshot.putInt("sz", 5);
        var palette = new ListTag();
        palette.add(NbtUtils.writeBlockState(Blocks.AIR.defaultBlockState()));
        palette.add(NbtUtils.writeBlockState(Blocks.STONE.defaultBlockState()));
        snapshot.put("palette", palette);
        int[] states = new int[60];
        states[55] = 1;
        snapshot.putIntArray("blocks", states);
        NbtIo.writeCompressed(snapshot, dir.resolve(id + ".dat"));

        var preview = SpacePocketStorage.preview(level, id, 7).getFirst();
        assertEquals(7, preview.requestId());
        assertEquals(4, preview.sizeX());
        assertEquals(3, preview.sizeY());
        assertEquals(5, preview.sizeZ());
        assertEquals(Blocks.STONE.defaultBlockState(), preview.states()[55]);
        var origin = SpacePocketStorage.releaseOrigin(new BlockPos(-12, 80, -17), Direction.WEST);
        assertEquals(new BlockPos(-13, 80, -17), origin);
        assertTrue(SpacePocketStorage.preview(level, UUID.randomUUID().toString(), 8).isEmpty());
    }

    @Test
    void everySnapshotCellSurvivesStorageAndPacketRoundTrip(@TempDir Path world) throws IOException {
        var level = mock(ServerLevel.class);
        var server = mock(MinecraftServer.class);
        when(level.getServer()).thenReturn(server);
        when(server.getWorldPath(LevelResource.ROOT)).thenReturn(world);
        when(level.holderLookup(Registries.BLOCK)).thenReturn(BuiltInRegistries.BLOCK.asLookup());
        var dir = Files.createDirectories(world.resolve("data/ae2_lunyi_space"));
        var states = List.of(Blocks.AIR.defaultBlockState(), Blocks.GRASS_BLOCK.defaultBlockState(),
                Blocks.OAK_STAIRS.defaultBlockState(), Blocks.GLASS.defaultBlockState(), Blocks.OAK_LOG.defaultBlockState());
        var palette = new ListTag();
        for (var state : states) palette.add(NbtUtils.writeBlockState(state));
        for (var size : List.of(new BlockPos(35, 45, 30), new BlockPos(64, 256, 64))) {
            var snapshot = new CompoundTag();
            snapshot.putInt("sx", size.getX());
            snapshot.putInt("sy", size.getY());
            snapshot.putInt("sz", size.getZ());
            snapshot.put("palette", palette);
            int[] cells = new int[size.getX() * size.getY() * size.getZ()];
            int nonAir = size.getX() == 35 ? 8735 : cells.length;
            for (int i = 0; i < nonAir; i++) cells[i] = 1 + i % 4;
            snapshot.putIntArray("blocks", cells);
            var id = UUID.randomUUID().toString();
            NbtIo.writeCompressed(snapshot, dir.resolve(id + ".dat"));
            int received = 0;
            for (var slice : SpacePocketStorage.preview(level, id, 42)) {
                var buf = Unpooled.buffer();
                try {
                    SpacePreviewPayload.CODEC.encode(buf, slice);
                    assertTrue(buf.readableBytes() < 1_048_576);
                    var decoded = SpacePreviewPayload.CODEC.decode(buf);
                    assertEquals(received, decoded.start());
                    for (var state : decoded.states()) assertEquals(states.get(cells[received++]), state);
                    assertEquals(0, buf.readableBytes());
                } finally {
                    buf.release();
                }
            }
            assertEquals(cells.length, received);
        }
    }

    @Test
    void previewPacketsPreserveNegativeCoordinatesAndBlockStates() {
        var buf = Unpooled.buffer();
        try {
            var request = new RequestScepterPreviewPayload(12, true, "minecraft:village_plains",
                    Optional.of(new BlockPos(-31, -50, -17)));
            RequestScepterPreviewPayload.STREAM_CODEC.encode(buf, request);
            assertEquals(request, RequestScepterPreviewPayload.STREAM_CODEC.decode(buf));

            var place = new PlaceProjectionPayload(12, true, new BlockPos(-99, 20, 6), Direction.WEST, Rotation.CLOCKWISE_90);
            PlaceProjectionPayload.CODEC.encode(buf, place);
            assertEquals(place, PlaceProjectionPayload.CODEC.decode(buf));

            var preview = new ScepterPreviewPayload(12,
                    true,
                    List.of(new ScepterPreviewPayload.GhostBlock(new BlockPos(-45, -60, -31), Blocks.OAK_STAIRS.defaultBlockState())));
            ScepterPreviewPayload.STREAM_CODEC.encode(buf, preview);
            assertEquals(preview, ScepterPreviewPayload.STREAM_CODEC.decode(buf));
        } finally {
            buf.release();
        }
    }
}
