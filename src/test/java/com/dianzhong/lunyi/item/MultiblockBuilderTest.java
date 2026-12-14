package com.dianzhong.lunyi.item;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.dianzhong.lunyi.network.ScepterPreviewPayload.GhostBlock;
import com.dianzhong.lunyi.compat.ae2.Ae2Compat;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.level.BlockEvent;
import com.dianzhong.lunyi.block.AstralProjectorBlock;
import com.dianzhong.lunyi.registry.ModBlocks;
import com.dianzhong.lunyi.registry.ModItems;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemCooldowns;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.junit.jupiter.api.Test;

class MultiblockBuilderTest {
    @Test
    void packedGlobeFacesThePlayerWithAConsistentFrontStep() {
        var north = BuilderPlan.globe(Direction.NORTH);
        assertNotNull(north);
        assertEquals(3909, north.blocks().size());
        assertEquals(305, north.blocks().stream().filter(b -> b.state().is(Blocks.ORANGE_CONCRETE)).count());
        assertTrue(north.blocks().stream().noneMatch(b -> b.state().getBlock().getDescriptionId().contains("copper")));
        assertEquals(8, north.blocks().stream().filter(b -> b.state().is(ModBlocks.HOLOGRAPHIC_CORE.get())).count());
        assertEquals(16, north.blocks().stream().map(b -> b.state().getBlock()).distinct().count());
        for (var rotation : Rotation.values()) {
            var plan = BuilderPlan.globe(rotation.rotate(Direction.NORTH));
            var center = plan.blocks().stream().filter(b -> b.state().is(ModBlocks.ASTRAL_PROJECTOR.get()))
                    .findFirst().orElseThrow();
            assertEquals(rotation.rotate(Direction.NORTH), center.state().getValue(AstralProjectorBlock.FACING));
            assertEquals(new BlockPos(0, 9, -17).rotate(rotation), center.offset());
            var seen = new HashSet<BlockPos>();
            for (int i = 0; i < north.blocks().size(); i++) {
                var original = north.blocks().get(i);
                var block = plan.blocks().get(i);
                assertTrue(seen.add(block.offset()));
                assertEquals(original.offset().rotate(rotation), block.offset());
                assertSame(original.state().rotate(rotation), block.state());
                assertFalse(block.state().isAir());
            }
            assertTrue(seen.contains(BlockPos.ZERO));
        }
        assertEquals(-17, north.blocks().stream().mapToInt(b -> b.offset().getX()).min().orElseThrow());
        assertEquals(17, north.blocks().stream().mapToInt(b -> b.offset().getX()).max().orElseThrow());
        assertEquals(14, north.blocks().stream().mapToInt(b -> b.offset().getY()).max().orElseThrow());
        assertEquals(-34, north.blocks().stream().mapToInt(b -> b.offset().getZ()).min().orElseThrow());
        assertEquals(0, north.blocks().stream().mapToInt(b -> b.offset().getZ()).max().orElseThrow());
    }

    private static ServerLevel emptySite() {
        var level = mock(ServerLevel.class);
        var cache = mock(ServerChunkCache.class);
        var chunk = mock(LevelChunk.class, withSettings().stubOnly());
        when(level.getChunkSource()).thenReturn(cache);
        when(cache.getChunkNow(anyInt(), anyInt())).thenReturn(chunk);
        when(chunk.getBlockState(any())).thenAnswer(call -> level.getBlockState(call.getArgument(0)));
        when(level.getWorldBorder()).thenReturn(new WorldBorder());
        when(level.mayInteract(any(), any())).thenReturn(true);
        when(level.hasChunk(anyInt(), anyInt())).thenReturn(true);
        when(level.getBlockState(any())).thenReturn(Blocks.AIR.defaultBlockState());
        when(level.isUnobstructed(any(), any(), any(CollisionContext.class))).thenReturn(true);
        return level;
    }

    @Test
    void existingPoweredGlobesMigrateAndReleaseTheirMaterialInEveryOrientation() {
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            var level = emptySite();
            var plan = BuilderPlan.globe(facing);
            var cells = new HashMap<BlockPos, BlockState>();
            plan.blocks().forEach(cell -> cells.put(cell.offset(), cell.state()));
            var pos = BlockPos.ZERO.relative(facing, 17).above(9);
            var state = cells.get(pos).setValue(AstralProjectorBlock.ACTIVE, true);
            cells.put(pos, state);
            var before = new HashMap<>(cells);
            when(level.getBlockState(any())).thenAnswer(call -> cells.getOrDefault(call.getArgument(0), Blocks.AIR.defaultBlockState()));
            when(level.setBlock(any(), any(), anyInt())).thenAnswer(call -> {
                BlockState value = call.getArgument(1);
                if (value.isAir()) cells.remove(call.getArgument(0));
                else cells.put(call.getArgument(0), value);
                return true;
            });
            var block = ModBlocks.ASTRAL_PROJECTOR.get();
            var owner = block.newBlockEntity(pos, state);
            when(level.getBlockEntity(pos)).thenReturn(owner);
            var ticker = block.getTicker(level, state, ModBlocks.ASTRAL_PROJECTOR_BE.get());
            when(level.getGameTime()).thenReturn(Math.floorMod(-pos.asLong(), 20L));
            ticker.tick(level, pos, state, owner);
            assertTrue(plan.matches(level, BlockPos.ZERO));
            assertEquals(plan.blocks().size() - 9, cells.values().stream().filter(v -> v.is(ModBlocks.ASTRAL_PART.get())).count());
            cells.forEach((p, cell) -> assertEquals(RenderShape.INVISIBLE, cell.getRenderShape(), p::toShortString));
            ticker.tick(level, pos, state, owner);
            verify(level, times(plan.blocks().size() - 1)).setBlock(any(), any(), anyInt());
            clearInvocations(level);
            when(level.getGameTime()).thenReturn(Math.floorMod(-pos.asLong(), 20L) + 1);
            for (int i = 0; i < 60; i++) ticker.tick(level, pos, state, owner);
            assertTrue(cells.get(pos.above(19)).is(ModBlocks.ASTRAL_COLLISION.get()));
            assertTrue(plan.matches(level, BlockPos.ZERO));
            state.onRemove(level, pos, Blocks.AIR.defaultBlockState(), false);
            assertEquals(before, cells);
            clearInvocations(level);
        }
    }

    @Test
    void formationOnlyLooksUpEachLoadedChunkOncePerCheck() {
        var level = emptySite();
        var plan = BuilderPlan.globe(Direction.NORTH);
        var world = new HashMap<BlockPos, BlockState>();
        plan.blocks().forEach(b -> world.put(b.offset(), b.state()));
        when(level.getBlockState(any())).thenAnswer(call -> world.get(call.getArgument(0)));
        assertTrue(plan.matches(level, BlockPos.ZERO));
        long count = world.keySet().stream().map(net.minecraft.world.level.ChunkPos::new).distinct().count();
        verify(level.getChunkSource(), times((int)count)).getChunkNow(anyInt(), anyInt());
        when(level.getChunkSource().getChunkNow(anyInt(), anyInt())).thenReturn(null);
        assertFalse(plan.matches(level, BlockPos.ZERO));
    }

    @Test
    void protectsFluidsBlockEntitiesAndOccupiedSpaces() {
        assertTrue(BuilderPlan.replaceable(Blocks.SHORT_GRASS.defaultBlockState()));
        assertFalse(BuilderPlan.replaceable(Blocks.WATER.defaultBlockState()));
        assertFalse(BuilderPlan.replaceable(Blocks.CHEST.defaultBlockState()));
        var player = mock(ServerPlayer.class);
        var level = emptySite();
        var pos = new BlockPos(0, 66, 0);
        var plan = new BuilderPlan(List.of(new GhostBlock(BlockPos.ZERO, Blocks.GOLD_BLOCK.defaultBlockState())));
        assertNull(plan.check(level, player, pos));
        when(level.isUnobstructed(any(), any(), any(CollisionContext.class))).thenReturn(false);
        assertEquals("entity", plan.check(level, player, pos).reason());
        when(level.getBlockState(any())).thenReturn(Blocks.GOLD_BLOCK.defaultBlockState());
        assertNull(plan.check(level, player, pos));
        when(level.getBlockState(any())).thenReturn(Blocks.CHEST.defaultBlockState());
        assertEquals("occupied", plan.check(level, player, pos).reason());
        when(level.hasChunk(anyInt(), anyInt())).thenReturn(false);
        assertEquals("unloaded", plan.check(level, player, pos).reason());
        when(level.mayInteract(any(), any())).thenReturn(false);
        assertEquals("protected", plan.check(level, player, pos).reason());
        when(level.isOutsideBuildHeight(any(BlockPos.class))).thenReturn(true);
        assertEquals("height", plan.check(level, player, pos).reason());
    }

    @Test
    void blockedPylonStopsBeforeTheFirstWrite() {
        var player = mock(ServerPlayer.class);
        var level = emptySite();
        var click = new BlockPos(80, 63, 100);
        var last = BuilderPlan.globe(Direction.NORTH).blocks().getLast();
        var obstruction = click.above().offset(last.offset());
        when(level.getBlockState(any())).thenAnswer(call -> {
            var pos = call.getArgument(0);
            if (click.equals(pos)) return Blocks.STONE.defaultBlockState();
            if (obstruction.equals(pos)) return Blocks.CHEST.defaultBlockState();
            return Blocks.AIR.defaultBlockState();
        });
        var context = useContext(level, player, click);
        assertEquals(InteractionResult.FAIL, ModItems.MULTIBLOCK_BUILDER.get().useOn(context));
        verify(level, never()).setBlock(any(), any(), anyInt());
    }

    private static UseOnContext useContext(ServerLevel level, ServerPlayer player, BlockPos click) {
        when(player.level()).thenReturn(level);
        when(player.serverLevel()).thenReturn(level);
        when(player.getDirection()).thenReturn(Direction.NORTH);
        when(player.mayBuild()).thenReturn(true);
        when(player.getCooldowns()).thenReturn(new ItemCooldowns());
        var context = mock(UseOnContext.class);
        when(context.getPlayer()).thenReturn(player);
        when(context.getLevel()).thenReturn(level);
        when(context.getClickedPos()).thenReturn(click);
        when(context.getClickedFace()).thenReturn(Direction.UP);
        when(context.getItemInHand()).thenReturn(ModItems.MULTIBLOCK_BUILDER.get().getDefaultInstance());
        return context;
    }

    @Test
    void prismBuilderPlacesItsOwnPreviewAndRejectsAnObstructedCrown() {
        var player = mock(ServerPlayer.class, withSettings().stubOnly());
        when(player.isCreative()).thenReturn(true);
        var level = mock(ServerLevel.class, withSettings().stubOnly());
        level.capturedBlockSnapshots = new ArrayList<>();
        when(level.getServer()).thenReturn(mock(MinecraftServer.class));
        when(level.getWorldBorder()).thenReturn(new WorldBorder());
        when(level.hasChunk(anyInt(),anyInt())).thenReturn(true);
        when(level.mayInteract(any(),any())).thenReturn(true);
        when(level.isUnobstructed(any(),any(),any(CollisionContext.class))).thenReturn(true);
        var click = new BlockPos(8,63,12);
        var context = useContext(level,player,click);
        var item = ModItems.PRISM_BUILDER.get();
        var tool = item.getDefaultInstance();
        var point = net.minecraft.core.GlobalPos.of(net.minecraft.world.level.Level.OVERWORLD,click.east(16));
        GoldenScepterItem.setAeLinkPos(tool,point);
        when(context.getItemInHand()).thenReturn(tool);
        var lens = click.above(17).north(BuilderPlan.PRISM_FRONT);
        var block = ModBlocks.PRISM_CORE.get();
        var core = block.newBlockEntity(lens,block.defaultBlockState());
        when(level.getBlockEntity(lens)).thenReturn(core);
        var server = level.getServer();
        doAnswer(call -> {
            ((Runnable)call.getArgument(0)).run();
            return null;
        }).when(server).tell(any(net.minecraft.server.TickTask.class));
        var plan = item.plan(Direction.NORTH);
        var occupied = click.above().offset(plan.blocks().getLast().offset());
        var writes = new HashMap<BlockPos,BlockState>();
        writes.put(click,Blocks.STONE.defaultBlockState());
        writes.put(occupied,Blocks.CHEST.defaultBlockState());
        when(level.getBlockState(any())).thenAnswer(call ->
                writes.getOrDefault(call.getArgument(0),Blocks.AIR.defaultBlockState()));
        when(level.setBlock(any(),any(),anyInt())).thenAnswer(call -> {
            writes.put(call.getArgument(0),call.getArgument(1));
            return true;
        });
        assertEquals(InteractionResult.FAIL,item.useOn(context));
        assertEquals(2,writes.size());
        writes.remove(occupied);
        assertEquals(InteractionResult.CONSUME,item.useOn(context));
        assertEquals(plan.blocks().size()+1,writes.size());
        assertEquals(point,core.wireless());
        for (var cell : plan.blocks()) assertSame(cell.state(),writes.get(click.above().offset(cell.offset())));
    }

    @Test
    void buildsExactlyThePreviewThenRepairsOneMissingCore() {
        var player = mock(ServerPlayer.class);
        when(player.isCreative()).thenReturn(true);
        var level = emptySite();
        level.capturedBlockSnapshots = new ArrayList<>();
        when(level.getServer()).thenReturn(mock(MinecraftServer.class));
        var click = new BlockPos(16, 63, -8);
        var context = useContext(level, player, click);
        var writes = new HashMap<BlockPos, BlockState>();
        when(level.getBlockState(any())).thenAnswer(call -> {
            BlockPos pos = call.getArgument(0);
            return click.equals(pos) ? Blocks.STONE.defaultBlockState() : writes.getOrDefault(pos, Blocks.AIR.defaultBlockState());
        });
        when(level.setBlock(any(), any(), anyInt())).thenAnswer(call -> {
            writes.put(call.getArgument(0), call.getArgument(1));
            return true;
        });
        var item = ModItems.MULTIBLOCK_BUILDER.get();
        assertEquals(InteractionResult.CONSUME, item.useOn(context));
        assertEquals(3909, writes.size());
        for (var cell : BuilderPlan.globe(Direction.NORTH).blocks()) {
            assertSame(cell.state(), writes.get(click.above().offset(cell.offset())));
        }
        var core = writes.entrySet().stream().filter(e -> e.getValue().is(ModBlocks.HOLOGRAPHIC_CORE.get()))
                .findFirst().orElseThrow().getKey();
        var plan = BuilderPlan.globe(Direction.NORTH);
        var projector = click.above().offset(0, 9, -17);
        var state = writes.get(projector);
        var ticker = ModBlocks.ASTRAL_PROJECTOR.get().getTicker(level, state, ModBlocks.ASTRAL_PROJECTOR_BE.get());
        assertNotNull(ticker);
        when(level.getGameTime()).thenReturn(Math.floorMod(-projector.asLong(), 20L));
        ticker.tick(level, projector, state, null);
        assertTrue(writes.get(projector).getValue(AstralProjectorBlock.ACTIVE));
        assertTrue(plan.matches(level, click.above()));
        assertTrue(writes.values().stream().allMatch(cell -> cell.getRenderShape() == RenderShape.INVISIBLE));
        int integrated = plan.blocks().size() - 1; // The projector toggles its own active flag.
        writes.remove(core);
        assertFalse(plan.matches(level, click.above()));
        ticker.tick(level, projector, writes.get(projector), null);
        assertFalse(writes.get(projector).getValue(AstralProjectorBlock.ACTIVE));
        player.getCooldowns().removeCooldown(item);
        when(player.isShiftKeyDown()).thenReturn(true);
        when(context.getClickedPos()).thenReturn(click.above());
        assertEquals(InteractionResult.CONSUME, item.useOn(context));
        assertTrue(writes.get(core).is(ModBlocks.HOLOGRAPHIC_CORE.get()));
        assertTrue(plan.matches(level, click.above()));
        verify(level, times(3912 + 2*integrated - 1)).setBlock(any(), any(), anyInt());
    }

    @Test
    void materialsIncludeRealCoresAndSkipAir() {
        var prism = BuilderMaterials.count(BuilderPlan.prism(Direction.NORTH).blocks());
        var globe = BuilderMaterials.count(BuilderPlan.globe(Direction.WEST).blocks());
        assertEquals(37439,prism.values().stream().mapToInt(Integer::intValue).sum());
        assertEquals(1,prism.get(ModBlocks.PRISM_CORE_ITEM.get()));
        assertEquals(5285,prism.get(Items.GOLD_BLOCK));
        assertEquals(3909,globe.values().stream().mapToInt(Integer::intValue).sum());
        assertEquals(8,globe.get(ModBlocks.HOLOGRAPHIC_CORE_ITEM.get()));
        assertTrue(BuilderMaterials.count(List.of(new GhostBlock(BlockPos.ZERO,Blocks.AIR.defaultBlockState()))).isEmpty());
    }

    @Test
    void survivalRequiresOnlineStockAndOnlyPaysForMissingBlocks() {
        var player=mock(ServerPlayer.class);
        var level=emptySite();
        level.capturedBlockSnapshots=new ArrayList<>();
        var server=mock(MinecraftServer.class);
        when(level.getServer()).thenReturn(server);
        doAnswer(c -> { ((Runnable)c.getArgument(0)).run(); return null; })
                .when(server).tell(any(net.minecraft.server.TickTask.class));
        var click=new BlockPos(10,64,80);
        var context=useContext(level,player,click);
        var tool=ModItems.MULTIBLOCK_BUILDER.get();
        var site=new HashMap<BlockPos,BlockState>();
        site.put(click,Blocks.STONE.defaultBlockState());
        var plan=tool.plan(Direction.NORTH);
        for (var cell : plan.blocks()) site.put(click.above().offset(cell.offset()),cell.state());
        var hole=site.entrySet().stream().filter(e -> e.getValue().is(Blocks.GOLD_BLOCK)).findFirst().orElseThrow().getKey();
        site.remove(hole);
        when(level.getBlockState(any())).thenAnswer(c -> site.getOrDefault(c.getArgument(0),Blocks.AIR.defaultBlockState()));
        when(level.setBlock(any(),any(),anyInt())).thenAnswer(c -> {
            site.put(c.getArgument(0),c.getArgument(1));
            return true;
        });
        var link=GlobalPos.of(Level.OVERWORLD,click.east(32));
        try (var bridge=mockStatic(Ae2Compat.class)) {
            assertEquals(InteractionResult.FAIL,tool.useOn(context));
            GoldenScepterItem.setAeLinkPos(context.getItemInHand(),link);
            assertEquals(InteractionResult.FAIL,tool.useOn(context));
            var stock=mock(BuilderMaterials.Stock.class);
            bridge.when(() -> Ae2Compat.builderStock(player,link)).thenReturn(stock);
            assertEquals(InteractionResult.FAIL,tool.useOn(context));
            verify(stock,never()).take(any(),anyInt(),eq(false));
            verify(level,never()).setBlock(any(),any(),anyInt());
            when(stock.take(eq(Items.GOLD_BLOCK),eq(1),anyBoolean())).thenReturn(1);
            assertEquals(InteractionResult.CONSUME,tool.useOn(context));
            assertTrue(site.get(hole).is(Blocks.GOLD_BLOCK));
            verify(stock).take(Items.GOLD_BLOCK,1,false);
            verify(stock,times(1)).take(any(),anyInt(),eq(false));
            verify(stock,never()).putBack(any(),anyInt());
        }
    }

    @Test
    void stockChangesAndCancelledClaimsReturnExactlyWhatWasTaken() {
        var player=mock(ServerPlayer.class);
        var stock=mock(BuilderMaterials.Stock.class);
        var changes=List.of(new GhostBlock(BlockPos.ZERO,Blocks.GOLD_BLOCK.defaultBlockState()),
                new GhostBlock(BlockPos.ZERO.above(),Blocks.STONE.defaultBlockState()),
                new GhostBlock(BlockPos.ZERO.below(),Blocks.STONE.defaultBlockState()));
        when(stock.take(any(),anyInt(),anyBoolean())).thenAnswer(c -> c.getArgument(1));
        when(stock.putBack(any(),anyInt())).thenAnswer(c -> c.getArgument(1));
        when(stock.take(Items.STONE,2,false)).thenReturn(1,2);
        assertFalse(new BuilderMaterials(stock).reserve(player,changes));
        verify(stock).putBack(Items.GOLD_BLOCK,1);
        verify(stock).putBack(Items.STONE,1);
        var materials=new BuilderMaterials(stock);
        assertTrue(materials.reserve(player,changes));
        var snapshot=mock(BlockSnapshot.class);
        materials.watch(snapshot);
        var event=mock(BlockEvent.EntityMultiPlaceEvent.class);
        when(event.getEntity()).thenReturn(player);
        when(event.getBlockSnapshot()).thenReturn(snapshot);
        BuilderMaterials.onPlace(event);
        when(event.isCanceled()).thenReturn(true);
        assertFalse(materials.finish(player));
        verify(stock,times(2)).putBack(Items.GOLD_BLOCK,1);
        verify(stock).putBack(Items.STONE,2);
    }

    @Test
    void onlyIntactLegacyGlobeCanBeConverted() {
        var player = mock(ServerPlayer.class);
        var level = emptySite();
        var world = new HashMap<BlockPos, BlockState>();
        var old = BuilderPlan.legacy(Direction.WEST);
        assertEquals(8016, old.blocks().size());
        old.blocks().forEach(b -> world.put(b.offset(), b.state()));
        when(level.getBlockState(any())).thenAnswer(call ->
                world.getOrDefault(call.getArgument(0), Blocks.AIR.defaultBlockState()));
        when(player.getDirection()).thenReturn(Direction.WEST);
        var plan = BuilderPlan.globe(Direction.WEST);
        assertSame(plan, plan.forSite(level, player, BlockPos.ZERO));
        when(player.isShiftKeyDown()).thenReturn(true);
        var upgrade = plan.forSite(level, player, BlockPos.ZERO);
        assertFalse(upgrade.previous().isEmpty());
        assertNull(upgrade.check(level, player, BlockPos.ZERO));
        world.put(old.blocks().getLast().offset(), Blocks.CHEST.defaultBlockState());
        assertSame(plan, plan.forSite(level, player, BlockPos.ZERO));
        assertNotNull(upgrade.check(level, player, BlockPos.ZERO));
        upgrade.blocks().forEach(b -> world.put(b.offset(), b.state()));
        assertTrue(plan.matches(level, BlockPos.ZERO));
        assertEquals(3909, world.values().stream().filter(state -> !state.isAir()).count());
    }
}
