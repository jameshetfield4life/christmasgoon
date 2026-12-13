package dev.christmasparty.network;

import dev.christmasparty.ChristmasParty;
import net.minecraft.util.Identifier;

public final class NetIds {
    /** Surum uyusmazligi giriste reddedilir. Paket formati degisince artir. */
    public static final int PROTOCOL = 6;

    /** Giris (login) asamasi el sıkışması: modsuz veya farkli surumlu istemci sunucuya giremez. */
    public static final Identifier HANDSHAKE = new Identifier(ChristmasParty.MOD_ID, "handshake");

    /**
     * Server -> client durum senkronizasyonu.
     * Alanlar: byte state, byte online, byte max, byte participants, boolean isParticipant,
     * varint secondsLeft, string roundName (max 64), varint lineCount, lineCount x Text.
     */
    public static final Identifier STATE = new Identifier(ChristmasParty.MOD_ID, "state");

    /**
     * Server -> client muzik durumu: byte flags(1=caliyor,2=karisik), byte repeat, varint trackCount,
     * long curId(0=yok), string name, varint size, string fmt, long durationMs, long elapsedMs,
     * long nextId, varint nextSize, string nextFmt.
     */
    public static final Identifier MUSIC_STATE = new Identifier(ChristmasParty.MOD_ID, "music_state");

    /** Server -> client dosya parcasi: long trackId, int total, int offset, varint len, len bayt. */
    public static final Identifier MUSIC_CHUNK = new Identifier(ChristmasParty.MOD_ID, "music_chunk");

    /** Client -> server: long trackId (bu sarkiyi bastan tekrar gonder). */
    public static final Identifier MUSIC_REQUEST = new Identifier(ChristmasParty.MOD_ID, "music_request");

    /** Server -> client sarki listesi (manifest): varint n, n x (long id, int size). */
    public static final Identifier MUSIC_MANIFEST = new Identifier(ChristmasParty.MOD_ID, "music_manifest");

    /** Server -> client senkron durumu: boolean syncing, varint hazirOyuncu, varint toplamOyuncu. */
    public static final Identifier MUSIC_SYNC = new Identifier(ChristmasParty.MOD_ID, "music_sync");

    /** Client -> server: tamamen indirilmis sarkilar: varint n, n x long id. */
    public static final Identifier MUSIC_HAVE = new Identifier(ChristmasParty.MOD_ID, "music_have");

    /** Server -> client: boolean isAdmin (op / LAN ev sahibi). Girişte ve ~5 sn'de bir gonderilir. */
    public static final Identifier ADMIN_FLAG = new Identifier(ChristmasParty.MOD_ID, "admin_flag");

    /** Client -> server: bos. Yonetici paneli acilirken oyun ve sarki listesini ister (yalnizca yoneticiye cevap verilir). */
    public static final Identifier ADMIN_REQUEST = new Identifier(ChristmasParty.MOD_ID, "admin_request");

    /** Server -> client: varint nGames, n x (string id, string ad); varint nTracks, n x string ad. */
    public static final Identifier ADMIN_INFO = new Identifier(ChristmasParty.MOD_ID, "admin_info");

    /** Client -> server: string action (max 32), string arg (max 64). Sunucu yetkiyi her seferinde yeniden kontrol eder. */
    public static final Identifier ADMIN_ACTION = new Identifier(ChristmasParty.MOD_ID, "admin_action");

    private NetIds() {
    }
}
