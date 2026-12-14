package smp.specialty;

import net.minecraft.component.DataComponentTypes;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.*;
import net.minecraft.entity.attribute.EntityAttributeModifier.Operation;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.PersistentProjectileEntity;
import net.minecraft.entity.vehicle.TntMinecartEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import java.util.*;

public final class Abilities {
    public static final Map<UUID, UUID> CART_OWNERS = new HashMap<>();
    private record Placed(UUID player, Vec3d pos, long tick) {}
    private static Placed placed;

    private static final class Live {
        boolean jump, stomped, dived;
        long lastJump = -100;
        int airTicks, fireworks;
    }
    private static final Map<UUID, Live> LIVE = new HashMap<>();

    private static Live live(ServerPlayerEntity p) { return LIVE.computeIfAbsent(p.getUuid(), k -> new Live()); }

    private static ServerWorld world(ServerPlayerEntity p) { return (ServerWorld) p.getEntityWorld(); }

    public static boolean hotbarHas(ServerPlayerEntity p, Item item) {
        for (int i = 0; i < 9; i++) if (p.getInventory().getStack(i).isOf(item)) return true;
        return false;
    }

    /** Effect 1 needs Trident Level 4, effect 2 needs Level 5. */
    public static boolean tridentEffect(ServerPlayerEntity p, List<String> effects, String name) {
        int i = effects.indexOf(name);
        return i >= 0 && Util.level(p, Style.TRIDENT) >= 4 + i;
    }

    public static void tick(MinecraftServer server) {
        Scheduler.advance();
        for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
            if (p.isSpectator() || !p.isAlive()) continue;
            movement(p);
            stomp(p);
            if (Scheduler.tick % 10 == 0) passives(p);
            if (Scheduler.tick % 20 == 0) { carts(p); Relics.enforce(p); }
        }
        if (Scheduler.tick % 1200 == 0) SpecialtyMod.state.save(server);
    }

    private static void movement(ServerPlayerEntity p) {
        Live l = live(p);
        boolean jump = p.getPlayerInput().jump();
        boolean pressed = jump && !l.jump;
        l.jump = jump;
        if (p.isOnGround()) { l.airTicks = 0; l.dived = false; } else l.airTicks++;

        if (pressed) {
            boolean doubleTap = Scheduler.tick - l.lastJump <= 8;
            l.lastJump = Scheduler.tick;
            if (doubleTap && Util.holding(p, Style.SPEAR) && Util.level(p, Style.SPEAR) >= 1) dash(p);
            if (Util.holding(p, Style.MACE) && Util.level(p, Style.MACE) >= 4 && l.airTicks >= 4 && !p.isGliding()
                    && Cooldowns.use(p, "Mace launch", 12)) {
                Vec3d v = p.getVelocity();
                Util.launch(p, new Vec3d(v.x, 1.0, v.z));
            }
            if (p.isSneaking() && Util.holding(p, Style.TRIDENT)
                    && tridentEffect(p, Util.data(p).tridentEffects, "wind") && Cooldowns.use(p, "Wind", 15)) {
                Util.launch(p, new Vec3d(0, 1.2, 0));
            }
        }

        if (!l.dived && p.isSneaking() && !p.isOnGround() && p.fallDistance > 1 && !p.isGliding()
                && Util.holding(p, Style.MACE) && Util.level(p, Style.MACE) >= 3) {
            l.dived = true;
            Vec3d v = p.getVelocity();
            Util.launch(p, new Vec3d(v.x, -1.6, v.z));
        }

        // Elytra speed is an approximation: a small nudge every 5 ticks.
        if (p.isGliding() && Scheduler.tick % 5 == 0) {
            int lv = Util.level(p, Style.ELYTRA);
            double mult = lv >= 4 ? 1.35 : lv == 3 ? 1.2 : lv == 2 ? 1.1 : 1.0;
            Vec3d v = p.getVelocity();
            double speed = v.length();
            if (mult > 1 && speed > 0.3 && speed < 1.6 * mult) Util.launch(p, v.multiply(1 + (mult - 1) * 0.15));
        }
    }

    private static void dash(ServerPlayerEntity p) {
        if (!Cooldowns.use(p, "Spear dash", 10)) return;
        int lv = Util.level(p, Style.SPEAR);
        Vec3d look = p.getRotationVec(1.0f);
        boolean aim = lv >= 2 && Util.enchant(p.getMainHandStack(), Enchantments.LUNGE) > 0;
        Vec3d dir = aim ? look.normalize() : new Vec3d(look.x, 0, look.z).normalize();
        double power = lv >= 4 ? 1.5 : 1.2;
        Vec3d v = dir.multiply(power);
        Util.launch(p, aim ? v : new Vec3d(v.x, 0.25, v.z));
    }

    private static void stomp(ServerPlayerEntity p) {
        Live l = live(p);
        if (p.isOnGround() || p.getVelocity().y > 0) l.stomped = false;
        if (l.stomped || p.isGliding() || p.fallDistance <= 3 || !Relics.wears(p, "boots") || Combat.inGrace()) return;
        Box below = p.getBoundingBox().stretch(0, -1.5, 0);
        for (ServerPlayerEntity v : world(p).getEntitiesByClass(ServerPlayerEntity.class, below, e -> e != p && e.isAlive())) {
            float damage = Rules.stompDamage(p.fallDistance);
            l.stomped = true;
            Combat.tag(v, p, null);
            Combat.hurt(world(p), v, world(p).getDamageSources().playerAttack(p), damage);
        }
    }

    private static void passives(ServerPlayerEntity p) {
        Style held = Util.styleOf(p.getMainHandStack());
        if (held == Style.SWORD && Util.level(p, Style.SWORD) >= 2) Util.effect(p, StatusEffects.SPEED, 15, 0);
        if (held == Style.SPEAR && Util.level(p, Style.SPEAR) >= 5) Util.effect(p, StatusEffects.SPEED, 15, 0);

        double axe = held == Style.AXE && Util.level(p, Style.AXE) >= 1 ? 0.1 : 0;
        Util.modifier(p, EntityAttributes.ATTACK_SPEED, "axe", axe, Operation.ADD_MULTIPLIED_TOTAL);

        double sneak = held == Style.TRIDENT && tridentEffect(p, Util.data(p).tridentEffects, "swift_sneak") ? 0.25 : 0;
        Util.modifier(p, EntityAttributes.SNEAKING_SPEED, "swift", sneak, Operation.ADD_MULTIPLIED_TOTAL);

        double armor = 0, tough = 0;
        if (p.isGliding() && Util.level(p, Style.ELYTRA) >= 5) {
            for (int i = 0; i < p.getInventory().size(); i++) {
                ItemStack s = p.getInventory().getStack(i);
                double a = s.isOf(Items.NETHERITE_CHESTPLATE) || s.isOf(Items.DIAMOND_CHESTPLATE) ? 4
                        : s.isOf(Items.IRON_CHESTPLATE) ? 3
                        : s.isOf(Items.GOLDEN_CHESTPLATE) || s.isOf(Items.CHAINMAIL_CHESTPLATE) || s.isOf(Items.COPPER_CHESTPLATE) ? 2.5
                        : s.isOf(Items.LEATHER_CHESTPLATE) ? 1.5 : 0;
                if (a >= armor && a > 0) {
                    armor = a;
                    tough = s.isOf(Items.NETHERITE_CHESTPLATE) ? 1.5 : s.isOf(Items.DIAMOND_CHESTPLATE) ? 1 : 0;
                }
            }
        }
        Util.modifier(p, EntityAttributes.ARMOR, "elytra_plate", armor, Operation.ADD_VALUE);
        Util.modifier(p, EntityAttributes.ARMOR_TOUGHNESS, "elytra_plate", tough, Operation.ADD_VALUE);

        if (Relics.wears(p, "greaves") && p.getHealth() < 8 && Cooldowns.use(p, "Warstride", 60)) {
            Util.effect(p, StatusEffects.SPEED, 200, 4);
        }
        if (Relics.fullSet(p)) Util.effect(p, StatusEffects.RESISTANCE, 15, 0);
        if (!Combat.tagged(p)) live(p).fireworks = 0;
    }

    /** Cart 2: TNT minecarts stack to two. */
    private static void carts(ServerPlayerEntity p) {
        if (Util.level(p, Style.CART) < 2) return;
        var inv = p.getInventory();
        ItemStack partial = null;
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getStack(i);
            if (!s.isOf(Items.TNT_MINECART) || s.getCount() >= 2) continue;
            s.set(DataComponentTypes.MAX_STACK_SIZE, 2);
            if (partial == null) partial = s;
            else { partial.increment(1); s.decrement(1); partial = null; }
        }
    }

    public static ActionResult onUseBlock(PlayerEntity player, World world, Hand hand, BlockHitResult hit) {
        ItemStack stack = player.getStackInHand(hand);
        if (player instanceof ServerPlayerEntity p && stack.isOf(Items.TNT_MINECART)) {
            placed = new Placed(p.getUuid(), Vec3d.ofCenter(hit.getBlockPos()), Scheduler.tick);
        }
        return ActionResult.PASS;
    }

    public static void onEntityLoad(Entity e, ServerWorld world) {
        if (e instanceof TntMinecartEntity && placed != null && placed.tick == Scheduler.tick
                && e.getEntityPos().squaredDistanceTo(placed.pos) < 4) {
            CART_OWNERS.put(e.getUuid(), placed.player);
        }
        Relics.protect(e);
    }

    public static ActionResult onUseItem(PlayerEntity player, World w, Hand hand) {
        if (!(player instanceof ServerPlayerEntity p) || p.isSpectator()) return ActionResult.PASS;
        ItemStack stack = p.getStackInHand(hand);

        if (stack.isOf(Items.FIREWORK_ROCKET) && p.isGliding() && Combat.tagged(p)) {
            int limit = Util.level(p, Style.ELYTRA) >= 3 ? 12 : 8;
            if (live(p).fireworks >= limit) {
                p.playerScreenHandler.syncState();
                return ActionResult.FAIL;
            }
            live(p).fireworks++;
        }

        if (stack.isOf(Items.TRIDENT)) {
            int lv = Util.level(p, Style.TRIDENT);
            if (p.isSneaking() && lv >= 3 && !Util.relicId(stack).equals("hurricane_trident")) {
                lightning(p);
                return ActionResult.SUCCESS;
            }
            if (lv >= 2 && !p.isTouchingWaterOrRain() && Util.enchant(stack, Enchantments.RIPTIDE) > 0
                    && Cooldowns.use(p, "Land riptide", 15)) {
                Util.launch(p, p.getRotationVec(1.0f).multiply(1.8));
                return ActionResult.SUCCESS;
            }
        }

        if (Util.relicId(stack).equals("ender_mace")) {
            enderMace(p);
            return ActionResult.SUCCESS;
        }
        return ActionResult.PASS;
    }

    private static Vec3d target(ServerPlayerEntity p, double range) {
        HitResult hit = p.raycast(range, 1.0f, false);
        return hit.getType() == HitResult.Type.MISS ? null : hit.getPos();
    }

    private static void warn(ServerWorld w, Vec3d pos) {
        w.spawnParticles(ParticleTypes.ELECTRIC_SPARK, pos.x, pos.y + 0.2, pos.z, 60, 1.0, 0.1, 1.0, 0.0);
    }

    private static void lightning(ServerPlayerEntity p) {
        Vec3d pos = target(p, 32);
        if (pos == null || Combat.inGrace() || !Cooldowns.use(p, "Lightning", 45)) return;
        ServerWorld w = world(p);
        warn(w, pos);
        Scheduler.later(20, () -> {
            LightningEntity bolt = EntityType.LIGHTNING_BOLT.create(w, SpawnReason.TRIGGERED);
            if (bolt != null) {
                bolt.setCosmetic(true);
                bolt.refreshPositionAfterTeleport(pos);
                w.spawnEntity(bolt);
            }
            Box area = Box.of(pos, 4, 4, 4);
            for (ServerPlayerEntity v : w.getEntitiesByClass(ServerPlayerEntity.class, area, e -> e != p && e.isAlive())) {
                Combat.tag(v, p, Style.TRIDENT);
                Combat.hurt(w, v, w.getDamageSources().lightningBolt(), 6f);
            }
        });
    }

    private static void enderMace(ServerPlayerEntity p) {
        Vec3d mark = target(p, 8);
        if (mark == null || Combat.inGrace() || !Cooldowns.use(p, "Ender Mace", 45)) return;
        ServerWorld w = world(p);
        warn(w, mark);
        Scheduler.later(20, () -> {
            if (!p.isAlive() || p.isDisconnected() || world(p) != w) return;
            p.requestTeleport(mark.x, mark.y + 5, mark.z);
            Util.launch(p, new Vec3d(0, -1.5, 0));
            Scheduler.later(8, () -> {
                if (!p.isAlive()) return;
                p.fallDistance = 0;
                Box area = Box.of(mark, 5, 4, 5);
                for (ServerPlayerEntity v : w.getEntitiesByClass(ServerPlayerEntity.class, area, e -> e != p && e.isAlive())) {
                    Combat.tag(v, p, Style.MACE);
                    Combat.hurt(w, v, w.getDamageSources().playerAttack(p), 12f);
                }
                warn(w, mark);
            });
        });
    }

    /** Sneak + swap-hands. Returns true when the normal swap should be cancelled. */
    public static boolean onSneakSwap(ServerPlayerEntity p) {
        String relic = Util.relicId(p.getMainHandStack());
        if (relic.equals("flame_spear")) { flameDash(p); return true; }
        if (relic.equals("hurricane_trident")) { hurricane(p); return true; }
        if (Relics.wears(p, "chestplate")) {
            if (Cooldowns.use(p, "Heart of the Titan", 60)) Util.effect(p, StatusEffects.ABSORPTION, 300, 4);
            return true;
        }
        return false;
    }

    private static void flameDash(ServerPlayerEntity p) {
        if (Combat.inGrace() || !Cooldowns.use(p, "Flame Spear", 30)) return;
        Vec3d look = p.getRotationVec(1.0f);
        Vec3d dir = new Vec3d(look.x, 0, look.z).normalize();
        Util.launch(p, dir.multiply(1.8).add(0, 0.2, 0));
        Set<UUID> hit = new HashSet<>();
        for (int t = 1; t <= 10; t++) {
            Scheduler.later(t, () -> {
                Box area = p.getBoundingBox().expand(1.0);
                for (ServerPlayerEntity v : world(p).getEntitiesByClass(ServerPlayerEntity.class, area, e -> e != p && e.isAlive())) {
                    if (!hit.add(v.getUuid())) continue;
                    Combat.tag(v, p, Style.SPEAR);
                    for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
                        v.getEquippedStack(slot).damage(60, v, slot);
                    }
                }
            });
        }
    }

    private static void hurricane(ServerPlayerEntity p) {
        if (Combat.inGrace() || !Cooldowns.use(p, "Hurricane", 30)) return;
        ServerWorld w = world(p);
        w.spawnParticles(ParticleTypes.GUST, p.getX(), p.getY() + 1, p.getZ(), 20, 2.5, 0.5, 2.5, 0.0);
        Box area = p.getBoundingBox().expand(5);
        for (ServerPlayerEntity v : w.getEntitiesByClass(ServerPlayerEntity.class, area, e -> e != p && e.squaredDistanceTo(p) <= 25)) {
            Vec3d away = v.getEntityPos().subtract(p.getEntityPos());
            Vec3d flat = new Vec3d(away.x, 0, away.z).normalize();
            Util.launch(v, flat.multiply(0.7).add(0, 0.35, 0));
        }
    }

    /** Wither Bow: watch the arrow; a left-click within 2 s of the impact explodes it. */
    private record Impact(ServerWorld world, Vec3d pos, long tick) {}
    private static final Map<UUID, Impact> IMPACTS = new HashMap<>();

    public static void onWitherArrowHit(ServerPlayerEntity shooter, LivingEntity target) {
        Util.effect(target, StatusEffects.WITHER, 200, 0);
        if (target instanceof ServerPlayerEntity v) Combat.tag(v, shooter, null);
        IMPACTS.put(shooter.getUuid(), new Impact((ServerWorld) target.getEntityWorld(), target.getEntityPos(), Scheduler.tick));
    }

    public static boolean isWitherShot(ServerPlayerEntity a, Entity direct) {
        return direct instanceof PersistentProjectileEntity arrow && arrow.isCritical()
                && arrow.getWeaponStack() != null && Util.relicId(arrow.getWeaponStack()).equals("wither_bow");
    }

    public static void onSwingHand(ServerPlayerEntity p) {
        Impact i = IMPACTS.get(p.getUuid());
        if (i == null || Scheduler.tick - i.tick > 40 || !Util.relicId(p.getMainHandStack()).equals("wither_bow")) return;
        IMPACTS.remove(p.getUuid());
        if (!Cooldowns.use(p, "Wither explosion", 20)) return;
        i.world.createExplosion(p, i.pos.x, i.pos.y, i.pos.z, 4.0f, World.ExplosionSourceType.TNT);
    }
}
