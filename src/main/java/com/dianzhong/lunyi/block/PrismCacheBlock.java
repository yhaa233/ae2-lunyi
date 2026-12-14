package com.dianzhong.lunyi.block;

import com.dianzhong.lunyi.Config;
import com.dianzhong.lunyi.registry.ModBlocks;
import com.dianzhong.lunyi.registry.ModItems;
import com.dianzhong.lunyi.world.PrismRealm;
import com.dianzhong.lunyi.world.PrismTerrain.Material;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** A fixed courtyard chest. Its contents and refill timer are shared by all visitors. */
public final class PrismCacheBlock extends Block implements EntityBlock {
    private static final VoxelShape SHAPE = box(1,0,1,15,14,15);

    public PrismCacheBlock() {
        super(Properties.of().sound(SoundType.AMETHYST).strength(-1,3600000).noOcclusion()
                .pushReaction(PushReaction.BLOCK).lightLevel(s -> Material.CACHE.light));
    }

    @Override public Cache newBlockEntity(BlockPos pos, BlockState state) { return new Cache(pos,state); }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return SHAPE;
    }

    @Override protected InteractionResult useWithoutItem(BlockState state,Level level,BlockPos pos,Player player,BlockHitResult hit) {
        if (level instanceof ServerLevel server && level.getBlockEntity(pos) instanceof Cache cache && !player.isSpectator()) {
            if (!cache.canOpen(player)) return InteractionResult.FAIL;
            if (server.dimension().equals(PrismRealm.KEY))
                cache.restock(server.getGameTime(),server.random,Config.prismCourtyardVoidPhaseO());
            if (cache.isEmpty() && cache.nextRoll > server.getGameTime()) {
                long minutes = (cache.nextRoll-server.getGameTime()+1199)/1200;
                player.displayClientMessage(Component.translatable("message.ae2_lunyi.prism_sea.refill",minutes),true);
            }
            player.openMenu(cache);
            server.playSound(null,pos,SoundEvents.CHEST_OPEN,SoundSource.BLOCKS,.55F,1.16F);
        }
        return InteractionResult.sidedSuccess(level.isClientSide());
    }

    @Override protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moved) {
        if (!next.is(this) && !level.isClientSide() && level.getBlockEntity(pos) instanceof Cache cache)
            Containers.dropContents(level,pos,cache);
        super.onRemove(state,level,pos,next,moved);
    }

    public static final class Cache extends BaseContainerBlockEntity {
        private static final Material[] CRYSTALS = {Material.ROSE,Material.APRICOT,Material.BUTTER,Material.MINT,
                Material.SKY,Material.IRIS,Material.ORCHID,Material.STAR,Material.FROST,Material.BLOOM,Material.OPAL};
        private NonNullList<ItemStack> items = NonNullList.withSize(27,ItemStack.EMPTY);
        private long nextRoll;

        public Cache(BlockPos pos,BlockState state) { super(ModBlocks.PRISM_CACHE_BE.get(),pos,state); }
        @Override public int getContainerSize() { return 27; }
        @Override protected NonNullList<ItemStack> getItems() { return items; }
        @Override protected void setItems(NonNullList<ItemStack> value) { items=value; }
        @Override protected Component getDefaultName() { return Component.translatable("block.ae2_lunyi.prism_cache"); }
        @Override protected AbstractContainerMenu createMenu(int id, Inventory player) {
            return ChestMenu.threeRows(id,player,this);
        }

        // Roll lazily on the first visit after the cooldown. Never replace leftover items or bank missed rolls.
        boolean restock(long now,RandomSource random,boolean allowVoid) {
            if (now < nextRoll || !isEmpty()) return false;
            int phaseRoll = random.nextInt(10_000);
            int heartRoll = random.nextInt(10_000);
            boolean mystery = random.nextInt(100)<3;
            if (allowVoid && phaseRoll < 2) place(ModItems.VOID_PHASE_O.get().getDefaultInstance(),random);
            if (heartRoll < 5) place(ModItems.INFINITE_STORAGE_CELL.get().getDefaultInstance(),random);
            if (mystery) place(ModItems.MYSTERY_CORE.get().getDefaultInstance(),random);
            int count = 3+random.nextInt(4);
            for (int i=0;i<count;i++) {
                var crystal = CRYSTALS[random.nextInt(CRYSTALS.length)];
                place(new ItemStack(PrismRealm.ITEMS.get(crystal).get(),4+random.nextInt(13)),random);
            }
            place(switch (random.nextInt(5)) {
                case 0 -> new ItemStack(Items.DIAMOND,1+random.nextInt(2));
                case 1 -> new ItemStack(Items.ENDER_PEARL,1+random.nextInt(3));
                case 2 -> new ItemStack(Items.GOLDEN_APPLE);
                case 3 -> new ItemStack(Items.EMERALD,2+random.nextInt(5));
                default -> new ItemStack(Items.AMETHYST_SHARD,4+random.nextInt(9));
            },random);
            nextRoll = now+24_000+random.nextInt(24_001);
            setChanged();
            return true;
        }

        private void place(ItemStack stack,RandomSource random) {
            int slot = random.nextInt(items.size());
            while (!items.get(slot).isEmpty()) slot = (slot+1)%items.size();
            items.set(slot,stack);
        }

        @Override protected void saveAdditional(CompoundTag tag,HolderLookup.Provider registries) {
            super.saveAdditional(tag,registries);
            ContainerHelper.saveAllItems(tag,items,registries);
            tag.putLong("nextPrismRoll",nextRoll);
        }

        @Override protected void loadAdditional(CompoundTag tag,HolderLookup.Provider registries) {
            super.loadAdditional(tag,registries);
            items = NonNullList.withSize(getContainerSize(),ItemStack.EMPTY);
            ContainerHelper.loadAllItems(tag,items,registries);
            nextRoll = tag.getLong("nextPrismRoll");
        }
    }
}
