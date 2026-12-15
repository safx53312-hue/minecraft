package dev.stagecraft.client;

import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;

/** Scene playback, the cast list, groups, cameras and settings. */
final class DirectorScreen extends StageScreen {
    private int page;
    private String tab = "Cast";

    DirectorScreen() { super("Director"); }

    @Override
    protected void init() {
        String[] top = {"Start", "Pause", "Resume", "Stop", "Reset", "Set start", "Rehearse"};
        String[] cmd = {"start", "stage pause", "stage resume", "stage stop", "stage reset", "stage setstart", "stage rehearse"};
        int w = Math.max(44, (width - 20) / top.length - 2);
        for (int i = 0; i < top.length; i++) {
            String c = cmd[i];
            button(10 + i * (w + 2), 22, w, top[i], () -> StageClient.act(c));
        }
        String[] tabs = {"Cast", "Groups", "Cameras", "Settings"};
        for (int i = 0; i < tabs.length; i++) {
            String t = tabs[i];
            button(10 + i * 62, 44, 60, t.equals(tab) ? "[" + t + "]" : t, () -> { tab = t; page = 0; rebuildWidgets(); });
        }
        button(width - 90, 44, 80, "Timeline", () -> minecraft.setScreen(new TimelineScreen()));
        button(width - 168, 44, 76, "Stop REC", () -> StageClient.act("stage record stop"));

        switch (tab) {
            case "Cast" -> list(array("bots").asList().stream().map(e -> e.getAsJsonObject()).toList(), (o, y) -> {
                String name = str(o, "name");
                button(10, y, 110, name, () -> minecraft.setScreen(new CharacterScreen(name)));
                button(124, y, 46, "Act", () -> { StageClient.command("stage control " + name); onClose(); });
                button(172, y, 46, "Record", () -> { StageClient.command("stage record start " + name); onClose(); });
                button(220, y, 46, "Preview", () -> { StageClient.command("stage record preview " + name); onClose(); });
            });
            case "Groups" -> list(array("groups").asList().stream().map(e -> e.getAsJsonObject()).toList(), (o, y) -> {
                String name = str(o, "name");
                button(10, y, 110, name, () -> minecraft.setScreen(new GroupScreen(name)));
                String sel = (flag(o, "squad") ? "squad:" : "faction:") + name;
                String[] calls = {"charge", "hold", "fall_back", "protect", "regroup", "stop"};
                for (int i = 0; i < calls.length; i++) {
                    String c = calls[i];
                    button(124 + i * 52, y, 50, c, () -> StageClient.act("stage call " + c + " " + sel));
                }
            });
            case "Cameras" -> {
                button(width - 120, 66, 110, "Stop camera", () -> StageClient.command("stage camera stop"));
                button(width - 120, 86, 110, "Free camera", () -> { StageClient.command("stage camera free"); onClose(); });
                button(width - 120, 106, 110, "Show markers", () -> StageClient.command("stage markers on"));
                button(width - 120, 126, 110, "Hide markers", () -> StageClient.command("stage markers off"));
                List<JsonObject> shots = new ArrayList<>();
                array("cameras").forEach(e -> { JsonObject o = new JsonObject(); o.add("name", e); shots.add(o); });
                list(shots, (o, y) -> {
                    String name = str(o, "name");
                    button(10, y, 140, "Play " + name, () -> { StageClient.command("stage camera play " + name); onClose(); });
                    button(154, y, 50, "Delete", () -> StageClient.act("stage camera delete " + name));
                });
                var newShot = box(10, height - 24, 100, "shot1", "shot name");
                var seconds = box(114, height - 24, 40, "0", "sec");
                button(158, height - 25, 110, "Add key from here", () -> StageClient.act("stage camera key " + newShot.getValue() + " " + seconds.getValue()));
            }
            default -> settings();
        }
    }

    private interface Row { void add(JsonObject o, int y); }
    private void list(List<JsonObject> items, Row row) {
        int rows = Math.max(1, (height - 100) / 20);
        page = Math.max(0, Math.min(page, (items.size() - 1) / rows));
        for (int i = 0; i < rows && page * rows + i < items.size(); i++) row.add(items.get(page * rows + i), 68 + i * 20);
        if (items.size() > rows) {
            button(width - 60, height - 25, 22, "<", () -> { page--; rebuildWidgets(); });
            button(width - 34, height - 25, 22, ">", () -> { page++; rebuildWidgets(); });
        }
    }

    private void settings() {
        JsonObject s = StageClient.state.getAsJsonObject("settings");
        if (s == null) return;
        toggle(68, "Friendly fire", flag(s, "friendlyFire"), "friendlyfire");
        toggle(88, "Cinematic combat", flag(s, "cinematic"), "cinematic");
        toggle(108, "Explosions break blocks", flag(s, "blockDamage"), "blockdamage");
        toggle(128, "Sneak+swap stops REC", flag(s, "shiftSwapStops"), "stopkey");
        cycle(148, "When stopped", str(s, "onStop"), "onstop", "PAUSE", "KEEP", "DESPAWN_TEMPORARY", "RESET");
        cycle(168, "When you leave", str(s, "onLeave"), "onleave", "PAUSE", "KEEP", "DESPAWN_TEMPORARY", "RESET");
        cycle(188, "A death", str(s, "onDeath"), "ondeath", "CONTINUE", "PAUSE", "STOP");
        button(240, 68, 150, "Scene default death: " + str(s, "defaultDeath"), () -> StageClient.act("stage config death "
            + next(str(s, "defaultDeath"), "REMAIN_DEAD", "RESPAWN", "RETURN_HOME", "RESET_WITH_SCENE", "REMOVE")));
        cycle(208, "While recording, others", str(s, "duringRecording"), "duringrecording", "normal", "tracks", "still");
    }
    private void toggle(int y, String label, boolean value, String key) {
        button(10, y, 220, label + ": " + (value ? "on" : "off"), () -> StageClient.act("stage config " + key + " " + (value ? "off" : "on")));
    }
    private void cycle(int y, String label, String value, String key, String... values) {
        button(10, y, 220, label + ": " + value, () -> StageClient.act("stage config " + key + " " + next(value, values)));
    }

    @Override
    void overlay(GuiGraphics g, int mouseX, int mouseY) {
        JsonObject s = StageClient.state;
        if (!s.has("tick")) return;
        g.drawString(font, (flag(s, "playing") ? flag(s, "paused") ? "paused" : "playing" : "stopped")
            + "  " + s.get("tick").getAsInt() / 20 + "s  phase " + s.get("phase").getAsInt(), 70, 8, 0xFFAAAAAA);
        if (!tab.equals("Cast")) return;
        int rows = Math.max(1, (height - 100) / 20);
        var bots = array("bots");
        for (int i = 0; i < rows && page * rows + i < bots.size(); i++) {
            JsonObject o = bots.get(page * rows + i).getAsJsonObject();
            g.drawString(font, str(o, "doing") + "  " + str(o, "faction"), 272, 73 + i * 20, 0xFFCCCCCC);
        }
    }
}
