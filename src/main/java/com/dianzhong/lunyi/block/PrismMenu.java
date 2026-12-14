package com.dianzhong.lunyi.block;

import com.dianzhong.lunyi.Config;
import com.dianzhong.lunyi.registry.ModMenus;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.item.ItemStack;

public final class PrismMenu extends AbstractContainerMenu {
    public static final int LAUNCH = 0, ASCEND = 1, DISMANTLE = 2;
    private final PrismCoreBlock.Core core;
    private final SimpleContainerData data = new SimpleContainerData(10);

    public PrismMenu(int id, Inventory inv, RegistryFriendlyByteBuf buf) { this(id,null); }

    public PrismMenu(int id, PrismCoreBlock.Core core) {
        super(ModMenus.PRISM.get(),id);
        this.core = core;
        refresh();
        addDataSlots(data);
    }

    // Each normal menu property must survive signed 16-bit transport, even at 1T.
    static void write(SimpleContainerData data, int slot, long n) {
        for (int i = 0; i < 3; i++) data.set(slot+i,(int)(n >>> (16*i)) & 65535);
    }

    static long read(SimpleContainerData data, int slot) {
        long n = 0;
        for (int i = 2; i >= 0; i--) n = n << 16 | (data.get(slot+i) & 65535);
        return n;
    }

    private void refresh() {
        if (core == null) return;
        var drive = core.charge();
        write(data,0,drive.charge());
        write(data,3,Config.prismJumpCost());
        data.set(6,drive.status());
        data.set(7,(int)drive.elapsed(core.getLevel().getGameTime()));
        data.set(8,core.wireless() == null ? 0 : 1);
        data.set(9,core.isAeOnline() ? 1 : 0);
    }

    public long stored() { return read(data,0); }
    public long cost() { return read(data,3); }
    public int status() { return data.get(6); }
    public int elapsed() { return (short)data.get(7); }
    public boolean wireless() { return data.get(8) == 1; }
    public boolean aeOnline() { return data.get(9) == 1; }

    @Override public void broadcastChanges() { refresh(); super.broadcastChanges(); }
    @Override public ItemStack quickMoveStack(Player player,int index) { return ItemStack.EMPTY; }

    @Override public boolean stillValid(Player player) {
        return core == null || core.active() && core.getLevel() == player.level()
                && player.level().getBlockEntity(core.getBlockPos()) == core
                && player.distanceToSqr(core.getBlockPos().getCenter()) <= 64;
    }

    @Override public boolean clickMenuButton(Player player, int id) {
        if (core == null || !(player instanceof ServerPlayer sp) || sp.isSpectator() || !stillValid(player)) return false;
        boolean done = switch (id) {
            case LAUNCH -> core.launch(sp);
            case ASCEND -> core.ascend(sp);
            case DISMANTLE -> core.dismantleToAe(sp);
            default -> false;
        };
        if (done) sp.closeContainer();
        return done;
    }
}
