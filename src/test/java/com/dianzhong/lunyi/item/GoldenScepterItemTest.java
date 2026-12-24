package com.dianzhong.lunyi.item;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.dianzhong.lunyi.network.ScepterConfigPayload;
import io.netty.buffer.Unpooled;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.ItemAbilities;
import org.junit.jupiter.api.Test;

class GoldenScepterItemTest {

    @Test
    void modeDefaultsToToolAndSwitchesCleanly() {
        var def = GoldenScepterItem.Settings.defaultSettings();
        assertEquals(GoldenScepterItem.Mode.TOOL, def.mode());
        assertTrue(def.isToolMode());
        assertEquals(255, def.lootingLevel());

        var creation = def.withMode(GoldenScepterItem.Mode.CREATION);
        assertEquals(GoldenScepterItem.Mode.CREATION, creation.mode());
        assertFalse(creation.isToolMode());
        assertFalse(creation.isAxeActive());
        assertFalse(creation.isShovelActive());
        assertFalse(creation.isHoeActive());
        assertFalse(creation.isShearsActive());

        var backToTool = creation.withMode(GoldenScepterItem.Mode.TOOL);
        assertEquals(GoldenScepterItem.Mode.TOOL, backToTool.mode());
        assertTrue(backToTool.isToolMode());
    }

    @Test
    void silkTouchAndFortuneRemainMutuallyExclusiveAndLevelsClamp() {
        var s = GoldenScepterItem.Settings.defaultSettings()
                .withFortuneLevel(999)
                .withFortuneEnabled(true)
                .withEfficiencyLevel(-5)
                .withEfficiencyEnabled(true)
                .withLootingLevel(500)
                .withLootingEnabled(true);
        assertTrue(s.fortuneEnabled());
        assertEquals(255, s.fortuneLevel());
        assertEquals(1, s.efficiencyLevel());
        assertEquals(255, s.lootingLevel());
        assertFalse(s.silkTouch());

        var silk = s.withSilkTouch(true);
        assertTrue(silk.silkTouch());
        assertFalse(silk.fortuneEnabled());
        assertTrue(silk.lootingEnabled());
        assertEquals(255, silk.lootingLevel());
    }

    @Test
    void omniToolSubTogglesBehaveIndependently() {
        var s = GoldenScepterItem.Settings.defaultSettings().withOmniTool(true);
        assertEquals(4, s.activeOmniCount());
        assertTrue(s.isAxeActive());
        assertTrue(s.isShovelActive());
        assertTrue(s.isHoeActive());
        assertTrue(s.isShearsActive());

        var noHoe = s.withHoeEnabled(false);
        assertEquals(3, noHoe.activeOmniCount());
        assertFalse(noHoe.isHoeActive());
        assertTrue(noHoe.isAxeActive());

        var allOff = noHoe.withAxeEnabled(false).withShovelEnabled(false).withShearsEnabled(false);
        assertFalse(allOff.omniTool());
        assertEquals(0, allOff.activeOmniCount());

        var restored = allOff.withOmniTool(true);
        assertEquals(4, restored.activeOmniCount());
    }

    @Test
    void configPayloadRoundTripsAllFieldsAndModes() {
        var original = GoldenScepterItem.Settings.defaultSettings()
                .withMode(GoldenScepterItem.Mode.CREATION)
                .withSilkTouch(true)
                .withFortuneLevel(123)
                .withEfficiencyEnabled(true)
                .withEfficiencyLevel(200)
                .withAutoSmelt(true)
                .withOmniTool(true)
                .withAxeEnabled(false)
                .withShearsEnabled(false)
                .withLootingEnabled(true)
                .withLootingLevel(77)
                .withMiningDropTarget(GoldenScepterItem.DropTarget.AE_NETWORK)
                .withLootDropTarget(GoldenScepterItem.DropTarget.INVENTORY)
                .withAeAutoConnect(false)
                .withKillFriendlyMobs(true)
                .withBeheading(true)
                .withCapturing(true);

        var buf = Unpooled.buffer();
        ScepterConfigPayload.STREAM_CODEC.encode(buf, ScepterConfigPayload.of(true, original));
        ScepterConfigPayload decoded = ScepterConfigPayload.STREAM_CODEC.decode(buf);

        assertTrue(decoded.offhand());
        assertEquals(original, decoded.toSettings());
        assertEquals(GoldenScepterItem.DropTarget.AE_NETWORK, decoded.toSettings().miningDropTarget());
        assertEquals(GoldenScepterItem.DropTarget.INVENTORY, decoded.toSettings().lootDropTarget());
        assertFalse(decoded.toSettings().aeAutoConnect());
        assertTrue(decoded.toSettings().killFriendlyMobs());
        assertTrue(decoded.toSettings().beheading());
        assertTrue(decoded.toSettings().capturing());
    }

    @Test
    void beheadingAndCapturingPersistAndResolveHeadsAndEggs() {
        GoldenScepterItem item = com.dianzhong.lunyi.registry.ModItems.GOLDEN_SCEPTER.get();
        ItemStack stack = item.getDefaultInstance();
        var def = GoldenScepterItem.readSettings(stack);
        assertFalse(def.beheading());
        assertFalse(def.capturing());

        GoldenScepterItem.writeSettings(stack, def.withBeheading(true).withCapturing(true));
        var updated = GoldenScepterItem.readSettings(stack);
        assertTrue(updated.beheading());
        assertTrue(updated.capturing());

        assertEquals(net.minecraft.world.item.Items.WITHER_SKELETON_SKULL,
                ScepterMobDrops.resolveHeadItem(net.minecraft.world.entity.EntityType.WITHER_SKELETON, null));
        assertEquals(net.minecraft.world.item.Items.ZOMBIE_HEAD,
                ScepterMobDrops.resolveHeadItem(net.minecraft.world.entity.EntityType.ZOMBIE, null));
        assertEquals(net.minecraft.world.item.Items.DRAGON_HEAD,
                ScepterMobDrops.resolveHeadItem(net.minecraft.world.entity.EntityType.ENDER_DRAGON, null));
        assertEquals(net.minecraft.world.item.Items.AIR,
                ScepterMobDrops.resolveHeadItem(net.minecraft.world.entity.EntityType.COW, null));

        assertEquals(net.minecraft.world.item.Items.ZOMBIE_SPAWN_EGG,
                ScepterMobDrops.resolveSpawnEggItem(net.minecraft.world.entity.EntityType.ZOMBIE));
        assertEquals(net.minecraft.world.item.Items.WITHER_SPAWN_EGG,
                ScepterMobDrops.resolveSpawnEggItem(net.minecraft.world.entity.EntityType.WITHER));
        assertEquals(net.minecraft.world.item.Items.ENDER_DRAGON_SPAWN_EGG,
                ScepterMobDrops.resolveSpawnEggItem(net.minecraft.world.entity.EntityType.ENDER_DRAGON));
    }

    @Test
    void killFriendlyMobsDefaultsFalsePersistsAndFiltersTargets() {
        GoldenScepterItem item = com.dianzhong.lunyi.registry.ModItems.GOLDEN_SCEPTER.get();
        ItemStack stack = item.getDefaultInstance();
        assertFalse(GoldenScepterItem.readSettings(stack).killFriendlyMobs());

        GoldenScepterItem.writeSettings(stack, GoldenScepterItem.readSettings(stack).withKillFriendlyMobs(true));
        assertTrue(GoldenScepterItem.readSettings(stack).killFriendlyMobs());

        GoldenScepterItem.writeSettings(stack, GoldenScepterItem.readSettings(stack).withKillFriendlyMobs(false));
        assertFalse(GoldenScepterItem.readSettings(stack).killFriendlyMobs());

        // 友好生物过滤：怪物（Enemy 或 MONSTER 分类）始终不排除，村民/动物在关闭开关时排除、开启时不排除
        var cow = mock(net.minecraft.world.entity.animal.Cow.class);
        org.mockito.Mockito.doReturn(net.minecraft.world.entity.EntityType.COW).when(cow).getType();
        assertTrue(YaoriTargets.isFriendly(cow));
        assertTrue(YaoriTargets.isExcluded(cow, false));
        assertFalse(YaoriTargets.isExcluded(cow, true));

        var villager = mock(net.minecraft.world.entity.npc.Villager.class);
        org.mockito.Mockito.doReturn(net.minecraft.world.entity.EntityType.VILLAGER).when(villager).getType();
        assertTrue(YaoriTargets.isFriendly(villager));
        assertTrue(YaoriTargets.isExcluded(villager, false));
        assertFalse(YaoriTargets.isExcluded(villager, true));

        var zombie = mock(net.minecraft.world.entity.monster.Zombie.class);
        org.mockito.Mockito.doReturn(net.minecraft.world.entity.EntityType.ZOMBIE).when(zombie).getType();
        assertFalse(YaoriTargets.isFriendly(zombie));
        assertFalse(YaoriTargets.isExcluded(zombie, false));
        assertFalse(YaoriTargets.isExcluded(zombie, true));

        // 玩家即使开启“杀死友好生物”也始终受保护
        var player = mock(net.minecraft.world.entity.player.Player.class);
        assertTrue(YaoriTargets.isExcluded(player, true));
    }

    @Test
    void aeAutoConnectDefaultsTrueAndPersistsOnItemStack() {
        GoldenScepterItem item = com.dianzhong.lunyi.registry.ModItems.GOLDEN_SCEPTER.get();
        ItemStack stack = item.getDefaultInstance();
        assertTrue(GoldenScepterItem.readSettings(stack).aeAutoConnect());

        GoldenScepterItem.writeSettings(stack, GoldenScepterItem.readSettings(stack).withAeAutoConnect(false));
        assertFalse(GoldenScepterItem.readSettings(stack).aeAutoConnect());

        GoldenScepterItem.writeSettings(stack, GoldenScepterItem.readSettings(stack).withAeAutoConnect(true));
        assertTrue(GoldenScepterItem.readSettings(stack).aeAutoConnect());

        // 切换到创世模式后，开启自动连接时依然能获取 AE 自动连接目标；关闭后不再触发
        var ap = net.minecraft.core.GlobalPos.of(
                net.minecraft.world.level.Level.OVERWORLD, new net.minecraft.core.BlockPos(1, 64, 2));
        GoldenScepterItem.setAeLinkPos(stack, ap);
        GoldenScepterItem.writeSettings(stack, GoldenScepterItem.readSettings(stack)
                .withMode(GoldenScepterItem.Mode.CREATION)
                .withAeAutoConnect(true));
        assertEquals(ap, GoldenScepterItem.getAutoConnectTarget(null, stack));

        GoldenScepterItem.writeSettings(stack, GoldenScepterItem.readSettings(stack).withAeAutoConnect(false));
        assertNull(GoldenScepterItem.getAutoConnectTarget(null, stack));
    }

    @Test
    void aeCrossDimensionLinkPersistsAndClearsCleanly() {
        GoldenScepterItem item = com.dianzhong.lunyi.registry.ModItems.GOLDEN_SCEPTER.get();
        ItemStack stack = item.getDefaultInstance();
        assertNull(GoldenScepterItem.getAeLinkPos(stack));

        var netherPos = net.minecraft.core.GlobalPos.of(
                net.minecraft.world.level.Level.NETHER, new net.minecraft.core.BlockPos(-42, 78, 315));
        GoldenScepterItem.setAeLinkPos(stack, netherPos);
        assertEquals(netherPos, GoldenScepterItem.getAeLinkPos(stack));

        // 写入设置不影响 AE 绑定坐标
        GoldenScepterItem.writeSettings(stack, GoldenScepterItem.readSettings(stack)
                .withMiningDropTarget(GoldenScepterItem.DropTarget.AE_NETWORK)
                .withLootDropTarget(GoldenScepterItem.DropTarget.INVENTORY));
        assertEquals(netherPos, GoldenScepterItem.getAeLinkPos(stack));
        assertEquals(GoldenScepterItem.DropTarget.AE_NETWORK, GoldenScepterItem.readSettings(stack).miningDropTarget());
        assertEquals(GoldenScepterItem.DropTarget.INVENTORY, GoldenScepterItem.readSettings(stack).lootDropTarget());

        GoldenScepterItem.clearAeLinkPos(stack);
        assertNull(GoldenScepterItem.getAeLinkPos(stack));
    }

    @Test
    void anvilCombinesYaoriAndMuchuInEitherOrderAndInheritsSettings() {
        ItemStack yaori = com.dianzhong.lunyi.registry.ModItems.YAORI.get().getDefaultInstance();
        YaoriSword.writeSettings(yaori, new YaoriSword.Settings(true, 188));

        ItemStack muchu = com.dianzhong.lunyi.registry.ModItems.MUCHU.get().getDefaultInstance();
        MuchuPickaxe.writeSettings(muchu, MuchuPickaxe.Settings.DEFAULT
                .withFortuneEnabled(true)
                .withFortuneLevel(150)
                .withEfficiencyEnabled(true)
                .withEfficiencyLevel(220)
                .withAutoSmelt(true)
                .withOmniTool(true)
                .withHoeEnabled(false));

        // 顺序 1：曜日 + 暮初
        var event1 = new net.neoforged.neoforge.event.AnvilUpdateEvent(yaori, muchu, "", 0, null);
        GoldenScepterItem.onAnvilUpdate(event1);
        assertTrue(event1.getOutput().is(com.dianzhong.lunyi.registry.ModItems.GOLDEN_SCEPTER.get()));
        assertEquals(1, event1.getCost());
        assertEquals(1, event1.getMaterialCost());

        var inherited = GoldenScepterItem.readSettings(event1.getOutput());
        assertEquals(GoldenScepterItem.Mode.TOOL, inherited.mode());
        assertTrue(inherited.lootingEnabled());
        assertEquals(188, inherited.lootingLevel());
        assertTrue(inherited.fortuneEnabled());
        assertEquals(150, inherited.fortuneLevel());
        assertTrue(inherited.efficiencyEnabled());
        assertEquals(220, inherited.efficiencyLevel());
        assertTrue(inherited.autoSmelt());
        assertTrue(inherited.isAxeActive());
        assertFalse(inherited.isHoeActive());

        // 顺序 2：暮初 + 曜日
        var event2 = new net.neoforged.neoforge.event.AnvilUpdateEvent(muchu, yaori, "", 0, null);
        GoldenScepterItem.onAnvilUpdate(event2);
        assertTrue(event2.getOutput().is(com.dianzhong.lunyi.registry.ModItems.GOLDEN_SCEPTER.get()));
        assertEquals(inherited, GoldenScepterItem.readSettings(event2.getOutput()));
    }

    @Test
    void creationSettingsAndPayloadsRoundTripCleanly() {
        GoldenScepterItem item = com.dianzhong.lunyi.registry.ModItems.GOLDEN_SCEPTER.get();
        ItemStack stack = item.getDefaultInstance();

        var effects = java.util.List.of(
                new GoldenScepterItem.EffectEntry("minecraft:strength", 255, GoldenScepterItem.INFINITE_EFFECT_DURATION_SEC),
                new GoldenScepterItem.EffectEntry("minecraft:speed", 10, 180));
        var entities = java.util.List.of("minecraft:warden", "minecraft:iron_golem", "minecraft:allay");
        var enchants = java.util.List.of(
                new GoldenScepterItem.EnchantEntry("minecraft:sharpness", 255),
                new GoldenScepterItem.EnchantEntry("minecraft:fortune", 100),
                new GoldenScepterItem.EnchantEntry("minecraft:silk_touch", 1));
        var cs = GoldenScepterItem.CreationSettings.DEFAULT
                .withSummonEntities(entities)
                .withStructure("minecraft:ancient_city")
                .withMagicSelection(GoldenScepterItem.MagicSubMode.ENCHANT, effects, enchants);

        GoldenScepterItem.writeCreationSettings(stack, cs);
        assertEquals(cs, GoldenScepterItem.readCreationSettings(stack));
        assertEquals(3, GoldenScepterItem.readCreationSettings(stack).summonEntities().size());
        assertEquals(2, GoldenScepterItem.readCreationSettings(stack).effects().size());
        assertEquals(GoldenScepterItem.MagicSubMode.ENCHANT, GoldenScepterItem.readCreationSettings(stack).magicSubMode());
        assertEquals(3, GoldenScepterItem.readCreationSettings(stack).enchantments().size());
        assertEquals(255, GoldenScepterItem.readCreationSettings(stack).enchantments().get(0).level());
        assertEquals(10, GoldenScepterItem.readCreationSettings(stack).effects().get(1).level());

        // 写入创世配置不会破坏工具模式配置
        GoldenScepterItem.writeSettings(stack, GoldenScepterItem.readSettings(stack).withAutoSmelt(true));
        assertEquals(cs, GoldenScepterItem.readCreationSettings(stack));
        assertTrue(GoldenScepterItem.readSettings(stack).autoSmelt());

        // ScepterCreationConfigPayload 多选编解码校验
        var buf = Unpooled.buffer();
        com.dianzhong.lunyi.network.ScepterCreationConfigPayload.STREAM_CODEC.encode(
                buf, com.dianzhong.lunyi.network.ScepterCreationConfigPayload.of(true, cs));
        var decoded = com.dianzhong.lunyi.network.ScepterCreationConfigPayload.STREAM_CODEC.decode(buf);
        assertTrue(decoded.offhand());
        assertEquals(cs, decoded.toSettings());

        // ScepterStructureListPayload 编解码校验
        var listBuf = Unpooled.buffer();
        var ids = java.util.List.of("minecraft:ancient_city", "minecraft:village_plains", "cataclysm:soul_black_smith");
        com.dianzhong.lunyi.network.ScepterStructureListPayload.STREAM_CODEC.encode(
                listBuf, new com.dianzhong.lunyi.network.ScepterStructureListPayload(ids));
        var decodedList = com.dianzhong.lunyi.network.ScepterStructureListPayload.STREAM_CODEC.decode(listBuf);
        assertEquals(ids, decodedList.structureIds());
    }

    @Test
    void summonEntriesNbtPersistRoundTripAndValidateCleanly() {
        GoldenScepterItem item = com.dianzhong.lunyi.registry.ModItems.GOLDEN_SCEPTER.get();
        ItemStack stack = item.getDefaultInstance();

        var entries = java.util.List.of(
                new GoldenScepterItem.SummonEntry("productivebees:configurable_bee", "{type:\"productivebees:diamond\"}"),
                new GoldenScepterItem.SummonEntry("productivebees:configurable_bee", "{type:\"productivebees:gold\",NoAI:1b}"),
                new GoldenScepterItem.SummonEntry("minecraft:creeper", "{powered:1b}"),
                new GoldenScepterItem.SummonEntry("minecraft:zombie", "{}")
        );
        var cs = GoldenScepterItem.CreationSettings.DEFAULT.withSummonEntries(entries);
        assertEquals(4, cs.summonEntries().size());
        assertEquals("", cs.summonEntries().get(3).nbtSnbt());
        assertFalse(cs.summonEntries().get(3).hasNbt());
        assertTrue(cs.summonEntries().get(0).hasNbt());

        GoldenScepterItem.writeCreationSettings(stack, cs);
        var loaded = GoldenScepterItem.readCreationSettings(stack);
        assertEquals(cs, loaded);
        assertEquals("{type:\"productivebees:diamond\"}", loaded.summonEntries().get(0).nbtSnbt());
        assertEquals("{type:\"productivebees:gold\",NoAI:1b}", loaded.summonEntries().get(1).nbtSnbt());

        var buf = Unpooled.buffer();
        com.dianzhong.lunyi.network.ScepterCreationConfigPayload.STREAM_CODEC.encode(
                buf, com.dianzhong.lunyi.network.ScepterCreationConfigPayload.of(false, cs));
        var decoded = com.dianzhong.lunyi.network.ScepterCreationConfigPayload.STREAM_CODEC.decode(buf);
        assertEquals(cs, decoded.toSettings());

        // SNBT 校验与清洗
        assertTrue(GoldenScepterItem.SummonEntry.isValidNbtOrEmpty(""));
        assertTrue(GoldenScepterItem.SummonEntry.isValidNbtOrEmpty("{}"));
        assertTrue(GoldenScepterItem.SummonEntry.isValidNbtOrEmpty("{powered:1b,NoAI:1b}"));
        assertFalse(GoldenScepterItem.SummonEntry.isValidNbtOrEmpty("{powered:1b"));

        var rawTag = GoldenScepterItem.SummonEntry.parseNbtOrNull(
                "{id:\"minecraft:creeper\",UUID:[I;1,2,3,4],Pos:[0.0d,64.0d,0.0d],powered:1b,NoAI:1b}");
        assertNotNull(rawTag);
        var clean = GoldenScepterItem.SummonEntry.sanitizeEntityNbt(rawTag);
        assertFalse(clean.contains("id"));
        assertFalse(clean.contains("UUID"));
        assertFalse(clean.contains("Pos"));
        assertTrue(clean.getBoolean("powered"));
        assertTrue(clean.getBoolean("NoAI"));

        // 通用开关与 NBT 合并
        String toggled = com.dianzhong.lunyi.client.EntityNbtCatalog.toggleBooleanFlag("{powered:1b}", "NoAI");
        assertTrue(com.dianzhong.lunyi.client.EntityNbtCatalog.hasBooleanFlag(toggled, "NoAI"));
        assertTrue(com.dianzhong.lunyi.client.EntityNbtCatalog.hasBooleanFlag(toggled, "powered"));
        String toggledOff = com.dianzhong.lunyi.client.EntityNbtCatalog.toggleBooleanFlag(toggled, "NoAI");
        assertFalse(com.dianzhong.lunyi.client.EntityNbtCatalog.hasBooleanFlag(toggledOff, "NoAI"));
        assertTrue(com.dianzhong.lunyi.client.EntityNbtCatalog.hasBooleanFlag(toggledOff, "powered"));

        String merged = com.dianzhong.lunyi.client.EntityNbtCatalog.mergeNbt(
                "{type:\"productivebees:diamond\",NoAI:1b}", "{type:\"productivebees:gold\"}");
        var mergedTag = GoldenScepterItem.SummonEntry.parseNbtOrNull(merged);
        assertNotNull(mergedTag);
        assertEquals("productivebees:gold", mergedTag.getString("type"));
        assertTrue(mergedTag.getBoolean("NoAI"));
    }

    @Test
    void toolActionsRespectActiveModeAndOmniSubToggles() {
        GoldenScepterItem item = com.dianzhong.lunyi.registry.ModItems.GOLDEN_SCEPTER.get();
        ItemStack stack = item.getDefaultInstance();

        // 默认工具模式：具备镐 + 剑动作，但全能工具默认关闭
        assertTrue(item.canPerformAction(stack, ItemAbilities.PICKAXE_DIG));
        assertTrue(item.canPerformAction(stack, ItemAbilities.SWORD_SWEEP));
        assertFalse(item.canPerformAction(stack, ItemAbilities.AXE_STRIP));

        // 开启全能工具并关掉锄头
        GoldenScepterItem.writeSettings(stack, GoldenScepterItem.readSettings(stack)
                .withOmniTool(true)
                .withHoeEnabled(false));
        assertTrue(item.canPerformAction(stack, ItemAbilities.AXE_STRIP));
        assertTrue(item.canPerformAction(stack, ItemAbilities.SHOVEL_FLATTEN));
        assertTrue(item.canPerformAction(stack, ItemAbilities.SHEARS_DIG));
        assertFalse(item.canPerformAction(stack, ItemAbilities.HOE_TILL));

        BlockState logState = mock(BlockState.class);
        when(logState.is(BlockTags.MINEABLE_WITH_AXE)).thenReturn(true);
        assertTrue(item.isCorrectToolForDrops(stack, logState));

        BlockState bedrock = mock(BlockState.class);
        when(bedrock.is(Blocks.BEDROCK)).thenReturn(true);
        assertTrue(item.isCorrectToolForDrops(stack, bedrock));

        // 切到创世模式：关闭工具能力
        GoldenScepterItem.writeSettings(stack, GoldenScepterItem.readSettings(stack)
                .withMode(GoldenScepterItem.Mode.CREATION));
        assertFalse(item.canPerformAction(stack, ItemAbilities.PICKAXE_DIG));
        assertFalse(item.canPerformAction(stack, ItemAbilities.AXE_STRIP));
        assertFalse(item.isCorrectToolForDrops(stack, bedrock));
    }

    @Test
    void destructionSettingsPersistenceLimitsAndDirectionalExpansion() {
        GoldenScepterItem item = com.dianzhong.lunyi.registry.ModItems.GOLDEN_SCEPTER.get();
        ItemStack stack = item.getDefaultInstance();

        var p1 = net.minecraft.core.GlobalPos.of(
                net.minecraft.world.level.Level.OVERWORLD, new net.minecraft.core.BlockPos(10, 64, 20));
        var p2 = net.minecraft.core.GlobalPos.of(
                net.minecraft.world.level.Level.OVERWORLD, new net.minecraft.core.BlockPos(19, 73, 29));
        var chest = net.minecraft.core.GlobalPos.of(
                net.minecraft.world.level.Level.NETHER, new net.minecraft.core.BlockPos(1, 2, 3));

        var ds = GoldenScepterItem.DestructionSettings.DEFAULT
                .withFortuneLevel(255)
                .withFortuneEnabled(true)
                .withAutoSmelt(true)
                .withOutputMode(GoldenScepterItem.DestructionOutput.CONTAINER)
                .withSelection(p1, p2)
                .withBoundContainer(chest);

        GoldenScepterItem.writeDestructionSettings(stack, ds);
        var loaded = GoldenScepterItem.readDestructionSettings(stack);
        assertEquals(ds, loaded);
        assertEquals(10, loaded.selectionSpanX());
        assertEquals(10, loaded.selectionSpanY());
        assertEquals(10, loaded.selectionSpanZ());
        assertEquals(1000L, loaded.selectionVolume());
        assertTrue(loaded.isSelectionSpanValid());

        // 精准与时运互斥
        var silkDs = loaded.withSilkTouch(true);
        assertTrue(silkDs.silkTouch());
        assertFalse(silkDs.fortuneEnabled());

        // 1024 XZ 校验与 Y 高度不限
        assertTrue(GoldenScepterItem.DestructionSettings.isSpanWithinLimit(
                new net.minecraft.core.BlockPos(0, -64, 0),
                new net.minecraft.core.BlockPos(1023, 319, 1023)));
        assertFalse(GoldenScepterItem.DestructionSettings.isSpanWithinLimit(
                new net.minecraft.core.BlockPos(0, 0, 0),
                new net.minecraft.core.BlockPos(1024, 0, 0)));

        // Alt+滚轮 / Shift+Alt+滚轮 沿面向方向微调与 1024 上限钳制
        var expandedEast = loaded.expandSelection(net.minecraft.core.Direction.EAST, 50, -64, 319);
        assertNotNull(expandedEast);
        assertEquals(60, expandedEast.selectionSpanX());
        assertEquals(10, expandedEast.selectionSpanZ());

        var shrunkEast = expandedEast.expandSelection(net.minecraft.core.Direction.EAST, -500, -64, 319);
        assertNotNull(shrunkEast);
        assertEquals(1, shrunkEast.selectionSpanX());

        var clampedWest = loaded.expandSelection(net.minecraft.core.Direction.WEST, 2000, -64, 319);
        assertNotNull(clampedWest);
        assertEquals(1024, clampedWest.selectionSpanX());

        var expandedUp = loaded.expandSelection(net.minecraft.core.Direction.UP, 500, -64, 319);
        assertNotNull(expandedUp);
        assertEquals(319, Math.max(expandedUp.pos1().pos().getY(), expandedUp.pos2().pos().getY()));

        // 单点即可 Alt+滚轮拉出选区
        var single = GoldenScepterItem.DestructionSettings.DEFAULT.withSelection(p1, null);
        var extruded = single.expandSelection(net.minecraft.core.Direction.SOUTH, 50, -64, 319);
        assertNotNull(extruded);
        assertTrue(extruded.hasFullSelection());
        assertEquals(51, extruded.selectionSpanZ());
    }

    @Test
    void destructionPayloadsAndExcavatorHelpersWorkCleanly() {
        var cfg = new com.dianzhong.lunyi.network.ScepterDestructionConfigPayload(
                true, false, true, 180, true, GoldenScepterItem.DestructionOutput.AE_NETWORK.id, false);
        var buf1 = Unpooled.buffer();
        com.dianzhong.lunyi.network.ScepterDestructionConfigPayload.STREAM_CODEC.encode(buf1, cfg);
        assertEquals(cfg, com.dianzhong.lunyi.network.ScepterDestructionConfigPayload.STREAM_CODEC.decode(buf1));

        var act = com.dianzhong.lunyi.network.ScepterDestructionActionPayload.expand(
                false, net.minecraft.core.Direction.NORTH, 50);
        var buf2 = Unpooled.buffer();
        com.dianzhong.lunyi.network.ScepterDestructionActionPayload.STREAM_CODEC.encode(buf2, act);
        var actDec = com.dianzhong.lunyi.network.ScepterDestructionActionPayload.STREAM_CODEC.decode(buf2);
        assertEquals(act, actDec);
        assertEquals(net.minecraft.core.Direction.NORTH, actDec.facing());

        var exec = com.dianzhong.lunyi.network.ScepterExecutePayload.of(
                false, new net.minecraft.core.BlockPos(12, 70, -8), true);
        var buf3 = Unpooled.buffer();
        com.dianzhong.lunyi.network.ScepterExecutePayload.STREAM_CODEC.encode(buf3, exec);
        var execDec = com.dianzhong.lunyi.network.ScepterExecutePayload.STREAM_CODEC.decode(buf3);
        assertEquals(exec, execDec);
        assertEquals(new net.minecraft.core.BlockPos(12, 70, -8), execDec.targetPosOrNull());

        var refresh = new com.dianzhong.lunyi.network.ScepterChunkRefreshPayload(-5, 3, -2, 8, -4, 15);
        var buf4 = Unpooled.buffer();
        com.dianzhong.lunyi.network.ScepterChunkRefreshPayload.STREAM_CODEC.encode(buf4, refresh);
        assertEquals(refresh, com.dianzhong.lunyi.network.ScepterChunkRefreshPayload.STREAM_CODEC.decode(buf4));

        // 掉落物聚合与绑定容器/AE 无线节点防破坏保护
        var agg = new DestructionExcavator.DropAggregator();
        agg.add(new ItemStack(net.minecraft.world.item.Items.DIAMOND, 64));
        agg.add(new ItemStack(net.minecraft.world.item.Items.DIAMOND, 1), 100_000L);
        agg.add(new ItemStack(net.minecraft.world.item.Items.STONE, 32));
        assertEquals(2, agg.map().size());
        assertEquals(100_096L, agg.totalItems());

        var bc = net.minecraft.core.GlobalPos.of(
                net.minecraft.world.level.Level.OVERWORLD, new net.minecraft.core.BlockPos(5, 64, 5));
        var ae = net.minecraft.core.GlobalPos.of(
                net.minecraft.world.level.Level.OVERWORLD, new net.minecraft.core.BlockPos(8, 64, 8));
        assertTrue(DestructionExcavator.isProtectedPos(
                net.minecraft.world.level.Level.OVERWORLD, new net.minecraft.core.BlockPos(5, 64, 5), bc, ae));
        assertTrue(DestructionExcavator.isProtectedPos(
                net.minecraft.world.level.Level.OVERWORLD, new net.minecraft.core.BlockPos(8, 64, 8), bc, ae));
        assertFalse(DestructionExcavator.isProtectedPos(
                net.minecraft.world.level.Level.OVERWORLD, new net.minecraft.core.BlockPos(6, 64, 5), bc, ae));
    }

    @Test
    void timeAndSpaceSettingsLimitsPersistenceAndPayloadsWorkCleanly() {
        GoldenScepterItem item = com.dianzhong.lunyi.registry.ModItems.GOLDEN_SCEPTER.get();
        ItemStack stack = item.getDefaultInstance();

        // 时间权能：16×5×16 上限 + 2~2048 倍率 + 持久化
        assertTrue(GoldenScepterItem.TimeSettings.isSpanWithinLimit(
                new net.minecraft.core.BlockPos(0, 60, 0), new net.minecraft.core.BlockPos(15, 64, 15)));
        assertFalse(GoldenScepterItem.TimeSettings.isSpanWithinLimit(
                new net.minecraft.core.BlockPos(0, 60, 0), new net.minecraft.core.BlockPos(16, 64, 15)));
        assertFalse(GoldenScepterItem.TimeSettings.isSpanWithinLimit(
                new net.minecraft.core.BlockPos(0, 60, 0), new net.minecraft.core.BlockPos(15, 65, 15)));

        var t1 = net.minecraft.core.GlobalPos.of(
                net.minecraft.world.level.Level.OVERWORLD, new net.minecraft.core.BlockPos(0, 64, 0));
        var t2 = net.minecraft.core.GlobalPos.of(
                net.minecraft.world.level.Level.OVERWORLD, new net.minecraft.core.BlockPos(3, 65, 3));
        var ts = GoldenScepterItem.TimeSettings.DEFAULT
                .withConfig(9999, GoldenScepterItem.INFINITE_EFFECT_DURATION_SEC)
                .withSelection(t1, t2);
        assertEquals(2048, ts.accelRate());
        assertEquals(GoldenScepterItem.INFINITE_EFFECT_DURATION_SEC, ts.durationSeconds());
        GoldenScepterItem.writeTimeSettings(stack, ts);
        assertEquals(ts, GoldenScepterItem.readTimeSettings(stack));

        var tsExpanded = ts.expandSelection(net.minecraft.core.Direction.UP, 50, -64, 319);
        assertNotNull(tsExpanded);
        assertEquals(5, tsExpanded.selectionSpanY());
        var tsExpandedEast = tsExpanded.expandSelection(net.minecraft.core.Direction.EAST, 50, -64, 319);
        assertNotNull(tsExpandedEast);
        assertEquals(16, tsExpandedEast.selectionSpanX());

        // 空间权能：64×256×64 上限 + 持久化
        assertTrue(GoldenScepterItem.SpaceSettings.isSpanWithinLimit(
                new net.minecraft.core.BlockPos(0, 0, 0), new net.minecraft.core.BlockPos(63, 255, 63)));
        assertFalse(GoldenScepterItem.SpaceSettings.isSpanWithinLimit(
                new net.minecraft.core.BlockPos(0, 0, 0), new net.minecraft.core.BlockPos(64, 255, 63)));
        assertFalse(GoldenScepterItem.SpaceSettings.isSpanWithinLimit(
                new net.minecraft.core.BlockPos(0, 0, 0), new net.minecraft.core.BlockPos(63, 256, 63)));

        var ss = GoldenScepterItem.SpaceSettings.DEFAULT
                .withSelection(t1, t2)
                .withSelectedSnapshot("snap-uuid-001");
        GoldenScepterItem.writeSpaceSettings(stack, ss);
        assertEquals(ss, GoldenScepterItem.readSpaceSettings(stack));

        var ssExpanded = ss.expandSelection(net.minecraft.core.Direction.SOUTH, 500, -64, 319);
        assertNotNull(ssExpanded);
        assertEquals(64, ssExpanded.selectionSpanZ());

        // 时间 & 空间网络包编解码校验
        var tc = new com.dianzhong.lunyi.network.ScepterTimeConfigPayload(false, 1024, 300, true, false);
        var b1 = Unpooled.buffer();
        com.dianzhong.lunyi.network.ScepterTimeConfigPayload.STREAM_CODEC.encode(b1, tc);
        assertEquals(tc, com.dianzhong.lunyi.network.ScepterTimeConfigPayload.STREAM_CODEC.decode(b1));

        var ta = com.dianzhong.lunyi.network.ScepterTimeActionPayload.shiftRightClick(
                false, java.util.UUID.randomUUID(), new net.minecraft.core.BlockPos(5, 70, -3));
        var b2 = Unpooled.buffer();
        com.dianzhong.lunyi.network.ScepterTimeActionPayload.STREAM_CODEC.encode(b2, ta);
        assertEquals(ta, com.dianzhong.lunyi.network.ScepterTimeActionPayload.STREAM_CODEC.decode(b2));

        var sa = com.dianzhong.lunyi.network.ScepterSpaceActionPayload.releaseAt(
                true, new net.minecraft.core.BlockPos(10, 64, 10), net.minecraft.core.Direction.UP);
        var b3 = Unpooled.buffer();
        com.dianzhong.lunyi.network.ScepterSpaceActionPayload.STREAM_CODEC.encode(b3, sa);
        assertEquals(sa, com.dianzhong.lunyi.network.ScepterSpaceActionPayload.STREAM_CODEC.decode(b3));

        var meta = new SpacePocketStorage.SpaceSnapshotMeta(
                "id-1", "#1 · overworld (16×16×16)", 16, 16, 16, 1200, 4, "overworld", 1796819999000L);
        var sl = new com.dianzhong.lunyi.network.ScepterSpaceListPayload(java.util.List.of(meta));
        var b4 = Unpooled.buffer();
        com.dianzhong.lunyi.network.ScepterSpaceListPayload.STREAM_CODEC.encode(b4, sl);
        assertEquals(sl, com.dianzhong.lunyi.network.ScepterSpaceListPayload.STREAM_CODEC.decode(b4));

        // 自动夹紧与时间加速实时状态包校验
        var clamped = GoldenScepterItem.clampTargetWithinSpan(
                new net.minecraft.core.BlockPos(0, 64, 0),
                new net.minecraft.core.BlockPos(40, 80, -30), 16, 5, 16);
        assertEquals(new net.minecraft.core.BlockPos(15, 68, -15), clamped);

        var status = new com.dianzhong.lunyi.network.ScepterTimeStatusPayload(
                java.util.List.of(new com.dianzhong.lunyi.network.ScepterTimeStatusPayload.RegionInfo(
                        new net.minecraft.core.BlockPos(0, 64, 0), new net.minecraft.core.BlockPos(15, 68, 15), 2048, 1200)),
                java.util.List.of(new com.dianzhong.lunyi.network.ScepterTimeStatusPayload.BlockInfo(
                        new net.minecraft.core.BlockPos(5, 65, 5), "Furnace", 512, -1)),
                java.util.List.of(new com.dianzhong.lunyi.network.ScepterTimeStatusPayload.EntityInfo(42, "Villager", 256, 600)),
                2048, 400);
        var b5 = Unpooled.buffer();
        com.dianzhong.lunyi.network.ScepterTimeStatusPayload.STREAM_CODEC.encode(b5, status);
        assertEquals(status, com.dianzhong.lunyi.network.ScepterTimeStatusPayload.STREAM_CODEC.decode(b5));
    }

    @Test
    void summonEntryCountClampsPersistsAndRoundTripsThroughPayload() {
        GoldenScepterItem item = com.dianzhong.lunyi.registry.ModItems.GOLDEN_SCEPTER.get();
        ItemStack stack = item.getDefaultInstance();

        var e1 = new GoldenScepterItem.SummonEntry("minecraft:zombie", "{NoAI:1b}", 16);
        var e2 = new GoldenScepterItem.SummonEntry("minecraft:boat", "", 999);
        var e3 = new GoldenScepterItem.SummonEntry("minecraft:cow", "", 0);
        assertEquals(16, e1.count());
        assertEquals(GoldenScepterItem.MAX_SUMMON_COUNT, e2.count());
        assertEquals(GoldenScepterItem.MIN_SUMMON_COUNT, e3.count());
        assertEquals(32, e1.withCount(32).count());
        assertEquals("{NoAI:1b}", e1.withCount(32).nbtSnbt());

        var cs = GoldenScepterItem.CreationSettings.DEFAULT.withSummonEntries(java.util.List.of(e1, e2, e3));
        GoldenScepterItem.writeCreationSettings(stack, cs);
        var loaded = GoldenScepterItem.readCreationSettings(stack);
        assertEquals(cs, loaded);
        assertEquals(16, loaded.summonEntries().get(0).count());
        assertEquals(GoldenScepterItem.MAX_SUMMON_COUNT, loaded.summonEntries().get(1).count());
        assertEquals(1, loaded.summonEntries().get(2).count());

        var buf = Unpooled.buffer();
        com.dianzhong.lunyi.network.ScepterCreationConfigPayload.STREAM_CODEC.encode(
                buf, com.dianzhong.lunyi.network.ScepterCreationConfigPayload.of(false, cs));
        var decoded = com.dianzhong.lunyi.network.ScepterCreationConfigPayload.STREAM_CODEC.decode(buf);
        assertEquals(cs, decoded.toSettings());
    }
}
