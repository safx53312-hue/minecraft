package dev.stagecraft.mod;

import dev.stagecraft.core.*;
import dev.stagecraft.core.Model.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.*;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Per-character decisions for tag-driven and autonomous behavior. Runs on the server only. */
final class Brain {
    private final Random random;
    private ServerPlayer target;
    private List<PathFinder.Cell> path = List.of();
    private BlockPos pathGoal;
    private boolean kneeling;
    private int nextThink, attackWait, useTicks, shieldTicks, strafeDir = 1;
    String status = "idle";

    Brain(long seed) { random = new Random(seed); }

    void tick(Stage stage, BotPlayer bot, Profile p) {
        Project pr = stage.project;
        Group faction = p.faction == null ? null : pr.groups.get(p.faction);
        Stats.Skill skill = Stats.skill(p, faction == null ? null : faction.difficulty);
        double hp = bot.getHealth() / bot.getMaxHealth();
        Behavior.Decision d = Behavior.resolve(pr, p, hp);
        Order order = d.order();
        status = order.type + " (" + d.source() + ")";

        double courage = p.courage != null ? p.courage : Stats.body(p).courage;
        Morale.State morale = faction == null ? Morale.State.STEADY : Morale.state(faction.morale, courage);
        if (morale == Morale.State.BROKEN) {
            switch (faction.onBroken) {
                case "desperate" -> { morale = Morale.State.CONFIDENT; skill.retreatHealth = 0; skill.attackDelayTicks = 0; skill.blockChance *= 0.3; }
                case "protect" -> order = new Order(OrderType.PROTECT, null);
                default -> order = new Order(OrderType.FLEE, null);
            }
            status = "morale broken";
        }

        if (nextThink-- <= 0) {
            nextThink = Math.max(2, skill.reactionTicks) + random.nextInt(3);
            target = chooseTarget(stage, bot, p, order);
        }
        if (target != null && (!target.isAlive() || target.isRemoved() || target.level() != bot.level())) {
            target = p.targetLost == TargetLost.HOLD ? null : chooseTarget(stage, bot, p, order);
        }
        bot.zza = 0; bot.xxa = 0; bot.setJumping(false); bot.setSprinting(false);
        if (attackWait > 0) attackWait--;
        if (order.type != OrderType.SHIELD && p.role == Role.MEDIC && heal(stage, bot, p)) return;
        if (p.role == Role.SCOUT) bot.setSprinting(true);
        if (kneeling && order.type != OrderType.KNEEL && order.type != OrderType.SHIELD) { kneeling = false; bot.setShiftKeyDown(false); }

        switch (order.type) {
            case IDLE, STOP, HOLD -> {
                releaseUse(bot);
                if (target != null) { face(bot, target.getEyePosition(), skill); if (bot.distanceTo(target) < 3.2) melee(stage, bot, p, skill); }
            }
            case KNEEL -> { kneeling = true; bot.setShiftKeyDown(true); }
            case MOVE -> {
                if (order.pos == null) return;
                Vec3 to = vec(order.pos);
                if (bot.position().distanceTo(to) > 0.7) moveTo(bot, to, bot.position().distanceTo(to) > 10, 0.6);
                else if ("exit".equals(order.arg)) { stage.later(1, () -> stage.despawn(p.id)); p.active = false; }
                else { bot.setYRot(order.pos.yaw); bot.setYHeadRot(order.pos.yaw); }
            }
            case MARCH -> {
                Vec3 to = order.pos != null ? vec(order.pos) : vec(p.home);
                Vec3 slot = stage.formationOffset(p, order.pos != null ? order.pos.yaw : 0);
                moveTo(bot, to.add(slot), false, 0.6);
            }
            case PACE -> {
                Vec3 base = order.pos != null ? vec(order.pos) : vec(p.home);
                double side = (bot.tickCount / 120) % 2 == 0 ? 4 : -4;
                moveTo(bot, base.add(side, 0, 0), false, 0.6);
            }
            case TALK, LOOK -> {
                ServerPlayer other = stage.nearest(bot, 8, o -> true);
                if (other != null) face(bot, other.getEyePosition(), skill);
                if (order.type == OrderType.TALK && random.nextInt(40) == 0) bot.swing(InteractionHand.MAIN_HAND, true);
                if (order.type == OrderType.TALK && random.nextInt(60) == 0) bot.setXRot(20);
            }
            case SHIELD -> {
                kneeling = true;
                bot.setShiftKeyDown(true);
                if (!bot.isUsingItem() && bot.getOffhandItem().is(Items.SHIELD)) bot.startUsingItem(InteractionHand.OFF_HAND);
            }
            case SURROUND -> {
                ServerPlayer t = order.arg != null ? stage.find(order.arg, bot) : target;
                if (t != null) {
                    double a = (p.seed % 360) * Math.PI / 180;
                    Vec3 spot = t.position().add(Math.sin(a) * 4, 0, Math.cos(a) * 4);
                    if (bot.position().distanceTo(spot) > 1) moveTo(bot, spot, true, 0.8);
                    else face(bot, t.getEyePosition(), skill);
                }
            }
            case CHEER -> {
                if (bot.onGround() && random.nextInt(12) == 0) bot.setJumping(true);
                if (random.nextInt(8) == 0) bot.swing(InteractionHand.MAIN_HAND, true);
            }
            case WANDER -> {
                Vec3 base = order.pos != null ? vec(order.pos) : vec(p.home);
                if (pathGoal == null || (path.isEmpty() && random.nextInt(60) == 0))
                    goTo(bot, base.add(random.nextInt(9) - 4, 0, random.nextInt(9) - 4), false);
                else follow(bot, false);
            }
            case SCATTER, FLEE, RETREAT -> {
                releaseUse(bot);
                eatIfHurt(bot, hp);
                ServerPlayer threat = target != null ? target : nearestHostile(stage, bot, p, 24);
                if (threat != null) {
                    Vec3 away = bot.position().subtract(threat.position()).multiply(1, 0, 1).normalize().scale(8);
                    goTo(bot, bot.position().add(away), true);
                } else if (order.type == OrderType.RETREAT) moveTo(bot, vec(p.home), true, 1.5);
            }
            case FOLLOW, PROTECT, REGROUP, ADVANCE, GUARD, DEFEND -> {
                Vec3 anchor = anchor(stage, bot, p, order);
                boolean engage = target != null && (order.type == OrderType.ADVANCE
                    || target.position().distanceTo(anchor != null ? anchor : bot.position()) < (order.type == OrderType.FOLLOW ? 6 : 10));
                if (engage) fight(stage, bot, p, skill, morale);
                else if (anchor != null) {
                    releaseUse(bot);
                    moveTo(bot, anchor, bot.position().distanceTo(anchor) > 6, order.type == OrderType.ADVANCE ? 2.0 : 0.6);
                }
            }
            case HELP, ATTACK, ATTACK_ENEMIES, FREE_FOR_ALL -> {
                if (target != null) fight(stage, bot, p, skill, morale);
                else releaseUse(bot);
            }
        }
        separate(stage, bot);
    }

    /** Medics walk to a hurt ally and patch them up: 4 health every 3 seconds. */
    private boolean heal(Stage stage, BotPlayer bot, Profile p) {
        ServerPlayer hurt = stage.nearest(bot, 16, o -> {
            Profile other = stage.profileOf(o);
            return other != null && stage.project.allied(p, other) && o.getHealth() < o.getMaxHealth() * 0.6f;
        });
        if (hurt == null) return false;
        status = "healing " + hurt.getScoreboardName();
        if (bot.distanceTo(hurt) > 2.5) { goTo(bot, hurt.position(), true); return true; }
        face(bot, hurt.getEyePosition(), new Stats.Skill());
        if (bot.tickCount % 60 == 0) {
            bot.swing(InteractionHand.MAIN_HAND, true);
            hurt.heal(4);
        }
        return true;
    }

    // ---- targets ----

    private ServerPlayer chooseTarget(Stage stage, BotPlayer bot, Profile p, Order order) {
        String spec = order.arg != null ? order.arg : p.target;
        if (order.type == OrderType.PROTECT || order.type == OrderType.HELP) {
            // whoever last hurt the ally, else the nearest enemy of this character
            ServerPlayer ward = ally(stage, p, order);
            if (ward != null && ward.getLastHurtByMob() instanceof ServerPlayer a && a.isAlive()) return a;
            return nearestHostile(stage, bot, p, 16);
        }
        if (order.type == OrderType.ATTACK && spec != null) return stage.find(spec, bot);
        if (order.type == OrderType.FREE_FOR_ALL) return stage.nearest(bot, 48, o -> true);
        if (spec != null && spec.startsWith("player:") && order.type != OrderType.ATTACK_ENEMIES) {
            ServerPlayer t = stage.find(spec, bot); if (t != null) return t;
        }
        return nearestHostile(stage, bot, p, 48);
    }
    private ServerPlayer nearestHostile(Stage stage, BotPlayer bot, Profile p, double range) {
        ServerPlayer hurtBy = bot.getLastHurtByMob() instanceof ServerPlayer s ? s : null;
        ServerPlayer found = stage.nearest(bot, range, o -> {
            Profile other = stage.profileOf(o);
            return other != null && stage.project.hostile(p, other);
        });
        return found != null ? found : (hurtBy != null && hurtBy.isAlive() && bot.distanceTo(hurtBy) < range ? hurtBy : null);
    }
    private ServerPlayer ally(Stage stage, Profile p, Order order) {
        if (order.arg != null) return stage.find(order.arg, null);
        String leader = leaderName(stage, p);
        return leader == null ? null : stage.find("bot:" + leader, null);
    }
    private static String leaderName(Stage stage, Profile p) {
        Group g = p.squad == null ? null : stage.project.groups.get(p.squad);
        if (g == null || g.leader == null) g = p.faction == null ? null : stage.project.groups.get(p.faction);
        return g == null ? null : g.leader;
    }

    // ---- movement ----

    /** Where this character belongs: its formation slot around the leader, or the order's position, or home. */
    private Vec3 anchor(Stage stage, BotPlayer bot, Profile p, Order order) {
        if (order.type == OrderType.GUARD || order.type == OrderType.DEFEND || order.type == OrderType.ADVANCE) {
            if (order.pos != null) return vec(order.pos);
            if (order.type != OrderType.ADVANCE) return vec(p.home);
        }
        String leader = leaderName(stage, p);
        ServerPlayer lead = order.arg != null && order.type == OrderType.FOLLOW ? stage.find(order.arg, bot)
            : leader == null ? null : stage.find("bot:" + leader, null);
        if (lead == bot) return null;
        if (lead == null) return vec(p.home);
        Vec3 slot = stage.formationOffset(p, lead.getYRot());
        return lead.position().add(slot);
    }

    private void moveTo(BotPlayer bot, Vec3 dest, boolean sprint, double stop) {
        if (bot.position().distanceTo(dest) <= stop) { path = List.of(); return; }
        goTo(bot, dest, sprint);
    }
    private void goTo(BotPlayer bot, Vec3 dest, boolean sprint) {
        BlockPos goal = BlockPos.containing(dest);
        boolean stale = pathGoal == null || pathGoal.distManhattan(goal) > 2 || (path.isEmpty() && bot.tickCount % 20 == 0);
        // clear straight lines need no search, which keeps large battles cheap
        if (stale && !clearLine(bot, dest)) {
            BlockPos s = bot.blockPosition();
            ServerLevel level = bot.serverLevel();
            path = PathFinder.find((x, y, z) -> canStand(level, x, y, z),
                new PathFinder.Cell(s.getX(), s.getY(), s.getZ()),
                new PathFinder.Cell(goal.getX(), goal.getY(), goal.getZ()), 1500);
            pathGoal = goal;
        } else if (stale) { path = List.of(); pathGoal = goal; }
        if (path.isEmpty()) steer(bot, dest, sprint); else follow(bot, sprint);
    }
    private void follow(BotPlayer bot, boolean sprint) {
        if (path.isEmpty()) return;
        PathFinder.Cell c = path.get(0);
        Vec3 point = new Vec3(c.x() + 0.5, c.y(), c.z() + 0.5);
        if (bot.position().multiply(1, 0, 1).distanceTo(point.multiply(1, 0, 1)) < 0.4) {
            path = path.subList(1, path.size());
            if (path.isEmpty()) return;
        }
        steer(bot, point, sprint);
    }
    private void steer(BotPlayer bot, Vec3 to, boolean sprint) {
        Vec3 d = to.subtract(bot.position());
        float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
        bot.setYRot(yaw); bot.setYHeadRot(yaw);
        bot.setShiftKeyDown(false);
        bot.zza = 1; bot.setSprinting(sprint);
        if ((bot.horizontalCollision || (d.y > 0.6 && d.horizontalDistance() < 1.6)) && bot.onGround()) bot.setJumping(true);
        if (bot.isInWater()) bot.setJumping(true);
    }
    private static boolean clearLine(BotPlayer bot, Vec3 dest) {
        Vec3 from = bot.position(), d = dest.subtract(from);
        if (Math.abs(d.y) > 1) return false;
        int steps = (int) Math.ceil(d.horizontalDistance());
        for (int i = 1; i < steps; i++) {
            BlockPos at = BlockPos.containing(from.add(d.scale((double) i / steps)));
            if (!canStand(bot.serverLevel(), at.getX(), at.getY(), at.getZ())) return false;
        }
        return true;
    }
    static boolean canStand(ServerLevel level, int x, int y, int z) {
        BlockPos feet = new BlockPos(x, y, z);
        if (!level.hasChunkAt(feet)) return false;
        return level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
            && level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty()
            && !level.getBlockState(feet.below()).getCollisionShape(level, feet.below()).isEmpty();
    }
    private void separate(Stage stage, BotPlayer bot) {
        if ((bot.tickCount & 1) != 0) return;
        for (BotPlayer o : stage.bots()) {
            if (o == bot || o.level() != bot.level()) continue;
            double dx = bot.getX() - o.getX(), dz = bot.getZ() - o.getZ(), q = dx * dx + dz * dz;
            if (q > 0.0001 && q < 0.64) bot.push(dx / q * 0.01, 0, dz / q * 0.01);
        }
    }

    // ---- combat ----

    private void fight(Stage stage, BotPlayer bot, Profile p, Stats.Skill skill, Morale.State morale) {
        bot.setShiftKeyDown(false);
        double dist = bot.distanceTo(target);
        Style style = p.style == Style.AUTO ? detect(bot) : p.style;
        if (bot.getHealth() / bot.getMaxHealth() < skill.retreatHealth) {
            eatIfHurt(bot, bot.getHealth() / bot.getMaxHealth());
            if (useTicks > 0) return;
        }
        if (style == Style.BOW || style == Style.CROSSBOW || (style == Style.TRIDENT && dist > 5)) {
            ranged(bot, skill, style, dist);
            return;
        }
        hold(bot, weaponFor(style));
        face(bot, target.getEyePosition(), skill);
        if (dist > 2.9) {
            releaseUse(bot);
            float yaw = bot.getYRot();
            goTo(bot, target.position(), dist > 5 && morale != Morale.State.HESITANT);
            if (dist < 5) bot.setYRot(yaw);
            if (morale == Morale.State.HESITANT && dist < 7) bot.zza = 0;
            return;
        }
        if (random.nextInt(20) == 0) strafeDir = -strafeDir;
        bot.xxa = (float) (strafeDir * skill.strafe * 0.7);
        if (dist < 1.6) bot.zza = -0.5f;
        if (shieldTicks > 0) { if (--shieldTicks == 0) bot.stopUsingItem(); return; }
        double guard = p.role == Role.DEFENDER ? 2 : p.role == Role.CHARGER ? 0.3 : 1;
        if (bot.getOffhandItem().is(Items.SHIELD) && attackWait > 2 && random.nextDouble() < skill.blockChance * 0.15 * guard) {
            bot.startUsingItem(InteractionHand.OFF_HAND);
            shieldTicks = 10 + random.nextInt(10);
            return;
        }
        melee(stage, bot, p, skill);
    }
    private void melee(Stage stage, BotPlayer bot, Profile p, Stats.Skill skill) {
        if (attackWait > 0 || bot.getAttackStrengthScale(0.5f) < 0.92f) return;
        if (bot.onGround() && random.nextDouble() < skill.critChance) { bot.setJumping(true); attackWait = 4; return; }
        stage.attack(bot, target);
        attackWait = skill.attackDelayTicks + random.nextInt(3);
    }
    private void ranged(BotPlayer bot, Stats.Skill skill, Style style, double dist) {
        ItemStack want = hold(bot, weaponFor(style));
        double drop = dist * dist * 0.006;
        face(bot, target.getEyePosition().add(0, style == Style.TRIDENT ? drop * 1.5 : drop, 0), skill);
        if (dist < 6 && style != Style.TRIDENT) bot.zza = -1;
        else if (dist > 24) bot.zza = 1;
        bot.xxa = (float) (strafeDir * skill.strafe * 0.4);
        if (attackWait > 0 || want.isEmpty()) return;
        ServerLevel level = bot.serverLevel();
        InteractionHand hand = InteractionHand.MAIN_HAND;
        if (style == Style.CROSSBOW && CrossbowItem.isCharged(bot.getMainHandItem())) {
            bot.gameMode.useItem(bot, level, bot.getMainHandItem(), hand);
            attackWait = 20 + skill.attackDelayTicks * 2;
            return;
        }
        if (useTicks == 0) { bot.gameMode.useItem(bot, level, bot.getMainHandItem(), hand); useTicks = 1; return; }
        useTicks++;
        int need = style == Style.CROSSBOW ? 27 : style == Style.TRIDENT ? 14 : 22;
        if (useTicks >= need) {
            bot.releaseUsingItem();
            useTicks = 0;
            attackWait = style == Style.CROSSBOW ? 2 : 8 + skill.attackDelayTicks * 2;
        }
    }
    private void eatIfHurt(BotPlayer bot, double hp) {
        if (hp > 0.6) return;
        ItemStack food = hold(bot, s -> s.is(Items.GOLDEN_APPLE) || s.is(Items.ENCHANTED_GOLDEN_APPLE));
        if (food.isEmpty()) return;
        if (!bot.isUsingItem()) { bot.gameMode.useItem(bot, bot.serverLevel(), food, InteractionHand.MAIN_HAND); useTicks = 1; }
    }
    private void releaseUse(BotPlayer bot) {
        if (bot.isUsingItem()) bot.stopUsingItem();
        useTicks = 0; shieldTicks = 0;
    }

    private static Style detect(BotPlayer bot) {
        for (int i = 0; i < 9; i++) {
            ItemStack s = bot.getInventory().getItem(i);
            if (s.getItem() instanceof SwordItem) return Style.SWORD;
            if (s.getItem() instanceof AxeItem) return Style.AXE_SHIELD;
            if (s.getItem() instanceof MaceItem) return Style.MACE;
            if (s.getItem() instanceof TridentItem) return Style.TRIDENT;
            if (s.getItem() instanceof BowItem) return Style.BOW;
            if (s.getItem() instanceof CrossbowItem) return Style.CROSSBOW;
        }
        return Style.SWORD;
    }
    /** Modded weapons match when they extend the vanilla weapon classes. */
    private static java.util.function.Predicate<ItemStack> weaponFor(Style style) {
        return s -> switch (style) {
            case AXE_SHIELD -> s.getItem() instanceof AxeItem;
            case MACE -> s.getItem() instanceof MaceItem;
            case TRIDENT -> s.getItem() instanceof TridentItem;
            case BOW -> s.getItem() instanceof BowItem;
            case CROSSBOW -> s.getItem() instanceof CrossbowItem;
            default -> s.getItem() instanceof SwordItem;
        };
    }
    private static ItemStack hold(BotPlayer bot, java.util.function.Predicate<ItemStack> wanted) {
        for (int i = 0; i < 9; i++) {
            ItemStack s = bot.getInventory().getItem(i);
            if (wanted.test(s)) { bot.getInventory().selected = i; return s; }
        }
        return ItemStack.EMPTY;
    }
    private void face(BotPlayer bot, Vec3 at, Stats.Skill skill) {
        Vec3 d = at.subtract(bot.getEyePosition());
        float yaw = (float) (Math.toDegrees(Math.atan2(-d.x, d.z)) + random.nextGaussian() * skill.aimErrorDegrees * 0.3);
        float pitch = (float) -Math.toDegrees(Math.atan2(d.y, d.horizontalDistance()));
        bot.setYRot(yaw); bot.setYHeadRot(yaw); bot.setXRot(pitch);
    }
    static Vec3 vec(Pos p) { return new Vec3(p.x, p.y, p.z); }
}
