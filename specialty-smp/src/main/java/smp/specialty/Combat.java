package smp.specialty;

import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttributeModifier.Operation;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.*;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.PersistentProjectileEntity;
import net.minecraft.entity.projectile.TridentEntity;
import net.minecraft.entity.vehicle.TntMinecartEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.DamageTypeTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.world.World;
import java.util.*;

public final class Combat {
    public static final long TAG_MS = 20_000;
    private static final long GRACE_TICKS = 5 * 60 * 20;
    private static long graceEnds = 0;

    public static final RegistryKey<DamageType> PIERCE = RegistryKey.of(RegistryKeys.DAMAGE_TYPE, Util.id("pierce"));

    private record Swing(long tick, boolean crit, boolean full, double fall) {}
    private record Tag(UUID attacker, Style style, long at) {}
    private static final Map<UUID, Swing> SWINGS = new HashMap<>();
    private static final Map<UUID, Tag> TAGS = new HashMap<>();
    private static final Map<UUID, Long> FIGHTING = new HashMap<>();
    /** Set while the mod deals its own damage, so perks are not applied twice. */
    public static boolean internal = false;

    public static void startGrace() { graceEnds = Scheduler.tick + GRACE_TICKS; }

    public static boolean inGrace() { return !SpecialtyMod.state.started || Scheduler.tick < graceEnds; }

    public static boolean tagged(ServerPlayerEntity p) {
        return System.currentTimeMillis() - FIGHTING.getOrDefault(p.getUuid(), 0L) < TAG_MS;
    }

    public static void tag(ServerPlayerEntity victim, ServerPlayerEntity attacker, Style style) {
        if (victim == attacker || inGrace()) return;
        long now = System.currentTimeMillis();
        TAGS.put(victim.getUuid(), new Tag(attacker.getUuid(), style, now));
        FIGHTING.put(victim.getUuid(), now);
        FIGHTING.put(attacker.getUuid(), now);
    }

    public static boolean killedByPlayer(ServerPlayerEntity victim) {
        Tag t = TAGS.get(victim.getUuid());
        return t != null && System.currentTimeMillis() - t.at < TAG_MS;
    }

    public static ActionResult onSwingAtEntity(PlayerEntity player, World world, Hand hand, Entity target, EntityHitResult hit) {
        if (player instanceof ServerPlayerEntity p) {
            boolean full = p.getAttackCooldownProgress(0.5f) > 0.9f;
            boolean crit = full && p.fallDistance > 0 && !p.isOnGround() && !p.isClimbing() && !p.isTouchingWater()
                    && !p.hasStatusEffect(StatusEffects.BLINDNESS) && !p.hasVehicle() && !p.isSprinting();
            SWINGS.put(p.getUuid(), new Swing(Scheduler.tick, crit, full, p.fallDistance));
        }
        return ActionResult.PASS;
    }

    public static boolean allowDamage(LivingEntity target, DamageSource source, float amount) {
        if (target instanceof ServerPlayerEntity v && source.getAttacker() instanceof ServerPlayerEntity a && v != a) {
            return !inGrace();
        }
        return true;
    }

    private static ServerPlayerEntity cartOwner(DamageSource source) {
        if (!(source.getSource() instanceof TntMinecartEntity cart)) return null;
        UUID id = Abilities.CART_OWNERS.get(cart.getUuid());
        return id == null ? null : SpecialtyMod.server.getPlayerManager().getPlayer(id);
    }

    /** Called from the mixin before vanilla applies armor. */
    public static float modifyDamage(LivingEntity target, DamageSource source, float amount) {
        if (internal) return amount;
        float out = amount;

        ServerPlayerEntity owner = cartOwner(source);
        if (owner != null) {
            int lv = Util.level(owner, Style.CART);
            if (target == owner) {
                if (lv >= 5 && owner.getRandom().nextFloat() < 0.25f) return 0;
                if (lv >= 1) out *= 0.8f;
            } else if (target instanceof ServerPlayerEntity v) {
                if (inGrace()) return 0;
                if (lv >= 5) out *= 2f;
                if (lv >= 3) knockFarther(v, source);
                tag(v, owner, Style.CART);
            }
        }

        if (target instanceof ServerPlayerEntity v) out *= defence(v, source);

        if (owner == null && source.getAttacker() instanceof ServerPlayerEntity a && a != target && !inGrace()) {
            out = attack(a, target, source, out);
        }
        return out;
    }

    private static void knockFarther(ServerPlayerEntity v, DamageSource source) {
        Entity cart = source.getSource();
        var away = v.getEntityPos().subtract(cart.getEntityPos()).normalize().multiply(0.25);
        Scheduler.later(1, () -> { v.addVelocity(away.x, Math.max(0.05, away.y), away.z); Util.sync(v); });
    }

    private static float defence(ServerPlayerEntity v, DamageSource source) {
        float m = 1f;
        boolean explosion = source.isIn(DamageTypeTags.IS_EXPLOSION);
        // Cart 4: Protection II (8%) on everything, Blast Protection IV (32% more) on explosions.
        if (Util.level(v, Style.CART) >= 4 && Abilities.hotbarHas(v, Items.TNT_MINECART)
                && !source.isIn(DamageTypeTags.BYPASSES_ARMOR)) {
            m *= explosion ? 0.60f : 0.92f;
        }
        if (Util.holding(v, Style.TRIDENT)) {
            var effects = Util.data(v).tridentEffects;
            if (explosion && Abilities.tridentEffect(v, effects, "blast_guard")) m *= 0.75f;
            if (source.isIn(DamageTypeTags.IS_FALL) && Abilities.tridentEffect(v, effects, "feather_falling")) m *= 0.5f;
        }
        return m;
    }

    private static float attack(ServerPlayerEntity a, LivingEntity target, DamageSource source, float amount) {
        float out = amount;
        Entity direct = source.getSource();
        boolean melee = direct == a;
        ItemStack weapon = a.getMainHandStack();
        Style style = null;

        if (direct instanceof TridentEntity) style = Style.TRIDENT;
        else if (melee) style = Util.styleOf(weapon);
        Style credit = a.isGliding() ? Style.ELYTRA : style;
        if (target instanceof ServerPlayerEntity v) tag(v, a, credit);

        Swing swing = SWINGS.get(a.getUuid());
        boolean fresh = swing != null && Scheduler.tick - swing.tick <= 1;

        if (melee && style != null) {
            int lv = Util.level(a, style);
            switch (style) {
                case SWORD -> {
                    if (lv >= 1) out += 1f;
                    if (lv >= 4) out += sharpnessStep(weapon);
                    if (fresh && swing.crit) {
                        if (lv >= 5) out *= 2f / 1.5f;
                        else if (lv >= 3) out *= 1.7f / 1.5f;
                    }
                }
                case AXE -> {
                    if (lv >= 3) out += 1f;
                    if (lv >= 4) out += sharpnessStep(weapon);
                    if (lv >= 2 && target.isBlocking()) disableShield(target, lv >= 5 ? 140 : 120);
                }
                case MACE -> {
                    boolean smash = fresh && swing.fall > 1.5;
                    if (smash) {
                        if (lv >= 1 && Util.enchant(weapon, Enchantments.DENSITY) < 6) out += (float) (0.5 * swing.fall);
                        if (lv >= 2) out *= 1.1f;
                    } else if (lv >= 5) {
                        int breach = Util.customInt(weapon, "smp_breach");
                        if (breach > 0) ignoreArmor(target, 0.15 * breach);
                    }
                }
                case SPEAR -> {
                    if (lv >= 3 && fresh && swing.full && target.isBlocking()) pierce(a, target, out * 0.25f);
                }
                default -> {}
            }
        }

        if (style == Style.TRIDENT) {
            var effects = Util.data(a).tridentEffects;
            if (Abilities.tridentEffect(a, effects, "breach")) ignoreArmor(target, 0.2);
            if (Abilities.tridentEffect(a, effects, "piercing") && target.isBlocking()) pierce(a, target, out * 0.25f);
        }

        if (Relics.wears(a, "crown") && target instanceof ServerPlayerEntity v
                && (melee || direct instanceof PersistentProjectileEntity)
                && Cooldowns.use(a, "Crown of the Hunter", 60)) {
            root(v, 100);
        }
        return out;
    }

    /** One Sharpness level is worth 1 damage from nothing, 0.5 after that. Capped at VI. */
    private static float sharpnessStep(ItemStack weapon) {
        int level = Util.enchant(weapon, Enchantments.SHARPNESS);
        return level >= 6 ? 0f : level == 0 ? 1f : 0.5f;
    }

    private static void disableShield(LivingEntity target, int ticks) {
        if (!(target instanceof ServerPlayerEntity v)) return;
        ItemStack shield = v.getBlockingItem();
        if (shield == null) return;
        // Next tick, so it replaces vanilla's shorter cooldown.
        Scheduler.later(1, () -> { v.getItemCooldownManager().set(shield, ticks); v.stopUsingItem(); });
    }

    private static void ignoreArmor(LivingEntity target, double share) {
        Util.modifier(target, EntityAttributes.ARMOR, "breach", -share, Operation.ADD_MULTIPLIED_TOTAL);
    }

    public static void clearArmorIgnore(LivingEntity target) {
        Util.modifier(target, EntityAttributes.ARMOR, "breach", 0, Operation.ADD_MULTIPLIED_TOTAL);
    }

    private static void pierce(ServerPlayerEntity a, LivingEntity target, float amount) {
        Scheduler.later(1, () -> {
            ServerWorld world = (ServerWorld) target.getEntityWorld();
            var type = world.getRegistryManager().getOrThrow(RegistryKeys.DAMAGE_TYPE).getOrThrow(PIERCE);
            hurt(world, target, new DamageSource(type, a), amount);
        });
    }

    public static void hurt(ServerWorld world, LivingEntity target, DamageSource source, float amount) {
        internal = true;
        target.timeUntilRegen = 0;
        target.damage(world, source, amount);
        internal = false;
    }

    public static void root(ServerPlayerEntity v, int ticks) {
        Util.modifier(v, EntityAttributes.MOVEMENT_SPEED, "root", -1, Operation.ADD_MULTIPLIED_TOTAL);
        Util.modifier(v, EntityAttributes.JUMP_STRENGTH, "root", -1, Operation.ADD_MULTIPLIED_TOTAL);
        v.sendMessage(Text.literal("You are rooted!"), true);
        Scheduler.later(ticks, () -> {
            Util.modifier(v, EntityAttributes.MOVEMENT_SPEED, "root", 0, Operation.ADD_MULTIPLIED_TOTAL);
            Util.modifier(v, EntityAttributes.JUMP_STRENGTH, "root", 0, Operation.ADD_MULTIPLIED_TOTAL);
        });
    }

    public static void afterDamage(LivingEntity target, DamageSource source, float base, float taken, boolean blocked) {
        if (blocked || !(source.getAttacker() instanceof ServerPlayerEntity a) || a == target) return;
        if (source.getSource() == a && Util.relicId(a.getMainHandStack()).equals("lifesteal_sword")
                && taken > 0 && a.getHealth() < a.getMaxHealth() && Cooldowns.use(a, "Lifesteal", 2)) {
            a.heal(Math.min(1f, taken * 0.1f));
        }
    }

    public static void afterDeath(LivingEntity entity, DamageSource source) {
        if (!(entity instanceof ServerPlayerEntity victim)) return;
        score(victim);
    }

    public static void onLogout(ServerPlayerEntity p) {
        if (SpecialtyMod.server.isRunning() && tagged(p) && killedByPlayer(p)) {
            ServerWorld world = (ServerWorld) p.getEntityWorld();
            hurt(world, p, world.getDamageSources().genericKill(), Float.MAX_VALUE);
        }
    }

    private static void score(ServerPlayerEntity victim) {
        Tag t = TAGS.remove(victim.getUuid());
        FIGHTING.remove(victim.getUuid());
        if (t == null || inGrace() || System.currentTimeMillis() - t.at >= TAG_MS) return;
        ServerPlayerEntity killer = SpecialtyMod.server.getPlayerManager().getPlayer(t.attacker);
        PlayerData k = SpecialtyMod.state.get(t.attacker);
        if (SpecialtyMod.RULES.transfer(t.attacker, k, victim.getUuid(), Util.data(victim), t.style, System.currentTimeMillis())) {
            victim.sendMessage(Text.literal("-1 " + t.style.id() + " point (now " + Util.data(victim).points(t.style) + ")"), false);
            if (killer != null) killer.sendMessage(Text.literal("+1 " + t.style.id() + " point (now " + k.points(t.style) + ")"), false);
            SpecialtyMod.state.save(SpecialtyMod.server);
        }
    }
}
