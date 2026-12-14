package dev.stagecraft.core;

import java.util.*;

/** An Actor's script: commands at set times, plus commands that wait for a condition. */
public final class Script {
    public static final class Step {
        public int tick;
        /** Null for timed steps, otherwise: hit, died, leader_down, health_below, near, order, phase. */
        public String when, arg;
        public String command;
    }
    public List<Step> steps = new ArrayList<>();

    /** Commands due for one performer. @self in a command becomes the performer's name. */
    public static final class Runner {
        private final Set<String> done = new HashSet<>();
        public void reset() { done.clear(); }
        public List<String> poll(Script s, String self, int tick, java.util.function.Predicate<Step> met) {
            List<String> due = new ArrayList<>();
            for (int i = 0; i < s.steps.size(); i++) {
                Step st = s.steps.get(i);
                String key = self + "#" + i;
                if (done.contains(key) || tick < st.tick || (st.when != null && !met.test(st))) continue;
                done.add(key);
                due.add(st.command.replace("@self", self));
            }
            return due;
        }
    }
}
