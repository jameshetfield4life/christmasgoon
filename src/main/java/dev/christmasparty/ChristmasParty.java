package dev.christmasparty;

import dev.christmasparty.command.XmasCommand;
import dev.christmasparty.game.GameManager;
import dev.christmasparty.network.NetIds;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerLoginConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerLoginNetworking;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.network.ServerPlayerEntity;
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

        ServerLifecycleEvents.SERVER_STARTED.register(game::onServerStarted);
        ServerLifecycleEvents.SERVER_STOPPING.register(game::onServerStopping);
        ServerTickEvents.START_SERVER_TICK.register(server -> game.preTick());
        ServerTickEvents.END_SERVER_TICK.register(server -> game.tick());

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> game.onJoin(handler.getPlayer()));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> game.onDisconnect(handler.getPlayer()));

        // Lobide, arenalarda ve round katilimcilari icin hasar iptal edilir; minigame ozel mekanigi (itme) uygular.
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
                !(entity instanceof ServerPlayerEntity player && game.blockDamage(player, source, amount)));

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                XmasCommand.register(dispatcher));

        LOGGER.info("Christmas Party yüklendi (Build 3: Snowball Fight, Christmas Spleef, Santa's Parkour).");
    }
}
