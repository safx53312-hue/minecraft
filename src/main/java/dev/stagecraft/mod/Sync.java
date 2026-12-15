package dev.stagecraft.mod;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.stagecraft.core.*;
import dev.stagecraft.core.Model.*;
import dev.stagecraft.net.StatePayload;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;
import java.util.*;

/** Builds the summaries the client screens draw. Frames are never sent, only lengths and marks. */
final class Sync {
    private Sync() {}

    static boolean reachable(ServerPlayer p) {
        return !(p instanceof BotPlayer) && ServerPlayNetworking.canSend(p, StatePayload.TYPE);
    }

    static void hud(Stage s, ServerPlayer viewer) {
        if (!reachable(viewer)) return;
        JsonObject o = new JsonObject();
        o.addProperty("kind", "hud");
        o.addProperty("recording", s.recorder.active()
            ? String.join(", ", s.recorder.ids().stream().map(id -> s.project.bots.containsKey(id) ? s.project.bots.get(id).name : "?").toList()) : "");
        o.addProperty("playing", s.playing);
        o.addProperty("paused", s.paused);
        o.addProperty("tick", s.sceneTick);
        Profile me = s.profileOf(viewer);
        o.addProperty("controlling", me == null ? "" : me.name);
        ServerPlayNetworking.send(viewer, new StatePayload(o.toString()));
    }

    static void full(Stage s, ServerPlayer viewer, String open) {
        if (!reachable(viewer)) throw new IllegalStateException("The screens need the Stagecraft mod on your client");
        String json = json(s, open);
        if (json.length() > 250000) throw new IllegalStateException("Too much data for the screens; use commands for this scene");
        ServerPlayNetworking.send(viewer, new StatePayload(json));
    }

    static String json(Stage s, String open) {
        Project pr = s.project;
        JsonObject o = new JsonObject();
        o.addProperty("kind", "full");
        o.addProperty("open", open);
        o.addProperty("tick", s.sceneTick);
        o.addProperty("playing", s.playing);
        o.addProperty("paused", s.paused);
        o.addProperty("phase", s.phase);
        o.addProperty("recording", s.recorder.active());
        JsonArray bots = new JsonArray();
        for (Profile p : pr.bots.values()) {
            JsonObject b = Store.GSON.toJsonTree(p).getAsJsonObject();
            b.remove("inventory"); b.remove("home"); b.remove("dialogue");
            b.addProperty("doing", s.doing(p));
            bots.add(b);
        }
        o.add("bots", bots);
        JsonArray groups = new JsonArray();
        for (Group g : pr.groups.values()) groups.add(Store.GSON.toJsonTree(g));
        o.add("groups", groups);
        JsonArray tracks = new JsonArray();
        int length = 200;
        for (Timeline.Track t : pr.tracks.values()) {
            JsonObject j = new JsonObject();
            j.addProperty("name", t.name);
            Profile owner = pr.bots.get(t.actorId);
            j.addProperty("actor", owner == null ? "" : owner.name);
            j.addProperty("offset", t.offset);
            j.addProperty("duration", t.duration());
            j.addProperty("speed", t.speed);
            j.addProperty("trimStart", t.trimStart);
            j.addProperty("paused", t.paused);
            JsonArray keys = new JsonArray();
            t.keys.forEach(k -> keys.add(t.offset + (int) Math.round((k.tick - t.trimStart) / t.speed)));
            j.add("keys", keys);
            JsonArray localKeys = new JsonArray();
            t.keys.forEach(k -> localKeys.add(k.tick));
            j.add("localKeys", localKeys);
            JsonArray actions = new JsonArray();
            t.events.stream().filter(e -> e.type.equals("attack") || e.type.startsWith("use") || e.type.equals("drop")).limit(200)
                .forEach(e -> actions.add(t.offset + (int) Math.round((e.tick - t.trimStart) / t.speed)));
            j.add("actions", actions);
            tracks.add(j);
            length = Math.max(length, t.offset + t.duration());
        }
        o.add("tracks", tracks);
        JsonArray cues = new JsonArray();
        pr.cues.forEach((name, c) -> {
            JsonObject j = new JsonObject();
            j.addProperty("name", name);
            j.addProperty("tick", c.trigger == Cues.Trigger.TIME ? Integer.parseInt(c.arg) : -1);
            j.addProperty("text", c.trigger + " " + c.arg + " -> " + String.join("; ", c.commands));
            cues.add(j);
        });
        o.add("cues", cues);
        o.add("scripts", Store.GSON.toJsonTree(pr.scripts));
        o.add("cameras", Store.GSON.toJsonTree(new ArrayList<>(pr.cameras.keySet())));
        o.add("cuts", Store.GSON.toJsonTree(pr.cuts));
        o.add("markers", Store.GSON.toJsonTree(pr.markers));
        o.add("settings", Store.GSON.toJsonTree(pr.settings));
        o.addProperty("length", length);
        return o.toString();
    }
}
