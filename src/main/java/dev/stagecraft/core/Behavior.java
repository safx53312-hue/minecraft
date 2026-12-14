package dev.stagecraft.core;

import dev.stagecraft.core.Model.*;
import java.util.*;

/**
 * Which instruction wins. Highest first:
 *  1. retreat-at-low-health tag (only while health is below the character's retreat line)
 *  2. the character's individual order
 *  3. squad order
 *  4. faction order
 *  5. tag rules (individual override beats the shared rule), in TAG_PRIORITY order
 *  6. idle
 * A broken morale (see Morale) turns attacking orders into flight; that is applied by the caller.
 */
public final class Behavior {
    private Behavior() {}

    public static final List<String> TAG_PRIORITY = List.of(
        "protect-leader", "help-ally", "attack-selected-player", "attack-enemy-team",
        "guard-area", "follow-leader", "hold-position");

    public record Decision(Order order, String source) {}

    public static Map<String, Order> defaultTagRules() {
        Map<String, Order> m = new LinkedHashMap<>();
        m.put("protect-leader", new Order(OrderType.PROTECT, null));
        m.put("help-ally", new Order(OrderType.HELP, null));
        m.put("attack-selected-player", new Order(OrderType.ATTACK, null));
        m.put("attack-enemy-team", new Order(OrderType.ATTACK_ENEMIES, null));
        m.put("guard-area", new Order(OrderType.GUARD, null));
        m.put("follow-leader", new Order(OrderType.FOLLOW, null));
        m.put("hold-position", new Order(OrderType.HOLD, null));
        m.put("retreat-at-low-health", new Order(OrderType.RETREAT, null));
        return m;
    }

    public static Decision resolve(Project pr, Profile p, double healthFraction) {
        Group squad = p.squad == null ? null : pr.groups.get(p.squad);
        Group faction = p.faction == null ? null : pr.groups.get(p.faction);
        Set<String> tags = new LinkedHashSet<>(p.tags);
        if (squad != null) tags.addAll(squad.tags);
        if (faction != null) tags.addAll(faction.tags);

        if (tags.contains("retreat-at-low-health")) {
            double line = Stats.skill(p, faction == null ? null : faction.difficulty).retreatHealth;
            if (healthFraction < Math.max(line, 0.2)) return new Decision(new Order(OrderType.RETREAT, null), "low health");
        }
        if (p.order != null) return new Decision(p.order, "individual order");
        if (squad != null && squad.order != null) return new Decision(squad.order, "squad " + squad.name);
        if (faction != null && faction.order != null) return new Decision(faction.order, "faction " + faction.name);
        Zone zone = p.zone == null ? null : pr.zones.get(p.zone);
        if (zone != null) {
            Order o = new Order(zone.behavior, null);
            o.pos = zone.pos;
            return new Decision(o, "zone " + p.zone);
        }
        for (String tag : TAG_PRIORITY) {
            if (!tags.contains(tag)) continue;
            Order o = p.tagOverrides.getOrDefault(tag, pr.tagRules.get(tag));
            if (o != null) return new Decision(o, "tag " + tag);
        }
        return new Decision(new Order(OrderType.IDLE, null), "default");
    }
}
