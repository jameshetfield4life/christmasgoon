package dev.christmasparty.music;

import java.nio.file.Path;

/** Muzik klasorundeki bir sarki. id: ad+boyut+degisim zamanindan turetilir (dosya degisirse yeni id). */
public record Track(long id, String name, Path path, String format, long size, long durationMs) {
    public String shortName() {
        return name.length() > 80 ? name.substring(0, 80) : name;
    }

    public String durationText() {
        long s = durationMs / 1000;
        return (s / 60) + ":" + (s % 60 < 10 ? "0" : "") + (s % 60);
    }
}
