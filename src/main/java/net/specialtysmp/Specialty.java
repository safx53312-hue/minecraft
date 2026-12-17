package net.specialtysmp;

import java.util.Locale;

/** The six specialties. Numbers 1-6 are accepted wherever a style name is. */
public enum Specialty {
	SWORD("Sword", "Blade Flurry"),
	AXE("Axe", "Shieldbreaker"),
	CART("Cart", "Minecart Blast"),
	MACE("Mace", "Meteor Slam"),
	SPEAR("Spear", "Explosion Dash"),
	ELYTRA("Elytra", "Dive Bomb");

	public final String display;
	public final String ultimate;

	Specialty(String display, String ultimate) {
		this.display = display;
		this.ultimate = ultimate;
	}

	public int number() {
		return ordinal() + 1;
	}

	public String id() {
		return name().toLowerCase(Locale.ROOT);
	}

	/** Parses "sword", "Sword", "1" ... "6". Returns null when unknown. */
	public static Specialty parse(String raw) {
		if (raw == null) return null;
		String s = raw.trim().toLowerCase(Locale.ROOT);
		for (Specialty sp : values()) {
			if (sp.id().equals(s) || String.valueOf(sp.number()).equals(s)) return sp;
		}
		if (s.equals("tnt") || s.equals("minecart") || s.equals("tntminecart")) return CART;
		return null;
	}

	public static String[] suggestions() {
		return new String[] {"sword", "axe", "cart", "mace", "spear", "elytra", "1", "2", "3", "4", "5", "6"};
	}
}
