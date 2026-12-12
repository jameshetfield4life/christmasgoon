package dev.christmasparty.minigame;

import dev.christmasparty.game.Minigame;
import dev.christmasparty.game.Round;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.projectile.thrown.SnowballEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Snowball Fight (FFA): kartopuyla rakiplerini arenadan ucuruma it. Her vurus, vurulan oyuncunun bir sonraki
 * itme gucunu artirir. Dusen/arena disina cikan elenir ve izleyici olur. Arena zamanla daralir. Son kalan kazanir.
 *
 * Vurus tespiti sunucudadir: kartopu hasari (0) ALLOW_DAMAGE kancasinda yakalanir, vanilla hasar iptal edilir ve
 * kendi itme hesabimiz uygulanir. Ileride takim modu icin {@code alive}/skor yapisi takim anahtarina genisletilebilir.
 */
public final class SnowballFight implements Minigame {
    private static final int DURATION_TICKS = 150 * 20;
    private static final int MAX_SNOWBALLS = 16;
    private static final int SHRINK_START = 35 * 20;
    private static final int SHRINK_STEP = 7 * 20;
    private static final int KILL_CREDIT_TICKS = 5 * 20;

    private final SnowballArena arena = new SnowballArena();
    private final Set<UUID> alive = new LinkedHashSet<>();
    private final List<UUID> eliminated = new ArrayList<>();
    private final Map<UUID, Integer> kills = new HashMap<>();
    private final Map<UUID, Integer> hitsTaken = new HashMap<>();
    private final Map<UUID, UUID> lastAttacker = new HashMap<>();
    private final Map<UUID, Integer> lastAttackTick = new HashMap<>();
    private int nextShrinkTick;

    @Override
    public String id() {
        return "snowball_fight";
    }

    @Override
    public String displayName() {
        return "Snowball Fight";
    }

    @Override
    public String description() {
        return "Kartopuyla rakiplerini arenadan uçuruma it! Her vuruş seni daha kolay uçurur. Son kalan kazanır.";
    }

    @Override
    public int minPlayers() {
        return 2;
    }

    @Override
    public int maxPlayers() {
        return 8;
    }

    @Override
    public int durationTicks() {
        return DURATION_TICKS;
    }

    @Override
    public void prepare(ServerWorld world) {
        arena.ensureBuilt(world);
    }

    @Override
    public void start(Round round) {
        ServerWorld w = round.world;
        arena.restore(w);
        arena.markDirty(w);
        alive.clear();
        eliminated.clear();
        kills.clear();
        hitsTaken.clear();
        lastAttacker.clear();
        lastAttackTick.clear();
        nextShrinkTick = SHRINK_START;

        int i = 0;
        for (ServerPlayerEntity p : round.onlinePlayers()) {
            UUID id = p.getUuid();
            alive.add(id);
            kills.put(id, 0);
            Vec3d s = SnowballArena.spawn(i);
            float yaw = SnowballArena.yaw(i);
            i++;
            p.changeGameMode(GameMode.ADVENTURE);
            p.getInventory().clear();
            p.clearStatusEffects();
            p.setHealth(p.getMaxHealth());
            p.getHungerManager().setFoodLevel(20);
            p.fallDistance = 0;
            p.setVelocity(Vec3d.ZERO);
            p.teleport(w, s.x, s.y, s.z, yaw, 0f);
            p.getInventory().setStack(0, new ItemStack(Items.SNOWBALL, MAX_SNOWBALLS));
            p.getInventory().selectedSlot = 0;
            p.addStatusEffect(new StatusEffectInstance(StatusEffects.NIGHT_VISION, 20 * 200, 0, false, false, false));
        }
        round.broadcast(Text.literal("Kartopu sağ tık ile atılır. Arena " + (SHRINK_START / 20)
                + ". saniyeden sonra daralır!").formatted(Formatting.AQUA));
    }

    @Override
    public void tick(Round round) {
        int t = round.ticks;

        for (UUID id : new ArrayList<>(alive)) {
            ServerPlayerEntity p = round.player(id);
            if (p == null) {
                eliminate(round, id);
                continue;
            }
            if (!SnowballArena.contains(p)) {
                eliminate(round, id);
                continue;
            }
            if (t % 25 == 0 && p.getInventory().count(Items.SNOWBALL) < MAX_SNOWBALLS) {
                p.getInventory().insertStack(new ItemStack(Items.SNOWBALL, 1));
            }
        }

        // Elenenler arenanin disina cikarsa geri getir
        for (UUID id : eliminated) {
            ServerPlayerEntity p = round.player(id);
            if (p != null && !SnowballArena.contains(p)) {
                Vec3d s = SnowballArena.spectatePos();
                p.teleport(round.world, s.x, s.y, s.z, 0f, 0f);
            }
        }

        // Daralan arena
        if (t == nextShrinkTick - 60 && arena.radius() > SnowballArena.MIN_R) {
            for (ServerPlayerEntity p : round.onlinePlayers()) {
                p.sendMessage(Text.literal("Arena daralıyor!").formatted(Formatting.RED, Formatting.BOLD), true);
            }
        }
        if (t >= nextShrinkTick) {
            if (arena.shrink(round.world)) {
                Vec3d c = SnowballArena.spectatePos();
                round.world.playSound(null, c.x, c.y - 8, c.z, SoundEvents.BLOCK_GLASS_BREAK, SoundCategory.MASTER,
                        4.0f, 0.7f);
                round.requestSync();
            }
            nextShrinkTick += SHRINK_STEP;
        }

        // Bitis kosulu: coklu oyuncuda <=1 kalan, tek oyuncu testinde 0 kalan
        int n = round.participants().size();
        if (alive.isEmpty()) {
            round.requestFinish("Herkes elendi");
        } else if (n > 1 && alive.size() == 1) {
            round.requestFinish("Son kalan oyuncu");
        }
    }

    @Override
    public boolean allowDamage(Round round, ServerPlayerEntity victim, DamageSource source, float amount) {
        if (!(source.getSource() instanceof SnowballEntity ball)
                || !(source.getAttacker() instanceof ServerPlayerEntity attacker)) {
            return false;
        }
        UUID v = victim.getUuid();
        UUID a = attacker.getUuid();
        if (v.equals(a) || !alive.contains(v) || !alive.contains(a)) {
            return false;
        }

        // Yatay itme yonu = kartopunun gidis yonu
        Vec3d vel = ball.getVelocity();
        double hx = vel.x;
        double hz = vel.z;
        double len = Math.sqrt(hx * hx + hz * hz);
        if (len < 1.0E-4) {
            hx = victim.getX() - attacker.getX();
            hz = victim.getZ() - attacker.getZ();
            len = Math.max(1.0E-4, Math.sqrt(hx * hx + hz * hz));
        }
        hx /= len;
        hz /= len;

        int hits = hitsTaken.merge(v, 1, Integer::sum);
        double kb = 0.55 + 0.10 * Math.min(hits, 10);
        victim.setVelocity(new Vec3d(hx * kb, 0.32, hz * kb));
        victim.velocityModified = true;
        victim.networkHandler.sendPacket(new EntityVelocityUpdateS2CPacket(victim));

        lastAttacker.put(v, a);
        lastAttackTick.put(v, round.ticks);

        round.world.spawnParticles(ParticleTypes.SNOWFLAKE, victim.getX(), victim.getY() + 1.0, victim.getZ(),
                14, 0.3, 0.4, 0.3, 0.06);
        round.world.playSound(null, victim.getX(), victim.getY(), victim.getZ(), SoundEvents.BLOCK_SNOW_BREAK,
                SoundCategory.PLAYERS, 1.2f, 1.0f);
        victim.sendMessage(Text.literal("Vuruldun! İtme gücü: x" + hits).formatted(Formatting.RED), true);
        attacker.sendMessage(Text.literal("Vurdun!").formatted(Formatting.GREEN), true);
        return false;
    }

    @Override
    public void onPlayerLeave(Round round, UUID player) {
        eliminate(round, player);
    }

    private void eliminate(Round round, UUID id) {
        if (!alive.remove(id)) {
            return;
        }
        eliminated.add(id);

        UUID killer = lastAttacker.get(id);
        Integer at = lastAttackTick.get(id);
        boolean credited = killer != null && at != null && round.ticks - at <= KILL_CREDIT_TICKS;
        if (credited) {
            kills.merge(killer, 1, Integer::sum);
            round.broadcast(Text.literal(round.name(id)).formatted(Formatting.YELLOW)
                    .append(Text.literal(", ").formatted(Formatting.GRAY))
                    .append(Text.literal(round.name(killer)).formatted(Formatting.RED))
                    .append(Text.literal(" tarafından uçuruldu!").formatted(Formatting.GRAY)));
        } else {
            round.broadcast(Text.literal(round.name(id)).formatted(Formatting.YELLOW)
                    .append(Text.literal(" düştü!").formatted(Formatting.GRAY)));
        }

        ServerPlayerEntity p = round.player(id);
        if (p != null) {
            Vec3d s = SnowballArena.spectatePos();
            p.getInventory().clear();
            p.changeGameMode(GameMode.SPECTATOR);
            p.setVelocity(Vec3d.ZERO);
            p.fallDistance = 0;
            p.teleport(round.world, s.x, s.y, s.z, 0f, 30f);
            round.sendTitle(p, Text.literal("Elendin").formatted(Formatting.RED, Formatting.BOLD),
                    Text.literal("Kalan oyuncuları izliyorsun").formatted(Formatting.GRAY));
        }
        round.requestSync();
    }

    @Override
    public List<UUID> placements(Round round) {
        List<UUID> result = new ArrayList<>(alive);
        result.sort(Comparator.comparingInt((UUID u) -> kills.getOrDefault(u, 0)).reversed());
        for (int i = eliminated.size() - 1; i >= 0; i--) {
            result.add(eliminated.get(i));
        }
        for (UUID u : round.participants()) {
            if (!result.contains(u)) {
                result.add(u);
            }
        }
        return result;
    }

    @Override
    public List<Text> scoreboard(Round round) {
        List<Text> lines = new ArrayList<>();
        lines.add(Text.literal("Hayatta: " + alive.size() + "/" + round.participants().size())
                .formatted(Formatting.YELLOW));
        lines.add(Text.literal("Arena yarıçapı: " + arena.radius()).formatted(Formatting.AQUA));

        List<UUID> aliveSorted = new ArrayList<>(alive);
        aliveSorted.sort(Comparator.comparingInt((UUID u) -> kills.getOrDefault(u, 0)).reversed());
        for (UUID u : aliveSorted) {
            lines.add(Text.literal(round.name(u)).formatted(Formatting.GREEN)
                    .append(Text.literal("  " + kills.getOrDefault(u, 0)).formatted(Formatting.GRAY)));
        }
        for (UUID u : eliminated) {
            lines.add(Text.literal(round.name(u)).formatted(Formatting.DARK_GRAY, Formatting.STRIKETHROUGH));
        }
        return lines;
    }

    @Override
    public boolean contains(ServerPlayerEntity player) {
        return SnowballArena.contains(player);
    }

    @Override
    public void end(Round round) {
        arena.restore(round.world);
        alive.clear();
        eliminated.clear();
        kills.clear();
        hitsTaken.clear();
        lastAttacker.clear();
        lastAttackTick.clear();
    }
}
