package smp.specialty;

import java.util.*;

public final class Scheduler {
    private record Task(long due, Runnable run) {}
    private static final List<Task> TASKS = new ArrayList<>();
    public static long tick = 0;

    public static void later(int ticks, Runnable run) { TASKS.add(new Task(tick + ticks, run)); }

    public static void advance() {
        tick++;
        List<Task> due = new ArrayList<>();
        TASKS.removeIf(t -> { if (t.due <= tick) { due.add(t); return true; } return false; });
        due.forEach(t -> t.run.run());
    }
}
