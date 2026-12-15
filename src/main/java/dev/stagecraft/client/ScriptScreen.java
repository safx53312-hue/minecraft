package dev.stagecraft.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.client.gui.GuiGraphics;

/** Timed and conditional steps of one script. @self in a command means the performer. */
final class ScriptScreen extends StageScreen {
    private final String performer;
    private String script;
    private String when = "at";

    ScriptScreen(String performer, String script) { super("Script"); this.performer = performer; this.script = script; }

    private JsonArray steps() {
        JsonObject all = StageClient.state.getAsJsonObject("scripts");
        return all == null || !all.has(script) ? new JsonArray() : all.getAsJsonObject(script).getAsJsonArray("steps");
    }

    @Override
    protected void init() {
        button(width - 60, 4, 50, "Back", () -> minecraft.setScreen(new CharacterScreen(performer)));
        var name = box(10, 23, 140, script, "script name");
        button(154, 22, 40, "Open", () -> { if (!name.getValue().isBlank()) { script = name.getValue().trim(); rebuildWidgets(); } });
        button(198, 22, 56, "Assign", () -> StageClient.act("stage script " + script + " assign " + performer));
        button(258, 22, 60, "Preview", () -> { StageClient.command("stage script " + script + " preview " + performer); onClose(); });
        var steps = steps();
        int rows = Math.max(1, (height - 120) / 18);
        for (int i = 0; i < Math.min(rows, steps.size()); i++) {
            int index = i;
            button(10, 46 + i * 18, 20, "x", () -> StageClient.act("stage script " + script + " remove " + index));
        }
        int y = height - 52;
        button(10, y, 90, "Type: " + when, () -> {
            when = next(when, "at", "hit", "died", "leader_down", "order", "phase", "health_below", "near");
            rebuildWidgets();
        });
        var arg = box(104, y + 1, 110, when.equals("at") ? "0" : "", when.equals("at") ? "seconds" : "who / value");
        var command = box(10, height - 28, width - 80, "", "command, for example: stage say @self Hold the line!");
        button(width - 66, height - 29, 56, "Add", () -> {
            String c = command.getValue().trim(), a = arg.getValue().trim();
            if (c.isEmpty()) return;
            String head = when.equals("at") ? "at " + (a.isEmpty() ? "0" : a) : "when " + when + " " + (a.isEmpty() ? performer : a);
            StageClient.act("stage script " + script + " " + head + " : " + c);
        });
    }

    @Override
    void overlay(GuiGraphics g, int mouseX, int mouseY) {
        var steps = steps();
        int rows = Math.max(1, (height - 120) / 18);
        for (int i = 0; i < Math.min(rows, steps.size()); i++) {
            JsonObject s = steps.get(i).getAsJsonObject();
            String head = str(s, "when").isEmpty() ? "at " + s.get("tick").getAsInt() / 20.0 + "s" : "when " + str(s, "when") + " " + str(s, "arg");
            g.drawString(font, font.plainSubstrByWidth(head + " : " + str(s, "command"), width - 44), 36, 51 + i * 18, 0xFFDDDDDD);
        }
        if (steps.isEmpty()) g.drawString(font, "No steps yet.", 36, 51, 0xFF888888);
    }
}
