package dev.stagecraft.core;

import java.util.*;

/** Plain saved data. No Minecraft types here, so it can be tested without the game. */
public final class Model {
    private Model() {}

    public enum Mode { NPC, ACTOR }
    public enum Temperament { AGGRESSIVE, CALM, DESPERATE, CONFIDENT, CAUTIOUS, FEARFUL, LOYAL, PROTECTIVE, RECKLESS, TACTICAL }
    public enum Capability { WEAK, NORMAL, STRONG, POWERFUL }
    public enum Difficulty { BEGINNER, INTERMEDIATE, ADVANCED, EXPERT, CUSTOM }
    public enum Mood { CALM, ALERT, CONFIDENT, ANGRY, AFRAID, CONFUSED, GRIEVING, CELEBRATORY }
    public enum Style { AUTO, SWORD, AXE_SHIELD, TRIDENT, BOW, CROSSBOW, MACE }
    public enum Role { FIGHTER, CHARGER, DEFENDER, RANGED, GUARD, SCOUT, MEDIC, PROTECTOR }
    public enum OrderType { IDLE, STOP, HOLD, FOLLOW, PROTECT, GUARD, HELP, ATTACK, ATTACK_ENEMIES, FREE_FOR_ALL,
        ADVANCE, RETREAT, REGROUP, DEFEND, FLEE, WANDER, CHEER, KNEEL, SCATTER,
        MOVE, TALK, PACE, LOOK, SHIELD, SURROUND, MARCH }
    public enum DeathPolicy { REMAIN_DEAD, RESPAWN, RETURN_HOME, RESET_WITH_SCENE, REMOVE }
    public enum StopPolicy { PAUSE, KEEP, DESPAWN_TEMPORARY, RESET }
    public enum DeathSceneEffect { CONTINUE, PAUSE, STOP }
    public enum TargetLost { NEAREST_ENEMY, HOLD }
    public enum OutOfBounds { IGNORE, RETURN_HOME, FREEZE }

    /** A position in a named dimension. */
    public static final class Pos {
        public double x, y, z; public float yaw, pitch; public String dim = "minecraft:overworld";
        public Pos() {}
        public Pos(double x, double y, double z) { this.x = x; this.y = y; this.z = z; }
        public Pos copy() { Pos p = new Pos(x, y, z); p.yaw = yaw; p.pitch = pitch; p.dim = dim; return p; }
        public double dist(double ox, double oy, double oz) {
            double a = x - ox, b = y - oy, c = z - oz; return Math.sqrt(a * a + b * b + c * c);
        }
    }

    public static final class Order {
        public OrderType type = OrderType.IDLE;
        /** player:NAME, bot:NAME, faction:NAME or null. */
        public String arg;
        public Pos pos;
        public Order() {}
        public Order(OrderType type, String arg) { this.type = type; this.arg = arg; }
    }

    public static final class Profile {
        public String id = UUID.randomUUID().toString();
        public String name = "Actor";
        public String skin;
        public Mode mode = Mode.NPC;
        public String faction, squad, kit, target, track;
        public Role role = Role.FIGHTER;
        public Set<String> tags = new LinkedHashSet<>();
        public Map<String, Order> tagOverrides = new LinkedHashMap<>();
        public Temperament temperament = Temperament.CALM;
        public Capability capability = Capability.NORMAL;
        public Difficulty difficulty = Difficulty.INTERMEDIATE;
        /** Used when difficulty is CUSTOM. */
        public Stats.Skill custom;
        /** Null means "use the capability preset". */
        public Double health, damage, defense, speed;
        public Mood mood = Mood.CALM;
        public double moodIntensity = 0.5;
        public Style style = Style.AUTO;
        public Order order;
        public boolean present = true, active = false, playback = true, autonomous = false, frozen = false;
        public boolean temporary = false, dead = false;
        public DeathPolicy death = DeathPolicy.RESET_WITH_SCENE;
        public TargetLost targetLost = TargetLost.NEAREST_ENEMY;
        public OutOfBounds outOfBounds = OutOfBounds.IGNORE;
        public int respawnDelayTicks = 100;
        public long seed = 1;
        public Pos home = new Pos();
        /** Inventory slot -> item as SNBT. Captured when the scene start point is set. */
        public Map<Integer, String> inventory = new TreeMap<>();
        public Map<String, String> relationships = new LinkedHashMap<>();
        public String personality = "", goals = "";
        public String lookAt, zone, script;
        public Double courage;
        public List<String> dialogue = new ArrayList<>();
    }

    public static final class Objective {
        public String type = "defend"; // defend, capture, escort, escape
        public Pos pos = new Pos(); public double radius = 6;
        public String state = "active"; // active, success, failed
        public int progress;
    }

    public static final class Group {
        public String name; public boolean squad;
        public String leader, kit;
        public Set<String> allies = new LinkedHashSet<>(), enemies = new LinkedHashSet<>(), tags = new LinkedHashSet<>();
        public Order order;
        public Style style; public Difficulty difficulty; public Mood mood; public double moodIntensity = 0.5;
        public Formation.Spec formation;
        public double morale = 0.7, startMorale = 0.7;
        /** Blocks per second that reactions travel through the group. */
        public double reactionSpeed = 12;
        public Objective objective;
        /** Battle plan: what the group does when its objective succeeds or fails. */
        public Order onSuccess, onFail;
        /** Overrides for how much each morale event counts. */
        public Map<String, Double> moraleWeights = new LinkedHashMap<>();
        /** What broken morale does: flee, desperate or protect. */
        public String onBroken = "flee";
    }

    public static final class Kit { public Map<Integer, String> slots = new TreeMap<>(); }

    public static final class Settings {
        public boolean friendlyFire = false, cinematic = false;
        public StopPolicy onStop = StopPolicy.PAUSE, onLeave = StopPolicy.PAUSE;
        public DeathSceneEffect onDeath = DeathSceneEffect.CONTINUE;
        public int maxBots = 200;
        /** Optional stage box; used for block restore and out-of-bounds handling. */
        public Pos boundsMin, boundsMax;
        public boolean blockDamage = true, shiftSwapStops = true;
        /** Scene defaults given to newly created characters. */
        public DeathPolicy defaultDeath = DeathPolicy.RESET_WITH_SCENE;
        public TargetLost defaultTargetLost = TargetLost.NEAREST_ENEMY;
        public OutOfBounds defaultOutOfBounds = OutOfBounds.IGNORE;
        /** What other characters do while you record: normal, tracks or still. */
        public String duringRecording = "normal";
    }

    /** Crowd area with its own behavior and reactions (event name -> behavior). */
    public static final class Zone {
        public Pos pos = new Pos(); public double radius = 6;
        public OrderType behavior = OrderType.WANDER; public Mood mood;
        public Formation.Spec formation;
        public Map<String, OrderType> reactions = new LinkedHashMap<>();
    }
    /** Characters who arrive at (or leave through) a mark at a scene time. */
    public static final class Wave { public int tick; public String selector, mark; public boolean exit; }
    public static final class Move { public int tick; public String who, action; }
    /** Name, skin and kit choices used when spawning copies of a template. */
    public static final class Pool { public List<String> names = new ArrayList<>(), skins = new ArrayList<>(), kits = new ArrayList<>(); }

    public static Map<String, List<Move>> defaultCombos() {
        Map<String, List<Move>> all = new LinkedHashMap<>();
        all.put("exchange", combo("0 a attack", "0 b block", "14 b dodge", "24 b attack", "30 a knockback", "50 a recover"));
        all.put("takedown", combo("0 a attack", "2 b stagger", "14 a attack", "16 b stumble", "30 a attack", "32 b fall"));
        all.put("disarm", combo("0 a attack", "0 b block", "10 a attack", "12 b disarm", "14 b push"));
        return all;
    }
    private static List<Move> combo(String... steps) {
        List<Move> out = new ArrayList<>();
        for (String s : steps) {
            String[] a = s.split(" ");
            Move m = new Move(); m.tick = Integer.parseInt(a[0]); m.who = a[1]; m.action = a[2]; out.add(m);
        }
        return out;
    }

    public static final class Project {
        public int format = 1;
        public Map<String, Profile> bots = new LinkedHashMap<>();
        public Map<String, Profile> templates = new LinkedHashMap<>();
        public Map<String, Group> groups = new LinkedHashMap<>();
        public Map<String, Kit> kits = new LinkedHashMap<>();
        public Map<String, Order> tagRules = Behavior.defaultTagRules();
        public Map<String, Timeline.Track> tracks = new LinkedHashMap<>();
        public Map<String, Cues.Cue> cues = new LinkedHashMap<>();
        public Map<String, Camera.Shot> cameras = new LinkedHashMap<>();
        public Map<String, Integer> markers = new TreeMap<>();
        public Settings settings = new Settings();
        public Map<String, Script> scripts = new LinkedHashMap<>();
        public Map<String, Pos> marks = new LinkedHashMap<>();
        public Map<String, Zone> zones = new LinkedHashMap<>();
        public List<Wave> waves = new ArrayList<>();
        public List<String> phases = new ArrayList<>();
        public Map<String, List<Move>> combos = defaultCombos();
        public Map<Integer, String> cuts = new TreeMap<>();
        public Map<String, Pool> pools = new LinkedHashMap<>();
        public double bpm = 120; public int beatOffset = 0;
        public String note = "";
        /** Snapshot that reset restores; taken at /start or "set start". */
        public Map<String, Profile> startBots = new LinkedHashMap<>();
        public Map<String, Group> startGroups = new LinkedHashMap<>();
        public boolean takeRan;

        public int beatTick(int beat) { return beatOffset + (int) Math.round(beat * 1200.0 / bpm); }

        public Profile bot(String name) {
            for (Profile p : bots.values()) if (p.name.equalsIgnoreCase(name)) return p;
            return null;
        }
        public Group group(String name, boolean squad) {
            return groups.computeIfAbsent(name, n -> { Group g = new Group(); g.name = n; g.squad = squad; return g; });
        }
        /** Selector: all, tag:x, faction:x, squad:x, npc, actor, or a character name. */
        public List<Profile> select(String sel) {
            List<Profile> out = new ArrayList<>();
            for (Profile p : bots.values()) {
                boolean hit;
                if (sel.equals("all")) hit = true;
                else if (sel.equals("npc")) hit = p.mode == Mode.NPC;
                else if (sel.equals("actor")) hit = p.mode == Mode.ACTOR;
                else if (sel.endsWith("*")) hit = p.name.startsWith(sel.substring(0, sel.length() - 1));
                else if (sel.startsWith("tag:")) hit = p.tags.contains(sel.substring(4));
                else if (sel.startsWith("faction:")) hit = sel.substring(8).equals(p.faction);
                else if (sel.startsWith("squad:")) hit = sel.substring(6).equals(p.squad);
                else hit = p.name.equalsIgnoreCase(sel);
                if (hit) out.add(p);
            }
            return out;
        }
        public boolean allied(Profile a, Profile b) {
            if (a.squad != null && a.squad.equals(b.squad)) return true;
            if (a.faction == null || b.faction == null) return false;
            if (a.faction.equals(b.faction)) return true;
            Group g = groups.get(a.faction); return g != null && g.allies.contains(b.faction);
        }
        public boolean hostile(Profile a, Profile b) {
            if (allied(a, b)) return false;
            Group g = a.faction == null ? null : groups.get(a.faction);
            Group h = b.faction == null ? null : groups.get(b.faction);
            return (g != null && b.faction != null && g.enemies.contains(b.faction))
                || (h != null && a.faction != null && h.enemies.contains(a.faction));
        }
    }
}
