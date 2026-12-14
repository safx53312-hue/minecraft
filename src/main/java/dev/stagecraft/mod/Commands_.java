package dev.stagecraft.mod;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.*;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import dev.stagecraft.core.*;
import dev.stagecraft.core.Model.*;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/**
 * /start plus /stage <words...>. The words are parsed here rather than as a Brigadier tree,
 * which keeps every command in one readable switch. /stage help lists them.
 */
final class Commands_ {
    private Commands_() {}

    static final String[] HELP = {
        "egg | spawn <prefix> [count] [template|-] [seed] | remove <sel> | list | status",
        "<sel> = name | Prefix* | all | npc | actor | tag:x | faction:x | squad:x",
        "set <sel> <key> <value> : mode temperament capability difficulty mood intensity style role faction squad tag +x|-x target",
        "   present active playback autonomous frozen death respawndelay targetlost outofbounds skin track health damage defense speed personality goals",
        "order <sel> <ORDER|none> [player:N|bot:N|faction:N] | call <charge|hold|fall_back|protect|regroup|attack|stop> <sel>",
        "group <name> <faction|squad> | group <name> set <leader|enemy|ally|tag|kit|difficulty|mood|morale|order|formation|objective|reactionspeed> ...",
        "tagrule <tag> <ORDER> [arg] | kit <save|apply|delete> <name> [sel] | copy <name> <newprefix> <count> [vary]",
        "control <name> | release | record start <sel> | record stop | track <list|trim|speed|offset|move|here|key|copy|delete|assign|pause> ...",
        "undo | redo | /start | pause | resume | stop | restart | reset | setstart | bounds <x y z x y z> | captureblocks",
        "camera <key|orbit|follow|lookat|play|stop|delete|list> ... | cue <name> <trigger> <arg> [delay] : <command> | cue <fire|delete|list> [name]",
        "react <sel> <stagger|stumble|fall|push|injured|recover|disarm|shieldbreak|kneel|stand|jump|wave> | look <sel> <name> | say <name> <text>",
        "scene <save|load|delete|list> [name] [force] | take <save|load|list> <name> [note] | marker <name> | markers <on|off> | rehearse | config <key> <value>"
    };

    private static final Deque<String> UNDO = new ArrayDeque<>(), REDO = new ArrayDeque<>();

    static void register(CommandDispatcher<CommandSourceStack> d, Stage s) {
        d.register(LiteralArgumentBuilder.<CommandSourceStack>literal("start").requires(c -> c.hasPermission(2))
            .executes(c -> run(c, s, "start")));
        d.register(LiteralArgumentBuilder.<CommandSourceStack>literal("stage").requires(c -> c.hasPermission(2))
            .executes(c -> run(c, s, "help"))
            .then(RequiredArgumentBuilder.<CommandSourceStack, String>argument("words", StringArgumentType.greedyString())
                .executes(c -> run(c, s, StringArgumentType.getString(c, "words")))));
    }

    private static int run(CommandContext<CommandSourceStack> c, Stage s, String line) {
        CommandSourceStack src = c.getSource();
        try {
            String reply = execute(src, s, line.trim().split("\\s+"), line.trim());
            if (reply != null) src.sendSuccess(() -> Component.literal(reply), false);
            return 1;
        } catch (ArrayIndexOutOfBoundsException e) {
            src.sendFailure(Component.literal("Missing argument. See /stage help"));
        } catch (NumberFormatException e) {
            src.sendFailure(Component.literal("Not a number: " + e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            src.sendFailure(Component.literal(String.valueOf(e.getMessage())));
        }
        return 0;
    }

    static Profile copy(Profile p) { return Store.GSON.fromJson(Store.GSON.toJson(p), Profile.class); }

    private static <E extends Enum<E>> E en(Class<E> type, String v) {
        try { return Enum.valueOf(type, v.toUpperCase(Locale.ROOT).replace('-', '_')); }
        catch (IllegalArgumentException e) { throw new IllegalArgumentException("Choose one of " + Arrays.toString(type.getEnumConstants())); }
    }
    private static boolean bool(String v) { return v.equals("on") || v.equals("true") || v.equals("yes"); }
    private static int num(String v) { return Integer.parseInt(v); }
    private static double dec(String v) { return Double.parseDouble(v); }
    private static ServerPlayer player(CommandSourceStack src) {
        if (src.getEntity() instanceof ServerPlayer p) return p;
        throw new IllegalStateException("A player has to run this");
    }
    private static List<Profile> pick(Stage s, String sel) {
        List<Profile> l = s.project.select(sel);
        if (l.isEmpty()) throw new IllegalStateException("No characters match " + sel);
        return l;
    }
    private static Profile one(Stage s, String name) {
        Profile p = s.project.bot(name);
        if (p == null) throw new IllegalStateException("No character called " + name);
        return p;
    }
    private static Group group(Stage s, String name) {
        Group g = s.project.groups.get(name);
        if (g == null) throw new IllegalStateException("No group called " + name + " (create it with /stage group)");
        return g;
    }
    private static String tail(String line, int skip) {
        String[] a = line.split("\\s+", skip + 1);
        return a.length > skip ? a[skip] : "";
    }
    private static void snapshot(Stage s) {
        UNDO.push(Store.GSON.toJson(s.project.tracks));
        while (UNDO.size() > 20) UNDO.removeLast();
        REDO.clear();
    }
    private static String swap(Stage s, Deque<String> from, Deque<String> to, String label) {
        if (from.isEmpty()) return "Nothing to " + label;
        to.push(Store.GSON.toJson(s.project.tracks));
        var type = new com.google.gson.reflect.TypeToken<LinkedHashMap<String, Timeline.Track>>() {}.getType();
        s.project.tracks = Store.GSON.fromJson(from.pop(), type);
        s.save();
        return "Track " + label + " done";
    }

    private static String execute(CommandSourceStack src, Stage s, String[] a, String line) {
        Project pr = s.project;
        String reply = "OK";
        switch (a[0]) {
            case "help" -> reply = String.join("\n", HELP);
            case "egg" -> player(src).getInventory().add(Items_.egg());
            case "start" -> { s.startCountdown(); reply = null; }
            case "pause" -> s.paused = true;
            case "resume" -> { s.paused = false; s.playing = true; }
            case "stop" -> s.stopScene();
            case "restart" -> { s.reset(); s.startCountdown(); }
            case "reset" -> { s.reset(); reply = "Scene reset"; }
            case "setstart" -> { s.setStart(); reply = "Start positions, equipment and " + s.captureBlocks(src.getLevel()) + " blocks stored"; }
            case "captureblocks" -> reply = s.captureBlocks(src.getLevel()) + " blocks stored (kept until the server stops)";
            case "bounds" -> {
                pr.settings.boundsMin = new Pos(Math.min(num(a[1]), num(a[4])), Math.min(num(a[2]), num(a[5])), Math.min(num(a[3]), num(a[6])));
                pr.settings.boundsMax = new Pos(Math.max(num(a[1]), num(a[4])), Math.max(num(a[2]), num(a[5])), Math.max(num(a[3]), num(a[6])));
            }
            case "spawn" -> reply = spawn(src, s, a);
            case "copy" -> reply = copyMany(src, s, a);
            case "remove" -> { List<Profile> l = pick(s, a[1]); l.forEach(s::delete); reply = "Removed " + l.size(); }
            case "list" -> reply = String.join(", ", pr.bots.values().stream().map(p -> p.name + "[" + p.mode + (p.dead ? ",dead" : "") + "]").toList());
            case "status" -> {
                StringBuilder b = new StringBuilder("tick " + s.sceneTick + (s.playing ? s.paused ? " paused" : " playing" : " stopped"));
                int shown = 0;
                for (Profile p : pr.bots.values()) {
                    if (shown++ == 30) { b.append("\n... ").append(pr.bots.size() - 30).append(" more"); break; }
                    String doing = !p.present ? "absent" : p.dead ? "dead" : s.recorder.recording(p.id) ? "RECORDING"
                        : p.frozen ? "frozen" : s.playing && p.playback && p.track != null ? "playing " + p.track
                        : p.active && (p.mode == Mode.NPC || p.autonomous) ? "autonomous" : "present, idle";
                    b.append('\n').append(p.name).append(": ").append(doing);
                }
                reply = b.toString();
            }
            case "set" -> { List<Profile> l = pick(s, a[1]); for (Profile p : l) set(s, p, a[2], a[3], tail(line, 3)); reply = "Updated " + l.size(); }
            case "order" -> {
                Order o = a[2].equals("none") ? null : new Order(en(OrderType.class, a[2]), a.length > 3 ? a[3] : null);
                if (o != null && src.getEntity() != null) o.pos = Stage.at(src.getLevel(), src.getPosition(), 0, 0);
                if (a[1].startsWith("faction:") || a[1].startsWith("squad:")) {
                    group(s, a[1].substring(a[1].indexOf(':') + 1)).order = o;
                    pick(s, a[1]).forEach(p -> p.active = true);
                } else pick(s, a[1]).forEach(p -> { p.order = o; p.active = true; });
            }
            case "call" -> {
                OrderType t = switch (a[1]) {
                    case "charge", "attack" -> OrderType.ADVANCE;
                    case "hold" -> OrderType.HOLD;
                    case "fall_back" -> OrderType.RETREAT;
                    case "protect" -> OrderType.PROTECT;
                    case "regroup" -> OrderType.REGROUP;
                    case "stop" -> OrderType.STOP;
                    default -> throw new IllegalArgumentException("Unknown call " + a[1]);
                };
                Vec3 to = src.getPosition();
                for (Profile p : pick(s, a[2])) {
                    Order o = new Order(t, null);
                    if (t == OrderType.ADVANCE && src.getEntity() != null) o.pos = Stage.at(src.getLevel(), to, 0, 0);
                    p.order = o; p.active = true;
                }
                s.signal("ORDER:" + a[2] + ":" + a[1]);
            }
            case "group" -> reply = groupCmd(src, s, a);
            case "tagrule" -> pr.tagRules.put(a[1], new Order(en(OrderType.class, a[2]), a.length > 3 ? a[3] : null));
            case "kit" -> {
                switch (a[1]) {
                    case "save" -> { Kit k = new Kit(); k.slots = Items_.snapshot(player(src)); pr.kits.put(a[2], k); }
                    case "delete" -> pr.kits.remove(a[2]);
                    case "apply" -> {
                        Kit k = pr.kits.get(a[2]);
                        if (k == null) throw new IllegalStateException("No kit " + a[2]);
                        for (Profile p : pick(s, a[3])) {
                            p.kit = a[2]; p.inventory = new TreeMap<>(k.slots);
                            if (s.bot(p.id) != null) Items_.restore(s.bot(p.id), k.slots);
                        }
                    }
                    default -> throw new IllegalArgumentException("kit save|apply|delete");
                }
            }
            case "control" -> { s.control(player(src), one(s, a[1])); reply = null; }
            case "release" -> s.release(player(src));
            case "record" -> {
                if (a[1].equals("stop")) s.stopRecording();
                else {
                    List<Profile> l = pick(s, a[2]);
                    ServerPlayer me = player(src);
                    // a single Actor is driven by you; several are captured as they act
                    if (l.size() == 1 && l.get(0).mode == Mode.ACTOR && !l.get(0).autonomous) s.control(me, l.get(0));
                    else l.forEach(p -> p.active = true);
                    s.startRecording(me, l);
                }
                reply = null;
            }
            case "track" -> reply = track(src, s, a);
            case "undo" -> reply = swap(s, UNDO, REDO, "undo");
            case "redo" -> reply = swap(s, REDO, UNDO, "redo");
            case "camera" -> reply = camera(src, s, a);
            case "cue" -> reply = cue(src, s, a, line);
            case "react" -> pick(s, a[1]).forEach(p -> {
                // spread the reaction as a wave from where the command is run
                Vec3 o = src.getPosition();
                BotPlayer b = s.bot(p.id);
                if (b != null) s.later(1 + Morale.delayTicks(b.position().distanceTo(o), 14), () -> s.react(p, a[2]));
            });
            case "look" -> {
                ServerPlayer t = s.server.getPlayerList().getPlayerByName(a[2]);
                if (t == null) throw new IllegalStateException("No player " + a[2]);
                for (Profile p : pick(s, a[1])) {
                    BotPlayer b = s.bot(p.id);
                    if (b == null || b == t) continue;
                    double[] v = Camera.lookFrom(b.getX(), b.getEyeY(), b.getZ(), new double[]{t.getX(), t.getEyeY(), t.getZ()});
                    b.setYRot((float) v[3]); b.setYHeadRot((float) v[3]); b.setXRot((float) v[4]);
                }
            }
            case "say" -> { s.broadcast("<" + one(s, a[1]).name + "> " + tail(line, 2)); reply = null; }
            case "scene", "take" -> reply = sceneCmd(s, a, line);
            case "marker" -> pr.markers.put(a[1], s.sceneTick);
            case "markers" -> s.markers(player(src), bool(a[1]));
            case "rehearse" -> { var w = s.rehearse(); reply = w.isEmpty() ? "All recorded paths are clear" : String.join("\n", w); }
            case "config" -> {
                Settings st = pr.settings;
                switch (a[1]) {
                    case "friendlyfire" -> st.friendlyFire = bool(a[2]);
                    case "cinematic" -> st.cinematic = bool(a[2]);
                    case "onstop" -> st.onStop = en(StopPolicy.class, a[2]);
                    case "onleave" -> st.onLeave = en(StopPolicy.class, a[2]);
                    case "ondeath" -> st.onDeath = en(DeathSceneEffect.class, a[2]);
                    case "maxbots" -> st.maxBots = Math.max(1, num(a[2]));
                    default -> throw new IllegalArgumentException("friendlyfire cinematic onstop onleave ondeath maxbots");
                }
            }
            default -> throw new IllegalArgumentException("Unknown command. See /stage help");
        }
        s.save();
        return reply;
    }

    private static String spawn(CommandSourceStack src, Stage s, String[] a) {
        int count = a.length > 2 ? num(a[2]) : 1;
        Profile template = a.length > 3 && !a[3].equals("-") ? s.project.templates.get(a[3]) : null;
        if (a.length > 3 && !a[3].equals("-") && template == null) throw new IllegalStateException("No template " + a[3]);
        Long seed = a.length > 4 ? Long.parseLong(a[4]) : null;
        return batch(src, s, a[1], count, template, seed);
    }
    private static String copyMany(CommandSourceStack src, Stage s, String[] a) {
        Profile from = one(s, a[1]);
        if (s.bot(from.id) != null) from.inventory = Items_.snapshot(s.bot(from.id));
        return batch(src, s, a[2], num(a[3]), from, a.length > 4 ? from.seed : null);
    }
    private static String batch(CommandSourceStack src, Stage s, String prefix, int count, Profile template, Long varySeed) {
        int room = s.project.settings.maxBots - s.project.bots.size();
        if (count < 1 || count > room)
            throw new IllegalStateException("Asked for " + count + " but the limit allows " + room + " more (config maxbots). Nothing spawned.");
        if (count == 1 && s.project.bot(prefix) == null && template == null) {
            s.add(s.newProfile(prefix, Stage.at(src.getLevel(), src.getPosition(), src.getRotation().y, 0)));
            return "Spawned " + prefix;
        }
        if ((prefix + (s.project.bots.size() + count)).length() > 16) throw new IllegalStateException("Name prefix is too long");
        Formation.Spec spec = new Formation.Spec();
        spec.rows = (int) Math.ceil(Math.sqrt(count));
        List<double[]> slots = Formation.slots(spec, count);
        Random r = varySeed == null ? null : new Random(varySeed);
        float yaw = src.getRotation().y;
        for (int i = 0; i < count; i++) {
            Profile p = template == null ? new Profile() : copy(template);
            p.id = UUID.randomUUID().toString();
            p.name = s.freeName(prefix);
            p.track = null; p.dead = false; p.active = false; p.temporary = true;
            p.seed = p.name.hashCode() ^ (varySeed == null ? 0 : varySeed);
            double[] w = Formation.rotate(slots.get(i), yaw);
            p.home = Stage.at(src.getLevel(), src.getPosition().add(w[0], 0, w[1]), yaw, 0);
            if (r != null) {
                p.temperament = Temperament.values()[r.nextInt(Temperament.values().length)];
                p.difficulty = Difficulty.values()[r.nextInt(4)];
                p.moodIntensity = r.nextDouble();
            }
            s.add(p);
        }
        return "Spawned " + count;
    }

    private static void set(Stage s, Profile p, String key, String v, String rest) {
        BotPlayer bot = s.bot(p.id);
        switch (key) {
            case "mode" -> p.mode = en(Mode.class, v);
            case "temperament" -> p.temperament = en(Temperament.class, v);
            case "capability" -> p.capability = en(Capability.class, v);
            case "difficulty" -> p.difficulty = en(Difficulty.class, v);
            case "mood" -> p.mood = en(Mood.class, v);
            case "intensity" -> p.moodIntensity = Math.max(0, Math.min(1, dec(v)));
            case "style" -> p.style = en(Style.class, v);
            case "role" -> {
                p.role = en(Role.class, v);
                if (p.role == Role.RANGED) p.style = Style.BOW;
                if (p.role == Role.GUARD) p.tags.add("guard-area");
                if (p.role == Role.PROTECTOR) p.tags.add("protect-leader");
                if (p.role == Role.MEDIC) p.tags.add("help-ally");
                if (p.role == Role.CHARGER) p.tags.add("attack-enemy-team");
            }
            case "faction" -> { p.faction = v.equals("none") ? null : v; if (p.faction != null) s.project.group(v, false); }
            case "squad" -> { p.squad = v.equals("none") ? null : v; if (p.squad != null) s.project.group(v, true); }
            case "tag" -> { if (v.startsWith("-")) p.tags.remove(v.substring(1)); else p.tags.add(v.startsWith("+") ? v.substring(1) : v); }
            case "target" -> p.target = v.equals("none") ? null : v;
            case "present" -> { p.present = bool(v); if (p.present) s.spawn(p, p.home); else s.despawn(p.id); }
            case "active" -> p.active = bool(v);
            case "playback" -> p.playback = bool(v);
            case "autonomous" -> p.autonomous = bool(v);
            case "frozen" -> p.frozen = bool(v);
            case "death" -> p.death = en(DeathPolicy.class, v);
            case "respawndelay" -> p.respawnDelayTicks = Math.max(1, num(v) * 20);
            case "targetlost" -> p.targetLost = en(TargetLost.class, v);
            case "outofbounds" -> p.outOfBounds = en(OutOfBounds.class, v);
            case "skin" -> s.applySkin(p, v);
            case "track" -> p.track = v.equals("none") ? null : v;
            case "health" -> p.health = dec(v);
            case "damage" -> p.damage = dec(v);
            case "defense" -> p.defense = dec(v);
            case "speed" -> p.speed = dec(v);
            case "personality" -> p.personality = rest;
            case "goals" -> p.goals = rest;
            default -> throw new IllegalArgumentException("Unknown setting " + key);
        }
        bot = s.bot(p.id);
        if (bot != null) s.applyBody(bot, p);
    }

    private static String groupCmd(CommandSourceStack src, Stage s, String[] a) {
        if (!a[2].equals("set")) { s.project.group(a[1], a[2].equals("squad")); return "Group " + a[1] + " ready"; }
        Group g = group(s, a[1]);
        switch (a[3]) {
            case "leader" -> g.leader = one(s, a[4]).name;
            case "enemy" -> { g.enemies.add(a[4]); g.allies.remove(a[4]); }
            case "ally" -> { g.allies.add(a[4]); g.enemies.remove(a[4]); }
            case "tag" -> { if (a[4].startsWith("-")) g.tags.remove(a[4].substring(1)); else g.tags.add(a[4].replace("+", "")); }
            case "kit" -> g.kit = a[4];
            case "difficulty" -> { g.difficulty = en(Difficulty.class, a[4]); members(s, g).forEach(p -> p.difficulty = g.difficulty); }
            case "mood" -> {
                g.mood = en(Mood.class, a[4]);
                g.moodIntensity = a.length > 5 ? dec(a[5]) : 0.5;
                for (Profile p : members(s, g)) {
                    BotPlayer b = s.bot(p.id);
                    Runnable r = () -> { p.mood = g.mood; p.moodIntensity = g.moodIntensity; };
                    if (b == null) r.run();
                    else s.later(1 + Morale.delayTicks(b.position().distanceTo(src.getPosition()), g.reactionSpeed), r);
                }
            }
            case "morale" -> { g.startMorale = Math.max(0, Math.min(1, dec(a[4]))); g.morale = g.startMorale; }
            case "reactionspeed" -> g.reactionSpeed = dec(a[4]);
            case "order" -> g.order = a[4].equals("none") ? null : new Order(en(OrderType.class, a[4]), a.length > 5 ? a[5] : null);
            case "formation" -> {
                Formation.Spec f = new Formation.Spec();
                f.type = en(Formation.Type.class, a[4]);
                if (a.length > 5) f.rows = num(a[5]);
                if (a.length > 6) f.spacing = dec(a[6]);
                if (a.length > 7) f.relation = en(Formation.Relation.class, a[7]);
                if (a.length > 8) f.size = dec(a[8]);
                if (a.length > 9) f.turn = dec(a[9]);
                g.formation = f;
            }
            case "objective" -> {
                Objective o = new Objective();
                o.type = a[4];
                if (!List.of("defend", "capture", "escort", "escape").contains(o.type)) throw new IllegalArgumentException("defend capture escort escape");
                o.pos = Stage.at(src.getLevel(), src.getPosition(), 0, 0);
                if (a.length > 5) o.radius = dec(a[5]);
                g.objective = o;
            }
            default -> throw new IllegalArgumentException("Unknown group setting " + a[3]);
        }
        return "OK";
    }
    private static List<Profile> members(Stage s, Group g) {
        return s.project.bots.values().stream().filter(p -> g.name.equals(p.faction) || g.name.equals(p.squad)).toList();
    }

    private static String track(CommandSourceStack src, Stage s, String[] a) {
        Map<String, Timeline.Track> tracks = s.project.tracks;
        if (a[1].equals("list")) {
            return tracks.isEmpty() ? "No tracks" : String.join("\n", tracks.values().stream()
                .map(t -> t.name + "  " + t.duration() / 20.0 + "s  offset " + t.offset + "  speed " + t.speed).toList());
        }
        Timeline.Track t = tracks.get(a[2]);
        if (t == null) throw new IllegalStateException("No track " + a[2]);
        snapshot(s);
        switch (a[1]) {
            case "trim" -> t.trim(num(a[3]), num(a[4]));
            case "speed" -> t.speed = Math.max(0.05, Math.min(10, dec(a[3])));
            case "offset" -> t.offset = Math.max(0, num(a[3]));
            case "move" -> { t.dx += dec(a[3]); t.dy += dec(a[4]); t.dz += dec(a[5]); }
            case "here" -> {
                Timeline.Frame f = t.frames.get(t.trimStart);
                Vec3 p = src.getPosition();
                t.dx = p.x - f.x; t.dy = p.y - f.y; t.dz = p.z - f.z;
            }
            case "key" -> t.key(num(a[3]), dec(a[4]), dec(a[5]), dec(a[6]), a.length > 7 ? en(Easing.class, a[7]) : Easing.SMOOTH);
            case "copy" -> {
                Timeline.Track c = Store.GSON.fromJson(Store.GSON.toJson(t), Timeline.Track.class);
                c.name = Store.safe(a[3]);
                if (tracks.containsKey(c.name)) throw new IllegalStateException("Track " + c.name + " already exists");
                tracks.put(c.name, c);
            }
            case "delete" -> { tracks.remove(t.name); s.project.bots.values().forEach(p -> { if (t.name.equals(p.track)) p.track = null; }); }
            case "assign" -> one(s, a[3]).track = t.name;
            case "pause" -> t.paused = !t.paused;
            default -> throw new IllegalArgumentException("list trim speed offset move here key copy delete assign pause");
        }
        return "OK";
    }

    private static String camera(CommandSourceStack src, Stage s, String[] a) {
        var cams = s.project.cameras;
        switch (a[1]) {
            case "list" -> { return cams.isEmpty() ? "No shots" : String.join(", ", cams.keySet()); }
            case "delete" -> cams.remove(a[2]);
            case "stop" -> s.stopCamera(player(src));
            case "play" -> {
                ServerPlayer viewer = a.length > 3 ? s.server.getPlayerList().getPlayerByName(a[3]) : player(src);
                if (viewer == null) throw new IllegalStateException("No player " + a[3]);
                s.playCamera(viewer, a[2]);
            }
            case "key" -> {
                Camera.Shot shot = cams.computeIfAbsent(a[2], n -> new Camera.Shot());
                Camera.Key k = new Camera.Key();
                k.tick = (int) (dec(a[3]) * 20);
                ServerPlayer p = player(src);
                k.x = p.getX(); k.y = p.getEyeY(); k.z = p.getZ(); k.yaw = p.getYRot(); k.pitch = p.getXRot();
                if (a.length > 4) k.easing = en(Easing.class, a[4]);
                shot.add(k);
            }
            case "orbit", "follow", "lookat" -> {
                Camera.Shot shot = cams.computeIfAbsent(a[2], n -> new Camera.Shot());
                shot.kind = a[1].equals("orbit") ? Camera.Kind.ORBIT : a[1].equals("follow") ? Camera.Kind.FOLLOW : Camera.Kind.LOOK_AT;
                shot.target = a[3];
                if (a.length > 4) shot.radius = dec(a[4]);
                if (a.length > 5) shot.height = dec(a[5]);
                if (a.length > 6) shot.degreesPerSecond = dec(a[6]);
            }
            default -> throw new IllegalArgumentException("key orbit follow lookat play stop delete list");
        }
        return "OK";
    }

    /** cue <name> <trigger> <arg> [delayTicks] : <command>   (repeat with the same name to add commands) */
    private static String cue(CommandSourceStack src, Stage s, String[] a, String line) {
        var cues = s.project.cues;
        if (a[1].equals("list")) return cues.isEmpty() ? "No cues" : String.join("\n", cues.entrySet().stream()
            .map(e -> e.getKey() + ": " + e.getValue().trigger + " " + e.getValue().arg + " -> " + e.getValue().commands).toList());
        if (a[1].equals("delete")) { cues.remove(a[2]); return "Deleted"; }
        if (a[1].equals("fire")) { s.signal("MANUAL:" + a[2]); return "Fired (acts while the scene is playing)"; }
        int colon = line.indexOf(" : ");
        if (colon < 0) throw new IllegalArgumentException("cue <name> <trigger> <arg> [delayTicks] : <command>");
        String[] head = line.substring(0, colon).split("\\s+");
        Cues.Cue c = cues.computeIfAbsent(head[1], n -> new Cues.Cue());
        c.trigger = en(Cues.Trigger.class, head[2]);
        c.arg = head[3];
        if (c.trigger == Cues.Trigger.TIME) c.arg = String.valueOf((int) (dec(head[3]) * 20));
        if (c.trigger == Cues.Trigger.ENTER) { c.pos = Stage.at(src.getLevel(), src.getPosition(), 0, 0); }
        if (head.length > 4) c.delayTicks = num(head[4]);
        String cmd = line.substring(colon + 3);
        c.commands.add(cmd.startsWith("/") ? cmd.substring(1) : cmd);
        return "Cue " + head[1] + " has " + c.commands.size() + " command(s)";
    }

    /** Scenes hold the whole setup; takes are the same thing with a note, kept in their own folder. */
    private static String sceneCmd(Stage s, String[] a, String line) {
        String kind = a[0].equals("take") ? "takes" : "scenes";
        switch (a[1]) {
            case "list" -> {
                List<String> names = s.store.list(kind);
                return names.isEmpty() ? "None saved" : String.join(", ", names.stream()
                    .map(n -> { String note = s.store.read(kind, n, Project.class).note; return note.isEmpty() ? n : n + " (" + note + ")"; }).toList());
            }
            case "save" -> {
                boolean force = a.length > 3 && a[a.length - 1].equals("force");
                if (s.store.exists(kind, a[2]) && !force) throw new IllegalStateException(a[2] + " already exists; add 'force' to overwrite");
                s.project.note = kind.equals("takes") ? tail(line, 3) : "";
                for (Profile p : s.project.bots.values()) if (s.bot(p.id) != null && !s.playing) p.inventory = Items_.snapshot(s.bot(p.id));
                s.store.write(kind, a[2], s.project);
                return "Saved " + a[2];
            }
            case "load" -> {
                Project next = s.store.read(kind, a[2], Project.class);
                if (next == null) throw new IllegalStateException("Nothing saved as " + a[2]);
                s.stopRecording();
                s.store.write("scenes", "autosave_before_load", s.project);
                for (BotPlayer b : new ArrayList<>(s.bots())) {
                    ServerPlayer d = s.directorOf(b.profileId);
                    if (d != null) s.release(d);
                    s.despawn(b.profileId);
                }
                s.project = next;
                s.reset();
                return "Loaded " + a[2] + " (previous setup kept as autosave_before_load)";
            }
            case "delete" -> { s.store.delete(kind, a[2]); return "Deleted " + a[2]; }
            default -> throw new IllegalArgumentException("save load delete list");
        }
    }
}
