package dev.christmasparty.minigame.parkour;

import dev.christmasparty.game.Minigame;
import dev.christmasparty.game.Round;
import dev.christmasparty.minigame.SnowballHits;
import dev.christmasparty.minigame.parkour.ParkourCourse.Platform;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.boss.dragon.EnderDragonEntity;
import net.minecraft.entity.boss.dragon.phase.PhaseType;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.world.GameRules;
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
 * Santa's Parkour: cok oyunculu yaris. 4 checkpoint, dusunce son checkpoint'e donus, bitis sureleri kayitli
 * (config/christmasparty/parkour_records.txt). Oyuncular birbirine carpmaz (takim collision=NEVER) ama kartopuyla
 * birbirini itebilir. Arkadan bir Ender Dragon kovalar: gectigi yerleri yikar, hizi en geri oyuncuya gore ayarlanir
 * (lastik bant); ejderhanin onune dusen oyuncu yenilir. Ilk bitirenden sonra digerlerine 40 saniye kalir.
 */
public final class SantasParkour implements Minigame {
    private static final int DURATION_TICKS = 300 * 20;
    private static final String DRAGON_TAG = "xmas_dragon";
    /**
     * Ejderhanin yaw'i. Model basi (sin yaw, -cos yaw) yonune bakar: 90 = dogu (+x, oyuncularin gittigi yon).
     * Yanlis yone bakarsa oyunda /xmas dragonyaw <derece> ile canli ayarlanir (0, 90, 180, 270 dene).
     */
    private static volatile float dragonYaw = 90f;
    private static final int DRAGON_DELAY_TICKS = 15 * 20;
    private static final int SPAWN_RETRY_TICKS = 20;
    private static final double DRAGON_START_BEHIND = 27;
    private static final int MAX_SNOWBALLS = 8;
    private static final double KB_BASE = 0.40;
    private static final double KB_PER_HIT = 0.05;
    private static final int KB_MAX_HITS = 8;
    private static final int CLEAR_Z = 11;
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
    private final Set<UUID> eaten = new HashSet<>();
    private final Map<UUID, Integer> hitsTaken = new HashMap<>();
    private EnderDragonEntity dragon;
    private double frontX;       // ejderhanin on kenari (mutlak x)
    private double stopX;        // ejderhanin duracagi x
    private int destroyedX;      // bu x'e kadar (dahil) yikildi
    private double dragonY;
    private boolean griefed;
    private double dragonSpeed;
    private double lastGap;
    private int lastSpawnTry = -1000;

    public static float dragonYaw() {
        return dragonYaw;
    }

    public static void setDragonYaw(float yaw) {
        dragonYaw = yaw;
    }

    /** Hata ayiklama: ejderhanin durumunu tek satirda verir (/xmas dragon). */
    public String dragonDebug() {
        if (dragon == null) return "Ejderha yok (round çalışmıyor veya henüz oluşturulmadı). Yaw=" + dragonYaw;
        return "Ejderha: removed=" + dragon.isRemoved() + ", pos=" + (int) dragon.getX() + "," + (int) dragon.getY()
                + "," + (int) dragon.getZ() + ", yaw=" + (int) dragon.getYaw() + ", frontX=" + (int) frontX
                + ", ayarlı yaw=" + dragonYaw;
    }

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
        return "Köy meydanından Santa'nın atölyesine yarış! Arkandan Ender Dragon kovalıyor, geçtiği yeri yıkıyor. Kartopuyla rakiplerini it!";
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
        removeStaleDragons(world);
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
        removeStaleDragons(w);
        w.getGameRules().get(GameRules.DO_MOB_GRIEFING).set(false, round.server);
        frontX = ParkourBuilder.PX + ParkourCourse.minX() - DRAGON_START_BEHIND + 7;
        stopX = ParkourBuilder.PX + finishPlatform.minX() - 3;
        destroyedX = (int) Math.floor(frontX);
        dragonY = ParkourBuilder.PY + 3;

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
            p.getInventory().setStack(0, new ItemStack(Items.SNOWBALL, MAX_SNOWBALLS));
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
        round.broadcast(Text.literal("Ejderha " + (DRAGON_DELAY_TICKS / 20) + " saniye sonra arkandan geliyor! Kartopuyla rakiplerini it.")
                .formatted(Formatting.RED));
        round.broadcast(Text.literal("Hedef: Santa'nın atölyesi (doğuya doğru). Rekor: "
                + (best == null ? "yok" : ParkourRecords.format(best) + " (" + ParkourRecords.overallBestHolder() + ")"))
                .formatted(Formatting.AQUA));
    }

    private boolean racing(UUID id) {
        return !finishTick.containsKey(id) && !left.contains(id) && !eaten.contains(id);
    }

    @Override
    public void preTick(Round round) {
        double px = ParkourBuilder.PX;
        Box region = new Box(px + ParkourCourse.minX() - 30, ParkourBuilder.PY - 40, ParkourBuilder.PZ - 45,
                px + ParkourCourse.maxX() + 30, ParkourBuilder.PY + 80, ParkourBuilder.PZ + 45);
        SnowballHits.process(round, region, this::racing, KB_BASE, KB_PER_HIT, KB_MAX_HITS, hitsTaken, (a, v) -> {
        });
    }

    @Override
    public void tick(Round round) {
        int finished = finishOrder.size();
        int n = round.participants().size();

        for (UUID id : round.participants()) {
            if (!racing(id)) continue;
            ServerPlayerEntity p = round.player(id);
            if (p == null) {
                left.add(id);
                continue;
            }
            Vec3d pos = p.getPos();
            lastX.put(id, pos.x);
            if (round.ticks % 50 == 0 && p.getInventory().count(Items.SNOWBALL) < MAX_SNOWBALLS) {
                p.getInventory().insertStack(new ItemStack(Items.SNOWBALL, 1));
            }
            if (pos.x < frontX + 1.0 && round.ticks > DRAGON_DELAY_TICKS) {
                eat(round, p);
                continue;
            }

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

        tickDragon(round);

        // Bitis kosullari
        int remaining = 0;
        for (UUID id : round.participants()) {
            if (racing(id)) remaining++;
        }
        if (remaining == 0) {
            round.requestFinish(finished > 0 ? "Yarış bitti" : (eaten.isEmpty() ? "Herkes ayrıldı" : "Ejderha herkesi yedi"));
        } else if (deadlineTick > 0 && round.ticks >= deadlineTick) {
            round.requestFinish("İlk bitirenden sonra süre doldu");
        }
    }

    private void respawn(Round round, ServerPlayerEntity p, int reachedCount, boolean finished) {
        Vec3d r = respawnPoint(reachedCount, finished);
        if (!finished && round.ticks > DRAGON_DELAY_TICKS && r.x < frontX + 1.5) {
            eat(round, p);
            return;
        }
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

    private void eat(Round round, ServerPlayerEntity p) {
        eaten.add(p.getUuid());
        p.setVelocity(Vec3d.ZERO);
        p.changeGameMode(GameMode.SPECTATOR);
        round.sendTitle(p, Text.literal("EJDERHA SENİ YEDİ!").formatted(Formatting.DARK_RED, Formatting.BOLD),
                Text.literal("CP " + Math.min(progress(p.getUuid()), checkpoints.size()) + "/" + checkpoints.size())
                        .formatted(Formatting.GRAY));
        round.broadcast(Text.literal(round.name(p.getUuid()) + " ejderhaya yem oldu!").formatted(Formatting.RED));
        round.world.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ENTITY_ENDER_DRAGON_GROWL,
                SoundCategory.HOSTILE, 4f, 1f);
        round.requestSync();
    }

    private void removeStaleDragons(ServerWorld w) {
        Box all = new Box(ParkourBuilder.PX + ParkourCourse.minX() - 120, ParkourBuilder.PY - 60, ParkourBuilder.PZ - 120,
                ParkourBuilder.PX + ParkourCourse.maxX() + 120, ParkourBuilder.PY + 120, ParkourBuilder.PZ + 120);
        for (EnderDragonEntity d : w.getEntitiesByClass(EnderDragonEntity.class, all,
                e -> e.getCommandTags().contains(DRAGON_TAG))) {
            d.discard();
        }
        dragon = null;
    }

    private double courseYAt(double relX) {
        for (Platform p : ParkourCourse.platforms()) {
            if (p.maxX() >= relX) return p.cy();
        }
        return finishPlatform.cy();
    }

    private void tickDragon(Round round) {
        ServerWorld w = round.world;
        if (round.ticks < DRAGON_DELAY_TICKS) {
            ensureDragon(w, round.ticks);
            placeDragon(w);
            return;
        }
        // En geri yarisan oyuncu
        double rear = Double.MAX_VALUE;
        for (UUID id : round.participants()) {
            if (!racing(id)) continue;
            ServerPlayerEntity p = round.player(id);
            if (p != null) rear = Math.min(rear, p.getX());
        }
        if (rear == Double.MAX_VALUE) {
            rear = frontX + 24;
        }
        lastGap = rear - frontX;
        // Lastik bant: gap 24 -> 2.4 blok/sn; her ek blok +0.1; 1.7..5.0 araligi
        double v = Math.max(1.7, Math.min(5.0, 2.4 + 0.10 * (lastGap - 24)));
        dragonSpeed = v;
        double prev = frontX;
        frontX = Math.min(stopX, frontX + v / 20.0);

        if (frontX > prev || round.ticks == DRAGON_DELAY_TICKS) {
            if (!griefed) {
                griefed = true;
                ParkourBuilder.markDirty(w);
                round.broadcast(Text.literal("EJDERHA GELİYOR! Koş!").formatted(Formatting.DARK_RED, Formatting.BOLD));
                w.playSound(null, frontX, dragonY, ParkourBuilder.PZ, SoundEvents.ENTITY_ENDER_DRAGON_GROWL,
                        SoundCategory.HOSTILE, 12f, 0.8f);
            }
            int target = (int) Math.floor(frontX);
            int yLow = ParkourBuilder.PY - 8;
            int yHigh = ParkourBuilder.PY + ParkourCourse.maxY() + 22;
            while (destroyedX < target) {
                destroyedX++;
                for (int z = ParkourBuilder.PZ - CLEAR_Z; z <= ParkourBuilder.PZ + CLEAR_Z; z++) {
                    for (int y = yLow; y <= yHigh; y++) {
                        BlockPos bp = new BlockPos(destroyedX, y, z);
                        if (!w.getBlockState(bp).isAir()) {
                            w.setBlockState(bp, Blocks.AIR.getDefaultState(), 2);
                        }
                    }
                }
            }
            if (round.ticks % 4 == 0) {
                w.spawnParticles(net.minecraft.particle.ParticleTypes.EXPLOSION, frontX, dragonY, ParkourBuilder.PZ, 2,
                        2.5, 2.5, 5.0, 0);
                w.spawnParticles(net.minecraft.particle.ParticleTypes.LARGE_SMOKE, frontX, dragonY - 2,
                        ParkourBuilder.PZ, 8, 2.0, 3.0, 5.0, 0.02);
            }
            if (round.ticks % 120 == 0) {
                w.playSound(null, frontX, dragonY, ParkourBuilder.PZ, SoundEvents.ENTITY_ENDER_DRAGON_GROWL,
                        SoundCategory.HOSTILE, 10f, 1f);
            }
        }
        ensureDragon(w, round.ticks);
        placeDragon(w);
    }

    private void ensureDragon(ServerWorld w, int nowTick) {
        if (dragon != null && !dragon.isRemoved()) return;
        if (nowTick - lastSpawnTry < SPAWN_RETRY_TICKS) return;
        lastSpawnTry = nowTick;
        dragon = null;
        EnderDragonEntity d = EntityType.ENDER_DRAGON.create(w);
        if (d == null) {
            dev.christmasparty.ChristmasParty.LOGGER.error("Ejderha olusturulamadi (EntityType.create null dondu)");
            return;
        }
        d.addCommandTag(DRAGON_TAG);
        d.setNoGravity(true);
        d.setInvulnerable(true);
        d.setAiDisabled(true);
        d.setPersistent();
        try {
            d.getPhaseManager().setPhase(PhaseType.HOVER);
        } catch (RuntimeException ignored) {
            // faz ayari kritik degil; pozisyon her tick elle verilir
        }
        d.refreshPositionAndAngles(frontX - 4, dragonY, ParkourBuilder.PZ, dragonYaw, 0f);
        if (!w.spawnEntity(d)) {
            dev.christmasparty.ChristmasParty.LOGGER.error("Ejderha dunyaya eklenemedi (x={}, chunk yuklu mu?)", (int) frontX);
            return;
        }
        dragon = d;
    }

    private void placeDragon(ServerWorld w) {
        if (dragon == null || dragon.isRemoved()) return;
        double targetY = ParkourBuilder.PY + courseYAt(frontX - ParkourBuilder.PX) + 3;
        dragonY += (targetY - dragonY) * 0.08;
        dragon.setVelocity(Vec3d.ZERO);
        dragon.refreshPositionAndAngles(frontX - 4, dragonY, ParkourBuilder.PZ, dragonYaw, 0f);
        try {
            // HOVER fazi hedefini ilk konumda tutar ve ejderhayi o yone dondurmeye calisir (yaw kayar). Faza
            // her tick yeniden baslatinca hedef = kendi konumu olur, vanilla donus hesabi etkisiz kalir.
            dragon.getPhaseManager().getCurrent().beginPhase();
        } catch (RuntimeException ignored) {
            // kritik degil
        }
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
        if (eaten.contains(player)) {
            return "ejderha yedi, CP " + Math.min(progress(player), checkpoints.size()) + "/" + checkpoints.size();
        }
        return "bitiremedi, CP " + Math.min(progress(player), checkpoints.size()) + "/" + checkpoints.size();
    }

    @Override
    public List<Text> scoreboard(Round round) {
        List<Text> lines = new ArrayList<>();
        if (round.ticks < DRAGON_DELAY_TICKS) {
            lines.add(Text.literal("Ejderha: " + ((DRAGON_DELAY_TICKS - round.ticks + 19) / 20) + " sn sonra")
                    .formatted(Formatting.DARK_RED));
        } else {
            lines.add(Text.literal("Ejderha arkanda: " + Math.max(0, (int) lastGap) + " blok")
                    .formatted(lastGap < 12 ? Formatting.RED : Formatting.GOLD));
        }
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
            boolean gone = left.contains(u) || eaten.contains(u);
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
        if (dragon != null) {
            dragon.discard();
        }
        removeStaleDragons(round.world);
        removeTeam(round);
        ParkourRecords.save();
        try {
            // Ejderha yikim yaptiysa (griefed) harita tamamen yeniden kurulur; sonraki tur temiz baslar.
            if (griefed) {
                ParkourBuilder.rebuild(round.world);
            } else {
                ParkourBuilder.ensureBuilt(round.world);
            }
        } catch (RuntimeException e) {
            dev.christmasparty.ChristmasParty.LOGGER.error("Parkur haritasi yeniden kurulamadi", e);
        }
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
        eaten.clear();
        hitsTaken.clear();
        dragon = null;
        griefed = false;
        lastSpawnTry = -1000;
        dragonSpeed = 0;
        lastGap = 0;
        deadlineTick = -1;
    }
}
