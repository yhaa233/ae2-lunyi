package com.dianzhong.lunyi.item;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.dianzhong.lunyi.network.VeinMineStatePayload;
import com.dianzhong.lunyi.registry.ModItems;
import io.netty.buffer.Unpooled;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.junit.jupiter.api.Test;

class SupremeMiningAndVeinMiningTest {

    @Test
    void supremeTierDoesNotDenyNetheriteIncorrectBlocks() {
        assertEquals(SupremeMining.INCORRECT_FOR_SUPREME_TOOL, SupremeMining.SUPREME_TIER.getIncorrectBlocksForDrops());
        assertNotEquals(BlockTags.INCORRECT_FOR_NETHERITE_TOOL, SupremeMining.SUPREME_TIER.getIncorrectBlocksForDrops());
        assertTrue(SupremeMining.SUPREME_TIER.getSpeed() >= SupremeMining.SUPREME_BASE_SPEED);
    }

    @Test
    void muchuAndScepterHarvestAndScaleSpeedForExtremeHardnessBlocks() {
        Block superHardBlock = mock(Block.class);
        when(superHardBlock.defaultDestroyTime()).thenReturn(1_000_000.0F);
        BlockState superHardState = mock(BlockState.class);
        when(superHardState.isAir()).thenReturn(false);
        when(superHardState.getBlock()).thenReturn(superHardBlock);
        when(superHardState.getDestroySpeed(any(), any())).thenReturn(1_000_000.0F);

        var muchuItem = ModItems.MUCHU.get();
        ItemStack muchu = muchuItem.getDefaultInstance();
        assertTrue(muchuItem.isCorrectToolForDrops(muchu, superHardState));
        float muchuSpeed = muchuItem.getDestroySpeed(muchu, superHardState);
        // 1,000,000 hardness: progress/tick = speed / 1_000_000 / 30 >= 0.15 (breaks in <= 7 ticks even without Efficiency)
        assertTrue(muchuSpeed / 1_000_000.0F / 30.0F >= 0.15F, "Expected fast speed on 1M hardness, got " + muchuSpeed);

        var scepterItem = ModItems.GOLDEN_SCEPTER.get();
        ItemStack scepterTool = scepterItem.getDefaultInstance();
        assertTrue(scepterItem.isCorrectToolForDrops(scepterTool, superHardState));
        float scepterSpeed = scepterItem.getDestroySpeed(scepterTool, superHardState);
        assertTrue(scepterSpeed / 1_000_000.0F / 30.0F >= 0.15F);

        // 创世模式不享受工具挖掘加成
        ItemStack scepterCreation = scepterItem.getDefaultInstance();
        GoldenScepterItem.writeSettings(scepterCreation,
                GoldenScepterItem.readSettings(scepterCreation).withMode(GoldenScepterItem.Mode.CREATION));
        assertFalse(scepterItem.isCorrectToolForDrops(scepterCreation, superHardState));
        assertEquals(1.0F, scepterItem.getDestroySpeed(scepterCreation, superHardState), 1e-6F);
    }

    @Test
    void breakSpeedAndHarvestCheckEventsHandleExtremeHardnessAndEfficiencyWithoutOverflow() {
        Block superHardBlock = mock(Block.class);
        when(superHardBlock.defaultDestroyTime()).thenReturn(100_000_000.0F);
        BlockState superHardState = mock(BlockState.class);
        when(superHardState.isAir()).thenReturn(false);
        when(superHardState.getBlock()).thenReturn(superHardBlock);
        when(superHardState.getDestroySpeed(any(), any())).thenReturn(100_000_000.0F);

        Player player = mock(Player.class);
        Level level = mock(Level.class);
        when(player.level()).thenReturn(level);
        ItemStack scepter = ModItems.GOLDEN_SCEPTER.get().getDefaultInstance();
        when(player.getMainHandItem()).thenReturn(scepter);

        // HarvestCheck 强制放行
        var harvestEvent = new PlayerEvent.HarvestCheck(player, superHardState, level, BlockPos.ZERO, false);
        SupremeMining.onHarvestCheck(harvestEvent);
        assertTrue(harvestEvent.canHarvest());

        // BreakSpeed 未开效率也可在 0.3s 左右挖破 1 亿硬度方块
        var effAttr = new AttributeInstance(Attributes.MINING_EFFICIENCY, ignored -> {});
        when(player.getAttribute(Attributes.MINING_EFFICIENCY)).thenReturn(effAttr);
        when(player.getAttributeValue(Attributes.MINING_EFFICIENCY)).thenAnswer(i -> effAttr.getValue());

        var breakEventNoEff = new PlayerEvent.BreakSpeed(player, superHardState, 1.0F, BlockPos.ZERO);
        SupremeMining.onBreakSpeed(breakEventNoEff);
        assertTrue(Float.isFinite(breakEventNoEff.getNewSpeed()));
        assertTrue(breakEventNoEff.getNewSpeed() / 100_000_000.0F / 30.0F >= 0.15F);

        // 开启高效率后瞬间破除（progress >= 1.0）
        effAttr.setBaseValue(255.0D * 255.0D + 1.0D);
        var breakEventEff255 = new PlayerEvent.BreakSpeed(player, superHardState, 1.0F, BlockPos.ZERO);
        SupremeMining.onBreakSpeed(breakEventEff255);
        assertTrue(Float.isFinite(breakEventEff255.getNewSpeed()));
        assertTrue(breakEventEff255.getNewSpeed() / 100_000_000.0F / 30.0F >= 1.0F);

        // 极限 Float.MAX_VALUE 硬度不溢出为 NaN / Infinity
        float maxScaled = SupremeMining.scaleSpeedForHardness(SupremeMining.SUPREME_BASE_SPEED, Float.MAX_VALUE);
        assertTrue(Float.isFinite(maxScaled) && maxScaled > 0.0F);

        // 普通工具不受影响
        when(player.getMainHandItem()).thenReturn(new ItemStack(Items.IRON_PICKAXE));
        var normalHarvest = new PlayerEvent.HarvestCheck(player, superHardState, level, BlockPos.ZERO, false);
        SupremeMining.onHarvestCheck(normalHarvest);
        assertFalse(normalHarvest.canHarvest());
    }

    @Test
    void veinMiningCollects26ConnectedBlocksUpToLimitAndRespectsDefault64() {
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        BlockState ore = Blocks.DIAMOND_ORE.defaultBlockState();
        BlockState stone = Blocks.STONE.defaultBlockState();

        // 构造一个 5×5×4 = 100 格的连续矿脉，加上对角线相连块与孤立块
        for (int x = 0; x < 5; x++) {
            for (int y = 0; y < 4; y++) {
                for (int z = 0; z < 5; z++) {
                    blocks.put(new BlockPos(x, y, z), ore);
                }
            }
        }
        // 对角相连块（距离 (4,3,4) 为 (+1,+1,+1)）
        BlockPos diagonal = new BlockPos(5, 4, 5);
        blocks.put(diagonal, ore);
        // 隔开 1 格石头的孤立矿石不应被连到
        blocks.put(new BlockPos(7, 0, 0), stone);
        BlockPos isolated = new BlockPos(8, 0, 0);
        blocks.put(isolated, ore);

        Level level = mock(Level.class);
        when(level.isLoaded(any())).thenReturn(true);
        when(level.getBlockState(any())).thenAnswer(inv -> blocks.getOrDefault(inv.getArgument(0), Blocks.AIR.defaultBlockState()));

        // 默认上限 64：返回 63 个额外块（加起点共 64）
        List<BlockPos> connected64 = VeinMining.collectConnected(level, BlockPos.ZERO, ore, VeinMining.DEFAULT_MAX_BLOCKS, null);
        assertEquals(63, connected64.size());
        assertFalse(connected64.contains(BlockPos.ZERO));
        assertFalse(connected64.contains(isolated));

        // 预览包含起点共 64 个
        List<BlockPos> preview64 = VeinMining.collectPreview(level, BlockPos.ZERO, ore, VeinMining.DEFAULT_MAX_BLOCKS, null);
        assertEquals(64, preview64.size());
        assertEquals(BlockPos.ZERO, preview64.getFirst());

        // 提高上限至 200：包含所有 100 块 + 对角相连块（共 101 块，额外 100 块），仍不包含孤立块
        List<BlockPos> connectedAll = VeinMining.collectConnected(level, BlockPos.ZERO, ore, 200, null);
        assertEquals(100, connectedAll.size());
        assertTrue(connectedAll.contains(diagonal));
        assertFalse(connectedAll.contains(isolated));

        // 上限为 1 时不连锁额外方块
        assertTrue(VeinMining.collectConnected(level, BlockPos.ZERO, ore, 1, null).isEmpty());
    }

    @Test
    void veinMineStatePayloadAndPlayerStateRoundTripCleanly() {
        var payload = new VeinMineStatePayload(true, 128);
        var buf = Unpooled.buffer();
        try {
            VeinMineStatePayload.STREAM_CODEC.encode(buf, payload);
            var decoded = VeinMineStatePayload.STREAM_CODEC.decode(buf);
            assertEquals(payload, decoded);
            assertTrue(decoded.active());
            assertEquals(128, decoded.maxBlocks());
        } finally {
            buf.release();
        }

        // 越界值自动钳制
        assertEquals(VeinMining.MIN_MAX_BLOCKS, new VeinMineStatePayload(true, 0).maxBlocks());
        assertEquals(VeinMining.MAX_MAX_BLOCKS, new VeinMineStatePayload(true, 999_999).maxBlocks());

        UUID playerId = UUID.randomUUID();
        assertFalse(VeinMining.isActive(playerId));
        assertEquals(VeinMining.DEFAULT_MAX_BLOCKS, VeinMining.getMaxBlocks(playerId));

        VeinMining.setPlayerState(playerId, true, 96);
        assertTrue(VeinMining.isActive(playerId));
        assertEquals(96, VeinMining.getMaxBlocks(playerId));

        VeinMining.clearPlayerState(playerId);
        assertFalse(VeinMining.isActive(playerId));
    }
}
