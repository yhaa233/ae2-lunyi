package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.compat.jei.AstralJeiRecipe;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 服务端 → 客户端：GZIP 压缩 + 固定 24 KB 字节分片 + 按 tick 限速发送的星渊仪配方同步包。
 * <p>
 * 仅用于多人联机远程客户端（单机房主直接读取同 JVM 内的 {@code CreatIdCompat}）。
 * 采用二进制流分片而非直接 {@code writeUtf}，彻底杜绝超长标签配方触发
 * {@code EncoderException: String too big} 或单包超出 1 MiB 导致联机断线的问题。
 */
public record AstralJeiRecipesPayload(
        int streamId,
        int chunkIndex,
        int totalChunks,
        byte[] data
) implements CustomPacketPayload {
    /** 每片严格不超过 24 KiB，远低于 Minecraft 1 MiB custom_payload 上限且对 FRP 隧道友好。 */
    public static final int CHUNK_BYTES = 24 * 1024;
    /** 解码安全上限。 */
    public static final int MAX_CHUNK_BYTES = 64 * 1024;
    /** 每 tick 最多向同一玩家发送的分片数（2 × 24 KiB = 48 KiB/tick）。 */
    private static final int CHUNKS_PER_TICK = 2;

    public static final Type<AstralJeiRecipesPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "astral_jei_recipes"));

    public static final StreamCodec<RegistryFriendlyByteBuf, AstralJeiRecipesPayload> STREAM_CODEC =
            StreamCodec.of(AstralJeiRecipesPayload::encode, AstralJeiRecipesPayload::decode);

    private static final AtomicInteger STREAM_SEQ = new AtomicInteger(1);

    private static final class PendingSend {
        final int streamId;
        final List<byte[]> chunks;
        int nextIndex;

        PendingSend(int streamId, List<byte[]> chunks) {
            this.streamId = streamId;
            this.chunks = chunks;
        }
    }

    private static final Map<UUID, PendingSend> PENDING_SENDS = new LinkedHashMap<>();
    private static List<byte[]> cachedChunks;
    private static int cachedRawSize = -1;

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    private static void encode(RegistryFriendlyByteBuf buf, AstralJeiRecipesPayload payload) {
        buf.writeVarInt(payload.streamId());
        buf.writeVarInt(payload.chunkIndex());
        buf.writeVarInt(payload.totalChunks());
        buf.writeByteArray(payload.data());
    }

    private static AstralJeiRecipesPayload decode(RegistryFriendlyByteBuf buf) {
        int streamId = buf.readVarInt();
        int chunkIndex = buf.readVarInt();
        int totalChunks = buf.readVarInt();
        byte[] data = buf.readByteArray(MAX_CHUNK_BYTES);
        return new AstralJeiRecipesPayload(streamId, chunkIndex, totalChunks, data);
    }

    /**
     * 将配方列表预解析、GZIP 压缩并切分为 ≤24 KiB 分片，入队按 tick 平滑发送给远程玩家。
     */
    public static void enqueueForPlayer(ServerPlayer player, List<String[]> rawEntries) {
        if (player == null) {
            return;
        }
        try {
            List<byte[]> chunks = getOrBuildChunks(rawEntries);
            synchronized (PENDING_SENDS) {
                PENDING_SENDS.put(player.getUUID(), new PendingSend(STREAM_SEQ.getAndIncrement(), chunks));
            }
        } catch (Throwable t) {
            ae2lunyi.LOGGER.warn("Failed to prepare Astral JEI recipe sync for {}",
                    player.getGameProfile().getName(), t);
        }
    }

    /** 服务端每 tick 调用：平滑派发待发送分片，避免登录瞬间打满 FRP/Netty 发送缓冲。 */
    public static void tickPending(MinecraftServer server) {
        if (server == null) {
            return;
        }
        synchronized (PENDING_SENDS) {
            if (PENDING_SENDS.isEmpty()) {
                return;
            }
            Iterator<Map.Entry<UUID, PendingSend>> it = PENDING_SENDS.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<UUID, PendingSend> entry = it.next();
                ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
                if (player == null || player.hasDisconnected()) {
                    it.remove();
                    continue;
                }
                PendingSend pending = entry.getValue();
                int total = pending.chunks.size();
                if (total == 0) {
                    try {
                        PacketDistributor.sendToPlayer(player,
                                new AstralJeiRecipesPayload(pending.streamId, 0, 1, new byte[0]));
                    } catch (Throwable t) {
                        ae2lunyi.LOGGER.warn("Failed to send empty Astral JEI sync packet", t);
                    }
                    it.remove();
                    continue;
                }
                int sent = 0;
                while (pending.nextIndex < total && sent < CHUNKS_PER_TICK) {
                    int idx = pending.nextIndex++;
                    try {
                        PacketDistributor.sendToPlayer(player,
                                new AstralJeiRecipesPayload(pending.streamId, idx, total, pending.chunks.get(idx)));
                    } catch (Throwable t) {
                        ae2lunyi.LOGGER.warn("Failed to send Astral JEI sync chunk {}/{} to {}",
                                idx + 1, total, player.getGameProfile().getName(), t);
                        it.remove();
                        break;
                    }
                    sent++;
                }
                if (pending.nextIndex >= total) {
                    it.remove();
                }
            }
        }
    }

    /** 数据包重载或关服时清空服务端缓存与待发队列。 */
    public static void invalidateCache() {
        cachedChunks = null;
        cachedRawSize = -1;
    }

    public static void clearServerState() {
        synchronized (PENDING_SENDS) {
            PENDING_SENDS.clear();
        }
        invalidateCache();
    }

    private static synchronized List<byte[]> getOrBuildChunks(List<String[]> rawEntries) throws IOException {
        int size = rawEntries == null ? 0 : rawEntries.size();
        if (cachedChunks != null && cachedRawSize == size) {
            return cachedChunks;
        }
        AstralJeiRecipe.SplitResult split = AstralJeiRecipe.split(rawEntries);
        byte[] compressed = compress(split);
        List<byte[]> chunks = slice(compressed, CHUNK_BYTES);
        cachedChunks = chunks;
        cachedRawSize = size;
        ae2lunyi.LOGGER.info("Prepared Astral JEI sync stream: {} multiblock, {} normal recipes -> {} bytes in {} chunks",
                split.multiblock().size(), split.normal().size(), compressed.length, chunks.size());
        return chunks;
    }

    // ------------------------------------------------------------------
    // 二进制 GZIP 序列化 / 反序列化（无 32KB/64KB UTF 长度限制）
    // ------------------------------------------------------------------

    public static byte[] compress(AstralJeiRecipe.SplitResult split) throws IOException {
        ByteArrayOutputStream rawOut = new ByteArrayOutputStream(8192);
        try (GZIPOutputStream gzip = new GZIPOutputStream(rawOut);
             DataOutputStream out = new DataOutputStream(gzip)) {
            writeRecipeList(out, split.multiblock());
            writeRecipeList(out, split.normal());
        }
        return rawOut.toByteArray();
    }

    public static AstralJeiRecipe.SplitResult decompress(byte[] compressed) throws IOException {
        if (compressed == null || compressed.length == 0) {
            return new AstralJeiRecipe.SplitResult(List.of(), List.of());
        }
        try (GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(compressed));
             DataInputStream in = new DataInputStream(gzip)) {
            List<AstralJeiRecipe> multiblock = readRecipeList(in, true);
            List<AstralJeiRecipe> normal = readRecipeList(in, false);
            return new AstralJeiRecipe.SplitResult(multiblock, normal);
        }
    }

    public static List<byte[]> slice(byte[] bytes, int chunkSize) {
        if (bytes == null || bytes.length == 0) {
            return List.of(new byte[0]);
        }
        int step = Math.max(1, chunkSize);
        List<byte[]> chunks = new ArrayList<>((bytes.length + step - 1) / step);
        for (int offset = 0; offset < bytes.length; offset += step) {
            int len = Math.min(step, bytes.length - offset);
            byte[] part = new byte[len];
            System.arraycopy(bytes, offset, part, 0, len);
            chunks.add(part);
        }
        return List.copyOf(chunks);
    }

    private static void writeRecipeList(DataOutputStream out, List<AstralJeiRecipe> recipes) throws IOException {
        out.writeInt(recipes.size());
        for (AstralJeiRecipe r : recipes) {
            writeString(out, r.id());
            writeString(out, r.type());
            out.writeInt(r.inputs().size());
            for (AstralJeiRecipe.SlotEntry slot : r.inputs()) {
                out.writeLong(slot.amount());
                out.writeInt(slot.ids().size());
                for (String id : slot.ids()) {
                    writeString(out, id);
                }
            }
            out.writeInt(r.outputs().size());
            for (AstralJeiRecipe.OutputEntry entry : r.outputs()) {
                writeString(out, entry.id());
                out.writeLong(entry.amount());
            }
        }
    }

    private static List<AstralJeiRecipe> readRecipeList(DataInputStream in, boolean multiblock) throws IOException {
        int count = in.readInt();
        if (count <= 0) {
            return List.of();
        }
        List<AstralJeiRecipe> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            String id = readString(in);
            String type = readString(in);
            int inCount = in.readInt();
            List<AstralJeiRecipe.SlotEntry> inputs = new ArrayList<>(Math.max(0, inCount));
            for (int j = 0; j < inCount; j++) {
                long amount = in.readLong();
                int altCount = in.readInt();
                List<String> alts = new ArrayList<>(Math.max(0, altCount));
                for (int k = 0; k < altCount; k++) {
                    alts.add(readString(in));
                }
                inputs.add(new AstralJeiRecipe.SlotEntry(List.copyOf(alts), amount));
            }
            int outCount = in.readInt();
            List<AstralJeiRecipe.OutputEntry> outputs = new ArrayList<>(Math.max(0, outCount));
            for (int j = 0; j < outCount; j++) {
                String outId = readString(in);
                long amount = in.readLong();
                outputs.add(new AstralJeiRecipe.OutputEntry(outId, amount));
            }
            list.add(new AstralJeiRecipe(id, type, List.copyOf(inputs), List.copyOf(outputs), multiblock));
        }
        return List.copyOf(list);
    }

    private static void writeString(DataOutputStream out, String s) throws IOException {
        byte[] utf8 = (s == null ? "" : s).getBytes(StandardCharsets.UTF_8);
        out.writeInt(utf8.length);
        out.write(utf8);
    }

    private static String readString(DataInputStream in) throws IOException {
        int len = in.readInt();
        if (len <= 0) {
            return "";
        }
        byte[] utf8 = new byte[len];
        in.readFully(utf8);
        return new String(utf8, StandardCharsets.UTF_8);
    }
}
