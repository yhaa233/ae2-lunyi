package com.dianzhong.lunyi.compat.ae2.planner;

import appeng.api.stacks.AEKey;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 面向客户端交互式合成树、物料清单与循环诊断视图的不可变拓扑快照（全链路无上限 {@link HugeCount}）。
 */
public record CraftTreeSnapshot(
        long planId,
        AEKey targetKey,
        HugeCount requestedAmount,
        HugeCount netCraftAmount,
        HugeCount maxCraftableEstimate,
        HugeCount estimatedBytes,
        long computeTimeMicros,
        boolean readyToStart,
        boolean hasCycleOrRecursion,
        boolean externalFallbackSuggested,
        int collapsedLeafCount,
        String hostLabel,
        List<TreeNode> nodes,
        List<TreeEdge> edges,
        List<CycleSummary> cycles,
        List<ByproductEntry> byproducts,
        List<CpuOption> cpuOptions
) {
    public static final int MAX_SYNC_NODES = 2000;
    private static final int MAX_HUGE_ENCODED_LEN = 16384;

    public enum NodeStatus {
        CRAFT(0, "需合成"),
        STOCK(1, "库存充足"),
        MISSING(2, "缺少材料"),
        INFINITE(3, "无限供应"),
        CYCLE(4, "增殖循环"),
        CATALYST(5, "重复利用"),
        ERROR(6, "样板异常");

        private final int wireId;
        private final String displayName;

        NodeStatus(int wireId, String displayName) {
            this.wireId = wireId;
            this.displayName = displayName;
        }

        public int wireId() {
            return wireId;
        }

        public String displayName() {
            return displayName;
        }

        public static NodeStatus fromWireId(int id) {
            for (NodeStatus s : values()) {
                if (s.wireId == id) return s;
            }
            return CRAFT;
        }
    }

    public record TreeNode(
            int nodeId,
            AEKey key,
            NodeStatus status,
            HugeCount totalNeed,
            HugeCount fromStock,
            HugeCount toCraft,
            HugeCount craftTimes,
            HugeCount missingAmount,
            HugeCount surplusAmount,
            long yieldPerCraft,
            String providerLabel,
            String patternSummary,
            String validationCode,
            String diagnosticNote
    ) {}

    public record TreeEdge(
            int parentNodeId,
            int childNodeId,
            HugeCount transferred,
            boolean isCycleBackEdge,
            boolean isCatalystEdge
    ) {}

    public record CycleSummary(
            List<Integer> memberNodeIds,
            String formulaText,
            HugeCount borrowedSeed,
            HugeCount totalRounds,
            String seedSourceNote
    ) {}

    public record ByproductEntry(
            AEKey key,
            HugeCount amount,
            boolean isBatchRemainder
    ) {}

    public record CpuOption(
            String cpuId,
            String displayName,
            String kind,
            long storageBytes,
            long coProcessors,
            boolean unlimited,
            boolean busy,
            String speedHint
    ) {}

    // -----------------------------------------------------------------------
    // 无损紧凑网络编解码（支持任意大小 HugeCount，包括 1e100000、1e100000000 与阿伏伽德罗塔）
    // -----------------------------------------------------------------------

    public static void writeHuge(FriendlyByteBuf buf, @Nullable HugeCount value) {
        if (value == null) {
            buf.writeByte(-1);
            return;
        }
        if (value.isZero()) {
            buf.writeByte(0);
            buf.writeVarLong(0L);
            return;
        }
        if (value.fitsUnsignedPositiveLong()) {
            buf.writeByte(0);
            buf.writeVarLong(value.clampToLong());
            return;
        }
        String encoded = value.encode();
        if (encoded.length() > MAX_HUGE_ENCODED_LEN) {
            // 极端异常防护：按数量级保留最高项科学计数近似，绝不崩包
            encoded = HugeCount.powerOfTen(value.estimatedDecimalExponent()).encode();
        }
        buf.writeByte(1);
        buf.writeUtf(encoded, MAX_HUGE_ENCODED_LEN);
    }

    public static @Nullable HugeCount readHuge(FriendlyByteBuf buf) {
        byte tag = buf.readByte();
        if (tag == -1) return null;
        if (tag == 0) return HugeCount.of(buf.readVarLong());
        String encoded = buf.readUtf(MAX_HUGE_ENCODED_LEN);
        try {
            return HugeCount.decode(encoded);
        } catch (IllegalArgumentException e) {
            return HugeCount.ZERO;
        }
    }

    public static HugeCount readHugeNonNull(FriendlyByteBuf buf) {
        HugeCount v = readHuge(buf);
        return v == null ? HugeCount.ZERO : v;
    }

    public static void writeToBuf(RegistryFriendlyByteBuf buf, CraftTreeSnapshot snap) {
        buf.writeVarLong(snap.planId());
        AEKey.writeKey(buf, snap.targetKey());
        writeHuge(buf, snap.requestedAmount());
        writeHuge(buf, snap.netCraftAmount());
        writeHuge(buf, snap.maxCraftableEstimate());
        writeHuge(buf, snap.estimatedBytes());
        buf.writeVarLong(snap.computeTimeMicros());
        buf.writeBoolean(snap.readyToStart());
        buf.writeBoolean(snap.hasCycleOrRecursion());
        buf.writeBoolean(snap.externalFallbackSuggested());
        buf.writeVarInt(snap.collapsedLeafCount());
        buf.writeUtf(snap.hostLabel() == null ? "" : snap.hostLabel(), 128);

        buf.writeVarInt(snap.nodes().size());
        for (TreeNode n : snap.nodes()) {
            buf.writeVarInt(n.nodeId());
            AEKey.writeKey(buf, n.key());
            buf.writeByte(n.status().wireId());
            writeHuge(buf, n.totalNeed());
            writeHuge(buf, n.fromStock());
            writeHuge(buf, n.toCraft());
            writeHuge(buf, n.craftTimes());
            writeHuge(buf, n.missingAmount());
            writeHuge(buf, n.surplusAmount());
            buf.writeVarLong(n.yieldPerCraft());
            buf.writeUtf(n.providerLabel() == null ? "" : n.providerLabel(), 128);
            buf.writeUtf(n.patternSummary() == null ? "" : n.patternSummary(), 160);
            buf.writeUtf(n.validationCode() == null ? "OK" : n.validationCode(), 32);
            buf.writeUtf(n.diagnosticNote() == null ? "" : n.diagnosticNote(), 256);
        }

        buf.writeVarInt(snap.edges().size());
        for (TreeEdge e : snap.edges()) {
            buf.writeVarInt(e.parentNodeId());
            buf.writeVarInt(e.childNodeId());
            writeHuge(buf, e.transferred());
            buf.writeBoolean(e.isCycleBackEdge());
            buf.writeBoolean(e.isCatalystEdge());
        }

        buf.writeVarInt(snap.cycles().size());
        for (CycleSummary c : snap.cycles()) {
            buf.writeVarInt(c.memberNodeIds().size());
            for (int id : c.memberNodeIds()) {
                buf.writeVarInt(id);
            }
            buf.writeUtf(c.formulaText() == null ? "" : c.formulaText(), 256);
            writeHuge(buf, c.borrowedSeed());
            writeHuge(buf, c.totalRounds());
            buf.writeUtf(c.seedSourceNote() == null ? "" : c.seedSourceNote(), 256);
        }

        buf.writeVarInt(snap.byproducts().size());
        for (ByproductEntry b : snap.byproducts()) {
            AEKey.writeKey(buf, b.key());
            writeHuge(buf, b.amount());
            buf.writeBoolean(b.isBatchRemainder());
        }

        buf.writeVarInt(snap.cpuOptions().size());
        for (CpuOption cpu : snap.cpuOptions()) {
            buf.writeUtf(cpu.cpuId(), 64);
            buf.writeUtf(cpu.displayName(), 128);
            buf.writeUtf(cpu.kind(), 32);
            buf.writeVarLong(cpu.storageBytes());
            buf.writeVarLong(cpu.coProcessors());
            buf.writeBoolean(cpu.unlimited());
            buf.writeBoolean(cpu.busy());
            buf.writeUtf(cpu.speedHint() == null ? "" : cpu.speedHint(), 64);
        }
    }

    public static CraftTreeSnapshot readFromBuf(RegistryFriendlyByteBuf buf) {
        long planId = buf.readVarLong();
        AEKey targetKey = AEKey.readKey(buf);
        HugeCount requested = readHugeNonNull(buf);
        HugeCount netCraft = readHugeNonNull(buf);
        HugeCount maxCraftable = readHugeNonNull(buf);
        HugeCount estBytes = readHugeNonNull(buf);
        long computeMicros = buf.readVarLong();
        boolean ready = buf.readBoolean();
        boolean hasCycle = buf.readBoolean();
        boolean extFallback = buf.readBoolean();
        int collapsed = buf.readVarInt();
        String hostLabel = buf.readUtf(128);

        int nodeCount = Math.min(buf.readVarInt(), MAX_SYNC_NODES + 64);
        List<TreeNode> nodes = new ArrayList<>(nodeCount);
        for (int i = 0; i < nodeCount; i++) {
            nodes.add(new TreeNode(
                    buf.readVarInt(),
                    AEKey.readKey(buf),
                    NodeStatus.fromWireId(buf.readByte()),
                    readHugeNonNull(buf),
                    readHugeNonNull(buf),
                    readHugeNonNull(buf),
                    readHugeNonNull(buf),
                    readHugeNonNull(buf),
                    readHugeNonNull(buf),
                    buf.readVarLong(),
                    buf.readUtf(128),
                    buf.readUtf(160),
                    buf.readUtf(32),
                    buf.readUtf(256)
            ));
        }

        int edgeCount = Math.min(buf.readVarInt(), (MAX_SYNC_NODES + 64) * 8);
        List<TreeEdge> edges = new ArrayList<>(edgeCount);
        for (int i = 0; i < edgeCount; i++) {
            edges.add(new TreeEdge(
                    buf.readVarInt(),
                    buf.readVarInt(),
                    readHugeNonNull(buf),
                    buf.readBoolean(),
                    buf.readBoolean()
            ));
        }

        int cycleCount = Math.min(buf.readVarInt(), 256);
        List<CycleSummary> cycles = new ArrayList<>(cycleCount);
        for (int i = 0; i < cycleCount; i++) {
            int mCount = Math.min(buf.readVarInt(), 128);
            List<Integer> members = new ArrayList<>(mCount);
            for (int j = 0; j < mCount; j++) members.add(buf.readVarInt());
            cycles.add(new CycleSummary(
                    List.copyOf(members),
                    buf.readUtf(256),
                    readHugeNonNull(buf),
                    readHugeNonNull(buf),
                    buf.readUtf(256)
            ));
        }

        int bpCount = Math.min(buf.readVarInt(), 1024);
        List<ByproductEntry> byproducts = new ArrayList<>(bpCount);
        for (int i = 0; i < bpCount; i++) {
            byproducts.add(new ByproductEntry(
                    AEKey.readKey(buf),
                    readHugeNonNull(buf),
                    buf.readBoolean()
            ));
        }

        int cpuCount = Math.min(buf.readVarInt(), 256);
        List<CpuOption> cpus = new ArrayList<>(cpuCount);
        for (int i = 0; i < cpuCount; i++) {
            cpus.add(new CpuOption(
                    buf.readUtf(64),
                    buf.readUtf(128),
                    buf.readUtf(32),
                    buf.readVarLong(),
                    buf.readVarLong(),
                    buf.readBoolean(),
                    buf.readBoolean(),
                    buf.readUtf(64)
            ));
        }

        return new CraftTreeSnapshot(
                planId, targetKey, requested, netCraft, maxCraftable, estBytes, computeMicros,
                ready, hasCycle, extFallback, collapsed, hostLabel,
                List.copyOf(nodes), List.copyOf(edges), List.copyOf(cycles),
                List.copyOf(byproducts), List.copyOf(cpus)
        );
    }
}
