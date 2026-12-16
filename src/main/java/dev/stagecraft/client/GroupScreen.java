package dev.stagecraft.client;

import com.google.gson.JsonObject;
import dev.stagecraft.client.Widgets.Flat;

/** Shared settings for one faction or squad: rules, formation and orders. */
final class GroupScreen extends StageScreen {
    private static final String[] TABS = {"Rules", "Formation", "Orders"};
    private static String tab = "Rules";
    private static String orderSeconds = "10";
    private final String name;

    GroupScreen(String name) { super("Group " + name, "Groups"); this.name = name; }

    private JsonObject me() {
        for (JsonObject o : objects("groups")) if (str(o, "name").equals(name)) return o;
        return null;
    }
    private void set(String what) { StageClient.act("stage group " + name + " set " + what); }

    @Override
    void build() {
        button(8, 50, 54, "< Groups", () -> minecraft.setScreen(new DirectorScreen("Groups")));
        label(68, 54, name, GOLD);
        int tx = Math.max(130, 68 + font.width(name) + 10), tw = Math.min(62, (width - tx - 8) / TABS.length - 2);
        for (int i = 0; i < TABS.length; i++) {
            String t = TABS[i];
            addRenderableWidget(new Flat(tx + i * (tw + 2), 50, tw, H, t, t.equals(tab) ? Flat.TAB_ON : Flat.TAB, () -> { tab = t; rebuildWidgets(); }));
        }
        JsonObject g = me();
        if (g == null) { label(10, 80, "This group no longer exists.", DIM); return; }
        int half = (width - 24) / 2, x1 = 8, x2 = 16 + half, y = 74;
        String who = (flag(g, "squad") ? "squad:" : "faction:") + name;
        switch (tab) {
            case "Formation" -> {
                label(x1, y - 2, "Shape", ACCENT);
                String[] shapes = {"FILE", "ROWS", "LINE", "WEDGE", "CIRCLE", "RING"};
                int bw = (width - 16) / 3 - 2;
                for (int i = 0; i < shapes.length; i++) {
                    String s = shapes[i];
                    button(8 + (i % 3) * (bw + 2), y + 10 + (i / 3) * ROW, bw, Widgets.pretty(s), () -> set("formation " + s));
                }
                label(x1, y + 10 + ROW * 2 + 4, "Goal at the marked spot", ACCENT);
                String[] goals = {"defend", "capture", "escort", "escape", "rescue"};
                int gw = (width - 16) / goals.length - 2;
                for (int i = 0; i < goals.length; i++) {
                    String o = goals[i];
                    button(8 + i * (gw + 2), y + 10 + ROW * 3, gw, Widgets.pretty(o), () -> set("objective " + o));
                }
            }
            case "Orders" -> {
                label(x1, y - 2, "Battle calls (now)", ACCENT);
                String[] calls = {"charge", "hold", "fall_back", "protect", "regroup", "stop"};
                int bw = (width - 16) / calls.length - 2;
                for (int i = 0; i < calls.length; i++) {
                    String c = calls[i];
                    button(8 + i * (bw + 2), y + 10, bw, Widgets.pretty(c.equals("fall_back") ? "retreat" : c), () -> StageClient.act("stage call " + c + " " + who));
                }
                label(x1, y + 10 + ROW + 4, "Timed order", ACCENT);
                var sec = box(x1, y + 10 + ROW * 2, 60, orderSeconds, "seconds");
                sec.setResponder(v -> orderSeconds = v);
                label(x1 + 66, y + 10 + ROW * 2 + 4, "seconds into the scene, then:", DIM);
                String[] orders = {"ADVANCE", "HOLD", "RETREAT", "REGROUP", "DEFEND", "ATTACK_ENEMIES"};
                int ow = (width - 16) / 3 - 2;
                for (int i = 0; i < orders.length; i++) {
                    String order = orders[i];
                    button(8 + (i % 3) * (ow + 2), y + 10 + ROW * 3 + (i / 3) * ROW, ow, Widgets.pretty(order.equals("ATTACK_ENEMIES") ? "attack" : order), () -> {
                        String s = sec.getValue().trim();
                        if (s.isEmpty()) return;
                        String cue = name + "_" + s.replace('.', '_');
                        // one order per group per time: replace what was there
                        StageClient.command("stage cue delete " + cue);
                        StageClient.act("stage cue " + cue + " TIME " + s + " : stage order " + who + " " + order);
                    });
                }
            }
            default -> {
                field(x1, y, half, "Leader", str(g, "leader"), "leader name", v -> { if (!v.isEmpty()) set("leader " + v); });
                field(x1, y + ROW, half, "Enemy", "", "add enemy faction", v -> { if (!v.isEmpty()) set("enemy " + v); });
                field(x1, y + ROW * 2, half, "Ally", "", "add allied faction", v -> { if (!v.isEmpty()) set("ally " + v); });
                field(x1, y + ROW * 3, half, "Tag", "", "+x or -x", v -> { if (!v.isEmpty()) set("tag " + v); });
                field(x1, y + ROW * 4, half, "Morale", g.has("morale") ? g.get("morale").getAsString() : "0.7", "0 to 1", v -> { if (!v.isEmpty()) set("morale " + v); });
                cycle(x2, y, half, "Mood", str(g, "mood"), new String[]{"CALM", "ALERT", "CONFIDENT", "ANGRY", "AFRAID", "CONFUSED", "GRIEVING", "CELEBRATORY"}, v -> set("mood " + v));
                cycle(x2, y + ROW, half, "Difficulty", str(g, "difficulty"), new String[]{"BEGINNER", "INTERMEDIATE", "ADVANCED", "EXPERT"}, v -> set("difficulty " + v));
                cycle(x2, y + ROW * 2, half, "Style", str(g, "style"), new String[]{"AUTO", "SWORD", "AXE_SHIELD", "TRIDENT", "BOW", "CROSSBOW", "MACE"}, v -> set("style " + v));
                tip(cycle(x2, y + ROW * 3, half, "When broken", str(g, "onBroken"), new String[]{"flee", "desperate", "protect"}, v -> set("onbroken " + v)), "What members do when morale collapses");
                tip(cycle(x2, y + ROW * 4, half, "Members on death", "", new String[]{"REMAIN_DEAD", "RESPAWN", "RETURN_HOME", "RESET_WITH_SCENE", "REMOVE"}, v -> set("death " + v)), "Applies to every member");
            }
        }
    }
}
