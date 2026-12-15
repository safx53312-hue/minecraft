package dev.stagecraft;

import com.google.gson.Gson;
import dev.stagecraft.core.*;
import dev.stagecraft.core.Model.*;
import java.util.*;

/** Plain-Java tests for everything that does not need Minecraft. */
public final class CoreTest {
    private static int checks;
    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        timeline(); keyframes(); startState(); clips(); scripts(); behavior(); formations(); paths(); cues(); cameraAndMorale(); saving();
        System.out.println("PASS: " + checks + " checks");
        performance();
    }

    static Timeline.Track track(int n) {
        Timeline.Track t = new Timeline.Track();
        for (int i = 0; i < n; i++) { Timeline.Frame f = new Timeline.Frame(); f.x = i; t.frames.add(f); }
        return t;
    }
    static void keyframes() {
        Timeline.Track t = track(101);
        t.turnKey(100, 90, 10);
        check(Math.abs(t.sample(50).yaw - 45) < 0.01 && Math.abs(t.sample(50).x - 50) < 1e-9, "rotation key turns without moving");
        t.key(100, 0, 0, 4, Easing.LINEAR);
        check(Math.abs(t.sample(100).yaw - 90) < 0.01 && Math.abs(t.sample(100).z - 4) < 1e-9, "moving a key keeps its turn");
        t.poseKey(30, "crouch");
        check(!t.sample(29).sneak && t.sample(30).sneak && t.sample(80).pose == 5, "pose key holds from its tick");
        t.poseKey(60, "stand");
        check(!t.sample(70).sneak, "later pose key ends it");
        check(t.copyKey(30, 40, true) && !t.sample(35).sneak && t.sample(45).sneak, "pose key retimed");
        check(t.copyKey(40, 80, false) && t.sample(85).sneak, "key duplicated");
        check(t.deleteKey(80) && !t.deleteKey(80), "key deleted once");
    }
    static void startState() {
        Project pr = new Project();
        Profile p = new Profile(); p.name = "A"; pr.bots.put(p.id, p);
        pr.group("Red", false);
        StartState.capture(pr);
        p.mood = Mood.ANGRY; p.tags.add("hold-position"); p.order = new Order(OrderType.FLEE, null);
        pr.groups.get("Red").order = new Order(OrderType.HOLD, null);
        p.home = new Pos(5, 5, 5);
        StartState.restore(pr);
        Profile back = pr.bot("A");
        check(back.mood == Mood.CALM && back.tags.isEmpty() && back.order == null, "behaviour restored");
        check(back.home.x == 5, "set start place kept");
        check(pr.groups.get("Red").order == null, "group order restored");
        pr.bots.clear();
        StartState.restore(pr);
        check(pr.bot("A") != null, "removed-on-death character comes back");
    }
    static void timeline() {
        Timeline.Track t = track(101);
        t.events.add(new Timeline.Event(0, "swing", ""));
        t.events.add(new Timeline.Event(10, "a", ""));
        t.events.add(new Timeline.Event(10, "b", ""));
        check(t.sample(50).x == 50, "sample");
        check(t.between(-1, 0).size() == 1, "tick 0 event plays");
        check(t.between(9, 10).get(0).type.equals("a") && t.between(9, 10).get(1).type.equals("b"), "event order");
        t.speed = 2; check(t.sample(10).x == 20, "speed");
        check(t.duration() == 51, "duration at 2x");
        t.speed = 0.5; check(t.sample(3).x == 1.5, "slow interpolation");
        t.speed = 1; t.offset = 20; check(t.sample(19) == null && t.sample(25).x == 5, "offset");
        check(t.between(-1, 19).isEmpty() && t.between(19, 20).size() == 1, "offset events");
        t.offset = 0; t.trim(10, 30); check(t.sample(0).x == 10 && t.sample(999).x == 30, "trim");
        check(t.between(-1, 0).size() == 2, "trimmed start events play");
        t.trim(0, -1); t.key(100, 0, 0, 10, Easing.LINEAR); check(Math.abs(t.sample(50).z - 5) < 1e-9, "keyframe blend");
        for (int s = 0; s < 101; s++) check(t.sample(s).x == t.sample(s).x, "repeatable");
    }
    static void clips() {
        Timeline.Track t = track(20);
        t.events.add(new Timeline.Event(6, "swing", ""));
        Timeline.Track c = t.cut(5, 9);
        check(c.frames.size() == 5 && c.frames.get(0).x == 5 && c.events.get(0).tick == 1, "cut");
        c.relocate(100, 0, 0, 90);
        check(Math.abs(c.frames.get(4).x - 100) < 1e-9 && Math.abs(c.frames.get(4).z - 4) < 1e-9, "turned clip");
        c.append(t.cut(5, 9));
        check(c.frames.size() == 10 && c.events.size() == 2 && c.events.get(1).tick == 6, "append");
    }
    static void scripts() {
        Script s = new Script();
        Script.Step a = new Script.Step(); a.tick = 5; a.command = "stage say @self hi"; s.steps.add(a);
        Script.Step b = new Script.Step(); b.when = "hit"; b.command = "x"; s.steps.add(b);
        Script.Runner r = new Script.Runner();
        check(r.poll(s, "Bo", 4, x -> false).isEmpty(), "not yet");
        check(r.poll(s, "Bo", 5, x -> false).equals(List.of("stage say Bo hi")), "timed step");
        check(r.poll(s, "Bo", 6, x -> true).equals(List.of("x")) && r.poll(s, "Bo", 7, x -> true).isEmpty(), "conditional once");
        Project pr = new Project();
        check(pr.beatTick(4) == 40 && pr.combos.containsKey("exchange"), "beats and combos");
    }
    static Project army() {
        Project pr = new Project();
        for (int i = 0; i < 4; i++) {
            Profile p = new Profile(); p.name = "s" + i; p.faction = i < 2 ? "red" : "blue"; p.tags.add("attack-enemy-team");
            pr.bots.put(p.id, p);
        }
        pr.group("red", false).enemies.add("blue");
        pr.group("blue", false);
        return pr;
    }
    static void behavior() {
        Project pr = army();
        Profile p = pr.bot("s0"), foe = pr.bot("s2");
        check(pr.select("s*").size() == 4 && pr.select("faction:red").size() == 2, "selectors");
        check(pr.hostile(p, foe) && pr.hostile(foe, p) && !pr.hostile(p, pr.bot("s1")), "teams");
        check(Behavior.resolve(pr, p, 1).order().type == OrderType.ATTACK_ENEMIES, "tag rule");
        pr.tagRules.put("attack-enemy-team", new Order(OrderType.HOLD, null));
        check(pr.select("tag:attack-enemy-team").stream().allMatch(b -> Behavior.resolve(pr, b, 1).order().type == OrderType.HOLD), "shared rule edit");
        p.tagOverrides.put("attack-enemy-team", new Order(OrderType.GUARD, null));
        check(Behavior.resolve(pr, p, 1).order().type == OrderType.GUARD, "override beats shared");
        pr.group("red", false).order = new Order(OrderType.ADVANCE, null);
        check(Behavior.resolve(pr, p, 1).order().type == OrderType.ADVANCE, "faction beats tag");
        pr.group("alpha", true).order = new Order(OrderType.REGROUP, null); p.squad = "alpha";
        check(Behavior.resolve(pr, p, 1).order().type == OrderType.REGROUP, "squad beats faction");
        p.order = new Order(OrderType.STOP, null);
        check(Behavior.resolve(pr, p, 1).order().type == OrderType.STOP, "individual beats squad");
        p.tags.add("retreat-at-low-health");
        check(Behavior.resolve(pr, p, 0.1).order().type == OrderType.RETREAT, "low health wins");
        p.difficulty = Difficulty.BEGINNER; int slow = Stats.skill(p, null).reactionTicks;
        p.difficulty = Difficulty.EXPERT; check(Stats.skill(p, null).reactionTicks < slow, "difficulty");
        p.capability = Capability.WEAK; double weak = Stats.body(p).health;
        p.capability = Capability.POWERFUL; check(Stats.body(p).health > weak, "capability");
    }
    static void formations() {
        for (Formation.Type type : Formation.Type.values()) {
            Formation.Spec s = new Formation.Spec(); s.type = type;
            for (int n : new int[]{1, 2, 7, 64, 500}) {
                var slots = Formation.slots(s, n);
                check(slots.size() == n, type + " count " + n);
                Set<String> seen = new HashSet<>();
                for (double[] a : slots) check(seen.add(Math.round(a[0] * 100) + "," + Math.round(a[1] * 100)), type + " overlap " + n);
            }
        }
        double[] r = Formation.rotate(new double[]{0, 1}, 90);
        check(Math.abs(r[0] + 1) < 1e-9 && Math.abs(r[1]) < 1e-9, "yaw 90 faces -X");
        r = Formation.rotate(new double[]{1, 0}, 0);
        check(r[0] == -1, "right of a south-facing leader is -X");
    }
    static void paths() {
        PathFinder.Grid wall = (x, y, z) -> y == 0 && !(x == 3 && z > -5 && z < 5) && Math.abs(x) < 20 && Math.abs(z) < 20;
        var path = PathFinder.find(wall, new PathFinder.Cell(0, 0, 0), new PathFinder.Cell(6, 0, 0), 5000);
        check(!path.isEmpty() && path.get(path.size() - 1).x() == 6, "route around wall");
        check(path.stream().noneMatch(c -> c.x() == 3 && Math.abs(c.z()) < 5), "does not cross wall");
        check(PathFinder.find(wall, new PathFinder.Cell(0, 0, 0), new PathFinder.Cell(50, 0, 0), 2000).isEmpty(), "blocked");
    }
    static void cues() {
        Map<String, Cues.Cue> m = new LinkedHashMap<>();
        Cues.Cue c = new Cues.Cue(); c.arg = "5"; c.delayTicks = 3; c.commands.add("say go"); m.put("go", c);
        Cues.Cue d = new Cues.Cue(); d.trigger = Cues.Trigger.LEADER_DOWN; d.arg = "red"; d.commands.add("say fall"); m.put("fall", d);
        Cues.Runner r = new Cues.Runner();
        for (int take = 0; take < 2; take++) {
            List<Integer> at = new ArrayList<>();
            for (int t = 0; t < 20; t++) if (!r.poll(m, t, t == 12 ? Set.of("LEADER_DOWN:red") : Set.of(), x -> false).isEmpty()) at.add(t);
            check(at.equals(List.of(8, 12)), "cue timing, take " + take + " got " + at);
            r.reset();
        }
    }
    static void cameraAndMorale() {
        Camera.Shot s = new Camera.Shot();
        Camera.Key a = new Camera.Key(); a.yaw = 170; s.add(a);
        Camera.Key b = new Camera.Key(); b.tick = 20; b.x = 10; b.yaw = -170; b.easing = Easing.LINEAR; s.add(b);
        double[] mid = s.at(10, null);
        check(mid[0] == 5 && Math.abs(mid[3] - 180) < 1e-6, "short way round");
        s.kind = Camera.Kind.ORBIT; double[] o = s.at(0, new double[]{0, 0, 0});
        check(Math.abs(Math.hypot(o[0], o[2]) - s.radius) < 1e-9, "orbit radius");
        Group g = new Group(); Morale.apply(g, Morale.Event.LEADER_DOWN); Morale.apply(g, Morale.Event.LEADER_DOWN);
        check(Morale.state(g.morale, 0.55) == Morale.State.BROKEN, "leader loss breaks");
        Morale.apply(g, Morale.Event.RALLY); check(Morale.state(g.morale, 0.55) != Morale.State.BROKEN, "rally");
        check(Morale.delayTicks(24, 12) == 40, "wave delay");
    }
    static void saving() {
        Project pr = army();
        pr.tracks.put("t", track(10));
        Gson gson = new Gson();
        String json = gson.toJson(pr);
        Project back = gson.fromJson(json, Project.class);
        check(gson.toJson(back).equals(json), "round trip");
        check(back.bot("S0") != null && back.tracks.get("t").sample(4).x == 4, "loaded data usable");
    }
    /** Timing of the pure logic only. This is NOT an in-game performance test. */
    static void performance() {
        for (int n : new int[]{10, 50, 200, 1000}) {
            List<Timeline.Track> tracks = new ArrayList<>();
            for (int i = 0; i < n; i++) tracks.add(track(1200));
            Project pr = new Project();
            for (int i = 0; i < n; i++) { Profile p = new Profile(); p.tags.add("hold-position"); pr.bots.put(p.id, p); }
            double sink = 0;
            for (int warm = 0; warm < 2; warm++) {
                long t0 = System.nanoTime();
                for (int tick = 0; tick < 1200; tick++) {
                    for (Timeline.Track t : tracks) sink += t.sample(tick).x;
                    for (Profile p : pr.bots.values()) sink += Behavior.resolve(pr, p, 1).order().type.ordinal();
                }
                if (warm == 1) System.out.printf("core logic, %4d characters: %.3f ms per tick%n", n, (System.nanoTime() - t0) / 1e6 / 1200);
            }
            if (sink == 42) System.out.println();
        }
    }
}
