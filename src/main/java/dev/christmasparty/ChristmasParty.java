package dev.christmasparty;

import dev.christmasparty.admin.AdminService;
import dev.christmasparty.command.XmasCommand;
import dev.christmasparty.game.GameManager;
import dev.christmasparty.music.MusicManager;
import dev.christmasparty.network.NetIds;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerLoginConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerLoginNetworking;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.PacketByteBuf;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.text.Text;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ChristmasParty implements ModInitializer {
    public static final String MOD_ID = "christmasparty";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public static final int MAX_PLAYERS = 8;
    public static final int MIN_PLAYERS = 2;

    @Override
    public void onInitialize() {
        GameManager game = GameManager.get();

        // Mod ZORUNLU: giris (login) asamasinda istemciye sorulur. Modsuz istemci "anlamadi" der ve reddedilir;
        // farkli protokol surumu de reddedilir.
        ServerLoginConnectionEvents.QUERY_START.register((handler, server, sender, synchronizer) -> {
            PacketByteBuf buf = PacketByteBufs.create();
            buf.writeVarInt(NetIds.PROTOCOL);
            sender.sendPacket(NetIds.HANDSHAKE, buf);
        });
        ServerLoginNetworking.registerGlobalReceiver(NetIds.HANDSHAKE,
                (server, handler, understood, buf, synchronizer, responseSender) -> {
                    if (!understood) {
                        handler.disconnect(Text.literal("Bu sunucuda Christmas Party modu zorunlu. "
                                + "Modu (ve Fabric API'yi) kurup tekrar gir."));
                        return;
                    }
                    int clientProtocol = buf.readVarInt();
                    if (clientProtocol != NetIds.PROTOCOL) {
                        handler.disconnect(Text.literal("Christmas Party mod sürümü uyuşmuyor (sunucu protokol "
                                + NetIds.PROTOCOL + ", sen " + clientProtocol + "). Aynı JAR'ı kullanın."));
                    }
                });

        MusicManager music = MusicManager.get();
        ServerLifecycleEvents.SERVER_STARTED.register(game::onServerStarted);
        ServerLifecycleEvents.SERVER_STARTED.register(music::onServerStarted);
        ServerLifecycleEvents.SERVER_STOPPING.register(game::onServerStopping);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> music.onServerStopping());
        ServerTickEvents.START_SERVER_TICK.register(server -> game.preTick());
        ServerTickEvents.END_SERVER_TICK.register(server -> game.tick());
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            try {
                music.tick();
            } catch (RuntimeException e) {
                LOGGER.error("Müzik tick hatası", e);
            }
        });

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            game.onJoin(handler.getPlayer());
            music.onJoin();
            AdminService.sendFlag(handler.getPlayer());
        });
        // Yonetici bayragi (op verilip alinirsa panel gorunurlugu guncellensin)
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTicks() % 100 == 0) {
                for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
                    AdminService.sendFlag(p);
                }
            }
        });
        ServerPlayNetworking.registerGlobalReceiver(NetIds.ADMIN_REQUEST, (server, player, handler, buf, responseSender) ->
                server.execute(() -> AdminService.sendInfo(player)));
        ServerPlayNetworking.registerGlobalReceiver(NetIds.ADMIN_ACTION, (server, player, handler, buf, responseSender) -> {
            String action = buf.readString(32);
            String arg = buf.readString(64);
            server.execute(() -> AdminService.handle(player, action, arg));
        });

        // Esya kullanimi: aktif minigame'e iletilir (hide & seek aletleri). Yalnizca ana el, yalnizca sunucu.
        UseItemCallback.EVENT.register((player, world, hand) -> {
            if (!world.isClient && hand == Hand.MAIN_HAND && player instanceof ServerPlayerEntity sp
                    && game.onUse(sp, sp.getStackInHand(hand), null)) {
                return TypedActionResult.success(sp.getStackInHand(hand));
            }
            return TypedActionResult.pass(player.getStackInHand(hand));
        });
        UseBlockCallback.EVENT.register((player, world, hand, hit) -> {
            if (!world.isClient && hand == Hand.MAIN_HAND && player instanceof ServerPlayerEntity sp
                    && game.onUse(sp, sp.getStackInHand(hand), hit.getBlockPos())) {
                return ActionResult.SUCCESS;
            }
            return ActionResult.PASS;
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            game.onDisconnect(handler.getPlayer());
            music.onDisconnect(handler.getPlayer());
        });
        ServerPlayNetworking.registerGlobalReceiver(NetIds.MUSIC_REQUEST, (server, player, handler, buf, responseSender) -> {
            long id = buf.readLong();
            server.execute(() -> music.onRequest(player, id));
        });

        ServerPlayNetworking.registerGlobalReceiver(NetIds.MUSIC_HAVE, (server, player, handler, buf, responseSender) -> {
            int n = Math.min(buf.readVarInt(), 4096);
            Set<Long> ids = new HashSet<>();
            for (int i = 0; i < n; i++) {
                ids.add(buf.readLong());
            }
            server.execute(() -> music.onHave(player, ids));
        });

        // Lobide, arenalarda ve round katilimcilari icin hasar iptal edilir; minigame ozel mekanigi (itme) uygular.
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
                !(entity instanceof ServerPlayerEntity player && game.blockDamage(player, source, amount)));

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                XmasCommand.register(dispatcher));

        LOGGER.info("Christmas Party yüklendi (Build 5: Snowball Fight, Spleef, Parkour, Hide & Seek, müzik, yönetici paneli).");
    }
}
