package com.dianzhong.lunyi;

import com.dianzhong.lunyi.block.Yhaa233DollBlock;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Yhaa233DollTest {
    @Test
    void firstJoinGiftTrackedAndPersistedPerPlayer() {
        AuthorDollGiftData data = new AuthorDollGiftData();
        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();

        assertFalse(data.hasReceived(alice));
        assertTrue(data.markIfFirstJoin(alice));
        assertFalse(data.markIfFirstJoin(alice));
        assertTrue(data.hasReceived(alice));
        assertFalse(data.hasReceived(bob));

        CompoundTag saved = data.save(new CompoundTag(), null);
        AuthorDollGiftData loaded = AuthorDollGiftData.load(saved, null);

        assertTrue(loaded.hasReceived(alice));
        assertFalse(loaded.markIfFirstJoin(alice));
        assertTrue(loaded.markIfFirstJoin(bob));
    }

    @Test
    void facingYawAndAngleNormalizationWork() {
        assertEquals(0.0F, Yhaa233DollBlock.DollBlockEntity.facingToYaw(Direction.NORTH));
        assertEquals(90.0F, Yhaa233DollBlock.DollBlockEntity.facingToYaw(Direction.WEST));
        assertEquals(180.0F, Yhaa233DollBlock.DollBlockEntity.facingToYaw(Direction.SOUTH));
        assertEquals(270.0F, Yhaa233DollBlock.DollBlockEntity.facingToYaw(Direction.EAST));
        assertEquals(10.0F, Yhaa233DollBlock.DollBlockEntity.normalizeAngle(370.0F));
        assertEquals(350.0F, Yhaa233DollBlock.DollBlockEntity.normalizeAngle(-10.0F));
    }

    @Test
    void wheelchairDollRecipeConsumesDollAndSpawnEgg() throws Exception {
        try (InputStream in = Yhaa233DollTest.class.getResourceAsStream(
                "/data/ae2_lunyi/recipe/yhaa233_wheelchair_doll.json")) {
            assertNotNull(in, "Wheelchair doll recipe must exist on classpath");
            JsonObject recipe = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                    .getAsJsonObject();
            assertEquals("minecraft:crafting_shapeless", recipe.get("type").getAsString());
            JsonArray ingredients = recipe.getAsJsonArray("ingredients");
            assertEquals(2, ingredients.size());
            Set<String> items = new HashSet<>();
            ingredients.forEach(el -> items.add(el.getAsJsonObject().get("item").getAsString()));
            assertEquals(Set.of("ae2_lunyi:yhaa233_doll", "ae2_lunyi:wheelchair_spawn_egg"), items);
            JsonObject result = recipe.getAsJsonObject("result");
            assertEquals("ae2_lunyi:yhaa233_wheelchair_doll", result.get("id").getAsString());
            assertEquals(1, result.get("count").getAsInt());
        }
    }
}
