package dev.stagecraft.client;

import com.google.gson.JsonObject;
import dev.stagecraft.client.Widgets.Flat;
import java.util.ArrayList;
import java.util.List;

/** Everything about one character, split into five tabs. */
final class CharacterScreen extends StageScreen {
    private static final String[] TABS = {"Identity", "Combat", "Tags", "Status", "Actions"};
    private static final String[] TAGS = {"follow-leader", "protect-leader", "guard-area", "attack-enemy-team",
        "attack-selected-player", "help-ally", "hold-position", "retreat-at-low-health"};
    private static String tab = "Identity";
    private static boolean confirmRemove;
    private static String otherName = "";
    private final String name;

    CharacterScreen(String name) { super(name, "Cast"); this.name = name; }

    private JsonObject me() {
        for (JsonObject o : objects("bots")) if (str(o, "name").equals(name)) return o;
        return null;
    }
    private void set(String key, String value) { StageClient.act("stage set " + name + " " + key + " " + value); }
    private void goCast() { confirmRemove = false; minecraft.setScreen(new DirectorScreen("Cast")); }

    @Override
    void build() {
        button(8, 50, 46, "< Cast", this::goCast);
        label(60, 54, name, GOLD);
        int tx = Math.max(130, 60 + font.width(name) + 10), tw = Math.min(56, (width - tx - 8) / TABS.length - 2);
        for (int i = 0; i < TABS.length; i++) {
            String t = TABS[i];
            addRenderableWidget(new Flat(tx + i * (tw + 2), 50, tw, H, t, t.equals(tab) ? Flat.TAB_ON : Flat.TAB, () -> { tab = t; confirmRemove = false; rebuildWidgets(); }));
        }
        JsonObject p = me();
        if (p == null) { label(10, 80, "This character no longer exists.", DIM); return; }
        int half = (width - 24) / 2, x1 = 8, x2 = 16 + half, y = 74;
        switch (tab) {
            case "Combat" -> {
                cyc(x1, y, half, "Temperament", p, "temperament", "AGGRESSIVE", "CALM", "DESPERATE", "CONFIDENT", "CAUTIOUS", "FEARFUL", "LOYAL", "PROTECTIVE", "RECKLESS", "TACTICAL");
                cyc(x1, y + ROW, half, "Strength", p, "capability", "WEAK", "NORMAL", "STRONG", "POWERFUL");
                cyc(x1, y + ROW * 2, half, "Difficulty", p, "difficulty", "BEGINNER", "INTERMEDIATE", "ADVANCED", "EXPERT", "CUSTOM");
                cyc(x1, y + ROW * 3, half, "Mood", p, "mood", "CALM", "ALERT", "CONFIDENT", "ANGRY", "AFRAID", "CONFUSED", "GRIEVING", "CELEBRATORY");
                cyc(x2, y, half, "Style", p, "style", "AUTO", "SWORD", "AXE_SHIELD", "TRIDENT", "BOW", "CROSSBOW", "MACE");
                cyc(x2, y + ROW, half, "Role", p, "role", "FIGHTER", "CHARGER", "DEFENDER", "RANGED", "GUARD", "SCOUT", "MEDIC", "PROTECTOR");
                field(x2, y + ROW * 2, half, "Target", str(p, "target"), "player:Name", v -> set("target", v.isEmpty() ? "none" : v));
                field(x2, y + ROW * 3, half, "Look at", str(p, "lookAt"), "mark or name", v -> set("lookat", v.isEmpty() ? "none" : v));
            }
            case "Tags" -> {
                for (int i = 0; i < TAGS.length; i++) {
                    String t = TAGS[i];
                    boolean on = has(p, "tags", t);
                    toggle(i < 4 ? x1 : x2, y + (i % 4) * ROW, half, Widgets.pretty(t.replace('-', '_')), on, v -> set("tag", (v ? "+" : "-") + t));
                }
                field(x1, y + ROW * 4 + 6, width - 16, "Custom tag", "", "+tag or -tag", v -> { if (!v.isEmpty()) set("tag", v.startsWith("+") || v.startsWith("-") ? v : "+" + v); });
            }
            case "Status" -> {
                String[][] flags = {{"Present", "present"}, {"Active", "active"}, {"Playback", "playback"}, {"Autonomous", "autonomous"}, {"Frozen", "frozen"}};
                for (int i = 0; i < flags.length; i++) {
                    String key = flags[i][1];
                    boolean on = flag(p, key);
                    toggle(x1, y + i * ROW, half, flags[i][0], on, v -> set(key, v ? "on" : "off"));
                }
                cyc(x2, y, half, "On death", p, "death", "REMAIN_DEAD", "RESPAWN", "RETURN_HOME", "RESET_WITH_SCENE", "REMOVE");
                cycle(x2, y + ROW, half, "Lost target", str(p, "targetLost"), new String[]{"NEAREST_ENEMY", "HOLD"}, v -> set("targetlost", v));
                cycle(x2, y + ROW * 2, half, "Out of bounds", str(p, "outOfBounds"), new String[]{"IGNORE", "RETURN_HOME", "FREEZE"}, v -> set("outofbounds", v));
                String track = str(p, "track");
                List<String> tracks = new ArrayList<>(List.of("none"));
                array("tracks").forEach(e -> tracks.add(str(e.getAsJsonObject(), "name")));
                tip(cycle(x2, y + ROW * 3, half, "Track", track.isEmpty() ? "none" : track, tracks.toArray(String[]::new), v -> set("track", v)), "The saved recording this character performs");
                button(x2, y + ROW * 4, (half - 4) / 2, "Edit script", () -> minecraft.setScreen(new ScriptScreen(name, str(p, "script").isEmpty() ? name + "_script" : str(p, "script"))));
                tip(button(x2 + (half + 4) / 2, y + ROW * 4, (half - 4) / 2, "Leave zone", () -> set("zone", "none")), "Stop confining this character to a zone");
            }
            case "Actions" -> actions(p, half, y);
            default -> {
                field(x1, y, half, "Name", str(p, "name"), "name", v -> {
                    if (v.isEmpty() || v.equals(name)) return;
                    set("name", v);
                    goCast();
                });
                field(x1, y + ROW, half, "Faction", str(p, "faction"), "faction", v -> set("faction", v.isEmpty() ? "none" : v));
                field(x1, y + ROW * 2, half, "Squad", str(p, "squad"), "squad", v -> set("squad", v.isEmpty() ? "none" : v));
                cyc(x1, y + ROW * 3, half, "Mode", p, "mode", "NPC", "ACTOR");
                field(x2, y, half, "Skin", str(p, "skin"), "file:name or blank", v -> set("skin", v.isEmpty() ? "none" : v));
                tip(button(x2, y + ROW, half, "Choose a skin PNG...", Flat.PRIMARY, () -> minecraft.setScreen(new SkinScreen(name))), "Pick or drop a 64x64 PNG");
                field(x2, y + ROW * 2, half, "Kit", str(p, "kit"), "kit name", v -> set("kit", v.isEmpty() ? "none" : v));
                tip(button(x2, y + ROW * 3, half, "Kit from my inventory", () -> {
                    StageClient.command("stage kit save " + name + "_kit");
                    StageClient.act("stage kit apply " + name + "_kit " + name);
                }), "Give this character what you are carrying");
            }
        }
    }

    private void actions(JsonObject p, int half, int y) {
        int w3 = (width - 20) / 3, x = 8;
        tip(button(x, y, w3, "Play as", Flat.PRIMARY, () -> { StageClient.command("stage control " + name); onClose(); }), "Take control of this character");
        button(x + w3 + 2, y, w3, "Return to me", () -> { StageClient.command("stage release"); onClose(); });
        tip(button(x + (w3 + 2) * 2, y, w3, "Edit inventory", () -> StageClient.command("stage menu " + name)), "Opens a chest with this character's gear");
        y += ROW;
        button(x, y, w3, "Record", Flat.DANGER, () -> { StageClient.command("stage record start " + name); onClose(); });
        button(x + w3 + 2, y, w3, "Stop REC", () -> StageClient.act("stage record stop"));
        button(x + (w3 + 2) * 2, y, w3, "Preview", () -> { StageClient.command("stage record preview " + name); onClose(); });
        y += ROW;
        String track = str(p, "track");
        tip(button(x, y, w3, "Save clip", () -> { if (!track.isEmpty()) StageClient.act("stage clip save " + name + "_clip " + track); }), "Keep this character's recording as a reusable clip");
        y += ROW + 6;
        label(8, y + 4, "New name", DIM);
        var other = box(64, y, width - 16 - 110 - 56, otherName, "copy or template name");
        other.setResponder(v -> otherName = v);
        int bx = width - 8 - 106;
        button(bx, y, 52, "Duplicate", () -> { if (!otherName.isBlank()) StageClient.act("stage duplicate " + name + " " + otherName.trim()); });
        button(bx + 54, y, 52, "Template", () -> StageClient.act("stage template save " + (otherName.isBlank() ? name : otherName.trim()) + " " + name));
        y += ROW + 6;
        button(8, y, 150, confirmRemove ? "Click again to remove" : "Remove character", Flat.DANGER, () -> {
            if (!confirmRemove) { confirmRemove = true; rebuildWidgets(); return; }
            confirmRemove = false;
            StageClient.act("stage remove " + name);
            minecraft.setScreen(new DirectorScreen("Cast"));
        });
    }

    private void cyc(int x, int y, int w, String label, JsonObject p, String key, String... values) {
        cycle(x, y, w, label, str(p, key), values, v -> set(key, v));
    }

    @Override
    public void onFilesDrop(List<java.nio.file.Path> files) {
        files.stream().filter(f -> f.toString().toLowerCase().endsWith(".png")).findFirst().ifPresent(f -> {
            String saved = SkinClient.upload(f);
            if (saved != null) set("skin", "file:" + saved);
        });
    }
}
