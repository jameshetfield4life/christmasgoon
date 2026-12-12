package dev.christmasparty.minigame.parkour;

import dev.christmasparty.ChristmasParty;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Parkur bitis surelerinin kalici kaydi: config/christmasparty/parkour_records.txt ("isim=milisaniye").
 * Her oyuncunun en iyi suresi tutulur; sunucu yeniden acilsa da korunur.
 */
public final class ParkourRecords {
    private static final Map<String, Long> BEST = new LinkedHashMap<>();
    private static boolean dirty;

    private ParkourRecords() {
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("christmasparty").resolve("parkour_records.txt");
    }

    public static synchronized void load() {
        BEST.clear();
        dirty = false;
        Path f = file();
        if (!Files.exists(f)) return;
        try {
            List<String> lines = Files.readAllLines(f, StandardCharsets.UTF_8);
            for (String line : lines) {
                int i = line.lastIndexOf('=');
                if (i <= 0) continue;
                try {
                    BEST.put(line.substring(0, i), Long.parseLong(line.substring(i + 1).trim()));
                } catch (NumberFormatException ignored) {
                    // bozuk satir atlanir
                }
            }
        } catch (IOException e) {
            ChristmasParty.LOGGER.warn("Parkur rekorları okunamadı: {}", e.toString());
        }
    }

    public static synchronized void save() {
        if (!dirty) return;
        Path f = file();
        try {
            Files.createDirectories(f.getParent());
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, Long> e : BEST.entrySet()) {
                sb.append(e.getKey()).append('=').append(e.getValue()).append('\n');
            }
            Files.writeString(f, sb.toString(), StandardCharsets.UTF_8);
            dirty = false;
        } catch (IOException e) {
            ChristmasParty.LOGGER.warn("Parkur rekorları kaydedilemedi: {}", e.toString());
        }
    }

    /** @return 0 = kayit degismedi, 1 = kisisel rekor, 2 = tum zamanlarin rekoru */
    public static synchronized int submit(String name, long millis) {
        Long overall = overallBestMillis();
        Long old = BEST.get(name);
        if (old != null && old <= millis) {
            return 0;
        }
        BEST.put(name, millis);
        dirty = true;
        return (overall == null || millis < overall) ? 2 : 1;
    }

    public static synchronized Long overallBestMillis() {
        Long best = null;
        for (long v : BEST.values()) {
            if (best == null || v < best) best = v;
        }
        return best;
    }

    public static synchronized String overallBestHolder() {
        String holder = null;
        long best = Long.MAX_VALUE;
        for (Map.Entry<String, Long> e : BEST.entrySet()) {
            if (e.getValue() < best) {
                best = e.getValue();
                holder = e.getKey();
            }
        }
        return holder;
    }

    public static String format(long millis) {
        long tenths = millis / 100;
        long minutes = tenths / 600;
        long rest = tenths % 600;
        return minutes + ":" + String.format(Locale.ROOT, "%02d.%d", rest / 10, rest % 10);
    }
}
