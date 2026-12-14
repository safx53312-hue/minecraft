package dev.stagecraft.mod;

import dev.stagecraft.core.Model.Profile;
import dev.stagecraft.core.Timeline;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import java.util.*;

/** Samples characters every tick. A character under direct control is sampled from its director. */
final class Recorder {
    private static final class Take {
        final Timeline.Track track = new Timeline.Track();
        ItemStack[] last; int tick; boolean using;
    }
    private final Stage stage;
    private final Map<String, Take> takes = new LinkedHashMap<>();
    Recorder(Stage stage) { this.stage = stage; }

    boolean active() { return !takes.isEmpty(); }
    boolean recording(String profileId) { return takes.containsKey(profileId); }
    Set<String> ids() { return takes.keySet(); }

    void start(Profile p, String trackName) {
        Take t = new Take();
        t.track.name = trackName;
        t.track.actorId = p.id;
        takes.put(p.id, t);
    }

    /** Who the actions come from: the director if the character is controlled, else the character itself. */
    private ServerPlayer source(String profileId) {
        ServerPlayer d = stage.directorOf(profileId);
        return d != null ? d : stage.bot(profileId);
    }

    void event(ServerPlayer who, String type, String data) { add(who, type, data, 0, 0, 0, 0); }

    void add(ServerPlayer who, String type, String data, int x, int y, int z, int n) {
        if (takes.isEmpty()) return;
        for (var e : takes.entrySet()) {
            if (source(e.getKey()) != who) continue;
            Take t = e.getValue();
            Timeline.Event ev = new Timeline.Event(t.tick, type, data);
            ev.x = x; ev.y = y; ev.z = z; ev.n = n;
            t.track.events.add(ev);
        }
    }

    void tick() {
        for (var e : takes.entrySet()) {
            ServerPlayer s = source(e.getKey());
            if (s == null) continue;
            Take t = e.getValue();
            if (t.tick == 0) t.track.dim = s.level().dimension().location().toString();
            Timeline.Frame f = new Timeline.Frame();
            f.x = s.getX(); f.y = s.getY(); f.z = s.getZ();
            f.yaw = s.getYRot(); f.pitch = s.getXRot(); f.head = s.getYHeadRot();
            f.sneak = s.isShiftKeyDown(); f.sprint = s.isSprinting(); f.ground = s.onGround();
            f.slot = s.getInventory().selected; f.pose = s.getPose().ordinal();

            int size = s.getInventory().getContainerSize();
            boolean first = t.last == null;
            if (first) { t.last = new ItemStack[size]; Arrays.fill(t.last, ItemStack.EMPTY); }
            for (int i = 0; i < size; i++) {
                ItemStack now = s.getInventory().getItem(i);
                if (first ? !now.isEmpty() : !ItemStack.matches(now, t.last[i])) {
                    t.last[i] = now.copy();
                    Timeline.Event ev = new Timeline.Event(t.tick, "equip", Items_.save(s, now));
                    ev.n = i;
                    t.track.events.add(ev);
                }
            }
            if (s.isUsingItem() != t.using) {
                t.using = s.isUsingItem();
                t.track.events.add(new Timeline.Event(t.tick, t.using ? "useStart" : "useStop",
                    s.getUsedItemHand() == InteractionHand.OFF_HAND ? "off" : "main"));
            }
            t.track.frames.add(f);
            t.tick++;
        }
    }

    /** Saves every take into the project and returns the track names. */
    List<String> stop() {
        List<String> names = new ArrayList<>();
        for (var e : takes.entrySet()) {
            Take t = e.getValue();
            if (t.track.frames.isEmpty()) continue;
            stage.project.tracks.put(t.track.name, t.track);
            Profile p = stage.project.bots.get(e.getKey());
            if (p != null) { p.track = t.track.name; p.playback = true; }
            names.add(t.track.name);
        }
        takes.clear();
        return names;
    }
}
