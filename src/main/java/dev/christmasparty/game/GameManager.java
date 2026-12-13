package dev.christmasparty.game;

import dev.christmasparty.ChristmasParty;
import dev.christmasparty.lobby.LobbyBuilder;
import dev.christmasparty.network.NetIds;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.boss.BossBar;
import net.minecraft.entity.boss.ServerBossBar;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.packet.s2c.play.PlaySoundS2CPacket;
import net.minecraft.network.packet.s2c.play.SubtitleS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleFadeS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleS2CPacket;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Sunucu tarafli (server-authoritative) oyun yoneticisi. Tum durum gecisleri burada, sunucu thread'inde olur.
 *
 * Akis: /xmas start -> SERI baslar. Her tur: COUNTDOWN (sonraki oyun duyurulur) -> RUNNING (minigame) ->
 * ENDING (sonuc ekrani) -> lobiye donus -> uygun oyuncu varsa otomatik yeni COUNTDOWN. /xmas stop seriyi bitirir.
 */
public final class GameManager {
    public static final int COUNTDOWN_SECONDS = 12;
    public static final int ENDING_SECONDS = 10;
    private static final int[] PLACE_POINTS = {5, 3, 2};
    /**
     * Isinlanmadan sonra istemcinin yeni bolgenin chunk'larini yuklemesi icin bekleme (tick). Bu surede oyuncu
     * havada sabit tutulur; yoksa istemci blok olmayan bosluga dusup sonra geri cekiliyor.
     */
    public static final int ARRIVAL_HOLD_TICKS = 50;

    private static final GameManager INSTANCE = new GameManager();

    public static GameManager get() {
        return INSTANCE;
    }

    public record Result(boolean ok, String message) {
        static Result ok(String m) {
            return new Result(true, m);
        }

        static Result fail(String m) {
            return new Result(false, m);
        }
    }

    private MinecraftServer server;
    private ServerWorld lobbyWorld;
    private ServerBossBar bar;

    private GameState state = GameState.LOBBY;
    private int ticksLeft;
    private int tickCounter;
    private int roundNumber;
    private int minRequired = ChristmasParty.MIN_PLAYERS;
    private boolean series;
    private boolean syncRequested;
    /** Isinlanma sonrasi sabit tutulan oyuncular: uuid -> kalan tick. */
    private final Map<UUID, Integer> holds = new HashMap<>();
    /** Round basinda tum oyun bu kadar tick duraklatilir (herkes ayni anda hazir olsun). */
    private int roundHold;
    private Minigame nextGame;
    /** Yonetici panelinden secilen ilk oyun (bir kez kullanilir). */
    private String forcedGameId;
    private Round round;
    private final Set<UUID> participants = new LinkedHashSet<>();
    private final Set<UUID> sitOut = new HashSet<>();
    private final GameSelector selector = new GameSelector(new Random());
    private final Map<UUID, Integer> sessionPoints = new HashMap<>();
    private final Map<UUID, String> sessionNames = new HashMap<>();

    private GameManager() {
    }

    // ------------------------------------------------------------------ yasam dongusu

    public void onServerStarted(MinecraftServer server) {
        this.server = server;
        this.state = GameState.LOBBY;
        this.ticksLeft = 0;
        this.tickCounter = 0;
        this.roundNumber = 0;
        this.series = false;
        this.nextGame = null;
        this.round = null;
        this.participants.clear();
        this.sitOut.clear();
        this.holds.clear();
        this.roundHold = 0;
        this.sessionPoints.clear();
        this.sessionNames.clear();
        this.lobbyWorld = server.getOverworld();
        this.bar = new ServerBossBar(Text.literal("Christmas Party"), BossBar.Color.RED, BossBar.Style.PROGRESS);

        // Lobi surekli gece, mob yok, PvP acik (kartopu itmesi icin gerekli).
        server.getGameRules().get(GameRules.DO_DAYLIGHT_CYCLE).set(false, server);
        server.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(false, server);
        server.getGameRules().get(GameRules.DO_TILE_DROPS).set(false, server);
        server.setPvpEnabled(true);
        lobbyWorld.setTimeOfDay(18000);
        try {
            LobbyBuilder.ensureBuilt(lobbyWorld);
        } catch (Exception e) {
            ChristmasParty.LOGGER.error("Lobi uretilemedi", e);
        }
        for (Minigame g : MinigameRegistry.all()) {
            try {
                g.prepare(lobbyWorld);
            } catch (Exception e) {
                ChristmasParty.LOGGER.error("Minigame hazirlanamadi: " + g.id(), e);
            }
        }
    }

    public void onServerStopping(MinecraftServer server) {
        if (round != null) {
            try {
                round.game.end(round);
            } catch (Exception e) {
                ChristmasParty.LOGGER.error("Round temizlenemedi", e);
            }
        }
        if (bar != null) {
            bar.clearPlayers();
        }
        participants.clear();
        round = null;
        this.server = null;
        this.lobbyWorld = null;
    }

    // ------------------------------------------------------------------ oyuncu giris/cikis

    public void onJoin(ServerPlayerEntity player) {
        if (server == null) return;

        if (server.getPlayerManager().getPlayerList().size() > ChristmasParty.MAX_PLAYERS) {
            player.networkHandler.disconnect(Text.literal("Sunucu dolu: Christmas Party en fazla "
                    + ChristmasParty.MAX_PLAYERS + " oyuncuyu destekler."));
            return;
        }

        bar.addPlayer(player);
        sessionNames.put(player.getUuid(), player.getName().getString());
        sendToLobby(player, server.getPlayerManager().getPlayerList().indexOf(player));

        if (state == GameState.COUNTDOWN && !sitOut.contains(player.getUuid())
                && participants.size() < nextGame.maxPlayers()) {
            participants.add(player.getUuid());
            player.sendMessage(Text.literal("Sıradaki oyuna dahil oldun: " + nextGame.displayName())
                    .formatted(Formatting.GREEN), false);
        } else if (state == GameState.RUNNING || state == GameState.ENDING) {
            player.sendMessage(Text.literal("Bir round devam ediyor. Bitince sıradaki oyuna otomatik dahil olacaksın.")
                    .formatted(Formatting.YELLOW), false);
        } else {
            player.sendMessage(Text.literal("Christmas Party lobisine hoş geldin! Başlatmak için /xmas start")
                    .formatted(Formatting.GREEN), false);
        }
        requestSync();
    }

    public void onDisconnect(ServerPlayerEntity player) {
        if (server == null) return;
        UUID id = player.getUuid();

        participants.remove(id);
        sitOut.remove(id);
        holds.remove(id);
        bar.removePlayer(player);

        if (round != null && round.isParticipant(id) && state == GameState.RUNNING) {
            try {
                round.game.onPlayerLeave(round, id);
            } catch (Exception e) {
                ChristmasParty.LOGGER.error("onPlayerLeave hatasi", e);
            }
        }
        // Oyuncu listesinden cikarilmasi bu olaydan sonra gerceklestigi icin senkronu bir sonraki isleme birak.
        server.execute(this::requestSync);
    }

    // ------------------------------------------------------------------ komutlar

    public Result start(boolean force) {
        return start(force, null);
    }

    /** gameId verilirse seri bu oyunla baslar (sonrakiler rastgele). Yonetici paneli kullanir. */
    public Result start(boolean force, String gameId) {
        if (gameId != null && MinigameRegistry.get(gameId) == null) return Result.fail("Bilinmeyen oyun: " + gameId);
        forcedGameId = gameId;
        if (server == null) return Result.fail("Sunucu hazır değil.");
        if (state != GameState.LOBBY) {
            forcedGameId = null;
            return Result.fail("Zaten bir seri çalışıyor (" + state.displayName() + "). Durdurmak için /xmas stop");
        }
        int eligible = countEligible();
        if (!force && eligible < ChristmasParty.MIN_PLAYERS) {
            return Result.fail("En az " + ChristmasParty.MIN_PLAYERS + " oyuncu gerekli (" + eligible + "/"
                    + ChristmasParty.MIN_PLAYERS + "). Tek başına denemek için: /xmas start force");
        }
        if (eligible < 1) return Result.fail("Katılabilecek oyuncu yok (/xmas join).");
        minRequired = force ? 1 : ChristmasParty.MIN_PLAYERS;
        series = true;
        if (!beginCountdown()) {
            series = false;
            forcedGameId = null;
            return Result.fail("Bu oyuncu sayısına uygun minigame yok.");
        }
        return Result.ok("Seri başladı: oyunlar art arda otomatik gelecek. Durdurmak için /xmas stop");
    }

    public Result stop() {
        if (server == null) return Result.fail("Sunucu hazır değil.");
        switch (state) {
            case COUNTDOWN -> {
                abortSeries("Seri iptal edildi.");
                return Result.ok("Geri sayım iptal edildi.");
            }
            case RUNNING -> {
                series = false;
                round.requestFinish("Round komutla bitirildi");
                endRound("Round komutla bitirildi");
                return Result.ok("Round bitirildi, seri durduruldu.");
            }
            case ENDING -> {
                series = false;
                return Result.ok("Seri durduruldu; sonuç ekranından sonra lobide kalınacak.");
            }
            default -> {
                return Result.fail("Durdurulacak bir seri yok.");
            }
        }
    }

    public Result join(ServerPlayerEntity player) {
        if (server == null) return Result.fail("Sunucu hazır değil.");
        sitOut.remove(player.getUuid());
        if (state == GameState.COUNTDOWN && participants.size() < nextGame.maxPlayers()) {
            participants.add(player.getUuid());
        }
        requestSync();
        return Result.ok("Oyunlara katılıyorsun.");
    }

    public Result leave(ServerPlayerEntity player) {
        if (server == null) return Result.fail("Sunucu hazır değil.");
        if (round != null && round.isParticipant(player.getUuid())
                && (state == GameState.RUNNING || state == GameState.ENDING)) {
            return Result.fail("Round sırasında ayrılamazsın.");
        }
        sitOut.add(player.getUuid());
        participants.remove(player.getUuid());
        requestSync();
        return Result.ok("Oyunları izleyici olarak atlıyorsun. Geri dönmek için /xmas join");
    }

    public String status() {
        int online = server == null ? 0 : server.getPlayerManager().getPlayerList().size();
        String s = "Durum: " + state.displayName() + " | Oyuncu: " + online + "/" + ChristmasParty.MAX_PLAYERS
                + " | Seri: " + (series ? "açık" : "kapalı");
        if (nextGame != null) s += " | Oyun: " + nextGame.displayName();
        if (state != GameState.LOBBY) {
            s += " | Katılımcı: " + currentParticipantCount() + " | Kalan: " + secondsLeft() + "s";
        }
        return s;
    }

    /** /xmas lobby: oyuncuyu lobiye alir. Aktif round'daki katilimcilar icin engellenir. */
    public Result returnPlayerToLobby(ServerPlayerEntity player) {
        if (server == null) return Result.fail("Sunucu hazır değil.");
        if (round != null && round.isParticipant(player.getUuid())
                && (state == GameState.RUNNING || state == GameState.ENDING)) {
            return Result.fail("Round sırasında lobiye dönemezsin.");
        }
        sendToLobby(player, server.getPlayerManager().getPlayerList().indexOf(player));
        return Result.ok("Lobiye ışınlandın.");
    }

    // ------------------------------------------------------------------ tick

    /** Sunucu tick'inin basinda: minigame mermi/vurus tespiti. */
    public void preTick() {
        if (server == null || state != GameState.RUNNING || round == null || roundHold > 0) return;
        try {
            round.game.preTick(round);
        } catch (Exception e) {
            ChristmasParty.LOGGER.error("Minigame preTick hatası", e);
        }
    }

    public void tick() {
        if (server == null || lobbyWorld == null) return;
        tickCounter++;
        processHolds();

        switch (state) {
            case COUNTDOWN -> tickCountdown();
            case RUNNING -> tickRunning();
            case ENDING -> {
                ticksLeft--;
                if (ticksLeft <= 0) {
                    returnToLobby();
                }
            }
            default -> {
            }
        }

        if (tickCounter % 5 == 0) guardPlayers();
        if (tickCounter % 10 == 0) ambientEffects();
        if (tickCounter % 20 == 0) secondly();
        if (syncRequested) {
            syncRequested = false;
            broadcastSync();
            updateBar();
        }
    }

    private void tickCountdown() {
        int online = 0;
        for (UUID id : participants) {
            if (server.getPlayerManager().getPlayer(id) != null) online++;
        }
        if (online < minRequired) {
            abortSeries("Yeterli oyuncu kalmadı, geri sayım iptal edildi.");
            return;
        }
        ticksLeft--;
        if (ticksLeft > 0 && ticksLeft % 20 == 0) {
            int s = ticksLeft / 20;
            if (s <= 5) {
                broadcastTitle(Text.literal(String.valueOf(s)).formatted(Formatting.GOLD, Formatting.BOLD),
                        Text.literal(nextGame.displayName()).formatted(Formatting.YELLOW));
                playLobbySound(SoundEvents.BLOCK_NOTE_BLOCK_HAT.value(), 1.0f);
            }
        }
        if (ticksLeft <= 0) {
            beginRound();
        }
    }

    private void tickRunning() {
        if (roundHold > 0) {
            roundHold--;
            if (roundHold == 0) {
                broadcastTitle(Text.literal("BAŞLA!").formatted(Formatting.GREEN, Formatting.BOLD),
                        Text.literal(round.game.displayName()).formatted(Formatting.YELLOW));
                playLobbySound(SoundEvents.BLOCK_NOTE_BLOCK_PLING.value(), 1.5f);
            }
            return;
        }
        round.ticks++;
        try {
            round.game.tick(round);
        } catch (Exception e) {
            ChristmasParty.LOGGER.error("Minigame tick hatası, round bitiriliyor", e);
            round.requestFinish("Beklenmeyen hata");
        }
        ticksLeft--;
        if (round.finishRequested()) {
            endRound(round.finishReason());
        } else if (ticksLeft <= 0) {
            endRound("Süre doldu");
        }
    }

    private void secondly() {
        long tod = lobbyWorld.getTimeOfDay() % 24000L;
        if (tod < 13000L || tod > 23000L) {
            lobbyWorld.setTimeOfDay(18000L);
        }
        for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
            if (LobbyBuilder.isInLobby(p)) {
                p.getHungerManager().setFoodLevel(20);
            }
        }
        broadcastSync();
        updateBar();
    }

    private void ambientEffects() {
        for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
            if (!LobbyBuilder.isInLobby(p)) continue;
            lobbyWorld.spawnParticles(ParticleTypes.SNOWFLAKE, p.getX(), p.getY() + 5, p.getZ(), 20, 7, 2, 7, 0.02);
        }
        lobbyWorld.spawnParticles(ParticleTypes.END_ROD,
                LobbyBuilder.CENTER.getX() + 0.5, LobbyBuilder.FLOOR_Y + 17, LobbyBuilder.CENTER.getZ() + 0.5,
                3, 0.3, 0.3, 0.3, 0.01);

        // Kazanan icin havai fisek/parilti
        if (state == GameState.ENDING && round != null && !round.placements().isEmpty()) {
            ServerPlayerEntity winner = round.player(round.placements().get(0));
            if (winner != null) {
                lobbyWorld.spawnParticles(ParticleTypes.FIREWORK, winner.getX(), winner.getY() + 2.2, winner.getZ(),
                        25, 0.6, 0.6, 0.6, 0.15);
                lobbyWorld.spawnParticles(ParticleTypes.HAPPY_VILLAGER, winner.getX(), winner.getY() + 1, winner.getZ(),
                        8, 0.5, 0.8, 0.5, 0.0);
            }
        }
    }

    private void guardPlayers() {
        for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
            boolean inLobby = LobbyBuilder.isInLobby(p);
            int idx = server.getPlayerManager().getPlayerList().indexOf(p);
            boolean inRound = round != null && round.isParticipant(p.getUuid())
                    && (state == GameState.RUNNING || state == GameState.ENDING);

            if (inLobby) {
                // Lobi alani icinde bosluga dusen herkesi kurtar.
                if (p.getY() < LobbyBuilder.FLOOR_Y - 3) {
                    sendToLobby(p, idx);
                } else if (inRound) {
                    sendToLobby(p, idx); // round katilimcisi lobiye kacmis olamaz (olduysa oyun zaten eler)
                }
                continue;
            }
            if (inRound) {
                continue; // arena icindeki kontrol minigame'in isi
            }
            // Katilimci olmayan veya geri sayimdaki biri arenada/baska yerde ise lobiye al.
            boolean inAnyArena = MinigameRegistry.anyContains(p);
            if (inAnyArena || participants.contains(p.getUuid())) {
                sendToLobby(p, idx);
            }
        }
    }

    // ------------------------------------------------------------------ durum gecisleri

    /** Sonraki oyunu secer ve geri sayimi baslatir. Uygun oyun yoksa false. */
    private boolean beginCountdown() {
        participants.clear();
        for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
            if (!sitOut.contains(p.getUuid())) {
                participants.add(p.getUuid());
            }
        }
        List<String> eligibleIds = MinigameRegistry.eligibleIds(participants.size(), minRequired);
        String id;
        if (forcedGameId != null && eligibleIds.contains(forcedGameId)) {
            id = forcedGameId;
        } else {
            id = selector.next(eligibleIds);
        }
        forcedGameId = null;
        if (id == null) {
            participants.clear();
            return false;
        }
        nextGame = MinigameRegistry.get(id);
        state = GameState.COUNTDOWN;
        ticksLeft = COUNTDOWN_SECONDS * 20;

        broadcastChat(Text.literal("Sıradaki minigame: ").formatted(Formatting.GOLD)
                .append(Text.literal(nextGame.displayName()).formatted(Formatting.YELLOW, Formatting.BOLD)));
        broadcastChat(Text.literal(nextGame.description()).formatted(Formatting.GRAY));
        broadcastChat(Text.literal(COUNTDOWN_SECONDS + " saniye içinde başlıyor! (" + participants.size() + " oyuncu)")
                .formatted(Formatting.GOLD));
        broadcastTitle(Text.literal(nextGame.displayName()).formatted(Formatting.RED, Formatting.BOLD),
                Text.literal("Sıradaki oyun").formatted(Formatting.YELLOW));
        playLobbySound(SoundEvents.BLOCK_NOTE_BLOCK_BELL.value(), 1.2f);
        requestSync();
        return true;
    }

    private void beginRound() {
        List<ServerPlayerEntity> players = new ArrayList<>();
        for (UUID id : participants) {
            ServerPlayerEntity p = server.getPlayerManager().getPlayer(id);
            if (p != null) players.add(p);
        }
        if (players.size() < minRequired) {
            abortSeries("Yeterli oyuncu yok, seri durduruldu.");
            return;
        }
        round = new Round(server, lobbyWorld, nextGame, players);
        roundNumber++;
        state = GameState.RUNNING;
        ticksLeft = nextGame.durationTicks();
        try {
            nextGame.start(round);
        } catch (Exception e) {
            ChristmasParty.LOGGER.error("Minigame başlatılamadı", e);
            round.requestFinish("Başlatma hatası");
        }
        // Oyun, oyunculari arenaya isinladi: harita istemciye yuklenirken herkes sabit ve oyun duraklatilmis olur.
        for (ServerPlayerEntity p : round.onlinePlayers()) {
            hold(p, ARRIVAL_HOLD_TICKS);
        }
        roundHold = ARRIVAL_HOLD_TICKS;
        broadcastTitle(Text.literal("Hazır ol...").formatted(Formatting.YELLOW, Formatting.BOLD),
                Text.literal(nextGame.displayName()).formatted(Formatting.GRAY));
        requestSync();
    }

    private void endRound(String reason) {
        if (state != GameState.RUNNING || round == null) return;
        state = GameState.ENDING;
        ticksLeft = ENDING_SECONDS * 20;

        List<UUID> placements;
        try {
            placements = round.game.placements(round);
        } catch (Exception e) {
            ChristmasParty.LOGGER.error("Sıralama hesaplanamadı", e);
            placements = new ArrayList<>(round.participants());
        }
        round.setPlacements(placements);

        String winnerName = placements.isEmpty() ? "-" : round.name(placements.get(0));
        boolean multi = round.participants().size() > 1;
        broadcastTitle(Text.literal(multi ? "Kazanan: " + winnerName : "Round bitti")
                        .formatted(Formatting.GOLD, Formatting.BOLD),
                Text.literal(reason).formatted(Formatting.YELLOW));
        playLobbySound(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1.0f);

        broadcastChat(Text.literal("===== " + round.game.displayName() + " sonuçları =====")
                .formatted(Formatting.GOLD, Formatting.BOLD));
        for (int i = 0; i < placements.size(); i++) {
            UUID id = placements.get(i);
            int pts = i < PLACE_POINTS.length ? PLACE_POINTS[i] : 1;
            sessionPoints.merge(id, pts, Integer::sum);
            sessionNames.put(id, round.name(id));
            String detail = round.game.resultDetail(round, id);
            broadcastChat(Text.literal((i + 1) + ". " + round.name(id) + "  +" + pts + " puan"
                    + (detail.isEmpty() ? "" : "  (" + detail + ")"))
                    .formatted(i == 0 ? Formatting.YELLOW : Formatting.GRAY));
        }
        broadcastChat(Text.literal("Sebep: " + reason).formatted(Formatting.DARK_GRAY));
        requestSync();
    }

    private void returnToLobby() {
        Round finished = round;
        int i = 0;
        for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
            sendToLobby(p, i++);
        }
        if (finished != null) {
            try {
                finished.game.end(finished);
            } catch (Exception e) {
                ChristmasParty.LOGGER.error("Arena sıfırlanamadı", e);
            }
        }
        round = null;
        roundHold = 0;
        participants.clear();
        ticksLeft = 0;

        if (series && countEligible() >= minRequired) {
            broadcastChat(Text.literal("Lobiye dönüldü. Sıradaki oyun hazırlanıyor...").formatted(Formatting.GREEN));
            if (beginCountdown()) {
                return;
            }
        }
        boolean wasSeries = series;
        series = false;
        nextGame = null;
        state = GameState.LOBBY;
        broadcastChat(Text.literal(wasSeries
                ? "Seri bitti: yeterli oyuncu yok. Yeni seri için /xmas start"
                : "Lobidesiniz. Yeni seri için /xmas start").formatted(Formatting.GREEN));
        requestSync();
    }

    private void abortSeries(String message) {
        series = false;
        participants.clear();
        nextGame = null;
        state = GameState.LOBBY;
        ticksLeft = 0;
        broadcastChat(Text.literal(message).formatted(Formatting.RED));
        requestSync();
    }

    // ------------------------------------------------------------------ yardimcilar

    private int countEligible() {
        int n = 0;
        for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
            if (!sitOut.contains(p.getUuid())) n++;
        }
        return n;
    }

    private int currentParticipantCount() {
        return round != null ? round.participants().size() : participants.size();
    }

    private void sendToLobby(ServerPlayerEntity player, int spawnIndex) {
        int idx = Math.max(0, spawnIndex);
        Vec3d pos = LobbyBuilder.spawnPos(idx);
        float yaw = LobbyBuilder.spawnYaw(idx);

        player.changeGameMode(GameMode.ADVENTURE);
        player.getInventory().clear();
        player.clearStatusEffects();
        player.setHealth(player.getMaxHealth());
        player.getHungerManager().setFoodLevel(20);
        player.extinguish();
        player.fallDistance = 0;
        player.setVelocity(Vec3d.ZERO);
        player.teleport(lobbyWorld, pos.x, pos.y, pos.z, yaw, 0f);
        player.setSpawnPoint(lobbyWorld.getRegistryKey(), BlockPos.ofFloored(pos), yaw, true, false);
        hold(player, ARRIVAL_HOLD_TICKS);
    }

    /**
     * Oyuncuyu {@code ticks} boyunca yercekimsiz ve hareketsiz tutar (isinlanma sonrasi chunk yuklenirken dusmesin).
     * Sure bitince yercekimi geri gelir.
     */
    public void hold(ServerPlayerEntity player, int ticks) {
        holds.put(player.getUuid(), ticks);
        player.setNoGravity(true);
        player.setVelocity(Vec3d.ZERO);
        player.velocityModified = true;
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, ticks + 10, 6, false, false, false));
    }

    private void processHolds() {
        if (holds.isEmpty()) return;
        var it = holds.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            ServerPlayerEntity p = server.getPlayerManager().getPlayer(e.getKey());
            if (p == null) {
                it.remove();
                continue;
            }
            int left = e.getValue() - 1;
            if (left <= 0) {
                p.setNoGravity(false);
                p.removeStatusEffect(StatusEffects.SLOWNESS);
                p.fallDistance = 0;
                it.remove();
            } else {
                e.setValue(left);
                p.setVelocity(Vec3d.ZERO);
                p.velocityModified = true;
                p.fallDistance = 0;
            }
        }
    }

    private int secondsLeft() {
        return Math.max(0, (ticksLeft + 19) / 20);
    }

    /**
     * Hasar iptal edilmeli mi? Lobide, arenalarda ve tum katilimcilar icin evet (gerekirse minigame ozel
     * mekanigini burada uygular). Bu alanlarin disindaki oyuncular vanilla davranir (ornegin bosluga dusen).
     */
    public boolean blockDamage(ServerPlayerEntity player, DamageSource source, float amount) {
        if (server == null) return false;
        boolean participant = round != null && round.isParticipant(player.getUuid());
        if (participant && state == GameState.RUNNING) {
            try {
                round.game.allowDamage(round, player, source, amount);
            } catch (Exception e) {
                ChristmasParty.LOGGER.error("allowDamage hatası", e);
            }
            return true;
        }
        return participant || LobbyBuilder.isInLobby(player) || MinigameRegistry.anyContains(player);
    }

    /**
     * Esya kullanimi (sag tik). Aktif roundda katilimciysa oyuna iletilir; true donerse vanilla davranis iptal edilir.
     * clicked: tiklanan blok (havaya tiklandiysa null).
     */
    public boolean onUse(ServerPlayerEntity player, net.minecraft.item.ItemStack stack,
                         net.minecraft.util.math.BlockPos clicked) {
        if (server == null || round == null || state != GameState.RUNNING || roundHold > 0) return false;
        if (!round.isParticipant(player.getUuid())) return false;
        try {
            return round.game.onUse(round, player, stack, clicked);
        } catch (Exception e) {
            ChristmasParty.LOGGER.error("onUse hatası", e);
            return false;
        }
    }

    public java.util.List<String[]> gameList() {
        java.util.List<String[]> out = new ArrayList<>();
        for (Minigame g : MinigameRegistry.all()) {
            out.add(new String[]{g.id(), g.displayName()});
        }
        return out;
    }

    public void requestSync() {
        syncRequested = true;
    }

    private void updateBar() {
        if (bar == null) return;
        int online = server == null ? 0 : server.getPlayerManager().getPlayerList().size();
        switch (state) {
            case LOBBY -> {
                bar.setName(Text.literal("Christmas Party - Lobi (" + online + "/" + ChristmasParty.MAX_PLAYERS
                        + ") - /xmas start"));
                bar.setColor(BossBar.Color.RED);
                bar.setPercent(1.0f);
            }
            case COUNTDOWN -> {
                bar.setName(Text.literal(nextGame.displayName() + " başlıyor: " + secondsLeft() + " sn"));
                bar.setColor(BossBar.Color.YELLOW);
                bar.setPercent(clamp(ticksLeft / (float) (COUNTDOWN_SECONDS * 20)));
            }
            case RUNNING -> {
                bar.setName(Text.literal(round.game.displayName() + " - " + secondsLeft() + " sn kaldı"));
                bar.setColor(BossBar.Color.GREEN);
                bar.setPercent(clamp(ticksLeft / (float) round.game.durationTicks()));
            }
            case ENDING -> {
                bar.setName(Text.literal("Round bitti - lobiye dönülüyor"));
                bar.setColor(BossBar.Color.WHITE);
                bar.setPercent(clamp(ticksLeft / (float) (ENDING_SECONDS * 20)));
            }
        }
    }

    private static float clamp(float v) {
        return Math.min(1f, Math.max(0f, v));
    }

    private void broadcastChat(Text text) {
        server.getPlayerManager().broadcast(text, false);
    }

    private void broadcastTitle(Text title, Text subtitle) {
        for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
            p.networkHandler.sendPacket(new TitleFadeS2CPacket(5, 25, 5));
            p.networkHandler.sendPacket(new SubtitleS2CPacket(subtitle));
            p.networkHandler.sendPacket(new TitleS2CPacket(title));
        }
    }

    private void playLobbySound(SoundEvent sound, float pitch) {
        long seed = lobbyWorld.getRandom().nextLong();
        for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
            p.networkHandler.sendPacket(new PlaySoundS2CPacket(RegistryEntry.of(sound), SoundCategory.MASTER,
                    p.getX(), p.getY(), p.getZ(), 1.0f, pitch, seed));
        }
    }

    // ------------------------------------------------------------------ ag senkronu

    private List<Text> buildLines() {
        List<Text> lines = new ArrayList<>();
        switch (state) {
            case RUNNING -> {
                if (round != null) {
                    try {
                        lines.addAll(round.game.scoreboard(round));
                    } catch (Exception e) {
                        ChristmasParty.LOGGER.error("scoreboard hatası", e);
                    }
                }
            }
            case ENDING -> {
                if (round != null) {
                    lines.add(Text.literal("Sonuçlar").formatted(Formatting.GOLD, Formatting.BOLD));
                    List<UUID> pl = round.placements();
                    for (int i = 0; i < pl.size() && i < 8; i++) {
                        String detail = round.game.resultDetail(round, pl.get(i));
                        lines.add(Text.literal((i + 1) + ". " + round.name(pl.get(i))
                                + (detail.isEmpty() ? "" : " " + detail))
                                .formatted(i == 0 ? Formatting.YELLOW : Formatting.GRAY));
                    }
                }
            }
            default -> {
                if (!sessionPoints.isEmpty()) {
                    lines.add(Text.literal("Puan durumu").formatted(Formatting.GOLD, Formatting.BOLD));
                    List<Map.Entry<UUID, Integer>> sorted = new ArrayList<>(sessionPoints.entrySet());
                    sorted.sort(Map.Entry.<UUID, Integer>comparingByValue(Comparator.reverseOrder()));
                    for (int i = 0; i < sorted.size() && i < 8; i++) {
                        Map.Entry<UUID, Integer> e = sorted.get(i);
                        lines.add(Text.literal(sessionNames.getOrDefault(e.getKey(), "?") + ": " + e.getValue())
                                .formatted(Formatting.WHITE));
                    }
                }
            }
        }
        return lines;
    }

    private void broadcastSync() {
        if (server == null) return;
        List<Text> lines = buildLines();
        for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
            sendSync(p, lines);
        }
    }

    private void sendSync(ServerPlayerEntity player, List<Text> lines) {
        if (!ServerPlayNetworking.canSend(player, NetIds.STATE)) {
            return;
        }
        String gameName = round != null ? round.game.displayName() : nextGame != null ? nextGame.displayName() : "";
        boolean isParticipant = round != null ? round.isParticipant(player.getUuid())
                : participants.contains(player.getUuid());

        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeByte(state.ordinal());
        buf.writeByte(server.getPlayerManager().getPlayerList().size());
        buf.writeByte(ChristmasParty.MAX_PLAYERS);
        buf.writeByte(currentParticipantCount());
        buf.writeBoolean(isParticipant);
        buf.writeVarInt(secondsLeft());
        buf.writeString(gameName, 64);
        int n = Math.min(lines.size(), 12);
        buf.writeVarInt(n);
        for (int i = 0; i < n; i++) {
            buf.writeText(lines.get(i));
        }
        ServerPlayNetworking.send(player, NetIds.STATE, buf);
    }
}
