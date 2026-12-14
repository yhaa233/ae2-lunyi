package com.dianzhong.lunyi.world;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.registry.ModBlocks;
import com.dianzhong.lunyi.world.PrismTerrain.Material;
import com.mojang.serialization.MapCodec;
import java.util.EnumMap;
import java.util.Map;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class PrismRealm {
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID,"prism_sea");
    public static final ResourceKey<Level> KEY = ResourceKey.create(Registries.DIMENSION,ID);
    public static final Map<Material, DeferredItem<BlockItem>> ITEMS = new EnumMap<>(Material.class);
    private static final DeferredRegister<MapCodec<? extends ChunkGenerator>> GENERATORS =
            DeferredRegister.create(Registries.CHUNK_GENERATOR,ae2lunyi.MODID);

    private PrismRealm() {}

    public static void register(IEventBus bus) {
        GENERATORS.register(ID.getPath(), () -> PrismGenerator.CODEC);
        GENERATORS.register(bus);
        for (var mat : Material.values()) {
            if (!mat.tile()) continue;
            var block = ModBlocks.BLOCKS.register(mat.id(), () -> new Block(BlockBehaviour.Properties.of()
                    .mapColor(mapColor(mat)).strength(1.35F,4).sound(SoundType.AMETHYST).requiresCorrectToolForDrops()
                    .lightLevel(s -> mat.light).isValidSpawn((s,l,p,t) -> false)));
            ITEMS.put(mat, ae2lunyi.ITEMS.registerSimpleBlockItem(mat.id(),block));
        }
    }

    private static MapColor mapColor(Material m) {
        return switch (m) {
            case ROSE, BLOOM -> MapColor.COLOR_PINK;
            case APRICOT -> MapColor.COLOR_ORANGE;
            case BUTTER, STAR -> MapColor.COLOR_YELLOW;
            case MINT -> MapColor.COLOR_LIGHT_GREEN;
            case SKY, FROST -> MapColor.COLOR_LIGHT_BLUE;
            case IRIS, PERIWINKLE -> MapColor.COLOR_BLUE;
            case DUSK, ABYSS, HEARTWOOD -> MapColor.COLOR_PURPLE;
            case LAVENDER, ORCHID -> MapColor.COLOR_MAGENTA;
            default -> MapColor.SNOW;
        };
    }

    public static BlockState state(Material m) {
        return switch (m) {
            case AIR -> Blocks.AIR.defaultBlockState();
            case RIFT -> ModBlocks.PRISM_RIFT.get().defaultBlockState();
            case CACHE -> ModBlocks.PRISM_CACHE.get().defaultBlockState();
            default -> ITEMS.get(m).get().getBlock().defaultBlockState();
        };
    }
}
