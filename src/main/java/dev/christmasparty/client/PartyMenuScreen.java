package dev.christmasparty.client;

import dev.christmasparty.client.music.ClientMusic;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.List;

/** B tusuyla acilan Christmas Party menusu: muzik sesi, sessiz, panel gorunumu. Oyunu duraklatmaz. */
public final class PartyMenuScreen extends Screen {
    private static final int W = 200;
    private static final int H = 20;
    private static final int GAP = 4;

    private int top;

    public PartyMenuScreen() {
        super(Text.literal("Christmas Party"));
    }

    @Override
    protected void init() {
        int x = this.width / 2 - W / 2;
        top = Math.max(20, this.height / 2 - 80);
        int y = top + 22;

        addDrawableChild(new VolumeSlider(x, y, W, H));
        y += H + GAP;

        addDrawableChild(ButtonWidget.builder(muteText(), b -> {
            ClientSettings.musicMuted = !ClientSettings.musicMuted;
            ClientSettings.save();
            b.setMessage(muteText());
        }).dimensions(x, y, W, H).build());
        y += H + GAP;

        addDrawableChild(ButtonWidget.builder(hudText(), b -> {
            ClientSettings.hudVisible = !ClientSettings.hudVisible;
            ClientSettings.save();
            b.setMessage(hudText());
        }).dimensions(x, y, W, H).build());
        y += H + GAP;

        addDrawableChild(ButtonWidget.builder(musicHudText(), b -> {
            ClientSettings.musicHudVisible = !ClientSettings.musicHudVisible;
            ClientSettings.save();
            b.setMessage(musicHudText());
        }).dimensions(x, y, W, H).build());
        y += H + GAP + 6;

        if (ClientState.isAdmin) {
            addDrawableChild(ButtonWidget.builder(Text.literal("Yönetici paneli (op)"), b ->
                    AdminScreen.open(net.minecraft.client.MinecraftClient.getInstance())).dimensions(x, y, W, H).build());
            y += H + GAP;
        }
        addDrawableChild(ButtonWidget.builder(Text.literal("Kapat"), b -> close())
                .dimensions(x, y, W, H).build());
    }

    private static Text muteText() {
        return Text.literal("Müzik: " + (ClientSettings.musicMuted ? "KAPALI" : "AÇIK"));
    }

    private static Text hudText() {
        return Text.literal("Oyun paneli: " + (ClientSettings.hudVisible ? "açık" : "kapalı"));
    }

    private static Text musicHudText() {
        return Text.literal("Çalan şarkı satırı: " + (ClientSettings.musicHudVisible ? "açık" : "kapalı"));
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (ChristmasPartyClient.menuKey != null && ChristmasPartyClient.menuKey.matchesKey(keyCode, scanCode)) {
            close();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        renderBackground(context);
        context.drawCenteredTextWithShadow(textRenderer, Text.literal("Christmas Party Ayarları")
                .formatted(Formatting.RED, Formatting.BOLD), this.width / 2, top + 4, 0xFFFFFF);
        super.render(context, mouseX, mouseY, delta);

        List<String> info = ClientMusic.menuInfo();
        int y = this.height / 2 + 62;
        for (String line : info) {
            context.drawCenteredTextWithShadow(textRenderer, Text.literal(line).formatted(Formatting.GRAY),
                    this.width / 2, y, 0xFFFFFF);
            y += textRenderer.fontHeight + 3;
        }
    }

    private static final class VolumeSlider extends SliderWidget {
        VolumeSlider(int x, int y, int width, int height) {
            super(x, y, width, height, Text.empty(), ClientSettings.musicVolume);
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            setMessage(Text.literal("Müzik sesi: %" + Math.round(this.value * 100)));
        }

        @Override
        protected void applyValue() {
            ClientSettings.musicVolume = (float) this.value;
        }

        @Override
        public void onRelease(double mouseX, double mouseY) {
            super.onRelease(mouseX, mouseY);
            ClientSettings.save();
        }
    }
}
