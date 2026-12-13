package dev.christmasparty.music;

import dev.christmasparty.ChristmasParty;
import dev.christmasparty.network.NetIds;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Sunucu tarafi muzik: config/christmasparty/music klasorundeki MP3/OGG dosyalari tek bir ortak zaman cizelgesinde
 * calinir (herkes ayni saniyede). Sunucu yalnizca durumu (sarki, gecen sure) ve dosya baytlarini yollar; ses
 * istemcide cozulur ve calinir. Gecen sure yalnizca cevrimici oyuncu varken ilerler.
 */
public final class MusicManager {
    public enum Repeat {
        OFF("kapalı"), ONE("tek şarkı"), ALL("tüm liste");

        public final String label;

        Repeat(String label) {
            this.label = label;
        }
    }

    private static final MusicManager INSTANCE = new MusicManager();
    private static final long MAX_FILE = 30L * 1024 * 1024;
    private static final int URGENT_PER_TICK = 12 * 1024;
    private static final int BACKGROUND_PER_TICK = 6 * 1024;
    private static final int SYNC_PER_TICK = 48 * 1024;
    private static final long SYNC_WARN_BYTES = 300L * 1024 * 1024;

    public static MusicManager get() {
        return INSTANCE;
    }

    private MinecraftServer server;
    private Path dir;
    private final ExecutorService scanner = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "christmasparty-music-scan");
        t.setDaemon(true);
        return t;
    });
    private final Map<Long, Track> probed = new ConcurrentHashMap<>();
    private volatile List<Track> scanResult;
    private volatile List<String> skipped = List.of();
    private volatile boolean scanBusy;

    private List<Track> tracks = List.of();
    private Track current;
    private Track upcoming;
    private long elapsedMs;
    private long lastNano;
    private boolean paused;
    private boolean stopped;
    private Repeat repeat = Repeat.ALL;
    private boolean shuffle;
    private boolean dirty = true;
    private int tickCount;
    private final Random rng = new Random();
    private final Map<UUID, Map<Long, Integer>> sent = new HashMap<>();
    /** Op "senkron" baslatti: herkes TUM sarkilari indirene kadar muzik bekler, sonra ilk sarkidan baslar. */
    private boolean syncing;
    private boolean manifestDirty = true;
    private boolean syncDirty;
    /** Istemcilerin bildirdigi tamamen indirilmis sarki id'leri. */
    private final Map<UUID, Set<Long>> have = new HashMap<>();
    private final LinkedHashMap<Long, byte[]> dataCache = new LinkedHashMap<>(8, 0.75f, true);

    private MusicManager() {
    }

    // ---------------------------------------------------------------- yasam dongusu

    public void onServerStarted(MinecraftServer s) {
        server = s;
        dir = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("christmasparty").resolve("music");
        try {
            Files.createDirectories(dir);
            Path readme = dir.resolve("OKU-BENI.txt");
            if (!Files.exists(readme)) {
                Files.writeString(readme, "Christmas Party müzik klasörü\n\n"
                        + "Buraya .mp3 veya .ogg (Vorbis) dosyaları at. Sunucu birkaç saniyede bir klasörü tarar;\n"
                        + "yeni şarkılar otomatik listeye girer (veya oyunda /xmas music reload).\n"
                        + "Şarkılar sırayla ve herkes aynı anda duyacak şekilde çalınır. Dosya başına en fazla 30 MB.\n"
                        + "Opus kodlu .ogg ve diğer formatlar desteklenmez (MP3'e veya OGG Vorbis'e çevir).\n"
                        + "Komutlar (op): /xmas music now|list|skip|previous|pause|resume|stop|play <no veya isim>|"
                        + "repeat off|one|all|shuffle on|off|reload\n");
            }
        } catch (IOException e) {
            ChristmasParty.LOGGER.error("Müzik klasörü oluşturulamadı", e);
        }
        lastNano = System.nanoTime();
        requestScan();
    }

    public void onServerStopping() {
        server = null;
        sent.clear();
        dataCache.clear();
    }

    public void onDisconnect(ServerPlayerEntity p) {
        sent.remove(p.getUuid());
        have.remove(p.getUuid());
    }

    public void onJoin() {
        dirty = true;
        manifestDirty = true;
        syncDirty = true;
    }

    /** Istemci, tamamen indirdigi sarkilari bildirdi (sunucu thread'inde cagrilir). */
    public void onHave(ServerPlayerEntity p, Set<Long> ids) {
        have.put(p.getUuid(), ids);
    }

    /** Istemci "bu sarkiyi tekrar gonder" dedi. */
    public void onRequest(ServerPlayerEntity p, long trackId) {
        Map<Long, Integer> m = sent.get(p.getUuid());
        if (m != null) {
            m.put(trackId, 0);
        }
    }

    public void tick() {
        if (server == null) return;
        long now = System.nanoTime();
        long dt = (now - lastNano) / 1_000_000L;
        lastNano = now;
        if (dt > 1000 || dt < 0) dt = 50;
        tickCount++;

        List<Track> res = scanResult;
        if (res != null) {
            scanResult = null;
            applyScan(res);
        }
        if (tickCount % 400 == 0) requestScan();

        List<ServerPlayerEntity> players = server.getPlayerManager().getPlayerList();
        if (current != null && !paused && !stopped && !players.isEmpty()) {
            elapsedMs += dt;
            if (elapsedMs >= current.durationMs()) {
                advanceNatural();
            }
        }
        if (players.isEmpty()) return;

        if (manifestDirty) {
            manifestDirty = false;
            for (ServerPlayerEntity p : players) {
                ServerPlayNetworking.send(p, NetIds.MUSIC_MANIFEST, manifestBuf());
            }
        }
        if (syncDirty) {
            syncDirty = false;
            for (ServerPlayerEntity p : players) {
                ServerPlayNetworking.send(p, NetIds.MUSIC_SYNC, syncBuf(0, players.size()));
            }
        }
        if (dirty || tickCount % 100 == 0) {
            dirty = false;
            for (ServerPlayerEntity p : players) {
                ServerPlayNetworking.send(p, NetIds.MUSIC_STATE, stateBuf());
            }
        }
        if (syncing) {
            tickSync(players);
            return;
        }
        Track c = stopped ? null : current;
        if (c == null) return;
        for (ServerPlayerEntity p : players) {
            Map<Long, Integer> m = sent.computeIfAbsent(p.getUuid(), k -> new HashMap<>());
            push(p, m, c, URGENT_PER_TICK);
            if (m.getOrDefault(c.id(), 0) >= c.size()) {
                pushBackground(p, m, c);
            }
        }
    }

    /** Calan sarki indikten sonra siradaki (calma sirasina gore) eksik sarkiyi arka planda indirir. */
    private void pushBackground(ServerPlayerEntity p, Map<Long, Integer> m, Track c) {
        int n = tracks.size();
        if (n < 2) return;
        int start = Math.max(0, indexOf(c));
        for (int k = 1; k < n; k++) {
            Track t = tracks.get((start + k) % n);
            if (m.getOrDefault(t.id(), 0) < t.size()) {
                push(p, m, t, BACKGROUND_PER_TICK);
                return;
            }
        }
    }

    private void tickSync(List<ServerPlayerEntity> players) {
        boolean allReady = true;
        int ready = 0;
        for (ServerPlayerEntity p : players) {
            Map<Long, Integer> m = sent.computeIfAbsent(p.getUuid(), k -> new HashMap<>());
            int budget = SYNC_PER_TICK;
            for (Track t : tracks) {
                if (budget <= 0) break;
                int before = m.getOrDefault(t.id(), 0);
                if (before >= t.size()) continue;
                push(p, m, t, budget);
                int after = m.getOrDefault(t.id(), 0);
                budget -= Math.max(1, after - before);
            }
            if (hasAll(p)) {
                ready++;
            } else {
                allReady = false;
            }
        }
        if (tickCount % 20 == 0) {
            for (ServerPlayerEntity p : players) {
                ServerPlayNetworking.send(p, NetIds.MUSIC_SYNC, syncBuf(ready, players.size()));
            }
        }
        if (allReady) {
            finishSync();
        }
    }

    private boolean hasAll(ServerPlayerEntity p) {
        Set<Long> h = have.get(p.getUuid());
        if (h == null) return tracks.isEmpty();
        for (Track t : tracks) {
            if (!h.contains(t.id())) return false;
        }
        return true;
    }

    private void finishSync() {
        syncing = false;
        syncDirty = true;
        if (tracks.isEmpty()) {
            paused = false;
        } else {
            setCurrent(tracks.get(0));
        }
        server.getPlayerManager().broadcast(Text.literal("Müzik hazır: herkes tüm şarkıları indirdi, müzik başlıyor!")
                .formatted(Formatting.GREEN), false);
    }

    private PacketByteBuf manifestBuf() {
        PacketByteBuf buf = PacketByteBufs.create();
        List<Track> list = tracks;
        buf.writeVarInt(list.size());
        for (Track t : list) {
            buf.writeLong(t.id());
            buf.writeInt((int) t.size());
        }
        return buf;
    }

    private PacketByteBuf syncBuf(int ready, int total) {
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeBoolean(syncing);
        buf.writeVarInt(ready);
        buf.writeVarInt(total);
        return buf;
    }

    private void push(ServerPlayerEntity p, Map<Long, Integer> m, Track t, int budget) {
        int off = m.getOrDefault(t.id(), 0);
        if (off >= t.size()) return;
        byte[] data = data(t);
        if (data == null) return;
        int len = Math.min(budget, data.length - off);
        if (len <= 0) return;
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeLong(t.id());
        buf.writeInt(data.length);
        buf.writeInt(off);
        buf.writeVarInt(len);
        buf.writeBytes(data, off, len);
        ServerPlayNetworking.send(p, NetIds.MUSIC_CHUNK, buf);
        m.put(t.id(), off + len);
    }

    private byte[] data(Track t) {
        byte[] d = dataCache.get(t.id());
        if (d != null) return d;
        try {
            d = Files.readAllBytes(t.path());
        } catch (IOException e) {
            return null;
        }
        dataCache.put(t.id(), d);
        while (dataCache.size() > 4) {
            Long first = dataCache.keySet().iterator().next();
            dataCache.remove(first);
        }
        return d;
    }

    private PacketByteBuf stateBuf() {
        PacketByteBuf buf = PacketByteBufs.create();
        boolean playing = current != null && !paused && !stopped;
        Track c = stopped ? null : current;
        Track u = stopped ? null : upcoming;
        buf.writeByte((playing ? 1 : 0) | (shuffle ? 2 : 0));
        buf.writeByte(repeat.ordinal());
        buf.writeVarInt(tracks.size());
        buf.writeLong(c == null ? 0 : c.id());
        buf.writeString(c == null ? "" : c.shortName());
        buf.writeVarInt(c == null ? 0 : (int) c.size());
        buf.writeString(c == null ? "" : c.format());
        buf.writeLong(c == null ? 0 : c.durationMs());
        buf.writeLong(elapsedMs);
        buf.writeLong(u == null ? 0 : u.id());
        buf.writeVarInt(u == null ? 0 : (int) u.size());
        buf.writeString(u == null ? "" : u.format());
        return buf;
    }

    // ---------------------------------------------------------------- tarama

    public void requestScan() {
        if (scanBusy || dir == null) return;
        scanBusy = true;
        scanner.submit(() -> {
            try {
                scanResult = scan();
            } catch (Throwable t) {
                ChristmasParty.LOGGER.error("Müzik taraması başarısız", t);
            } finally {
                scanBusy = false;
            }
        });
    }

    private List<Track> scan() throws IOException {
        List<Track> list = new ArrayList<>();
        List<String> skip = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
            for (Path p : ds) {
                if (!Files.isRegularFile(p)) continue;
                String fn = p.getFileName().toString();
                String lower = fn.toLowerCase(Locale.ROOT);
                if (lower.equals("oku-beni.txt")) continue;
                String fmt = lower.endsWith(".mp3") ? "mp3" : lower.endsWith(".ogg") ? "ogg" : null;
                if (fmt == null) {
                    skip.add(fn + " (desteklenmeyen biçim)");
                    continue;
                }
                long size = Files.size(p);
                if (size > MAX_FILE || size < 1024) {
                    skip.add(fn + (size > MAX_FILE ? " (30 MB'tan büyük)" : " (çok küçük)"));
                    continue;
                }
                String name = fn.substring(0, fn.length() - 4);
                long id = ((name.hashCode() * 31L + size) * 31L + Files.getLastModifiedTime(p).toMillis()) | 1L;
                Track t = probed.get(id);
                if (t == null) {
                    long dur = TrackProbe.durationMs(p, fmt);
                    if (dur < 1000) {
                        skip.add(fn + " (okunamadı/desteklenmeyen kodlama)");
                        continue;
                    }
                    t = new Track(id, name, p, fmt, size, dur);
                    probed.put(id, t);
                }
                list.add(t);
            }
        }
        list.sort(Comparator.comparing(t -> t.name().toLowerCase(Locale.ROOT)));
        skipped = skip;
        return list;
    }

    private void applyScan(List<Track> res) {
        boolean same = res.size() == tracks.size();
        if (same) {
            for (int i = 0; i < res.size(); i++) {
                if (res.get(i).id() != tracks.get(i).id()) {
                    same = false;
                    break;
                }
            }
        }
        if (same) return;
        tracks = res;
        manifestDirty = true;
        ChristmasParty.LOGGER.info("Müzik listesi: {} şarkı", tracks.size());
        if (current != null && !contains(current)) {
            current = null;
            upcoming = null;
        }
        if (current == null && !tracks.isEmpty() && !stopped) {
            setCurrent(tracks.get(0));
        } else {
            computeUpcoming();
            dirty = true;
        }
    }

    private boolean contains(Track t) {
        for (Track x : tracks) {
            if (x.id() == t.id()) return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- calma mantigi

    private int indexOf(Track t) {
        for (int i = 0; i < tracks.size(); i++) {
            if (tracks.get(i).id() == t.id()) return i;
        }
        return -1;
    }

    private Track orderNext(Track from) {
        if (tracks.isEmpty()) return null;
        int i = from == null ? -1 : indexOf(from);
        return tracks.get((i + 1) % tracks.size());
    }

    private void computeUpcoming() {
        if (tracks.isEmpty() || current == null) {
            upcoming = null;
        } else if (repeat == Repeat.ONE) {
            upcoming = current;
        } else if (shuffle) {
            if (tracks.size() == 1) {
                upcoming = repeat == Repeat.ALL ? current : null;
            } else {
                Track t;
                do {
                    t = tracks.get(rng.nextInt(tracks.size()));
                } while (t.id() == current.id());
                upcoming = t;
            }
        } else {
            int i = indexOf(current);
            if (i + 1 < tracks.size()) {
                upcoming = tracks.get(i + 1);
            } else {
                upcoming = repeat == Repeat.ALL ? tracks.get(0) : null;
            }
        }
    }

    private void setCurrent(Track t) {
        current = t;
        elapsedMs = 0;
        stopped = false;
        paused = false;
        computeUpcoming();
        dirty = true;
        ChristmasParty.LOGGER.info("Şimdi çalıyor: {}", t.name());
    }

    private void advanceNatural() {
        if (repeat == Repeat.ONE) {
            elapsedMs = 0;
            dirty = true;
            return;
        }
        if (upcoming == null) {
            stopped = true;
            dirty = true;
            return;
        }
        setCurrent(upcoming);
    }

    // ---------------------------------------------------------------- komutlarin kullandigi API (mesaj doner)

    public String nowPlaying() {
        if (tracks.isEmpty()) return "Müzik klasörü boş (config/christmasparty/music).";
        if (current == null || stopped) return "Müzik durduruldu. (/xmas music play <no>)";
        return (paused ? "⏸ " : "♪ ") + current.name() + " [" + (indexOf(current) + 1) + "/" + tracks.size() + "] "
                + (elapsedMs / 60000) + ":" + String.format("%02d", (elapsedMs / 1000) % 60) + " / "
                + current.durationText() + " | tekrar: " + repeat.label + " | karışık: " + (shuffle ? "açık" : "kapalı");
    }

    /** Yonetici paneli icin sarki adlari (1 tabanli siraya karsilik gelir). */
    public List<String> trackNames() {
        List<String> out = new ArrayList<>();
        for (Track t : tracks) {
            out.add(t.name().length() > 60 ? t.name().substring(0, 60) : t.name());
        }
        return out;
    }

    public List<String> listLines() {
        List<String> out = new ArrayList<>();
        if (tracks.isEmpty()) {
            out.add("Müzik klasörü boş. Dosyaları config/christmasparty/music içine at.");
        }
        for (int i = 0; i < tracks.size(); i++) {
            Track t = tracks.get(i);
            out.add((current != null && t.id() == current.id() ? "▶ " : "  ") + (i + 1) + ". " + t.name() + " ("
                    + t.durationText() + ")");
        }
        for (String s : skipped) {
            out.add("atlandı: " + s);
        }
        return out;
    }

    public String skip() {
        if (tracks.isEmpty()) return "Çalınacak şarkı yok.";
        Track n = (repeat == Repeat.ONE || upcoming == null || stopped || current == null) ? orderNext(current) : upcoming;
        setCurrent(n);
        return "Geçildi: " + n.name();
    }

    public String previous() {
        if (tracks.isEmpty()) return "Çalınacak şarkı yok.";
        if (current != null && !stopped && elapsedMs > 3000) {
            setCurrent(current);
            return "Şarkı başa sarıldı: " + current.name();
        }
        int i = current == null ? 0 : indexOf(current);
        Track n = tracks.get(Math.floorMod(i - 1, tracks.size()));
        setCurrent(n);
        return "Önceki şarkı: " + n.name();
    }

    public String pause() {
        if (current == null || stopped) return "Çalan şarkı yok.";
        paused = true;
        dirty = true;
        return "Müzik duraklatıldı.";
    }

    public String resume() {
        if (tracks.isEmpty()) return "Çalınacak şarkı yok.";
        if (stopped || current == null) {
            setCurrent(current != null ? current : tracks.get(0));
            return "Müzik başladı: " + current.name();
        }
        paused = false;
        dirty = true;
        return "Müzik devam ediyor.";
    }

    public String stop() {
        stopped = true;
        dirty = true;
        return "Müzik durduruldu. (/xmas music resume ile başlat)";
    }

    public String play(String query) {
        if (tracks.isEmpty()) return "Müzik klasörü boş.";
        Track found = null;
        String q = query.trim();
        try {
            int n = Integer.parseInt(q);
            if (n >= 1 && n <= tracks.size()) found = tracks.get(n - 1);
        } catch (NumberFormatException ignored) {
            String lq = q.toLowerCase(Locale.ROOT);
            for (Track t : tracks) {
                if (t.name().toLowerCase(Locale.ROOT).contains(lq)) {
                    found = t;
                    break;
                }
            }
        }
        if (found == null) return "Şarkı bulunamadı: " + q + " (/xmas music list)";
        setCurrent(found);
        return "Çalıyor: " + found.name();
    }

    public String setRepeat(Repeat r) {
        repeat = r;
        computeUpcoming();
        dirty = true;
        return "Tekrar: " + r.label;
    }

    public String setShuffle(boolean on) {
        shuffle = on;
        computeUpcoming();
        dirty = true;
        return "Karışık çalma: " + (on ? "açık" : "kapalı");
    }

    /** Op: tum sarkilari herkese indirt; herkes bitirince muzik ilk sarkidan baslar. */
    public String startSync() {
        if (tracks.isEmpty()) return "Müzik klasörü boş, indirilecek şarkı yok.";
        if (syncing) return "Senkron zaten sürüyor (/xmas music sync cancel ile iptal).";
        long total = 0;
        for (Track t : tracks) {
            total += t.size();
        }
        syncing = true;
        paused = true;
        syncDirty = true;
        manifestDirty = true;
        dirty = true;
        String warn = total > SYNC_WARN_BYTES
                ? " UYARI: toplam boyut büyük, istemci önbelleği (~384 MB) yetmeyebilir." : "";
        return "Müzik senkronu başladı: " + tracks.size() + " şarkı, " + (total / (1024 * 1024))
                + " MB. Herkes indirince müzik otomatik başlayacak." + warn;
    }

    public String cancelSync() {
        if (!syncing) return "Senkron zaten kapalı.";
        syncing = false;
        syncDirty = true;
        dirty = true;
        return "Senkron iptal edildi. Müzik duraklatılmış durumda (/xmas music resume).";
    }

    public String reload() {
        requestScan();
        return "Müzik klasörü yeniden taranıyor (birkaç saniye sürebilir).";
    }
}
