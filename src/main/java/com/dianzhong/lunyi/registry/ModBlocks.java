package com.dianzhong.lunyi.registry;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.block.AstralProjectorBlock;
import com.dianzhong.lunyi.block.AstralCollisionBlock;
import com.dianzhong.lunyi.block.AstralPartBlock;
import com.dianzhong.lunyi.block.PrismCoreBlock;
import com.dianzhong.lunyi.block.PrismCacheBlock;
import com.dianzhong.lunyi.block.PrismRiftBlock;
import com.dianzhong.lunyi.block.PrismPartBlock;
import com.dianzhong.lunyi.block.HolographicCoreBlock;
import com.dianzhong.lunyi.block.WheelchairCpuBlock;
import com.dianzhong.lunyi.block.WheelchairCpuBlockEntity;
import com.dianzhong.lunyi.block.Yhaa233DollBlock;
import com.dianzhong.lunyi.item.Yhaa233DollItem;

import java.util.List;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import net.neoforged.neoforge.attachment.AttachmentType;
import java.util.concurrent.CopyOnWriteArraySet;

public final class ModBlocks {
    private ModBlocks() {}

    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(ae2lunyi.MODID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, ae2lunyi.MODID);
    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, ae2lunyi.MODID);
    // Transient per-level index, populated on both sides. Never load a distant chunk for a collision query.
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<CopyOnWriteArraySet<PrismCoreBlock.Core>>> PRISM_CORES =
            ATTACHMENTS.register("prism_cores", () -> AttachmentType.builder(
                    () -> new CopyOnWriteArraySet<PrismCoreBlock.Core>()).build());

    public static final DeferredHolder<Block, WheelchairCpuBlock> WHEELCHAIR_CPU =
            BLOCKS.register("wheelchair_cpu",
                    () -> new WheelchairCpuBlock(BlockBehaviour.Properties.of()
                            .strength(2.0F, 6.0F)));

    public static final DeferredItem<BlockItem> WHEELCHAIR_CPU_ITEM =
            ae2lunyi.ITEMS.registerSimpleBlockItem("wheelchair_cpu", WHEELCHAIR_CPU);

    public static final DeferredHolder<Block, Yhaa233DollBlock> YHAA233_DOLL =
            BLOCKS.register("yhaa233_doll", () -> new Yhaa233DollBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOL)
                    .sound(SoundType.WOOL)
                    .strength(0.5F, 1.0F)
                    .noOcclusion()));
    public static final DeferredItem<Yhaa233DollItem> YHAA233_DOLL_ITEM =
            ae2lunyi.ITEMS.register("yhaa233_doll", () -> new Yhaa233DollItem(YHAA233_DOLL.get(), false));
    public static final DeferredHolder<Block, Yhaa233DollBlock> YHAA233_WHEELCHAIR_DOLL =
            BLOCKS.register("yhaa233_wheelchair_doll", () -> new Yhaa233DollBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOL)
                    .sound(SoundType.WOOL)
                    .strength(0.5F, 1.0F)
                    .noOcclusion()));
    public static final DeferredItem<Yhaa233DollItem> YHAA233_WHEELCHAIR_DOLL_ITEM =
            ae2lunyi.ITEMS.register("yhaa233_wheelchair_doll",
                    () -> new Yhaa233DollItem(YHAA233_WHEELCHAIR_DOLL.get(), true));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<Yhaa233DollBlock.DollBlockEntity>> YHAA233_DOLL_BE =
            BLOCK_ENTITIES.register("yhaa233_doll", () -> BlockEntityType.Builder
                    .of(Yhaa233DollBlock.DollBlockEntity::new, YHAA233_DOLL.get(), YHAA233_WHEELCHAIR_DOLL.get())
                    .build(null));

    public static final DeferredHolder<Block, HolographicCoreBlock> HOLOGRAPHIC_CORE =
            BLOCKS.register("holographic_core", () -> new HolographicCoreBlock(
                    machineProperties().noOcclusion().lightLevel(state -> 10)));
    public static final DeferredItem<BlockItem> HOLOGRAPHIC_CORE_ITEM =
            ae2lunyi.ITEMS.registerSimpleBlockItem("holographic_core", HOLOGRAPHIC_CORE);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<HolographicCoreBlock.Core>> HOLOGRAPHIC_CORE_BE =
            BLOCK_ENTITIES.register("holographic_core", () -> BlockEntityType.Builder
                    .of(HolographicCoreBlock.Core::new, HOLOGRAPHIC_CORE.get()).build(null));

    public static final DeferredHolder<Block, AstralCollisionBlock> ASTRAL_COLLISION =
            BLOCKS.register("astral_collision", AstralCollisionBlock::new);

    public static final DeferredHolder<Block, AstralPartBlock> ASTRAL_PART =
            BLOCKS.register("astral_part", () -> new AstralPartBlock(machineProperties().noOcclusion()
                    .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)));

    public static final DeferredHolder<Block, AstralProjectorBlock> ASTRAL_PROJECTOR =
            BLOCKS.register("astral_projector", () -> new AstralProjectorBlock(machineProperties()
                    .lightLevel(state -> state.getValue(AstralProjectorBlock.ACTIVE) ? 15 : 5)));
    public static final DeferredItem<BlockItem> ASTRAL_PROJECTOR_ITEM =
            ae2lunyi.ITEMS.registerSimpleBlockItem("astral_projector", ASTRAL_PROJECTOR);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<AstralProjectorBlock.Projector>> ASTRAL_PROJECTOR_BE =
            BLOCK_ENTITIES.register("astral_projector", () -> BlockEntityType.Builder
                    .of(AstralProjectorBlock.Projector::new, ASTRAL_PROJECTOR.get()).build(null));

    public static final DeferredHolder<Block, PrismCacheBlock> PRISM_CACHE =
            BLOCKS.register("prism_cache", PrismCacheBlock::new);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PrismCacheBlock.Cache>> PRISM_CACHE_BE =
            BLOCK_ENTITIES.register("prism_cache", () -> BlockEntityType.Builder
                    .of(PrismCacheBlock.Cache::new,PRISM_CACHE.get()).build(null));
    public static final DeferredHolder<Block, PrismRiftBlock> PRISM_RIFT =
            BLOCKS.register("prism_rift", PrismRiftBlock::new);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PrismRiftBlock.Anchor>> PRISM_RIFT_BE =
            BLOCK_ENTITIES.register("prism_rift", () -> BlockEntityType.Builder
                    .of(PrismRiftBlock.Anchor::new,PRISM_RIFT.get()).build(null));
    public static final DeferredHolder<Block, PrismPartBlock> PRISM_PART =
            BLOCKS.register("prism_part", PrismPartBlock::new);
    public static final DeferredHolder<Block, PrismCoreBlock> PRISM_CORE =
            BLOCKS.register("prism_core", () -> new PrismCoreBlock(machineProperties().noOcclusion()
                    .lightLevel(state -> 15).pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)));
    public static final DeferredItem<BlockItem> PRISM_CORE_ITEM =
            ae2lunyi.ITEMS.registerSimpleBlockItem("prism_core", PRISM_CORE);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PrismCoreBlock.Core>> PRISM_CORE_BE =
            BLOCK_ENTITIES.register("prism_core", () -> BlockEntityType.Builder
                    .of(PrismCoreBlock.Core::new, PRISM_CORE.get()).build(null));

    public static final List<DeferredItem<BlockItem>> MACHINE_PARTS = List.of(
            PRISM_CORE_ITEM,
            ASTRAL_PROJECTOR_ITEM,
            HOLOGRAPHIC_CORE_ITEM,
            machinePart("industrial_casing"),
            machinePart("reinforced_casing"),
            machinePart("precision_assembly"),
            machinePart("brushed_steel_panel"),
            machinePart("orbital_vent"),
            machinePart("orbital_core"),
            machinePart("orbital_casing"));

    private static BlockBehaviour.Properties machineProperties() {
        return BlockBehaviour.Properties.of()
                .mapColor(MapColor.METAL).sound(SoundType.METAL).strength(3.0F, 6.0F)
                .requiresCorrectToolForDrops();
    }

    private static DeferredItem<BlockItem> machinePart(String name) {
        var block = BLOCKS.registerSimpleBlock(name, machineProperties());
        return ae2lunyi.ITEMS.registerSimpleBlockItem(name, block);
    }

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<WheelchairCpuBlockEntity>> WHEELCHAIR_CPU_BE =
            BLOCK_ENTITIES.register("wheelchair_cpu",
                    () -> BlockEntityType.Builder
                            .of(ModBlocks::createBlockEntity, WHEELCHAIR_CPU.get())
                            .build(null));

    /** 单独抽成方法，避免在字段初始化里自引用 {@code WHEELCHAIR_CPU_BE}。 */
    private static WheelchairCpuBlockEntity createBlockEntity(net.minecraft.core.BlockPos pos,
                                                               net.minecraft.world.level.block.state.BlockState state) {
        return new WheelchairCpuBlockEntity(WHEELCHAIR_CPU_BE.get(), pos, state);
    }
}
