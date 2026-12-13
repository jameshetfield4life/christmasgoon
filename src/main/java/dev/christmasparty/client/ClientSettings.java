package dev.christmasparty.client;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** Istemci ayarlari (B menusu). config/christmasparty-client.properties dosyasinda saklanir. */
public final class ClientSettings {
    /** 0..1: muzik sesi (Minecraft ana ses seviyesiyle carpilir). */
    public static volatile float musicVolume = 0.5f;
    public static volatile boolean musicMuted;
    /** Sol ustteki Christmas Party paneli. */
    public static volatile boolean hudVisible = true;
    /** Panelin altindaki "calan sarki" satiri. */
    public static volatile boolean musicHudVisible = true;

    private ClientSettings() {
    }

    private static Path path() {
        return FabricLoader.getInstance().getConfigDir().resolve("christmasparty-client.properties");
    }

    public static void load() {
        try (Reader r = Files.newBufferedReader(path())) {
            Properties p = new Properties();
            p.load(r);
            musicVolume = Math.max(0f, Math.min(1f, Integer.parseInt(p.getProperty("volume", "50")) / 100f));
            musicMuted = Boolean.parseBoolean(p.getProperty("muted", "false"));
            hudVisible = Boolean.parseBoolean(p.getProperty("hud", "true"));
            musicHudVisible = Boolean.parseBoolean(p.getProperty("musicHud", "true"));
        } catch (IOException | RuntimeException ignored) {
            // dosya yok/bozuk: varsayilanlar
        }
    }

    public static void save() {
        try (Writer w = Files.newBufferedWriter(path())) {
            Properties p = new Properties();
            p.setProperty("volume", Integer.toString(Math.round(musicVolume * 100)));
            p.setProperty("muted", Boolean.toString(musicMuted));
            p.setProperty("hud", Boolean.toString(hudVisible));
            p.setProperty("musicHud", Boolean.toString(musicHudVisible));
            p.store(w, "Christmas Party istemci ayarlari");
        } catch (IOException ignored) {
            // kritik degil
        }
    }
}
