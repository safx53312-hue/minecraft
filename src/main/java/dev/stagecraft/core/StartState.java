package dev.stagecraft.core;

import com.google.gson.Gson;
import dev.stagecraft.core.Model.*;

/** The behaviour side of a take's starting point: what reset puts back besides positions and items. */
public final class StartState {
    private StartState() {}
    private static final Gson GSON = new Gson();

    private static Profile copy(Profile p) { return GSON.fromJson(GSON.toJson(p), Profile.class); }
    private static Group copy(Group g) { return GSON.fromJson(GSON.toJson(g), Group.class); }

    public static void capture(Project pr) {
        pr.startBots.clear(); pr.startGroups.clear();
        pr.bots.values().forEach(p -> pr.startBots.put(p.id, copy(p)));
        pr.groups.forEach((n, g) -> pr.startGroups.put(n, copy(g)));
    }
    /** Keeps what identifies a character or is stored as its start (name, skin, place, items, track). */
    public static void restore(Project pr) {
        for (Profile saved : pr.startBots.values()) {
            Profile now = pr.bots.get(saved.id);
            Profile back = copy(saved);
            if (now != null) {
                back.name = now.name; back.skin = now.skin; back.home = now.home;
                back.inventory = now.inventory; back.track = now.track;
            } else if (pr.bot(back.name) != null) continue;
            pr.bots.put(back.id, back);
        }
        pr.startGroups.forEach((n, g) -> { if (pr.groups.containsKey(n)) pr.groups.put(n, copy(g)); });
    }
}
