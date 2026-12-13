package dev.christmasparty.client;

import dev.christmasparty.client.music.ClientMusic;
import dev.christmasparty.game.GameState;
import dev.christmasparty.network.NetIds;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientLoginNetworking;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.network.PacketByteBuf;
import org.lwjgl.glfw.GLFW;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public class ChristmasPartyClient implements ClientModInitializer {
    /** B tusu: Christmas Party menusu. */
    public static KeyBinding menuKey;
    /** N tusu: yonetici paneli (yalnizca op / LAN ev sahibi). */
    public static KeyBinding adminKey;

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

        ClientPlayNetworking.registerGlobalReceiver(NetIds.ADMIN_FLAG, (client, handler, buf, responseSender) -> {
            boolean admin = buf.readBoolean();
            client.execute(() -> ClientState.isAdmin = admin);
        });
        ClientPlayNetworking.registerGlobalReceiver(NetIds.ADMIN_INFO, (client, handler, buf, responseSender) -> {
            int g = Math.min(buf.readVarInt(), 32);
            List<String[]> games = new ArrayList<>(g);
            for (int i = 0; i < g; i++) {
                String id = buf.readString(64);
                String name = buf.readString(64);
                games.add(new String[]{id, name});
            }
            int t = Math.min(buf.readVarInt(), 200);
            List<String> tracks = new ArrayList<>(t);
            for (int i = 0; i < t; i++) {
                tracks.add(buf.readString(64));
            }
            client.execute(() -> {
                ClientState.adminGames = games;
                ClientState.adminTracks = tracks;
            });
        });

        menuKey = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.christmasparty.menu",
                InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_B, "key.categories.christmasparty"));
        adminKey = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.christmasparty.admin",
                InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_N, "key.categories.christmasparty"));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (menuKey.wasPressed()) {
                if (client.currentScreen == null && client.player != null) {
                    client.setScreen(new PartyMenuScreen());
                }
            }
            while (adminKey.wasPressed()) {
                if (client.currentScreen == null && client.player != null) {
                    if (ClientState.isAdmin) {
                        AdminScreen.open(client);
                    } else {
                        client.player.sendMessage(Text.literal("Yönetici paneli yalnızca op'lara açık."), true);
                    }
                }
            }
        });

        ClientMusic.init();
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> ClientState.reset());
        HudRenderCallback.EVENT.register(PartyHud::render);
    }
}
