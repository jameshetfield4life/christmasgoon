package dev.christmasparty.client;

import dev.christmasparty.client.music.ClientMusic;
import dev.christmasparty.game.GameState;
import dev.christmasparty.network.NetIds;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientLoginNetworking;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public class ChristmasPartyClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        // Giris el sikismasi: sunucuya "moddayim" + protokol surumumuzu bildir.
        ClientLoginNetworking.registerGlobalReceiver(NetIds.HANDSHAKE, (client, handler, buf, listenerAdder) -> {
            PacketByteBuf out = PacketByteBufs.create();
            out.writeVarInt(NetIds.PROTOCOL);
            return CompletableFuture.completedFuture(out);
        });

        ClientPlayNetworking.registerGlobalReceiver(NetIds.STATE, (client, handler, buf, responseSender) -> {
            // buf bu handler'dan sonra serbest birakilir: once oku, sonra istemci thread'ine ver.
            GameState state = GameState.fromOrdinal(buf.readUnsignedByte());
            int online = buf.readUnsignedByte();
            int max = buf.readUnsignedByte();
            int participants = buf.readUnsignedByte();
            boolean isParticipant = buf.readBoolean();
            int secondsLeft = buf.readVarInt();
            String gameName = buf.readString(64);
            int n = Math.min(buf.readVarInt(), 12);
            List<Text> lines = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                lines.add(buf.readText());
            }

            client.execute(() -> {
                ClientState.connected = true;
                ClientState.state = state;
                ClientState.online = online;
                ClientState.max = max;
                ClientState.participants = participants;
                ClientState.isParticipant = isParticipant;
                ClientState.secondsLeft = secondsLeft;
                ClientState.gameName = gameName;
                ClientState.lines = lines;
            });
        });

        ClientMusic.init();
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> ClientState.reset());
        HudRenderCallback.EVENT.register(PartyHud::render);
    }
}
