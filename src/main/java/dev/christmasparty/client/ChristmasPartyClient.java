package dev.christmasparty.client;

import dev.christmasparty.game.GameState;
import dev.christmasparty.network.NetIds;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;

public class ChristmasPartyClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(NetIds.STATE, (client, handler, buf, responseSender) -> {
            // buf bu handler'dan sonra serbest birakilir: once oku, sonra istemci thread'ine ver.
            GameState state = GameState.fromOrdinal(buf.readUnsignedByte());
            int online = buf.readUnsignedByte();
            int max = buf.readUnsignedByte();
            int participants = buf.readUnsignedByte();
            boolean isParticipant = buf.readBoolean();
            int secondsLeft = buf.readVarInt();
            String roundName = buf.readString(64);

            client.execute(() -> {
                ClientState.connected = true;
                ClientState.state = state;
                ClientState.online = online;
                ClientState.max = max;
                ClientState.participants = participants;
                ClientState.isParticipant = isParticipant;
                ClientState.secondsLeft = secondsLeft;
                ClientState.roundName = roundName;
            });
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> ClientState.reset());
        HudRenderCallback.EVENT.register(PartyHud::render);
    }
}
