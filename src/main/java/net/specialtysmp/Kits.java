package net.specialtysmp;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.reflect.TypeToken;
import com.mojang.serialization.JsonOps;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Starter kits. An admin can save any specialty's kit straight from their own inventory with
 * "/specialty kit <style> set" (enchantments and names are kept). Saved kits live in
 * config/specialtysmp-kits.json. If no kit is saved for a specialty, the simple
 * "starterKits" list in config/specialtysmp.json is used.
 */
public final class Kits {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Type TYPE = new TypeToken<LinkedHashMap<String, List<JsonElement>>>() {}.getType();

	private static Map<String, List<JsonElement>> saved = new LinkedHashMap<>();
	private static Map<String, Item> itemLookup;

	private static Path file() {
		return FabricLoader.getInstance().getConfigDir().resolve("specialtysmp-kits.json");
	}

	public static void load() {
		saved = new LinkedHashMap<>();
		Path f = file();
		try {
			if (Files.exists(f)) {
				try (Reader r = Files.newBufferedReader(f)) {
					Map<String, List<JsonElement>> m = GSON.fromJson(r, TYPE);
					if (m != null) saved = m;
				}
			}
		} catch (Exception e) {
			SpecialtySMP.LOGGER.error("Could not read specialtysmp-kits.json", e);
		}
	}

	private static void write() {
		try {
			Files.createDirectories(file().getParent());
			try (Writer w = Files.newBufferedWriter(file())) {
				GSON.toJson(saved, w);
			}
		} catch (Exception e) {
			SpecialtySMP.LOGGER.error("Could not write specialtysmp-kits.json", e);
		}
	}

	public static boolean hasCustom(Specialty s) {
		List<JsonElement> l = saved.get(s.id());
		return l != null && !l.isEmpty();
	}

	/** Saves every item in the admin's inventory (main, armor, offhand) as this specialty's kit. */
	public static int setFromInventory(MinecraftServer server, ServerPlayer admin, Specialty s) {
		Perks.restoreAll(admin); // never save a kit that carries temporary perk enchantments
		var ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
		List<JsonElement> out = new ArrayList<>();
		Inventory inv = admin.getInventory();
		for (int i = 0; i < inv.getContainerSize(); i++) {
			ItemStack st = inv.getItem(i);
			if (st.isEmpty()) continue;
			Optional<JsonElement> enc = ItemStack.CODEC.encodeStart(ops, st).result();
			enc.ifPresent(out::add);
		}
		saved.put(s.id(), out);
		write();
		return out.size();
	}

	public static void reset(Specialty s) {
		saved.remove(s.id());
		write();
	}

	/** The kit's stacks (fresh copies). */
	public static List<ItemStack> stacksFor(MinecraftServer server, Specialty s) {
		List<ItemStack> out = new ArrayList<>();
		if (hasCustom(s)) {
			var ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
			for (JsonElement je : saved.get(s.id())) {
				Optional<ItemStack> st = ItemStack.CODEC.parse(ops, je).result();
				st.ifPresent(out::add);
			}
			return out;
		}
		List<String> kit = SmpConfig.get().starterKits.get(s.id());
		if (kit == null) return out;
		for (String entry : kit) {
			String id = entry;
			int count = 1;
			int star = entry.indexOf('*');
			if (star > 0) {
				id = entry.substring(0, star).trim();
				try {
					count = Integer.parseInt(entry.substring(star + 1).trim());
				} catch (NumberFormatException ignored) {
				}
			}
			Item item = items().get(id.trim());
			if (item == null) {
				SpecialtySMP.LOGGER.warn("Starter kit item not found, skipping: {}", id);
				continue;
			}
			out.add(new ItemStack(item, Math.max(1, count)));
		}
		return out;
	}

	public static int give(MinecraftServer server, ServerPlayer p, Specialty s) {
		List<ItemStack> stacks = stacksFor(server, s);
		for (ItemStack stack : stacks) {
			if (!p.getInventory().add(stack)) p.drop(stack, false);
		}
		return stacks.size();
	}

	private static Map<String, Item> items() {
		if (itemLookup == null) {
			itemLookup = new HashMap<>();
			for (Item it : BuiltInRegistries.ITEM) {
				itemLookup.put(BuiltInRegistries.ITEM.getKey(it).toString(), it);
			}
		}
		return itemLookup;
	}
}
