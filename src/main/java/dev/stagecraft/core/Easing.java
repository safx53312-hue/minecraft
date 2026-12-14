package dev.stagecraft.core;

public enum Easing {
    LINEAR, SMOOTH, EASE_IN, EASE_OUT, STEP;
    public double apply(double t) {
        t = Math.max(0, Math.min(1, t));
        return switch (this) {
            case LINEAR -> t;
            case SMOOTH -> t * t * (3 - 2 * t);
            case EASE_IN -> t * t;
            case EASE_OUT -> 1 - (1 - t) * (1 - t);
            case STEP -> t >= 1 ? 1 : 0;
        };
    }
    public static double lerp(double a, double b, double t) { return a + (b - a) * t; }
    public static float lerpAngle(float a, float b, double t) {
        float d = ((b - a) % 360 + 540) % 360 - 180;
        return (float) (a + d * t);
    }
}
