package dev.christmasparty.game;

import net.minecraft.entity.damage.DamageSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;

import java.util.List;
import java.util.UUID;

/**
 * Her minigame bu arayuzu uygular ve {@link MinigameRegistry}'ye kaydedilir; yeni oyun eklemek icin baska yere
 * dokunmak gerekmez. Tum metotlar sunucu thread'inde cagrilir.
 */
public interface Minigame {
    String id();

    String displayName();

    String description();

    int minPlayers();

    int maxPlayers();

    /** Round suresi (tick). */
    int durationTicks();

    /** Sunucu acilisinda bir kez: arenayi uret/dogrula. */
    void prepare(ServerWorld world);

    /** Round basliyor: oyunculari isinla, envanter ver, durumu sifirla. */
    void start(Round round);

    /** Her tick'in BASINDA (varliklar hareket etmeden once) cagrilir; mermi/vurus tespiti icin. */
    default void preTick(Round round) {
    }

    /** Sonuc ekraninda oyuncu adinin yanina yazilacak kisa detay (kill, sure...). */
    default String resultDetail(Round round, UUID player) {
        return "";
    }

    /**
     * Katilimci bir esyayi sag tiklayarak kullandi (clicked = tiklanan blok, havaya ise null). true donerse vanilla
     * eylem iptal edilir. Varsayilan: hicbir sey yapmaz.
     */
    default boolean onUse(Round round, ServerPlayerEntity player, net.minecraft.item.ItemStack stack,
                          net.minecraft.util.math.BlockPos clicked) {
        return false;
    }

    /** Round sirasinda her tick. Bitis icin {@link Round#requestFinish(String)} cagrilir. */
    void tick(Round round);

    /**
     * Round sirasinda katilimciya hasar geldi. Yalnizca ozel mekanik (or. kartopu itmesi) uygulanir;
     * donus degeri true ise vanilla hasar uygulanir (cogu oyun false doner).
     */
    boolean allowDamage(Round round, ServerPlayerEntity victim, DamageSource source, float amount);

    /** Katilimci round sirasinda baglantiyi kesti. */
    void onPlayerLeave(Round round, UUID player);

    /** Round bitince siralama: en iyi oyuncu ilk sirada. Tum katilimcilar dahil olmali. */
    List<UUID> placements(Round round);

    /** HUD skor tablosu satirlari. */
    List<Text> scoreboard(Round round);

    /** Oyuncu bu minigame'in alaninin icinde mi? (yanlis haritaya gitmeyi engellemek icin) */
    boolean contains(ServerPlayerEntity player);

    /** Lobiye donuldu: arenayi sifirla. */
    void end(Round round);
}
