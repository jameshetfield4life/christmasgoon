package dev.christmasparty.client;

import dev.christmasparty.game.GameState;
import net.minecraft.text.Text;

import java.util.List;

/** Istemci tarafinda sunucudan gelen son durum. Yalnizca render/istemci thread'inde okunur ve yazilir. */
public final class ClientState {
    public static boolean connected;
    public static GameState state = GameState.LOBBY;
    public static int online;
    public static int max;
    public static int participants;
    public static boolean isParticipant;
    public static int secondsLeft;
    public static String gameName = "";
    public static List<Text> lines = List.of();
    /** Sunucu "yoneticisin" dedi (op / LAN ev sahibi): panel gorunur. Asil yetki sunucuda kontrol edilir. */
    public static boolean isAdmin;
    /** Yonetici paneli verisi: {id, ad} ve sarki adlari. */
    public static List<String[]> adminGames = List.of();
    public static List<String> adminTracks = List.of();

    private ClientState() {
    }

    public static void reset() {
        connected = false;
        state = GameState.LOBBY;
        online = 0;
        max = 0;
        participants = 0;
        isParticipant = false;
        secondsLeft = 0;
        gameName = "";
        lines = List.of();
        isAdmin = false;
        adminGames = List.of();
        adminTracks = List.of();
    }
}
