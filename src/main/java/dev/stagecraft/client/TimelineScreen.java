package dev.stagecraft.client;

import com.google.gson.JsonObject;
import net.minecraft.client.gui.GuiGraphics;

/** One row per track, plus cues, camera cuts and markers. Click the ruler to scrub; drag a clip to move it. */
final class TimelineScreen extends StageScreen {
    private static final int LEFT = 90, ROW = 16;
    /** Ruler bottom; depends on how many rows the tool buttons need. */
    int top = 88;
    private int toolX, toolY;
    private static double pixelsPerSecond = 20, scroll;
    private static int cursor;
    private static String selected = "";
    private int firstRow;
    /** Recorded tick of the chosen keyframe on the selected clip, or -1. */
    private static int key = -1;
    private static int pose;
    private boolean scrubbing;
    private String dragging;
    private int dragFrom, dragOffset;

    TimelineScreen() { super("Timeline"); cursor = StageClient.state.has("tick") ? StageClient.state.get("tick").getAsInt() : cursor; }

    private int x(double tick) { return (int) (LEFT + (tick / 20.0 - scroll) * pixelsPerSecond); }
    private int tickAt(double mx) { return Math.max(0, (int) Math.round(((mx - LEFT) / pixelsPerSecond + scroll) * 20)); }

    private JsonObject track() {
        for (var e : array("tracks")) if (str(e.getAsJsonObject(), "name").equals(selected)) return e.getAsJsonObject();
        return null;
    }
    /** The recorded tick of the selected clip under the cursor. */
    private int local(JsonObject t) {
        return Math.max(0, (int) (t.get("trimStart").getAsInt() + (cursor - t.get("offset").getAsInt()) * t.get("speed").getAsDouble()));
    }
    private void edit(String format) {
        if (track() != null) StageClient.act("stage track " + format);
    }

    @Override
    protected void init() {
        buttonHeight = 16;
        toolX = 10; toolY = 22;
        int bx = 0, y = 0;
        bx = tool(bx, y, 40, "Play", () -> StageClient.act("stage resume"));
        bx = tool(bx, y, 44, "Pause", () -> StageClient.act("stage pause"));
        bx = tool(bx, y, 46, "Restart", () -> StageClient.act("stage restart"));
        bx = tool(bx, y, 40, "x0.5", () -> StageClient.act("stage speed 0.5"));
        bx = tool(bx, y, 28, "x1", () -> StageClient.act("stage speed 1"));
        bx = tool(bx, y, 28, "x2", () -> StageClient.act("stage speed 2"));
        bx = tool(bx, y, 20, "+", () -> pixelsPerSecond = Math.min(200, pixelsPerSecond * 1.5));
        bx = tool(bx, y, 20, "-", () -> pixelsPerSecond = Math.max(2, pixelsPerSecond / 1.5));
        bx = tool(bx, y, 40, "Undo", () -> StageClient.act("stage undo"));
        bx = tool(bx, y, 40, "Redo", () -> StageClient.act("stage redo"));
        tool(bx, y, 56, "Marker", () -> StageClient.act("stage marker m" + cursor));
        bx = tool(bx, y, 56, "Trim in", () -> { var t = track(); if (t != null) edit("trim " + selected + " " + local(t) + " -1"); });
        bx = tool(bx, y, 56, "Trim out", () -> { var t = track(); if (t != null) edit("trim " + selected + " " + t.get("trimStart").getAsInt() + " " + local(t)); });
        bx = tool(bx, y, 50, "Untrim", () -> edit("trim " + selected + " 0 -1"));
        bx = tool(bx, y, 50, "Slower", () -> { var t = track(); if (t != null) edit("speed " + selected + " " + t.get("speed").getAsDouble() * 0.8); });
        bx = tool(bx, y, 50, "Faster", () -> { var t = track(); if (t != null) edit("speed " + selected + " " + t.get("speed").getAsDouble() * 1.25); });
        bx = tool(bx, y, 44, "Copy", () -> edit("copy " + selected + " " + selected + "_c" + cursor));
        bx = tool(bx, y, 50, "Delete", () -> edit("delete " + selected));
        bx = tool(bx, y, 44, "Mute", () -> edit("pause " + selected));
        bx = tool(bx, y, 62, "Key here", () -> {
            var t = track();
            if (t != null) edit("keyhere " + selected + " " + local(t));
        });
        tool(bx, y, 62, "Save clip", () -> { if (track() != null) StageClient.act("stage clip save " + selected + "_clip" + cursor + " " + selected); });
        bx = tool(bx, y, 62, "Key move", () -> { var t = track(); if (t != null && key >= 0) { edit("movekey " + selected + " " + key + " " + local(t)); key = local(t); } });
        bx = tool(bx, y, 62, "Key copy", () -> { var t = track(); if (t != null && key >= 0) edit("copykey " + selected + " " + key + " " + local(t)); });
        bx = tool(bx, y, 56, "Key del", () -> { if (key >= 0) edit("delkey " + selected + " " + key); key = -1; });
        bx = tool(bx, y, 56, "Turn key", () -> {
            var t = track();
            var me = minecraft.player;
            if (t != null && me != null)
                edit("rotkey " + selected + " " + local(t) + " " + Math.round(me.getYRot() % 360) + " " + Math.round(me.getXRot()));
        });
        String[] poses = {"crouch", "stand", "swim", "sleep", "spin"};
        bx = tool(bx, y, 78, "Pose: " + poses[pose], () -> {
            var t = track();
            if (t != null) edit("posekey " + selected + " " + local(t) + " " + poses[pose]);
        });
        bx = tool(bx, y, 20, ">", () -> { pose = (pose + 1) % poses.length; rebuildWidgets(); });
        tool(bx, y, 62, "Paste clip", () -> {
            var t = track();
            if (t != null) StageClient.act("stage clip append " + selected + "_clip" + cursor + " " + str(t, "actor"));
        });
        button(width - 60, 4, 50, "Back", () -> minecraft.setScreen(new DirectorScreen()));
    }
    /** Buttons flow left to right and wrap, so none ends up off a small window. */
    private int tool(int unusedX, int unusedY, int w, String label, Runnable run) {
        if (toolX + w > width - 10) { toolX = 10; toolY += 18; }
        button(toolX, toolY, w, label, run);
        toolX += w + 2;
        top = toolY + buttonHeight + 12;
        return toolX;
    }

    @Override
    void overlay(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, String.format("%.2fs  %s%s", cursor / 20.0, selected, key >= 0 ? "  key@" + key : ""), 80, 8, 0xFFFFDD66);
        int bottom = height - 30;
        g.fill(LEFT, top - 10, width - 6, top, 0xFF303040);
        double step = pixelsPerSecond >= 40 ? 1 : pixelsPerSecond >= 10 ? 5 : 20;
        for (double s = Math.ceil(scroll / step) * step; x(s * 20) < width - 6; s += step) {
            g.fill(x(s * 20), top - 10, x(s * 20) + 1, bottom, 0x40FFFFFF);
            g.drawString(font, (int) s + "s", x(s * 20) + 2, top - 9, 0xFFAAAAAA);
        }
        var tracks = array("tracks");
        var groups = array("groups");
        int groupRows = Math.min(3, groups.size());
        int rows = Math.max(1, (bottom - top - ROW * (2 + groupRows)) / ROW);
        for (int i = 0; i < rows && firstRow + i < tracks.size(); i++) {
            JsonObject t = tracks.get(firstRow + i).getAsJsonObject();
            int y = top + 2 + i * ROW, off = t.get("offset").getAsInt();
            boolean on = str(t, "name").equals(selected);
            g.drawString(font, font.plainSubstrByWidth(str(t, "actor"), LEFT - 14), 8, y + 3, on ? 0xFFFFDD66 : 0xFFFFFFFF);
            clipped(g, x(off), y, x(off + t.get("duration").getAsInt()), y + ROW - 3, flag(t, "paused") ? 0xFF555555 : on ? 0xFF4F8FD0 : 0xFF335A80);
            t.getAsJsonArray("actions").forEach(e -> clipped(g, x(e.getAsInt()), y + 9, x(e.getAsInt()) + 2, y + ROW - 3, 0xFFFF7766));
            t.getAsJsonArray("keys").forEach(e -> clipped(g, x(e.getAsInt()) - 2, y, x(e.getAsInt()) + 2, y + 5, 0xFFFFDD66));
        }
        for (int i = 0; i < groupRows; i++) {
            JsonObject group = groups.get(i).getAsJsonObject();
            String who = (flag(group, "squad") ? "squad:" : "faction:") + str(group, "name");
            int gy = bottom - ROW * (2 + groupRows - i);
            g.drawString(font, font.plainSubstrByWidth(str(group, "name"), LEFT - 14), 8, gy + 3, 0xFFCC99FF);
            for (var e : array("cues")) {
                JsonObject c = e.getAsJsonObject();
                int tick = c.get("tick").getAsInt();
                if (tick >= 0 && str(c, "text").contains(who)) clipped(g, x(tick), gy, x(tick) + 4, gy + ROW - 3, 0xFFCC99FF);
            }
        }
        int y = bottom - ROW * 2;
        g.drawString(font, "cues", 8, y + 3, 0xFFAAFFAA);
        String hover = null;
        for (var e : array("cues")) {
            JsonObject c = e.getAsJsonObject();
            int tick = c.get("tick").getAsInt();
            if (tick < 0) continue;
            clipped(g, x(tick), y, x(tick) + 4, y + ROW - 3, 0xFF66DD66);
            if (mouseY >= y && mouseY < y + ROW && Math.abs(mouseX - x(tick)) < 5) hover = str(c, "name") + ": " + str(c, "text");
        }
        y += ROW;
        g.drawString(font, "cameras", 8, y + 3, 0xFFFFAA66);
        JsonObject cuts = StageClient.state.getAsJsonObject("cuts");
        if (cuts != null) for (var e : cuts.entrySet()) {
            int tick = Integer.parseInt(e.getKey());
            clipped(g, x(tick), y, x(tick) + 3, y + ROW - 3, 0xFFFFAA66);
            if (x(tick) > LEFT) g.drawString(font, e.getValue().getAsString(), x(tick) + 5, y + 3, 0xFFFFDDBB);
        }
        JsonObject markers = StageClient.state.getAsJsonObject("markers");
        if (markers != null) for (var e : markers.entrySet()) {
            int mx = x(e.getValue().getAsInt());
            if (mx > LEFT && mx < width - 6) g.drawString(font, "▼", mx - 3, top - 10, 0xFFFF66FF);
        }
        if (x(cursor) >= LEFT && x(cursor) < width - 6) g.fill(x(cursor), top - 10, x(cursor) + 1, bottom, 0xFFFF3333);
        g.drawString(font, "Click ruler: scrub. Drag clip: move. Wheel: scroll. Ctrl: zoom. Shift: rows.", 8, height - 20, 0xFF888888);
        if (hover != null) g.drawString(font, font.plainSubstrByWidth(hover, width - 16), 8, height - 10, 0xFFCCFFCC);
    }
    private void clipped(GuiGraphics g, int x1, int y1, int x2, int y2, int color) {
        int a = Math.max(LEFT, x1), b = Math.min(width - 6, Math.max(x2, x1 + 1));
        if (b > a) g.fill(a, y1, b, y2, color);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx, my, button)) return true;
        if (mx >= LEFT && my >= top - 10 && my < top) { scrubbing = true; cursor = tickAt(mx); return true; }
        var tracks = array("tracks");
        int row = (int) Math.floor((my - top - 2) / ROW) + firstRow;
        if (my >= top && my < height - 30 - ROW * (2 + Math.min(3, array("groups").size())) && row >= 0 && row < tracks.size()) {
            JsonObject t = tracks.get(row).getAsJsonObject();
            selected = str(t, "name");
            key = -1;
            var keys = t.getAsJsonArray("keys");
            for (int i = 0; i < keys.size(); i++)
                if (Math.abs(mx - x(keys.get(i).getAsInt())) <= 3 && my < top + 2 + (row - firstRow) * ROW + 7)
                    key = t.getAsJsonArray("localKeys").get(i).getAsInt();
            if (key >= 0) return true;
            if (mx >= LEFT) { dragging = selected; dragFrom = tickAt(mx); dragOffset = t.get("offset").getAsInt(); }
            return true;
        }
        return false;
    }
    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (scrubbing) { cursor = tickAt(mx); return true; }
        var t = track();
        if (dragging != null && t != null) {
            t.addProperty("offset", Math.max(0, dragOffset + tickAt(mx) - dragFrom));
            return true;
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }
    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (scrubbing) { scrubbing = false; StageClient.act("stage seek " + cursor / 20.0); return true; }
        if (dragging != null) {
            var t = track();
            if (t != null && t.get("offset").getAsInt() != dragOffset) edit("offset " + dragging + " " + t.get("offset").getAsInt());
            dragging = null;
            return true;
        }
        return super.mouseReleased(mx, my, button);
    }
    @Override
    public boolean mouseScrolled(double mx, double my, double horizontal, double vertical) {
        if (hasControlDown()) pixelsPerSecond = Math.max(2, Math.min(200, pixelsPerSecond * (vertical > 0 ? 1.2 : 1 / 1.2)));
        else if (hasShiftDown()) firstRow = Math.max(0, Math.min(Math.max(0, array("tracks").size() - 1), firstRow - (int) Math.signum(vertical)));
        else scroll = Math.max(0, scroll - vertical * 40 / pixelsPerSecond);
        return true;
    }
}
