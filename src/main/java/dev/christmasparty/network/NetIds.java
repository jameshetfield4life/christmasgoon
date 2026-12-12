package dev.christmasparty.network;

import dev.christmasparty.ChristmasParty;
import net.minecraft.util.Identifier;

public final class NetIds {
    /**
     * Server -> client durum senkronizasyonu.
     * Alanlar: byte state, byte online, byte max, byte participants, boolean isParticipant,
     * varint secondsLeft, string roundName (max 64).
     */
    public static final Identifier STATE = new Identifier(ChristmasParty.MOD_ID, "state");

    private NetIds() {
    }
}
