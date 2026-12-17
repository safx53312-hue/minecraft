package net.specialtysmp;

import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.level.Level;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.specialtysmp.mixin.LivingEntityAccessor;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Level perks, input handling (double-jump, mid-air jump, crouch+click) and the cooldown action bar. */
public final class Perks {
	private static final class St {
		boolean prevJump, prevSneak;
		long lastJumpPressTick = -100;
		int airTicks;
		int noGlideTicks;
		int swapSlot = -1;
		ItemStack swapChest = null;
		int fwAllowed = -1;
		long lastMsgMs;
		long lastNoticeMs;
		/** Last place this player stood in the Overworld (used to send them back out of the Nether). */
		Vec3 lastOverworld;
	}

	private static final Map<UUID, St> state = new HashMap<>();
	private static final Set<String> warned = new HashSet<>();
	private static long tickCount = 0;

	private static St st(ServerPlayer p) {
		return state.computeIfAbsent(p.getUUID(), k -> new St());
	}

	private static void warnOnce(String key, Throwable t) {
		if (warned.add(key)) SpecialtySMP.LOGGER.error("Specialty perk '{}' failed (further errors suppressed)", key, t);
	}

	// =============================================================== per-tick

	public static void tick(MinecraftServer server) {
		tickCount++;
		long now = Manager.now();
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			try {
				tickPlayer(p, now);
			} catch (Throwable t) {
				warnOnce("tickPlayer", t);
			}
		}
	}

	private static void guard(String name, Runnable r) {
		try {
			r.run();
		} catch (Throwable t) {
			warnOnce(name, t);
		}
	}

	private static boolean combatTagged(PlayerData d, long now) {
		return Manager.combatTagged(d, now);
	}

	/** Action-bar message to a player, at most once per 1.5 seconds. */
	public static void notice(ServerPlayer p, String text) {
		St s = st(p);
		long now = Manager.now();
		if (now - s.lastNoticeMs < 1500) return;
		s.lastNoticeMs = now;
		p.sendSystemMessage(Component.literal(text).withStyle(ChatFormatting.RED), true);
	}

	// =============================================================== Nether lock (grace period)

	/** Sends a player standing in the Nether back to the Overworld. */
	private static void sendToOverworld(MinecraftServer server, ServerPlayer p) {
		ServerLevel ow = server.overworld();
		St s = st(p);
		Vec3 to = s.lastOverworld;
		if (to == null) {
			int y = ow.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, 0, 0);
			to = new Vec3(0.5, y, 0.5);
		}
		p.teleportTo(ow, to.x, to.y, to.z, Set.of(), p.getYRot(), p.getXRot(), true);
		p.sendSystemMessage(Component.literal("The Nether is closed during the PvP grace period - you were sent back to the Overworld.")
			.withStyle(ChatFormatting.YELLOW));
	}

	/** Called when grace starts: moves everyone who is currently in the Nether out of it. */
	public static void evictFromNether(MinecraftServer server) {
		if (!SmpConfig.get().lockNetherDuringGrace) return;
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			if (p.level().dimension() == Level.NETHER) guard("netherEvict", () -> sendToOverworld(server, p));
		}
	}

	private static void tickPlayer(ServerPlayer p, long now) {
		final PlayerData d = Manager.get(p);
		final SmpConfig cfg = SmpConfig.get();
		final St s = st(p);
		guard("attribution", () -> Combat.tickPlayer(p));

		boolean jump = false;
		try {
			jump = p.getLastClientInput().jump();
		} catch (Throwable t) {
			warnOnce("input", t);
		}
		final boolean jumpEdge = jump && !s.prevJump;
		s.prevJump = jump;
		final boolean sneak = p.isShiftKeyDown();
		final boolean sneakEdge = sneak && !s.prevSneak;
		s.prevSneak = sneak;
		if (p.onGround() || p.isInWater()) s.airTicks = 0;
		else s.airTicks++;

		final ItemStack main = p.getMainHandItem();
		final boolean slow = tickCount % 10 == 0;
		final boolean[] handledJump = {false};

		// Each section is isolated: if one breaks, the others keep working (and the error is logged once).
		guard("weaponSpeed", () -> {
			if (!slow) return;
			if (d.has(Specialty.SWORD, 2) && main.is(ItemTags.SWORDS)) speed(p);
			if (d.has(Specialty.SPEAR, 5) && main.is(ItemTags.SPEARS)) speed(p);
		});

		guard("axeRecharge", () -> {
			if (slow && d.has(Specialty.AXE, 1) && main.is(ItemTags.AXES)) {
				LivingEntityAccessor acc = (LivingEntityAccessor) (Object) p;
				acc.specialtysmp$setAttackStrengthTicker(acc.specialtysmp$getAttackStrengthTicker() + (int) Math.round(cfg.axeRechargeBonus * 10));
			}
		});

		guard("cartStacks", () -> {
			if (slow) cartStacks(p, d.has(Specialty.CART, 2));
		});

		guard("maceDive", () -> {
			if (d.has(Specialty.MACE, 3) && main.is(Items.MACE) && sneak && !p.onGround() && !p.isFallFlying() && !p.isInWater()) {
				Vec3 v = Ultimates.vel(p);
				if (v.y < -0.1 && v.y > -cfg.maceDiveSpeed + 0.1) {
					Ultimates.push(p, new Vec3(v.x * 0.5, -cfg.maceDiveSpeed, v.z * 0.5));
				}
			}
		});

		guard("elytraSwap", () -> {
			if (d.has(Specialty.ELYTRA, 5) && jumpEdge && s.airTicks >= 3 && !p.isFallFlying()) {
				handledJump[0] = trySwapToElytra(p, s);
			}
		});

		guard("spearDash", () -> {
			if (d.has(Specialty.SPEAR, 1) && main.is(ItemTags.SPEARS) && jumpEdge && !handledJump[0]) {
				if (tickCount - s.lastJumpPressTick <= 8 && now >= d.spearDashReadyAt && !p.isFallFlying()) {
					spearDash(p, d, main);
					d.spearDashReadyAt = now + cfg.spearDashCooldownSeconds * 1000L;
					s.lastJumpPressTick = -100;
					handledJump[0] = true;
				} else {
					s.lastJumpPressTick = tickCount;
				}
			}
		});

		guard("maceLaunch", () -> {
			if (d.has(Specialty.MACE, 4) && jumpEdge && !handledJump[0] && s.airTicks >= 4 && !p.isFallFlying()
				&& !p.getAbilities().flying && now >= d.maceAirLaunchReadyAt && !(d.has(Specialty.SPEAR, 1) && main.is(ItemTags.SPEARS))) {
				Vec3 v = Ultimates.vel(p);
				Ultimates.push(p, new Vec3(v.x, cfg.maceAirLaunchSpeed, v.z));
				p.resetFallDistance();
				d.maceAirLaunchReadyAt = now + cfg.maceAirLaunchCooldownSeconds * 1000L;
			}
		});

		guard("elytraSpeed", () -> {
			if (p.isFallFlying()) {
				s.noGlideTicks = 0;
				double m = d.has(Specialty.ELYTRA, 4) ? cfg.elytraSpeedL4 : d.has(Specialty.ELYTRA, 3) ? cfg.elytraSpeedL3
					: d.has(Specialty.ELYTRA, 2) ? cfg.elytraSpeedL2 : 1.0;
				if (m > 1.0) {
					// Vanilla glide speed settles where drag (0.99/tick) balances gravity. Lowering the drag slightly
					// raises that settled speed by about m, so the multiplier is relative to the player's normal speed.
					// NOTE: a player's real velocity comes from the client (getKnownMovement), not getDeltaMovement.
					double eps = (1.0 - 0.01 / m) / 0.99 - 1.0;
					Vec3 v = Ultimates.vel(p);
					if (v.lengthSqr() > 0.04) Ultimates.push(p, v.scale(1.0 + eps * cfg.elytraBoostStrength));
				}
			} else {
				s.noGlideTicks++;
			}
		});

		guard("elytraSwapBack", () -> {
			if (s.swapChest != null && (p.onGround() || p.isInWater() || s.noGlideTicks >= 10)) swapBack(p, s);
		});

		// Elytra users (any level) are limited to 16 / 24 fireworks while combat tagged.
		guard("elytraFireworks", () -> {
			if (cfg.enforceElytraFireworkCap && d.isActive(Specialty.ELYTRA) && tickCount % 5 == 0) fireworkCap(p, d, s, now);
			else if (!d.isActive(Specialty.ELYTRA)) s.fwAllowed = -1;
		});

		// While combat tagged, players who do not have Elytra selected cannot glide.
		guard("elytraCombatLock", () -> {
			if (cfg.blockElytraForNonUsersInCombat && p.isFallFlying() && !d.isActive(Specialty.ELYTRA) && combatTagged(d, now)) {
				p.stopFallFlying();
				notice(p, "Elytra is disabled in combat unless you have the Elytra specialty selected.");
			}
		});

		guard("crossbowFlame", () -> {
			if (tickCount % 4 == 0) crossbowFlame(p, d);
		});

		guard("netherLock", () -> {
			if (p.level().dimension() == Level.NETHER) {
				if (cfg.lockNetherDuringGrace && Manager.inGrace() && tickCount % 10 == 0 && SpecialtySMP.server != null) {
					sendToOverworld(SpecialtySMP.server, p);
				}
			} else if (p.level().dimension() == Level.OVERWORLD) {
				s.lastOverworld = p.position();
			}
		});

		guard("diveBomb", () -> {
			if (sneakEdge && d.isActive(Specialty.ELYTRA) && !p.onGround() && !p.isInWater() && s.airTicks >= 3) {
				String err = Manager.activateUltimate(p, Specialty.ELYTRA);
				if (err != null) throttledMsg(p, s, err);
			}
		});

		guard("hud", () -> {
			if (tickCount % 10 == 0) hud(p, d, now);
		});
	}

	private static void speed(ServerPlayer p) {
		p.addEffect(new MobEffectInstance(MobEffects.SPEED, 30, 0, true, false));
	}

	private static void throttledMsg(ServerPlayer p, St s, String text) {
		long now = Manager.now();
		if (now - s.lastMsgMs < 1500) return;
		s.lastMsgMs = now;
		p.sendSystemMessage(Component.literal(text).withStyle(ChatFormatting.RED), true);
	}

	// =============================================================== Cart stacks

	private static void cartStacks(ServerPlayer p, boolean enable) {
		Inventory inv = p.getInventory();
		int cap = Math.max(1, SmpConfig.get().cartStackSize);
		if (enable) {
			for (int i = 0; i < 36; i++) {
				ItemStack a = inv.getItem(i);
				if (a.is(Items.TNT_MINECART) && a.getMaxStackSize() != cap) a.set(DataComponents.MAX_STACK_SIZE, cap);
			}
			for (int i = 0; i < 36; i++) {
				ItemStack a = inv.getItem(i);
				if (!a.is(Items.TNT_MINECART) || a.getCount() >= cap) continue;
				for (int j = i + 1; j < 36 && a.getCount() < cap; j++) {
					ItemStack b = inv.getItem(j);
					if (!b.is(Items.TNT_MINECART)) continue;
					int mv = Math.min(cap - a.getCount(), b.getCount());
					a.grow(mv);
					b.shrink(mv);
					if (b.isEmpty()) inv.setItem(j, ItemStack.EMPTY);
				}
			}
		} else {
			for (int i = 0; i < 36; i++) {
				ItemStack a = inv.getItem(i);
				if (a.is(Items.TNT_MINECART) && a.getCount() <= 1 && a.getMaxStackSize() == cap && cap != 1) {
					a.remove(DataComponents.MAX_STACK_SIZE);
				}
			}
		}
	}

	// =============================================================== Spear dash

	private static void spearDash(ServerPlayer p, PlayerData d, ItemStack spear) {
		SmpConfig cfg = SmpConfig.get();
		ServerLevel lvl = (ServerLevel) p.level();
		Vec3 look = p.getLookAngle();
		// Level 2: with a Lunge spear the dash follows where you look, including straight up or down.
		boolean aimed = d.has(Specialty.SPEAR, 2) && hasEnchant(spear, Enchantments.LUNGE);
		Vec3 dir;
		if (aimed) {
			dir = look.normalize();
		} else {
			Vec3 flat = new Vec3(look.x, 0, look.z);
			dir = flat.lengthSqr() < 1.0E-4 ? new Vec3(0, 0, 1) : flat.normalize();
		}
		double speed = cfg.spearDashSpeed * (d.has(Specialty.SPEAR, 4) ? 1.0 + cfg.spearDashDistanceBonusL4 : 1.0);
		Vec3 v = dir.scale(speed);
		if (!aimed && p.onGround()) v = v.add(0, 0.1, 0);
		else if (aimed && p.onGround() && v.y > -0.1) v = v.add(0, 0.15, 0); // lift off the ground so friction doesn't eat the dash
		// Push for a few ticks in a row: a single push is easily cancelled by the client, especially vertically.
		final Vec3 fv = v;
		final int ticks = Math.max(1, cfg.spearDashTicks);
		int[] n = {0};
		Ultimates.push(p, fv);
		Scheduler.add(() -> {
			if (p.isRemoved() || !p.isAlive() || p.isFallFlying()) return true;
			if (++n[0] >= ticks) return true;
			Ultimates.push(p, fv);
			return false;
		});
		lvl.playSound(null, p.getX(), p.getY(), p.getZ(), net.minecraft.sounds.SoundEvents.PLAYER_ATTACK_KNOCKBACK,
			net.minecraft.sounds.SoundSource.PLAYERS, 1.0f, 1.2f);
	}

	/** True if the stack carries this enchantment (read straight from the item, no registry lookups). */
	private static boolean hasEnchant(ItemStack st, ResourceKey<Enchantment> key) {
		for (Holder<Enchantment> h : st.getEnchantments().keySet()) {
			if (h.is(key)) return true;
		}
		return false;
	}

	// =============================================================== Cart L5: Flame crossbow

	private static final String FLAME_MARK = "specialtysmp_flame";

	/**
	 * Cart level 5: the crossbow you are holding really carries the Flame enchantment (so every arrow it fires is
	 * lit, exactly like a Flame bow). It is removed again when you put the crossbow away or lose the perk, and
	 * only ever removed from crossbows this mod enchanted (marked in the item data).
	 */
	private static void crossbowFlame(ServerPlayer p, PlayerData d) {
		ServerLevel lvl = (ServerLevel) p.level();
		boolean perk = d.has(Specialty.CART, 5);
		Holder<Enchantment> flame = lvl.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.FLAME);
		Inventory inv = p.getInventory();
		ItemStack main = p.getMainHandItem();
		ItemStack off = p.getOffhandItem();
		for (int i = 0; i < inv.getContainerSize(); i++) {
			ItemStack st = inv.getItem(i);
			if (!st.is(Items.CROSSBOW)) continue;
			boolean held = st == main || st == off;
			boolean marked = st.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().contains(FLAME_MARK);
			if (perk && held) {
				if (!marked && !hasEnchant(st, Enchantments.FLAME)) {
					EnchantmentHelper.updateEnchantments(st, m -> m.set(flame, 1));
					CustomData.update(DataComponents.CUSTOM_DATA, st, tag -> tag.putBoolean(FLAME_MARK, true));
				}
			} else if (marked) {
				EnchantmentHelper.updateEnchantments(st, m -> m.removeIf(h -> h.is(Enchantments.FLAME)));
				CustomData.update(DataComponents.CUSTOM_DATA, st, tag -> tag.remove(FLAME_MARK));
			}
		}
	}

	// =============================================================== Elytra helpers

	private static boolean trySwapToElytra(ServerPlayer p, St s) {
		ItemStack chest = p.getItemBySlot(EquipmentSlot.CHEST);
		if (chest.isEmpty() || chest.is(Items.ELYTRA) || s.swapChest != null) return false;
		Inventory inv = p.getInventory();
		for (int i = 0; i < 36; i++) {
			ItemStack e = inv.getItem(i);
			if (e.is(Items.ELYTRA)) {
				p.setItemSlot(EquipmentSlot.CHEST, e);
				inv.setItem(i, chest);
				s.swapSlot = i;
				s.swapChest = chest;
				p.startFallFlying();
				return true;
			}
		}
		return false;
	}

	private static void swapBack(ServerPlayer p, St s) {
		ItemStack stored = s.swapChest;
		s.swapChest = null;
		if (stored == null) return;
		ItemStack cur = p.getItemBySlot(EquipmentSlot.CHEST);
		if (!cur.is(Items.ELYTRA)) return;
		Inventory inv = p.getInventory();
		int slot = -1;
		if (s.swapSlot >= 0 && s.swapSlot < 36 && inv.getItem(s.swapSlot) == stored) {
			slot = s.swapSlot;
		} else {
			for (int i = 0; i < 36; i++) {
				if (inv.getItem(i) == stored) {
					slot = i;
					break;
				}
			}
		}
		if (slot < 0) return; // chestplate was moved by the player - leave everything as it is
		p.setItemSlot(EquipmentSlot.CHEST, stored);
		inv.setItem(slot, cur);
	}

	private static int countFireworks(ServerPlayer p) {
		Inventory inv = p.getInventory();
		int n = 0;
		for (int i = 0; i < inv.getContainerSize(); i++) {
			ItemStack st = inv.getItem(i);
			if (st.is(Items.FIREWORK_ROCKET)) n += st.getCount();
		}
		return n;
	}

	private static void fireworkCap(ServerPlayer p, PlayerData d, St s, long now) {
		SmpConfig cfg = SmpConfig.get();
		boolean tagged = combatTagged(d, now);
		if (!tagged) {
			s.fwAllowed = -1;
			return;
		}
		// Level 3+ may hold 24, everyone else who uses Elytra 16 (the numbers are in the config).
		int cap = d.level(Specialty.ELYTRA) >= 3 ? cfg.elytraFireworkCapL3 : cfg.elytraFireworkCapL1;
		int count = countFireworks(p);
		if (s.fwAllowed < 0) s.fwAllowed = Math.min(count, cap);
		if (count > s.fwAllowed) {
			int excess = count - s.fwAllowed;
			Inventory inv = p.getInventory();
			for (int i = 0; i < inv.getContainerSize() && excess > 0; i++) {
				ItemStack st = inv.getItem(i);
				if (!st.is(Items.FIREWORK_ROCKET)) continue;
				int take = Math.min(excess, st.getCount());
				ItemStack dropped = st.split(take);
				ItemEntity ie = p.drop(dropped, false);
				if (ie != null) ie.setPickUpDelay(SmpConfig.get().combatTagSeconds * 20);
				excess -= take;
			}
			p.sendSystemMessage(Component.literal("Combat tag: you can only carry " + s.fwAllowed + " fireworks in combat.")
				.withStyle(ChatFormatting.RED), true);
		} else {
			s.fwAllowed = Math.min(s.fwAllowed, count); // using fireworks lowers the allowance - no restocking
		}
	}

	// =============================================================== projectiles

	/** Cart L5: arrows fired from a held crossbow are set on fire (crossbow "Flame"). */
	public static void onProjectileLoad(Projectile proj, ServerPlayer owner) {
		try {
			if (proj.getType() != EntityType.ARROW && proj.getType() != EntityType.SPECTRAL_ARROW) return;
			PlayerData d = Manager.get(owner);
			if (!d.has(Specialty.CART, 5)) return;
			if (owner.getMainHandItem().is(Items.CROSSBOW) || owner.getOffhandItem().is(Items.CROSSBOW)) {
				proj.igniteForSeconds(100.0f);
			}
		} catch (Throwable t) {
			warnOnce("flameCrossbow", t);
		}
	}

	// =============================================================== crouch + left click

	private static final Map<UUID, Long> lastFireTick = new HashMap<>();

	private static boolean recentlyFired(ServerPlayer p) {
		Long t = lastFireTick.get(p.getUUID());
		return t != null && tickCount - t <= 4;
	}

	/** Called from the swing-packet mixin (any left-click). */
	public static void onSwing(ServerPlayer p, InteractionHand hand) {
		if (hand != InteractionHand.MAIN_HAND || !p.isShiftKeyDown() || recentlyFired(p)) return;
		try {
			ItemStack main = p.getMainHandItem();
			Specialty s = Combat.weaponStyle(main);
			if (s == null && main.is(Items.TNT_MINECART)) s = Specialty.CART;
			if (s == null) return;
			PlayerData d = Manager.get(p);
			if (!d.isActive(s)) return;
			// Only axes need a guard: chopping wood while crouched should not burn the ultimate.
			if (s == Specialty.AXE) {
				HitResult hr = p.pick(4.5, 0.0f, false);
				if (hr.getType() == HitResult.Type.BLOCK && !entityInFront(p)) return;
			}
			String err = Manager.activateUltimate(p, s);
			if (err != null) throttledMsg(p, st(p), err);
			else lastFireTick.put(p.getUUID(), tickCount);
		} catch (Throwable t) {
			warnOnce("onSwing", t);
		}
	}

	/** Crouch + right-click with a spear also triggers the Spear ultimate. Returns true if it fired. */
	public static boolean onUse(ServerPlayer p, InteractionHand hand) {
		if (hand != InteractionHand.MAIN_HAND || !p.isShiftKeyDown() || recentlyFired(p)) return false;
		try {
			if (!p.getMainHandItem().is(ItemTags.SPEARS)) return false;
			PlayerData d = Manager.get(p);
			if (!d.isActive(Specialty.SPEAR)) return false;
			String err = Manager.activateUltimate(p, Specialty.SPEAR);
			if (err != null) {
				throttledMsg(p, st(p), err);
				return false;
			}
			lastFireTick.put(p.getUUID(), tickCount);
			return true;
		} catch (Throwable t) {
			warnOnce("onUse", t);
			return false;
		}
	}

	private static boolean entityInFront(ServerPlayer p) {
		Vec3 eye = p.getEyePosition();
		Vec3 look = p.getLookAngle();
		for (LivingEntity e : ((ServerLevel) p.level()).getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(4.5), x -> x != p)) {
			Vec3 to = e.position().add(0, e.getBbHeight() / 2.0, 0).subtract(eye);
			if (to.length() <= 4.5 && to.normalize().dot(look) > 0.85) return true;
		}
		return false;
	}

	// =============================================================== damage modifiers

	/** Called from the LivingEntity.hurtServer mixin before damage is applied. */
	public static float modifyDamage(LivingEntity victim, ServerLevel level, DamageSource src, float amount) {
		if (Ultimates.internal || amount <= 0) return amount;
		try {
			float a = amount;
			Entity direct = src.getDirectEntity();
			if (src.is(DamageTypes.PLAYER_ATTACK) && src.getEntity() instanceof ServerPlayer atk && atk != victim) {
				a = attackerPerks(atk, victim, level, a);
			}
			if (direct != null && direct.getType() == EntityType.TNT_MINECART) {
				a = cartExplosion(direct, victim, a);
			}
			if (victim instanceof ServerPlayer v) a = victimPerks(v, level, src, a);
			return a;
		} catch (Throwable t) {
			warnOnce("modifyDamage", t);
			return amount;
		}
	}

	private static boolean isCrit(ServerPlayer p) {
		return p.fallDistance > 0 && !p.onGround() && !p.onClimbable() && !p.isInWater() && !p.hasEffect(MobEffects.BLINDNESS)
			&& !p.isPassenger() && !p.isSprinting() && p.getAttackStrengthScale(0.5f) > 0.9f;
	}

	private static int enchLevel(ServerLevel lvl, ItemStack st, ResourceKey<Enchantment> key) {
		return lvl.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(key)
			.map(h -> EnchantmentHelper.getItemEnchantmentLevel(h, st)).orElse(0);
	}

	private static double sharpDamage(int l) {
		return l <= 0 ? 0 : 0.5 * l + 0.5;
	}

	/** Extra damage from one additional effective Sharpness level (capped). */
	private static double sharpnessBonus(ServerLevel lvl, ItemStack st, int cap) {
		int cur = enchLevel(lvl, st, Enchantments.SHARPNESS);
		if (cur >= cap) return 0;
		return sharpDamage(cur + 1) - sharpDamage(cur);
	}

	private static float attackerPerks(ServerPlayer atk, LivingEntity victim, ServerLevel level, float amount) {
		SmpConfig cfg = SmpConfig.get();
		PlayerData d = Manager.get(atk);
		ItemStack w = atk.getMainHandItem();
		long now = Manager.now();
		double a = amount;

		if (w.is(ItemTags.SWORDS) && d.isActive(Specialty.SWORD)) {
			if (d.has(Specialty.SWORD, 3) && isCrit(atk)) {
				double mult = d.has(Specialty.SWORD, 5) ? cfg.swordCritMultiplierL5 : cfg.swordCritMultiplierL3;
				a *= mult / 1.5; // vanilla crits are x1.5
			}
			if (d.has(Specialty.SWORD, 1)) a += cfg.swordExtraHearts * 2.0;
			if (d.has(Specialty.SWORD, 4)) a += sharpnessBonus(level, w, 6);
		}

		if (w.is(ItemTags.AXES) && d.isActive(Specialty.AXE)) {
			double disableSec = 0;
			if (d.has(Specialty.AXE, 5)) disableSec = cfg.axeShieldDisableSecondsL5;
			else if (d.has(Specialty.AXE, 2)) disableSec = cfg.axeShieldDisableSecondsL2;
			if (d.has(Specialty.AXE, 3)) a += cfg.axeExtraHearts * 2.0;
			if (d.has(Specialty.AXE, 4)) a += sharpnessBonus(level, w, 6);
			if (disableSec > 0) disableShield(level, victim, (int) (disableSec * 20), true);
		}
		// Shieldbreaker ultimate (works for any axe hit while armed, regardless of specialty level)
		if (w.is(ItemTags.AXES)) {
			Long until = Ultimates.shieldbreakerUntil.get(atk.getUUID());
			if (until != null) {
				Ultimates.shieldbreakerUntil.remove(atk.getUUID());
				if (now <= until) {
					a += cfg.shieldbreakerExtraHearts * 2.0;
					disableShield(level, victim, (int) (cfg.shieldbreakerDisableSeconds * 20), false);
				}
			}
		}

		if (w.is(Items.MACE) && d.isActive(Specialty.MACE)) {
			double fd = atk.fallDistance;
			boolean smash = fd > 1.5 && !atk.isFallFlying();
			if (smash) {
				if (d.has(Specialty.MACE, 1)) {
					int cur = enchLevel(level, w, Enchantments.DENSITY);
					int add = Math.min(cur + 1, 6) - cur;
					if (add > 0) a += cfg.densityPerBlockPerLevel * fd * add;
				}
				if (d.has(Specialty.MACE, 2)) a *= 1.0 + cfg.maceSmashBonus;
			} else if (d.has(Specialty.MACE, 5) && enchLevel(level, w, Enchantments.BREACH) == 0) {
				// Emulated Breach on normal hits (see README: vanilla blocks Density + Breach on one item).
				double armor = victim.getArmorValue();
				double tough = victim.getAttributeValue(Attributes.ARMOR_TOUGHNESS);
				double reduced = armor * (1.0 - 0.15 * cfg.maceBreachEmulationLevel);
				a *= armorFactor(reduced, tough, a) / armorFactor(armor, tough, a);
			}
		}

		if (w.is(ItemTags.SPEARS) && d.has(Specialty.SPEAR, 3) && victim.isBlocking() && atk.getAttackStrengthScale(0.5f) >= 0.95f) {
			double extraHearts = a * cfg.spearPierceFractionL3 / 2.0;
			Scheduler.after(1, () -> {
				if (victim.isAlive()) Ultimates.dmg(atk, victim, extraHearts, Specialty.SPEAR);
			});
		}
		return (float) a;
	}

	private static float cartExplosion(Entity cart, LivingEntity victim, float amount) {
		SmpConfig cfg = SmpConfig.get();
		ServerPlayer owner = Combat.cartOwner(cart);
		if (owner == null) return amount;
		PlayerData od = Manager.get(owner);
		float a = amount;
		if (victim == owner && od.has(Specialty.CART, 1)) a *= (float) (1.0 - cfg.cartSelfDamageReduction);
		if (victim != owner && od.has(Specialty.CART, 3)) {
			Scheduler.after(1, () -> {
				if (victim.isAlive()) Ultimates.push(victim, victim.getDeltaMovement().scale(1.0 + cfg.cartKnockbackBonus));
			});
		}
		return a;
	}

	private static float victimPerks(ServerPlayer v, ServerLevel level, DamageSource src, float amount) {
		PlayerData d = Manager.get(v);
		float a = amount;
		if (d.has(Specialty.CART, 4)) {
			ItemStack legs = v.getItemBySlot(EquipmentSlot.LEGS);
			if (!legs.isEmpty()) {
				double epf = Math.max(0, 2 - enchLevel(level, legs, Enchantments.PROTECTION));
				if (src.is(DamageTypeTags.IS_EXPLOSION)) epf += Math.max(0, 4 - enchLevel(level, legs, Enchantments.BLAST_PROTECTION)) * 2.0;
				if (epf > 0) a *= (float) (1.0 - Math.min(20.0, epf) / 25.0);
			}
		}
		St s = state.get(v.getUUID());
		if (s != null && s.swapChest != null && v.isFallFlying() && !src.is(DamageTypeTags.BYPASSES_ARMOR)) {
			double halfArmor = 0.5 * stackAttribute(s.swapChest, true);
			double halfTough = 0.5 * stackAttribute(s.swapChest, false);
			double armor = v.getArmorValue();
			double tough = v.getAttributeValue(Attributes.ARMOR_TOUGHNESS);
			a *= (float) (armorFactor(armor + halfArmor, tough + halfTough, a) / armorFactor(armor, tough, a));
		}
		return a;
	}

	private static double stackAttribute(ItemStack st, boolean armor) {
		double v = 0;
		ItemAttributeModifiers m = st.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
		for (ItemAttributeModifiers.Entry e : m.modifiers()) {
			if (e.attribute().equals(armor ? Attributes.ARMOR : Attributes.ARMOR_TOUGHNESS)) v += e.modifier().amount();
		}
		return v;
	}

	/** Vanilla armor formula: fraction of damage that gets through. */
	private static double armorFactor(double armor, double toughness, double dmg) {
		double f = 2.0 + toughness / 4.0;
		double v = Mth.clamp(armor - dmg / f, armor * 0.2, 20.0);
		return 1.0 - v / 25.0;
	}

	/** Puts the target's shield(s) on cooldown one tick later (after vanilla's own blocking logic ran). */
	private static void disableShield(ServerLevel level, LivingEntity target, int ticks, boolean onlyIfBlocking) {
		if (!(target instanceof Player pl)) return;
		boolean wasBlocking = pl.isBlocking();
		if (onlyIfBlocking && !wasBlocking) return;
		Scheduler.after(1, () -> {
			for (ItemStack st : new ItemStack[] {pl.getMainHandItem(), pl.getOffhandItem()}) {
				if (st.is(Items.SHIELD)) pl.getCooldowns().addCooldown(st, ticks);
			}
			if (pl.isBlocking()) pl.stopUsingItem();
			level.broadcastEntityEvent(pl, (byte) 30);
		});
	}

	// =============================================================== action bar

	private static void hud(ServerPlayer p, PlayerData d, long now) {
		MutableComponent bar = Component.empty();
		boolean first = true;
		for (Specialty s : d.active()) {
			if (!first) bar.append(Component.literal("  |  ").withStyle(ChatFormatting.DARK_GRAY));
			first = false;
			long cd = Manager.ultRemainingMs(d, s);
			bar.append(Component.literal(s.display + " Lv" + d.level(s) + " " + s.ultimate + ": ").withStyle(ChatFormatting.WHITE));
			bar.append(cd > 0 ? Component.literal(Manager.fmt(cd)).withStyle(ChatFormatting.RED)
				: Component.literal("READY").withStyle(ChatFormatting.GREEN));
			if (s == Specialty.MACE && d.has(Specialty.MACE, 4)) bar.append(perkCd(" Jump", d.maceAirLaunchReadyAt - now));
			if (s == Specialty.SPEAR && d.has(Specialty.SPEAR, 1)) bar.append(perkCd(" Dash", d.spearDashReadyAt - now));
		}
		if (d.isCombo()) {
			long lock = Manager.comboLockRemainingMs(d);
			if (lock > 0) {
				bar.append(Component.literal("  |  Combo lock: ").withStyle(ChatFormatting.DARK_GRAY));
				bar.append(Component.literal(Manager.fmt(lock)).withStyle(ChatFormatting.GOLD));
			}
		}
		if (combatTagged(d, now)) {
			long left = d.lastPvpAt + SmpConfig.get().combatTagSeconds * 1000L - now;
			bar.append(Component.literal("  |  COMBAT TAG " + Manager.fmt(left)).withStyle(ChatFormatting.DARK_RED));
		}
		if (Manager.inGrace()) {
			bar.append(Component.literal("  |  Grace: " + Manager.fmt(DataStore.graceRemainingMs)).withStyle(ChatFormatting.YELLOW));
		}
		p.sendSystemMessage(bar, true);
	}

	private static Component perkCd(String label, long remainingMs) {
		if (remainingMs > 0) return Component.literal(label + " " + Manager.fmt(remainingMs)).withStyle(ChatFormatting.RED);
		return Component.literal(label + " ready").withStyle(ChatFormatting.AQUA);
	}
}
