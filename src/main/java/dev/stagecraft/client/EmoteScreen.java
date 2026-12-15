package dev.stagecraft.client;

/** Quick gestures for the character you are playing; they are captured if you are recording. */
final class EmoteScreen extends StageScreen {
    EmoteScreen() { super("Emotes"); }

    @Override
    protected void init() {
        String[] all = {"nod", "shake", "bow", "point", "clap", "wave", "kneel", "lie", "stand",
            "stagger", "stumble", "fall", "push", "injured", "recover"};
        for (int i = 0; i < all.length; i++) {
            String kind = all[i];
            button(width / 2 - 123 + (i % 3) * 82, 30 + (i / 3) * 20, 80, kind, () -> {
                StageClient.command("stage gesture me " + kind);
                onClose();
            });
        }
        var line = box(width / 2 - 123, 138, 196, "", "say a line");
        button(width / 2 + 77, 137, 46, "Say", () -> {
            if (!line.getValue().isBlank()) StageClient.command("stage say me " + line.getValue().trim());
            onClose();
        });
    }
}
