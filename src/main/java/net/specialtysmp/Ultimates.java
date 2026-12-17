package net.specialtysmp;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** The six ultimate abilities. */
public final class Ultimates {
	public static final Map<UUID, Long> shieldbreakerUntil = new HashMap<>();
	public static final Map<UUID, Long> blastUntil = new HashMap<>();
	private static final Map<UUID, Long> fallImmuneUntil = new HashMap<>();
	private static final Map<UUID, Long> diveImmuneUntil = new HashMap<>();

	/** True while the mod itself is dealing damage, so perk modifiers don't double-apply. */
	public static boolean internal = false;

	private static final ExplosionDamageCalculator NO_ENTITY_DAMAGE = new ExplosionDamageCalculator() {
		@Override
		public boolean shouldDamageEntity(Explosion explosion, Entity entity) {
			return false; // the crater only breaks blocks; damage is dealt explicitly
		}
	};

	// ---------------------------------------------------------------- helpers

	/** Real current velocity. Players move on the client, so the server must use the movement it observed. */
	public static Vec3 vel(Entity e) {
		return e.getKnownMovement();
	}

	public static void push(Entity e, Vec3 v) {
		e.setDeltaMovement(v);
		e.push(0.0, 0.0, 0.0); // flags the entity so its new velocity is synced
		if (e instanceof ServerPlayer sp) sp.connection.send(new ClientboundSetEntityMotionPacket(sp));
	}

	public static boolean damageImmune(ServerPlayer v, DamageSource src) {
		long now = Manager.now();
		Long f = fallImmuneUntil.get(v.getUUID());
		if (f != null && now < f && (src.is(DamageTypes.FALL) || src.is(DamageTypes.FLY_INTO_WALL))) return true;
		Long e = diveImmuneUntil.get(v.getUUID());
		return e != null && now < e && (src.is(DamageTypeTags.IS_EXPLOSION) || src.is(DamageTypeTags.IS_FIRE)
			|| src.is(DamageTypes.FALL) || src.is(DamageTypes.FLY_INTO_WALL));
	}

	private static void fallImmune(ServerPlayer p, long ms) {
		fallImmuneUntil.put(p.getUUID(), Manager.now() + ms);
	}

	/** Damage that ignores armor (magic), credited to the user and the given style. */
	public static boolean dmg(ServerPlayer src, LivingEntity t, double hearts, Specialty style) {
		ServerLevel lvl = (ServerLevel) t.level();
		UUID tid = t.getUUID();
		boolean isPlayer = t instanceof ServerPlayer;
		if (isPlayer) Combat.pendingStyle.put(tid, style);
		boolean prev = internal;
		internal = true;
		try {
			t.invulnerableTime = 0;
			return t.hurtServer(lvl, lvl.damageSources().indirectMagic(src, src), (float) (hearts * 2.0));
		} finally {
			internal = prev;
			if (isPlayer) Combat.pendingStyle.remove(tid);
		}
	}

	public static List<LivingEntity> targets(ServerPlayer user, ServerLevel level, Vec3 center, double radius) {
		boolean mobs = SmpConfig.get().ultimatesAffectMobs;
		AABB box = new AABB(center, center).inflate(radius);
		return level.getEntitiesOfClass(LivingEntity.class, box, e -> e != user && e.isAlive() && !e.isSpectator()
			&& (mobs || e instanceof ServerPlayer)
			&& e.position().add(0, e.getBbHeight() / 2.0, 0).distanceTo(center) <= radius);
	}

	private static void msg(ServerPlayer p, String text) {
		p.sendSystemMessage(Component.literal(text), true);
	}

	// ---------------------------------------------------------------- dispatch

	/** Returns an error message, or null when the ultimate started. */
	public static String activate(ServerPlayer p, Specialty s) {
		return switch (s) {
			case SWORD -> bladeFlurry(p);
			case AXE -> shieldbreaker(p);
			case CART -> minecartBlast(p);
			case MACE -> meteorSlam(p);
			case SPEAR -> explosionDash(p);
			case ELYTRA -> diveBomb(p);
		};
	}

	// ---------------------------------------------------------------- Sword

	private static String bladeFlurry(ServerPlayer p) {
		SmpConfig cfg = SmpConfig.get();
		ServerLevel lvl = (ServerLevel) p.level();
		Vec3 look = p.getLookAngle();
		Vec3 flat = new Vec3(look.x, 0, look.z);
		flat = flat.lengthSqr() < 1.0E-4 ? new Vec3(0, 0, 1) : flat.normalize();
		double cos = Math.cos(Math.toRadians(cfg.bladeFlurryConeDegrees / 2.0));
		Vec3 origin = p.position();
		for (LivingEntity t : targets(p, lvl, origin.add(0, 1, 0), cfg.bladeFlurryRange)) {
			Vec3 to = t.position().subtract(origin);
			Vec3 toFlat = new Vec3(to.x, 0, to.z);
			if (toFlat.lengthSqr() > 0.01 && toFlat.normalize().dot(flat) < cos) continue;
			dmg(p, t, cfg.bladeFlurryHearts, Specialty.SWORD);
		}
		// Visual spin: a ring of sweep particles over a few ticks.
		int[] n = {0};
		Scheduler.add(() -> {
			if (p.isRemoved()) return true;
			double base = n[0] * (Math.PI / 4.0);
			for (int i = 0; i < 4; i++) {
				double a = base + i * (Math.PI / 2.0);
				lvl.sendParticles(ParticleTypes.SWEEP_ATTACK, p.getX() + Math.cos(a) * 2.2, p.getY() + 1.0,
					p.getZ() + Math.sin(a) * 2.2, 1, 0, 0, 0, 0);
			}
			return ++n[0] >= 8;
		});
		lvl.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 1.5f, 0.8f);
		return null;
	}

	// ---------------------------------------------------------------- Axe

	private static String shieldbreaker(ServerPlayer p) {
		long ms = (long) (SmpConfig.get().shieldbreakerWindowSeconds * 1000);
		shieldbreakerUntil.put(p.getUUID(), Manager.now() + ms);
		msg(p, "Shieldbreaker ready - land an axe hit within " + (ms / 1000) + "s!");
		((ServerLevel) p.level()).playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 0.8f, 1.4f);
		return null;
	}

	// ---------------------------------------------------------------- Cart

	private static String minecartBlast(ServerPlayer p) {
		long ms = (long) (SmpConfig.get().minecartBlastArmSeconds * 1000);
		blastUntil.put(p.getUUID(), Manager.now() + ms);
		msg(p, "Minecart Blast armed - explode a TNT minecart! (" + (ms / 1000) + "s)");
		((ServerLevel) p.level()).playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.TNT_PRIMED, SoundSource.PLAYERS, 1.0f, 1.0f);
		return null;
	}

	/** Called when a TNT minecart exploded. Fires the armed Minecart Blast of whoever set it off. */
	public static void onCartExploded(Entity cart) {
		ServerPlayer owner = Combat.cartOwner(cart);
		if (owner == null) return;
		Long until = blastUntil.get(owner.getUUID());
		if (until == null || Manager.now() > until) return;
		if (!Combat.markCartHandled(cart.getUUID())) return;
		blastUntil.remove(owner.getUUID());
		if (Manager.inGrace()) return;
		SmpConfig cfg = SmpConfig.get();
		ServerLevel lvl = (ServerLevel) cart.level();
		Vec3 center = cart.position();
		for (LivingEntity t : targets(owner, lvl, center, cfg.minecartBlastRadius)) {
			dmg(owner, t, cfg.minecartBlastHearts, Specialty.CART); // ignores armor and line of sight
		}
		lvl.sendParticles(ParticleTypes.EXPLOSION_EMITTER, center.x, center.y + 0.5, center.z, 1, 0, 0, 0, 0);
	}

	// ---------------------------------------------------------------- Mace

	private static String meteorSlam(ServerPlayer p) {
		SmpConfig cfg = SmpConfig.get();
		ServerLevel lvl = (ServerLevel) p.level();
		Vec3 dm = vel(p);
		push(p, new Vec3(dm.x * 0.2, cfg.meteorLaunchSpeed, dm.z * 0.2));
		fallImmune(p, 20_000);
		lvl.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.PLAYERS, 1.5f, 0.8f);
		int[] t = {0};
		boolean[] slamming = {false};
		Scheduler.add(() -> {
			if (p.isRemoved() || !p.isAlive()) return true;
			t[0]++;
			if (!slamming[0]) {
				if (t[0] >= 40 || (t[0] >= 6 && vel(p).y <= 0.05)) {
					slamming[0] = true;
					push(p, new Vec3(0, -cfg.meteorSlamSpeed, 0));
				}
				return false;
			}
			if (p.onGround() || p.isInWater() || t[0] > 240) {
				Vec3 pos = p.position();
				for (LivingEntity target : targets(p, lvl, pos, cfg.meteorRadius)) {
					dmg(p, target, cfg.meteorHearts, Specialty.MACE);
					push(target, new Vec3(0, -1.5, 0));
				}
				lvl.sendParticles(ParticleTypes.EXPLOSION_EMITTER, pos.x, pos.y + 0.2, pos.z, 1, 0, 0, 0, 0);
				lvl.sendParticles(ParticleTypes.CLOUD, pos.x, pos.y + 0.2, pos.z, 40, 2.5, 0.2, 2.5, 0.05);
				lvl.playSound(null, pos.x, pos.y, pos.z, SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, 1.5f, 0.9f);
				p.resetFallDistance();
				fallImmune(p, 1500);
				return true;
			}
			Vec3 v = vel(p);
			if (v.y > -cfg.meteorSlamSpeed * 0.6) push(p, new Vec3(v.x * 0.3, -cfg.meteorSlamSpeed, v.z * 0.3));
			return false;
		});
		return null;
	}

	// ---------------------------------------------------------------- Spear

	/** A blast with real explosion visuals and sound but no block damage and no vanilla entity damage. */
	private static void blast(ServerPlayer user, ServerLevel lvl, Vec3 at, float power) {
		lvl.explode(user, null, NO_ENTITY_DAMAGE, at.x, at.y, at.z, power, false, Level.ExplosionInteraction.NONE);
		lvl.sendParticles(ParticleTypes.EXPLOSION_EMITTER, at.x, at.y + 0.5, at.z, 1, 0, 0, 0, 0);
	}

	private static void hitAndSlow(ServerPlayer user, LivingEntity t, SmpConfig cfg) {
		dmg(user, t, cfg.lancerHearts, Specialty.SPEAR);
		t.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, (int) (cfg.lancerSlownessSeconds * 20), 2));
	}

	/** Spear ultimate: a blast at your feet launches you forward, and you detonate again where the dash ends. */
	private static String explosionDash(ServerPlayer p) {
		SmpConfig cfg = SmpConfig.get();
		ServerLevel lvl = (ServerLevel) p.level();
		Vec3 look = p.getLookAngle();
		Vec3 flat = new Vec3(look.x, 0, look.z);
		Vec3 dir = flat.lengthSqr() < 1.0E-4 ? new Vec3(0, 0, 1) : flat.normalize();
		Set<UUID> hit = new HashSet<>();
		int[] n = {0};
		blast(p, lvl, p.position(), 2.0f); // launch blast
		fallImmune(p, 8000);
		Scheduler.add(() -> {
			if (p.isRemoved() || !p.isAlive()) return true;
			n[0]++;
			double y = n[0] == 1 ? 0.3 : 0.0;
			push(p, new Vec3(dir.x * cfg.lancerSpeed, y, dir.z * cfg.lancerSpeed));
			Vec3 center = p.position().add(0, 1, 0);
			for (LivingEntity t : targets(p, lvl, center, cfg.lancerRadius)) {
				if (hit.add(t.getUUID())) hitAndSlow(p, t, cfg);
			}
			lvl.sendParticles(ParticleTypes.FLAME, p.getX(), p.getY() + 0.8, p.getZ(), 6, 0.3, 0.3, 0.3, 0.05);
			lvl.sendParticles(ParticleTypes.SMOKE, p.getX(), p.getY() + 0.8, p.getZ(), 4, 0.3, 0.3, 0.3, 0.02);
			if (n[0] < cfg.lancerTicks) return false;
			// Finish: second explosion at the end of the dash hits everyone nearby who was not already hit.
			Vec3 end = p.position();
			blast(p, lvl, end, cfg.lancerBlastPower);
			for (LivingEntity t : targets(p, lvl, end.add(0, 1, 0), cfg.lancerBlastRadius)) {
				if (hit.add(t.getUUID())) hitAndSlow(p, t, cfg);
				Vec3 away = t.position().subtract(end);
				Vec3 flatAway = new Vec3(away.x, 0, away.z);
				Vec3 push = flatAway.lengthSqr() < 1.0E-4 ? new Vec3(0, 0.5, 0) : flatAway.normalize().scale(0.9).add(0, 0.45, 0);
				push(t, push);
			}
			p.resetFallDistance();
			fallImmune(p, 1500);
			return true;
		});
		return null;
	}

	// ---------------------------------------------------------------- Elytra

	private static ServerPlayer aimTarget(ServerPlayer p) {
		SmpConfig cfg = SmpConfig.get();
		Vec3 eye = p.getEyePosition();
		Vec3 look = p.getLookAngle();
		double bestDot = Math.cos(Math.toRadians(cfg.diveAimConeDegrees));
		ServerPlayer best = null;
		for (ServerPlayer o : ((ServerLevel) p.level()).players()) {
			if (o == p || !o.isAlive() || o.isSpectator()) continue;
			Vec3 to = o.getEyePosition().subtract(eye);
			double d = to.length();
			if (d > cfg.diveRange || d < 2.0) continue;
			double dot = to.normalize().dot(look);
			if (dot > bestDot) {
				bestDot = dot;
				best = o;
			}
		}
		return best;
	}

	private static String diveBomb(ServerPlayer p) {
		SmpConfig cfg = SmpConfig.get();
		if (p.onGround() || p.isInWater()) return "Dive Bomb must be used midair (crouch while airborne).";
		ServerLevel lvl = (ServerLevel) p.level();
		ServerPlayer target = aimTarget(p);
		Vec3 point = null;
		if (target == null) {
			// No player in your sights: dive at the spot you are aiming at instead.
			Vec3 eye = p.getEyePosition();
			HitResult hr = lvl.clip(new ClipContext(eye, eye.add(p.getLookAngle().scale(cfg.diveRange)),
				ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
			if (hr.getType() == HitResult.Type.MISS) return "Nothing to dive at - aim at a player or the ground and crouch midair.";
			point = hr.getLocation();
		}
		final ServerPlayer fTarget = target;
		final Vec3 fPoint = point;
		p.stopFallFlying();
		long maxMs = cfg.diveMaxTicks * 50L + 5000L;
		diveImmuneUntil.put(p.getUUID(), Manager.now() + maxMs);
		lvl.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.PLAYERS, 1.5f, 0.6f);
		int[] n = {0};
		Scheduler.add(() -> {
			if (p.isRemoved() || !p.isAlive()) {
				diveImmuneUntil.remove(p.getUUID());
				return true;
			}
			n[0]++;
			Vec3 aim;
			if (fTarget != null && !fTarget.isRemoved()) aim = fTarget.position().add(0, fTarget.getBbHeight() / 2.0, 0);
			else if (fPoint != null) aim = fPoint;
			else aim = p.position().add(0, -10, 0);
			Vec3 mine = p.position().add(0, p.getBbHeight() / 2.0, 0);
			Vec3 to = aim.subtract(mine);
			double dist = to.length();
			boolean impact = n[0] > 2 && (p.onGround() || p.horizontalCollision || p.verticalCollision || dist < 2.5 || n[0] >= cfg.diveMaxTicks);
			if (impact) {
				craterImpact(p, fTarget, lvl);
				return true;
			}
			if (dist > 0.01) push(p, to.normalize().scale(cfg.diveSpeed));
			lvl.sendParticles(ParticleTypes.FLAME, p.getX(), p.getY() + 0.5, p.getZ(), 4, 0.2, 0.2, 0.2, 0.02);
			return false;
		});
		return null;
	}

	private static void craterImpact(ServerPlayer p, ServerPlayer target, ServerLevel lvl) {
		SmpConfig cfg = SmpConfig.get();
		Vec3 pos = p.position();
		diveImmuneUntil.put(p.getUUID(), Manager.now() + 3000);
		if (target != null && !target.isRemoved() && target.isAlive() && target.position().distanceTo(pos) <= cfg.craterPower + 3.0) {
			boolean blocked = lvl.clip(new ClipContext(p.getEyePosition(), target.getEyePosition(),
				ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p)).getType() != HitResult.Type.MISS;
			dmg(p, target, blocked ? cfg.diveBlockedHearts : cfg.diveHearts, Specialty.ELYTRA);
		}
		Level.ExplosionInteraction mode = cfg.craterBreaksBlocks ? Level.ExplosionInteraction.TNT : Level.ExplosionInteraction.NONE;
		lvl.explode(p, null, NO_ENTITY_DAMAGE, pos.x, pos.y, pos.z, cfg.craterPower, cfg.craterFire, mode);
		p.resetFallDistance();
	}
}
