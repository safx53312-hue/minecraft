package dev.stagecraft.client;

import com.google.gson.JsonObject;

/** Shared settings for a faction or squad. */
final class GroupScreen extends StageScreen {
    private final String name;

    GroupScreen(String name) { super("Group " + name); this.name = name; }

    private JsonObject me() {
        for (var e : array("groups")) if (str(e.getAsJsonObject(), "name").equals(name)) return e.getAsJsonObject();
        return null;
    }
    private void set(String what) { StageClient.act("stage group " + name + " set " + what); }

    @Override
    protected void init() {
        button(width - 60, 4, 50, "Back", () -> minecraft.setScreen(new DirectorScreen()));
        JsonObject g = me();
        if (g == null) return;
        int y = 22;
        text(y, "leader", str(g, "leader"), "leader name");
        text(y += 20, "enemy", "", "add enemy faction");
        text(y += 20, "ally", "", "add allied faction");
        text(y += 20, "tag", "", "shared tag (+x / -x)");
        text(y += 20, "morale", g.has("morale") ? g.get("morale").getAsString() : "0.7", "morale 0-1");
        cycle(y += 22, "Mood", str(g, "mood"), "mood", "CALM", "ALERT", "CONFIDENT", "ANGRY", "AFRAID", "CONFUSED", "GRIEVING", "CELEBRATORY");
        cycle(y += 20, "Difficulty", str(g, "difficulty"), "difficulty", "BEGINNER", "INTERMEDIATE", "ADVANCED", "EXPERT");
        cycle(y += 20, "Style", str(g, "style"), "style", "AUTO", "SWORD", "AXE_SHIELD", "TRIDENT", "BOW", "CROSSBOW", "MACE");
        cycle(y += 20, "Broken morale", str(g, "onBroken"), "onbroken", "flee", "desperate", "protect");
        cycle(y += 20, "Members on death", "set...", "death", "REMAIN_DEAD", "RESPAWN", "RETURN_HOME", "RESET_WITH_SCENE", "REMOVE");

        var at = box(354, 23, 66, "10", "sec");
        String[] orders = {"ADVANCE", "HOLD", "RETREAT", "REGROUP", "DEFEND", "ATTACK_ENEMIES"};
        for (int i = 0; i < orders.length; i++) {
            String order = orders[i];
            button(354, 42 + i * 20, 66, (order.equals("ATTACK_ENEMIES") ? "attack" : order.toLowerCase()) + " @", () -> {
                String who = (flag(g, "squad") ? "squad:" : "faction:") + name;
                String sec = at.getValue().trim();
                // one order per group per time: replace what was there
                if (!sec.isEmpty()) StageClient.command("stage cue delete " + name + "_" + sec.replace('.', '_'));
                if (!sec.isEmpty()) StageClient.act("stage cue " + name + "_" + sec.replace('.', '_') + " TIME " + sec + " : stage order " + who + " " + order);
            });
        }
        String[] shapes = {"FILE", "ROWS", "LINE", "WEDGE", "CIRCLE", "RING"};
        for (int i = 0; i < shapes.length; i++) {
            String s = shapes[i];
            button(240, 22 + i * 20, 52, s, () -> set("formation " + s));
        }
        String[] objectives = {"defend", "capture", "escort", "escape", "rescue"};
        for (int i = 0; i < objectives.length; i++) {
            String o = objectives[i];
            button(296, 22 + i * 20, 54, o, () -> set("objective " + o));
        }
    }
    private void text(int y, String key, String value, String hint) {
        var field = box(10, y + 1, 190, value, hint);
        button(204, y, 30, "OK", () -> { if (!field.getValue().isBlank()) set(key + " " + field.getValue().trim()); });
    }
    private void cycle(int y, String label, String value, String key, String... values) {
        button(10, y, 224, label + ": " + (value.isEmpty() ? "-" : value), () -> set(key + " " + next(value, values)));
    }

    @Override
    void overlay(net.minecraft.client.gui.GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, "Shape", 240, 10, 0xFFAAAAAA);
        g.drawString(font, "Goal here", 296, 10, 0xFFAAAAAA);
        g.drawString(font, "Order at sec", 354, 10, 0xFFAAAAAA);
    }
}
