package dev.christmasparty;

import dev.christmasparty.command.XmasCommand;
import dev.christmasparty.game.GameManager;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.network.ServerPlayerEntity;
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

        ServerLifecycleEvents.SERVER_STARTED.register(game::onServerStarted);
        ServerLifecycleEvents.SERVER_STOPPING.register(game::onServerStopping);
        ServerTickEvents.END_SERVER_TICK.register(server -> game.tick());

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> game.onJoin(handler.getPlayer()));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> game.onDisconnect(handler.getPlayer()));

        // Lobide hasar yok (PvP, dusme, aclik vb.). Oyuncu lobi alanindaysa iptal edilir.
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
                !(entity instanceof ServerPlayerEntity player && game.shouldBlockDamage(player)));

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                XmasCommand.register(dispatcher));

        LOGGER.info("Christmas Party yuklendi (Build 1: lobi ve multiplayer temeli).");
    }
}
