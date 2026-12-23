package com.dianzhong.lunyi.item;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.block.ArmillaryKeystoneBlock;
import com.dianzhong.lunyi.block.ArmillaryPartBlock;
import com.dianzhong.lunyi.block.AstralProjectorBlock;
import com.dianzhong.lunyi.block.AstralPartBlock;
import com.dianzhong.lunyi.block.PrismCoreBlock;
import com.dianzhong.lunyi.block.WheelchairCpuBlock;
import com.dianzhong.lunyi.network.ScepterPreviewPayload.GhostBlock;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jetbrains.annotations.Nullable;

/** Offsets start at the middle of the entrance step, shared by the client ghost and server placement. */
public record BuilderPlan(List<GhostBlock> blocks, List<GhostBlock> previous) {
    public BuilderPlan(List<GhostBlock> blocks) {
        this(blocks, List.of());
    }

    public record Conflict(String reason, BlockPos pos) {}

    public record MaterialRequirement(Item item, int count) {}

    /** 按结构内实际方块统计搭建所需材料与数量（核心与模组方块优先，其余按数量降序）。 */
    public List<MaterialRequirement> materials() {
        var counts = new java.util.LinkedHashMap<Item, Integer>();
        for (var cell : blocks) {
            if (cell.state().isAir()) continue;
            Item item = cell.state().getBlock().asItem();
            if (item == Items.AIR) continue;
            counts.merge(item, 1, Integer::sum);
        }
        var list = new ArrayList<MaterialRequirement>(counts.size());
        counts.forEach((item, count) -> list.add(new MaterialRequirement(item, count)));
        list.sort((a, b) -> {
            int pa = materialSortPriority(a.item());
            int pb = materialSortPriority(b.item());
            if (pa != pb) return Integer.compare(pa, pb);
            int cmp = Integer.compare(b.count(), a.count());
            if (cmp != 0) return cmp;
            return BuiltInRegistries.ITEM.getKey(a.item()).compareTo(BuiltInRegistries.ITEM.getKey(b.item()));
        });
        return List.copyOf(list);
    }

    private static int materialSortPriority(Item item) {
        var key = BuiltInRegistries.ITEM.getKey(item);
        if (key == null) return 3;
        if (ae2lunyi.MODID.equals(key.getNamespace())) {
            String path = key.getPath();
            if ("astral_projector".equals(path) || "prism_core".equals(path)
                    || "holographic_core".equals(path) || "armillary_keystone".equals(path)) {
                return 0;
            }
            return 1;
        }
        return 2;
    }

    private static class Globe {
        static final Map<Direction, BuilderPlan> PLANS = load("/data/" + ae2lunyi.MODID + "/structure/astral_globe.nbt");
    }

    public static final int PRISM_FRONT = 48;
    private static class Prism {
        static final Map<Direction, BuilderPlan> PLANS =
                load("/data/" + ae2lunyi.MODID + "/structure/prism_ascent.nbt", PRISM_FRONT);
    }

    private static class Armillary {
        static final Map<Direction, BuilderPlan> PLANS =
                load("/data/" + ae2lunyi.MODID + "/structure/solar_armillary.nbt");
    }

    @Nullable
    public static BuilderPlan prism(Direction facing) {
        return Prism.PLANS.get(facing);
    }

    @Nullable
    public static BuilderPlan armillary(Direction facing) {
        return Armillary.PLANS.get(facing);
    }

    // Only a completely intact old globe can be upgraded. Never clear an arbitrary bounding box.
    private static class Legacy {
        static final Map<Direction, BuilderPlan> PLANS = load("/" + ae2lunyi.MODID + "/legacy/astral_globe.nbt");
    }

    @Nullable
    public static BuilderPlan globe(Direction facing) {
        return Globe.PLANS.get(facing);
    }

    @Nullable
    static BuilderPlan legacy(Direction facing) {
        return Legacy.PLANS.get(facing);
    }

    // Read the same bundled, block-only template on both sides. No client supplied block data.
    private static Map<Direction, BuilderPlan> load(String path) {
        return load(path, -1);
    }

    private static Map<Direction, BuilderPlan> load(String path, int frontOffset) {
        try (var in = BuilderPlan.class.getResourceAsStream(path)) {
            if (in == null) throw new IOException("Missing template " + path);
            var tag = NbtIo.readCompressed(in, NbtAccounter.create(32L * 1024 * 1024));
            var size = tag.getList("size", Tag.TAG_INT);
            var front = new BlockPos(size.getInt(0) / 2, 0,
                    frontOffset < 0 ? size.getInt(2) - 1 : size.getInt(2) / 2 + frontOffset);
            var palette = tag.getList("palette", Tag.TAG_COMPOUND);
            var states = new BlockState[palette.size()];
            for (int i = 0; i < states.length; i++) {
                states[i] = NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), palette.getCompound(i));
                if (states[i].isAir()) throw new IOException("Unknown or empty palette entry " + palette.get(i));
            }
            var entries = tag.getList("blocks", Tag.TAG_COMPOUND);
            if (entries.isEmpty()) throw new IOException("Empty template");
            var plans = new EnumMap<Direction, BuilderPlan>(Direction.class);
            for (Rotation rotation : Rotation.values()) {
                var cells = new ArrayList<GhostBlock>(entries.size());
                for (int i = 0; i < entries.size(); i++) {
                    var entry = entries.getCompound(i);
                    var p = entry.getList("pos", Tag.TAG_INT);
                    var offset = new BlockPos(p.getInt(0), p.getInt(1), p.getInt(2)).subtract(front);
                    cells.add(new GhostBlock(offset.rotate(rotation), states[entry.getInt("state")].rotate(rotation)));
                }
                plans.put(rotation.rotate(Direction.NORTH), new BuilderPlan(List.copyOf(cells)));
            }
            return plans;
        } catch (IOException | RuntimeException e) {
            ae2lunyi.LOGGER.error("Cannot load builder template {}", path, e);
            return Map.of();
        }
    }

    static boolean replaceable(BlockState state) {
        return state.isAir() || (state.canBeReplaced() && state.getFluidState().isEmpty() && !state.hasBlockEntity());
    }

    public static boolean same(BlockState current, BlockState expected) {
        if (current.getBlock() instanceof PrismCoreBlock)
            return current.setValue(PrismCoreBlock.PHASE, 0) == expected;
        if (current.getBlock() instanceof ArmillaryKeystoneBlock)
            return current.setValue(ArmillaryKeystoneBlock.ACTIVE, false) == expected;
        if (current.getBlock() instanceof WheelchairCpuBlock && expected.getBlock() instanceof WheelchairCpuBlock)
            return true;
        if (current.is(Blocks.COPPER_BULB) && expected.is(Blocks.COPPER_BULB))
            return true;
        return current == expected
                || AstralPartBlock.original(current) == expected
                || ArmillaryPartBlock.original(current) == expected
                || (current.getBlock() instanceof AstralProjectorBlock
                && current.setValue(AstralProjectorBlock.ACTIVE, false) == expected);
    }

    public boolean matches(Level level, BlockPos origin) {
        if (level.isOutsideBuildHeight(origin.above(45))) return false;
        // Cache only for this pass. Never retain chunks between ticks or request an unloaded chunk.
        var chunks = new Long2ObjectOpenHashMap<LevelChunk>(16);
        var source = level.getChunkSource();
        var pos = new BlockPos.MutableBlockPos();
        for (var cell : blocks) {
            pos.setWithOffset(origin, cell.offset());
            int cx = pos.getX() >> 4, cz = pos.getZ() >> 4;
            long key = ChunkPos.asLong(cx, cz);
            var chunk = chunks.get(key);
            if (chunk == null) {
                chunk = source.getChunkNow(cx, cz);
                if (chunk == null) return false;
                chunks.put(key, chunk);
            }
            if (!same(chunk.getBlockState(pos), cell.state())) return false;
        }
        return true;
    }

    public BuilderPlan forSite(Level level, Player player, BlockPos origin) {
        if (!player.isShiftKeyDown()) return this;
        var old = legacy(player.getDirection());
        if (old == null || !old.matches(level, origin)) return this;
        var target = new HashMap<BlockPos, BlockState>();
        for (var block : blocks) target.put(block.offset(), block.state());
        var changes = old.blocks.stream().map(cell -> new GhostBlock(cell.offset(),
                target.getOrDefault(cell.offset(), Blocks.AIR.defaultBlockState()))).toList();
        return new BuilderPlan(changes, old.blocks);
    }

    @Nullable
    public Conflict check(Level level, Player player, BlockPos origin) {
        return check(level,player,origin,null);
    }

    @Nullable
    Conflict check(Level level, Player player, BlockPos origin, @Nullable List<GhostBlock> changes) {
        // Templates are written bottom-up. Also reserve the globe's projected height.
        int top = blocks.isEmpty() ? 45 : Math.max(45, blocks.getLast().offset().getY());
        if (level.isOutsideBuildHeight(origin.above(top))) return new Conflict("height", origin.above(top));
        var pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < blocks.size(); i++) {
            var block = blocks.get(i);
            pos.setWithOffset(origin, block.offset());
            if (level.isOutsideBuildHeight(pos)) return new Conflict("height", pos.immutable());
            if (!level.getWorldBorder().isWithinBounds(pos) || !level.mayInteract(player, pos))
                return new Conflict("protected", pos.immutable());
            if (!level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) return new Conflict("unloaded", pos.immutable());
            BlockState current = level.getBlockState(pos);
            if (same(current, block.state())) continue;
            if (previous.isEmpty() ? !replaceable(current) : current != previous.get(i).state() || current.hasBlockEntity())
                return new Conflict("occupied", pos.immutable());
            if (changes != null) changes.add(block);
            if (block.state().isAir()) continue;
            if (!level.isClientSide() && !level.isUnobstructed(block.state(), pos, CollisionContext.empty()))
                return new Conflict("entity", pos.immutable());
        }
        return null;
    }
}
