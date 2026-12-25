package net.specialtysmp;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Saves player data and the grace timer to <world>/specialtysmp/data.json.
 * Data is keyed by UUID, so it survives death, relogs and restarts.
 */
public final class DataStore {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	public static final Map<UUID, PlayerData> players = new HashMap<>();
	/** Admin-assigned starting specialties for players who have not joined yet (lowercase name -> specialty id). */
	public static final Map<String, String> pendingAssign = new HashMap<>();
	/** Remaining grace time in ms. -1 means "not initialised yet" (first ever launch). */
	public static long graceRemainingMs = -1;

	private static Path file;
	private static long lastTickMs;
	private static int saveCounter;

	private static final class Save {
		long graceRemainingMs = -1;
		Map<String, PlayerData> players = new HashMap<>();
		Map<String, String> pendingAssign = new HashMap<>();
	}

	public static void load(MinecraftServer server) {
		players.clear();
		pendingAssign.clear();
		file = server.getWorldPath(LevelResource.ROOT).resolve("specialtysmp").resolve("data.json");
		graceRemainingMs = -1;
		try {
			if (Files.exists(file)) {
				try (Reader r = Files.newBufferedReader(file)) {
					Save s = GSON.fromJson(r, Save.class);
					if (s != null) {
						graceRemainingMs = s.graceRemainingMs;
						if (s.pendingAssign != null) pendingAssign.putAll(s.pendingAssign);
						if (s.players != null) {
							for (Map.Entry<String, PlayerData> e : s.players.entrySet()) {
								try {
									PlayerData d = e.getValue();
									d.fix();
									players.put(UUID.fromString(e.getKey()), d);
								} catch (IllegalArgumentException ignored) {
								}
							}
						}
					}
				}
			}
		} catch (Exception e) {
			SpecialtySMP.LOGGER.error("Failed to load specialty data", e);
		}
		if (graceRemainingMs < 0) {
			// first ever launch of this world
			graceRemainingMs = (long) SmpConfig.get().graceMinutes * 60_000L;
		}
		lastTickMs = System.currentTimeMillis();
		save();
	}

	/** Called every server tick: counts the grace timer down and autosaves. */
	public static void tick() {
		long now = System.currentTimeMillis();
		long dt = Math.max(0, Math.min(1000, now - lastTickMs));
		lastTickMs = now;
		if (graceRemainingMs > 0) {
			graceRemainingMs = Math.max(0, graceRemainingMs - dt);
		}
		if (++saveCounter >= 200) { // every 10 seconds
			saveCounter = 0;
			save();
		}
	}

	public static synchronized void save() {
		if (file == null) return;
		try {
			Files.createDirectories(file.getParent());
			Save s = new Save();
			s.graceRemainingMs = graceRemainingMs;
			s.pendingAssign.putAll(pendingAssign);
			for (Map.Entry<UUID, PlayerData> e : players.entrySet()) {
				s.players.put(e.getKey().toString(), e.getValue());
			}
			Path tmp = file.resolveSibling("data.json.tmp");
			try (Writer w = Files.newBufferedWriter(tmp)) {
				GSON.toJson(s, w);
			}
			Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
		} catch (Exception e) {
			SpecialtySMP.LOGGER.error("Failed to save specialty data", e);
		}
	}
}
