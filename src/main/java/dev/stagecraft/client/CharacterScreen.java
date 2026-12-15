package dev.stagecraft.client;

import com.google.gson.JsonObject;

/** Everything about one character. */
final class CharacterScreen extends StageScreen {
    private String name;

    CharacterScreen(String name) { super(name); this.name = name; }

    private JsonObject me() {
        for (var e : array("bots")) if (str(e.getAsJsonObject(), "name").equals(name)) return e.getAsJsonObject();
        return null;
    }
    private void set(String key, String value) { StageClient.act("stage set " + name + " " + key + " " + value); }

    @Override
    protected void init() {
        JsonObject p = me();
        button(width - 60, 4, 50, "Back", () -> minecraft.setScreen(new DirectorScreen()));
        if (p == null) return;
        // nine rows of settings above three rows of actions, whatever the window height
        int step = Math.max(13, Math.min(20, (height - 90) / 9));
        buttonHeight = step - 2;
        int col = (width - 30) / 3, y = 22;
        cycle(10, y, col, "Mode", p, "mode", "NPC", "ACTOR");
        cycle(10, y += step, col, "Temperament", p, "temperament", "AGGRESSIVE", "CALM", "DESPERATE", "CONFIDENT", "CAUTIOUS", "FEARFUL", "LOYAL", "PROTECTIVE", "RECKLESS", "TACTICAL");
        cycle(10, y += step, col, "Strength", p, "capability", "WEAK", "NORMAL", "STRONG", "POWERFUL");
        cycle(10, y += step, col, "Difficulty", p, "difficulty", "BEGINNER", "INTERMEDIATE", "ADVANCED", "EXPERT", "CUSTOM");
        cycle(10, y += step, col, "Mood", p, "mood", "CALM", "ALERT", "CONFIDENT", "ANGRY", "AFRAID", "CONFUSED", "GRIEVING", "CELEBRATORY");
        cycle(10, y += step, col, "Style", p, "style", "AUTO", "SWORD", "AXE_SHIELD", "TRIDENT", "BOW", "CROSSBOW", "MACE");
        cycle(10, y += step, col, "Role", p, "role", "FIGHTER", "CHARGER", "DEFENDER", "RANGED", "GUARD", "SCOUT", "MEDIC", "PROTECTOR");
        cycle(10, y += step, col, "On death", p, "death", "REMAIN_DEAD", "RESPAWN", "RETURN_HOME", "RESET_WITH_SCENE", "REMOVE");

        int x = 15 + col;
        y = 22;
        onOff(x, y, col, "Present", p, "present");
        onOff(x, y += step, col, "Active", p, "active");
        onOff(x, y += step, col, "Playback", p, "playback");
        onOff(x, y += step, col, "Autonomous", p, "autonomous");
        onOff(x, y += step, col, "Frozen", p, "frozen");
        button(x, y += step, col, str(p, "targetLost").equals("HOLD") ? "Lost target: hold" : "Lost target: nearest",
            () -> set("targetlost", str(p, "targetLost").equals("HOLD") ? "NEAREST_ENEMY" : "HOLD"));
        cycleField(x, y += step, col, "Out of bounds", p, "outOfBounds", "outofbounds", "IGNORE", "RETURN_HOME", "FREEZE");

        x = 20 + col * 2;
        y = 22;
        text(x, y, col, "name", str(p, "name"), "name");
        text(x, y += step, col, "skin", str(p, "skin"), "skin: player name or file:png");
        text(x, y += step, col, "faction", str(p, "faction"), "faction");
        text(x, y += step, col, "squad", str(p, "squad"), "squad");
        text(x, y += step, col, "target", str(p, "target"), "target: player:Name");
        text(x, y += step, col, "tag", "", "tag: +x or -x");
        text(x, y += step, col, "kit", str(p, "kit"), "kit name");
        text(x, y += step, col, "lookat", str(p, "lookAt"), "look at");
        text(x, y += step, col, "script", str(p, "script"), "script name");

        int w = (width - 30) / 6, by = height - 66;
        button(10, by, w, "Inventory", () -> StageClient.command("stage menu " + name));
        button(12 + w, by, w, "Script", () -> minecraft.setScreen(new ScriptScreen(name, str(p, "script").isEmpty() ? name + "_script" : str(p, "script"))));
        String track = str(p, "track");
        button(14 + w * 2, by, w * 2, "Track: " + (track.isEmpty() ? "-" : track), () -> set("track", nextTrack(track)));
        button(18 + w * 4, by, w, "Save clip", () -> { if (!track.isEmpty()) StageClient.act("stage clip save " + name + "_clip " + track); });
        button(20 + w * 5, by, w, "Zone off", () -> set("zone", "none"));
        by += 20;
        button(10, by, w, "Act as", () -> { StageClient.command("stage control " + name); onClose(); });
        button(12 + w, by, w, "Leave", () -> { StageClient.command("stage release"); onClose(); });
        button(14 + w * 2, by, w, "Record", () -> { StageClient.command("stage record start " + name); onClose(); });
        button(16 + w * 3, by, w, "Stop REC", () -> StageClient.act("stage record stop"));
        button(18 + w * 4, by, w, "Preview", () -> { StageClient.command("stage record preview " + name); onClose(); });
        button(20 + w * 5, by, w, "Kit from me", () -> {
            StageClient.command("stage kit save " + name + "_kit");
            StageClient.act("stage kit apply " + name + "_kit " + name);
        });
        by += step;
        button(18 + w * 4, by, w, "Skin PNG", () -> minecraft.setScreen(new SkinScreen(name)));
        var other = box(10, by + 1, w * 2, "", "new name / template");
        button(14 + w * 2, by, w, "Duplicate", () -> { if (!other.getValue().isEmpty()) StageClient.act("stage duplicate " + name + " " + other.getValue()); });
        button(16 + w * 3, by, w, "Template", () -> StageClient.act("stage template save " + (other.getValue().isEmpty() ? name : other.getValue()) + " " + name));
        button(20 + w * 5, by, w, "Remove", () -> { StageClient.act("stage remove " + name); minecraft.setScreen(new DirectorScreen()); });
    }

    @Override
    public void onFilesDrop(java.util.List<java.nio.file.Path> files) {
        files.stream().filter(f -> f.toString().toLowerCase().endsWith(".png")).findFirst().ifPresent(f -> {
            String saved = SkinClient.upload(f);
            if (saved != null) set("skin", "file:" + saved);
        });
    }

    /** Choosing a saved recording is how it gets "loaded" onto this character. */
    private String nextTrack(String current) {
        var names = new java.util.ArrayList<String>();
        names.add("none");
        array("tracks").forEach(e -> names.add(str(e.getAsJsonObject(), "name")));
        return next(current.isEmpty() ? "none" : current, names.toArray(String[]::new));
    }

    private void cycle(int x, int y, int w, String label, JsonObject p, String key, String... values) {
        cycleField(x, y, w, label, p, key, key, values);
    }
    /** For settings whose state field and command word differ. */
    private void cycleField(int x, int y, int w, String label, JsonObject p, String field, String key, String... values) {
        String value = str(p, field);
        button(x, y, w, label + ": " + value, () -> set(key, next(value, values)));
    }
    private void onOff(int x, int y, int w, String label, JsonObject p, String key) {
        boolean v = flag(p, key);
        button(x, y, w, label + ": " + (v ? "on" : "off"), () -> set(key, v ? "off" : "on"));
    }
    /** A text field with an OK button; empty clears settings that can be cleared. */
    private void text(int x, int y, int w, String key, String value, String hint) {
        var field = box(x, y + 1, w - 26, value, hint);
        button(x + w - 24, y, 24, "OK", () -> {
            String v = field.getValue().trim();
            if (v.isEmpty() && (key.equals("name") || key.equals("tag") || key.equals("skin"))) return;
            set(key, v.isEmpty() ? "none" : v);
            if (key.equals("name")) minecraft.setScreen(new DirectorScreen());
        });
    }
}
