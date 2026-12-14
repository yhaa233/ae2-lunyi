package com.dianzhong.lunyi.world;

import com.dianzhong.lunyi.block.PrismPartBlock;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

public final class PrismTravel {
    private static final String RETURN = "ae2_lunyi:prism_return";

    private PrismTravel() {}

    // Keep the return command in the client's command tree across dimension changes.
    public static int command(CommandSourceStack source) throws CommandSyntaxException {
        var player = source.getPlayerOrException();
        if (!source.hasPermission(2) && !player.serverLevel().dimension().equals(PrismRealm.KEY))
            return fail(player,"enter");
        return travel(player);
    }

    public static int travel(ServerPlayer player) {
        return travel(player,player.blockPosition());
    }

    public static int travel(ServerPlayer player, BlockPos returnPoint) {
        var from = player.serverLevel();
        var server = from.getServer();
        boolean home = from.dimension().equals(PrismRealm.KEY);
        var data = player.getPersistentData();
        var location = data.getCompound(RETURN);
        ServerLevel to = server.getLevel(PrismRealm.KEY);
        var destination = new BlockPos(0,PrismTerrain.LANDING+1,0);
        if (home) {
            var id = ResourceLocation.tryParse(location.getString("dimension"));
            to = id == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION,id));
            if (to != null && to != from) {
                destination = BlockPos.of(location.getLong("pos"));
            } else {
                to = server.overworld();
                destination = to.getSharedSpawnPos();
            }
        }
        if (to == null) return fail(player,"missing");
        var landing = prepareLanding(to,destination,player.getId());
        if (landing == null && home) {
            to = server.overworld();
            landing = prepareLanding(to,to.getSharedSpawnPos(),player.getId());
        }
        if (landing == null) return fail(player,"blocked");

        var back = new CompoundTag();
        back.putString("dimension",from.dimension().location().toString());
        back.putLong("pos",returnPoint.asLong());
        back.putFloat("yaw",player.getYRot());
        var transition = new DimensionTransition(to,Vec3.atBottomCenterOf(landing),Vec3.ZERO,
                home ? location.getFloat("yaw") : 0,0,DimensionTransition.PLACE_PORTAL_TICKET);
        if (player.changeDimension(transition) == null) return 0;
        player.setDeltaMovement(Vec3.ZERO);
        player.resetFallDistance();
        if (home) data.remove(RETURN);
        else {
            data.put(RETURN,back);
            player.sendSystemMessage(Component.translatable("message.ae2_lunyi.prism_sea.arrival"));
        }
        return 1;
    }

    @Nullable
    static BlockPos prepareLanding(ServerLevel level,BlockPos target,int playerId) {
        if (!level.getWorldBorder().isWithinBounds(target)) return null;
        // Older saves may point across the core's chunk boundary. Warm the actual destination
        // before checking collision and keep it available until the player ticket takes over.
        var chunk = new ChunkPos(target);
        level.getChunkSource().addRegionTicket(TicketType.POST_TELEPORT,chunk,2,playerId);
        level.getChunk(chunk.x,chunk.z);
        return findLanding(level,target);
    }

    @Nullable
    public static BlockPos findLanding(ServerLevel level, BlockPos target) {
        for (var p : BlockPos.withinManhattan(target,8,8,8)) {
            if (level.isOutsideBuildHeight(p.below()) || level.isOutsideBuildHeight(p.above())
                    || !level.getWorldBorder().isWithinBounds(p)) continue;
            if (!open(level,p) || !open(level,p.above())) continue;
            var below = p.below();
            var ground = level.getBlockState(below);
            if (ground.getFluidState().isEmpty() && ground.isFaceSturdy(level,below,Direction.UP))
                return p.immutable();
        }
        return null;
    }

    // The assembled core keeps invisible, non-solid parts in the space above its walkway.
    private static boolean open(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.isAir() || state.getBlock() instanceof PrismPartBlock && state.getCollisionShape(level,pos).isEmpty();
    }

    private static int fail(ServerPlayer player, String key) {
        player.displayClientMessage(Component.translatable("message.ae2_lunyi.prism_sea."+key),true);
        return 0;
    }
}
