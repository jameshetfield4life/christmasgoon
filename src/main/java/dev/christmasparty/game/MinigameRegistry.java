package dev.christmasparty.game;

import dev.christmasparty.minigame.ChristmasSpleef;
import dev.christmasparty.minigame.SnowballFight;
import dev.christmasparty.minigame.hideseek.ChristmasHideSeek;
import dev.christmasparty.minigame.parkour.SantasParkour;
import net.minecraft.server.network.ServerPlayerEntity;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Kayitli minigame'ler. Yeni oyun: {@code register(new YeniOyun())} satiri eklemek yeterlidir. */
public final class MinigameRegistry {
    private static final Map<String, Minigame> GAMES = new LinkedHashMap<>();

    static {
        register(new SnowballFight());
        register(new ChristmasSpleef());
        register(new SantasParkour());
        register(new ChristmasHideSeek());
    }

    private MinigameRegistry() {
    }

    public static void register(Minigame game) {
        GAMES.put(game.id(), game);
    }

    public static Collection<Minigame> all() {
        return GAMES.values();
    }

    public static Minigame get(String id) {
        return GAMES.get(id);
    }

    /** Oyuncu sayisina uygun oyunlarin id'leri. minOverride, minimum oyuncu esigini dusurmek icindir (test). */
    public static List<String> eligibleIds(int players, int minOverride) {
        List<String> ids = new ArrayList<>();
        for (Minigame g : GAMES.values()) {
            if (players >= Math.min(g.minPlayers(), minOverride) && players <= g.maxPlayers()) {
                ids.add(g.id());
            }
        }
        return ids;
    }

    public static boolean anyContains(ServerPlayerEntity player) {
        for (Minigame g : GAMES.values()) {
            if (g.contains(player)) {
                return true;
            }
        }
        return false;
    }
}
