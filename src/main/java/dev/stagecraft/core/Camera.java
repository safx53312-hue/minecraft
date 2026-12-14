package dev.stagecraft.core;

import java.util.*;

public final class Camera {
    private Camera() {}
    public enum Kind { PATH, FOLLOW, LOOK_AT, ORBIT }
    public static final class Key {
        public int tick; public double x, y, z; public float yaw, pitch; public Easing easing = Easing.SMOOTH;
    }
    public static final class Shot {
        public Kind kind = Kind.PATH;
        public List<Key> keys = new ArrayList<>();
        public String target;
        public double radius = 8, height = 3, degreesPerSecond = 20;

        public void add(Key k) {
            keys.removeIf(o -> o.tick == k.tick); keys.add(k); keys.sort(Comparator.comparingInt(a -> a.tick));
        }
        /** Returns x, y, z, yaw, pitch. target may be null for PATH shots. */
        public double[] at(double tick, double[] target3) {
            if (kind == Kind.ORBIT && target3 != null) {
                double a = Math.toRadians(tick / 20.0 * degreesPerSecond);
                return lookFrom(target3[0] + Math.sin(a) * radius, target3[1] + height, target3[2] + Math.cos(a) * radius, target3);
            }
            if (kind == Kind.FOLLOW && target3 != null) {
                Key k = keys.isEmpty() ? null : keys.get(0);
                double ox = k == null ? 0 : k.x, oy = k == null ? height : k.y, oz = k == null ? -radius : k.z;
                return lookFrom(target3[0] + ox, target3[1] + oy, target3[2] + oz, target3);
            }
            if (keys.isEmpty()) return null;
            Key a = keys.get(0), b = a;
            for (Key k : keys) { b = k; if (k.tick >= tick) break; a = k; }
            double u = a == b || b.tick == a.tick ? 1 : b.easing.apply((tick - a.tick) / (b.tick - a.tick));
            double x = Easing.lerp(a.x, b.x, u), y = Easing.lerp(a.y, b.y, u), z = Easing.lerp(a.z, b.z, u);
            if (kind == Kind.LOOK_AT && target3 != null) return lookFrom(x, y, z, target3);
            return new double[]{x, y, z, Easing.lerpAngle(a.yaw, b.yaw, u), Easing.lerp(a.pitch, b.pitch, u)};
        }
    }
    public static double[] lookFrom(double x, double y, double z, double[] t) {
        double dx = t[0] - x, dy = t[1] - y, dz = t[2] - z;
        double yaw = Math.toDegrees(Math.atan2(-dx, dz));
        double pitch = -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        return new double[]{x, y, z, yaw, pitch};
    }
}
