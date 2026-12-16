package dev.stagecraft.client;

import net.minecraft.client.gui.GuiGraphics;

/** Quick gestures for the character you are playing; they are captured if you are recording. */
final class EmoteScreen extends StageScreen {
    EmoteScreen() { super("Emotes", ""); hub = false; }

    @Override
    void build() {
        String[] all = {"nod", "shake", "bow", "point", "clap", "wave", "kneel", "lie", "stand",
            "stagger", "stumble", "fall", "push", "injured", "recover"};
        int bw = 70, x0 = width / 2 - (bw * 3 + 4) / 2;
        for (int i = 0; i < all.length; i++) {
            String kind = all[i];
            button(x0 + (i % 3) * (bw + 2), 40 + (i / 3) * ROW, bw, Widgets.pretty(kind), () -> {
                StageClient.command("stage gesture me " + kind);
                onClose();
            });
        }
        int y = 40 + 5 * ROW + 6;
        var line = box(x0, y, bw * 3 - 46, "", "say a line");
        button(x0 + bw * 3 - 42, y, 46, "Say", Widgets.Flat.PRIMARY, () -> {
            if (!line.getValue().isBlank()) StageClient.command("stage say me " + line.getValue().trim());
            onClose();
        });
    }

    @Override
    void overlay(GuiGraphics g, int mouseX, int mouseY) {
        g.drawCenteredString(font, "Emotes", width / 2, 24, ACCENT);
    }
}
