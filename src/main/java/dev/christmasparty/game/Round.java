package dev.christmasparty.game;

import net.minecraft.network.packet.s2c.play.SubtitleS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleFadeS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleS2CPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Calisan tek bir round'un baglami: katilimcilar, gecen sure, bitis istegi ve siralama. */
public final class Round {
    public final MinecraftServer server;
    public final ServerWorld world;
    public final Minigame game;
    /** Round basladigindan beri gecen tick. */
    public int ticks;

    private final List<UUID> participants = new ArrayList<>();
    private final Map<UUID, String> names = new HashMap<>();
    private List<UUID> placements = List.of();
    private boolean finishRequested;
    private String finishReason = "";

    public Round(MinecraftServer server, ServerWorld world, Minigame game, List<ServerPlayerEntity> players) {
        this.server = server;
        this.world = world;
        this.game = game;
        for (ServerPlayerEntity p : players) {
            participants.add(p.getUuid());
            names.put(p.getUuid(), p.getName().getString());
        }
    }

    public List<UUID> participants() {
        return participants;
    }

    public boolean isParticipant(UUID id) {
        return participants.contains(id);
    }

    public String name(UUID id) {
        return names.getOrDefault(id, "?");
    }

    /** Cevrimdisi ise null. */
    public ServerPlayerEntity player(UUID id) {
        return server.getPlayerManager().getPlayer(id);
    }

    public List<ServerPlayerEntity> onlinePlayers() {
        List<ServerPlayerEntity> list = new ArrayList<>();
        for (UUID id : participants) {
            ServerPlayerEntity p = player(id);
            if (p != null) {
                list.add(p);
            }
        }
        return list;
    }

    public void requestFinish(String reason) {
        if (!finishRequested) {
            finishRequested = true;
            finishReason = reason;
        }
    }

    public boolean finishRequested() {
        return finishRequested;
    }

    public String finishReason() {
        return finishReason;
    }

    public void setPlacements(List<UUID> placements) {
        this.placements = List.copyOf(placements);
    }

    public List<UUID> placements() {
        return placements;
    }

    // ---- yardimcilar (oyunlar kullanir)

    public void broadcast(Text text) {
        server.getPlayerManager().broadcast(text, false);
    }

    public void sendTitle(ServerPlayerEntity player, Text title, Text subtitle) {
        player.networkHandler.sendPacket(new TitleFadeS2CPacket(5, 30, 10));
        player.networkHandler.sendPacket(new SubtitleS2CPacket(subtitle));
        player.networkHandler.sendPacket(new TitleS2CPacket(title));
    }

    /** HUD'in hemen guncellenmesini ister (or. eleme sonrasi). */
    public void requestSync() {
        GameManager.get().requestSync();
    }
}
