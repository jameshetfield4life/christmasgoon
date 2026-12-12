package dev.christmasparty.minigame;

import dev.christmasparty.game.Round;
import net.minecraft.entity.projectile.thrown.SnowballEntity;
import net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Sunucu tarafli kartopu vurus tespiti ve itme (knockback).
 *
 * Neden ozel: vanilla'da kartopu oyuncuya 0 hasar verir ve PlayerEntity#damage sifir hasarda erken cikar; yani
 * ne hasar kancasi ne itme calisir. Bu yuzden her tick'in BASINDA (varliklar hareket etmeden once) kartopunun bu
 * tick'te gidecegi dogru parcasi oyuncu hitbox'lariyla kesistirilir; vurus varsa itme elle uygulanir ve kartopu silinir.
 */
public final class SnowballHits {
    /** Vurus oldu: (atan, vurulan). */
    public interface HitCallback {
        void onHit(UUID attacker, UUID victim);
    }

    private SnowballHits() {
    }

    public static void process(Round round, Box region, Predicate<UUID> isAlive, double base, double perHit,
                               int maxHits, Map<UUID, Integer> hitsTaken, HitCallback callback) {
        ServerWorld w = round.world;
        List<SnowballEntity> balls = w.getEntitiesByClass(SnowballEntity.class, region, e -> true);
        if (balls.isEmpty()) {
            return;
        }
        List<ServerPlayerEntity> targets = new ArrayList<>();
        for (ServerPlayerEntity p : round.onlinePlayers()) {
            if (isAlive.test(p.getUuid())) {
                targets.add(p);
            }
        }

        for (SnowballEntity ball : balls) {
            if (!(ball.getOwner() instanceof ServerPlayerEntity owner) || !isAlive.test(owner.getUuid())) {
                continue;
            }
            Vec3d start = ball.getPos();
            Vec3d vel = ball.getVelocity();
            Vec3d end = start.add(vel);

            ServerPlayerEntity best = null;
            double bestDist = Double.MAX_VALUE;
            for (ServerPlayerEntity t : targets) {
                if (t.getUuid().equals(owner.getUuid())) continue;
                Box box = t.getBoundingBox().expand(0.3);
                double d;
                if (box.contains(start)) {
                    d = 0;
                } else {
                    Optional<Vec3d> hit = box.raycast(start, end);
                    if (hit.isEmpty()) continue;
                    d = hit.get().squaredDistanceTo(start);
                }
                if (d < bestDist) {
                    bestDist = d;
                    best = t;
                }
            }
            if (best == null) continue;

            // Arada blok varsa kartopu once ona carpar: vanilla'ya birak.
            BlockHitResult block = w.raycast(new RaycastContext(start, end, RaycastContext.ShapeType.COLLIDER,
                    RaycastContext.FluidHandling.NONE, ball));
            if (block.getType() != HitResult.Type.MISS && block.getPos().squaredDistanceTo(start) < bestDist) {
                continue;
            }

            applyKnockback(round, owner, best, vel, base, perHit, maxHits, hitsTaken);
            callback.onHit(owner.getUuid(), best.getUuid());
            ball.discard();
        }
    }

    private static void applyKnockback(Round round, ServerPlayerEntity attacker, ServerPlayerEntity victim,
                                       Vec3d ballVel, double base, double perHit, int maxHits,
                                       Map<UUID, Integer> hitsTaken) {
        Vec3d dir = new Vec3d(ballVel.x, 0, ballVel.z);
        if (dir.lengthSquared() < 1.0E-6) {
            dir = new Vec3d(victim.getX() - attacker.getX(), 0, victim.getZ() - attacker.getZ());
        }
        dir = dir.normalize();

        int hits = hitsTaken.merge(victim.getUuid(), 1, Integer::sum);
        double kb = base + perHit * Math.min(hits, maxHits);
        victim.setVelocity(dir.x * kb, 0.30, dir.z * kb);
        victim.velocityModified = true;
        victim.networkHandler.sendPacket(new EntityVelocityUpdateS2CPacket(victim));

        round.world.spawnParticles(ParticleTypes.SNOWFLAKE, victim.getX(), victim.getY() + 1.0, victim.getZ(),
                14, 0.3, 0.4, 0.3, 0.06);
        round.world.playSound(null, victim.getX(), victim.getY(), victim.getZ(), SoundEvents.BLOCK_SNOW_BREAK,
                SoundCategory.PLAYERS, 1.2f, 1.0f);
        victim.sendMessage(Text.literal("Vuruldun! İtme gücü: x" + hits).formatted(Formatting.RED), true);
        attacker.sendMessage(Text.literal("Vurdun!").formatted(Formatting.GREEN), true);
    }
}
