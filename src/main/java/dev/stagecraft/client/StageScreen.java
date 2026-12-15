package dev.stagecraft.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

abstract class StageScreen extends Screen {
    StageScreen(String title) { super(Component.literal(title)); }

    @Override public boolean isPauseScreen() { return false; }

    void refresh() { rebuildWidgets(); }
    /** Lowered by crowded screens on small windows. */
    int buttonHeight = 18;

    Button button(int x, int y, int w, String label, Runnable run) {
        return addRenderableWidget(Button.builder(Component.literal(label), b -> run.run()).bounds(x, y, w, buttonHeight).build());
    }
    EditBox box(int x, int y, int w, String value, String hint) {
        EditBox e = new EditBox(font, x, y, w, buttonHeight - 2, Component.literal(hint));
        e.setMaxLength(200);
        e.setValue(value);
        e.setHint(Component.literal(hint));
        return addRenderableWidget(e);
    }
    static JsonArray array(String key) {
        return StageClient.state.has(key) ? StageClient.state.getAsJsonArray(key) : new JsonArray();
    }
    static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null || e.isJsonNull() ? "" : e.getAsString();
    }
    static boolean flag(JsonObject o, String key) { return o.has(key) && o.get(key).getAsBoolean(); }
    static String next(String current, String... values) {
        for (int i = 0; i < values.length; i++) if (values[i].equals(current)) return values[(i + 1) % values.length];
        return values[0];
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        g.drawString(font, title, 10, 8, 0xFFFFFFFF);
        overlay(g, mouseX, mouseY);
    }
    void overlay(GuiGraphics g, int mouseX, int mouseY) {}
}
