package com.dianzhong.lunyi.block;

import com.dianzhong.lunyi.Config;
import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.energy.IEnergyStorage;

/** FE-equivalent accounting. Keep fractional AE conversions until the next tick. */
public final class PrismCharge implements IEnergyStorage {
    public static final int RATE = 10_000_000;
    public static final int OFFLINE = 0, WAITING = 1, FE = 2, AE = 3, READY = 4, BUSY = 5;
    public interface Network {
        default void connectCore() {}
        void connect();
        boolean online(GlobalPos wireless);
        long extractFe(long limit);
        double extractAeAsFe(double limit);
        default long insertItem(Item item, long count, boolean simulate) { return 0L; }
        default void disconnectPorts() { destroy(); }
        void destroy();
    }

    private final Runnable dirty;
    private double stored;
    private int status;
    private long now, lastFe = Long.MIN_VALUE;
    private int received;
    private boolean accepting;
    private long start = -1;

    PrismCharge(Runnable dirty) { this.dirty = dirty; }
    public int status() { return status; }
    public long charge() { return (long)stored; }
    public long start() { return start; }
    public long elapsed(long tick) { return start < 0 ? -1 : Math.max(0,tick-start); }

    void tick(Network network, GlobalPos wireless, long tick) {
        long target = Config.prismJumpCost();
        if (tick != now) received = 0;
        now = tick;
        boolean justConnected = !accepting;
        accepting = false;
        if (start >= 0) { status = BUSY; return; }
        if (stored >= target) { status = READY; return; }
        if (network == null || !network.online(wireless)) { status = OFFLINE; return; }
        accepting = true;
        // An external FE pipe may tick before or after this block entity.
        if (lastFe >= tick-1) { status = FE; return; }
        double limit = Math.min(RATE,target-stored);
        long fe = network.extractFe((long)Math.ceil(limit));
        // Give push-only FE cables one tick to discover a newly enabled receiver.
        if (fe == 0 && justConnected) { status = WAITING; return; }
        double amount = fe > 0 ? fe : network.extractAeAsFe(limit);
        if (!(amount > 0) || !Double.isFinite(amount)) { status = WAITING; return; }
        stored += Math.min(limit,amount);
        status = stored >= target ? READY : fe > 0 ? FE : AE;
        dirty.run();
    }

    boolean ignite(long tick) {
        long target = Config.prismJumpCost();
        if (start >= 0 || stored < target) return false;
        stored -= target;
        start = tick;
        accepting = false;
        status = BUSY;
        dirty.run();
        return true;
    }

    void disconnect() {
        accepting = false;
        status = OFFLINE;
    }

    void stop() {
        disconnect();
        if (start >= 0) { start = -1; dirty.run(); }
    }

    void save(CompoundTag tag) {
        tag.putDouble("prismCharge",stored);
        if (start >= 0) tag.putLong("prismIgnition",start);
    }

    void load(CompoundTag tag) {
        double value = tag.getDouble("prismCharge");
        stored = Double.isFinite(value) ? Math.clamp(value,0,1_000_000_000_000L) : 0;
        start = tag.contains("prismIgnition") ? tag.getLong("prismIgnition") : -1;
        accepting = false;
    }

    @Override public int receiveEnergy(int max, boolean simulate) {
        if (!canReceive() || max <= 0) return 0;
        int amount = (int)Math.min(Math.min(max,RATE-received),Math.ceil(Config.prismJumpCost()-stored));
        if (!simulate && amount > 0) {
            stored = Math.min(Config.prismJumpCost(),stored+amount);
            received += amount;
            lastFe = now;
            status = stored >= Config.prismJumpCost() ? READY : FE;
            dirty.run();
        }
        return amount;
    }

    @Override public int extractEnergy(int max, boolean simulate) { return 0; }
    @Override public int getEnergyStored() {
        long capacity = Config.prismJumpCost();
        // An int-only FE pipe must still see free space when a 1T core passes 2^31 FE.
        return (int)Math.min(getMaxEnergyStored(),stored*Math.min(1.,(double)Integer.MAX_VALUE/capacity));
    }
    @Override public int getMaxEnergyStored() { return (int)Math.min(Integer.MAX_VALUE,Config.prismJumpCost()); }
    @Override public boolean canExtract() { return false; }
    @Override public boolean canReceive() { return accepting && stored < Config.prismJumpCost(); }
}
