package smp.specialty;

import java.util.*;

public final class Rules {
    public static final long PAIR_LIMIT_MS = 10 * 60_000L;
    private final Map<String, Long> pairs = new HashMap<>();

    /** Moves a point for a kill. Returns false when the pair is still limited. */
    public boolean transfer(UUID killerId, PlayerData killer, UUID victimId, PlayerData victim, Style style, long now) {
        if (style == null || killerId.equals(victimId)) return false;
        String key = killerId.compareTo(victimId) < 0 ? killerId + ":" + victimId : victimId + ":" + killerId;
        Long last = pairs.get(key);
        if (last != null && now - last < PAIR_LIMIT_MS) return false;
        pairs.put(key, now);
        killer.add(style, 1);
        victim.add(style, -1);
        return true;
    }

    /** Health points (2 = one heart). Original rule: 1 per block beyond 3, no cap. */
    public static float stompDamage(double fall) {
        return (float) Math.max(0, fall - 3);
    }
}
