package dev.stagecraft.core;

import java.util.*;

/** Slot offsets. +z is forward, +x is the leader's right. */
public final class Formation {
    private Formation() {}
    public enum Type { FILE, ROWS, LINE, WEDGE, CIRCLE, RING }
    public enum Relation { BEHIND, BESIDE, AROUND }

    public static final class Spec {
        public Type type = Type.ROWS; public Relation relation = Relation.BEHIND;
        public int rows = 3; public double spacing = 2;
        /** Radius for circles and rings; 0 picks one large enough for the group. */
        public double size = 0;
        /** Degrees added to the leader's facing. */
        public double turn = 0;
    }

    public static List<double[]> slots(Spec s, int n) {
        List<double[]> out = new ArrayList<>(n);
        double gap = Math.max(1, s.spacing);
        switch (s.type) {
            case FILE -> { for (int i = 0; i < n; i++) out.add(new double[]{0, -i * gap}); }
            case LINE -> { for (int i = 0; i < n; i++) out.add(new double[]{(i - (n - 1) / 2.0) * gap, 0}); }
            case ROWS -> {
                int rows = Math.max(1, Math.min(s.rows, Math.max(1, n)));
                int per = (n + rows - 1) / rows;
                for (int i = 0; i < n; i++) {
                    int r = i / per, inRow = Math.min(per, n - r * per);
                    out.add(new double[]{(i % per - (inRow - 1) / 2.0) * gap, -r * gap});
                }
            }
            case WEDGE -> {
                for (int i = 0; i < n; i++) {
                    int rank = (i + 1) / 2; double side = i == 0 ? 0 : (i % 2 == 1 ? -1 : 1);
                    out.add(new double[]{side * rank * gap, -rank * gap});
                }
            }
            case CIRCLE, RING -> {
                // CIRCLE is one loop; RING is concentric loops.
                double radius = s.size > 0 ? s.size : Math.max(3, s.type == Type.CIRCLE ? n * gap / (2 * Math.PI) : 3);
                int placed = 0;
                while (placed < n) {
                    int cap = s.type == Type.CIRCLE ? n : Math.max(1, (int) Math.floor(2 * Math.PI * radius / gap));
                    int count = Math.min(cap, n - placed);
                    for (int i = 0; i < count; i++) {
                        double a = 2 * Math.PI * i / count;
                        out.add(new double[]{Math.sin(a) * radius, Math.cos(a) * radius});
                    }
                    placed += count; radius += gap;
                }
            }
        }
        boolean centered = s.type == Type.CIRCLE || s.type == Type.RING;
        if (!centered) {
            for (double[] p : out) {
                if (s.relation == Relation.BEHIND) p[1] -= gap;
                else if (s.relation == Relation.BESIDE) p[0] += p[0] >= 0 ? gap * 2 : -gap * 2;
            }
        }
        return out;
    }

    /** Rotate a local slot by a Minecraft yaw (0 = +Z, 90 = -X). Returns world dx, dz. */
    public static double[] rotate(double[] slot, double yawDegrees) {
        double r = Math.toRadians(yawDegrees), sin = Math.sin(r), cos = Math.cos(r);
        return new double[]{-slot[0] * cos - slot[1] * sin, -slot[0] * sin + slot[1] * cos};
    }
}
