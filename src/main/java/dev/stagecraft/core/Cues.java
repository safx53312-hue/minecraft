package dev.stagecraft.core;

import java.util.*;

/** Cues: "when X happens, run these commands". */
public final class Cues {
    private Cues() {}
    public enum Trigger { TIME, PHASE, ENTER, HIT, DIED, LEADER_DOWN, OBJECTIVE, ORDER, MANUAL }
    public static final class Cue {
        public Trigger trigger = Trigger.TIME;
        /** TIME: tick. PHASE: number. HIT/DIED: name. LEADER_DOWN: group. OBJECTIVE: group:state. ORDER: group:type. ENTER: selector. */
        public String arg = "0";
        public Model.Pos pos; public double radius = 3;
        public int delayTicks;
        public List<String> commands = new ArrayList<>();
    }

    /** Runtime state for one playback; reset() restores it for a retake. */
    public static final class Runner {
        private final Set<String> fired = new HashSet<>();
        private final List<Object[]> pending = new ArrayList<>(); // {dueTick, commands}
        public void reset() { fired.clear(); pending.clear(); }

        /** signals are strings such as "HIT:Bob"; inArea answers ENTER triggers. Returns commands due now. */
        public List<String> poll(Map<String, Cue> cues, int tick, Set<String> signals, java.util.function.Predicate<Cue> inArea) {
            for (var e : cues.entrySet()) {
                Cue c = e.getValue();
                if (fired.contains(e.getKey())) continue;
                boolean hit = switch (c.trigger) {
                    case TIME -> tick >= Integer.parseInt(c.arg);
                    case ENTER -> inArea.test(c);
                    case MANUAL -> signals.contains("MANUAL:" + e.getKey());
                    default -> signals.contains(c.trigger + ":" + c.arg);
                };
                if (hit) { fired.add(e.getKey()); pending.add(new Object[]{tick + c.delayTicks, c.commands}); }
            }
            List<String> due = new ArrayList<>();
            for (Iterator<Object[]> it = pending.iterator(); it.hasNext();) {
                Object[] p = it.next();
                if ((int) p[0] <= tick) {
                    for (Object o : (List<?>) p[1]) due.add((String) o);
                    it.remove();
                }
            }
            return due;
        }
    }
}
