package com.dianzhong.lunyi.item;

import java.util.UUID;
import mekanism.common.entity.EntityRobit;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

class YaoriRobitTest {
    @Test void offlineOwnersRobitIsProtected() {
        var robit = mock(EntityRobit.class);
        when(robit.getOwnerUUID()).thenReturn(UUID.randomUUID());
        assertTrue(YaoriTargets.isProtected(robit));
    }
}
