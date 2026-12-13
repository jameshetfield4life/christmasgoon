package dev.christmasparty.client.music;

import dev.christmasparty.client.ClientSettings;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import dev.christmasparty.ChristmasParty;
import dev.christmasparty.network.NetIds;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.sound.SoundCategory;
import net.minecraft.text.Text;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

/**
 * Istemci muzik: sunucudan gelen sarkiyi tamamen indirir (bellekte), sunucunun zaman cizelgesindeki konumdan baslayip
 * calar ve kayma 4 sn'yi gecerse yeniden senkronlar. Ses = kendi seviyemiz x Minecraft ANA ses seviyesi.
 * (Oyun ici "Muzik" kaydirmasi kullanilmaz: vanilla muzigi kapatip bunu acik tutabilmeniz icin.)
 */
public final class ClientMusic {
    private static final long MAX_CACHE = 384L * 1024 * 1024;

    private static final class Assembly {
        final byte[] data;
        int received;

        Assembly(int total) {
            data = new byte[total];
        }

        boolean complete() {
            return received >= data.length;
        }
    }

    // --- sunucu durumu (istemci thread'i)
    private static boolean hasState;
    private static boolean playing;
    private static long curId;
    private static String curName = "";
    private static String curFmt = "";
    private static long durationMs;
    private static long elapsedAtRecv;
    private static long recvNano;
    private static int repeat;
    private static boolean shuffle;

    private static final Map<Long, Assembly> cache = new LinkedHashMap<>();
    private static long nextId;
    private static final AudioPlayer player = new AudioPlayer();
    private static long lastChunkNano;
    private static long lastRequestNano;
    private static int tickCounter;

    // --- sarki listesi (manifest) ve senkron durumu
    private static final Map<Long, Integer> manifest = new LinkedHashMap<>();
    private static boolean syncing;
    private static int syncReady;
    private static int syncTotal;
    private static Set<Long> lastReported = new HashSet<>();
    private static long lastDownloadRequestNano;

    private ClientMusic() {
    }

    public static float gain() {
        if (ClientSettings.musicMuted) return 0f;
        float master = 1f;
        try {
            master = MinecraftClient.getInstance().options.getSoundVolume(SoundCategory.MASTER);
        } catch (RuntimeException ignored) {
        }
        return Math.max(0f, Math.min(1f, ClientSettings.musicVolume * master));
    }

    // ---------------------------------------------------------------- kayit

    public static void init() {
        ClientSettings.load();

        ClientPlayNetworking.registerGlobalReceiver(NetIds.MUSIC_STATE, (client, handler, buf, responseSender) -> {
            int flags = buf.readUnsignedByte();
            int rep = buf.readUnsignedByte();
            buf.readVarInt(); // trackCount
            long id = buf.readLong();
            String name = buf.readString(128);
            buf.readVarInt(); // size
            String fmt = buf.readString(8);
            long dur = buf.readLong();
            long elapsed = buf.readLong();
            long nid = buf.readLong();
            buf.readVarInt();
            buf.readString(8);
            client.execute(() -> {
                hasState = true;
                playing = (flags & 1) != 0;
                shuffle = (flags & 2) != 0;
                repeat = rep;
                curId = id;
                curName = name;
                curFmt = fmt;
                durationMs = dur;
                elapsedAtRecv = elapsed;
                recvNano = System.nanoTime();
                nextId = nid;
                if (lastChunkNano == 0) lastChunkNano = recvNano;
            });
        });

        ClientPlayNetworking.registerGlobalReceiver(NetIds.MUSIC_MANIFEST, (client, handler, buf, responseSender) -> {
            int n = Math.min(buf.readVarInt(), 4096);
            Map<Long, Integer> m = new LinkedHashMap<>();
            for (int i = 0; i < n; i++) {
                long id = buf.readLong();
                int size = buf.readInt();
                m.put(id, size);
            }
            client.execute(() -> {
                manifest.clear();
                manifest.putAll(m);
            });
        });

        ClientPlayNetworking.registerGlobalReceiver(NetIds.MUSIC_SYNC, (client, handler, buf, responseSender) -> {
            boolean s = buf.readBoolean();
            int ready = buf.readVarInt();
            int total = buf.readVarInt();
            client.execute(() -> {
                syncing = s;
                syncReady = ready;
                syncTotal = total;
            });
        });

        ClientPlayNetworking.registerGlobalReceiver(NetIds.MUSIC_CHUNK, (client, handler, buf, responseSender) -> {
            long id = buf.readLong();
            int total = buf.readInt();
            int offset = buf.readInt();
            int len = buf.readVarInt();
            byte[] bytes = new byte[len];
            buf.readBytes(bytes);
            client.execute(() -> onChunk(id, total, offset, bytes));
        });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            try {
                tick();
            } catch (RuntimeException e) {
                ChristmasParty.LOGGER.error("İstemci müzik hatası", e);
            }
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> reset());

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(
                ClientCommandManager.literal("xmusic")
                        .then(ClientCommandManager.literal("volume")
                                .then(ClientCommandManager.argument("yuzde", IntegerArgumentType.integer(0, 100))
                                        .executes(ctx -> {
                                            ClientSettings.musicVolume = IntegerArgumentType.getInteger(ctx, "yuzde") / 100f;
                                            ClientSettings.save();
                                            say(ctx.getSource(), "Müzik sesi: %" + Math.round(ClientSettings.musicVolume * 100));
                                            return 1;
                                        })))
                        .then(ClientCommandManager.literal("mute").executes(ctx -> {
                            ClientSettings.musicMuted = true;
                            ClientSettings.save();
                            say(ctx.getSource(), "Müzik kapatıldı (/xmusic unmute).");
                            return 1;
                        }))
                        .then(ClientCommandManager.literal("unmute").executes(ctx -> {
                            ClientSettings.musicMuted = false;
                            ClientSettings.save();
                            say(ctx.getSource(), "Müzik açıldı.");
                            return 1;
                        }))
                        .then(ClientCommandManager.literal("info").executes(ctx -> {
                            say(ctx.getSource(), info());
                            return 1;
                        }))));
    }

    private static void say(FabricClientCommandSource src, String msg) {
        src.sendFeedback(Text.literal(msg));
    }

    // ---------------------------------------------------------------- mantik

    private static void onChunk(long id, int total, int offset, byte[] bytes) {
        lastChunkNano = System.nanoTime();
        Assembly a = cache.get(id);
        if (a == null) {
            if (offset != 0 || total <= 0 || total > 40 * 1024 * 1024) return;
            a = new Assembly(total);
            cache.put(id, a);
            evict();
        }
        if (offset == a.received && offset + bytes.length <= a.data.length) {
            System.arraycopy(bytes, 0, a.data, offset, bytes.length);
            a.received += bytes.length;
        }
    }

    private static void evict() {
        long sum = 0;
        for (Assembly a : cache.values()) {
            sum += a.data.length;
        }
        var it = cache.entrySet().iterator();
        while (sum > MAX_CACHE && it.hasNext()) {
            var e = it.next();
            if (e.getKey() == curId || e.getKey() == nextId) continue;
            sum -= e.getValue().data.length;
            it.remove();
        }
    }

    private static long expectedPos() {
        return elapsedAtRecv + (System.nanoTime() - recvNano) / 1_000_000L;
    }

    private static void tick() {
        tickCounter++;
        if (tickCounter % 20 == 0) reportHave();
        if (tickCounter % 40 == 0) ensureDownloads();
        if (!hasState) return;
        Assembly a = cache.get(curId);
        boolean want = playing && curId != 0 && !ClientSettings.musicMuted;
        if (!want) {
            player.stop();
            return;
        }
        if (a == null || !a.complete()) {
            player.stop();
            long now = System.nanoTime();
            if (now - lastChunkNano > 5_000_000_000L && now - lastRequestNano > 10_000_000_000L) {
                lastRequestNano = now;
                PacketByteBuf b = PacketByteBufs.create();
                b.writeLong(curId);
                ClientPlayNetworking.send(NetIds.MUSIC_REQUEST, b);
                a = cache.get(curId);
                if (a != null && !a.complete()) {
                    cache.remove(curId);
                }
            }
            return;
        }
        long pos = expectedPos();
        if (pos >= durationMs) {
            return; // sunucunun siradaki sarkiyi bildirmesi beklenir
        }
        boolean sameTrack = player.trackId() == curId;
        if (!player.running() || !sameTrack) {
            boolean doneAlready = (player.endedId == curId && pos >= durationMs - 3000) || player.failedId == curId;
            if (doneAlready && sameTrack) return;
            if (player.failedId == curId) return;
            if (player.endedId == curId && pos >= durationMs - 3000) return;
            player.start(curId, a.data, curFmt, pos);
            return;
        }
        if (tickCounter % 20 == 0 && Math.abs(pos - player.positionMs()) > 4000) {
            player.start(curId, a.data, curFmt, pos);
        }
    }

    /** Tamamen inen sarkilari sunucuya bildirir (degisince). Senkron bitisi buna bakar. */
    private static void reportHave() {
        if (!ClientPlayNetworking.canSend(NetIds.MUSIC_HAVE)) return;
        Set<Long> now = new HashSet<>();
        for (Map.Entry<Long, Assembly> e : cache.entrySet()) {
            if (e.getValue().complete()) now.add(e.getKey());
        }
        if (now.equals(lastReported)) return;
        lastReported = now;
        PacketByteBuf b = PacketByteBufs.create();
        b.writeVarInt(now.size());
        for (long id : now) {
            b.writeLong(id);
        }
        ClientPlayNetworking.send(NetIds.MUSIC_HAVE, b);
    }

    /** Veri akisi durduysa ve listede eksik sarki varsa sunucudan o sarkiyi yeniden ister. */
    private static void ensureDownloads() {
        if (manifest.isEmpty() || !ClientPlayNetworking.canSend(NetIds.MUSIC_REQUEST)) return;
        long now = System.nanoTime();
        if (lastChunkNano != 0 && now - lastChunkNano < 6_000_000_000L) return;
        if (now - lastDownloadRequestNano < 10_000_000_000L) return;
        for (Long id : manifest.keySet()) {
            Assembly a = cache.get(id);
            if (a != null && a.complete()) continue;
            lastDownloadRequestNano = now;
            if (a != null) cache.remove(id);
            PacketByteBuf b = PacketByteBufs.create();
            b.writeLong(id);
            ClientPlayNetworking.send(NetIds.MUSIC_REQUEST, b);
            return;
        }
    }

    private static int completeCount() {
        int n = 0;
        for (Long id : manifest.keySet()) {
            Assembly a = cache.get(id);
            if (a != null && a.complete()) n++;
        }
        return n;
    }

    public static int repeatMode() {
        return repeat;
    }

    public static boolean shuffleOn() {
        return shuffle;
    }

    public static boolean isPlaying() {
        return playing;
    }

    /** B menusunda gosterilen bilgi satirlari. */
    public static List<String> menuInfo() {
        List<String> out = new ArrayList<>();
        if (!manifest.isEmpty()) {
            out.add("Şarkılar: " + completeCount() + "/" + manifest.size() + " indirildi"
                    + (syncing ? " (senkron: " + syncReady + "/" + syncTotal + " oyuncu hazır)" : ""));
        }
        String now = hudLine();
        if (now != null) out.add(now);
        return out;
    }

    public static void reset() {
        player.stop();
        manifest.clear();
        lastReported = new HashSet<>();
        syncing = false;
        cache.clear();
        hasState = false;
        playing = false;
        curId = 0;
        curName = "";
        lastChunkNano = 0;
    }

    /** HUD satiri; sarki yoksa null. */
    public static String hudLine() {
        if (syncing) {
            return "⬇ Müzik indiriliyor: " + completeCount() + "/" + manifest.size() + " şarkı (" + syncReady + "/"
                    + syncTotal + " oyuncu hazır). Herkes bitince müzik başlayacak.";
        }
        if (!hasState || curId == 0 || curName.isEmpty()) return null;
        Assembly a = cache.get(curId);
        String s = (playing ? "♪ " : "⏸ ") + curName;
        if (ClientSettings.musicMuted) s += " (sessiz)";
        if (a != null && !a.complete()) {
            s += " — indiriliyor %" + (int) (100L * a.received / Math.max(1, a.data.length));
        }
        return s;
    }

    private static String info() {
        if (!hasState || curId == 0) return "Şu an müzik yok. Ses: %" + Math.round(ClientSettings.musicVolume * 100) + (ClientSettings.musicMuted ? " (sessiz)" : "");
        return curName + " | ses %" + Math.round(ClientSettings.musicVolume * 100) + (ClientSettings.musicMuted ? " (sessiz)" : "") + " | tekrar: "
                + (repeat == 0 ? "kapalı" : repeat == 1 ? "tek" : "liste") + " | karışık: " + (shuffle ? "açık" : "kapalı")
                + " | Not: oyun ayarlarında 'Müzik' kaydırmasını 0 yaparsan vanilla müzik çalmaz.";
    }
}
