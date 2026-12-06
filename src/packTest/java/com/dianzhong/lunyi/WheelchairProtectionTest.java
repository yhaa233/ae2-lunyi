package com.dianzhong.lunyi;

import com.brandon3055.draconicevolution.entity.guardian.DraconicGuardianEntity;
import com.brandon3055.draconicevolution.entity.guardian.control.LaserBeamPhase;
import com.brandon3055.draconicevolution.entity.guardian.control.PhaseManager;
import com.brandon3055.draconicevolution.init.DEDamage;
import com.buuz135.industrial.block.agriculturehusbandry.tile.SlaughterFactoryTile;
import com.dianzhong.lunyi.entity.WheelchairEntity;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WheelchairProtectionTest {
    @Test void slaughterFactoryExcludesWheelchairsFromItsVictims() throws Exception {
        var filter = SlaughterFactoryTile.class.getDeclaredMethod("lambda$work$2", Mob.class);
        filter.setAccessible(true);
        var chair = mock(WheelchairEntity.class, CALLS_REAL_METHODS);
        assertEquals(false, filter.invoke(null, chair));
        assertEquals(true, filter.invoke(null, mock(Mob.class)));
    }

    @Test void laserReleasesAndReacquiresTargetsWhenTheyMountAndDismount() throws Exception {
        var level = mock(Level.class);
        var guardian = mock(DraconicGuardianEntity.class);
        when(guardian.level()).thenReturn(level);
        when(guardian.getArenaOrigin()).thenReturn(BlockPos.ZERO);
        when(guardian.getPhaseManager()).thenReturn(mock(PhaseManager.class));
        when(guardian.canAttack(any(LivingEntity.class))).thenReturn(true);
        when(guardian.canAttackType(any())).thenReturn(true);
        var first = mock(Player.class);
        var second = mock(Player.class);
        for (Player player : List.of(first, second)) {
            when(player.canBeSeenByAnyone()).thenReturn(true);
            when(player.isAlive()).thenReturn(true);
            when(player.level()).thenReturn(level);
            when(player.position()).thenReturn(Vec3.ZERO);
        }
        var chair = mock(WheelchairEntity.class);
        when(second.getVehicle()).thenReturn(chair);
        doReturn(List.of(first, second)).when(level).players();
        try (var damage = mockStatic(DEDamage.class)) {
            var phase = new LaserBeamPhase(guardian);
            var select = LaserBeamPhase.class.getDeclaredMethod("selectTarget");
            select.setAccessible(true);
            var target = LaserBeamPhase.class.getDeclaredField("attackTarget");
            target.setAccessible(true);
            assertEquals(true, select.invoke(phase));
            assertSame(first, target.get(phase));
            when(first.getVehicle()).thenReturn(chair);
            assertEquals(false, select.invoke(phase));
            assertNull(target.get(phase));
            when(second.getVehicle()).thenReturn(null);
            assertEquals(true, select.invoke(phase));
            assertSame(second, target.get(phase));
        }
    }
}
