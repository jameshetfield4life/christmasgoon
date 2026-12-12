package dev.christmasparty.game;

/** Oyunun ust duzey durumu. Siralama ag paketinde ordinal olarak gonderilir; yeni durumlari SONA ekle. */
public enum GameState {
    LOBBY("Lobi"),
    COUNTDOWN("Geri sayim"),
    RUNNING("Round"),
    ENDING("Round bitti");

    private final String displayName;

    GameState(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }

    public static GameState fromOrdinal(int ordinal) {
        GameState[] values = values();
        return ordinal >= 0 && ordinal < values.length ? values[ordinal] : LOBBY;
    }
}
