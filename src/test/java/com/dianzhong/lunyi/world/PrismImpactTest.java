package com.dianzhong.lunyi.world;

import com.dianzhong.lunyi.item.GoldenScepterItem;
import com.dianzhong.lunyi.registry.ModBlocks;
import com.dianzhong.lunyi.registry.ModItems;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.Lifecycle;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PrismImpactTest {
    private JsonElement json(String type) throws Exception {
        try (var in=getClass().getResourceAsStream("/data/ae2_lunyi/worldgen/"+type+"/prism_impact.json")) {
            assertNotNull(in);
            return JsonParser.parseReader(new InputStreamReader(in,StandardCharsets.UTF_8));
        }
    }

    @Test void structureIsRegisteredForRandomSpreadAndSummonable() throws Exception {
        var key=ResourceLocation.parse("ae2_lunyi:prism_impact");
        var biomes=new MappedRegistry<>(Registries.BIOME,Lifecycle.stable());
        var plains=biomes.register(Biomes.PLAINS,mock(Biome.class),RegistrationInfo.BUILT_IN);
        biomes.freeze();
        biomes.bindTags(Map.of(BiomeTags.IS_OVERWORLD,List.of(plains)));
        var ops=RegistryOps.create(JsonOps.INSTANCE,HolderLookup.Provider.create(Stream.of(biomes.asLookup())));
        var impact=Structure.DIRECT_CODEC.parse(ops,json("structure")).getOrThrow();
        assertInstanceOf(PrismImpactStructure.class,impact);
        assertTrue(impact.biomes().contains(plains));
        var structures=new MappedRegistry<>(Registries.STRUCTURE,Lifecycle.stable());
        structures.register(ResourceKey.create(Registries.STRUCTURE,key),impact,RegistrationInfo.BUILT_IN);
        structures.freeze();
        var setOps=RegistryOps.create(JsonOps.INSTANCE,HolderLookup.Provider.create(Stream.of(structures.asLookup())));
        var set=StructureSet.DIRECT_CODEC.parse(setOps,json("structure_set")).getOrThrow();
        var spread=assertInstanceOf(RandomSpreadStructurePlacement.class,set.placement());
        assertEquals(32,spread.spacing());
        assertEquals(8,spread.separation());
        assertSame(impact,set.structures().getFirst().structure().value());

        var level = mock(ServerLevel.class);
        var access = mock(RegistryAccess.class);
        when(level.registryAccess()).thenReturn(access);
        when(access.registryOrThrow(Registries.STRUCTURE)).thenReturn(structures);
        assertSame(impact, GoldenScepterItem.findStructure(level, key.toString()));
        assertTrue(GoldenScepterItem.collectRegisteredStructures(level).contains(key.toString()));

        when(level.getMinBuildHeight()).thenReturn(-64);
        when(level.getMaxBuildHeight()).thenReturn(320);
        when(level.getSeaLevel()).thenReturn(63);
        when(level.getSeed()).thenReturn(42L);
        var start = GoldenScepterItem.generateStructureStart(level, impact, new ChunkPos(0, 0));
        assertTrue(start.isValid());
        assertEquals(1, start.getPieces().size());
    }

    @Test void savedPieceResumesAcrossChunkBorderWithNoChangesOutsideTheOverworld() {
        var center=new BlockPos(0,75,0);
        var original=new PrismImpactStructure.ImpactPiece(center,81);
        var tag=original.createTag(null);
        assertEquals("ae2_lunyi:prism_impact",tag.getString("id"));
        var restored=new PrismImpactStructure.ImpactPiece(tag);
        var world=mock(WorldGenLevel.class,withSettings().stubOnly());
        var level=mock(ServerLevel.class);
        when(world.getLevel()).thenReturn(level);
        when(level.dimension()).thenReturn(Level.NETHER);
        when(world.getHeight(any(),anyInt(),anyInt())).thenReturn(76);
        var writes=new HashMap<BlockPos,BlockState>();
        var chestPos=center.above(PrismImpact.CENTER_Y);
        var chest=mock(ChestBlockEntity.class);
        when(world.getBlockEntity(chestPos)).thenReturn(chest);
        when(world.getBlockState(any())).thenAnswer(call -> {
            BlockPos p=call.getArgument(0);
            if (writes.containsKey(p)) return writes.get(p);
            if (p.equals(center)) return Blocks.CHEST.defaultBlockState();
            return p.getY()>75 ? Blocks.AIR.defaultBlockState() : Blocks.GRAVEL.defaultBlockState();
        });
        when(world.setBlock(any(),any(),anyInt())).thenAnswer(call -> {
            BlockPos p=call.getArgument(0);
            writes.put(p.immutable(),call.getArgument(1));
            return true;
        });
        var left=new BoundingBox(-16,-64,0,-1,319,15);
        var right=new BoundingBox(0,-64,0,15,319,15);
        original.postProcess(world,null,null,null,left,new ChunkPos(-1,0),center);
        assertTrue(writes.isEmpty());
        when(level.dimension()).thenReturn(Level.OVERWORLD);
        original.postProcess(world,null,null,null,left,new ChunkPos(-1,0),center);
        assertFalse(writes.isEmpty());
        assertTrue(writes.keySet().stream().allMatch(left::isInside));
        verifyNoInteractions(chest);
        restored.postProcess(world,null,null,null,right,new ChunkPos(0,0),center);
        assertSame(Blocks.CHEST.defaultBlockState(),writes.get(chestPos));
        assertEquals(1,writes.values().stream().filter(s -> s.is(Blocks.CHEST)).count());
        assertFalse(writes.get(chestPos.below()).isAir());
        assertTrue(writes.getOrDefault(chestPos.above(),Blocks.AIR.defaultBlockState()).isAir());
        assertTrue(writes.getOrDefault(chestPos.south(),Blocks.AIR.defaultBlockState()).isAir());
        restored.postProcess(world,null,null,null,right,new ChunkPos(0,0),center);
        verify(chest,times(1)).setLootTable(eq(PrismImpactStructure.LOOT),anyLong());
        assertFalse(writes.containsKey(center));
        assertTrue(writes.values().stream().anyMatch(BlockState::isAir));
        assertTrue(writes.values().stream().noneMatch(s -> s.is(ModBlocks.PRISM_CACHE.get()) || s.is(ModBlocks.PRISM_RIFT.get())));
        var sample=new PrismImpact(81);
        for (int x=-16;x<16;x++) {
            var column=sample.column(x,0,0);
            for (int y=1;y<=16;y++) {
                if (x==0 && y==PrismImpact.CENTER_Y) continue;
                var state=writes.getOrDefault(center.offset(x,y,0),Blocks.AIR.defaultBlockState());
                assertSame(PrismRealm.state(column[y-PrismImpact.BOTTOM]),state);
            }
        }
    }

    @Test void impactChestHasIndependentBonusRollsAndAlwaysHasOrdinaryLoot() throws Exception {
        var registries=RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        var ops=RegistryOps.create(JsonOps.INSTANCE,registries);
        var key=PrismImpactStructure.LOOT.location();
        LootTable table;
        try (var in=getClass().getResourceAsStream("/data/"+key.getNamespace()+"/loot_table/"+key.getPath()+".json")) {
            assertNotNull(in);
            table=LootTable.DIRECT_CODEC.parse(ops,JsonParser.parseReader(
                    new InputStreamReader(in,StandardCharsets.UTF_8))).getOrThrow();
        }
        var level=mock(ServerLevel.class,RETURNS_DEEP_STUBS);
        var params=new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN,Vec3.ZERO)
                .create(LootContextParamSets.CHEST);
        var context=new LootContext.Builder(params).withOptionalRandomSource(RandomSource.create(1661))
                .create(Optional.empty());
        int cores=0, fragments=0, both=0, n=20000;
        int[] counts=new int[5];
        var loot=new ArrayList<ItemStack>();
        for (int i=0;i<n;i++) {
            loot.clear();
            table.getRandomItemsRaw(context,loot::add);
            int core=0, fragment=0, ordinary=0;
            for (var stack : loot) {
                if (stack.is(ModBlocks.PRISM_CORE_ITEM.get())) core+=stack.getCount();
                else if (stack.is(ModItems.SPACE_FRAGMENT.get())) fragment+=stack.getCount();
                else ordinary++;
            }
            assertTrue(ordinary>=3 && ordinary<=5);
            assertTrue(core<=1 && fragment<=4);
            cores+=core;
            if (fragment>0) {
                fragments++;
                counts[fragment]++;
                both+=core;
            }
        }
        assertEquals(.30,cores/(double)n,.012);
        assertEquals(.20,fragments/(double)n,.012);
        assertEquals(.06,both/(double)n,.008);
        for (int i=1;i<=4;i++) assertEquals(.05,counts[i]/(double)n,.008);
    }

    @Test void legacyReturnPointIsLoadedBeforeTheFloorCheck() {
        var server=mock(ServerLevel.class);
        var chunks=mock(ServerChunkCache.class);
        var target=new BlockPos(4,84,-19);
        var dest=new ChunkPos(target);
        when(server.getChunkSource()).thenReturn(chunks);
        when(server.getWorldBorder()).thenReturn(new WorldBorder());
        when(server.getBlockState(any())).thenAnswer(call -> target.below().equals(call.getArgument(0))
                ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState());
        assertEquals(target,PrismTravel.prepareLanding(server,target,57));
        var order=inOrder(server,chunks);
        order.verify(chunks).addRegionTicket(TicketType.POST_TELEPORT,dest,2,57);
        order.verify(server).getChunk(dest.x,dest.z);
        order.verify(server).getBlockState(target.below());
    }
}
