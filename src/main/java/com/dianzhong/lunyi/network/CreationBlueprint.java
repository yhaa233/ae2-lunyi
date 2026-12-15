package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.item.GoldenScepterItem;
import com.dianzhong.lunyi.network.ScepterPreviewPayload.GhostBlock;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/** One generation run per selection. Explicit air and block entity data stay on the server. */
record CreationBlueprint(List<GhostBlock> blocks, List<BlockPos> air,
                         Long2ObjectOpenHashMap<CompoundTag> tags, BoundingBox bounds, List<Spawn> entities,
                         List<Marker> markers) {
    record Marker(BlockPos pos, long seed, StructurePreviewWorld.MarkerAction action) {}

    record TemplateEntity(StructureTemplate template, StructurePlaceSettings settings, Vec3 local, BlockPos block) {
        StructureTemplate.StructureEntityInfo process(ServerLevel level, Vec3 target, Rotation rotation, CompoundTag tag) {
            var placement = settings.copy().setRotation(settings.getRotation().getRotated(rotation));
            var delta = target.subtract(StructureTemplate.transformedVec3d(placement, local));
            var offset = new BlockPos((int) Math.round(delta.x), (int) Math.round(delta.y), (int) Math.round(delta.z));
            placement.setBoundingBox(template.getBoundingBox(placement, offset));
            var info = new StructureTemplate.StructureEntityInfo(local, block, tag);
            var processed = StructureTemplate.processEntityInfos(template, level, offset, placement, List.of(info));
            return processed.isEmpty() ? null : processed.getFirst();
        }
    }

    record Spawn(Vec3 pos, CompoundTag data, Mirror mirror, Rotation facing, boolean finalizeSpawn,
                 TemplateEntity processors) {
        void place(ServerLevel level, BlockPos origin, Rotation rotation) {
            var target = StructureTemplate.transform(pos, Mirror.NONE, rotation, BlockPos.ZERO)
                    .add(Vec3.atLowerCornerOf(origin));
            var tag = data.copy();
            if (processors != null) {
                var info = processors.process(level, target, rotation, tag);
                if (info == null) return;
                target = info.pos;
                tag = info.nbt.copy();
            }
            tag.remove("UUID");
            var entity = EntityType.loadEntityRecursive(tag, level, e -> e);
            if (entity == null) return;
            float yaw = entity.rotate(facing) + entity.mirror(mirror) - entity.getYRot();
            entity.moveTo(target.x, target.y, target.z, yaw, entity.getXRot());
            entity.setYRot(entity.rotate(rotation));
            if (finalizeSpawn && entity instanceof Mob mob) {
                mob.finalizeSpawn(level, level.getCurrentDifficultyAt(entity.blockPosition()), MobSpawnType.STRUCTURE, null);
            }
            level.tryAddFreshEntityWithPassengers(entity);
        }
    }

    static CreationBlueprint generate(ServerLevel level, ChunkPos source, String id) {
        var structure = GoldenScepterItem.findStructure(level, id);
        if (structure == null) return null;
        var start = GoldenScepterItem.generateStructureStart(level, structure, source);
        if (!start.isValid()) return null;
        var world = new StructurePreviewWorld(level, level.getSeed() ^ source.toLong());
        var writes = world.project(start, source);
        return normalize(writes, world.saveBlockEntities(), world.entities, world.markers);
    }

    static CreationBlueprint normalize(List<GhostBlock> writes, Long2ObjectOpenHashMap<CompoundTag> data,
                                       List<Spawn> spawns, List<Marker> markers) {
        BoundingBox box = null;
        for (var write : writes) {
            if (write.state().isAir()) continue;
            if (box == null) box = BoundingBox.fromCorners(write.offset(), write.offset());
            else box.encapsulate(write.offset());
        }
        if (box == null) return null;
        var origin = new BlockPos(box.minX(), box.minY(), box.minZ());
        var blocks = new ArrayList<GhostBlock>();
        var air = new ArrayList<BlockPos>();
        var tags = new Long2ObjectOpenHashMap<CompoundTag>();
        for (var write : writes) {
            if (!box.isInside(write.offset())) continue;
            var local = write.offset().subtract(origin);
            if (write.state().isAir()) {
                air.add(local);
            } else {
                blocks.add(new GhostBlock(local, write.state()));
                var tag = data.get(write.offset().asLong());
                if (tag != null) tags.put(local.asLong(), tag);
            }
        }
        var entities = spawns.stream().map(spawn -> new Spawn(
                spawn.pos.subtract(Vec3.atLowerCornerOf(origin)), spawn.data, spawn.mirror, spawn.facing, spawn.finalizeSpawn, spawn.processors)).toList();
        var localMarkers = markers.stream().map(marker -> new Marker(
                marker.pos.subtract(origin), marker.seed, marker.action)).toList();
        return new CreationBlueprint(blocks, air, tags,
                new BoundingBox(0, 0, 0, box.getXSpan() - 1, box.getYSpan() - 1, box.getZSpan() - 1), entities, localMarkers);
    }

    void send(int request, Consumer<ScepterPreviewPayload> send) {
        for (int i = 0; i < blocks.size(); i += ScepterPreviewPayload.PAGE_SIZE) {
            int end = Math.min(i + ScepterPreviewPayload.PAGE_SIZE, blocks.size());
            send.accept(new ScepterPreviewPayload(request, end == blocks.size(), blocks.subList(i, end)));
        }
    }

    boolean place(ServerLevel level, BlockPos origin, Rotation rotation) {
        return place(level, origin, rotation, null);
    }

    boolean place(ServerLevel level, BlockPos origin, Rotation rotation,
                  @org.jetbrains.annotations.Nullable net.minecraft.core.GlobalPos autoConnectTarget) {
        var opposite = origin.offset(new BlockPos(bounds.maxX(), bounds.maxY(), bounds.maxZ()).rotate(rotation));
        if (!Level.isInSpawnableBounds(origin) || !Level.isInSpawnableBounds(opposite)
                || level.isOutsideBuildHeight(origin) || level.isOutsideBuildHeight(opposite)) return false;
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        for (var offset : air) {
            level.setBlock(origin.offset(offset.rotate(rotation)), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), flags);
        }
        for (var block : blocks) {
            var pos = origin.offset(block.offset().rotate(rotation));
            var state = block.state().rotate(rotation);
            level.setBlock(pos, state, flags);
            var data = tags.get(block.offset().asLong());
            if (data != null) {
                var tag = data.copy();
                tag.putInt("x", pos.getX());
                tag.putInt("y", pos.getY());
                tag.putInt("z", pos.getZ());
                var entity = BlockEntity.loadStatic(pos, state, tag, level.registryAccess());
                if (entity != null) {
                    level.setBlockEntity(entity);
                    entity.setChanged();
                }
            }
            if (autoConnectTarget != null && state.hasBlockEntity()
                    && com.dianzhong.lunyi.compat.ae2.Ae2Compat.isPotentialAeBlock(level, pos)) {
                com.dianzhong.lunyi.compat.ae2.Ae2Compat.queueAutoConnectBlockSilent(level, pos, autoConnectTarget);
            }
            if (!state.getFluidState().isEmpty()) level.scheduleTick(pos, state.getFluidState().getType(), 1);
        }
        for (var spawn : entities) {
            try {
                spawn.place(level, origin, rotation);
            } catch (RuntimeException ex) {
                com.dianzhong.lunyi.ae2lunyi.LOGGER.warn("Could not place template entity at offset {}", spawn.pos, ex);
            }
        }
        for (var marker : markers) {
            var target = origin.offset(marker.pos.rotate(rotation));
            if (level.isOutsideBuildHeight(target) || !Level.isInSpawnableBounds(target)) continue;
            var chunk = new ChunkPos(target);
            var box = new BoundingBox(chunk.getMinBlockX(), level.getMinBuildHeight(), chunk.getMinBlockZ(),
                    chunk.getMaxBlockX(), level.getMaxBuildHeight() - 1, chunk.getMaxBlockZ());
            try {
                marker.action.run(target, level, net.minecraft.util.RandomSource.create(marker.seed), box);
            } catch (RuntimeException ex) {
                com.dianzhong.lunyi.ae2lunyi.LOGGER.warn("Could not apply structure marker at {}", target, ex);
            }
        }
        return true;
    }
}
