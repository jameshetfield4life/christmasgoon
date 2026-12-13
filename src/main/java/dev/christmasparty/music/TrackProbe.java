package dev.christmasparty.music;

import javazoom.jl.decoder.Bitstream;
import javazoom.jl.decoder.Header;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/** Sarki suresini okur: MP3 (jlayer ile kare kare) ve OGG Vorbis (son sayfanin granule konumu). <=0 donerse desteklenmiyor. */
public final class TrackProbe {
    private TrackProbe() {
    }

    public static long durationMs(Path path, String format) {
        try {
            return format.equals("mp3") ? mp3(path) : ogg(path);
        } catch (Throwable t) {
            return -1;
        }
    }

    private static long mp3(Path path) throws Exception {
        double ms = 0;
        try (InputStream in = new BufferedInputStream(Files.newInputStream(path))) {
            Bitstream bs = new Bitstream(in);
            Header h;
            int frames = 0;
            while ((h = bs.readFrame()) != null && frames < 400_000) {
                ms += h.ms_per_frame();
                bs.closeFrame();
                frames++;
            }
            bs.close();
        }
        return (long) ms;
    }

    private static long ogg(Path path) throws IOException {
        byte[] d = Files.readAllBytes(path);
        if (d.length < 64 || d[0] != 'O' || d[1] != 'g' || d[2] != 'g' || d[3] != 'S') return -2;
        int segs = d[26] & 0xFF;
        int p = 27 + segs;
        // paket: 0x01 'vorbis' (7 bayt) + surum(4) + kanal(1) + ornekleme hizi(4)
        if (p + 16 > d.length || d[p] != 1 || d[p + 1] != 'v' || d[p + 2] != 'o') return -2; // Opus vb. desteklenmez
        long rate = (d[p + 12] & 0xFFL) | (d[p + 13] & 0xFFL) << 8 | (d[p + 14] & 0xFFL) << 16 | (d[p + 15] & 0xFFL) << 24;
        if (rate <= 0) return -2;
        for (int i = d.length - 14; i >= 0; i--) {
            if (d[i] == 'O' && d[i + 1] == 'g' && d[i + 2] == 'g' && d[i + 3] == 'S') {
                long g = 0;
                for (int k = 7; k >= 0; k--) {
                    g = (g << 8) | (d[i + 6 + k] & 0xFFL);
                }
                if (g > 0) {
                    return g * 1000L / rate;
                }
            }
        }
        return -2;
    }
}
