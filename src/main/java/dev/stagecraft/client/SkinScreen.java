package dev.stagecraft.client;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;

/** Pick a skin PNG from your stagecraft_skins folder, or drop a PNG file onto this window. */
final class SkinScreen extends StageScreen {
    private final String character;
    private int page;

    SkinScreen(String character) { super("Skin for " + character); this.character = character; }

    private void wear(String name) {
        StageClient.command("stage set " + character + " skin file:" + name);
        StageClient.command("stage sync character:" + character);
    }
    /** Uploads, then asks to wear it; the server saves the file before it handles the command. */
    void use(Path file) {
        String name = SkinClient.upload(file);
        if (name != null) wear(name);
    }

    @Override
    public void onFilesDrop(List<Path> files) {
        files.stream().filter(f -> f.toString().toLowerCase().endsWith(".png")).findFirst().ifPresent(this::use);
    }

    @Override
    protected void init() {
        button(width - 60, 4, 50, "Back", () -> minecraft.setScreen(new CharacterScreen(character)));
        button(10, 22, 130, "Open skins folder", () -> {
            try { Files.createDirectories(SkinClient.folder()); } catch (java.io.IOException ignored) {}
            Util.getPlatform().openPath(SkinClient.folder());
        });
        button(144, 22, 130, "Back to normal skin", () -> {
            StageClient.command("stage set " + character + " skin none");
            StageClient.command("stage sync character:" + character);
        });
        var files = SkinClient.localFiles();
        int rows = Math.max(1, (height - 90) / 20);
        page = Math.max(0, Math.min(page, (files.size() - 1) / rows));
        for (int i = 0; i < rows && page * rows + i < files.size(); i++) {
            String f = files.get(page * rows + i);
            button(10, 46 + i * 20, Math.min(300, width - 20), f, () -> use(SkinClient.folder().resolve(f)));
        }
        if (files.size() > rows) {
            button(width - 60, height - 25, 22, "<", () -> { page--; rebuildWidgets(); });
            button(width - 34, height - 25, 22, ">", () -> { page++; rebuildWidgets(); });
        }
    }

    @Override
    void overlay(GuiGraphics g, int mouseX, int mouseY) {
        if (SkinClient.localFiles().isEmpty())
            g.drawString(font, "Drop a 64x64 skin .png onto this window, or put files in the skins folder.", 10, 50, 0xFFCCCCCC);
        g.drawString(font, "Name a file ending in _slim for the slim-arm model.", 10, height - 14, 0xFF888888);
    }
}
