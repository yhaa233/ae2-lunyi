package com.dianzhong.lunyi.item;

import com.dianzhong.lunyi.entity.WheelchairEntity;
import com.dianzhong.lunyi.mixin.FoxTrustAccess;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.TraceableEntity;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.animal.Fox;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;

final class YaoriTargets {
    // Some mod companions (including Mekanism Robits) expose ownership outside OwnableEntity.
    private record Ownership(Method ownerId, Method owner) {}
    private static final ClassValue<Ownership> MOD_OWNERS = new ClassValue<>() {
        @Override protected Ownership computeValue(Class<?> type) {
            return new Ownership(getter(type, "getOwnerUUID", UUID.class), getter(type, "getOwner", Entity.class));
        }
    };

    private static Method getter(Class<?> type, String name, Class<?> result) {
        try {
            Method method = type.getMethod(name);
            return result.isAssignableFrom(method.getReturnType()) ? method : null;
        } catch (NoSuchMethodException ignored) {
            return null;
        }
    }

    static boolean isProtected(LivingEntity target) {
        Entity current = target;
        var seen = new HashSet<Entity>();
        while (current != null) {
            if (!seen.add(current)) return true;
            if (current instanceof Player || current instanceof WheelchairEntity || current instanceof ArmorStand) return true;
            if (current instanceof Mob mob && mob.getLeashHolder() instanceof Player) return true;
            if (current instanceof IronGolem golem && golem.isPlayerCreated()) return true;
            if (current instanceof Allay allay && allay.getBrain().getMemory(MemoryModuleType.LIKED_PLAYER).isPresent()) return true;
            if (current instanceof Fox fox && ((FoxTrustAccess) fox).ae2lunyi$trustedPlayers().stream().anyMatch(Objects::nonNull)) return true;
            if (current instanceof OwnableEntity owned) {
                if (owned.getOwnerUUID() != null) return true; // Includes an offline owner.
                current = owned.getOwner();
            } else if (current instanceof TraceableEntity traced) {
                current = traced.getOwner();
            } else {
                Ownership access = MOD_OWNERS.get(current.getClass());
                try {
                    if (access.ownerId != null && access.ownerId.invoke(current) != null) return true;
                    current = access.owner == null ? null : (Entity) access.owner.invoke(current);
                } catch (ReflectiveOperationException ignored) {
                    return true;
                }
            }
        }
        return false;
    }

    private YaoriTargets() {}
}
