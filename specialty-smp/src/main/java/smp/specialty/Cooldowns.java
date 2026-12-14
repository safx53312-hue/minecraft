package smp.specialty;

import java.util.*;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;

/** Wall-clock cooldowns, so they survive death and relogging. */
public final class Cooldowns {
    private static final Map<String, Long> READY = new HashMap<>();

    public static boolean use(ServerPlayerEntity p, String ability, int seconds) {
        String key = p.getUuid() + ":" + ability;
        long now = System.currentTimeMillis();
        long ready = READY.getOrDefault(key, 0L);
        if (now < ready) {
            p.sendMessage(Text.literal(ability + ": " + ((ready - now + 999) / 1000) + "s"), true);
            return false;
        }
        READY.put(key, now + seconds * 1000L);
        return true;
    }
}
