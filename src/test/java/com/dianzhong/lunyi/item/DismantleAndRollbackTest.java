package com.dianzhong.lunyi.item;

import com.dianzhong.lunyi.block.HolographicCoreMenu;
import com.dianzhong.lunyi.block.PrismMenu;
import com.dianzhong.lunyi.compat.ae2.Ae2Compat;
import com.dianzhong.lunyi.network.ScepterDestructionActionPayload;
import com.dianzhong.lunyi.network.ScepterDestructionUndoInfoPayload;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.netty.buffer.Unpooled;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DismantleAndRollbackTest {

    @Test
    void rleEncodeDecodeRoundTripsAllPatterns() {
        assertArrayEquals(new int[0], DestructionExcavator.encodeRle(new int[0]));
        assertArrayEquals(new int[0], DestructionExcavator.decodeRle(new int[0], 0));

        int[] single = {7};
        assertArrayEquals(new int[]{7, 1}, DestructionExcavator.encodeRle(single));
        assertArrayEquals(single, DestructionExcavator.decodeRle(DestructionExcavator.encodeRle(single), 1));

        int[] uniform = new int[4096];
        java.util.Arrays.fill(uniform, 3);
        int[] uniformRle = DestructionExcavator.encodeRle(uniform);
        assertArrayEquals(new int[]{3, 4096}, uniformRle);
        assertArrayEquals(uniform, DestructionExcavator.decodeRle(uniformRle, 4096));

        int[] mixed = {0, 0, 0, 1, 2, 2, 0, 5, 5, 5, 5, 0};
        int[] mixedRle = DestructionExcavator.encodeRle(mixed);
        assertArrayEquals(mixed, DestructionExcavator.decodeRle(mixedRle, mixed.length));

        Random rng = new Random(42L);
        int[] random = new int[2048];
        for (int i = 0; i < random.length; i++) {
            random[i] = rng.nextInt(10) < 6 ? 1 : rng.nextInt(12);
        }
        assertArrayEquals(random, DestructionExcavator.decodeRle(DestructionExcavator.encodeRle(random), random.length));
    }

    @Test
    void undoInfoPayloadCodecRoundTrip() {
        var buf1 = Unpooled.buffer();
        ScepterDestructionUndoInfoPayload.STREAM_CODEC.encode(buf1, ScepterDestructionUndoInfoPayload.EMPTY);
        var dec1 = ScepterDestructionUndoInfoPayload.STREAM_CODEC.decode(buf1);
        assertFalse(dec1.hasRecord());

        var populated = new ScepterDestructionUndoInfoPayload(
                true, "minecraft:overworld", 64, 32, 64, 120_000L, 250_000L, 18, 1730000000000L);
        var buf2 = Unpooled.buffer();
        ScepterDestructionUndoInfoPayload.STREAM_CODEC.encode(buf2, populated);
        var dec2 = ScepterDestructionUndoInfoPayload.STREAM_CODEC.decode(buf2);
        assertEquals(populated, dec2);

        ScepterDestructionUndoInfoPayload.acceptClient(populated);
        assertEquals(populated, ScepterDestructionUndoInfoPayload.clientLatest());
        ScepterDestructionUndoInfoPayload.clearClient();
        assertFalse(ScepterDestructionUndoInfoPayload.clientLatest().hasRecord());
    }

    @Test
    void destructionActionPayloadSupportsUndoActions() {
        var req = ScepterDestructionActionPayload.requestUndoInfo(true);
        var buf1 = Unpooled.buffer();
        ScepterDestructionActionPayload.STREAM_CODEC.encode(buf1, req);
        var dec1 = ScepterDestructionActionPayload.STREAM_CODEC.decode(buf1);
        assertEquals(ScepterDestructionActionPayload.ACTION_REQUEST_UNDO_INFO, dec1.action());
        assertTrue(dec1.offhand());

        var rb = ScepterDestructionActionPayload.rollback(false);
        var buf2 = Unpooled.buffer();
        ScepterDestructionActionPayload.STREAM_CODEC.encode(buf2, rb);
        var dec2 = ScepterDestructionActionPayload.STREAM_CODEC.decode(buf2);
        assertEquals(ScepterDestructionActionPayload.ACTION_ROLLBACK, dec2.action());
        assertFalse(dec2.offhand());
    }

    @Test
    void linkedExtractResultStatusInvariants() {
        assertTrue(Ae2Compat.LinkedExtractResult.success().ok());
        assertEquals(Ae2Compat.LinkedExtractResult.UNBOUND, Ae2Compat.LinkedExtractResult.unbound().status());
        assertFalse(Ae2Compat.LinkedExtractResult.unbound().ok());
        assertEquals(Ae2Compat.LinkedExtractResult.OFFLINE, Ae2Compat.LinkedExtractResult.offline().status());
        assertFalse(Ae2Compat.LinkedExtractResult.offline().ok());
        var missing = Ae2Compat.LinkedExtractResult.insufficient(null, 42L);
        assertEquals(Ae2Compat.LinkedExtractResult.INSUFFICIENT, missing.status());
        assertEquals(42L, missing.missingAmount());
        assertFalse(missing.ok());
    }

    @Test
    void dismantleMenuButtonsAndTranslationsPresent() throws Exception {
        assertNotEquals(PrismMenu.LAUNCH, PrismMenu.DISMANTLE);
        assertNotEquals(PrismMenu.ASCEND, PrismMenu.DISMANTLE);
        assertEquals(30, HolographicCoreMenu.BTN_DISMANTLE);

        List<String> requiredKeys = List.of(
                "message.ae2_lunyi.dismantle.unloaded",
                "message.ae2_lunyi.dismantle.storage_full",
                "gui.ae2_lunyi.holographic_core.btn_dismantle",
                "gui.ae2_lunyi.holographic_core.btn_dismantle_confirm",
                "message.ae2_lunyi.astral.dismantle_no_ae",
                "message.ae2_lunyi.astral.dismantled",
                "gui.ae2_lunyi.prism.dismantle",
                "gui.ae2_lunyi.prism.dismantle_unbound",
                "message.ae2_lunyi.prism.dismantle_no_ae",
                "message.ae2_lunyi.prism.dismantled",
                "gui.ae2_lunyi.scepter.destr.rollback_btn",
                "gui.ae2_lunyi.scepter.destr.rollback_confirm",
                "message.ae2_lunyi.scepter.destr_rollback_missing",
                "message.ae2_lunyi.scepter.destr_rollback_missing_detail",
                "message.ae2_lunyi.scepter.destr_rollback_done"
        );

        for (String lang : List.of("zh_cn", "en_us")) {
            try (var in = getClass().getResourceAsStream("/assets/ae2_lunyi/lang/" + lang + ".json")) {
                assertNotNull(in, "Missing lang file: " + lang);
                JsonObject obj = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
                for (String key : requiredKeys) {
                    assertTrue(obj.has(key), "Missing translation key " + key + " in " + lang);
                }
            }
        }
    }
}
