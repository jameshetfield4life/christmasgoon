package dev.christmasparty.admin;

import dev.christmasparty.game.GameManager;
import dev.christmasparty.music.MusicManager;
import dev.christmasparty.network.NetIds;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.List;

/**
 * Yonetici paneli sunucu tarafi. Yetki: izin seviyesi 2 (op) veya LAN ev sahibi. Yetki HER islemde sunucuda
 * yeniden kontrol edilir; istemcinin "yoneticiyim" bayragi yalnizca dugmeleri gostermek icindir.
 */
public final class AdminService {
    private AdminService() {
    }

    public static boolean isAdmin(ServerPlayerEntity p) {
        return p.hasPermissionLevel(2) || p.server.isHost(p.getGameProfile());
    }

    public static void sendFlag(ServerPlayerEntity p) {
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeBoolean(isAdmin(p));
        ServerPlayNetworking.send(p, NetIds.ADMIN_FLAG, buf);
    }

    public static void sendInfo(ServerPlayerEntity p) {
        if (!isAdmin(p)) return;
        PacketByteBuf buf = PacketByteBufs.create();
        List<String[]> games = GameManager.get().gameList();
        buf.writeVarInt(games.size());
        for (String[] g : games) {
            buf.writeString(g[0], 64);
            buf.writeString(g[1], 64);
        }
        List<String> tracks = MusicManager.get().trackNames();
        int n = Math.min(tracks.size(), 200);
        buf.writeVarInt(n);
        for (int i = 0; i < n; i++) {
            buf.writeString(tracks.get(i), 64);
        }
        ServerPlayNetworking.send(p, NetIds.ADMIN_INFO, buf);
    }

    public static void handle(ServerPlayerEntity p, String action, String arg) {
        if (!isAdmin(p)) {
            p.sendMessage(Text.literal("Bu işlem için yetkin yok.").formatted(Formatting.RED), false);
            return;
        }
        GameManager gm = GameManager.get();
        MusicManager m = MusicManager.get();
        String msg;
        boolean ok = true;
        switch (action) {
            case "game.start" -> {
                var r = gm.start(false, arg.isEmpty() ? null : arg);
                msg = r.message();
                ok = r.ok();
            }
            case "game.startforce" -> {
                var r = gm.start(true, null);
                msg = r.message();
                ok = r.ok();
            }
            case "game.play" -> {
                // Belirli oyunla baslat; tek oyuncu varsa minimum sinirini otomatik gevset.
                boolean solo = p.server.getPlayerManager().getPlayerList().size() < 2;
                var r = gm.start(solo, arg);
                msg = r.message();
                ok = r.ok();
            }
            case "game.stop" -> {
                var r = gm.stop();
                msg = r.message();
                ok = r.ok();
            }
            case "music.skip" -> msg = m.skip();
            case "music.prev" -> msg = m.previous();
            case "music.pause" -> msg = m.pause();
            case "music.resume" -> msg = m.resume();
            case "music.stop" -> msg = m.stop();
            case "music.sync" -> msg = m.startSync();
            case "music.synccancel" -> msg = m.cancelSync();
            case "music.reload" -> {
                msg = m.reload();
            }
            case "music.repeat" -> msg = switch (arg) {
                case "off" -> m.setRepeat(MusicManager.Repeat.OFF);
                case "one" -> m.setRepeat(MusicManager.Repeat.ONE);
                default -> m.setRepeat(MusicManager.Repeat.ALL);
            };
            case "music.shuffle" -> msg = m.setShuffle(arg.equals("on"));
            case "music.play" -> msg = m.play(arg);
            default -> {
                msg = "Bilinmeyen işlem: " + action;
                ok = false;
            }
        }
        p.sendMessage(Text.literal(msg).formatted(ok ? Formatting.LIGHT_PURPLE : Formatting.RED), false);
    }
}
