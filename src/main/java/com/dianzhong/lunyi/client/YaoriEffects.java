package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.ae2lunyi;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.joml.Vector3f;

@EventBusSubscriber(modid = ae2lunyi.MODID, value = Dist.CLIENT)
public final class YaoriEffects {
    private static final DustParticleOptions GOLD = dust(1, .61F, .09F, 1.35F);
    private static final DustParticleOptions RED = dust(.92F, .09F, .055F, 1.7F);
    private static final DustParticleOptions UMBRA = dust(.074F, .018F, .055F, 2);
    private record Slash(ClientLevel level, Vec3 center, Vec3 right, Vec3 up, long start) {}
    private static final List<Slash> SLASHES = new ArrayList<>();

    private static DustParticleOptions dust(float r, float g, float b, float size) {
        return new DustParticleOptions(new Vector3f(r, g, b), size);
    }

    public static void start(int casterId) {
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        var caster = level.getEntity(casterId);
        if (caster == null) return;
        Vec3 forward = caster.getLookAngle();
        Vec3 right = Vec3.directionFromRotation(0, caster.getYRot() + 90);
        SLASHES.add(new Slash(level, caster.getEyePosition().add(forward.scale(4.5)), right,
                right.cross(forward).normalize(), level.getGameTime()));
    }

    @SubscribeEvent
    static void tick(ClientTickEvent.Post event) {
        var level = Minecraft.getInstance().level;
        if (Minecraft.getInstance().isPaused()) return;
        SLASHES.removeIf(slash -> {
            if (level != slash.level()) return true;
            int frame = (int) (level.getGameTime() - slash.start());
            if (frame < 0 || frame >= 8) return true;
            if (frame == 0) {
                for (int i = 0; i < 40; i++) {
                    double a = 2 * Math.PI * i / 40;
                    dot(slash, GOLD, .52 * Math.cos(a), .52 * Math.sin(a));
                    double radius = .46 * Math.sqrt((i + .5) / 40);
                    dot(slash, UMBRA, radius * Math.cos(i * 2.4), radius * Math.sin(i * 2.4));
                }
            }
            for (int i = 0; i < 8; i++) {
                double a = (frame + i / 8.0) * .59 - 2.3;
                for (int side = -1; side <= 1; side += 2) {
                    double x = side * 2.9 * Math.cos(a);
                    double y = side * 1.65 * Math.sin(a) + .38 * x;
                    dot(slash, RED, x, y);
                    dot(slash, GOLD, x * .93, y * .93);
                    if (i == 0) {
                        Vec3 p = slash.center().add(slash.right().scale(x)).add(slash.up().scale(y));
                        level.addParticle(ParticleTypes.END_ROD, p.x, p.y, p.z, 0, .035, 0);
                    }
                }
            }
            return false;
        });
    }

    private static void dot(Slash slash, DustParticleOptions particle, double x, double y) {
        Vec3 p = slash.center().add(slash.right().scale(x)).add(slash.up().scale(y));
        slash.level().addParticle(particle, p.x, p.y, p.z, 0, 0, 0);
    }
    private YaoriEffects() {}
}
