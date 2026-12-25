package net.specialtysmp;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** All balance values. Edit config/specialtysmp.json and restart the server. */
public class SmpConfig {
	/**
	 * Bumped when defaults change, so old saved values can be migrated once. Starts at 1 on purpose: an old
	 * config file has no such entry, so Gson leaves it at 1 and load() upgrades the file to version 2.
	 */
	public int configVersion = 1;

	// ---- general rules ----
	/** Length of the PvP grace period (also changeable in game with /specialty grace set <minutes>). */
	public int graceMinutes = 5;
	/** Players cannot enter the Nether while the grace period is running. */
	public boolean lockNetherDuringGrace = true;
	/** After dealing or taking PvP damage you are "combat tagged" for this long. */
	public int combatTagSeconds = 30;
	/**
	 * While combat tagged, players who do NOT have Elytra selected cannot glide (their elytra stops working).
	 * Set to false to let everyone keep using elytra in combat.
	 */
	public boolean blockElytraForNonUsersInCombat = true;
	public int killRepeatCooldownMinutes = 10;
	public int switchLockSeconds = 15;
	public int comboLockoutSeconds = 20;
	public int attributionWindowSeconds = 15;
	/** Ultimate cooldown in seconds for specialty level 0..5. */
	public int[] ultimateCooldownSecondsByLevel = {360, 300, 240, 180, 120, 60};
	public boolean announceLevelUps = true;
	/** If true, damaging ultimates also hit mobs. Default: players only. */
	public boolean ultimatesAffectMobs = false;

	/** Starter kits. Entry format: "namespace:item*count" (count optional). Unknown ids are skipped. */
	public Map<String, List<String>> starterKits = defaultKits();

	// ---- ultimates ----
	public double bladeFlurryHearts = 7;
	public double bladeFlurryRange = 4.5;
	public double bladeFlurryConeDegrees = 140;

	public double shieldbreakerWindowSeconds = 5;
	public double shieldbreakerExtraHearts = 2;
	public double shieldbreakerDisableSeconds = 8;

	public double minecartBlastHearts = 8;
	public double minecartBlastRadius = 7;
	/** How long Minecart Blast stays armed waiting for you to explode a TNT minecart. */
	public double minecartBlastArmSeconds = 120;

	public double meteorHearts = 6;
	public double meteorRadius = 6;
	public double meteorLaunchSpeed = 1.9;
	public double meteorSlamSpeed = 3.0;

	public double lancerHearts = 4;
	public double lancerSpeed = 1.5;
	public int lancerTicks = 12;
	public double lancerRadius = 2.5;
	public double lancerSlownessSeconds = 20;
	/** Radius and power of the explosion at the end of the Spear dash (no block damage). */
	public double lancerBlastRadius = 4.5;
	public float lancerBlastPower = 3.0f;

	public double diveHearts = 8;
	public double diveBlockedHearts = 4;
	public double diveSpeed = 2.2;
	public int diveMaxTicks = 100;
	public double diveRange = 96;
	public double diveAimConeDegrees = 18;
	/** Charged creeper explosion power is 6. */
	public float craterPower = 6.0f;
	public boolean craterFire = true;
	public boolean craterBreaksBlocks = true;

	// ---- perks ----
	public double swordExtraHearts = 0.5;
	public double swordCritMultiplierL3 = 1.7;
	public double swordCritMultiplierL5 = 2.0;
	public double axeExtraHearts = 0.5;
	public double axeRechargeBonus = 0.10;
	public double axeShieldDisableSecondsL2 = 6;
	public double axeShieldDisableSecondsL5 = 7;
	public double cartSelfDamageReduction = 0.20;
	public double cartKnockbackBonus = 0.20;
	public int cartStackSize = 2;
	public double densityPerBlockPerLevel = 0.5;
	public double maceSmashBonus = 0.10;
	public double maceDiveSpeed = 2.0;
	public double maceAirLaunchSpeed = 1.1;
	public int maceAirLaunchCooldownSeconds = 12;
	/** Mace level 5: emulated Breach level for normal hits when the mace itself has none. */
	public int maceBreachEmulationLevel = 4;
	public int spearDashCooldownSeconds = 10;
	/** Blocks per tick pushed for spearDashTicks ticks (the dash then coasts). */
	public double spearDashSpeed = 1.0;
	public int spearDashTicks = 4;
	/** Blocks per tick of the aimed Lunge push (scaled by Lunge level). */
	public double spearLungeSpeed = 0.6;
	public double spearDashDistanceBonusL4 = 0.25;
	public double spearPierceFractionL3 = 0.25;
	public double elytraSpeedL2 = 1.1;
	public double elytraSpeedL3 = 1.2;
	public double elytraSpeedL4 = 1.35;
	/** Approximate vanilla glide speed (blocks/tick) the multipliers scale from. */
	public double elytraBaselineSpeed = 1.6;
	/** 1.0 = tuned so the settled glide speed matches the multiplier. Raise to ramp up faster (can overshoot). */
	public double elytraBoostStrength = 1.0;
	/** While combat tagged, Elytra users can hold at most this many fireworks (Elytra level 0-2). */
	public int elytraFireworkCapL1 = 16;
	/** Same, for Elytra level 3 and up. */
	public int elytraFireworkCapL3 = 24;
	/** Same, for Elytra level 5. */
	public int elytraFireworkCapL5 = 32;
	/** While combat tagged, everyone without Elytra selected can hold at most this many fireworks. */
	public int fireworkCapEveryone = 8;
	/** Seconds between firework uses, for every player. 0 = off. */
	public int fireworkCooldownSeconds = 5;
	public boolean enforceElytraFireworkCap = true;

	private static Map<String, List<String>> defaultKits() {
		Map<String, List<String>> m = new LinkedHashMap<>();
		m.put("sword", List.of("minecraft:iron_sword", "minecraft:shield", "minecraft:cooked_beef*16"));
		m.put("axe", List.of("minecraft:iron_axe", "minecraft:shield", "minecraft:cooked_beef*16"));
		m.put("cart", List.of("minecraft:tnt_minecart*2", "minecraft:crossbow", "minecraft:arrow*16", "minecraft:cooked_beef*16"));
		m.put("mace", List.of("minecraft:mace", "minecraft:cooked_beef*16"));
		m.put("spear", List.of("minecraft:iron_spear", "minecraft:shield", "minecraft:cooked_beef*16"));
		m.put("elytra", List.of("minecraft:elytra", "minecraft:firework_rocket*16", "minecraft:cooked_beef*16"));
		return m;
	}

	// ---------------------------------------------------------------
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static SmpConfig instance = new SmpConfig();

	public static SmpConfig get() {
		return instance;
	}

	public static void load() {
		Path file = FabricLoader.getInstance().getConfigDir().resolve("specialtysmp.json");
		try {
			if (Files.exists(file)) {
				try (Reader r = Files.newBufferedReader(file)) {
					SmpConfig loaded = GSON.fromJson(r, SmpConfig.class);
					if (loaded != null) instance = loaded;
				}
			}
			// Always rewrite so newly added options appear in the file.
			Files.createDirectories(file.getParent());
			try (Writer w = Files.newBufferedWriter(file)) {
				GSON.toJson(instance, w);
			}
		} catch (Exception e) {
			SpecialtySMP.LOGGER.error("Could not read/write specialtysmp.json, using defaults", e);
			instance = new SmpConfig();
		}
		if (instance.ultimateCooldownSecondsByLevel == null || instance.ultimateCooldownSecondsByLevel.length < 6) {
			instance.ultimateCooldownSecondsByLevel = new int[] {360, 300, 240, 180, 120, 60};
		}
		if (instance.starterKits == null) instance.starterKits = defaultKits();
		// One-time migration: older config files still hold the previous defaults.
		if (instance.configVersion < 2) {
			instance.elytraFireworkCapL1 = 16;
			instance.elytraFireworkCapL3 = 24;
			instance.spearDashSpeed = 1.0;
			instance.configVersion = 2;
			save();
		}
		if (instance.configVersion < 3) {
			instance.configVersion = 3;
			save();
		}
	}

	/** Writes the current values back to config/specialtysmp.json. */
	public static void save() {
		Path file = FabricLoader.getInstance().getConfigDir().resolve("specialtysmp.json");
		try {
			Files.createDirectories(file.getParent());
			try (Writer w = Files.newBufferedWriter(file)) {
				GSON.toJson(instance, w);
			}
		} catch (Exception e) {
			SpecialtySMP.LOGGER.error("Could not write specialtysmp.json", e);
		}
	}

	public int cooldownSeconds(int level) {
		int l = Math.max(0, Math.min(5, level));
		return ultimateCooldownSecondsByLevel[l];
	}
}
