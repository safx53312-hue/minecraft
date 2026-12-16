package dev.stagecraft.client;

import com.google.gson.JsonObject;
import dev.stagecraft.client.Widgets.Flat;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;

/** The hub: Cast, Groups, Scene, Cameras and Settings pages under one header. */
final class DirectorScreen extends StageScreen {
    private final String page;
    private static String filter = "";
    private static int scroll;
    private static String spawnName = "", spawnCount = "1", groupName = "", noteName = "take1", shotName = "shot1", shotSeconds = "0";
    private EditBox search;
    private boolean dirty;
    private int visible = 1, total;

    DirectorScreen() { this("Cast"); }
    DirectorScreen(String page) { super("Director", page); this.page = page; }

    private void config(String key, String value) { StageClient.act("stage config " + key + " " + value); }

    @Override
    void build() {
        switch (page) {
            case "Groups" -> groups();
            case "Scene" -> scene();
            case "Cameras" -> cameras();
            case "Settings" -> settings();
            default -> cast();
        }
    }

    // ---- Cast ----
    private void cast() {
        int y = 50;
        EditBox name = box(8, y, 100, spawnName, "name");
        name.setResponder(v -> spawnName = v);
        EditBox count = box(110, y, 30, spawnCount, "x");
        count.setResponder(v -> spawnCount = v);
        tip(button(142, y, 46, "Spawn", Flat.PRIMARY, () -> {
            String n = name.getValue().trim(), c = count.getValue().trim();
            if (!n.isEmpty()) StageClient.act("stage spawn " + n + (c.isEmpty() || c.equals("1") ? "" : " " + c));
        }), "Create a character; a count makes name1, name2...");
        tip(button(190, y, 54, "Get egg", () -> StageClient.act("stage egg")), "An NPC spawn egg for placing characters by hand");
        search = box(252, y, width - 260, filter, "search cast");
        search.setResponder(v -> { if (!v.equals(filter)) { filter = v; scroll = 0; dirty = true; } });

        List<JsonObject> rows = new ArrayList<>();
        for (JsonObject o : objects("bots")) if (str(o, "name").toLowerCase().contains(filter.toLowerCase())) rows.add(o);
        total = rows.size();
        int top = 74;
        visible = Math.max(1, (height - top - 4) / ROW);
        scroll = Math.max(0, Math.min(scroll, Math.max(0, total - visible)));
        int actions = 34 + 34 + 48 + 4;
        for (int i = 0; i < visible && scroll + i < total; i++) {
            JsonObject o = rows.get(scroll + i);
            String n = str(o, "name");
            int ry = top + i * ROW;
            button(8, ry, 92, n, () -> minecraft.setScreen(new CharacterScreen(n)));
            int tx = 104, room = width - 8 - actions - 8 - tx;
            label(tx, ry + 4, font.plainSubstrByWidth(Widgets.pretty(str(o, "mode")), 44), flag(o, "present") ? GOLD : DIM);
            String info = str(o, "doing") + (str(o, "faction").isEmpty() ? "" : "  [" + str(o, "faction") + "]");
            label(tx + 48, ry + 4, font.plainSubstrByWidth(info, Math.max(10, room - 48)), DIM);
            int ax = width - 8 - actions;
            tip(button(ax, ry, 34, "Act", () -> { StageClient.command("stage control " + n); onClose(); }), "Play as this character");
            tip(button(ax + 36, ry, 34, "Rec", Flat.DANGER, () -> { StageClient.command("stage record start " + n); onClose(); }), "Record a performance as this character");
            tip(button(ax + 72, ry, 48, "Preview", () -> { StageClient.command("stage record preview " + n); onClose(); }), "Replay the recording");
        }
        if (rows.isEmpty()) label(10, top + 4, filter.isEmpty() ? "No characters yet. Type a name above and press Spawn." : "No match.", DIM);
    }

    // ---- Groups ----
    private void groups() {
        int y = 50;
        label(8, y + 4, "New", DIM);
        EditBox name = box(32, y, 120, groupName, "faction or squad name");
        name.setResponder(v -> groupName = v);
        tip(button(156, y, 56, "Faction", () -> { if (!name.getValue().isBlank()) StageClient.act("stage group " + name.getValue().trim() + " faction"); }), "Create a faction: every member fights the same side");
        tip(button(214, y, 46, "Squad", () -> { if (!name.getValue().isBlank()) StageClient.act("stage group " + name.getValue().trim() + " squad"); }), "Create a squad: a small group inside a faction");
        List<JsonObject> rows = objects("groups");
        total = rows.size();
        int top = 74;
        visible = Math.max(1, (height - top - 4) / ROW);
        scroll = Math.max(0, Math.min(scroll, Math.max(0, total - visible)));
        String[] calls = {"charge", "hold", "fall_back", "protect", "regroup", "stop"};
        String[] names = {"Charge", "Hold", "Retreat", "Protect", "Regroup", "Stop"};
        int bw = (width - 8 - 104 - 8) / calls.length - 2;
        for (int i = 0; i < visible && scroll + i < total; i++) {
            JsonObject g = rows.get(scroll + i);
            String n = str(g, "name");
            String sel = (flag(g, "squad") ? "squad:" : "faction:") + n;
            int ry = top + i * ROW;
            button(8, ry, 96, (flag(g, "squad") ? "◆ " : "⚑ ") + n, () -> minecraft.setScreen(new GroupScreen(n)));
            for (int k = 0; k < calls.length; k++) {
                String c = calls[k];
                tip(button(108 + k * (bw + 2), ry, bw, names[k], () -> StageClient.act("stage call " + c + " " + sel)), "Battle call: " + names[k].toLowerCase() + " for " + n);
            }
        }
        if (rows.isEmpty()) label(10, top + 4, "No groups yet. Name one above, then make it a faction or squad.", DIM);
    }

    // ---- Scene ----
    private void scene() {
        int half = (width - 24) / 2, x2 = 16 + half;
        card(8, 50, half, 100, "Playback tools");
        String[][] tools = {{"Restart", "stage restart", "Run the scene from the beginning"}, {"Set start", "stage setstart", "Remember where everyone stands now as the start"},
            {"Rehearse", "stage rehearse", "Play without recording"}, {"Next phase", "stage phase next", "Advance the battle phase"},
            {"Cleanup", "stage cleanup", "Remove dropped items and arrows"}, {"Continuity", "stage continuity", "Keep the current positions and gear as the new setup"}};
        int bw = (half - 20) / 2;
        for (int i = 0; i < tools.length; i++) {
            String[] t = tools[i];
            tip(button(14 + (i % 2) * (bw + 4), 66 + (i / 2) * 26, bw, t[0], () -> StageClient.act(t[1])), t[2]);
        }
        card(x2, 50, half, 100, "Takes and scenes");
        EditBox n = box(x2 + 6, 66, half - 12, noteName, "name");
        n.setResponder(v -> noteName = v);
        String[][] saves = {{"Save take", "take save"}, {"Load take", "take load"}, {"Save scene", "scene save"}, {"Load scene", "scene load"}};
        for (int i = 0; i < saves.length; i++) {
            String[] sv = saves[i];
            button(x2 + 6 + (i % 2) * (bw + 4), 86 + (i / 2) * 20, bw, sv[0], () -> {
                String nm = n.getValue().trim();
                if (nm.isEmpty()) return;
                StageClient.act("stage " + sv[1] + " " + nm + (sv[1].equals("scene save") ? " force" : ""));
            });
        }
        button(x2 + 6, 126, bw, "List takes", () -> StageClient.command("stage take list"));
        button(x2 + 10 + bw, 126, bw, "List scenes", () -> StageClient.command("stage scene list"));
        int cy = 156;
        card(8, cy, width - 16, height - cy - 6, "Cues and markers");
        int y = cy + 16;
        int lines = Math.max(1, (height - y - 10) / 10);
        for (JsonObject c : objects("cues")) {
            if (lines-- <= 0) break;
            label(14, y, font.plainSubstrByWidth(str(c, "name") + "  " + str(c, "text"), width - 30), TEXT);
            y += 10;
        }
        JsonObject marks = StageClient.state.getAsJsonObject("markers");
        if (marks != null) for (var e : marks.entrySet()) {
            if (lines-- <= 0) break;
            label(14, y, "▼ " + e.getKey() + "  " + e.getValue().getAsInt() / 20.0 + "s", 0xFFFF88FF);
            y += 10;
        }
        if (y == cy + 16) label(14, y, "No cues or markers yet.", DIM);
    }

    // ---- Cameras ----
    private void cameras() {
        int right = 150, listW = width - 16 - right - 8;
        card(8, 50, listW, height - 56, "Shots");
        List<String> shots = new ArrayList<>();
        array("cameras").forEach(e -> shots.add(e.getAsString()));
        int top = 68;
        visible = Math.max(1, (height - top - 4) / ROW);
        total = shots.size();
        scroll = Math.max(0, Math.min(scroll, Math.max(0, total - visible)));
        for (int i = 0; i < visible && scroll + i < total; i++) {
            String s = shots.get(scroll + i);
            int ry = top + i * ROW;
            button(14, ry, listW - 74, "Play  " + s, Flat.PRIMARY, () -> { StageClient.command("stage camera play " + s); onClose(); });
            button(14 + listW - 70, ry, 58, "Delete", Flat.DANGER, () -> StageClient.act("stage camera delete " + s));
        }
        if (shots.isEmpty()) label(14, top + 2, "No shots yet. Add one from where you stand.", DIM);
        int x = 8 + listW + 8;
        card(x, 50, right, height - 56, "Tools");
        button(x + 6, 66, right - 12, "Stop camera", () -> StageClient.command("stage camera stop"));
        tip(button(x + 6, 66 + ROW, right - 12, "Free camera", () -> { StageClient.command("stage camera free"); onClose(); }), "Fly around without a body");
        button(x + 6, 66 + ROW * 2, (right - 16) / 2, "Markers on", () -> StageClient.command("stage markers on"));
        button(x + 10 + (right - 16) / 2, 66 + ROW * 2, (right - 16) / 2, "Off", () -> StageClient.command("stage markers off"));
        label(x + 6, 66 + ROW * 3 + 4, "Add a shot here", DIM);
        EditBox s = box(x + 6, 66 + ROW * 4, right - 52, shotName, "shot");
        s.setResponder(v -> shotName = v);
        EditBox sec = box(x + right - 44, 66 + ROW * 4, 38, shotSeconds, "sec");
        sec.setResponder(v -> shotSeconds = v);
        button(x + 6, 66 + ROW * 5, right - 12, "Add key", Flat.PRIMARY, () -> {
            if (!s.getValue().isBlank()) StageClient.act("stage camera key " + s.getValue().trim() + " " + (sec.getValue().isBlank() ? "0" : sec.getValue().trim()));
        });
    }

    // ---- Settings ----
    private void settings() {
        JsonObject s = StageClient.state.getAsJsonObject("settings");
        if (s == null) { label(10, 54, "Waiting for the server...", DIM); return; }
        int half = (width - 24) / 2, x2 = 16 + half;
        card(8, 50, half, 124, "Safety and recording");
        int y = 66;
        tip(toggle(14, y, half - 12, "Friendly fire", flag(s, "friendlyFire"), v -> config("friendlyfire", v ? "on" : "off")), "Characters on the same side can hurt each other");
        tip(toggle(14, y += ROW, half - 12, "Cinematic combat", flag(s, "cinematic"), v -> config("cinematic", v ? "on" : "off")), "Characters only take damage from attacks, not falls or fire");
        tip(toggle(14, y += ROW, half - 12, "Explosions break blocks", flag(s, "blockDamage"), v -> config("blockdamage", v ? "on" : "off")), "Off protects the set");
        tip(toggle(14, y += ROW, half - 12, "Shift+swap stops REC", flag(s, "shiftSwapStops"), v -> config("stopkey", v ? "on" : "off")), "Sneak and press the swap-hands key to stop recording");
        tip(cycle(14, y += ROW, half - 12, "While recording", str(s, "duringRecording"), new String[]{"normal", "tracks", "still"},
            v -> config("duringrecording", v)), "What the other characters do while you record");
        card(x2, 50, half, 124, "When things happen");
        y = 66;
        tip(cycle(x2 + 6, y, half - 12, "Scene stops", str(s, "onStop"), new String[]{"PAUSE", "KEEP", "DESPAWN_TEMPORARY", "RESET"}, v -> config("onstop", v)), "What happens to characters when the scene stops");
        tip(cycle(x2 + 6, y += ROW, half - 12, "You leave", str(s, "onLeave"), new String[]{"PAUSE", "KEEP", "DESPAWN_TEMPORARY", "RESET"}, v -> config("onleave", v)), "What happens when the director disconnects");
        tip(cycle(x2 + 6, y += ROW, half - 12, "A death", str(s, "onDeath"), new String[]{"CONTINUE", "PAUSE", "STOP"}, v -> config("ondeath", v)), "Does a death pause or stop the scene");
        tip(cycle(x2 + 6, y += ROW, half - 12, "Dead characters", str(s, "defaultDeath"),
            new String[]{"REMAIN_DEAD", "RESPAWN", "RETURN_HOME", "RESET_WITH_SCENE", "REMOVE"}, v -> config("death", v)), "Default for every character; each can override it");
        label(x2 + 6, y + ROW + 4, "Click the left edge to go back one value.", DIM);
    }

    @Override
    public void tick() {
        if (dirty) {
            dirty = false;
            rebuildWidgets();
            if (search != null) { setFocused(search); search.setFocused(true); }
        }
    }

    @Override
    void overlay(GuiGraphics g, int mouseX, int mouseY) {
        boolean list = page.equals("Cast") || page.equals("Groups") || page.equals("Cameras");
        if (list && total > visible) {
            int top = page.equals("Cameras") ? 68 : 74, h = visible * ROW;
            int bar = Math.max(8, h * visible / total), at = top + (h - bar) * scroll / Math.max(1, total - visible);
            g.fill(width - 5, top, width - 3, top + h, LINE);
            g.fill(width - 5, at, width - 3, at + bar, ACCENT);
        }
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double horizontal, double vertical) {
        if (total > visible) {
            int next = Math.max(0, Math.min(total - visible, scroll - (int) Math.signum(vertical)));
            if (next != scroll) { scroll = next; rebuildWidgets(); }
            return true;
        }
        return super.mouseScrolled(mx, my, horizontal, vertical);
    }
}
