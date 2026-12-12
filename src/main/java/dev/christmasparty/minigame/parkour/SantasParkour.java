package dev.christmasparty.minigame.parkour;

import dev.christmasparty.game.Minigame;
import dev.christmasparty.game.Round;
import dev.christmasparty.minigame.parkour.ParkourCourse.Platform;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.scoreboard.AbstractTeam;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.scoreboard.Team;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Santa's Parkour: cok oyunculu yaris. 3 checkpoint, dusunce son checkpoint'e donus, bitis sureleri kayitli
 * (config/christmasparty/parkour_records.txt). Oyuncular birbirine carpmaz (takim collision=NEVER), yani kimse
 * kimseyi engelleyemez. Ilk bitirenden sonra digerlerine 40 saniye kalir.
 */
public final class SantasParkour implements Minigame {
    private static final int DURATION_TICKS = 200 * 20;
    private static final int AFTER_FIRST_FINISH_TICKS = 40 * 20;
    private static final String TEAM_NAME = "xmas_race";
    private static final int FALL_MARGIN = 12;

    private final List<Platform> checkpoints = ParkourCourse.checkpoints();
    private final Platform finishPlatform = ParkourCourse.finish();

    private final Map<UUID, Integer> reached = new HashMap<>();      // ulasilan checkpoint sayisi
    private final Map<UUID, Integer> finishTick = new HashMap<>();
    private final List<UUID> finishOrder = new ArrayList<>();
    private final Set<UUID> left = new HashSet<>();
    private final Map<UUID, Double> lastX = new HashMap<>();
    private final Set<String> teamMembers = new HashSet<>();
    private int deadlineTick = -1;

    @Override
    public String id() {
        return "santas_parkour";
    }

    @Override
    public String displayName() {
        return "Santa's Parkour";
    }

    @Override
    public String description() {
        return "Koy meydanından Santa'nın atölyesine yarış! 3 checkpoint var, düşersen son checkpoint'ten devam edersin.";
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
        ParkourRecords.load();
        ParkourBuilder.ensureBuilt(world);
    }

    // ---------------------------------------------------------------- konumlar

    private static Vec3d startSpawn(int index) {
        int k = Math.floorMod(index, 8);
        int x = 3 + 2 * (k / 4);
        int z = -5 + 3 * (k % 4);
        return new Vec3d(ParkourBuilder.PX + x + 0.5, ParkourBuilder.PY + 1, ParkourBuilder.PZ + z + 0.5);
    }

    private Vec3d respawnPoint(int reachedCount, boolean finished) {
        Platform p;
        if (finished) {
            p = finishPlatform;
        } else if (reachedCount <= 0) {
            return new Vec3d(ParkourBuilder.PX + 4.5, ParkourBuilder.PY + 1, ParkourBuilder.PZ + 0.5);
        } else {
            p = checkpoints.get(Math.min(reachedCount, checkpoints.size()) - 1);
        }
        return new Vec3d(ParkourBuilder.PX + p.cx() + 0.5, ParkourBuilder.PY + p.cy() + 1, ParkourBuilder.PZ + p.cz() + 0.5);
    }

    private static boolean onPad(Vec3d pos, Platform p) {
        double cx = ParkourBuilder.PX + p.cx() + 0.5;
        double cz = ParkourBuilder.PZ + p.cz() + 0.5;
        double top = ParkourBuilder.PY + p.cy();
        return Math.abs(pos.x - cx) <= p.half() + 0.5
                && Math.abs(pos.z - cz) <= p.half() + 0.5
                && pos.y >= top + 0.5 && pos.y <= top + 4.0;
    }

    // ---------------------------------------------------------------- round

    @Override
    public void start(Round round) {
        resetState();
        ServerWorld w = round.world;

        Scoreboard sb = round.server.getScoreboard();
        Team team = sb.getTeam(TEAM_NAME);
        if (team == null) {
            team = sb.addTeam(TEAM_NAME);
        }
        team.setCollisionRule(AbstractTeam.CollisionRule.NEVER);

        int i = 0;
        for (ServerPlayerEntity p : round.onlinePlayers()) {
            UUID id = p.getUuid();
            reached.put(id, 0);
            Vec3d s = startSpawn(i++);
            p.changeGameMode(GameMode.ADVENTURE);
            p.getInventory().clear();
            p.clearStatusEffects();
            p.setHealth(p.getMaxHealth());
            p.getHungerManager().setFoodLevel(20);
            p.fallDistance = 0;
            p.setVelocity(Vec3d.ZERO);
            p.teleport(w, s.x, s.y, s.z, -90f, 0f);
            p.addStatusEffect(new StatusEffectInstance(StatusEffects.NIGHT_VISION, 20 * 300, 0, false, false, false));
            String name = p.getEntityName();
            sb.addPlayerToTeam(name, team);
            teamMembers.add(name);
        }
        Long best = ParkourRecords.overallBestMillis();
        round.broadcast(Text.literal("Hedef: Santa'nın atölyesi (doğuya doğru). Rekor: "
                + (best == null ? "yok" : ParkourRecords.format(best) + " (" + ParkourRecords.overallBestHolder() + ")"))
                .formatted(Formatting.AQUA));
    }

    @Override
    public void tick(Round round) {
        int finished = finishOrder.size();
        int n = round.participants().size();

        for (UUID id : round.participants()) {
            if (finishTick.containsKey(id) || left.contains(id)) continue;
            ServerPlayerEntity p = round.player(id);
            if (p == null) {
                left.add(id);
                continue;
            }
            Vec3d pos = p.getPos();
            lastX.put(id, pos.x);

            if (onPad(pos, finishPlatform)) {
                finishRace(round, p);
                continue;
            }
            int got = reached.getOrDefault(id, 0);
            if (got < checkpoints.size() && onPad(pos, checkpoints.get(got))) {
                reached.put(id, got + 1);
                round.sendTitle(p, Text.literal("Checkpoint " + (got + 1) + "/" + checkpoints.size())
                                .formatted(Formatting.GREEN, Formatting.BOLD),
                        Text.literal("Düşersen buradan devam edersin").formatted(Formatting.GRAY));
                round.requestSync();
            }
            if (pos.y < ParkourBuilder.PY + ParkourCourse.minY() - FALL_MARGIN) {
                respawn(round, p, got >= 0 ? reached.getOrDefault(id, 0) : 0, false);
            }
        }

        // Bitis kosullari
        int remaining = 0;
        for (UUID id : round.participants()) {
            if (!finishTick.containsKey(id) && !left.contains(id)) remaining++;
        }
        if (remaining == 0) {
            round.requestFinish(finished > 0 ? "Herkes bitirdi" : "Herkes ayrıldı");
        } else if (deadlineTick > 0 && round.ticks >= deadlineTick) {
            round.requestFinish("İlk bitirenden sonra süre doldu");
        }
    }

    private void respawn(Round round, ServerPlayerEntity p, int reachedCount, boolean finished) {
        Vec3d r = respawnPoint(reachedCount, finished);
        p.setVelocity(Vec3d.ZERO);
        p.fallDistance = 0;
        p.teleport(round.world, r.x, r.y, r.z, -90f, 0f);
        p.sendMessage(Text.literal(reachedCount > 0 ? "Son checkpoint'e döndün" : "Başlangıca döndün")
                .formatted(Formatting.YELLOW), true);
    }

    private void finishRace(Round round, ServerPlayerEntity p) {
        UUID id = p.getUuid();
        int ticks = round.ticks;
        finishTick.put(id, ticks);
        finishOrder.add(id);
        reached.put(id, checkpoints.size() + 1);

        long ms = ticks * 50L;
        int result = ParkourRecords.submit(round.name(id), ms);
        int place = finishOrder.size();
        String time = ParkourRecords.format(ms);
        round.broadcast(Text.literal(round.name(id)).formatted(Formatting.YELLOW)
                .append(Text.literal(" bitirdi: ").formatted(Formatting.GRAY))
                .append(Text.literal(time).formatted(Formatting.GOLD))
                .append(Text.literal("  (#" + place + ")").formatted(Formatting.GRAY)));
        if (result == 2) {
            round.broadcast(Text.literal("YENİ REKOR! " + round.name(id) + " " + time).formatted(Formatting.LIGHT_PURPLE,
                    Formatting.BOLD));
        } else if (result == 1) {
            round.broadcast(Text.literal(round.name(id) + " kişisel rekorunu kırdı!").formatted(Formatting.GREEN));
        }
        round.sendTitle(p, Text.literal("BİTİRDİN! #" + place).formatted(Formatting.GOLD, Formatting.BOLD),
                Text.literal(time).formatted(Formatting.YELLOW));
        round.world.spawnParticles(ParticleTypes.FIREWORK, p.getX(), p.getY() + 2, p.getZ(), 30, 0.6, 0.6, 0.6, 0.15);

        if (finishOrder.size() == 1 && round.participants().size() > 1 && deadlineTick < 0) {
            deadlineTick = ticks + AFTER_FIRST_FINISH_TICKS;
            round.broadcast(Text.literal("İlk bitiren geldi! Diğerlerine " + (AFTER_FIRST_FINISH_TICKS / 20)
                    + " saniye kaldı.").formatted(Formatting.RED));
        }
        round.requestSync();
    }

    @Override
    public boolean allowDamage(Round round, ServerPlayerEntity victim, DamageSource source, float amount) {
        return false;
    }

    @Override
    public void onPlayerLeave(Round round, UUID player) {
        left.add(player);
        round.requestSync();
    }

    // ---------------------------------------------------------------- sonuc / HUD

    private int progress(UUID id) {
        return reached.getOrDefault(id, 0);
    }

    @Override
    public List<UUID> placements(Round round) {
        List<UUID> result = new ArrayList<>(finishOrder);
        List<UUID> others = new ArrayList<>();
        for (UUID u : round.participants()) {
            if (!finishTick.containsKey(u)) others.add(u);
        }
        others.sort(Comparator.<UUID>comparingInt(this::progress)
                .thenComparingDouble(u -> lastX.getOrDefault(u, 0.0)).reversed());
        result.addAll(others);
        return result;
    }

    @Override
    public String resultDetail(Round round, UUID player) {
        Integer t = finishTick.get(player);
        if (t != null) {
            return ParkourRecords.format(t * 50L);
        }
        return "bitiremedi, CP " + Math.min(progress(player), checkpoints.size()) + "/" + checkpoints.size();
    }

    @Override
    public List<Text> scoreboard(Round round) {
        List<Text> lines = new ArrayList<>();
        if (deadlineTick > 0) {
            int left = Math.max(0, (deadlineTick - round.ticks + 19) / 20);
            lines.add(Text.literal("Son süre: " + left + " sn").formatted(Formatting.RED));
        }
        for (int i = 0; i < finishOrder.size(); i++) {
            UUID u = finishOrder.get(i);
            lines.add(Text.literal((i + 1) + ". " + round.name(u) + " " + ParkourRecords.format(finishTick.get(u) * 50L))
                    .formatted(Formatting.GOLD));
        }
        List<UUID> racing = new ArrayList<>();
        for (UUID u : round.participants()) {
            if (!finishTick.containsKey(u)) racing.add(u);
        }
        racing.sort(Comparator.<UUID>comparingInt(this::progress)
                .thenComparingDouble(u -> lastX.getOrDefault(u, 0.0)).reversed());
        for (UUID u : racing) {
            boolean gone = left.contains(u);
            Text name = Text.literal(round.name(u)).formatted(gone ? Formatting.DARK_GRAY : Formatting.GREEN);
            lines.add(name.copy().append(Text.literal("  CP " + Math.min(progress(u), checkpoints.size()) + "/"
                    + checkpoints.size()).formatted(Formatting.GRAY)));
        }
        return lines;
    }

    @Override
    public boolean contains(ServerPlayerEntity p) {
        return p.getWorld().getRegistryKey() == World.OVERWORLD
                && p.getX() >= ParkourBuilder.PX + ParkourCourse.minX() - 30
                && p.getX() <= ParkourBuilder.PX + ParkourCourse.maxX() + 30
                && Math.abs(p.getZ() - ParkourBuilder.PZ) <= 45
                && p.getY() >= ParkourBuilder.PY - 40
                && p.getY() <= ParkourBuilder.PY + 80;
    }

    @Override
    public void end(Round round) {
        removeTeam(round);
        ParkourRecords.save();
        resetState();
    }

    private void removeTeam(Round round) {
        Scoreboard sb = round.server.getScoreboard();
        Team team = sb.getTeam(TEAM_NAME);
        if (team == null) return;
        for (String name : teamMembers) {
            sb.removePlayerFromTeam(name, team);
        }
        sb.removeTeam(team);
        teamMembers.clear();
    }

    private void resetState() {
        reached.clear();
        finishTick.clear();
        finishOrder.clear();
        left.clear();
        lastX.clear();
        deadlineTick = -1;
    }
}
