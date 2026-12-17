package net.specialtysmp;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** Tiny tick scheduler used by ultimates and delayed effects. */
public final class Scheduler {
	public interface Task {
		/** Return true when the task is finished and should be removed. */
		boolean tick();
	}

	private static final List<Task> tasks = new ArrayList<>();
	private static final List<Task> pending = new ArrayList<>();

	public static void add(Task t) {
		pending.add(t);
	}

	public static void after(int ticks, Runnable r) {
		int[] left = {Math.max(1, ticks)};
		add(() -> {
			if (--left[0] <= 0) {
				r.run();
				return true;
			}
			return false;
		});
	}

	public static void tick() {
		if (!pending.isEmpty()) {
			tasks.addAll(pending);
			pending.clear();
		}
		Iterator<Task> it = tasks.iterator();
		while (it.hasNext()) {
			Task t = it.next();
			try {
				if (t.tick()) it.remove();
			} catch (Throwable e) {
				SpecialtySMP.LOGGER.error("Scheduled task failed", e);
				it.remove();
			}
		}
	}

	public static void clear() {
		tasks.clear();
		pending.clear();
	}
}
