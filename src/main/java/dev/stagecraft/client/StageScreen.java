package dev.stagecraft.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.stagecraft.client.Widgets.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Base of every Stagecraft screen: one header (pages and playback controls), then a page the subclass builds.
 * Screens only show server data and send ordinary commands.
 */
abstract class StageScreen extends Screen {
    static final int BG = 0xF00D1016, PANEL = 0xFF161B24, LINE = 0xFF2B3342;
    static final int TEXT = Widgets.TEXT, DIM = Widgets.DIM, ACCENT = Widgets.ACCENT, GOLD = 0xFFF2C14E, REC = 0xFFFF5555, GOOD = 0xFF58B368;
    static final int H = 16, ROW = 21;
    static final String[] NAV = {"Cast", "Groups", "Scene", "Cameras", "Timeline", "Settings"};

    private final String nav;
    /** False for small pop-ups that should not show the header. */
    boolean hub = true;
    private int transportEnd = 8;
    private final List<int[]> panels = new ArrayList<>();
    private final List<Object[]> labels = new ArrayList<>();
    private final Map<EditBox, Runnable> applies = new HashMap<>();

    StageScreen(String title, String nav) { super(Component.literal(title)); this.nav = nav; }

    @Override public boolean isPauseScreen() { return false; }
    void refresh() { rebuildWidgets(); }
    abstract void build();
    void overlay(GuiGraphics g, int mouseX, int mouseY) {}

    @Override
    protected final void init() {
        panels.clear(); labels.clear(); applies.clear();
        if (hub) header();
        build();
    }

    // ---- data ----
    static JsonArray array(String key) {
        return StageClient.state.has(key) && StageClient.state.get(key).isJsonArray() ? StageClient.state.getAsJsonArray(key) : new JsonArray();
    }
    static List<JsonObject> objects(String key) {
        List<JsonObject> out = new ArrayList<>();
        array(key).forEach(e -> { if (e.isJsonObject()) out.add(e.getAsJsonObject()); });
        return out;
    }
    static String str(JsonObject o, String key) {
        JsonElement e = o == null ? null : o.get(key);
        return e == null || e.isJsonNull() || !e.isJsonPrimitive() ? "" : e.getAsString();
    }
    static boolean flag(JsonObject o, String key) { return o != null && o.has(key) && o.get(key).isJsonPrimitive() && o.get(key).getAsBoolean(); }
    static boolean has(JsonObject o, String key, String value) {
        if (o == null || !o.has(key) || !o.get(key).isJsonArray()) return false;
        for (JsonElement e : o.getAsJsonArray(key)) if (e.getAsString().equals(value)) return true;
        return false;
    }

    // ---- header ----
    private void header() {
        int x = 66, w = Math.min(62, (width - x - 6) / NAV.length - 2);
        for (int i = 0; i < NAV.length; i++) {
            String n = NAV[i];
            addRenderableWidget(new Flat(x + i * (w + 2), 5, w, 15, n, n.equals(nav) ? Flat.TAB_ON : Flat.TAB, () -> go(n)));
        }
        boolean paused = StageClient.hud.has("paused") ? flag(StageClient.hud, "paused") : flag(StageClient.state, "paused");
        int bx = 8;
        bx = transport(bx, 40, "Start", Flat.PRIMARY, "start");
        bx = transport(bx, paused ? 50 : 46, paused ? "Resume" : "Pause", Flat.NORMAL, paused ? "stage resume" : "stage pause");
        bx = transport(bx, 36, "Stop", Flat.NORMAL, "stage stop");
        bx = transport(bx, 40, "Reset", Flat.NORMAL, "stage reset");
        if (StageClient.recording()) bx = transport(bx, 64, "Stop REC", Flat.DANGER, "stage record stop");
        transportEnd = bx;
    }
    private int transport(int x, int w, String label, int kind, String command) {
        addRenderableWidget(new Flat(x, 26, w, 15, label, kind, () -> StageClient.act(command)));
        return x + w + 2;
    }
    void go(String page) {
        StageClient.command("stage sync");
        minecraft.setScreen(page.equals("Timeline") ? new TimelineScreen() : new DirectorScreen(page));
    }

    // ---- building blocks ----
    Flat button(int x, int y, int w, String label, Runnable run) { return button(x, y, w, label, Flat.NORMAL, run); }
    Flat button(int x, int y, int w, String label, int kind, Runnable run) {
        return addRenderableWidget(new Flat(x, y, w, H, label, kind, run));
    }
    Cycle cycle(int x, int y, int w, String label, String value, String[] values, Consumer<String> change) {
        List<String> all = Arrays.asList(values);
        int at = all.indexOf(value == null ? "" : value);
        Runnable next = () -> change.accept(values[(at + 1) % values.length]);
        Runnable previous = () -> change.accept(values[(at - 1 + values.length) % values.length]);
        return addRenderableWidget(new Cycle(x, y, w, H, label, value, previous, next));
    }
    Toggle toggle(int x, int y, int w, String label, boolean on, Consumer<Boolean> change) {
        return addRenderableWidget(new Toggle(x, y, w, H, label, on, () -> change.accept(!on)));
    }
    EditBox box(int x, int y, int w, String value, String hint) {
        EditBox e = new EditBox(font, x, y, w, H, Component.literal(hint));
        e.setMaxLength(200);
        e.setValue(value == null ? "" : value);
        e.setHint(Component.literal(hint));
        return addRenderableWidget(e);
    }
    /** A labelled text box; Enter or OK applies it. */
    EditBox field(int x, int y, int w, String label, String value, String hint, Consumer<String> apply) {
        int lw = label.isEmpty() ? 0 : 56;
        if (lw > 0) label(x, y + 4, label, DIM);
        EditBox e = box(x + lw, y, w - lw - 20, value, hint);
        Runnable run = () -> apply.accept(e.getValue().trim());
        applies.put(e, run);
        button(x + w - 18, y, 18, "OK", Flat.PRIMARY, run);
        return e;
    }
    <T extends AbstractWidget> T tip(T widget, String text) {
        widget.setTooltip(Tooltip.create(Component.literal(text)));
        return widget;
    }
    void label(int x, int y, String text, int color) { labels.add(new Object[]{x, y, text, color}); }
    void panel(int x, int y, int w, int h) { panels.add(new int[]{x, y, w, h}); }
    /** A titled card. */
    void card(int x, int y, int w, int h, String title) {
        panel(x, y, w, h);
        if (!title.isEmpty()) label(x + 6, y + 4, title, ACCENT);
    }

    // ---- drawing ----
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        g.fill(0, 0, width, height, BG);
        if (hub) { g.fill(0, 0, width, 44, PANEL); g.fill(0, 44, width, 45, LINE); }
        for (int[] p : panels) {
            g.fill(p[0], p[1], p[0] + p[2], p[1] + p[3], PANEL);
            g.fill(p[0], p[1], p[0] + p[2], p[1] + 1, LINE);
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        if (hub) {
            g.drawString(font, "Stagecraft", 8, 9, ACCENT, false);
            status(g);
        }
        for (Object[] l : labels) g.drawString(font, (String) l[2], (int) l[0], (int) l[1], (int) l[3], false);
        overlay(g, mouseX, mouseY);
    }

    private void status(GuiGraphics g) {
        var hud = StageClient.hud;
        String text; int color;
        if (StageClient.recording()) { text = "REC  " + hud.get("recording").getAsString(); color = REC; }
        else if (flag(hud, "playing")) { text = (flag(hud, "paused") ? "Paused  " : "Playing  ") + hud.get("tick").getAsInt() / 20 + "s"; color = GOOD; }
        else { text = "Idle"; color = DIM; }
        text = font.plainSubstrByWidth(text, Math.max(20, width - transportEnd - 22));
        int x = width - 8 - font.width(text);
        g.fill(x - 12, 30, x - 6, 36, color);
        g.drawString(font, text, x, 29, color, false);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if ((key == 257 || key == 335) && getFocused() instanceof EditBox e && applies.containsKey(e)) {
            applies.get(e).run();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }
}
