package dev.stagecraft.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.stagecraft.client.Widgets.Flat;
import net.minecraft.client.gui.GuiGraphics;

/** Timed and conditional steps of one script. @self in a command means the performer. */
final class ScriptScreen extends StageScreen {
    private static final String[] WHEN = {"at", "hit", "died", "leader_down", "order", "phase", "health_below", "near"};
    private final String performer;
    private String script;
    private static String when = "at";

    ScriptScreen(String performer, String script) { super("Script", "Cast"); this.performer = performer; this.script = script; }

    private JsonArray steps() {
        JsonObject all = StageClient.state.getAsJsonObject("scripts");
        return all == null || !all.has(script) ? new JsonArray() : all.getAsJsonObject(script).getAsJsonArray("steps");
    }

    @Override
    void build() {
        button(8, 50, 54, "< " + performer, () -> minecraft.setScreen(new CharacterScreen(performer)));
        var name = box(66, 50, 120, script, "script name");
        button(190, 50, 40, "Open", () -> { if (!name.getValue().isBlank()) { script = name.getValue().trim(); rebuildWidgets(); } });
        button(232, 50, 52, "Assign", Flat.PRIMARY, () -> StageClient.act("stage script " + script + " assign " + performer));
        button(286, 50, 56, "Preview", () -> { StageClient.command("stage script " + script + " preview " + performer); onClose(); });
        var steps = steps();
        int rows = Math.max(1, (height - 74 - 52) / 18);
        for (int i = 0; i < Math.min(rows, steps.size()); i++) {
            int index = i;
            button(8, 74 + i * 18, 16, "x", Flat.DANGER, () -> StageClient.act("stage script " + script + " remove " + index));
        }
        int y = height - 46;
        cycle(8, y, 140, "When", when, WHEN, v -> { when = v; rebuildWidgets(); });
        var arg = box(152, y, 80, when.equals("at") ? "0" : "", when.equals("at") ? "seconds" : "who / value");
        var command = box(8, height - 24, width - 80, "", "command, e.g. stage say @self Hold the line!");
        button(width - 66, height - 24, 58, "Add step", Flat.PRIMARY, () -> {
            String c = command.getValue().trim(), a = arg.getValue().trim();
            if (c.isEmpty()) return;
            String head = when.equals("at") ? "at " + (a.isEmpty() ? "0" : a) : "when " + when + " " + (a.isEmpty() ? performer : a);
            StageClient.act("stage script " + script + " " + head + " : " + c);
        });
    }

    @Override
    void overlay(GuiGraphics g, int mouseX, int mouseY) {
        var steps = steps();
        int rows = Math.max(1, (height - 74 - 52) / 18);
        for (int i = 0; i < Math.min(rows, steps.size()); i++) {
            JsonObject s = steps.get(i).getAsJsonObject();
            String head = str(s, "when").isEmpty() ? "at " + s.get("tick").getAsInt() / 20.0 + "s" : "when " + str(s, "when") + " " + str(s, "arg");
            g.drawString(font, font.plainSubstrByWidth(head + " : " + str(s, "command"), width - 44), 30, 78 + i * 18, TEXT, false);
        }
        if (steps.isEmpty()) g.drawString(font, "No steps yet. Add one below.", 10, 78, DIM, false);
    }
}
