package dev.christmasparty.client;

import dev.christmasparty.client.music.ClientMusic;
import dev.christmasparty.network.NetIds;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.List;

/**
 * Yonetici paneli (yalnizca op / LAN ev sahibi gorur): oyun baslat/durdur/sec ve muzik kontrolu (gec, duraklat,
 * tekrar, karisik, sarki sec, toplu indirme). Butonlar komut calistirmaz; sunucuya "action" paketi yollar ve
 * sunucu yetkiyi yeniden kontrol eder. Oyunu duraklatmaz.
 */
public final class AdminScreen extends Screen {
    private static final int COL = 150;
    private static final int H = 20;
    private static final int GAP = 4;
    private static final int PAGE = 5;

    private static int tab; // 0 oyun, 1 muzik
    private static int trackPage;

    private int top;

    private AdminScreen() {
        super(Text.literal("Yönetici paneli"));
    }

    public static void open(MinecraftClient client) {
        ClientPlayNetworking.send(NetIds.ADMIN_REQUEST, PacketByteBufs.create());
        client.setScreen(new AdminScreen());
    }

    static void act(String action, String arg) {
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeString(action, 32);
        buf.writeString(arg, 64);
        ClientPlayNetworking.send(NetIds.ADMIN_ACTION, buf);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        top = Math.max(8, this.height / 2 - 105);
        int y = top + 18;

        addDrawableChild(ButtonWidget.builder(Text.literal(tab == 0 ? "[ Oyun ]" : "Oyun"), b -> {
            tab = 0;
            clearAndInit();
        }).dimensions(cx - COL - 2, y, COL, H).build());
        addDrawableChild(ButtonWidget.builder(Text.literal(tab == 1 ? "[ Müzik ]" : "Müzik"), b -> {
            tab = 1;
            clearAndInit();
        }).dimensions(cx + 2, y, COL, H).build());
        y += H + GAP + 6;

        if (tab == 0) {
            initGameTab(cx, y);
        } else {
            initMusicTab(cx, y);
        }
        addDrawableChild(ButtonWidget.builder(Text.literal("Kapat"), b -> close())
                .dimensions(cx - 50, this.height - H - 6, 100, H).build());
    }

    private void two(int cx, int y, String left, Runnable l, String right, Runnable r) {
        addDrawableChild(ButtonWidget.builder(Text.literal(left), b -> l.run())
                .dimensions(cx - COL - 2, y, COL, H).build());
        addDrawableChild(ButtonWidget.builder(Text.literal(right), b -> r.run())
                .dimensions(cx + 2, y, COL, H).build());
    }

    private void initGameTab(int cx, int y) {
        two(cx, y, "Seriyi başlat (rastgele)", () -> act("game.start", ""),
                "Tek başına test (force)", () -> act("game.startforce", ""));
        y += H + GAP;
        addDrawableChild(ButtonWidget.builder(Text.literal("Durdur / turu bitir"), b -> act("game.stop", ""))
                .dimensions(cx - COL - 2, y, COL * 2 + 4, H).build());
        y += H + GAP + 10;

        // Belirli oyunla basla (2 sutun)
        List<String[]> games = ClientState.adminGames;
        for (int i = 0; i < games.size(); i += 2) {
            String[] a = games.get(i);
            addDrawableChild(ButtonWidget.builder(Text.literal("▶ " + a[1]), b -> act("game.play", a[0]))
                    .dimensions(cx - COL - 2, y, COL, H).build());
            if (i + 1 < games.size()) {
                String[] c = games.get(i + 1);
                addDrawableChild(ButtonWidget.builder(Text.literal("▶ " + c[1]), b -> act("game.play", c[0]))
                        .dimensions(cx + 2, y, COL, H).build());
            }
            y += H + GAP;
        }
    }

    private void initMusicTab(int cx, int y) {
        two(cx, y, "⏮ Önceki", () -> act("music.prev", ""), "⏭ Geç", () -> act("music.skip", ""));
        y += H + GAP;
        two(cx, y, "⏸ Duraklat", () -> act("music.pause", ""), "▶ Devam", () -> act("music.resume", ""));
        y += H + GAP;
        String rep = switch (ClientMusic.repeatMode()) {
            case 0 -> "Tekrar: kapalı";
            case 1 -> "Tekrar: tek şarkı";
            default -> "Tekrar: tüm liste";
        };
        String nextRep = switch (ClientMusic.repeatMode()) {
            case 0 -> "one";
            case 1 -> "all";
            default -> "off";
        };
        boolean sh = ClientMusic.shuffleOn();
        two(cx, y, rep, () -> act("music.repeat", nextRep),
                "Karışık: " + (sh ? "açık" : "kapalı"), () -> act("music.shuffle", sh ? "off" : "on"));
        y += H + GAP;
        two(cx, y, "Klasörü yenile", () -> {
            act("music.reload", "");
            ClientPlayNetworking.send(NetIds.ADMIN_REQUEST, PacketByteBufs.create());
        }, "Toplu indirme (sync)", () -> act("music.sync", ""));
        y += H + GAP;
        two(cx, y, "Sync iptal", () -> act("music.synccancel", ""), "Durdur", () -> act("music.stop", ""));
        y += H + GAP + 6;

        List<String> tracks = ClientState.adminTracks;
        int pages = Math.max(1, (tracks.size() + PAGE - 1) / PAGE);
        trackPage = Math.max(0, Math.min(trackPage, pages - 1));
        for (int i = trackPage * PAGE; i < Math.min(tracks.size(), trackPage * PAGE + PAGE); i++) {
            int number = i + 1;
            String name = tracks.get(i);
            if (name.length() > 38) name = name.substring(0, 38) + "…";
            addDrawableChild(ButtonWidget.builder(Text.literal(number + ". " + name), b -> act("music.play", Integer.toString(number)))
                    .dimensions(cx - COL - 2, y, COL * 2 + 4, 16).build());
            y += 18;
        }
        if (pages > 1) {
            addDrawableChild(ButtonWidget.builder(Text.literal("◀"), b -> {
                trackPage--;
                clearAndInit();
            }).dimensions(cx - 60, y, 30, 16).build());
            addDrawableChild(ButtonWidget.builder(Text.literal("▶"), b -> {
                trackPage++;
                clearAndInit();
            }).dimensions(cx + 30, y, 30, 16).build());
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (ChristmasPartyClient.adminKey != null && ChristmasPartyClient.adminKey.matchesKey(keyCode, scanCode)) {
            close();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        renderBackground(context);
        context.drawCenteredTextWithShadow(textRenderer, Text.literal("Yönetici paneli (op)")
                .formatted(Formatting.GOLD, Formatting.BOLD), this.width / 2, top + 2, 0xFFFFFF);
        super.render(context, mouseX, mouseY, delta);

        int y = this.height - H - 18 - textRenderer.fontHeight;
        if (tab == 0) {
            String g = ClientState.gameName.isEmpty() ? "-" : ClientState.gameName;
            context.drawCenteredTextWithShadow(textRenderer, Text.literal("Durum: " + ClientState.state.displayName()
                    + " | Oyun: " + g).formatted(Formatting.GRAY), this.width / 2, y, 0xFFFFFF);
        } else {
            List<String> info = ClientMusic.menuInfo();
            for (int i = info.size() - 1; i >= 0; i--) {
                context.drawCenteredTextWithShadow(textRenderer, Text.literal(info.get(i)).formatted(Formatting.GRAY),
                        this.width / 2, y, 0xFFFFFF);
                y -= textRenderer.fontHeight + 2;
            }
        }
        if (ClientState.adminGames.isEmpty() && tab == 0) {
            context.drawCenteredTextWithShadow(textRenderer, Text.literal("(liste yükleniyor...)")
                    .formatted(Formatting.DARK_GRAY), this.width / 2, top + 90, 0xFFFFFF);
        }
    }
}
