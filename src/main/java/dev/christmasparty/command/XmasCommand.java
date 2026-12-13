package dev.christmasparty.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.context.CommandContext;
import dev.christmasparty.game.MinigameRegistry;
import dev.christmasparty.minigame.parkour.SantasParkour;
import dev.christmasparty.game.GameManager;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

/**
 * /xmas start [force] | stop | status | join | leave | lobby
 * Komutlar bilerek izin seviyesi gerektirmez: LAN'da cheat acik olmayan ev sahibi de oynatabilsin.
 */
public final class XmasCommand {
    private XmasCommand() {
    }

    public static void register(CommandDispatcher<ServerCommandSource> dispatcher) {
        dispatcher.register(CommandManager.literal("xmas")
                .then(CommandManager.literal("start")
                        .executes(ctx -> respond(ctx, GameManager.get().start(false)))
                        .then(CommandManager.literal("force")
                                .executes(ctx -> respond(ctx, GameManager.get().start(true)))))
                .then(CommandManager.literal("stop")
                        .executes(ctx -> respond(ctx, GameManager.get().stop())))
                .then(CommandManager.literal("status")
                        .executes(ctx -> {
                            String s = GameManager.get().status();
                            ctx.getSource().sendFeedback(() -> Text.literal(s).formatted(Formatting.AQUA), false);
                            return 1;
                        }))
                .then(CommandManager.literal("join")
                        .executes(ctx -> respond(ctx,
                                GameManager.get().join(ctx.getSource().getPlayerOrThrow()))))
                .then(CommandManager.literal("leave")
                        .executes(ctx -> respond(ctx,
                                GameManager.get().leave(ctx.getSource().getPlayerOrThrow()))))
                .then(MusicCommand.node())
                // Parkur ejderhasi hata ayiklama (op): yon ayari ve durum.
                .then(CommandManager.literal("dragonyaw")
                        .requires(MusicCommand::canControl)
                        .executes(ctx -> {
                            float y = SantasParkour.dragonYaw();
                            ctx.getSource().sendFeedback(() -> Text.literal("Ejderha yaw: " + y
                                    + " (değiştirmek için /xmas dragonyaw <derece>)").formatted(Formatting.AQUA), false);
                            return 1;
                        })
                        .then(CommandManager.argument("derece", FloatArgumentType.floatArg(-360f, 360f))
                                .executes(ctx -> {
                                    float y = FloatArgumentType.getFloat(ctx, "derece");
                                    SantasParkour.setDragonYaw(y);
                                    ctx.getSource().sendFeedback(() -> Text.literal("Ejderha yaw = " + y)
                                            .formatted(Formatting.GREEN), true);
                                    return 1;
                                })))
                .then(CommandManager.literal("dragon")
                        .requires(MusicCommand::canControl)
                        .executes(ctx -> {
                            String info = ((SantasParkour) MinigameRegistry.get("santas_parkour")).dragonDebug();
                            ctx.getSource().sendFeedback(() -> Text.literal(info).formatted(Formatting.AQUA), false);
                            return 1;
                        }))
                .then(CommandManager.literal("lobby")
                        .executes(ctx -> respond(ctx,
                                GameManager.get().returnPlayerToLobby(ctx.getSource().getPlayerOrThrow())))));
    }

    private static int respond(CommandContext<ServerCommandSource> ctx, GameManager.Result result) {
        if (result.ok()) {
            ctx.getSource().sendFeedback(() -> Text.literal(result.message()).formatted(Formatting.GREEN), false);
            return 1;
        }
        ctx.getSource().sendError(Text.literal(result.message()));
        return 0;
    }
}
