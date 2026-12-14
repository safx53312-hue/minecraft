package dev.stagecraft.core;

import dev.stagecraft.core.Model.*;

/** Turns the named presets into the actual numbers the game uses. */
public final class Stats {
    private Stats() {}

    public static final class Body {
        public double health, attackDamage, armor, speed, courage;
    }
    public static final class Skill {
        public int reactionTicks = 8, attackDelayTicks = 4;
        public double aimErrorDegrees = 5, strafe = 0.5, blockChance = 0.3, critChance = 0.2, retreatHealth = 0.25;
        public Skill() {}
        public Skill(int reaction, int delay, double aim, double strafe, double block, double crit, double retreat) {
            reactionTicks = reaction; attackDelayTicks = delay; aimErrorDegrees = aim; this.strafe = strafe;
            blockChance = block; critChance = crit; retreatHealth = retreat;
        }
    }

    public static Body body(Profile p) {
        Body b = new Body();
        switch (p.capability) {
            case WEAK -> set(b, 14, 0.5, 0, 0.90, 0.35);
            case NORMAL -> set(b, 20, 1.0, 0, 1.00, 0.55);
            case STRONG -> set(b, 30, 3.0, 4, 1.05, 0.75);
            case POWERFUL -> set(b, 40, 5.0, 8, 1.15, 0.95);
        }
        if (p.health != null) b.health = p.health;
        if (p.damage != null) b.attackDamage = p.damage;
        if (p.defense != null) b.armor = p.defense;
        if (p.speed != null) b.speed = p.speed;
        return b;
    }
    private static void set(Body b, double h, double d, double a, double s, double c) {
        b.health = h; b.attackDamage = d; b.armor = a; b.speed = s; b.courage = c;
    }

    public static Skill skill(Profile p, Difficulty groupDefault) {
        Difficulty d = p.difficulty != null ? p.difficulty : groupDefault;
        if (d == null) d = Difficulty.INTERMEDIATE;
        Skill s = switch (d) {
            case BEGINNER -> new Skill(14, 10, 12, 0.1, 0.10, 0.00, 0.15);
            case INTERMEDIATE -> new Skill(8, 4, 6, 0.4, 0.30, 0.15, 0.20);
            case ADVANCED -> new Skill(5, 1, 3, 0.7, 0.50, 0.40, 0.25);
            case EXPERT -> new Skill(2, 0, 1, 1.0, 0.70, 0.70, 0.30);
            case CUSTOM -> p.custom != null ? copy(p.custom) : new Skill();
        };
        switch (p.temperament) {
            case AGGRESSIVE -> { s.attackDelayTicks = Math.max(0, s.attackDelayTicks - 2); s.retreatHealth *= 0.5; }
            case RECKLESS -> { s.blockChance *= 0.3; s.retreatHealth = 0; }
            case DESPERATE -> { s.retreatHealth = 0; s.aimErrorDegrees += 4; }
            case CAUTIOUS -> { s.blockChance = Math.min(1, s.blockChance + 0.2); s.retreatHealth += 0.15; }
            case FEARFUL -> { s.reactionTicks += 4; s.retreatHealth += 0.35; }
            case TACTICAL -> { s.strafe = Math.min(1, s.strafe + 0.3); s.critChance = Math.min(1, s.critChance + 0.15); }
            case CONFIDENT -> s.reactionTicks = Math.max(1, s.reactionTicks - 1);
            case LOYAL, PROTECTIVE, CALM -> {}
        }
        double i = p.moodIntensity;
        switch (p.mood) {
            case ANGRY -> { s.attackDelayTicks = Math.max(0, s.attackDelayTicks - (int) Math.round(3 * i)); s.blockChance *= 1 - 0.5 * i; }
            case AFRAID -> s.retreatHealth += 0.4 * i;
            case CONFUSED -> { s.reactionTicks += (int) Math.round(12 * i); s.aimErrorDegrees += 15 * i; }
            case ALERT -> s.reactionTicks = Math.max(1, s.reactionTicks - (int) Math.round(3 * i));
            case CONFIDENT -> s.retreatHealth *= 1 - 0.5 * i;
            case GRIEVING -> s.attackDelayTicks += (int) Math.round(8 * i);
            case CALM, CELEBRATORY -> {}
        }
        s.retreatHealth = Math.min(0.95, s.retreatHealth);
        return s;
    }
    private static Skill copy(Skill k) {
        return new Skill(k.reactionTicks, k.attackDelayTicks, k.aimErrorDegrees, k.strafe, k.blockChance, k.critChance, k.retreatHealth);
    }
}
