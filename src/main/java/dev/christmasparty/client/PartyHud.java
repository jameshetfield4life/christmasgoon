package dev.christmasparty.client;

import dev.christmasparty.client.music.ClientMusic;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.ArrayList;
import java.util.List;

/** Sol ustte durum paneli (oyuncu sayisi, durum, sure) ve altinda minigame skor tablosu. */
public final class PartyHud {
    private PartyHud() {
    }

    public static void render(DrawContext context, float tickDelta) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!ClientState.connected || mc.options.hudHidden || mc.player == null || !ClientSettings.hudVisible) return;

        List<Text> lines = new ArrayList<>();
        lines.add(Text.literal("Christmas Party").formatted(Formatting.RED, Formatting.BOLD));
        lines.add(Text.literal("Oyuncu: " + ClientState.online + "/" + ClientState.max).formatted(Formatting.WHITE));
        lines.add(Text.literal("Durum: " + ClientState.state.displayName()).formatted(Formatting.YELLOW));
        if (!ClientState.gameName.isEmpty()) {
            lines.add(Text.literal("Oyun: " + ClientState.gameName).formatted(Formatting.AQUA));
        }
        switch (ClientState.state) {
            case COUNTDOWN -> lines.add(Text.literal("Başlıyor: " + ClientState.secondsLeft + " sn")
                    .formatted(Formatting.GOLD));
            case RUNNING -> {
                lines.add(Text.literal("Kalan: " + ClientState.secondsLeft + " sn").formatted(Formatting.GREEN));
                lines.add(Text.literal(ClientState.isParticipant ? "Rolün: katılımcı" : "Rolün: izleyici")
                        .formatted(Formatting.GRAY));
            }
            case ENDING -> lines.add(Text.literal("Lobiye dönülüyor: " + ClientState.secondsLeft + " sn")
                    .formatted(Formatting.GRAY));
            default -> {
            }
        }
        if (!ClientState.lines.isEmpty()) {
            lines.add(Text.literal("------------").formatted(Formatting.DARK_GRAY));
            lines.addAll(ClientState.lines);
        }

        TextRenderer font = mc.textRenderer;
        int x = 6;
        int y = 6;
        int width = 0;
        for (Text t : lines) {
            width = Math.max(width, font.getWidth(t));
        }
        int height = lines.size() * (font.fontHeight + 2) + 2;
        context.fill(x - 3, y - 3, x + width + 4, y + height, 0x80000000);
        int ty = y;
        for (Text t : lines) {
            context.drawTextWithShadow(font, t, x, ty, 0xFFFFFF);
            ty += font.fontHeight + 2;
        }
        String music = ClientMusic.hudLine();
        if (music != null && ClientSettings.musicHudVisible) {
            context.drawTextWithShadow(font, Text.literal(music).formatted(Formatting.LIGHT_PURPLE), x, ty + 6, 0xFFFFFF);
        }
    }
}
