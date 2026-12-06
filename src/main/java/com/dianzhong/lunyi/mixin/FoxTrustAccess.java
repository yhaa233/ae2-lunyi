package com.dianzhong.lunyi.mixin;

import java.util.List;
import java.util.UUID;
import net.minecraft.world.entity.animal.Fox;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Fox.class)
public interface FoxTrustAccess {
    @Invoker("getTrustedUUIDs") List<UUID> ae2lunyi$trustedPlayers();
}
