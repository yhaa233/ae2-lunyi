package com.dianzhong.lunyi.block;

import com.dianzhong.lunyi.Config;
import com.dianzhong.lunyi.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PrismJumpTest {
    @Test void wirelessFeIsExclusiveAndLostSignalPausesCharging() {
        var power = mock(PrismCharge.Network.class);
        var target = GlobalPos.of(Level.NETHER,new BlockPos(13,34,27));
        var charge = new PrismCharge(() -> {});
        when(power.online(target)).thenReturn(true,true,false,true);
        when(power.extractFe(anyLong())).thenReturn(750L,0L,0L);
        when(power.extractAeAsFe(anyDouble())).thenReturn(2.5);
        charge.tick(power,target,1);
        assertEquals(750,charge.charge());
        verify(power,never()).extractAeAsFe(anyDouble());
        charge.tick(power,target,2);
        assertEquals(752,charge.charge());
        charge.tick(power,target,3);
        assertEquals(PrismCharge.OFFLINE,charge.status());
        assertEquals(0,charge.receiveEnergy(500,false));
        charge.tick(power,target,4);
        charge.tick(power,target,5);
        assertEquals(755,charge.charge());
        assertFalse(charge.ignite(4));
    }

    @Test void externalPowerSimulationAndSaveReloadDoNotDoubleSpend() {
        var power = mock(PrismCharge.Network.class);
        when(power.online(null)).thenReturn(true);
        var charge = new PrismCharge(() -> {});
        assertEquals(1_000_000_000L,Config.prismJumpCost());
        assertEquals(0,charge.receiveEnergy(1,false));
        charge.tick(power,null,1);
        assertEquals(150,charge.receiveEnergy(150,true));
        assertEquals(0,charge.charge());
        assertEquals(150,charge.receiveEnergy(150,false));
        when(power.extractAeAsFe(anyDouble())).thenAnswer(args -> args.getArgument(0));
        charge.tick(power,null,2);
        assertEquals(150,charge.charge());
        for (int i=3;i<103;i++) charge.tick(power,null,i);
        assertEquals(Config.prismJumpCost(),charge.charge());
        verify(power).extractAeAsFe(PrismCharge.RATE-150.);
        assertEquals(0,charge.receiveEnergy(Integer.MAX_VALUE,false));
        assertTrue(charge.ignite(103));
        assertFalse(charge.ignite(103));
        CompoundTag tag = new CompoundTag();
        charge.save(tag);
        var reloaded = new PrismCharge(() -> {});
        reloaded.load(tag);
        reloaded.tick(power,null,400);
        assertEquals(297,reloaded.elapsed(400));
        assertEquals(0,reloaded.charge());
        assertFalse(reloaded.ignite(400));
        reloaded.stop();
        reloaded.tick(power,null,1600);
        reloaded.tick(power,null,1601);
        assertEquals(PrismCharge.RATE,reloaded.charge());
    }

    @Test void bindingAndPartialChargePersistButAreNotBroadcastToWatchers() {
        var item = ModBlocks.PRISM_CORE.get();
        var core = item.newBlockEntity(BlockPos.ZERO,item.defaultBlockState());
        var target = GlobalPos.of(Level.NETHER,new BlockPos(25,-9,908));
        core.bind(target);
        var power = mock(PrismCharge.Network.class);
        when(power.online(target)).thenReturn(true);
        when(power.extractFe(anyLong())).thenReturn(101L);
        core.charge().tick(power,core.wireless(),1);
        var tag = new CompoundTag();
        core.saveAdditional(tag,RegistryAccess.EMPTY);
        var restored = item.newBlockEntity(BlockPos.ZERO,item.defaultBlockState());
        restored.loadAdditional(tag,RegistryAccess.EMPTY);
        assertEquals(target,restored.wireless());
        assertEquals(101,restored.charge().charge());
        var wire = core.getUpdateTag(RegistryAccess.EMPTY);
        assertFalse(wire.contains("prismNetworkPos"));
        assertFalse(wire.contains("prismCharge"));
    }

    @Test void signedShortMenuTransportPreservesOneTrillion() {
        var data = new SimpleContainerData(6);
        for (long value : new long[]{0,32768,65535,1_000_000_000,0xffffffffL,999_999_999_999L,1_000_000_000_000L}) {
            PrismMenu.write(data,3,value);
            for (int i=3;i<6;i++) data.set(i,(short)data.get(i));
            assertEquals(value,PrismMenu.read(data,3));
        }
    }

    @Test void entryOnlyThroughTheFissureDuringTheMinuteAfterTheFlash() {
        assertFalse(PrismJump.open(PrismJump.PEAK));
        assertFalse(PrismJump.open(PrismJump.OPEN-1));
        assertTrue(PrismJump.open(PrismJump.OPEN));
        assertTrue(PrismJump.open(PrismJump.OPEN+1199));
        assertFalse(PrismJump.open(PrismJump.CLOSE));
        assertTrue(PrismJump.touches(0,101,0));
        assertFalse(PrismJump.touches(0,101,12));
        assertFalse(PrismJump.touches(0,1,0));
        assertFalse(PrismJump.touches(10,101,0));
        for (int i=1;i<PrismJump.HEIGHT;i++) {
            assertTrue(PrismJump.touches(PrismJump.center(i),PrismJump.DECK+i-.9,0));
        }
    }
}
