package smp.specialty;

import java.util.*;

/** Saved per player. No Minecraft types, so the rules can be tested on their own. */
public class PlayerData {
    public EnumMap<Style, Integer> points = new EnumMap<>(Style.class);
    public Style starter;
    public List<Style> fused = new ArrayList<>();
    public Style activeMastery;
    public List<String> tridentEffects = new ArrayList<>();
    public List<String> keptRelics = new ArrayList<>();

    public int points(Style s) { return points.getOrDefault(s, 0); }

    public void add(Style s, int delta) {
        points.put(s, Math.max(0, Math.min(5, points(s) + delta)));
        if (points(s) < 5) {
            if (fused.contains(s)) fused.clear();
            if (activeMastery == s) activeMastery = null;
        }
        if (points(s) == 5 && activeMastery == null) activeMastery = s;
    }

    /** Level whose perks work now: only one Level 5 perk is ever active. */
    public int level(Style s) {
        int p = points(s);
        return p == 5 && activeMastery != s ? 4 : p;
    }

    public boolean fuse(Style a, Style b) {
        if (a == b || points(a) < 5 || points(b) < 5) return false;
        fused = new ArrayList<>(List.of(a, b));
        activeMastery = a;
        return true;
    }

    public boolean choose(Style s) {
        if (!fused.contains(s)) return false;
        activeMastery = s;
        return true;
    }
}
