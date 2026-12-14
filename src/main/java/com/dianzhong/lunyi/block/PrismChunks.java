package com.dianzhong.lunyi.block;

import com.dianzhong.lunyi.ae2lunyi;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.common.world.chunk.RegisterTicketControllersEvent;
import net.neoforged.neoforge.common.world.chunk.TicketController;
import net.neoforged.neoforge.common.world.chunk.TicketHelper;

/** One ticking ticket per assembled device. A second core in the same chunk has its own owner. */
public final class PrismChunks {
    private static final TicketController CONTROLLER = new TicketController(
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID,"prism_core"),PrismChunks::validate);

    private PrismChunks() {}

    public static void register(RegisterTicketControllersEvent event) {
        event.register(CONTROLLER);
    }

    static void validate(ServerLevel world, TicketHelper tickets) {
        for (BlockPos pos : tickets.getBlockTickets().keySet()) {
            if (!(world.getBlockEntity(pos) instanceof PrismCoreBlock.Core core) || !core.active())
                tickets.removeAllTickets(pos);
        }
    }

    static void force(ServerLevel world,BlockPos pos,boolean keep) {
        CONTROLLER.forceChunk(world,pos,pos.getX() >> 4,pos.getZ() >> 4,keep,true);
    }

    static BlockPos returnPoint(BlockPos core) {
        return core.above().south((core.getZ() & 15) <= 10 ? 5 : -5);
    }
}
