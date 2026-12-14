package dev.stagecraft.core;

import dev.stagecraft.core.Model.Group;

public final class Morale {
    private Morale() {}
    public enum Event { ALLY_DOWN, LEADER_DOWN, ENEMY_DOWN, ENEMY_LEADER_DOWN, RALLY, OBJECTIVE_WON, OBJECTIVE_LOST }
    public enum State { BROKEN, HESITANT, STEADY, CONFIDENT }

    public static void apply(Group g, Event e) {
        Double custom = g.moraleWeights.get(e.name());
        double d = custom != null ? custom : switch (e) {
            case ALLY_DOWN -> -0.06; case LEADER_DOWN -> -0.30; case ENEMY_DOWN -> 0.05;
            case ENEMY_LEADER_DOWN -> 0.25; case RALLY -> 0.25; case OBJECTIVE_WON -> 0.20; case OBJECTIVE_LOST -> -0.25;
        };
        g.morale = Math.max(0, Math.min(1, g.morale + d));
    }
    /** courage comes from the capability preset: brave characters break later. */
    public static State state(double morale, double courage) {
        double v = morale + (courage - 0.55) * 0.3;
        if (v < 0.15) return State.BROKEN;
        if (v < 0.35) return State.HESITANT;
        return v > 0.75 ? State.CONFIDENT : State.STEADY;
    }
    /** Ticks before a reaction that started distance blocks away reaches a member. */
    public static int delayTicks(double distance, double blocksPerSecond) {
        return (int) Math.round(distance / Math.max(0.1, blocksPerSecond) * 20);
    }
}
