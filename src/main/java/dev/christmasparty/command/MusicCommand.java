package dev.christmasparty.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import dev.christmasparty.music.MusicManager;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.function.Supplier;

/**
 * /xmas music now | list (herkes) ve skip|previous|pause|resume|stop|play <no/isim>|repeat off|one|all|
 * shuffle on|off|reload (op = izin seviyesi 2 veya LAN ev sahibi).
 */
public final class MusicCommand {
    private MusicCommand() {
    }

    static boolean canControl(ServerCommandSource src) {
        if (src.hasPermissionLevel(2)) return true;
        ServerPlayerEntity p = src.getPlayer();
        return p != null && src.getServer().isHost(p.getGameProfile());
    }

    private static LiteralArgumentBuilder<ServerCommandSource> op(String name) {
        return CommandManager.literal(name).requires(MusicCommand::canControl);
    }

    public static LiteralArgumentBuilder<ServerCommandSource> node() {
        MusicManager m = MusicManager.get();
        return CommandManager.literal("music")
                .then(CommandManager.literal("now").executes(ctx -> say(ctx, m::nowPlaying)))
                .then(CommandManager.literal("list").executes(ctx -> {
                    for (String line : m.listLines()) {
                        ctx.getSource().sendFeedback(() -> Text.literal(line).formatted(Formatting.AQUA), false);
                    }
                    return 1;
                }))
                .then(op("skip").executes(ctx -> say(ctx, m::skip)))
                .then(op("previous").executes(ctx -> say(ctx, m::previous)))
                .then(op("pause").executes(ctx -> say(ctx, m::pause)))
                .then(op("resume").executes(ctx -> say(ctx, m::resume)))
                .then(op("stop").executes(ctx -> say(ctx, m::stop)))
                .then(op("sync")
                        .executes(ctx -> say(ctx, m::startSync))
                        .then(CommandManager.literal("cancel").executes(ctx -> say(ctx, m::cancelSync))))
                .then(op("reload").executes(ctx -> say(ctx, m::reload)))
                .then(op("play").then(CommandManager.argument("sarki", StringArgumentType.greedyString())
                        .executes(ctx -> say(ctx, () -> m.play(StringArgumentType.getString(ctx, "sarki"))))))
                .then(op("repeat")
                        .then(CommandManager.literal("off").executes(ctx -> say(ctx, () -> m.setRepeat(MusicManager.Repeat.OFF))))
                        .then(CommandManager.literal("one").executes(ctx -> say(ctx, () -> m.setRepeat(MusicManager.Repeat.ONE))))
                        .then(CommandManager.literal("all").executes(ctx -> say(ctx, () -> m.setRepeat(MusicManager.Repeat.ALL)))))
                .then(op("shuffle")
                        .then(CommandManager.literal("on").executes(ctx -> say(ctx, () -> m.setShuffle(true))))
                        .then(CommandManager.literal("off").executes(ctx -> say(ctx, () -> m.setShuffle(false)))));
    }

    private static int say(CommandContext<ServerCommandSource> ctx, Supplier<String> action) {
        String msg = action.get();
        ctx.getSource().sendFeedback(() -> Text.literal(msg).formatted(Formatting.LIGHT_PURPLE), true);
        return 1;
    }
}
