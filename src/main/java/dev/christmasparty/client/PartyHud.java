package dev.christmasparty.client;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.ArrayList;
import java.util.List;

/** Sol ustte kucuk durum paneli: oyuncu sayisi, durum, kalan sure. */
public final class PartyHud {
    private PartyHud() {
    }

    public static void render(DrawContext context, float tickDelta) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!ClientState.connected || mc.options.hudHidden || mc.player == null) return;

        List<Text> lines = new ArrayList<>();
        lines.add(Text.literal("Christmas Party").formatted(Formatting.RED, Formatting.BOLD));
        lines.add(Text.literal("Oyuncu: " + ClientState.online + "/" + ClientState.max).formatted(Formatting.WHITE));
        lines.add(Text.literal("Durum: " + ClientState.state.displayName()).formatted(Formatting.YELLOW));
        switch (ClientState.state) {
            case COUNTDOWN -> lines.add(Text.literal("Basliyor: " + ClientState.secondsLeft + " sn")
                    .formatted(Formatting.GOLD));
            case RUNNING -> {
                lines.add(Text.literal("Kalan: " + ClientState.secondsLeft + " sn").formatted(Formatting.GREEN));
                lines.add(Text.literal(ClientState.isParticipant ? "Rolun: katilimci" : "Rolun: izleyici")
                        .formatted(Formatting.GRAY));
            }
            case ENDING -> lines.add(Text.literal("Lobiye donuluyor: " + ClientState.secondsLeft + " sn")
                    .formatted(Formatting.GRAY));
            default -> {
            }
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
    }
}
