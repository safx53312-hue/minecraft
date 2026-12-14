package dev.stagecraft.mod;

import dev.stagecraft.core.*;
import dev.stagecraft.core.Model.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Scene-direction features layered on the stage: scripts, waves, combos, looks, weapon moments, slow motion. */
final class Production {
    private final Stage stage;
    private final Script.Runner scripts = new Script.Runner();
    private final Set<String> arrived = new HashSet<>();
    private final Set<Integer> wavesDone = new HashSet<>();
    private float normalRate = -1;
    private int slowUntil;
    final Set<UUID> followingCuts = new HashSet<>();

    Production(Stage stage) { this.stage = stage; }

    private Project project() { return stage.project; }

    void restart() {
        scripts.reset(); wavesDone.clear(); arrived.clear();
    }

    /** Characters who are due to arrive later start the scene off stage. */
    boolean waiting(Profile p) {
        for (Wave w : project().waves)
            if (!w.exit && !arrived.contains(p.id) && project().select(w.selector).contains(p)) return true;
        return false;
    }

    void sceneTick(int tick, Set<String> signals) {
        Project pr = project();
        for (int i = 0; i < pr.waves.size(); i++) {
            Wave w = pr.waves.get(i);
            if (tick < w.tick || !wavesDone.add(i)) continue;
            Pos mark = pr.marks.get(w.mark);
            if (mark == null) continue;
            int n = 0;
            for (Profile p : pr.select(w.selector)) {
                if (w.exit) {
                    Order o = new Order(OrderType.MOVE, "exit"); o.pos = mark; p.order = o; p.active = true;
                } else {
                    arrived.add(p.id);
                    Pos at = mark.copy(); at.x += (n % 5) - 2; at.z += (n / 5);
                    BotPlayer b = stage.spawn(p, at);
                    b.teleportTo(stage.level(at.dim), at.x, at.y, at.z, at.yaw, at.pitch);
                    p.active = true; n++;
                }
            }
        }
        for (var e : pr.cuts.entrySet()) {
            if (e.getKey() != tick) continue;
            for (UUID u : followingCuts) {
                ServerPlayer v = stage.server.getPlayerList().getPlayer(u);
                if (v != null && pr.cameras.containsKey(e.getValue())) stage.playCamera(v, e.getValue());
            }
        }
        for (Profile p : new ArrayList<>(pr.bots.values())) {
            Script s = p.script == null ? null : pr.scripts.get(p.script);
            if (s == null || p.dead || p.frozen || !p.present) continue;
            for (String cmd : scripts.poll(s, p.name, tick, st -> met(p, st, signals))) stage.command(cmd);
        }
    }

    private boolean met(Profile p, Script.Step st, Set<String> signals) {
        BotPlayer b = stage.bot(p.id);
        if (b == null) return false;
        return switch (st.when) {
            case "hit" -> signals.contains("HIT:" + p.name);
            case "died" -> signals.contains("DIED:" + st.arg);
            case "leader_down" -> signals.contains("LEADER_DOWN:" + st.arg);
            case "order" -> signals.contains("ORDER:" + st.arg);
            case "phase" -> String.valueOf(stage.phase).equals(st.arg);
            case "health_below" -> b.getHealth() / b.getMaxHealth() < Double.parseDouble(st.arg);
            case "near" -> {
                String[] a = st.arg.split(",");
                ServerPlayer o = stage.server.getPlayerList().getPlayerByName(a[0]);
                yield o != null && o != b && o.distanceTo(b) <= (a.length > 1 ? Double.parseDouble(a[1]) : 4);
            }
            default -> false;
        };
    }

    void tick(int clock) {
        if (normalRate > 0 && clock >= slowUntil) {
            stage.server.tickRateManager().setTickRate(normalRate);
            normalRate = -1;
        }
        // look-at is applied after movement, so a character can walk one way and watch another
        for (BotPlayer b : stage.bots()) {
            Profile p = project().bots.get(b.profileId);
            if (p == null || p.lookAt == null || p.frozen || stage.directorOf(p.id) != null) continue;
            Vec3 target = point(p.lookAt);
            if (target == null) continue;
            double[] v = Camera.lookFrom(b.getX(), b.getEyeY(), b.getZ(), new double[]{target.x, target.y, target.z});
            float head = Easing.lerpAngle(b.getYHeadRot(), (float) v[3], 0.3);
            b.setYHeadRot(head);
            b.setXRot((float) Easing.lerp(b.getXRot(), v[4], 0.3));
            if (b.zza == 0 && !stage.puppet(p)) b.setYRot(head);
        }
    }

    /** A player name, a mark name, or "x,y,z". */
    Vec3 point(String what) {
        ServerPlayer p = stage.server.getPlayerList().getPlayerByName(what);
        if (p != null) return p.getEyePosition();
        Pos m = project().marks.get(what);
        if (m != null) return new Vec3(m.x, m.y + 1.6, m.z);
        String[] a = what.split(",");
        if (a.length != 3) return null;
        try { return new Vec3(Double.parseDouble(a[0]), Double.parseDouble(a[1]), Double.parseDouble(a[2])); }
        catch (NumberFormatException e) { return null; }
    }

    /** rate in ticks per second; the duration is measured in real seconds. */
    void slowMotion(float rate, double seconds) {
        var manager = stage.server.tickRateManager();
        if (normalRate < 0) normalRate = manager.tickrate();
        rate = Math.max(1, Math.min(20, rate));
        manager.setTickRate(rate);
        slowUntil = stage.clock + (int) Math.ceil(seconds * rate);
    }
    void restoreSpeed() { slowUntil = 0; tick(stage.clock); }

    void subtitle(String text) {
        for (ServerPlayer p : stage.server.getPlayerList().getPlayers()) {
            if (p instanceof BotPlayer) continue;
            p.connection.send(new ClientboundSetTitleTextPacket(Component.empty()));
            p.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal(text)));
        }
    }

    void combo(String name, Profile a, Profile b) {
        List<Move> moves = project().combos.get(name);
        if (moves == null) throw new IllegalStateException("No combo called " + name);
        for (Move m : moves) {
            Profile who = m.who.equals("a") ? a : b, other = m.who.equals("a") ? b : a;
            stage.later(1 + m.tick, () -> act(who, other, m.action));
        }
    }
    private void act(Profile who, Profile other, String action) {
        BotPlayer me = stage.bot(who.id), them = stage.bot(other.id);
        if (me == null || !me.isAlive()) return;
        if (them != null) {
            double[] v = Camera.lookFrom(me.getX(), me.getEyeY(), me.getZ(), new double[]{them.getX(), them.getEyeY(), them.getZ()});
            me.setYRot((float) v[3]); me.setYHeadRot((float) v[3]);
        }
        switch (action) {
            case "attack" -> me.swing(InteractionHand.MAIN_HAND, true);
            case "block" -> {
                me.startUsingItem(me.getOffhandItem().isEmpty() ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND);
                stage.later(12, me::stopUsingItem);
            }
            case "dodge" -> {
                Vec3 side = Vec3.directionFromRotation(0, me.getYRot() + 90);
                stage.shove(me, me.position().add(side), 0.6);
            }
            case "knockback" -> { if (them != null) { stage.react(other, "push"); } }
            default -> stage.react(who, action);
        }
    }

    void disarm(Profile p) {
        BotPlayer b = stage.bot(p.id);
        if (b == null) return;
        ItemStack held = b.getMainHandItem();
        if (held.isEmpty()) return;
        ItemEntity item = b.drop(held.copy(), true);
        if (item != null) item.setPickUpDelay(60);
        b.getInventory().setItem(b.getInventory().selected, ItemStack.EMPTY);
    }
    void handoff(Profile from, Profile to) {
        BotPlayer a = stage.bot(from.id), b = stage.bot(to.id);
        if (a == null || b == null) throw new IllegalStateException("Both characters have to be in the world");
        ItemStack held = a.getMainHandItem();
        if (held.isEmpty()) throw new IllegalStateException(from.name + " is not holding anything");
        ItemStack old = b.getMainHandItem();
        b.getInventory().setItem(b.getInventory().selected, held.copy());
        a.getInventory().setItem(a.getInventory().selected, old.copy());
        a.swing(InteractionHand.MAIN_HAND, true);
    }

    /** Removes dropped items, arrows and primed TNT left over from a take. */
    int clearDebris() {
        Pos a = project().settings.boundsMin, z = project().settings.boundsMax;
        List<Entity> gone = new ArrayList<>();
        for (var level : stage.server.getAllLevels()) {
            for (Entity e : level.getAllEntities()) {
                if (!(e instanceof ItemEntity || e instanceof Projectile || e instanceof PrimedTnt)) continue;
                boolean inStage = a != null && z != null && new AABB(a.x, a.y, a.z, z.x + 1, z.y + 1, z.z + 1).contains(e.position());
                boolean nearCast = false;
                for (Profile p : project().bots.values())
                    if (p.home.dist(e.getX(), e.getY(), e.getZ()) < 24) { nearCast = true; break; }
                if (inStage || nearCast) gone.add(e);
            }
        }
        gone.forEach(Entity::discard);
        return gone.size();
    }
}
