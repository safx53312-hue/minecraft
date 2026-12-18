package net.specialtysmp;

import java.util.ArrayList;
import java.util.List;

/** Everything saved per player. Plain fields so Gson can read/write it. */
public class PlayerData {
	public String name = "";
	public boolean initialized = false;
	public int[] levels = new int[6];
	/** Selected specialty id (e.g. "sword"). Null while in a combo. */
	public String selected = "sword";
	public String comboA = null;
	public String comboB = null;
	/** Epoch ms when each specialty's ultimate is ready again. Separate per specialty. */
	public long[] ultReadyAt = new long[6];
	public long comboLockUntil = 0;
	public long lastPvpAt = 0;
	public long maceAirLaunchReadyAt = 0;
	public long spearDashReadyAt = 0;
	/** Elytra Level 5 slot: the stored item (JSON). While gliding in armored mode this holds the chestplate instead. */
	public String elytraSlot = null;
	public boolean elytraSwapped = false;

	public void fix() {
		if (levels == null || levels.length != 6) levels = new int[6];
		if (ultReadyAt == null || ultReadyAt.length != 6) ultReadyAt = new long[6];
		for (int i = 0; i < 6; i++) levels[i] = Math.max(0, Math.min(5, levels[i]));
		if (selected == null && comboA == null) selected = "sword";
	}

	public int level(Specialty s) {
		return levels[s.ordinal()];
	}

	public boolean isCombo() {
		return comboA != null && comboB != null;
	}

	/** Specialties whose perks currently apply. */
	public List<Specialty> active() {
		List<Specialty> out = new ArrayList<>(2);
		if (isCombo()) {
			Specialty a = Specialty.parse(comboA);
			Specialty b = Specialty.parse(comboB);
			if (a != null) out.add(a);
			if (b != null && b != a) out.add(b);
		} else {
			Specialty s = Specialty.parse(selected);
			if (s != null) out.add(s);
		}
		return out;
	}

	public boolean isActive(Specialty s) {
		return active().contains(s);
	}

	/** True when the specialty is selected (or in the combo) AND at least this level. */
	public boolean has(Specialty s, int minLevel) {
		return isActive(s) && level(s) >= minLevel;
	}
}
