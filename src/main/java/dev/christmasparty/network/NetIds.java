package dev.christmasparty.network;

import dev.christmasparty.ChristmasParty;
import net.minecraft.util.Identifier;

public final class NetIds {
    /** Surum uyusmazligi giriste reddedilir. Paket formati degisince artir. */
    public static final int PROTOCOL = 3;

    /** Giris (login) asamasi el sıkışması: modsuz veya farkli surumlu istemci sunucuya giremez. */
    public static final Identifier HANDSHAKE = new Identifier(ChristmasParty.MOD_ID, "handshake");

    /**
     * Server -> client durum senkronizasyonu.
     * Alanlar: byte state, byte online, byte max, byte participants, boolean isParticipant,
     * varint secondsLeft, string roundName (max 64), varint lineCount, lineCount x Text.
     */
    public static final Identifier STATE = new Identifier(ChristmasParty.MOD_ID, "state");

    private NetIds() {
    }
}
