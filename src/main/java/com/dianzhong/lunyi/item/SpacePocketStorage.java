package com.dianzhong.lunyi.item;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.compat.ae2.Ae2Compat;
import com.dianzhong.lunyi.item.GoldenScepterItem.SpaceSettings;
import com.dianzhong.lunyi.network.ScepterChunkRefreshPayload;
import com.dianzhong.lunyi.network.ScepterPreviewPayload;
import com.dianzhong.lunyi.network.SpacePreviewPayload;
import com.dianzhong.lunyi.network.ScepterSpaceListPayload;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/**
 * 「世界权柄 · 空间权能」特殊静止口袋空间存储引擎：
 * <ul>
 *   <li>支持裁取最大 64×256×64 的选区并剪切收纳进世界独立的 GZIP 压缩静态口袋（{@code <world>/data/ae2_lunyi_space/}）；</li>
 *   <li>完整保留选区内所有方块状态、方块实体 NBT（箱子、AE 驱动器、模组机器、告示牌等）与非玩家实体 NBT，无视且不搬运 FTB 地图认领区块数据；</li>
 *   <li>收纳后原世界区域清空，选区内容在特殊空间中完全静止（零刻运算、零事件触发）；</li>
 *   <li>玩家在空间仓库页面选定一条收纳样本后，Shift+右键方块将其原样放出至目标位置并从仓库移出。</li>
 * </ul>
 */
public final class SpacePocketStorage {
    private static final String DIR_NAME = "ae2_lunyi_space";
    public static final int MAX_NAME_LENGTH = 48;
    private static final String INDEX_FILE = "index.nbt";
    private static final BlockState AIR_STATE = Blocks.AIR.defaultBlockState();
    private static final EnumSet<Heightmap.Types> ALL_HEIGHTMAPS = EnumSet.of(
            Heightmap.Types.MOTION_BLOCKING,
            Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
            Heightmap.Types.OCEAN_FLOOR,
            Heightmap.Types.WORLD_SURFACE);

    private SpacePocketStorage() {}

    /** 保存在空间仓库索引中的轻量摘要（用于同步到客户端列表界面）。 */
    public record SpaceSnapshotMeta(
            String id,
            String name,
            int sizeX,
            int sizeY,
            int sizeZ,
            int blockCount,
            int entityCount,
            String sourceDimension,
            long capturedAtEpochMs
    ) {
        public CompoundTag toTag() {
            CompoundTag t = new CompoundTag();
            t.putString("id", id);
            t.putString("name", name);
            t.putInt("sx", sizeX);
            t.putInt("sy", sizeY);
            t.putInt("sz", sizeZ);
            t.putInt("blocks", blockCount);
            t.putInt("entities", entityCount);
            t.putString("dim", sourceDimension);
            t.putLong("time", capturedAtEpochMs);
            return t;
        }

        public static SpaceSnapshotMeta fromTag(CompoundTag t) {
            return new SpaceSnapshotMeta(
                    t.getString("id"),
                    t.getString("name"),
                    t.getInt("sx"),
                    t.getInt("sy"),
                    t.getInt("sz"),
                    t.getInt("blocks"),
                    t.getInt("entities"),
                    t.getString("dim"),
                    t.getLong("time"));
        }
    }

    private static Path storageDir(MinecraftServer server) {
        Path dir = server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(DIR_NAME);
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            ae2lunyi.LOGGER.error("Failed to create space pocket storage directory {}", dir, e);
        }
        return dir;
    }

    /** 读取当前世界特殊空间中全部已收纳选区的元数据列表（按最新在前排序）。 */
    public static synchronized List<SpaceSnapshotMeta> listSnapshots(MinecraftServer server) {
        Path indexPath = storageDir(server).resolve(INDEX_FILE);
        List<SpaceSnapshotMeta> result = new ArrayList<>();
        if (!Files.exists(indexPath)) return result;
        try {
            CompoundTag root = NbtIo.readCompressed(indexPath, NbtAccounter.unlimitedHeap());
            ListTag list = root.getList("entries", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                SpaceSnapshotMeta meta = SpaceSnapshotMeta.fromTag(list.getCompound(i));
                if (!meta.id().isEmpty()) {
                    result.add(meta);
                }
            }
        } catch (Exception e) {
            ae2lunyi.LOGGER.error("Failed to read space pocket index", e);
        }
        return result;
    }

    private static synchronized void saveIndex(MinecraftServer server, List<SpaceSnapshotMeta> list) {
        Path indexPath = storageDir(server).resolve(INDEX_FILE);
        CompoundTag root = new CompoundTag();
        ListTag entries = new ListTag();
        for (SpaceSnapshotMeta meta : list) {
            entries.add(meta.toTag());
        }
        root.put("entries", entries);
        try {
            NbtIo.writeCompressed(root, indexPath);
        } catch (IOException e) {
            ae2lunyi.LOGGER.error("Failed to save space pocket index", e);
        }
    }

    public static void syncListToPlayer(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        PacketDistributor.sendToPlayer(player, new ScepterSpaceListPayload(listSnapshots(server)));
    }

    /** 删除一条收纳记录（若玩家主动清理仓库）。 */
    public static synchronized boolean deleteSnapshot(ServerPlayer player, String snapshotId) {
        MinecraftServer server = player.getServer();
        if (server == null || snapshotId == null || snapshotId.isEmpty()) return false;
        List<SpaceSnapshotMeta> list = listSnapshots(server);
        boolean removed = list.removeIf(m -> m.id().equals(snapshotId));
        if (!removed) return false;
        saveIndex(server, list);
        try {
            Files.deleteIfExists(storageDir(server).resolve(snapshotId + ".dat"));
        } catch (IOException ignored) {
        }
        PacketDistributor.sendToAllPlayers(new ScepterPreviewPayload.RemovedSpaceSnapshot(snapshotId));
        syncListToPlayer(player);
        return true;
    }

    // ------------------------------------------------------------------
    // 收纳（剪切进入特殊静止空间，保留全部方块/方块实体/生物 NBT，无视 FTB 认领）
    // ------------------------------------------------------------------

    public static synchronized boolean captureSelectedRegion(ServerPlayer player, ItemStack scepter, String name) {
        name = name.strip();
        if (name.isEmpty() || name.length() > MAX_NAME_LENGTH || !net.minecraft.util.StringUtil.filterText(name).equals(name)) return false;
        SpaceSettings ss = GoldenScepterItem.readSpaceSettings(scepter);
        if (!ss.hasFullSelection()) {
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.space_no_selection").withStyle(ChatFormatting.YELLOW),
                    true);
            return false;
        }
        if (!ss.isSelectionSpanValid()) {
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.space_too_large",
                            ss.selectionSpanX(), ss.selectionSpanY(), ss.selectionSpanZ(),
                            GoldenScepterItem.MAX_SPACE_SPAN_XZ, GoldenScepterItem.MAX_SPACE_SPAN_Y,
                            GoldenScepterItem.MAX_SPACE_SPAN_XZ).withStyle(ChatFormatting.RED),
                    true);
            return false;
        }
        ServerLevel level = player.serverLevel();
        if (!ss.pos1().dimension().equals(level.dimension())) {
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.destr_wrong_dim").withStyle(ChatFormatting.YELLOW),
                    true);
            return false;
        }

        BlockPos p1 = ss.pos1().pos();
        BlockPos p2 = ss.pos2().pos();
        int minX = Math.min(p1.getX(), p2.getX());
        int maxX = Math.max(p1.getX(), p2.getX());
        int minY = Math.max(level.getMinBuildHeight(), Math.min(p1.getY(), p2.getY()));
        int maxY = Math.min(level.getMaxBuildHeight() - 1, Math.max(p1.getY(), p2.getY()));
        int minZ = Math.min(p1.getZ(), p2.getZ());
        int maxZ = Math.max(p1.getZ(), p2.getZ());
        if (minY > maxY) return false;

        int sizeX = maxX - minX + 1;
        int sizeY = maxY - minY + 1;
        int sizeZ = maxZ - minZ + 1;

        Reference2IntOpenHashMap<BlockState> paletteMap = new Reference2IntOpenHashMap<>();
        paletteMap.defaultReturnValue(-1);
        List<BlockState> palette = new ArrayList<>();
        palette.add(AIR_STATE);
        paletteMap.put(AIR_STATE, 0);

        int[] blockIndices = new int[sizeX * sizeY * sizeZ];
        ListTag beList = new ListTag();
        int nonAirBlocks = 0;

        int minCx = minX >> 4;
        int maxCx = maxX >> 4;
        int minCz = minZ >> 4;
        int maxCz = maxZ >> 4;
        var lightEngine = level.getLightEngine();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

        // 1. 按区块直读直写：记录完整方块状态与方块实体 NBT 后立即静音清空原位（不掉落、不触发连锁事件）
        for (int cz = minCz; cz <= maxCz; cz++) {
            for (int cx = minCx; cx <= maxCx; cx++) {
                LevelChunk chunk = level.getChunk(cx, cz);
                LevelChunkSection[] sections = chunk.getSections();
                int cMinX = Math.max(minX, cx << 4);
                int cMaxX = Math.min(maxX, (cx << 4) + 15);
                int cMinZ = Math.max(minZ, cz << 4);
                int cMaxZ = Math.min(maxZ, (cz << 4) + 15);
                int minSecIdx = Math.max(0, chunk.getSectionIndex(minY));
                int maxSecIdx = Math.min(sections.length - 1, chunk.getSectionIndex(maxY));
                boolean chunkModified = false;

                for (int secIdx = maxSecIdx; secIdx >= minSecIdx; secIdx--) {
                    LevelChunkSection section = sections[secIdx];
                    if (section.hasOnlyAir()) continue;
                    int secY = chunk.getSectionYFromSectionIndex(secIdx);
                    int yTop = Math.min(maxY, (secY << 4) + 15);
                    int yBot = Math.max(minY, secY << 4);
                    boolean sectionTouched = false;

                    for (int y = yTop; y >= yBot; y--) {
                        int ly = y & 15;
                        int ry = y - minY;
                        for (int z = cMinZ; z <= cMaxZ; z++) {
                            int lz = z & 15;
                            int rz = z - minZ;
                            int rowOffset = (ry * sizeZ + rz) * sizeX;
                            for (int x = cMinX; x <= cMaxX; x++) {
                                int lx = x & 15;
                                BlockState state = section.getBlockState(lx, ly, lz);
                                if (state.isAir()) continue;

                                int palId = paletteMap.getInt(state);
                                if (palId < 0) {
                                    palId = palette.size();
                                    palette.add(state);
                                    paletteMap.put(state, palId);
                                }
                                blockIndices[rowOffset + (x - minX)] = palId;
                                nonAirBlocks++;

                                if (state.hasBlockEntity()) {
                                    cursor.set(x, y, z);
                                    BlockEntity be = chunk.getBlockEntity(cursor);
                                    if (be != null) {
                                        CompoundTag beTag = be.saveWithFullMetadata(level.registryAccess());
                                        CompoundTag entry = new CompoundTag();
                                        entry.putInt("rx", x - minX);
                                        entry.putInt("ry", ry);
                                        entry.putInt("rz", rz);
                                        entry.put("data", beTag);
                                        beList.add(entry);

                                        if (be instanceof Container c) {
                                            c.clearContent();
                                        }
                                        BlockPos immPos = cursor.immutable();
                                        Ae2Compat.removeWirelessLink(level, immPos);
                                        chunk.removeBlockEntity(immPos);
                                    }
                                }

                                section.setBlockState(lx, ly, lz, AIR_STATE, false);
                                sectionTouched = true;
                                if (state.getLightEmission() > 0) {
                                    cursor.set(x, y, z);
                                    lightEngine.checkBlock(cursor);
                                }
                            }
                        }
                    }

                    if (sectionTouched) {
                        chunkModified = true;
                        if (section.hasOnlyAir()) {
                            lightEngine.updateSectionStatus(SectionPos.of(cx, secY, cz), true);
                        }
                    }
                }

                if (chunkModified) {
                    finalizeAndSyncChunk(level, chunk, cMinX, cMaxX, cMinZ, cMaxZ, minY, maxY, cursor);
                }
            }
        }

        // 2. 收纳选区内所有非玩家实体（完整保存 NBT 与相对坐标，随后从世界移除进入完全静止状态）
        AABB aabb = new AABB(minX, minY, minZ, maxX + 1.0, maxY + 1.0, maxZ + 1.0);
        List<Entity> entities = level.getEntities((Entity) null, aabb,
                e -> !(e instanceof Player) && e.isAlive() && !e.isPassenger());
        ListTag entityList = new ListTag();
        int capturedEntities = 0;
        for (Entity entity : entities) {
            CompoundTag raw = new CompoundTag();
            if (entity.save(raw)) {
                CompoundTag entry = new CompoundTag();
                entry.putDouble("rx", entity.getX() - minX);
                entry.putDouble("ry", entity.getY() - minY);
                entry.putDouble("rz", entity.getZ() - minZ);
                entry.put("data", raw);
                entityList.add(entry);
                capturedEntities++;
                discardEntityTree(entity);
            }
        }

        if (nonAirBlocks == 0 && capturedEntities == 0) {
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.space_empty_region").withStyle(ChatFormatting.YELLOW),
                    true);
            return false;
        }

        // 3. 写入特殊静止空间压缩文件并更新索引
        MinecraftServer server = level.getServer();
        String id = UUID.randomUUID().toString();
        List<SpaceSnapshotMeta> index = listSnapshots(server);
        String dimPath = level.dimension().location().getPath();
        SpaceSnapshotMeta meta = new SpaceSnapshotMeta(
                id, name, sizeX, sizeY, sizeZ, nonAirBlocks, capturedEntities, dimPath, System.currentTimeMillis());

        CompoundTag dataTag = new CompoundTag();
        dataTag.putInt("sx", sizeX);
        dataTag.putInt("sy", sizeY);
        dataTag.putInt("sz", sizeZ);
        ListTag palTag = new ListTag();
        for (BlockState state : palette) {
            palTag.add(NbtUtils.writeBlockState(state));
        }
        dataTag.put("palette", palTag);
        dataTag.putIntArray("blocks", blockIndices);
        dataTag.put("block_entities", beList);
        dataTag.put("entities", entityList);

        Path file = storageDir(server).resolve(id + ".dat");
        try {
            NbtIo.writeCompressed(dataTag, file);
        } catch (IOException e) {
            ae2lunyi.LOGGER.error("Failed to write space pocket snapshot {}", id, e);
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.space_io_error").withStyle(ChatFormatting.RED),
                    true);
            return false;
        }

        index.add(0, meta);
        saveIndex(server, index);

        // 通知客户端刷新区块渲染网格（防止 Sodium 留残影）
        broadcastChunkRefresh(level, minCx, maxCx, minCz, maxCz, minY, maxY);

        // 只清空选区，保留玩家原先的样本选择。
        SpaceSettings next = ss.clearSelection();
        GoldenScepterItem.writeSpaceSettings(scepter, next);
        player.inventoryMenu.broadcastChanges();
        syncListToPlayer(player);

        level.playSound(null, player.blockPosition(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.9F, 1.15F);
        player.displayClientMessage(
                Component.translatable("message.ae2_lunyi.scepter.space_captured",
                        sizeX, sizeY, sizeZ, nonAirBlocks, capturedEntities).withStyle(ChatFormatting.LIGHT_PURPLE),
                true);
        return true;
    }

    private static void discardEntityTree(Entity entity) {
        for (Entity passenger : List.copyOf(entity.getPassengers())) {
            discardEntityTree(passenger);
        }
        entity.discard();
    }

    // ------------------------------------------------------------------
    // 放出（Shift+右键方块将选中的空间样本原样放回世界，恢复全部 NBT 并移出仓库）
    // ------------------------------------------------------------------

    public static BlockPos releaseOrigin(BlockPos clickedPos, Direction clickedFace) {
        return clickedPos.relative(clickedFace);
    }

    public static synchronized List<SpacePreviewPayload> preview(ServerLevel level, String id, int requestId) {
        try {
            if (!UUID.fromString(id).toString().equals(id)) return List.of();
        } catch (IllegalArgumentException e) {
            return List.of();
        }
        Path file = storageDir(level.getServer()).resolve(id + ".dat");
        if (!Files.exists(file)) return List.of();

        CompoundTag data;
        try {
            data = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
        } catch (IOException e) {
            ae2lunyi.LOGGER.warn("Failed to read space snapshot preview {}", id, e);
            return List.of();
        }
        int sx = data.getInt("sx");
        int sy = data.getInt("sy");
        int sz = data.getInt("sz");
        if (sx <= 0 || sx > GoldenScepterItem.MAX_SPACE_SPAN_XZ
                || sy <= 0 || sy > GoldenScepterItem.MAX_SPACE_SPAN_Y
                || sz <= 0 || sz > GoldenScepterItem.MAX_SPACE_SPAN_XZ) return List.of();
        int[] indices = data.getIntArray("blocks");
        int volume = sx * sy * sz;
        if (indices.length < volume) return List.of();

        BlockState[] palette = readPalette(level, data);
        List<SpacePreviewPayload> slices = new ArrayList<>();
        for (int start = 0; start < volume; start += SpacePreviewPayload.SLICE_SIZE) {
            var states = new BlockState[Math.min(SpacePreviewPayload.SLICE_SIZE, volume - start)];
            for (int i = 0; i < states.length; i++) {
                int index = indices[start + i];
                states[i] = index >= 0 && index < palette.length ? palette[index] : AIR_STATE;
            }
            slices.add(new SpacePreviewPayload(requestId, sx, sy, sz, start, states));
        }
        return slices;
    }

    private static BlockState[] readPalette(ServerLevel level, CompoundTag data) {
        var blockLookup = level.holderLookup(Registries.BLOCK);
        ListTag palTag = data.getList("palette", Tag.TAG_COMPOUND);
        BlockState[] palette = new BlockState[Math.max(1, palTag.size())];
        palette[0] = AIR_STATE;
        for (int i = 0; i < palTag.size(); i++) {
            palette[i] = NbtUtils.readBlockState(blockLookup, palTag.getCompound(i));
        }
        return palette;
    }

    public static synchronized boolean releaseSelected(ServerPlayer player, ItemStack scepter,
                                                       BlockPos clickedPos, Direction clickedFace) {
        return releaseSelected(player, scepter, clickedPos, clickedFace, Rotation.NONE);
    }

    public static synchronized boolean releaseSelected(ServerPlayer player, ItemStack scepter,
                                                       BlockPos clickedPos, Direction clickedFace, Rotation rotation) {
        SpaceSettings ss = GoldenScepterItem.readSpaceSettings(scepter);
        String id = ss.selectedSnapshotId();
        if (id.isEmpty()) {
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.space_not_selected").withStyle(ChatFormatting.YELLOW),
                    true);
            return false;
        }

        ServerLevel level = player.serverLevel();
        MinecraftServer server = level.getServer();
        Path file = storageDir(server).resolve(id + ".dat");
        if (!Files.exists(file)) {
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.space_missing").withStyle(ChatFormatting.RED),
                    true);
            return false;
        }

        CompoundTag dataTag;
        try {
            dataTag = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
        } catch (Exception e) {
            ae2lunyi.LOGGER.error("Failed to read space pocket snapshot {}", id, e);
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.space_io_error").withStyle(ChatFormatting.RED),
                    true);
            return false;
        }

        int sizeX = dataTag.getInt("sx");
        int sizeY = dataTag.getInt("sy");
        int sizeZ = dataTag.getInt("sz");
        if (sizeX <= 0 || sizeY <= 0 || sizeZ <= 0) return false;

        BlockPos origin = releaseOrigin(clickedPos, clickedFace);
        if (origin.getY() < level.getMinBuildHeight() || origin.getY() + sizeY - 1 >= level.getMaxBuildHeight()) {
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.space_out_of_height",
                            origin.getY(), origin.getY() + sizeY - 1).withStyle(ChatFormatting.RED),
                    true);
            return false;
        }

        // 解析方块调色板
        BlockState[] palette = readPalette(level, dataTag);

        int[] blockIndices = dataTag.getIntArray("blocks");
        if (blockIndices.length < sizeX * sizeY * sizeZ) {
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.space_io_error").withStyle(ChatFormatting.RED),
                    true);
            return false;
        }

        var corner = new BlockPos(sizeX - 1, 0, sizeZ - 1).rotate(rotation);
        int minX = origin.getX() + Math.min(0, corner.getX());
        int minZ = origin.getZ() + Math.min(0, corner.getZ());
        if (rotation != Rotation.NONE) {
            for (int i = 0; i < palette.length; i++) palette[i] = palette[i].rotate(rotation);
            blockIndices = rotateIndices(blockIndices, sizeX, sizeY, sizeZ, rotation);
            sizeX = Math.abs(corner.getX()) + 1;
            sizeZ = Math.abs(corner.getZ()) + 1;
        }
        int maxX = minX + sizeX - 1;
        int minY = origin.getY();
        int maxY = minY + sizeY - 1;
        int maxZ = minZ + sizeZ - 1;
        int minCx = minX >> 4;
        int maxCx = maxX >> 4;
        int minCz = minZ >> 4;
        int maxCz = maxZ >> 4;
        var lightEngine = level.getLightEngine();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

        // 1. 写入全部方块状态（先清理目标区残留 BlockEntity）
        int placedBlocks = 0;
        for (int cz = minCz; cz <= maxCz; cz++) {
            for (int cx = minCx; cx <= maxCx; cx++) {
                LevelChunk chunk = level.getChunk(cx, cz);
                LevelChunkSection[] sections = chunk.getSections();
                int cMinX = Math.max(minX, cx << 4);
                int cMaxX = Math.min(maxX, (cx << 4) + 15);
                int cMinZ = Math.max(minZ, cz << 4);
                int cMaxZ = Math.min(maxZ, (cz << 4) + 15);
                int minSecIdx = Math.max(0, chunk.getSectionIndex(minY));
                int maxSecIdx = Math.min(sections.length - 1, chunk.getSectionIndex(maxY));

                for (int secIdx = minSecIdx; secIdx <= maxSecIdx; secIdx++) {
                    LevelChunkSection section = sections[secIdx];
                    boolean wasEmpty = section.hasOnlyAir();
                    int secY = chunk.getSectionYFromSectionIndex(secIdx);
                    int yBot = Math.max(minY, secY << 4);
                    int yTop = Math.min(maxY, (secY << 4) + 15);

                    for (int y = yBot; y <= yTop; y++) {
                        int ly = y & 15;
                        int ry = y - minY;
                        for (int z = cMinZ; z <= cMaxZ; z++) {
                            int lz = z & 15;
                            int rz = z - minZ;
                            int rowOffset = (ry * sizeZ + rz) * sizeX;
                            for (int x = cMinX; x <= cMaxX; x++) {
                                int lx = x & 15;
                                BlockState prev = section.getBlockState(lx, ly, lz);
                                if (prev.hasBlockEntity()) {
                                    cursor.set(x, y, z);
                                    chunk.removeBlockEntity(cursor.immutable());
                                }
                                int palId = blockIndices[rowOffset + (x - minX)];
                                BlockState nextState = (palId >= 0 && palId < palette.length) ? palette[palId] : AIR_STATE;
                                if (!nextState.isAir()) {
                                    placedBlocks++;
                                }
                                section.setBlockState(lx, ly, lz, nextState, false);
                                if (nextState.getLightEmission() > 0 || prev.getLightEmission() > 0) {
                                    cursor.set(x, y, z);
                                    lightEngine.checkBlock(cursor);
                                }
                            }
                        }
                    }

                    boolean nowEmpty = section.hasOnlyAir();
                    if (wasEmpty != nowEmpty) {
                        lightEngine.updateSectionStatus(SectionPos.of(cx, secY, cz), nowEmpty);
                    }
                }
            }
        }

        // 2. 完整恢复所有方块实体 NBT（自动重写新坐标 x/y/z）
        ListTag beList = dataTag.getList("block_entities", Tag.TAG_COMPOUND);
        List<BlockPos> restoredBePositions = new ArrayList<>(beList.size());
        for (int i = 0; i < beList.size(); i++) {
            CompoundTag entry = beList.getCompound(i);
            int rx = entry.getInt("rx");
            int ry = entry.getInt("ry");
            int rz = entry.getInt("rz");
            BlockPos targetPos = origin.offset(new BlockPos(rx, ry, rz).rotate(rotation));
            BlockState placedState = level.getBlockState(targetPos);
            if (!placedState.hasBlockEntity()) continue;

            CompoundTag beData = entry.getCompound("data").copy();
            beData.putInt("x", targetPos.getX());
            beData.putInt("y", targetPos.getY());
            beData.putInt("z", targetPos.getZ());
            try {
                BlockEntity be = BlockEntity.loadStatic(targetPos, placedState, beData, level.registryAccess());
                if (be != null) {
                    level.setBlockEntity(be);
                    be.setChanged();
                    restoredBePositions.add(targetPos);
                }
            } catch (Throwable t) {
                ae2lunyi.LOGGER.warn("Failed to restore BlockEntity at {} from space snapshot {}", targetPos, id, t);
            }
        }

        // 3. 统一重建高度图、天光表、下发完整区块包（含方块实体数据）并触发客户端网格刷新
        for (int cz = minCz; cz <= maxCz; cz++) {
            for (int cx = minCx; cx <= maxCx; cx++) {
                LevelChunk chunk = level.getChunk(cx, cz);
                int cMinX = Math.max(minX, cx << 4);
                int cMaxX = Math.min(maxX, (cx << 4) + 15);
                int cMinZ = Math.max(minZ, cz << 4);
                int cMaxZ = Math.min(maxZ, (cz << 4) + 15);
                finalizeAndSyncChunk(level, chunk, cMinX, cMaxX, cMinZ, cMaxZ, minY, maxY, cursor);
            }
        }
        broadcastChunkRefresh(level, minCx, maxCx, minCz, maxCz, minY, maxY);

        // 3.5 若权柄开启了 AE 自动连接（创世模式同样生效），自动为释放出的 AE 方块建立无频道远程连线
        GlobalPos autoConnectTarget = GoldenScepterItem.getAutoConnectTarget(player, scepter);
        if (autoConnectTarget != null && !restoredBePositions.isEmpty()) {
            for (BlockPos targetPos : restoredBePositions) {
                if (Ae2Compat.isPotentialAeBlock(level, targetPos)) {
                    Ae2Compat.queueAutoConnectBlockSilent(level, targetPos, autoConnectTarget);
                }
            }
        }

        // 4. 完整恢复所有被静止收纳的实体（自动平移坐标与防止 UUID 冲突）
        ListTag entityList = dataTag.getList("entities", Tag.TAG_COMPOUND);
        int restoredEntities = 0;
        for (int i = 0; i < entityList.size(); i++) {
            CompoundTag entry = entityList.getCompound(i);
            var target = rotateEntity(origin, entry.getDouble("rx"), entry.getDouble("ry"), entry.getDouble("rz"), rotation);
            double tx = target.x, ty = target.y, tz = target.z;
            CompoundTag raw = entry.getCompound("data").copy();
            if (raw.hasUUID("UUID") && level.getEntity(raw.getUUID("UUID")) != null) {
                raw.remove("UUID");
            }
            ListTag posTag = new ListTag();
            posTag.add(DoubleTag.valueOf(tx));
            posTag.add(DoubleTag.valueOf(ty));
            posTag.add(DoubleTag.valueOf(tz));
            raw.put("Pos", posTag);
            try {
                Entity spawned = EntityType.loadEntityRecursive(raw, level, e -> {
                    e.moveTo(tx, ty, tz, e.rotate(rotation), e.getXRot());
                    if (rotation != Rotation.NONE) {
                        var velocity = e.getDeltaMovement();
                        e.setDeltaMovement(velocity.yRot(-rotation.ordinal() * ((float) Math.PI / 2)));
                    }
                    return e;
                });
                if (spawned != null && level.tryAddFreshEntityWithPassengers(spawned)) {
                    restoredEntities++;
                }
            } catch (Throwable t) {
                ae2lunyi.LOGGER.warn("Failed to restore entity from space snapshot {}", id, t);
            }
        }

        // 5. 放出后从仓库移出该样本（剪切模式）并同步列表
        List<SpaceSnapshotMeta> index = listSnapshots(server);
        index.removeIf(m -> m.id().equals(id));
        saveIndex(server, index);
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
        }

        GoldenScepterItem.writeSpaceSettings(scepter, ss.withSelectedSnapshot(""));
        player.inventoryMenu.broadcastChanges();
        PacketDistributor.sendToAllPlayers(new ScepterPreviewPayload.RemovedSpaceSnapshot(id));
        syncListToPlayer(player);

        level.playSound(null, origin, SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.9F, 1.3F);
        player.displayClientMessage(
                Component.translatable("message.ae2_lunyi.scepter.space_released",
                        sizeX, sizeY, sizeZ, placedBlocks, restoredEntities).withStyle(ChatFormatting.LIGHT_PURPLE),
                true);
        return true;
    }

    // Re-index into the existing chunk writer's positive X/Z order without moving the pivot.
    static int[] rotateIndices(int[] source, int sx, int sy, int sz, Rotation rotation) {
        int[] result = new int[sx * sy * sz];
        for (int z = 0; z < sz; z++) {
            for (int x = 0; x < sx; x++) {
                int index = switch (rotation) {
                    case NONE -> z * sx + x;
                    case CLOCKWISE_90 -> x * sz + sz - 1 - z;
                    case CLOCKWISE_180 -> (sz - 1 - z) * sx + sx - 1 - x;
                    case COUNTERCLOCKWISE_90 -> (sx - 1 - x) * sz + z;
                };
                for (int y = 0; y < sy; y++) {
                    result[y * sx * sz + index] = source[(y * sz + z) * sx + x];
                }
            }
        }
        return result;
    }

    static Vec3 rotateEntity(BlockPos origin, double x, double y, double z, Rotation rotation) {
        return StructureTemplate.transform(new Vec3(x, y, z), Mirror.NONE, rotation, BlockPos.ZERO)
                .add(Vec3.atLowerCornerOf(origin));
    }

    private static void finalizeAndSyncChunk(ServerLevel level, LevelChunk chunk,
                                             int cMinX, int cMaxX, int cMinZ, int cMaxZ,
                                             int minY, int maxY, BlockPos.MutableBlockPos cursor) {
        Heightmap.primeHeightmaps(chunk, ALL_HEIGHTMAPS);
        chunk.initializeLightSources();
        chunk.setUnsaved(true);

        var lightEngine = level.getLightEngine();
        int floorY = Math.max(level.getMinBuildHeight(), minY - 1);
        int ceilY = Math.min(level.getMaxBuildHeight() - 1, maxY);
        for (int z = cMinZ; z <= cMaxZ; z++) {
            for (int x = cMinX; x <= cMaxX; x++) {
                cursor.set(x, floorY, z);
                lightEngine.checkBlock(cursor);
                if (ceilY != floorY) {
                    cursor.set(x, ceilY, z);
                    lightEngine.checkBlock(cursor);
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

    private static void broadcastChunkRefresh(ServerLevel level, int minCx, int maxCx, int minCz, int maxCz,
                                              int minY, int maxY) {
        int minSecY = SectionPos.blockToSectionCoord(minY);
        int maxSecY = SectionPos.blockToSectionCoord(maxY);
        PacketDistributor.sendToPlayersInDimension(level,
                new ScepterChunkRefreshPayload(minCx, maxCx, minCz, maxCz, minSecY, maxSecY));
    }
}
