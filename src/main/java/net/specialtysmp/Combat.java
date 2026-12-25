package net.specialtysmp;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.tags.ItemTags;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** PvP tracking, kill attribution and point awards. */
public final class Combat {
	public static final class Hit {
		UUID attacker;
		Specialty style;
		long time;
	}

	/** Last PvP hit per victim. */
	public static final Map<UUID, Hit> lastHit = new HashMap<>();
	/** Set by ultimates right before they deal damage, so the hit is credited to the right style. */
	public static final Map<UUID, Specialty> pendingStyle = new HashMap<>();
	/** Last time a player was gliding or used a firework. */
	public static final Map<UUID, Long> elytraUsedAt = new HashMap<>();
	/** "killer:victim" -> time of the last credited kill. */
	private static final Map<String, Long> killPairs = new HashMap<>();
	/** TNT minecart entity -> player believed to have set it off. */
	public static final Map<UUID, UUID> cartCause = new HashMap<>();
	/** Last time a player shot a projectile (used to find who exploded a cart with a burning arrow). */
	private static final Map<UUID, Long> lastShot = new HashMap<>();
	private static final Set<UUID> handledCarts = new HashSet<>();

	public static void register() {
		ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
			if (entity instanceof ServerPlayer v && Ultimates.damageImmune(v, source)) return false;
			ServerPlayer atk = attackerOf(source);
			if (atk != null && entity instanceof ServerPlayer v2 && atk != v2 && Manager.inGrace()) return false;
			// Any PvP hit that is about to land (melee, spear jab, projectile, ultimate) starts the combat tag.
			if (atk != null && entity instanceof ServerPlayer v3 && atk != v3) tagBoth(atk, v3);
			return true;
		});

		ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, baseTaken, taken, blocked) -> {
			if (!(entity instanceof ServerPlayer victim)) return;
			ServerPlayer atk = attackerOf(source);
			if (atk == null || atk == victim) return;
			long now = Manager.now();
			Manager.get(atk).lastPvpAt = now;
			Manager.get(victim).lastPvpAt = now;
			Specialty style = pendingStyle.get(victim.getUUID());
			if (style == null) style = styleOf(source, atk);
			Hit h = new Hit();
			h.attacker = atk.getUUID();
			h.style = style;
			h.time = now;
			lastHit.put(victim.getUUID(), h);
		});

		ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
			if (entity instanceof ServerPlayer victim) onPlayerDeath(victim, source);
		});

		// Track who sets off TNT minecarts.
		UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
			if (entity.getType() == EntityType.TNT_MINECART && player instanceof ServerPlayer sp) {
				cartCause.put(entity.getUUID(), sp.getUUID());
			}
			return InteractionResult.PASS;
		});
		AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
			// Grace period: players cannot hit each other at all (no hit, no knockback).
			if (Manager.inGrace() && entity instanceof ServerPlayer && player instanceof ServerPlayer sp0 && entity != player) {
				Perks.notice(sp0, "PvP is disabled during the grace period (" + Manager.fmt(DataStore.graceRemainingMs) + " left).");
				return InteractionResult.FAIL;
			}
			// Melee: tag both players the moment a swing is aimed at another player, even if the hit is then
			// blocked by a shield, absorbed, or ignored because of hit-invulnerability frames.
			if (entity instanceof ServerPlayer meleeVictim && player instanceof ServerPlayer meleeAttacker && meleeVictim != meleeAttacker) {
				tagBoth(meleeAttacker, meleeVictim);
			}
			if (entity.getType() == EntityType.TNT_MINECART && player instanceof ServerPlayer sp) {
				cartCause.put(entity.getUUID(), sp.getUUID());
			}
			return InteractionResult.PASS;
		});
		// Items that are dropped or loaded from the world never keep a temporary perk enchantment.
		ServerEntityEvents.ENTITY_LOAD.register((entity, world) -> {
			if (entity instanceof net.minecraft.world.entity.item.ItemEntity ie) Perks.stripBoosts(world, ie.getItem());
		});
		// Dying drops your items: put them back to normal first.
		ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
			if (entity instanceof ServerPlayer sp) Perks.restoreAll(sp);
			return true;
		});
		ServerEntityEvents.ENTITY_LOAD.register((entity, world) -> {
			if (entity instanceof Projectile proj && proj.getOwner() instanceof ServerPlayer sp) {
				lastShot.put(sp.getUUID(), Manager.now());
				Perks.onProjectileLoad(proj, sp);
			}
		});
		ServerEntityEvents.ENTITY_UNLOAD.register((entity, world) -> {
			if (entity.getType() == EntityType.TNT_MINECART && entity.isRemoved()
				&& entity.getRemovalReason() == Entity.RemovalReason.DISCARDED) {
				Ultimates.onCartExploded(entity);
			}
			cartCause.remove(entity.getUUID());
		});
		net.fabricmc.fabric.api.event.player.UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
			if (player instanceof ServerPlayer sp && player.getItemInHand(hand).is(Items.FIREWORK_ROCKET)) {
				Perks.onFireworkUse(sp, player.getItemInHand(hand));
			}
			return InteractionResult.PASS;
		});
		UseItemCallback.EVENT.register((player, level, hand) -> {
			if (player instanceof ServerPlayer sp) {
				if (player.getItemInHand(hand).is(Items.FIREWORK_ROCKET)) {
					elytraUsedAt.put(sp.getUUID(), Manager.now());
					Perks.onFireworkUse(sp, player.getItemInHand(hand));
				}
				if (Points.redeem(sp, player.getItemInHand(hand))) return InteractionResult.SUCCESS;
				if (Perks.onUse(sp, hand)) return InteractionResult.SUCCESS; // crouch + right-click with a spear
			}
			return InteractionResult.PASS;
		});
	}

	/** Marks two players as "in PvP" now: starts the combat tag and the 15 s specialty-switch lock for both. */
	private static void tagBoth(ServerPlayer a, ServerPlayer b) {
		long now = Manager.now();
		Manager.get(a).lastPvpAt = now;
		Manager.get(b).lastPvpAt = now;
	}

	/** The player responsible for a damage source (melee, projectile, ultimate or TNT minecart). */
	public static ServerPlayer attackerOf(DamageSource source) {
		Entity e = source.getEntity();
		if (e instanceof ServerPlayer p) return p;
		Entity d = source.getDirectEntity();
		if (d != null && d.getType() == EntityType.TNT_MINECART) return cartOwner(d);
		return null;
	}

	/** Best guess of who set off a TNT minecart. */
	public static ServerPlayer cartOwner(Entity cart) {
		MinecraftServer server = SpecialtySMP.server;
		if (server == null) return null;
		UUID id = cartCause.get(cart.getUUID());
		if (id != null) {
			ServerPlayer p = server.getPlayerList().getPlayer(id);
			if (p != null) return p;
		}
		// Fallback: whoever shot something most recently (burning arrow / fire charge) within 40 blocks.
		ServerPlayer best = null;
		long bestTime = 0;
		long now = Manager.now();
		for (Map.Entry<UUID, Long> e : lastShot.entrySet()) {
			if (now - e.getValue() > 8000) continue;
			ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
			if (p == null || p.level() != cart.level()) continue;
			if (p.distanceToSqr(cart) > 40 * 40) continue;
			if (e.getValue() > bestTime) {
				bestTime = e.getValue();
				best = p;
			}
		}
		return best;
	}

	public static boolean markCartHandled(UUID cart) {
		return handledCarts.add(cart);
	}

	public static Specialty weaponStyle(ItemStack stack) {
		if (stack.is(ItemTags.SWORDS)) return Specialty.SWORD;
		if (stack.is(ItemTags.AXES)) return Specialty.AXE;
		if (stack.is(Items.MACE)) return Specialty.MACE;
		if (stack.is(ItemTags.SPEARS)) return Specialty.SPEAR;
		return null;
	}

	/** Style of a hit as it lands (before Elytra priority is applied). */
	public static Specialty styleOf(DamageSource source, ServerPlayer atk) {
		Entity d = source.getDirectEntity();
		if (d != null && d.getType() == EntityType.TNT_MINECART) return Specialty.CART;
		if (source.is(DamageTypes.PLAYER_ATTACK)) return weaponStyle(atk.getMainHandItem());
		return null;
	}

	/** Called every tick for each player: keeps Elytra attribution fresh. */
	public static void tickPlayer(ServerPlayer p) {
		if (p.isFallFlying()) elytraUsedAt.put(p.getUUID(), Manager.now());
	}

	private static void onPlayerDeath(ServerPlayer victim, DamageSource source) {
		ServerPlayer killer = attackerOf(source);
		Specialty ult = pendingStyle.get(victim.getUUID());
		lastHit.remove(victim.getUUID());
		if (killer == null || killer == victim) return; // environment / suicide: no points
		if (Manager.inGrace()) return;

		long now = Manager.now();
		long window = SmpConfig.get().attributionWindowSeconds * 1000L;
		Specialty style;
		Long ea = elytraUsedAt.get(killer.getUUID());
		if (ea != null && now - ea <= window) {
			style = Specialty.ELYTRA; // Elytra action in the window overrides the final hit's style
		} else {
			style = ult != null ? ult : styleOf(source, killer);
		}
		if (style == null) return;

		String key = killer.getUUID() + ":" + victim.getUUID();
		Long prev = killPairs.get(key);
		long repeat = SmpConfig.get().killRepeatCooldownMinutes * 60_000L;
		if (prev != null && now - prev < repeat) return;
		killPairs.put(key, now);

		Manager.addPoints(killer.getUUID(), killer.getName().getString(), style, +1, false);
		Manager.addPoints(victim.getUUID(), victim.getName().getString(), style, -1, false);
	}
}
