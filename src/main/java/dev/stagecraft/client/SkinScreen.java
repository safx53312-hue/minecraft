package dev.stagecraft.client;

import dev.stagecraft.client.Widgets.Flat;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;

/** Pick a skin PNG from your stagecraft_skins folder, or drop a PNG file onto this window. */
final class SkinScreen extends StageScreen {
    private final String character;
    private int page;

    SkinScreen(String character) { super("Skin for " + character, "Cast"); this.character = character; }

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
    void build() {
        button(8, 50, 74, "< " + character, () -> minecraft.setScreen(new CharacterScreen(character)));
        button(86, 50, 100, "Open skins folder", () -> {
            try { Files.createDirectories(SkinClient.folder()); } catch (java.io.IOException ignored) {}
            Util.getPlatform().openPath(SkinClient.folder());
        });
        button(190, 50, 100, "Normal skin", () -> {
            StageClient.command("stage set " + character + " skin none");
            StageClient.command("stage sync character:" + character);
        });
        var files = SkinClient.localFiles();
        int rows = Math.max(1, (height - 74 - 18) / ROW);
        page = Math.max(0, Math.min(page, (files.size() - 1) / rows));
        for (int i = 0; i < rows && page * rows + i < files.size(); i++) {
            String f = files.get(page * rows + i);
            button(8, 74 + i * ROW, Math.min(300, width - 16), f, () -> use(SkinClient.folder().resolve(f)));
        }
        if (files.size() > rows) {
            button(width - 56, height - 22, 22, "<", () -> { page--; rebuildWidgets(); });
            button(width - 30, height - 22, 22, ">", () -> { page++; rebuildWidgets(); });
        }
    }

    @Override
    void overlay(GuiGraphics g, int mouseX, int mouseY) {
        if (SkinClient.localFiles().isEmpty())
            g.drawString(font, "Drop a 64x64 skin .png onto this window, or put files in the skins folder.", 10, 78, TEXT, false);
        g.drawString(font, "A file name ending in _slim uses the slim-arm model.", 10, height - 14, DIM, false);
    }
}
