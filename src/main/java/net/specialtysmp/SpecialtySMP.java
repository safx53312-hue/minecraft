package net.specialtysmp;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class SpecialtySMP implements ModInitializer {
	public static final String MOD_ID = "specialtysmp";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	/** Set while a server is running. */
	public static volatile MinecraftServer server;

	@Override
	public void onInitialize() {
		SmpConfig.load();
		Kits.load();
		Combat.register();
		SpecialtyCommands.register();

		ServerLifecycleEvents.SERVER_STARTED.register(s -> {
			server = s;
			DataStore.load(s);
			Scheduler.clear();
			LOGGER.info("Specialty SMP loaded. PvP grace remaining: {} ms", DataStore.graceRemainingMs);
		});
		ServerLifecycleEvents.SERVER_STOPPING.register(s -> {
			for (net.minecraft.server.level.ServerPlayer p : s.getPlayerList().getPlayers()) Perks.restoreAll(p);
			DataStore.save();
		});
		ServerLifecycleEvents.SERVER_STOPPED.register(s -> {
			server = null;
		});
		ServerPlayConnectionEvents.JOIN.register((handler, sender, s) -> Manager.onJoin(handler.getPlayer()));
		ServerPlayConnectionEvents.DISCONNECT.register((handler, s) -> {
			Perks.restoreAll(handler.getPlayer());
			DataStore.save();
		});
		ServerTickEvents.END_SERVER_TICK.register(s -> {
			boolean wasInGrace = Manager.inGrace();
			DataStore.tick();
			if (wasInGrace && !Manager.inGrace()) Manager.onGraceEnd();
			Scheduler.tick();
			Perks.tick(s);
		});
	}
}
