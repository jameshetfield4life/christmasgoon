package dev.christmasparty.game;

import dev.christmasparty.ChristmasParty;
import dev.christmasparty.lobby.LobbyBuilder;
import dev.christmasparty.network.NetIds;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.boss.BossBar;
import net.minecraft.entity.boss.ServerBossBar;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.packet.s2c.play.SubtitleS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleFadeS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleS2CPacket;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.world.GameRules;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Sunucu tarafli (server-authoritative) oyun yoneticisi. Tum durum gecisleri burada, sunucu thread'inde olur.
 * Build 1'de gercek minigame yoktur: round altyapisi (geri sayim, teleport, sure, bitis, lobiye donus)
 * "Altyapi Test Round'u" ile dogrulanir.
 */
public final class GameManager {
    public static final int COUNTDOWN_SECONDS = 10;
    public static final int ROUND_SECONDS = 45;
    public static final int ENDING_SECONDS = 6;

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
    private int minPlayers = ChristmasParty.MIN_PLAYERS;
    private String roundName = "";
    private final Set<UUID> participants = new LinkedHashSet<>();

    private GameManager() {
    }

    // ------------------------------------------------------------------ yasam dongusu

    public void onServerStarted(MinecraftServer server) {
        this.server = server;
        this.state = GameState.LOBBY;
        this.ticksLeft = 0;
        this.tickCounter = 0;
        this.roundNumber = 0;
        this.roundName = "";
        this.participants.clear();
        this.lobbyWorld = server.getOverworld();
        this.bar = new ServerBossBar(Text.literal("Christmas Party"), BossBar.Color.RED, BossBar.Style.PROGRESS);
        // Lobi surekli gece: gunduz dongusu ve mob spawn kapatilir (kaldirmak icin /gamerule ile geri acilir).
        server.getGameRules().get(GameRules.DO_DAYLIGHT_CYCLE).set(false, server);
        server.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(false, server);
        lobbyWorld.setTimeOfDay(18000);
        try {
            LobbyBuilder.ensureBuilt(lobbyWorld);
        } catch (Exception e) {
            ChristmasParty.LOGGER.error("Lobi uretilemedi", e);
        }
    }

    public void onServerStopping(MinecraftServer server) {
        if (bar != null) {
            bar.clearPlayers();
        }
        participants.clear();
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
        sendToLobby(player, server.getPlayerManager().getPlayerList().indexOf(player));

        if (state == GameState.LOBBY) {
            player.sendMessage(Text.literal("Christmas Party lobisine hos geldin! Baslatmak icin /xmas start")
                    .formatted(Formatting.GREEN), false);
        } else {
            player.sendMessage(Text.literal("Bir round devam ediyor, bitmesini bekle. Sonraki round'a dahil olacaksin.")
                    .formatted(Formatting.YELLOW), false);
        }
        broadcastSync();
        updateBar();
    }

    public void onDisconnect(ServerPlayerEntity player) {
        if (server == null) return;

        participants.remove(player.getUuid());
        bar.removePlayer(player);

        if (state == GameState.COUNTDOWN && participants.size() < minPlayers) {
            abortCountdown("Yeterli oyuncu kalmadi, geri sayim iptal edildi.");
        } else if (state == GameState.RUNNING && participants.size() < minPlayers) {
            endRound("Yeterli oyuncu kalmadi");
        }

        // Oyuncu listesinden cikarilmasi bu olaydan sonra gerceklestigi icin senkronu bir sonraki isleme birak.
        server.execute(() -> {
            broadcastSync();
            updateBar();
        });
    }

    // ------------------------------------------------------------------ komutlar

    public Result start(boolean force) {
        if (server == null) return Result.fail("Sunucu hazir degil.");
        if (state != GameState.LOBBY) {
            return Result.fail("Zaten bir geri sayim veya round var (" + state.displayName() + ").");
        }
        List<ServerPlayerEntity> players = server.getPlayerManager().getPlayerList();
        if (!force && players.size() < ChristmasParty.MIN_PLAYERS) {
            return Result.fail("En az " + ChristmasParty.MIN_PLAYERS + " oyuncu gerekli (" + players.size() + "/"
                    + ChristmasParty.MIN_PLAYERS + "). Tek basina denemek icin: /xmas start force");
        }
        minPlayers = force ? 1 : ChristmasParty.MIN_PLAYERS;
        participants.clear();
        for (ServerPlayerEntity p : players) {
            participants.add(p.getUuid());
        }
        roundNumber++;
        roundName = "Altyapi Test Round'u #" + roundNumber;
        state = GameState.COUNTDOWN;
        ticksLeft = COUNTDOWN_SECONDS * 20;
        broadcastChat(Text.literal("Round " + COUNTDOWN_SECONDS + " saniye icinde basliyor! (" + participants.size()
                + " oyuncu)").formatted(Formatting.GOLD));
        broadcastSync();
        updateBar();
        return Result.ok("Geri sayim basladi.");
    }

    public Result stop() {
        if (server == null) return Result.fail("Sunucu hazir degil.");
        if (state == GameState.COUNTDOWN) {
            abortCountdown("Geri sayim iptal edildi.");
            return Result.ok("Geri sayim iptal edildi.");
        }
        if (state == GameState.RUNNING) {
            endRound("Round komutla bitirildi");
            return Result.ok("Round bitirildi.");
        }
        return Result.fail("Durdurulacak bir geri sayim veya round yok.");
    }

    public String status() {
        int online = server == null ? 0 : server.getPlayerManager().getPlayerList().size();
        String s = "Durum: " + state.displayName() + " | Oyuncu: " + online + "/" + ChristmasParty.MAX_PLAYERS;
        if (state != GameState.LOBBY) {
            s += " | Katilimci: " + participants.size() + " | Kalan: " + secondsLeft() + "s | " + roundName;
        }
        return s;
    }

    /** /xmas lobby: oyuncuyu lobiye alir. Aktif round'daki katilimcilar icin engellenir. */
    public Result returnPlayerToLobby(ServerPlayerEntity player) {
        if (server == null) return Result.fail("Sunucu hazir degil.");
        if (participants.contains(player.getUuid()) && state != GameState.LOBBY) {
            return Result.fail("Round sirasinda lobiye donemezsin.");
        }
        sendToLobby(player, server.getPlayerManager().getPlayerList().indexOf(player));
        return Result.ok("Lobiye isinlandin.");
    }

    // ------------------------------------------------------------------ tick

    public void tick() {
        if (server == null || lobbyWorld == null) return;
        tickCounter++;

        switch (state) {
            case COUNTDOWN -> tickCountdown();
            case RUNNING -> {
                ticksLeft--;
                if (ticksLeft <= 0) {
                    endRound("Sure doldu");
                }
            }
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
    }

    private void tickCountdown() {
        ticksLeft--;
        if (ticksLeft > 0 && ticksLeft % 20 == 0) {
            int s = ticksLeft / 20;
            if (s <= 5) {
                broadcastTitle(Text.literal(String.valueOf(s)).formatted(Formatting.GOLD, Formatting.BOLD),
                        Text.literal("Hazir ol!").formatted(Formatting.YELLOW));
                playLobbySound(SoundEvents.BLOCK_NOTE_BLOCK_HAT.value(), 1.0f);
            }
        }
        if (ticksLeft <= 0) {
            beginRound();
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
        // Kar yagisi ve agac tepesinde parlama. Parcacik paketleri yalnizca yakin oyunculara gider.
        for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
            if (!LobbyBuilder.isInLobby(p)) continue;
            lobbyWorld.spawnParticles(ParticleTypes.SNOWFLAKE, p.getX(), p.getY() + 5, p.getZ(), 20, 7, 2, 7, 0.02);
        }
        lobbyWorld.spawnParticles(ParticleTypes.END_ROD,
                LobbyBuilder.CENTER.getX() + 0.5, LobbyBuilder.FLOOR_Y + 17, LobbyBuilder.CENTER.getZ() + 0.5,
                3, 0.3, 0.3, 0.3, 0.01);
    }

    private void guardPlayers() {
        for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
            boolean inLobby = LobbyBuilder.isInLobby(p);
            // Lobi alani icinde bosluga dusen herkesi kurtar.
            if (inLobby && p.getY() < LobbyBuilder.FLOOR_Y - 3) {
                sendToLobby(p, server.getPlayerManager().getPlayerList().indexOf(p));
                continue;
            }
            // Round katilimcilari yanlis yere gitmesin.
            if (!inLobby && participants.contains(p.getUuid()) && state != GameState.LOBBY) {
                sendToLobby(p, server.getPlayerManager().getPlayerList().indexOf(p));
            }
        }
    }

    // ------------------------------------------------------------------ durum gecisleri

    private void beginRound() {
        state = GameState.RUNNING;
        ticksLeft = ROUND_SECONDS * 20;

        int i = 0;
        for (ServerPlayerEntity p : participantPlayers()) {
            sendToLobby(p, i++);
        }
        broadcastTitle(Text.literal("BASLA!").formatted(Formatting.GREEN, Formatting.BOLD),
                Text.literal(roundName).formatted(Formatting.YELLOW));
        playLobbySound(SoundEvents.ENTITY_PLAYER_LEVELUP, 1.0f);
        broadcastChat(Text.literal("Build 1: bu round yalnizca altyapi testidir (oyun mekanigi yok). "
                + ROUND_SECONDS + " sn sonra veya /xmas stop ile biter.").formatted(Formatting.GRAY));
        broadcastSync();
        updateBar();
    }

    private void endRound(String reason) {
        state = GameState.ENDING;
        ticksLeft = ENDING_SECONDS * 20;
        broadcastTitle(Text.literal("Round bitti").formatted(Formatting.RED, Formatting.BOLD),
                Text.literal(reason).formatted(Formatting.YELLOW));
        playLobbySound(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1.0f);
        broadcastChat(Text.literal("--- " + roundName + " sonuc ---").formatted(Formatting.GOLD));
        broadcastChat(Text.literal("Sebep: " + reason + " | Katilimci: " + participants.size())
                .formatted(Formatting.YELLOW));
        broadcastChat(Text.literal("Kazanan: yok (Build 1'de skor/mekanik yok). " + ENDING_SECONDS
                + " sn sonra lobiye donuluyor.").formatted(Formatting.GRAY));
        broadcastSync();
        updateBar();
    }

    private void returnToLobby() {
        int i = 0;
        for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
            sendToLobby(p, i++);
        }
        participants.clear();
        state = GameState.LOBBY;
        ticksLeft = 0;
        roundName = "";
        broadcastChat(Text.literal("Lobidesiniz. Yeni round icin /xmas start").formatted(Formatting.GREEN));
        broadcastSync();
        updateBar();
    }

    private void abortCountdown(String message) {
        participants.clear();
        state = GameState.LOBBY;
        ticksLeft = 0;
        roundName = "";
        broadcastChat(Text.literal(message).formatted(Formatting.RED));
        broadcastSync();
        updateBar();
    }

    // ------------------------------------------------------------------ yardimcilar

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
        player.teleport(lobbyWorld, pos.x, pos.y, pos.z, yaw, 0f);
        player.setSpawnPoint(lobbyWorld.getRegistryKey(), net.minecraft.util.math.BlockPos.ofFloored(pos), yaw, true, false);
    }

    private List<ServerPlayerEntity> participantPlayers() {
        return server.getPlayerManager().getPlayerList().stream()
                .filter(p -> participants.contains(p.getUuid()))
                .toList();
    }

    private int secondsLeft() {
        return Math.max(0, (ticksLeft + 19) / 20);
    }

    /** Lobi alanindaki oyuncularin hasar almasini engeller. */
    public boolean shouldBlockDamage(ServerPlayerEntity player) {
        return server != null && LobbyBuilder.isInLobby(player);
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
                bar.setName(Text.literal("Round basliyor: " + secondsLeft() + " sn"));
                bar.setColor(BossBar.Color.YELLOW);
                bar.setPercent(Math.min(1f, Math.max(0f, ticksLeft / (float) (COUNTDOWN_SECONDS * 20))));
            }
            case RUNNING -> {
                bar.setName(Text.literal(roundName + " - " + secondsLeft() + " sn kaldi"));
                bar.setColor(BossBar.Color.GREEN);
                bar.setPercent(Math.min(1f, Math.max(0f, ticksLeft / (float) (ROUND_SECONDS * 20))));
            }
            case ENDING -> {
                bar.setName(Text.literal("Round bitti - lobiye donuluyor"));
                bar.setColor(BossBar.Color.WHITE);
                bar.setPercent(Math.min(1f, Math.max(0f, ticksLeft / (float) (ENDING_SECONDS * 20))));
            }
        }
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
        // Herkes lobide oldugu icin dunya sesi yeterlidir; hacim 2 ile menzil ~32 blok.
        lobbyWorld.playSound(null, LobbyBuilder.CENTER.up(2), sound, SoundCategory.MASTER, 2.0f, pitch);
    }

    // ------------------------------------------------------------------ ag senkronu

    private void broadcastSync() {
        if (server == null) return;
        for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
            sendSync(p);
        }
    }

    private void sendSync(ServerPlayerEntity player) {
        if (!ServerPlayNetworking.canSend(player, NetIds.STATE)) {
            return; // Modsuz (vanilla) istemci: boss bar ve title yeterli.
        }
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeByte(state.ordinal());
        buf.writeByte(server.getPlayerManager().getPlayerList().size());
        buf.writeByte(ChristmasParty.MAX_PLAYERS);
        buf.writeByte(participants.size());
        buf.writeBoolean(participants.contains(player.getUuid()));
        buf.writeVarInt(secondsLeft());
        buf.writeString(roundName, 64);
        ServerPlayNetworking.send(player, NetIds.STATE, buf);
    }
}
