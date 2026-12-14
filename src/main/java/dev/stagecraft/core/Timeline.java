package dev.stagecraft.core;

import java.util.*;

/** Recorded tracks and the edits that can be made to them without re-recording. */
public final class Timeline {
    private Timeline() {}

    public static final class Frame {
        public double x, y, z; public float yaw, pitch, head;
        public boolean sneak, sprint, ground; public int slot;
        public Frame copy() {
            Frame f = new Frame(); f.x = x; f.y = y; f.z = z; f.yaw = yaw; f.pitch = pitch; f.head = head;
            f.sneak = sneak; f.sprint = sprint; f.ground = ground; f.slot = slot; return f;
        }
    }
    /** type: swing, attack, useStart, useStop, useBlock, break, drop, swap, equip, pose, say. */
    public static final class Event {
        public int tick; public String type, data; public int x, y, z, n;
        public Event() {}
        public Event(int tick, String type, String data) { this.tick = tick; this.type = type; this.data = data; }
    }
    /** A position correction at a given local tick, blended into the recording. */
    public static final class Key {
        public int tick; public double dx, dy, dz; public Easing easing = Easing.SMOOTH;
    }

    public static final class Track {
        public String name, actorId, dim = "minecraft:overworld";
        public List<Frame> frames = new ArrayList<>();
        public List<Event> events = new ArrayList<>();
        public List<Key> keys = new ArrayList<>();
        public int trimStart = 0, trimEnd = -1;
        /** Scene tick at which this track begins. */
        public int offset = 0;
        public double speed = 1, dx, dy, dz;
        public boolean paused;

        public int end() { return trimEnd < 0 ? frames.size() - 1 : Math.min(trimEnd, frames.size() - 1); }
        /** Length in scene ticks. */
        public int duration() { return frames.isEmpty() ? 0 : (int) Math.ceil((end() - trimStart) / speed) + 1; }
        public double local(double sceneTick) { return trimStart + (sceneTick - offset) * speed; }

        public void trim(int from, int to) {
            trimStart = Math.max(0, Math.min(from, frames.size() - 1));
            trimEnd = to < 0 ? -1 : Math.max(trimStart, Math.min(to, frames.size() - 1));
        }
        public void key(int tick, double x, double y, double z, Easing easing) {
            keys.removeIf(k -> k.tick == tick);
            Key k = new Key(); k.tick = tick; k.dx = x; k.dy = y; k.dz = z; k.easing = easing;
            keys.add(k); keys.sort(Comparator.comparingInt(a -> a.tick));
        }

        /** The pose at a scene tick, or null when the track has not started or is empty. */
        public Frame sample(double sceneTick) {
            if (frames.isEmpty() || sceneTick < offset) return null;
            double t = Math.min(local(sceneTick), end());
            int i = (int) Math.floor(t), j = Math.min(i + 1, end());
            double a = t - i;
            Frame p = frames.get(i), q = frames.get(j), f = p.copy();
            f.x = Easing.lerp(p.x, q.x, a) + dx; f.y = Easing.lerp(p.y, q.y, a) + dy; f.z = Easing.lerp(p.z, q.z, a) + dz;
            f.yaw = Easing.lerpAngle(p.yaw, q.yaw, a); f.head = Easing.lerpAngle(p.head, q.head, a);
            f.pitch = (float) Easing.lerp(p.pitch, q.pitch, a);
            double[] c = correction(t); f.x += c[0]; f.y += c[1]; f.z += c[2];
            return f;
        }
        private double[] correction(double t) {
            if (keys.isEmpty()) return new double[]{0, 0, 0};
            Key prev = null;
            for (Key k : keys) {
                if (k.tick >= t) {
                    double from = prev == null ? 0 : prev.tick;
                    double u = k.tick == from ? 1 : k.easing.apply((t - from) / (k.tick - from));
                    double px = prev == null ? 0 : prev.dx, py = prev == null ? 0 : prev.dy, pz = prev == null ? 0 : prev.dz;
                    return new double[]{Easing.lerp(px, k.dx, u), Easing.lerp(py, k.dy, u), Easing.lerp(pz, k.dz, u)};
                }
                prev = k;
            }
            return new double[]{prev.dx, prev.dy, prev.dz};
        }
        /** Events in scene-time window (from, to], in recorded order. Pass from = -1 for the first tick. */
        public List<Event> between(double from, double to) {
            List<Event> out = new ArrayList<>();
            double lo = from < offset ? trimStart - 1 : local(from), hi = Math.min(local(to), end());
            if (to < offset) return out;
            for (Event e : events) if (e.tick > lo && e.tick <= hi) out.add(e);
            return out;
        }
    }
}
