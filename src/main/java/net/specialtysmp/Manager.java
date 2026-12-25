package net.specialtysmp;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/** Levels, selection, combos, cooldown bookkeeping, kits and announcements. */
public final class Manager {
	private static final Random RNG = new Random();

	public static PlayerData get(UUID id) {
		return DataStore.players.computeIfAbsent(id, k -> {
			PlayerData d = new PlayerData();
			d.fix();
			return d;
		});
	}

	public static PlayerData get(ServerPlayer p) {
		PlayerData d = get(p.getUUID());
		d.name = p.getName().getString();
		return d;
	}

	public static boolean inGrace() {
		return DataStore.graceRemainingMs > 0;
	}

	/** True for combatTagSeconds after dealing or taking PvP damage. */
	public static boolean combatTagged(PlayerData d, long now) {
		return now - d.lastPvpAt < SmpConfig.get().combatTagSeconds * 1000L;
	}

	// ------------------------------------------------------------ grace period

	/** Starts (or restarts) the grace period for the given length and tells everyone. */
	public static void startGrace(long ms) {
		DataStore.graceRemainingMs = Math.max(0, ms);
		DataStore.save();
		broadcast(Component.literal("PvP grace period started: " + fmt(ms) + ". PvP, kill points, damaging ultimates"
			+ (SmpConfig.get().lockNetherDuringGrace ? " and the Nether are" : " are") + " disabled until it ends.")
			.withStyle(ChatFormatting.YELLOW));
		if (SpecialtySMP.server != null) Perks.evictFromNether(SpecialtySMP.server);
	}

	/** Ends the grace period right now. */
	public static void stopGrace() {
		DataStore.graceRemainingMs = 0;
		onGraceEnd();
	}

	/** Called once when the grace timer reaches zero (or an admin ends it). */
	public static void onGraceEnd() {
		DataStore.save();
		broadcast(Component.literal("The PvP grace period is over - PvP is now enabled!").withStyle(ChatFormatting.RED));
	}

	public static long now() {
		return System.currentTimeMillis();
	}

	// ------------------------------------------------------------ join

	public static void onJoin(ServerPlayer p) {
		PlayerData d = get(p);
		if (!d.initialized) {
			d.initialized = true;
			Specialty s = null;
			String pending = DataStore.pendingAssign.remove(p.getName().getString().toLowerCase(java.util.Locale.ROOT));
			if (pending != null) s = Specialty.parse(pending);
			boolean assigned = s != null;
			if (s == null) s = Specialty.values()[RNG.nextInt(Specialty.values().length)];
			for (int i = 0; i < 6; i++) d.levels[i] = 0;
			d.levels[s.ordinal()] = 1;
			d.selected = s.id();
			d.comboA = null;
			d.comboB = null;
			giveKit(p, s);
			p.sendSystemMessage(Component.literal((assigned ? "Welcome! An admin assigned you the " : "Welcome! You were assigned the ") + s.display
				+ " specialty (Level 1). Use /specialty to see your progress.").withStyle(ChatFormatting.GOLD));
		}
		if (inGrace()) {
			p.sendSystemMessage(Component.literal("PvP grace period: " + fmt(DataStore.graceRemainingMs)
				+ " left. PvP and kill points are disabled" + (SmpConfig.get().lockNetherDuringGrace ? ", and the Nether is closed." : "."))
				.withStyle(ChatFormatting.YELLOW));
		}
		DataStore.save();
	}

	public static void giveKit(ServerPlayer p, Specialty s) {
		if (SpecialtySMP.server != null) Kits.give(SpecialtySMP.server, p, s);
	}

	// ------------------------------------------------------------ levels

	/** Changes a level by delta (clamped 0..5). Returns the new level. */
	public static int addPoints(UUID id, String name, Specialty s, int delta, boolean admin) {
		PlayerData d = get(id);
		if (name != null && !name.isEmpty()) d.name = name;
		int old = d.levels[s.ordinal()];
		int now = Math.max(0, Math.min(5, old + delta));
		d.levels[s.ordinal()] = now;
		if (now != old) onLevelChanged(id, d, s, old, now, admin);
		return now;
	}

	private static void onLevelChanged(UUID id, PlayerData d, Specialty s, int old, int now, boolean admin) {
		MinecraftServer server = SpecialtySMP.server;
		String who = d.name.isEmpty() ? "A player" : d.name;
		if (now > old) {
			if (SmpConfig.get().announceLevelUps || admin) {
				String text = now >= 5 ? who + " mastered " + s.display + "!" : who + " reached " + s.display + " Level " + now + "!";
				if (admin) text += " (admin adjustment)";
				broadcast(Component.literal(text).withStyle(now >= 5 ? ChatFormatting.LIGHT_PURPLE : ChatFormatting.GREEN));
			}
			if (now >= 5 && allMastered(d)) {
				broadcast(Component.literal(who + " is now a GRANDMASTER - every specialty is mastered!")
					.withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
			}
		} else {
			if (admin) {
				broadcast(Component.literal(who + "'s " + s.display + " level was lowered to " + now + " by an admin.")
					.withStyle(ChatFormatting.YELLOW));
			} else if (server != null) {
				ServerPlayer p = server.getPlayerList().getPlayer(id);
				if (p != null) {
					p.sendSystemMessage(Component.literal("You lost a " + s.display + " point (now Level " + now + ").")
						.withStyle(ChatFormatting.RED));
				}
			}
		}
		// A combo needs both specialties at Level 5.
		if (d.isCombo() && now < 5) {
			Specialty a = Specialty.parse(d.comboA);
			Specialty b = Specialty.parse(d.comboB);
			if (a == s || b == s) {
				d.selected = (a == s ? b : a).id();
				d.comboA = null;
				d.comboB = null;
				if (server != null) {
					ServerPlayer p = server.getPlayerList().getPlayer(id);
					if (p != null) {
						p.sendSystemMessage(Component.literal("Your combo ended because " + s.display + " is no longer Level 5. Now using "
							+ Specialty.parse(d.selected).display + ".").withStyle(ChatFormatting.YELLOW));
					}
				}
			}
		}
		DataStore.save();
	}

	/** True when every specialty is Level 5 (Grandmaster). */
	public static boolean allMastered(PlayerData d) {
		for (Specialty s : Specialty.values()) {
			if (d.level(s) < 5) return false;
		}
		return true;
	}

	private static void broadcast(Component c) {
		MinecraftServer server = SpecialtySMP.server;
		if (server != null) server.getPlayerList().broadcastSystemMessage(c, false);
	}

	// ------------------------------------------------------------ selection

	/** Seconds the player must still wait before switching, or 0. */
	public static long switchLockRemaining(PlayerData d) {
		long remain = d.lastPvpAt + SmpConfig.get().switchLockSeconds * 1000L - now();
		return remain > 0 ? (remain + 999) / 1000 : 0;
	}

	/** Returns an error message, or null on success. */
	public static String select(ServerPlayer p, Specialty s) {
		PlayerData d = get(p);
		long lock = switchLockRemaining(d);
		if (lock > 0) return "You can switch specialties in " + lock + "s (no PvP damage dealt or taken).";
		d.selected = s.id();
		d.comboA = null;
		d.comboB = null;
		DataStore.save();
		return null;
	}

	public static String combine(ServerPlayer p, Specialty a, Specialty b) {
		PlayerData d = get(p);
		if (a == b) return "Pick two different specialties.";
		if (d.level(a) < 5 || d.level(b) < 5) return "Both specialties must be Level 5 (mastered) to combine.";
		long lock = switchLockRemaining(d);
		if (lock > 0) return "You can combine in " + lock + "s (no PvP damage dealt or taken).";
		d.comboA = a.id();
		d.comboB = b.id();
		d.selected = null;
		DataStore.save();
		return null;
	}

	public static String split(ServerPlayer p, Specialty keep) {
		PlayerData d = get(p);
		if (!d.isCombo()) return "You are not in a combo.";
		Specialty a = Specialty.parse(d.comboA);
		Specialty b = Specialty.parse(d.comboB);
		if (keep == null) keep = a;
		if (keep != a && keep != b) return "That specialty is not part of your combo.";
		long lock = switchLockRemaining(d);
		if (lock > 0) return "You can split in " + lock + "s (no PvP damage dealt or taken).";
		d.selected = keep.id();
		d.comboA = null;
		d.comboB = null;
		DataStore.save();
		return null;
	}

	// ------------------------------------------------------------ ultimates

	public static long ultRemainingMs(PlayerData d, Specialty s) {
		return Math.max(0, d.ultReadyAt[s.ordinal()] - now());
	}

	public static long comboLockRemainingMs(PlayerData d) {
		return d.isCombo() ? Math.max(0, d.comboLockUntil - now()) : 0;
	}

	/** Returns an error message, or null when the ultimate fired. */
	public static String activateUltimate(ServerPlayer p, Specialty s) {
		PlayerData d = get(p);
		if (!d.isActive(s)) return s.display + " is not your selected specialty.";
		if (d.level(s) < 1) return "You need at least 1 " + s.display + " point to use its ultimate.";
		if (inGrace()) return "PvP grace period is active - ultimates are disabled.";
		long lock = comboLockRemainingMs(d);
		if (lock > 0) return "Combo lockout: " + ((lock + 999) / 1000) + "s.";
		long cd = ultRemainingMs(d, s);
		if (cd > 0) return s.ultimate + " is on cooldown: " + fmt(cd) + ".";
		String err = Ultimates.activate(p, s);
		if (err != null) return err;
		d.ultReadyAt[s.ordinal()] = now() + SmpConfig.get().cooldownSeconds(d.level(s)) * 1000L;
		if (d.isCombo()) d.comboLockUntil = now() + SmpConfig.get().comboLockoutSeconds * 1000L;
		DataStore.save();
		return null;
	}

	public static String fmt(long ms) {
		long s = (ms + 999) / 1000;
		return (s / 60) + ":" + String.format("%02d", s % 60);
	}
}
