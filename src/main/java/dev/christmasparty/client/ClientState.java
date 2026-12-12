package dev.christmasparty.client;

import dev.christmasparty.game.GameState;

/** Istemci tarafinda sunucudan gelen son durum. Yalnizca render/istemci thread'inde okunur ve yazilir. */
public final class ClientState {
    public static boolean connected;
    public static GameState state = GameState.LOBBY;
    public static int online;
    public static int max;
    public static int participants;
    public static boolean isParticipant;
    public static int secondsLeft;
    public static String roundName = "";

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
        roundName = "";
    }
}
