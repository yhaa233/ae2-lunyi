package com.dianzhong.lunyi.block;

import com.dianzhong.lunyi.registry.ModBlocks;
import com.dianzhong.lunyi.world.PrismRealm;
import com.dianzhong.lunyi.world.PrismTerrain.Material;
import com.dianzhong.lunyi.world.PrismTravel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.AABB;

public final class PrismRiftBlock extends Block implements EntityBlock {
    public static final float SCALE = .14F;

    public PrismRiftBlock() {
        super(Properties.of().strength(-1,3600000).noOcclusion().noCollission().noLootTable()
                .pushReaction(PushReaction.BLOCK).lightLevel(s -> Material.RIFT.light));
    }

    @Override public Anchor newBlockEntity(BlockPos pos,BlockState state) { return new Anchor(pos,state); }
    @Override protected RenderShape getRenderShape(BlockState state) { return RenderShape.INVISIBLE; }

    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level,BlockState state,BlockEntityType<T> type) {
        if (!(level instanceof ServerLevel world) || type != ModBlocks.PRISM_RIFT_BE.get()
                || !world.dimension().equals(PrismRealm.KEY)) return null;
        return (l,p,s,entity) -> ((Anchor)entity).tick(world);
    }

    @Override public void animateTick(BlockState state,Level level,BlockPos pos,RandomSource random) {
        double h = random.nextDouble()*PrismJump.HEIGHT;
        level.addParticle(ParticleTypes.END_ROD,pos.getX()+.5+SCALE*(PrismJump.center(h)
                +(random.nextBoolean() ? 1 : -1)*PrismJump.width(h)),pos.getY()+SCALE*h,pos.getZ()+.5,
                0,.025,random.nextDouble()*.04-.02);
    }

    static boolean inside(double x,double y,double z) {
        double h=(y+.8)/SCALE;
        return Math.abs(z)<.66 && h>=0 && h<=PrismJump.HEIGHT
                && Math.abs(x-SCALE*PrismJump.center(h)) <= SCALE*PrismJump.width(h)+.3;
    }

    public static final class Anchor extends BlockEntity {
        private final AABB vicinity;
        public Anchor(BlockPos pos,BlockState state) {
            super(ModBlocks.PRISM_RIFT_BE.get(),pos,state);
            vicinity = new AABB(pos).inflate(5,0,5).expandTowards(0,8,0);
        }

        private void tick(ServerLevel world) {
            for (var player : world.getEntitiesOfClass(ServerPlayer.class,vicinity)) {
                if (player.isSpectator() || !player.isAlive() || player.isPassenger() || player.isOnPortalCooldown()) continue;
                if (inside(player.getX()-worldPosition.getX()-.5,player.getY()-worldPosition.getY(),
                        player.getZ()-worldPosition.getZ()-.5)) {
                    if (PrismTravel.travel(player) == 0) player.setPortalCooldown(20);
                    else player.setPortalCooldown();
                } else if (world.getGameTime()%40 == 0) {
                    player.displayClientMessage(Component.translatable("message.ae2_lunyi.prism_sea.return"),true);
                }
            }
        }
    }
}
