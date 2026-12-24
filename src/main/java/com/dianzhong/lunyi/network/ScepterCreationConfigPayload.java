package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.item.GoldenScepterItem;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 客户端在「世界权柄 · 创世模式」轮盘或选择界面确认配置后同步给服务端写入物品数据（支持生物、药水与附魔多选）。
 */
public record ScepterCreationConfigPayload(
        boolean offhand,
        int authorityId,
        List<GoldenScepterItem.SummonEntry> summonEntries,
        List<GoldenScepterItem.EffectEntry> effects,
        String structureId,
        int magicSubModeId,
        List<GoldenScepterItem.EnchantEntry> enchantments
) implements CustomPacketPayload {

    public static final Type<ScepterCreationConfigPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "scepter_creation_config"));

    public static final StreamCodec<ByteBuf, ScepterCreationConfigPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public ScepterCreationConfigPayload decode(ByteBuf buf) {
            boolean offhand = buf.readBoolean();
            int authorityId = buf.readByte();
            int entityCount = Math.max(0, Math.min(ByteBufCodecs.VAR_INT.decode(buf), GoldenScepterItem.MAX_MULTI_SELECT));
            List<GoldenScepterItem.SummonEntry> entities = new ArrayList<>(entityCount);
            for (int i = 0; i < entityCount; i++) {
                String id = ByteBufCodecs.STRING_UTF8.decode(buf);
                String nbt = ByteBufCodecs.STRING_UTF8.decode(buf);
                int count = GoldenScepterItem.clampSummonCount(ByteBufCodecs.VAR_INT.decode(buf));
                entities.add(new GoldenScepterItem.SummonEntry(id, nbt, count));
            }
            int effectCount = Math.max(0, Math.min(ByteBufCodecs.VAR_INT.decode(buf), GoldenScepterItem.MAX_MULTI_SELECT));
            List<GoldenScepterItem.EffectEntry> effects = new ArrayList<>(effectCount);
            for (int i = 0; i < effectCount; i++) {
                String id = ByteBufCodecs.STRING_UTF8.decode(buf);
                int level = GoldenScepterItem.clampLevel(buf.readUnsignedByte());
                int duration = buf.readInt();
                effects.add(new GoldenScepterItem.EffectEntry(id, level, duration));
            }
            String structureId = ByteBufCodecs.STRING_UTF8.decode(buf);
            int magicModeId = buf.readByte();
            int enchCount = Math.max(0, Math.min(ByteBufCodecs.VAR_INT.decode(buf), GoldenScepterItem.MAX_MULTI_SELECT));
            List<GoldenScepterItem.EnchantEntry> enchants = new ArrayList<>(enchCount);
            for (int i = 0; i < enchCount; i++) {
                String id = ByteBufCodecs.STRING_UTF8.decode(buf);
                int level = GoldenScepterItem.clampLevel(buf.readUnsignedByte());
                enchants.add(new GoldenScepterItem.EnchantEntry(id, level));
            }
            return new ScepterCreationConfigPayload(
                    offhand, authorityId, List.copyOf(entities), List.copyOf(effects), structureId,
                    magicModeId, List.copyOf(enchants));
        }

        @Override
        public void encode(ByteBuf buf, ScepterCreationConfigPayload value) {
            buf.writeBoolean(value.offhand);
            buf.writeByte(value.authorityId);
            List<GoldenScepterItem.SummonEntry> entities = value.summonEntries == null ? List.of() : value.summonEntries;
            int eCount = Math.min(entities.size(), GoldenScepterItem.MAX_MULTI_SELECT);
            ByteBufCodecs.VAR_INT.encode(buf, eCount);
            for (int i = 0; i < eCount; i++) {
                var e = entities.get(i);
                ByteBufCodecs.STRING_UTF8.encode(buf, e.entityId());
                ByteBufCodecs.STRING_UTF8.encode(buf, e.nbtSnbt());
                ByteBufCodecs.VAR_INT.encode(buf, GoldenScepterItem.clampSummonCount(e.count()));
            }
            List<GoldenScepterItem.EffectEntry> effects = value.effects == null ? List.of() : value.effects;
            int fCount = Math.min(effects.size(), GoldenScepterItem.MAX_MULTI_SELECT);
            ByteBufCodecs.VAR_INT.encode(buf, fCount);
            for (int i = 0; i < fCount; i++) {
                var e = effects.get(i);
                ByteBufCodecs.STRING_UTF8.encode(buf, e.effectId());
                buf.writeByte(GoldenScepterItem.clampLevel(e.level()));
                buf.writeInt(e.durationSeconds());
            }
            ByteBufCodecs.STRING_UTF8.encode(buf, value.structureId == null ? "" : value.structureId);
            buf.writeByte(value.magicSubModeId);
            List<GoldenScepterItem.EnchantEntry> enchants = value.enchantments == null ? List.of() : value.enchantments;
            int cCount = Math.min(enchants.size(), GoldenScepterItem.MAX_MULTI_SELECT);
            ByteBufCodecs.VAR_INT.encode(buf, cCount);
            for (int i = 0; i < cCount; i++) {
                var e = enchants.get(i);
                ByteBufCodecs.STRING_UTF8.encode(buf, e.enchantId());
                buf.writeByte(GoldenScepterItem.clampLevel(e.level()));
            }
        }
    };

    public static ScepterCreationConfigPayload of(boolean offhand, GoldenScepterItem.CreationSettings s) {
        return new ScepterCreationConfigPayload(
                offhand,
                s.activeAuthority().id,
                s.summonEntries(),
                s.effects(),
                s.structureId(),
                s.magicSubMode().id,
                s.enchantments());
    }

    public GoldenScepterItem.CreationSettings toSettings() {
        return new GoldenScepterItem.CreationSettings(
                GoldenScepterItem.CreationAuthority.byId(authorityId),
                summonEntries,
                effects,
                structureId,
                GoldenScepterItem.MagicSubMode.byId(magicSubModeId),
                enchantments);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
