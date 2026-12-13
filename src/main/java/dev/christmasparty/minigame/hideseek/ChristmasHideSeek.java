package dev.christmasparty.minigame.hideseek;

import dev.christmasparty.game.Minigame;
import dev.christmasparty.game.Round;
import net.minecraft.entity.Entity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.scoreboard.AbstractTeam;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.scoreboard.Team;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Christmas Hide &amp; Seek (duz saklambac).
 *
 * Arayici(lar) meydanda gozleri bagli ve hareketsiz bekler; saklananlar 30 saniye boyunca koyde saklanir.
 * Sonra arayicilar serbest kalir. Bir arayicinin vurdugu saklanan YAKALANIR ve arayici olur (enfeksiyon);
 * oyun herkes yakalaninca ya da sure dolunca biter. Takilma olmasin diye arama suresinin ilerleyen
 * kisimlarinda saklananlar kisa sureligine parlar.
 *
 * Not: "prop hunt" (blok kilidi) bu surumde YOK; kasitli olarak duz saklambac yapildi.
 */
public final class ChristmasHideSeek implements Minigame {
    private static final int HIDE_TICKS = 30 * 20;
    private static final int SEEK_TICKS = 210 * 20;
    private static final int DURATION_TICKS = HIDE_TICKS + SEEK_TICKS;
    /** Arama suresi icinde parlama darbeleri (saniye). */
    private static final int[] GLOW_PULSES_SEC = {90, 140, 175, 195};
    private static final int GLOW_TICKS = 3 * 20;
    private static final String TEAM_NAME = "xmas_hideseek";

    /** Onceki roundun baslangic arayicilari: ayni kisi hep arayici olmasin. */
    private static Set<UUID> lastSeekers = new HashSet<>();

    private final Random rng = new Random();
    private final Set<UUID> hiders = new LinkedHashSet<>();
    private final Set<UUID> seekers = new LinkedHashSet<>();
    private final Set<UUID> originalSeekers = new HashSet<>();
    private final Map<UUID, Integer> caughtTick = new HashMap<>();
    private final Map<UUID, Integer> catches = new HashMap<>();
    private final Map<UUID, Vec3d> freezePos = new HashMap<>();
    private final Set<String> teamMembers = new HashSet<>();
    private int initialHiders;
    private boolean released;
    private boolean solo;

    @Override
    public String id() {
        return "hide_seek";
    }

    @Override
    public String displayName() {
        return "Christmas Hide & Seek";
    }

    @Override
    public String description() {
        return "Noel köyünde saklambaç! Saklanan 30 sn'de kaç, arayıcı vurarak yakalar; yakalanan da arayıcı olur.";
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
        HideSeekArena.ensureBuilt(world);
    }

    @Override
    public void start(Round round) {
        resetState();
        ServerWorld w = round.world;

        List<ServerPlayerEntity> players = new ArrayList<>(round.onlinePlayers());
        int n = players.size();
        solo = n < 2;
        int seekerCount = solo ? 0 : (n >= 6 ? 2 : 1);

        List<ServerPlayerEntity> pool = new ArrayList<>();
        for (ServerPlayerEntity p : players) {
            if (!lastSeekers.contains(p.getUuid())) pool.add(p);
        }
        if (pool.size() < seekerCount) pool = new ArrayList<>(players);
        Collections.shuffle(pool, rng);
        for (int i = 0; i < seekerCount; i++) {
            originalSeekers.add(pool.get(i).getUuid());
        }

        Scoreboard sb = round.server.getScoreboard();
        Team team = sb.getTeam(TEAM_NAME);
        if (team == null) {
            team = sb.addTeam(TEAM_NAME);
        }
        team.setCollisionRule(AbstractTeam.CollisionRule.NEVER);
        // Isim etiketleri duvarlarin arkasindan gorunur; saklananlari ele verir.
        team.setNameTagVisibilityRule(AbstractTeam.VisibilityRule.NEVER);

        int seekerIdx = 0;
        int hiderIdx = 0;
        for (ServerPlayerEntity p : players) {
            UUID id = p.getUuid();
            boolean seeker = originalSeekers.contains(id);
            Vec3d s = seeker ? HideSeekArena.seekerSpawn(seekerIdx++) : HideSeekArena.hiderSpawn(hiderIdx++);
            p.changeGameMode(GameMode.ADVENTURE);
            p.getInventory().clear();
            p.clearStatusEffects();
            p.setHealth(p.getMaxHealth());
            p.getHungerManager().setFoodLevel(20);
            p.fallDistance = 0;
            p.setVelocity(Vec3d.ZERO);
            p.teleport(w, s.x, s.y, s.z, 0f, 0f);
            p.addStatusEffect(new StatusEffectInstance(StatusEffects.NIGHT_VISION, 20 * 400, 0, false, false, false));
            String name = p.getEntityName();
            sb.addPlayerToTeam(name, team);
            teamMembers.add(name);

            if (seeker) {
                seekers.add(id);
                freezePos.put(id, s);
                p.addStatusEffect(new StatusEffectInstance(StatusEffects.BLINDNESS, HIDE_TICKS + 10, 0, false, false, false));
                p.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, HIDE_TICKS + 10, 6, false, false, false));
                round.sendTitle(p, Text.literal("ARAYICISIN").formatted(Formatting.RED, Formatting.BOLD),
                        Text.literal("30 sn sonra serbest kalırsın, herkesi bul!").formatted(Formatting.GRAY));
            } else {
                hiders.add(id);
                round.sendTitle(p, Text.literal("SAKLAN!").formatted(Formatting.GREEN, Formatting.BOLD),
                        Text.literal("30 saniyen var, yakalanma!").formatted(Formatting.GRAY));
            }
        }
        initialHiders = hiders.size();
        if (solo) {
            round.broadcast(Text.literal("Tek kişisin: arayıcı yok, haritayı gezip saklanma yerlerini deneyebilirsin.")
                    .formatted(Formatting.YELLOW));
        } else {
            StringBuilder sbd = new StringBuilder();
            for (UUID id : originalSeekers) {
                if (sbd.length() > 0) sbd.append(", ");
                sbd.append(round.name(id));
            }
            round.broadcast(Text.literal("Arayıcı: " + sbd + ". Yakalanan saklanan arayıcı olur!").formatted(Formatting.YELLOW));
        }
    }

    @Override
    public void tick(Round round) {
        int t = round.ticks;
        ServerWorld w = round.world;

        // Saklanma evresi: arayicilar yerinde donuk
        if (!released) {
            if (t < HIDE_TICKS) {
                for (UUID id : seekers) {
                    ServerPlayerEntity p = round.player(id);
                    Vec3d f = freezePos.get(id);
                    if (p == null || f == null) continue;
                    double dx = p.getX() - f.x;
                    double dz = p.getZ() - f.z;
                    if (dx * dx + dz * dz > 0.5) {
                        p.teleport(w, f.x, f.y, f.z, p.getYaw(), p.getPitch());
                    }
                    if (t % 20 == 0) {
                        round.sendTitle(p, Text.empty(),
                                Text.literal("Serbest kalmana " + ((HIDE_TICKS - t) / 20) + " sn").formatted(Formatting.GRAY));
                    }
                }
            } else {
                release(round);
            }
        }

        // Parlama darbeleri (takilmayi onler)
        if (released) {
            int seekSec = (t - HIDE_TICKS) / 20;
            if ((t - HIDE_TICKS) % 20 == 0) {
                for (int pulse : GLOW_PULSES_SEC) {
                    if (seekSec == pulse) {
                        glow(round);
                    }
                }
            }
        }

        // Sinir kontrolu
        for (ServerPlayerEntity p : round.onlinePlayers()) {
            if (!HideSeekArena.contains(p) || p.getY() < HideSeekArena.HY - 4) {
                Vec3d s = HideSeekArena.plaza();
                p.fallDistance = 0;
                p.setVelocity(Vec3d.ZERO);
                p.teleport(w, s.x, s.y, s.z, p.getYaw(), 0f);
            }
        }

        if (t % 20 == 0) round.requestSync();

        if (!solo && released) {
            if (hiders.isEmpty()) {
                round.requestFinish("Herkes yakalandı!");
            } else if (seekers.isEmpty()) {
                round.requestFinish("Arayıcı kalmadı.");
            }
        }
    }

    private void release(Round round) {
        released = true;
        for (UUID id : seekers) {
            ServerPlayerEntity p = round.player(id);
            if (p == null) continue;
            p.removeStatusEffect(StatusEffects.BLINDNESS);
            p.removeStatusEffect(StatusEffects.SLOWNESS);
            round.sendTitle(p, Text.literal("ARA!").formatted(Formatting.RED, Formatting.BOLD),
                    Text.literal("Saklananlara vurarak yakala").formatted(Formatting.GRAY));
        }
        for (UUID id : hiders) {
            ServerPlayerEntity p = round.player(id);
            if (p == null) continue;
            round.sendTitle(p, Text.literal("Arayıcılar serbest!").formatted(Formatting.RED, Formatting.BOLD),
                    Text.literal("Saklan ve yakalanma").formatted(Formatting.GRAY));
        }
        round.broadcast(Text.literal("Arayıcılar serbest! Saklananlar: " + hiders.size()).formatted(Formatting.RED));
    }

    private void glow(Round round) {
        boolean any = false;
        for (UUID id : hiders) {
            ServerPlayerEntity p = round.player(id);
            if (p == null) continue;
            p.addStatusEffect(new StatusEffectInstance(StatusEffects.GLOWING, GLOW_TICKS, 0, false, false, false));
            any = true;
        }
        if (any) {
            round.broadcast(Text.literal("✦ Noel ışığı! Saklananlar kısa süre parlıyor.").formatted(Formatting.GOLD));
            for (ServerPlayerEntity p : round.onlinePlayers()) {
                round.world.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.BLOCK_BELL_USE,
                        SoundCategory.PLAYERS, 1.2f, 1.2f);
            }
        }
    }

    @Override
    public boolean allowDamage(Round round, ServerPlayerEntity victim, DamageSource source, float amount) {
        Entity att = source.getAttacker();
        if (released && att instanceof ServerPlayerEntity a
                && seekers.contains(a.getUuid()) && hiders.contains(victim.getUuid())) {
            catchHider(round, a, victim);
        }
        return false;
    }

    private void catchHider(Round round, ServerPlayerEntity seeker, ServerPlayerEntity victim) {
        UUID v = victim.getUuid();
        hiders.remove(v);
        seekers.add(v);
        caughtTick.put(v, round.ticks);
        catches.merge(seeker.getUuid(), 1, Integer::sum);
        victim.removeStatusEffect(StatusEffects.GLOWING);
        round.sendTitle(victim, Text.literal("YAKALANDIN!").formatted(Formatting.RED, Formatting.BOLD),
                Text.literal("Artık arayıcısın, diğerlerini bul").formatted(Formatting.GRAY));
        round.broadcast(Text.literal(round.name(v) + " yakalandı! (" + round.name(seeker.getUuid()) + ") Kalan saklanan: "
                + hiders.size()).formatted(Formatting.YELLOW));
        round.world.playSound(null, victim.getX(), victim.getY(), victim.getZ(), SoundEvents.ENTITY_PLAYER_LEVELUP,
                SoundCategory.PLAYERS, 1f, 0.8f);
        round.requestSync();
    }

    @Override
    public void onPlayerLeave(Round round, UUID player) {
        if (hiders.remove(player)) {
            caughtTick.put(player, round.ticks);
        }
        seekers.remove(player);
        round.requestSync();
    }

    private double score(UUID id) {
        double perHider = Math.max(1, initialHiders);
        double caught = catches.getOrDefault(id, 0) / perHider;
        if (originalSeekers.contains(id)) {
            return caught;
        }
        double surv = 1.0;
        Integer ct = caughtTick.get(id);
        if (ct != null) {
            surv = Math.max(0.0, Math.min(1.0, (ct - HIDE_TICKS) / (double) SEEK_TICKS));
        }
        return surv * 0.75 + caught * 0.25;
    }

    @Override
    public List<UUID> placements(Round round) {
        List<UUID> list = new ArrayList<>(round.participants());
        list.sort((a, b) -> {
            int c = Double.compare(score(b), score(a));
            if (c != 0) return c;
            return Integer.compare(catches.getOrDefault(b, 0), catches.getOrDefault(a, 0));
        });
        return list;
    }

    @Override
    public String resultDetail(Round round, UUID player) {
        int c = catches.getOrDefault(player, 0);
        if (originalSeekers.contains(player)) {
            return "arayıcı, " + c + " yakaladı";
        }
        Integer ct = caughtTick.get(player);
        String s = ct == null ? "yakalanmadı" : ((Math.max(0, ct - HIDE_TICKS)) / 20) + " sn saklandı";
        return s + (c > 0 ? ", " + c + " yakaladı" : "");
    }

    @Override
    public List<Text> scoreboard(Round round) {
        List<Text> lines = new ArrayList<>();
        int t = round.ticks;
        if (!released) {
            lines.add(Text.literal("Saklanma: " + Math.max(0, (HIDE_TICKS - t) / 20) + " sn").formatted(Formatting.GREEN));
        } else {
            lines.add(Text.literal("Arama: " + Math.max(0, (DURATION_TICKS - t) / 20) + " sn kaldı").formatted(Formatting.RED));
        }
        lines.add(Text.literal("Saklanan: " + hiders.size() + "  Arayıcı: " + seekers.size()).formatted(Formatting.WHITE));
        for (UUID id : seekers) {
            lines.add(Text.literal("✖ " + round.name(id) + " (" + catches.getOrDefault(id, 0) + ")").formatted(Formatting.RED));
        }
        for (UUID id : hiders) {
            if (lines.size() >= 10) break;
            lines.add(Text.literal("✔ " + round.name(id)).formatted(Formatting.GREEN));
        }
        return lines;
    }

    @Override
    public boolean contains(ServerPlayerEntity player) {
        return HideSeekArena.contains(player);
    }

    @Override
    public void end(Round round) {
        Scoreboard sb = round.server.getScoreboard();
        Team team = sb.getTeam(TEAM_NAME);
        if (team != null) {
            for (String name : teamMembers) {
                sb.removePlayerFromTeam(name, team);
            }
            sb.removeTeam(team);
        }
        teamMembers.clear();
        if (!originalSeekers.isEmpty()) {
            lastSeekers = new HashSet<>(originalSeekers);
        }
        resetState();
    }

    private void resetState() {
        hiders.clear();
        seekers.clear();
        originalSeekers.clear();
        caughtTick.clear();
        catches.clear();
        freezePos.clear();
        teamMembers.clear();
        initialHiders = 0;
        released = false;
        solo = false;
    }
}
