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
		long lastLungeTick = -100;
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
				handledJump[0] = trySwapToElytra(p, d, s);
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
			if (s.swapChest != null && (p.onGround() || p.isInWater() || s.noGlideTicks >= 10)) swapBack(p, d, s);
			// Self-heal (logout/restart while gliding with the elytra slot): put the chestplate back.
			else if (s.swapChest == null && d.elytraSwapped && !p.isFallFlying()) swapBackStored(p, d);
		});

		// Elytra users (any level) are limited to 16 / 24 fireworks while combat tagged.
		guard("elytraFireworks", () -> {
			if (cfg.enforceElytraFireworkCap && tickCount % 5 == 0) fireworkCap(p, d, s, now);
		});

		// While combat tagged, players who do not have Elytra selected cannot glide.
		guard("elytraCombatLock", () -> {
			if (cfg.blockElytraForNonUsersInCombat && p.isFallFlying() && !d.isActive(Specialty.ELYTRA) && combatTagged(d, now)) {
				p.stopFallFlying();
				notice(p, "Elytra is disabled in combat unless you have the Elytra specialty selected.");
			}
		});

		// Real enchantments for Sword/Axe L4, Mace L1/L5, Cart L4 (leggings) and Cart L5 (Flame crossbow).
		guard("enchantBoosts", () -> {
			if (tickCount % 2 == 0) enchantBoosts(p, d);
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

	/**
	 * Spear level 2+: jabbing (left-click) with a Lunge spear launches you along your full aim, including straight up or
	 * down (vanilla's lunge is horizontal only). Pushed for a few ticks, starting after vanilla's own lunge has run.
	 */
	public static void onSpearJab(ServerPlayer p) {
		try {
			ItemStack main = p.getMainHandItem();
			if (!main.is(ItemTags.SPEARS)) return;
			PlayerData d = Manager.get(p);
			if (!d.has(Specialty.SPEAR, 2) || !d.isActive(Specialty.SPEAR)) return;
			int lvl = 0;
			for (Holder<Enchantment> h : main.getEnchantments().keySet()) {
				if (h.is(Enchantments.LUNGE)) lvl = Math.max(lvl, main.getEnchantments().getLevel(h));
			}
			if (lvl <= 0 || p.isFallFlying() || p.isShiftKeyDown()) return; // crouch + jab is the ultimate
			St s = st(p);
			if (tickCount - s.lastLungeTick < 10) return;
			Vec3 look = p.getLookAngle();
			if (Math.abs(look.y) < 0.2) return; // flat aim: vanilla's horizontal lunge is enough
			s.lastLungeTick = tickCount;
			SmpConfig cfg = SmpConfig.get();
			final Vec3 v = look.normalize().scale(cfg.spearLungeSpeed * (0.7 + 0.3 * lvl));
			final Vec3 start = v.y > 0 || !p.onGround() ? v : new Vec3(v.x, 0.1, v.z);
			int[] n = {0};
			Scheduler.add(() -> {
				if (p.isRemoved() || !p.isAlive() || p.isFallFlying()) return true;
				Ultimates.push(p, start);
				return ++n[0] >= 3;
			});
		} catch (Throwable t) {
			warnOnce("spearJab", t);
		}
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
	private static void crossbowFlame(ServerPlayer p, PlayerData d, boolean perk) {
		ServerLevel lvl = (ServerLevel) p.level();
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
				unflame(st);
			}
		}
	}

	private static void unflame(ItemStack st) {
		EnchantmentHelper.updateEnchantments(st, m -> m.removeIf(h -> h.is(Enchantments.FLAME)));
		CustomData.update(DataComponents.CUSTOM_DATA, st, tag -> tag.remove(FLAME_MARK));
		tidyCustomData(st);
	}

	/** Removes an empty custom_data component left behind after our marker keys were deleted. */
	private static void tidyCustomData(ItemStack st) {
		CustomData cd = st.get(DataComponents.CUSTOM_DATA);
		if (cd != null && cd.isEmpty()) st.remove(DataComponents.CUSTOM_DATA);
	}

	// =============================================================== Enchantment perks (real enchantments)

	/*
	 * Sword/Axe L4 (+1 Sharpness, max VI), Mace L1 (+1 Density, max VI), Mace L5 (Density AND Breach together)
	 * and Cart L4 (leggings Protection II + Blast Protection IV) work by really adding the enchantment to the item
	 * you hold / wear, so vanilla applies it and you can see it in the tooltip. The level the item had before is
	 * remembered in the item's custom data (keys "sse_<enchant>_<original level>") and put back as soon as the
	 * item is not held/worn any more, a chest/anvil/etc. is open, you log out, die, or drop the item.
	 */
	private static final String BOOST_PREFIX = "sse_";
	private static final String[] BOOST_NAMES = {"sharpness", "density", "breach", "protection", "blast_protection"};

	private static int boostIndex(String n) {
		for (int i = 0; i < BOOST_NAMES.length; i++) {
			if (BOOST_NAMES[i].equals(n)) return i;
		}
		return -1;
	}

	private static ResourceKey<Enchantment> boostKey(String n) {
		return switch (n) {
			case "sharpness" -> Enchantments.SHARPNESS;
			case "density" -> Enchantments.DENSITY;
			case "breach" -> Enchantments.BREACH;
			case "protection" -> Enchantments.PROTECTION;
			default -> Enchantments.BLAST_PROTECTION;
		};
	}

	private static int levelOf(ItemStack st, ResourceKey<Enchantment> key) {
		for (Holder<Enchantment> h : st.getEnchantments().keySet()) {
			if (h.is(key)) return st.getEnchantments().getLevel(h);
		}
		return 0;
	}

	private static void setLevel(ServerLevel lvl, ItemStack st, ResourceKey<Enchantment> key, int level) {
		if (level <= 0) {
			EnchantmentHelper.updateEnchantments(st, m -> m.removeIf(x -> x.is(key)));
		} else {
			Holder<Enchantment> h = lvl.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key);
			EnchantmentHelper.updateEnchantments(st, m -> m.set(h, level));
		}
	}

	/** Original level recorded in the marker, or -1 if this enchantment is not currently boosted. */
	private static int origOf(net.minecraft.nbt.CompoundTag tag, String name) {
		for (int o = 0; o <= 10; o++) {
			if (tag.contains(BOOST_PREFIX + name + "_" + o)) return o;
		}
		return -1;
	}

	/** Which enchantment levels this stack should carry right now (only the boosted ones). */
	private static Map<String, Integer> wantedBoosts(PlayerData d, ItemStack st, boolean isMain, boolean isLegs,
		java.util.function.ToIntFunction<String> base) {
		Map<String, Integer> w = new HashMap<>();
		if (isMain) {
			if (st.is(ItemTags.SWORDS) && d.has(Specialty.SWORD, 4) || st.is(ItemTags.AXES) && d.has(Specialty.AXE, 4)) {
				int b = base.applyAsInt("sharpness");
				if (b < 6) w.put("sharpness", b + 1);
			} else if (st.is(Items.MACE) && (d.has(Specialty.MACE, 1) || d.has(Specialty.MACE, 5))) {
				int baseDens = base.applyAsInt("density");
				int baseBreach = base.applyAsInt("breach");
				int dens = baseDens;
				int breach = baseBreach;
				if (d.has(Specialty.MACE, 5)) {
					// Mastered: the mace can carry both. Whichever one it lacks is added at a matching level.
					if (dens > 0 && breach == 0) breach = Math.min(4, dens);
					else if (breach > 0 && dens == 0) dens = Math.min(5, breach);
				}
				if (d.has(Specialty.MACE, 1)) dens = Math.min(6, dens + 1);
				if (dens != baseDens) w.put("density", dens);
				if (breach != baseBreach) w.put("breach", breach);
			}
		}
		if (isLegs && d.has(Specialty.CART, 4)) {
			if (base.applyAsInt("protection") < 2) w.put("protection", 2);
			if (base.applyAsInt("blast_protection") < 4) w.put("blast_protection", 4);
		}
		return w;
	}

	private static void updateBoosts(ServerLevel lvl, ItemStack st, PlayerData d, boolean isMain, boolean isLegs, boolean enabled) {
		CustomData cd = st.get(DataComponents.CUSTOM_DATA);
		net.minecraft.nbt.CompoundTag tag = cd == null ? new net.minecraft.nbt.CompoundTag() : cd.copyTag();
		int[] orig = new int[BOOST_NAMES.length];
		boolean any = false;
		for (int i = 0; i < orig.length; i++) {
			orig[i] = origOf(tag, BOOST_NAMES[i]);
			if (orig[i] >= 0) any = true;
		}
		boolean candidate = enabled && d != null && (isLegs || (isMain
			&& (st.is(ItemTags.SWORDS) || st.is(ItemTags.AXES) || st.is(Items.MACE))));
		if (!any && !candidate) return;

		java.util.function.ToIntFunction<String> base = n -> {
			int i = boostIndex(n);
			return orig[i] >= 0 ? orig[i] : levelOf(st, boostKey(n));
		};
		Map<String, Integer> want = enabled && d != null ? wantedBoosts(d, st, isMain, isLegs, base) : Map.of();

		for (int i = 0; i < BOOST_NAMES.length; i++) {
			final String n = BOOST_NAMES[i];
			final ResourceKey<Enchantment> key = boostKey(n);
			Integer w = want.get(n);
			if (w == null) {
				if (orig[i] >= 0) { // no longer boosted: put the original level back
					final int o = orig[i];
					setLevel(lvl, st, key, o);
					CustomData.update(DataComponents.CUSTOM_DATA, st, t -> t.remove(BOOST_PREFIX + n + "_" + o));
				}
			} else {
				if (orig[i] < 0) { // first time: remember what the item had
					final int o = levelOf(st, key);
					CustomData.update(DataComponents.CUSTOM_DATA, st, t -> t.putBoolean(BOOST_PREFIX + n + "_" + o, true));
				}
				if (levelOf(st, key) != w) setLevel(lvl, st, key, w);
			}
		}
		tidyCustomData(st);
	}

	private static void forEachStack(ServerPlayer p, java.util.function.Consumer<ItemStack> f) {
		Set<ItemStack> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
		Inventory inv = p.getInventory();
		for (int i = 0; i < inv.getContainerSize(); i++) {
			ItemStack st = inv.getItem(i);
			if (!st.isEmpty() && seen.add(st)) f.accept(st);
		}
		for (EquipmentSlot es : new EquipmentSlot[] {EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND, EquipmentSlot.HEAD,
			EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
			ItemStack st = p.getItemBySlot(es);
			if (!st.isEmpty() && seen.add(st)) f.accept(st);
		}
	}

	private static void enchantBoosts(ServerPlayer p, PlayerData d) {
		ServerLevel lvl = (ServerLevel) p.level();
		// With a chest / anvil / enchanting table open everything is shown (and can be used) un-boosted.
		boolean enabled = p.containerMenu == p.inventoryMenu;
		ItemStack main = p.getMainHandItem();
		ItemStack legs = p.getItemBySlot(EquipmentSlot.LEGS);
		forEachStack(p, st -> updateBoosts(lvl, st, d, st == main, st == legs, enabled));
		crossbowFlame(p, d, enabled && d.has(Specialty.CART, 5));
	}

	/** Puts every temporary enchantment back to normal (logout, death, shutdown, kit saving). */
	public static void restoreAll(ServerPlayer p) {
		try {
			ServerLevel lvl = (ServerLevel) p.level();
			forEachStack(p, st -> {
				updateBoosts(lvl, st, null, false, false, false);
				if (st.is(Items.CROSSBOW) && st.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().contains(FLAME_MARK)) unflame(st);
			});
		} catch (Throwable t) {
			warnOnce("restoreAll", t);
		}
	}

	/** For a loose item (dropped, or loaded from a chunk): removes any leftover temporary enchantment. */
	public static void stripBoosts(ServerLevel lvl, ItemStack st) {
		try {
			updateBoosts(lvl, st, null, false, false, false);
			if (st.is(Items.CROSSBOW) && st.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().contains(FLAME_MARK)) unflame(st);
		} catch (Throwable t) {
			warnOnce("stripBoosts", t);
		}
	}

	// =============================================================== Elytra helpers

	private static boolean trySwapToElytra(ServerPlayer p, PlayerData d, St s) {
		ItemStack chest = p.getItemBySlot(EquipmentSlot.CHEST);
		if (chest.isEmpty() || chest.is(Items.ELYTRA) || s.swapChest != null || d.elytraSwapped) return false;
		// 1) The Elytra Level 5 slot (/specialty elytra). The chestplate is parked in that slot while gliding.
		if (d.elytraSlot != null && !(p.containerMenu instanceof net.minecraft.world.inventory.ChestMenu)) {
			var server = p.level().getServer();
			ItemStack e = ElytraSlot.decode(server, d.elytraSlot);
			String parked = ElytraSlot.encode(server, chest);
			if (e.is(Items.ELYTRA) && parked != null) {
				d.elytraSlot = parked;
				d.elytraSwapped = true;
				DataStore.save();
				s.swapSlot = -2;
				s.swapChest = chest;
				p.setItemSlot(EquipmentSlot.CHEST, e);
				p.startFallFlying();
				return true;
			}
		}
		// 2) Fallback: an elytra lying loose in the inventory.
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

	/** Armored takeoff via the elytra slot: the slot currently holds the chestplate, the chest slot the elytra. */
	private static void swapBackStored(ServerPlayer p, PlayerData d) {
		var server = p.level().getServer();
		d.elytraSwapped = false;
		ItemStack plate = ElytraSlot.decode(server, d.elytraSlot);
		ItemStack cur = p.getItemBySlot(EquipmentSlot.CHEST);
		if (plate.isEmpty()) {
			d.elytraSlot = null;
		} else if (cur.is(Items.ELYTRA)) {
			d.elytraSlot = ElytraSlot.encode(server, cur);
			p.setItemSlot(EquipmentSlot.CHEST, plate);
		} else {
			// The elytra broke or the player took it off: just hand the chestplate back.
			d.elytraSlot = null;
			if (cur.isEmpty()) p.setItemSlot(EquipmentSlot.CHEST, plate);
			else if (!p.getInventory().add(plate)) p.drop(plate, false);
		}
		DataStore.save();
	}

	private static void swapBack(ServerPlayer p, PlayerData d, St s) {
		ItemStack stored = s.swapChest;
		boolean viaSlot = s.swapSlot == -2;
		s.swapChest = null;
		s.swapSlot = -1;
		if (viaSlot) {
			if (d.elytraSwapped) swapBackStored(p, d);
			return;
		}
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

	/** Every player: after a firework is actually used, it goes on a cooldown (default 5 s, shown on the item). */
	public static void onFireworkUse(ServerPlayer p, ItemStack st) {
		try {
			int secs = SmpConfig.get().fireworkCooldownSeconds;
			if (secs <= 0 || !st.is(Items.FIREWORK_ROCKET) || p.getCooldowns().isOnCooldown(st)) return;
			final int before = countFireworks(p);
			int[] n = {0};
			Scheduler.add(() -> {
				if (p.isRemoved()) return true;
				if (countFireworks(p) < before) {
					p.getCooldowns().addCooldown(new ItemStack(Items.FIREWORK_ROCKET), secs * 20);
					return true;
				}
				return ++n[0] >= 3; // nothing was used (e.g. not gliding): no cooldown
			});
		} catch (Throwable t) {
			warnOnce("fireworkCooldown", t);
		}
	}

	private static void fireworkCap(ServerPlayer p, PlayerData d, St s, long now) {
		SmpConfig cfg = SmpConfig.get();
		boolean tagged = combatTagged(d, now);
		if (!tagged) {
			s.fwAllowed = -1;
			return;
		}
		// Everyone 8; Elytra users 16 (L3+: 24, L5: 32). All numbers are in the config.
		int cap;
		if (!d.isActive(Specialty.ELYTRA)) cap = cfg.fireworkCapEveryone;
		else if (d.level(Specialty.ELYTRA) >= 5) cap = cfg.elytraFireworkCapL5;
		else if (d.level(Specialty.ELYTRA) >= 3) cap = cfg.elytraFireworkCapL3;
		else cap = cfg.elytraFireworkCapL1;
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
			// Level 4 (+1 Sharpness) is a real enchantment on the held sword - see enchantBoosts().
		}

		if (w.is(ItemTags.AXES) && d.isActive(Specialty.AXE)) {
			double disableSec = 0;
			if (d.has(Specialty.AXE, 5)) disableSec = cfg.axeShieldDisableSecondsL5;
			else if (d.has(Specialty.AXE, 2)) disableSec = cfg.axeShieldDisableSecondsL2;
			if (d.has(Specialty.AXE, 3)) a += cfg.axeExtraHearts * 2.0;
			// Level 4 (+1 Sharpness) is a real enchantment on the held axe - see enchantBoosts().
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
			// Density (+1 at level 1) and Breach (together with Density at level 5) are real enchantments on the
			// held mace - see enchantBoosts(). Only the smash bonus is handled here.
			boolean smash = atk.fallDistance > 1.5 && !atk.isFallFlying();
			if (smash && d.has(Specialty.MACE, 2)) a *= 1.0 + cfg.maceSmashBonus;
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
		// Cart level 4 (leggings Protection II + Blast Protection IV) is a real enchantment - see enchantBoosts().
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
