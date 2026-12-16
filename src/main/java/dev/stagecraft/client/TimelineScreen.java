package dev.stagecraft.client;

import com.google.gson.JsonObject;
import dev.stagecraft.client.Widgets.Flat;
import net.minecraft.client.gui.GuiGraphics;

/** One row per track, plus cues, camera cuts and markers. Click the ruler to scrub; drag a clip to move it. */
final class TimelineScreen extends StageScreen {
    private static final int LEFT = 76, TROW = 13;
    private static final String[] RIBBON = {"Transport", "Clip", "Keys", "Library"};
    private static String ribbon = "Transport";
    private static final String[] POSES = {"crouch", "stand", "swim", "sleep", "spin"};
    /** Ruler bottom; depends on how many rows the tool buttons need. */
    int top = 96;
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

    TimelineScreen() { super("Timeline", "Timeline"); cursor = StageClient.state.has("tick") ? StageClient.state.get("tick").getAsInt() : cursor; }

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

    private int unit, cellX;
    /** Starts a row of buttons that share the width by weight. */
    private void strip(int count, int units) { unit = Math.max(8, (width - 16 - 2 * (count - 1)) / units); cellX = 8; }
    private void cell(int weight, String label, Runnable run) { cell(weight, label, Flat.NORMAL, run); }
    private void cell(int weight, String label, int kind, Runnable run) {
        addRenderableWidget(new Flat(cellX, 66, unit * weight, H, label, kind, run));
        cellX += unit * weight + 2;
    }

    private int bottom() { return height - 24; }

    @Override
    void build() {
        int tw = 56;
        for (int i = 0; i < RIBBON.length; i++) {
            String r = RIBBON[i];
            addRenderableWidget(new Flat(8 + i * (tw + 2), 48, tw, 16, r, r.equals(ribbon) ? Flat.TAB_ON : Flat.TAB, () -> { ribbon = r; rebuildWidgets(); }));
        }
        top = 96;
        switch (ribbon) {
            case "Clip" -> {
                strip(8, 16);
                cell(2, "Trim in", () -> { var t = track(); if (t != null) edit("trim " + selected + " " + local(t) + " -1"); });
                cell(2, "Trim out", () -> { var t = track(); if (t != null) edit("trim " + selected + " " + t.get("trimStart").getAsInt() + " " + local(t)); });
                cell(2, "Untrim", () -> edit("trim " + selected + " 0 -1"));
                cell(2, "Slower", () -> { var t = track(); if (t != null) edit("speed " + selected + " " + t.get("speed").getAsDouble() * 0.8); });
                cell(2, "Faster", () -> { var t = track(); if (t != null) edit("speed " + selected + " " + t.get("speed").getAsDouble() * 1.25); });
                cell(2, "Copy", () -> edit("copy " + selected + " " + selected + "_c" + cursor));
                cell(2, "Mute", () -> edit("pause " + selected));
                cell(2, "Delete", Flat.DANGER, () -> edit("delete " + selected));
            }
            case "Keys" -> {
                strip(7, 15);
                cell(2, "Key here", () -> { var t = track(); if (t != null) edit("keyhere " + selected + " " + local(t)); });
                cell(2, "Turn key", () -> {
                    var t = track();
                    var me = minecraft.player;
                    if (t != null && me != null)
                        edit("rotkey " + selected + " " + local(t) + " " + Math.round(me.getYRot() % 360) + " " + Math.round(me.getXRot()));
                });
                int w = unit * 3;
                cycle(cellX, 66, w, "Pose", POSES[pose], POSES, v -> { pose = java.util.Arrays.asList(POSES).indexOf(v); rebuildWidgets(); });
                cellX += w + 2;
                cell(2, "Pose key", () -> { var t = track(); if (t != null) edit("posekey " + selected + " " + local(t) + " " + POSES[pose]); });
                cell(2, "Move key", () -> { var t = track(); if (t != null && key >= 0) { edit("movekey " + selected + " " + key + " " + local(t)); key = local(t); } });
                cell(2, "Copy key", () -> { var t = track(); if (t != null && key >= 0) edit("copykey " + selected + " " + key + " " + local(t)); });
                cell(2, "Del key", Flat.DANGER, () -> { if (key >= 0) edit("delkey " + selected + " " + key); key = -1; });
            }
            case "Library" -> {
                strip(5, 10);
                cell(2, "Undo", () -> StageClient.act("stage undo"));
                cell(2, "Redo", () -> StageClient.act("stage redo"));
                cell(2, "Marker", () -> StageClient.act("stage marker m" + cursor));
                cell(2, "Save clip", () -> { if (track() != null) StageClient.act("stage clip save " + selected + "_clip" + cursor + " " + selected); });
                cell(2, "Paste clip", () -> {
                    var t = track();
                    if (t != null) StageClient.act("stage clip append " + selected + "_clip" + cursor + " " + str(t, "actor"));
                });
            }
            default -> {
                strip(8, 12);
                cell(2, "Play", Flat.PRIMARY, () -> StageClient.act("stage resume"));
                cell(2, "Pause", () -> StageClient.act("stage pause"));
                cell(2, "Restart", () -> StageClient.act("stage restart"));
                cell(2, "0.5x", () -> StageClient.act("stage speed 0.5"));
                cell(1, "1x", () -> StageClient.act("stage speed 1"));
                cell(1, "2x", () -> StageClient.act("stage speed 2"));
                cell(1, "+", () -> { pixelsPerSecond = Math.min(200, pixelsPerSecond * 1.5); });
                cell(1, "-", () -> { pixelsPerSecond = Math.max(2, pixelsPerSecond / 1.5); });
            }
        }
    }

    @Override
    void overlay(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, font.plainSubstrByWidth(String.format("%.2fs  %s%s", cursor / 20.0, selected.isEmpty() ? "no clip selected" : selected, key >= 0 ? "  key@" + key : ""), width - 250), 244, 52, GOLD, false);
        int bottom = bottom();
        g.fill(LEFT, top - 10, width - 6, top, 0xFF303040);
        double step = pixelsPerSecond >= 40 ? 1 : pixelsPerSecond >= 10 ? 5 : 20;
        for (double s = Math.ceil(scroll / step) * step; x(s * 20) < width - 6; s += step) {
            g.fill(x(s * 20), top - 10, x(s * 20) + 1, bottom, 0x40FFFFFF);
            g.drawString(font, (int) s + "s", x(s * 20) + 2, top - 9, 0xFFAAAAAA);
        }
        var tracks = array("tracks");
        var groups = array("groups");
        int groupRows = Math.min(3, groups.size());
        int rows = Math.max(1, (bottom - top - TROW * (2 + groupRows)) / TROW);
        for (int i = 0; i < rows && firstRow + i < tracks.size(); i++) {
            JsonObject t = tracks.get(firstRow + i).getAsJsonObject();
            int y = top + 2 + i * TROW, off = t.get("offset").getAsInt();
            boolean on = str(t, "name").equals(selected);
            g.drawString(font, font.plainSubstrByWidth(str(t, "actor"), LEFT - 14), 8, y + 3, on ? 0xFFFFDD66 : 0xFFFFFFFF);
            clipped(g, x(off), y, x(off + t.get("duration").getAsInt()), y + TROW - 3, flag(t, "paused") ? 0xFF555555 : on ? 0xFF4F8FD0 : 0xFF335A80);
            t.getAsJsonArray("actions").forEach(e -> clipped(g, x(e.getAsInt()), y + 9, x(e.getAsInt()) + 2, y + TROW - 3, 0xFFFF7766));
            t.getAsJsonArray("keys").forEach(e -> clipped(g, x(e.getAsInt()) - 2, y, x(e.getAsInt()) + 2, y + 5, 0xFFFFDD66));
        }
        for (int i = 0; i < groupRows; i++) {
            JsonObject group = groups.get(i).getAsJsonObject();
            String who = (flag(group, "squad") ? "squad:" : "faction:") + str(group, "name");
            int gy = bottom - TROW * (2 + groupRows - i);
            g.drawString(font, font.plainSubstrByWidth(str(group, "name"), LEFT - 14), 8, gy + 3, 0xFFCC99FF);
            for (var e : array("cues")) {
                JsonObject c = e.getAsJsonObject();
                int tick = c.get("tick").getAsInt();
                if (tick >= 0 && str(c, "text").contains(who)) clipped(g, x(tick), gy, x(tick) + 4, gy + TROW - 3, 0xFFCC99FF);
            }
        }
        int y = bottom - TROW * 2;
        g.drawString(font, "cues", 8, y + 3, 0xFFAAFFAA);
        String hover = null;
        for (var e : array("cues")) {
            JsonObject c = e.getAsJsonObject();
            int tick = c.get("tick").getAsInt();
            if (tick < 0) continue;
            clipped(g, x(tick), y, x(tick) + 4, y + TROW - 3, 0xFF66DD66);
            if (mouseY >= y && mouseY < y + TROW && Math.abs(mouseX - x(tick)) < 5) hover = str(c, "name") + ": " + str(c, "text");
        }
        y += TROW;
        g.drawString(font, "cameras", 8, y + 3, 0xFFFFAA66);
        JsonObject cuts = StageClient.state.getAsJsonObject("cuts");
        if (cuts != null) for (var e : cuts.entrySet()) {
            int tick = Integer.parseInt(e.getKey());
            clipped(g, x(tick), y, x(tick) + 3, y + TROW - 3, 0xFFFFAA66);
            if (x(tick) > LEFT) g.drawString(font, e.getValue().getAsString(), x(tick) + 5, y + 3, 0xFFFFDDBB);
        }
        JsonObject markers = StageClient.state.getAsJsonObject("markers");
        if (markers != null) for (var e : markers.entrySet()) {
            int mx = x(e.getValue().getAsInt());
            if (mx > LEFT && mx < width - 6) g.drawString(font, "▼", mx - 3, top - 10, 0xFFFF66FF);
        }
        if (x(cursor) >= LEFT && x(cursor) < width - 6) g.fill(x(cursor), top - 10, x(cursor) + 1, bottom, 0xFFFF3333);
        if (hover != null) g.drawString(font, font.plainSubstrByWidth(hover, width - 16), 8, height - 12, 0xFFCCFFCC);
        else g.drawString(font, font.plainSubstrByWidth("Click ruler: scrub.  Drag clip: move.  Wheel: scroll.  Ctrl+wheel: zoom.  Shift+wheel: rows.", width - 16), 8, height - 12, DIM, false);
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
        int row = (int) Math.floor((my - top - 2) / TROW) + firstRow;
        if (my >= top && my < bottom() - TROW * (2 + Math.min(3, array("groups").size())) && row >= 0 && row < tracks.size()) {
            JsonObject t = tracks.get(row).getAsJsonObject();
            selected = str(t, "name");
            key = -1;
            var keys = t.getAsJsonArray("keys");
            for (int i = 0; i < keys.size(); i++)
                if (Math.abs(mx - x(keys.get(i).getAsInt())) <= 3 && my < top + 2 + (row - firstRow) * TROW + 7)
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
