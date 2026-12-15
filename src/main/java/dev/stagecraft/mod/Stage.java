package dev.stagecraft.mod;

import com.mojang.authlib.GameProfile;
import dev.stagecraft.core.*;
import dev.stagecraft.core.Model.*;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.*;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SkullBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.*;
import java.util.function.Predicate;

/** Server-wide state: the characters, playback clock, recording, direct control and cameras. */
public final class Stage implements ModInitializer {
    public static final Logger LOG = LoggerFactory.getLogger("stagecraft");
    private static Stage instance;

    /** What a director had before taking control. Saved to disk so a crash cannot lose items. */
    public static final class Stash {
        public String botId; public Pos pos; public String gameMode; public Map<Integer, String> inventory;
    }
    public static final class Stashes { public Map<String, Stash> byPlayer = new LinkedHashMap<>(); }
    private record BlockSave(BlockState state, CompoundTag data) {}
    private static final class Cam { String shot; int tick; ArmorStand stand; GameType before; Pos from; }

    MinecraftServer server;
    Store store;
    Project project;
    Recorder recorder;
    Production production;
    private double playhead;
    double rate = 1;
    private Stashes stashes;
    private final Map<String, BotPlayer> bots = new LinkedHashMap<>();
    private final Map<String, Brain> brains = new HashMap<>();
    private final Map<UUID, String> controlling = new HashMap<>();
    private final Map<UUID, Cam> cameras = new HashMap<>();
    private final Set<UUID> markerViewers = new HashSet<>();
    private final Map<String, Integer> respawns = new HashMap<>();
    private final List<Object[]> delayed = new ArrayList<>(); // {dueServerTick, Runnable}
    private final Map<BlockPos, BlockSave> blocks = new LinkedHashMap<>();
    private ServerLevel blockLevel;
    private final Cues.Runner cueRunner = new Cues.Runner();
    private final Set<String> signals = new HashSet<>();
    boolean playing, paused;
    int sceneTick, phase, countdown = -1;
    int clock;

    public static Stage get() { return instance != null && instance.server != null ? instance : null; }

    @Override
    public void onInitialize() {
        instance = this;
        ActorEggItem.register();
        net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents.modifyEntriesEvent(net.minecraft.world.item.CreativeModeTabs.SPAWN_EGGS)
            .register(entries -> entries.accept(ActorEggItem.EGG));
        net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry.playS2C()
            .register(dev.stagecraft.net.StatePayload.TYPE, dev.stagecraft.net.StatePayload.CODEC);
        Skins.register();
        CommandRegistrationCallback.EVENT.register((d, registry, env) -> Commands_.register(d, this));
        ServerLifecycleEvents.SERVER_STARTED.register(this::open);
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> close());
        ServerTickEvents.END_SERVER_TICK.register(s -> { if (get() != null) tick(); });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, s) -> onLeave(handler.player));
        ServerPlayConnectionEvents.JOIN.register((handler, sender, s) -> {
            ServerPlayer p = handler.player;
            if (!(p instanceof BotPlayer) && get() != null) Skins.sendAll(p);
            if (!(p instanceof BotPlayer) && get() != null && stashes.byPlayer.containsKey(p.getStringUUID()))
                later(1, () -> restoreStash(p));
        });

        UseEntityCallback.EVENT.register((player, world, hand, entity, hit) -> {
            if (!(player instanceof ServerPlayer sp) || !(entity instanceof BotPlayer bot) || !sp.isShiftKeyDown()
                    || hand != InteractionHand.MAIN_HAND || !sp.hasPermissions(2)) return InteractionResult.PASS;
            Profile p = project.bots.get(bot.profileId);
            if (p != null) {
                if (Sync.reachable(sp)) Sync.full(this, sp, "character:" + p.name);
                else Menu.open(this, sp, p);
            }
            return InteractionResult.SUCCESS;
        });
        UseEntityCallback.EVENT.register((player, world, hand, entity, hit) -> {
            if (player instanceof ServerPlayer sp && get() != null) recorder.event(sp, "useEntity", entity.getStringUUID());
            return InteractionResult.PASS;
        });
        UseBlockCallback.EVENT.register((player, world, hand, hit) -> {
            if (!(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
            if (recorder.active() && !(sp instanceof BotPlayer)) {
                BlockPos b = hit.getBlockPos();
                recorder.add(sp, "useBlock", hand.name(), b.getX(), b.getY(), b.getZ(), hit.getDirection().ordinal());
            }
            return InteractionResult.PASS;
        });
        AttackEntityCallback.EVENT.register((player, world, hand, entity, hit) -> {
            if (player instanceof ServerPlayer sp && get() != null) recorder.event(sp, "attack", entity.getStringUUID());
            return InteractionResult.PASS;
        });
        PlayerBlockBreakEvents.AFTER.register((world, player, pos, state, be) -> {
            if (player instanceof ServerPlayer sp && get() != null)
                recorder.add(sp, "break", "", pos.getX(), pos.getY(), pos.getZ(), 0);
        });
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((victim, source, amount) -> {
            if (get() == null || !(victim instanceof ServerPlayer v)) return true;
            Profile vp = profileOf(v);
            ServerPlayer att = source.getEntity() instanceof ServerPlayer a ? a : null;
            Profile ap = att == null ? null : profileOf(att);
            if (!project.settings.friendlyFire && vp != null && ap != null && project.allied(vp, ap)) return false;
            if (vp != null) signals.add("HIT:" + vp.name);
            // only attacks are cinematic: falls, explosions and /kill still hurt
            if (project.settings.cinematic && att != null && att != v && (v instanceof BotPlayer || att instanceof BotPlayer)) {
                v.serverLevel().broadcastDamageEvent(v, source);
                later(1, () -> shove(v, att.position(), 0.35));
                return false;
            }
            // vanilla cancels knockback on players because their client normally applies it
            if (v instanceof BotPlayer && att != null && source.getDirectEntity() == att) later(1, () -> shove(v, att.position(), 0.4));
            return true;
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (get() != null && entity instanceof ServerPlayer p) onDeath(p, source.getEntity() instanceof ServerPlayer k ? k : null);
        });
    }

    // ---- lifecycle ----

    private void open(MinecraftServer s) {
        server = s;
        store = new Store(s.getWorldPath(LevelResource.ROOT).resolve("stagecraft"));
        project = store.loadProject();
        Stashes st = store.read("project", "stashes", Stashes.class);
        stashes = st == null ? new Stashes() : st;
        recorder = new Recorder(this);
        production = new Production(this);
        for (Profile p : project.bots.values()) if (p.present && !p.dead) {
            try { spawn(p, p.home); } catch (RuntimeException e) { LOG.error("Could not restore {}", p.name, e); }
        }
    }
    private void close() {
        if (server == null) return;
        stopRecording();
        production.restoreSpeed();
        for (UUID u : new ArrayList<>(controlling.keySet())) {
            ServerPlayer d = server.getPlayerList().getPlayer(u);
            if (d != null) release(d);
        }
        for (UUID u : new ArrayList<>(cameras.keySet())) {
            ServerPlayer d = server.getPlayerList().getPlayer(u);
            if (d != null) stopCamera(d);
        }
        save();
        for (String id : new ArrayList<>(bots.keySet())) despawn(id);
        brains.clear(); delayed.clear(); blocks.clear(); respawns.clear(); controlling.clear(); markerViewers.clear();
        playing = false; countdown = -1;
        server = null;
    }
    void save() { store.write("project", "current", project); }
    private void saveStashes() { store.write("project", "stashes", stashes); }

    // ---- characters ----

    Collection<BotPlayer> bots() { return bots.values(); }
    BotPlayer bot(String profileId) { return bots.get(profileId); }
    Profile profileOf(ServerPlayer p) {
        if (p instanceof BotPlayer b) return project.bots.get(b.profileId);
        String id = controlling.get(p.getUUID());
        return id == null ? null : project.bots.get(id);
    }
    String freeName(String prefix) {
        for (int i = 1; ; i++) {
            String n = prefix + i;
            if (n.length() > 16) throw new IllegalStateException("Name prefix is too long");
            if (project.bot(n) == null && server.getPlayerList().getPlayerByName(n) == null) return n;
        }
    }
    static Pos at(ServerLevel level, Vec3 v, float yaw, float pitch) {
        Pos p = new Pos(v.x, v.y, v.z); p.yaw = yaw; p.pitch = pitch;
        p.dim = level.dimension().location().toString();
        return p;
    }
    ServerLevel level(String dim) {
        ServerLevel l = server.getLevel(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(dim)));
        return l != null ? l : server.overworld();
    }
    Profile newProfile(String name, Pos home) {
        Profile p = new Profile();
        p.name = name; p.home = home; p.seed = name.hashCode();
        p.death = project.settings.defaultDeath; p.targetLost = project.settings.defaultTargetLost;
        p.outOfBounds = project.settings.defaultOutOfBounds;
        return p;
    }
    void add(Profile p) {
        if (!p.name.matches("[A-Za-z0-9_]{1,16}")) throw new IllegalStateException("Names are 1-16 letters, digits or _");
        if (project.bot(p.name) != null || server.getPlayerList().getPlayerByName(p.name) != null)
            throw new IllegalStateException("The name " + p.name + " is already in use");
        if (project.bots.size() >= project.settings.maxBots)
            throw new IllegalStateException("Character limit reached (" + project.settings.maxBots + ")");
        project.bots.put(p.id, p);
        spawn(p, p.home);
    }

    BotPlayer spawn(Profile p, Pos where) {
        BotPlayer old = bots.get(p.id);
        if (old != null) return old;
        ServerLevel level = level(where.dim);
        GameProfile game = new GameProfile(UUID.fromString(p.id), p.name);
        BotPlayer bot = new BotPlayer(server, level, game, p.id);
        server.getPlayerList().placeNewPlayer(new FakeConnection(), bot, CommonListenerCookie.createInitial(game, false));
        bot.gameMode.changeGameModeForPlayer(GameType.SURVIVAL);
        bot.teleportTo(level, where.x, where.y, where.z, where.yaw, where.pitch);
        bot.setYHeadRot(where.yaw);
        bots.put(p.id, bot);
        brains.put(p.id, new Brain(p.seed));
        bot.deathTime = 0;
        applyBody(bot, p);
        bot.setHealth(bot.getMaxHealth());
        if (!p.inventory.isEmpty()) Items_.restore(bot, p.inventory);
        if (p.skin != null && !p.skin.isEmpty()) {
            try { applySkin(p, p.skin); } catch (IllegalStateException missing) { LOG.warn("{}: {}", p.name, missing.getMessage()); }
        }
        return bot;
    }
    void applyBody(BotPlayer bot, Profile p) {
        Stats.Body b = Stats.body(p);
        bot.getAttribute(Attributes.MAX_HEALTH).setBaseValue(b.health);
        bot.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(b.attackDamage);
        bot.getAttribute(Attributes.ARMOR).setBaseValue(b.armor);
        bot.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0.1 * b.speed);
    }
    void despawn(String id) {
        BotPlayer b = bots.remove(id);
        if (b == null) return;
        server.getPlayerList().remove(b);
    }
    void delete(Profile p) {
        ServerPlayer d = directorOf(p.id);
        if (d != null) release(d);
        despawn(p.id);
        project.bots.remove(p.id);
        project.startBots.remove(p.id);
        brains.remove(p.id);
        save();
    }
    /** Skins need the server to reach Mojang. The character is re-created so clients see the new texture. */
    void applySkin(Profile p, String skinName) {
        if (skinName.isEmpty()) { p.skin = null; Skins.announce(p); return; }
        String file = Skins.resolve(skinName);
        if (file != null) { p.skin = file; Skins.announce(p); return; }
        p.skin = skinName;
        Skins.announce(p); // clears a PNG skin on clients if there was one
        SkullBlockEntity.fetchGameProfile(skinName).thenAccept(found -> server.execute(() -> {
            BotPlayer b = bots.get(p.id);
            if (found.isEmpty() || b == null) return;
            var props = found.get().getProperties();
            if (b.getGameProfile().getProperties().get("textures").containsAll(props.get("textures"))) return;
            Pos here = at(b.serverLevel(), b.position(), b.getYRot(), b.getXRot());
            Map<Integer, String> inv = Items_.snapshot(b);
            despawn(p.id);
            GameProfile game = new GameProfile(UUID.fromString(p.id), p.name);
            game.getProperties().putAll(props);
            ServerLevel level = level(here.dim);
            BotPlayer nb = new BotPlayer(server, level, game, p.id);
            server.getPlayerList().placeNewPlayer(new FakeConnection(), nb, CommonListenerCookie.createInitial(game, false));
            nb.teleportTo(level, here.x, here.y, here.z, here.yaw, here.pitch);
            bots.put(p.id, nb);
            applyBody(nb, p);
            Items_.restore(nb, inv);
        }));
    }

    ServerPlayer find(String spec, ServerPlayer from) {
        if (spec == null) return null;
        String name = spec.contains(":") ? spec.substring(spec.indexOf(':') + 1) : spec;
        if (spec.startsWith("faction:")) return from == null ? null : nearest(from, 64, o -> {
            Profile q = profileOf(o); return q != null && name.equals(q.faction);
        });
        ServerPlayer p = server.getPlayerList().getPlayerByName(name);
        return p != null && p.isAlive() && p != from && !p.isSpectator() ? p : null;
    }
    ServerPlayer nearest(ServerPlayer from, double range, Predicate<ServerPlayer> test) {
        ServerPlayer best = null;
        double bd = range * range;
        for (ServerPlayer o : from.serverLevel().players()) {
            if (o == from || !o.isAlive() || o.isSpectator() || o.isCreative()) continue;
            // a controlled Actor's puppet is not a target; its director is
            if (o instanceof BotPlayer b && directorOf(b.profileId) != null) continue;
            double q = o.distanceToSqr(from);
            if (q < bd && test.test(o)) { best = o; bd = q; }
        }
        return best;
    }
    Vec3 formationOffset(Profile p, float leaderYaw) {
        String gid = p.squad != null && project.groups.containsKey(p.squad) && project.groups.get(p.squad).formation != null ? p.squad : p.faction;
        Group g = gid == null ? null : project.groups.get(gid);
        Formation.Spec spec = g == null || g.formation == null ? new Formation.Spec() : g.formation;
        List<Profile> members = new ArrayList<>();
        for (Profile m : project.bots.values())
            if (m.present && !m.dead && !m.name.equalsIgnoreCase(g == null ? "" : String.valueOf(g.leader))
                    && Objects.equals(gid, gid != null && gid.equals(p.squad) ? m.squad : m.faction)) members.add(m);
        int i = members.indexOf(p);
        if (i < 0) return Vec3.ZERO;
        double[] w = Formation.rotate(Formation.slots(spec, members.size()).get(i), leaderYaw + spec.turn);
        return new Vec3(w[0], 0, w[1]);
    }

    void attack(BotPlayer bot, ServerPlayer target) {
        recorder.event(bot, "attack", target.getStringUUID());
        recorder.event(bot, "swing", "main");
        bot.attack(target);
        bot.swing(InteractionHand.MAIN_HAND, true);
        bot.resetAttackStrengthTicker();
    }
    void shove(ServerPlayer victim, Vec3 from, double strength) {
        victim.knockback(strength, from.x - victim.getX(), from.z - victim.getZ());
        victim.hurtMarked = true;
    }

    // ---- direct control ----

    public static boolean protectBlocks() {
        Stage s = get();
        return s != null && s.playing && !s.project.settings.blockDamage;
    }

    public static boolean hidden(ServerPlayer subject, ServerPlayer viewer) {
        Stage s = get();
        if (s == null || subject == viewer) return false;
        if (s.controlling.containsKey(subject.getUUID())) return true;
        return subject instanceof BotPlayer b && b.profileId.equals(s.controlling.get(viewer.getUUID()));
    }
    ServerPlayer directorOf(String profileId) {
        for (var e : controlling.entrySet()) if (e.getValue().equals(profileId)) return server.getPlayerList().getPlayer(e.getKey());
        return null;
    }
    private void refreshVisibility() {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) p.serverLevel().getChunkSource().move(p);
    }
    void control(ServerPlayer d, Profile p) {
        if (controlling.containsKey(d.getUUID())) release(d);
        if (directorOf(p.id) != null) throw new IllegalStateException(p.name + " is already being controlled");
        BotPlayer bot = spawn(p, p.home);
        Stash st = new Stash();
        st.botId = p.id;
        st.pos = at(d.serverLevel(), d.position(), d.getYRot(), d.getXRot());
        st.gameMode = d.gameMode.getGameModeForPlayer().getName();
        st.inventory = Items_.snapshot(d);
        stashes.byPlayer.put(d.getStringUUID(), st);
        saveStashes();
        d.teleportTo(bot.serverLevel(), bot.getX(), bot.getY(), bot.getZ(), bot.getYRot(), bot.getXRot());
        Items_.restore(d, Items_.snapshot(bot));
        select(d, bot.getInventory().selected);
        controlling.put(d.getUUID(), p.id);
        refreshVisibility();
        say(d, "You are now " + p.name + ". /stage release to return. F5 changes the view.");
    }
    void release(ServerPlayer d) {
        String id = controlling.get(d.getUUID());
        if (id == null) return;
        BotPlayer bot = bots.get(id);
        if (bot != null) {
            Items_.restore(bot, Items_.snapshot(d));
            bot.getInventory().selected = d.getInventory().selected;
            Profile p = project.bots.get(id);
            if (p != null) p.inventory = Items_.snapshot(bot);
        }
        controlling.remove(d.getUUID());
        restoreStash(d);
        refreshVisibility();
    }
    private void restoreStash(ServerPlayer d) {
        Stash st = stashes.byPlayer.remove(d.getStringUUID());
        if (st == null) return;
        Items_.restore(d, st.inventory);
        d.teleportTo(level(st.pos.dim), st.pos.x, st.pos.y, st.pos.z, st.pos.yaw, st.pos.pitch);
        GameType mode = GameType.byName(st.gameMode, GameType.SURVIVAL);
        d.setGameMode(mode);
        saveStashes();
    }
    private void select(ServerPlayer d, int slot) {
        d.getInventory().selected = slot;
        d.connection.send(new ClientboundSetCarriedItemPacket(slot));
    }

    // ---- recording ----

    void startRecording(ServerPlayer director, List<Profile> who) {
        if (recorder.active()) throw new IllegalStateException("Already recording. Stop first.");
        for (Profile p : who) { spawn(p, p.home); recorder.start(p, p.name + "_" + (System.currentTimeMillis() % 1000000)); }
        // other characters' tracks play on the same clock while this one is recorded
        restartClock();
        playing = true;
        say(director, "REC " + String.join(", ", who.stream().map(p -> p.name).toList()) + ". Sneak + swap-hands (Shift+F) stops.");
    }
    void stopRecording() {
        if (!recorder.active()) return;
        List<String> saved = recorder.stop();
        playing = false;
        save();
        broadcast("Recording saved: " + saved);
    }

    public static void onSwing(ServerPlayer p, InteractionHand hand) {
        Stage s = get();
        if (s == null) return;
        s.recorder.event(p, "swing", hand == InteractionHand.OFF_HAND ? "off" : "main");
        String id = s.controlling.get(p.getUUID());
        BotPlayer b = id == null ? null : s.bots.get(id);
        if (b != null) b.swing(hand, true);
    }
    /** Returns true to cancel the packet. */
    public static boolean onAction(ServerPlayer p, ServerboundPlayerActionPacket.Action action) {
        Stage s = get();
        if (s == null || p instanceof BotPlayer) return false;
        switch (action) {
            case SWAP_ITEM_WITH_OFFHAND -> {
                if (s.recorder.active() && s.project.settings.shiftSwapStops && p.isShiftKeyDown() && p.hasPermissions(2)) { s.stopRecording(); return true; }
                s.recorder.event(p, "swap", "");
            }
            case DROP_ITEM -> s.recorder.event(p, "drop", "one");
            case DROP_ALL_ITEMS -> s.recorder.event(p, "drop", "all");
            default -> {}
        }
        return false;
    }

    // ---- playback ----

    private void restartClock() {
        sceneTick = 0; playhead = 0; rate = 1; phase = 0; paused = false; countdown = -1;
        cueRunner.reset(); signals.clear(); production.restart();
        for (var e : brains.entrySet()) {
            Profile p = project.bots.get(e.getKey());
            if (p != null) e.setValue(new Brain(p.seed));
        }
    }
    void startCountdown() {
        if (recorder.active()) throw new IllegalStateException("Stop the recording first.");
        playing = false; countdown = 60;
    }
    private void begin() {
        restartClock();
        if (!project.takeRan) StartState.capture(project);
        project.takeRan = true;
        for (Profile p : project.bots.values()) {
            if (!p.present || p.dead) continue;
            if (production.waiting(p)) { despawn(p.id); continue; }
            spawn(p, p.home);
            p.active = true;
        }
        playing = true;
        broadcast("Action!");
        if (!server.isPvpAllowed()) broadcast("PvP is off on this server (pvp=false), so characters cannot hurt each other.");
    }
    void stopScene() {
        playing = false; countdown = -1; production.restoreSpeed();
        switch (project.settings.onStop) {
            case PAUSE -> project.bots.values().forEach(p -> p.active = false);
            case KEEP -> {}
            case DESPAWN_TEMPORARY -> project.bots.values().stream().filter(p -> p.temporary).toList().forEach(this::delete);
            case RESET -> reset();
        }
        for (BotPlayer b : bots.values()) { b.zza = 0; b.xxa = 0; b.setSprinting(false); b.setJumping(false); b.setNoGravity(false); }
    }
    /** Stores where everyone is, what they carry, and (inside the bounds) the blocks, as the take's start. */
    void setStart() {
        for (var e : bots.entrySet()) {
            Profile p = project.bots.get(e.getKey());
            BotPlayer b = e.getValue();
            p.home = at(b.serverLevel(), b.position(), b.getYRot(), b.getXRot());
            p.inventory = Items_.snapshot(b);
        }
        StartState.capture(project);
        project.takeRan = false;
        save();
    }
    int captureBlocks(ServerLevel level) {
        Pos a = project.settings.boundsMin, b = project.settings.boundsMax;
        if (a == null || b == null) return 0;
        long volume = (long) (b.x - a.x + 1) * (long) (b.y - a.y + 1) * (long) (b.z - a.z + 1);
        if (volume > 200_000) throw new IllegalStateException("Stage area is " + volume + " blocks; the limit is 200000");
        blocks.clear(); blockLevel = level;
        for (BlockPos m : BlockPos.betweenClosed((int) a.x, (int) a.y, (int) a.z, (int) b.x, (int) b.y, (int) b.z)) {
            BlockEntity be = level.getBlockEntity(m);
            blocks.put(m.immutable(), new BlockSave(level.getBlockState(m), be == null ? null : be.saveWithFullMetadata(level.registryAccess())));
        }
        return blocks.size();
    }
    private void restoreBlocks() {
        for (var e : blocks.entrySet()) {
            BlockPos pos = e.getKey(); BlockSave s = e.getValue();
            if (blockLevel.getBlockState(pos) != s.state()) blockLevel.setBlock(pos, s.state(), Block.UPDATE_CLIENTS);
            BlockEntity be = blockLevel.getBlockEntity(pos);
            if (be != null && s.data() != null) { be.loadWithComponents(s.data(), blockLevel.registryAccess()); be.setChanged(); }
        }
    }
    void reset() {
        stopRecording();
        playing = false; countdown = -1; restartClock();
        respawns.clear(); delayed.clear();
        StartState.restore(project);
        project.takeRan = false;
        for (Group g : project.groups.values()) {
            g.morale = g.startMorale;
            if (g.objective != null && !g.objective.state.equals("active")) g.order = null; // drop the battle-plan order
            if (g.objective != null) { g.objective.state = "active"; g.objective.progress = 0; }
        }
        for (Profile p : project.bots.values()) {
            p.dead = false; p.active = false;
            if (!p.present) { despawn(p.id); continue; }
            ServerPlayer d = directorOf(p.id);
            if (d != null) release(d);
            BotPlayer b = bots.get(p.id);
            if (b == null || b.isDeadOrDying()) { despawnDead(p.id); b = spawn(p, p.home); }
            b.stopUsingItem(); b.removeAllEffects(); b.clearFire();
            b.forcedPose = null; b.holdPose = null; b.sneakUntil = 0; b.setShiftKeyDown(false); b.setNoGravity(false); b.setDeltaMovement(Vec3.ZERO);
            b.teleportTo(level(p.home.dim), p.home.x, p.home.y, p.home.z, p.home.yaw, p.home.pitch);
            b.setYHeadRot(p.home.yaw);
            applyBody(b, p);
            b.setHealth(b.getMaxHealth());
            b.getFoodData().setFoodLevel(20);
            Items_.restore(b, p.inventory);
        }
        restoreBlocks();
        production.restoreSpeed();
        production.clearDebris();
    }
    private void despawnDead(String id) {
        BotPlayer b = bots.remove(id);
        if (b != null) server.getPlayerList().remove(b);
    }

    void beforeBotTick(BotPlayer bot) {
        Profile p = project.bots.get(bot.profileId);
        if (p == null || !bot.isAlive()) return;
        ServerPlayer d = directorOf(p.id);
        if (d != null) {
            bot.setNoGravity(true);
            bot.setDeltaMovement(Vec3.ZERO);
            return;
        }
        Timeline.Track track = p.track == null ? null : project.tracks.get(p.track);
        boolean puppet = puppet(p);
        bot.setNoGravity(puppet);
        if (puppet) { bot.setDeltaMovement(Vec3.ZERO); return; }
        String during = recorder.active() && !recorder.recording(p.id) ? project.settings.duringRecording : "normal";
        boolean think = p.active && !p.frozen && !paused && during.equals("normal") && (p.mode == Mode.NPC || p.autonomous);
        if (think) brains.get(p.id).tick(this, bot, p);
        else { bot.zza = 0; bot.xxa = 0; bot.setJumping(false); bot.setSprinting(false); }
    }

    boolean puppet(Profile p) {
        return playing && !p.frozen && p.playback && p.track != null && project.tracks.containsKey(p.track)
            && !recorder.recording(p.id) && !(recorder.active() && project.settings.duringRecording.equals("still"));
    }
    /** Jump to a scene time and pose everyone there without performing actions. */
    void seek(int tick) {
        if (recorder.active()) throw new IllegalStateException("Stop the recording first.");
        boolean was = playing;
        if (!was) { restartClock(); playing = true; }
        sceneTick = Math.max(0, tick); playhead = sceneTick; paused = true;
        for (var entry : bots.entrySet()) {
            Profile p = project.bots.get(entry.getKey());
            if (p == null || !puppet(p)) continue;
            Timeline.Track t = project.tracks.get(p.track);
            Timeline.Frame f = t.sample(sceneTick);
            if (f == null && !t.frames.isEmpty()) f = t.sample(t.offset);
            if (f != null) pose(entry.getValue(), t, f);
        }
    }
    private void pose(BotPlayer b, Timeline.Track t, Timeline.Frame f) {
        ServerLevel level = level(t.dim);
        if (b.level() != level) b.teleportTo(level, f.x, f.y, f.z, f.yaw, f.pitch);
        b.moveTo(f.x, f.y, f.z, f.yaw, f.pitch);
        b.setYHeadRot(f.head);
        b.setShiftKeyDown(f.sneak || clock < b.sneakUntil); b.setSprinting(f.sprint); b.setOnGround(f.ground);
        Pose pose = f.pose >= 0 && f.pose < Pose.values().length ? Pose.values()[f.pose] : Pose.STANDING;
        b.forcedPose = b.holdPose != null ? b.holdPose
            : pose == Pose.SWIMMING || pose == Pose.FALL_FLYING || pose == Pose.SPIN_ATTACK || pose == Pose.SLEEPING ? pose : null;
        b.getInventory().selected = f.slot;
    }
    private void playTracks(double prev) {
        for (var entry : bots.entrySet()) {
            Profile p = project.bots.get(entry.getKey());
            BotPlayer b = entry.getValue();
            if (p == null || !p.playback || p.frozen || p.track == null || !b.isAlive()
                    || recorder.recording(p.id) || directorOf(p.id) != null) continue;
            Timeline.Track t = project.tracks.get(p.track);
            if (t == null || t.paused) continue;
            Timeline.Frame f = t.sample(playhead);
            if (f == null) continue;
            pose(b, t, f);
            for (Timeline.Event e : t.between(prev, playhead)) perform(b, e);
        }
    }
    private void perform(BotPlayer b, Timeline.Event e) {
        ServerLevel level = b.serverLevel();
        InteractionHand hand = "off".equals(e.data) || "OFF_HAND".equals(e.data) ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        BlockPos pos = new BlockPos(e.x, e.y, e.z);
        switch (e.type) {
            case "equip" -> b.getInventory().setItem(e.n, Items_.load(b, e.data));
            case "swing" -> b.swing(hand, true);
            case "attack" -> {
                var target = level.getEntity(UUID.fromString(e.data));
                if (target != null && target.distanceToSqr(b) < 36) b.attack(target);
            }
            case "useStart" -> b.gameMode.useItem(b, level, b.getItemInHand(hand), hand);
            case "useStop" -> b.releaseUsingItem();
            case "useBlock" -> {
                BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.values()[e.n], pos, false);
                b.gameMode.useItemOn(b, level, b.getItemInHand(hand), hand, hit);
                b.swing(hand, true);
            }
            case "break" -> level.destroyBlock(pos, false, b);
            case "useEntity" -> {
                var target = level.getEntity(UUID.fromString(e.data));
                if (target != null && target.distanceToSqr(b) < 36) b.interactOn(target, InteractionHand.MAIN_HAND);
            }
            case "drop" -> b.drop("all".equals(e.data));
            case "gesture" -> { Profile p = project.bots.get(b.profileId); if (p != null) react(p, e.data); }
            case "say" -> { Profile p = project.bots.get(b.profileId); if (p != null) broadcast("<" + p.name + "> " + e.data); }
            default -> {} // "swap" is already covered by the equip events
        }
    }
    private void mirrorControlled() {
        for (var e : controlling.entrySet()) {
            ServerPlayer d = server.getPlayerList().getPlayer(e.getKey());
            BotPlayer b = bots.get(e.getValue());
            if (d == null || b == null) continue;
            if (b.level() != d.level()) b.teleportTo(d.serverLevel(), d.getX(), d.getY(), d.getZ(), d.getYRot(), d.getXRot());
            b.moveTo(d.getX(), d.getY(), d.getZ(), d.getYRot(), d.getXRot());
            b.setYHeadRot(d.getYHeadRot());
            b.setShiftKeyDown(d.isShiftKeyDown() || clock < b.sneakUntil); b.setSprinting(d.isSprinting()); b.setOnGround(d.onGround());
            var inv = b.getInventory();
            for (int i = 0; i < inv.getContainerSize(); i++) {
                var now = d.getInventory().getItem(i);
                if (!net.minecraft.world.item.ItemStack.matches(now, inv.getItem(i))) inv.setItem(i, now.copy());
            }
            inv.selected = d.getInventory().selected;
            if (d.isUsingItem() && !b.isUsingItem()) b.startUsingItem(d.getUsedItemHand());
            else if (!d.isUsingItem() && b.isUsingItem()) b.stopUsingItem();
        }
    }

    // ---- ticking ----

    void later(int ticks, Runnable r) { delayed.add(new Object[]{clock + ticks, r}); }
    void signal(String s) { signals.add(s); }

    private void tick() {
        clock++;
        List<Runnable> run = new ArrayList<>();
        delayed.removeIf(o -> { if ((int) o[0] <= clock) { run.add((Runnable) o[1]); return true; } return false; });
        run.forEach(Runnable::run);

        if (countdown >= 0) {
            if (countdown == 0) { countdown = -1; begin(); }
            else { if (countdown % 20 == 0) broadcast(String.valueOf(countdown / 20)); countdown--; }
        }
        mirrorControlled();
        if (playing && !paused) {
            playTracks(sceneTick == 0 ? -1 : playhead - rate);
            for (String cmd : cueRunner.poll(project.cues, sceneTick, signals, this::inArea)) command(cmd);
            production.sceneTick(sceneTick, signals);
            signals.clear();
            objectives();
        }
        production.tick(clock);
        if (recorder.active()) {
            recorder.tick();
            for (ServerPlayer p : server.getPlayerList().getPlayers())
                if (!(p instanceof BotPlayer) && p.hasPermissions(2))
                    p.displayClientMessage(Component.literal("● REC " + recorder.ids().size() + " track(s)  " + sceneTick / 20 + "s"), true);
        }
        if (playing && !paused) { playhead += rate; sceneTick = (int) playhead; }
        if (clock % 10 == 0) for (ServerPlayer p : server.getPlayerList().getPlayers()) if (p.hasPermissions(2)) Sync.hud(this, p);
        tickRespawns();
        tickCameras();
        if (clock % 5 == 0) drawMarkers();
        if (clock % 20 == 0) enforceBounds();
        if (clock % 1200 == 0) save();
    }
    private boolean inArea(Cues.Cue c) {
        if (c.pos == null) return false;
        for (Profile p : project.select(c.arg)) {
            BotPlayer b = bots.get(p.id);
            if (b != null && c.pos.dist(b.getX(), b.getY(), b.getZ()) <= c.radius) return true;
        }
        return false;
    }
    void command(String cmd) {
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), cmd);
    }
    private void objectives() {
        if (sceneTick % 10 != 0) return;
        for (Group g : project.groups.values()) {
            Objective o = g.objective;
            if (o == null || !o.state.equals("active")) continue;
            int mine = 0, theirs = 0;
            boolean leaderIn = false;
            for (var e : bots.entrySet()) {
                Profile p = project.bots.get(e.getKey());
                BotPlayer b = e.getValue();
                if (!b.isAlive() || o.pos.dist(b.getX(), b.getY(), b.getZ()) > o.radius) continue;
                boolean member = g.name.equals(p.faction) || g.name.equals(p.squad);
                if (member) { mine++; if (p.name.equalsIgnoreCase(g.leader)) leaderIn = true; }
                else if (p.faction != null && g.enemies.contains(p.faction)) theirs++;
            }
            boolean done = false, lost = false;
            switch (o.type) {
                case "capture" -> { o.progress = mine > 0 && theirs == 0 ? o.progress + 10 : 0; done = o.progress >= 100; }
                case "defend" -> { o.progress = theirs > 0 && mine == 0 ? o.progress + 10 : 0; lost = o.progress >= 100; }
                case "escape" -> done = leaderIn;
                case "escort" -> done = leaderIn && mine > 1;
                case "rescue" -> done = mine > 0 && theirs == 0;
                default -> {}
            }
            if (done || lost) {
                o.state = done ? "success" : "failed";
                Morale.apply(g, done ? Morale.Event.OBJECTIVE_WON : Morale.Event.OBJECTIVE_LOST);
                signals.add("OBJECTIVE:" + g.name + ":" + o.state);
                Order plan = done ? g.onSuccess : g.onFail;
                if (plan != null) g.order = plan;
                broadcast(g.name + " objective " + o.state);
            }
        }
    }

    // ---- death, leaving, bounds ----

    private void onDeath(ServerPlayer victim, ServerPlayer killer) {
        Profile p = profileOf(victim);
        if (p == null) return;
        signals.add("DIED:" + p.name);
        for (Group g : project.groups.values()) {
            boolean member = g.name.equals(p.faction) || g.name.equals(p.squad);
            boolean leader = p.name.equalsIgnoreCase(g.leader);
            Profile kp = killer == null ? null : profileOf(killer);
            boolean theirKill = kp != null && (g.name.equals(kp.faction) || g.name.equals(kp.squad));
            if (!member && !theirKill) continue;
            Morale.Event ev = member ? (leader ? Morale.Event.LEADER_DOWN : Morale.Event.ALLY_DOWN) : Morale.Event.ENEMY_DOWN;
            // news spreads: a short delay based on the size of the group
            long size = project.bots.values().stream().filter(m -> g.name.equals(m.faction) || g.name.equals(m.squad)).count();
            later(Morale.delayTicks(Math.sqrt(size) * 3, g.reactionSpeed), () -> Morale.apply(g, ev));
            if (member && leader) signals.add("LEADER_DOWN:" + g.name);
        }
        if (!(victim instanceof BotPlayer)) return;
        if (project.settings.onDeath == DeathSceneEffect.PAUSE) paused = true;
        if (project.settings.onDeath == DeathSceneEffect.STOP) later(1, this::stopScene);
        p.dead = true;
        Pos where = at(victim.serverLevel(), victim.position(), victim.getYRot(), 0);
        later(20, () -> {
            despawnDead(p.id);
            switch (p.death) {
                case REMOVE -> { project.bots.remove(p.id); brains.remove(p.id); }
                case RESPAWN -> respawns.put(p.id, clock + p.respawnDelayTicks);
                case RETURN_HOME -> respawns.put(p.id, clock + 1);
                case REMAIN_DEAD, RESET_WITH_SCENE -> {}
            }
            deathPlaces.put(p.id, p.death == DeathPolicy.RETURN_HOME ? p.home : where);
        });
    }
    private final Map<String, Pos> deathPlaces = new HashMap<>();
    private void tickRespawns() {
        for (var it = respawns.entrySet().iterator(); it.hasNext();) {
            var e = it.next();
            if (e.getValue() > clock) continue;
            it.remove();
            Profile p = project.bots.get(e.getKey());
            if (p == null) continue;
            p.dead = false;
            BotPlayer b = spawn(p, deathPlaces.getOrDefault(p.id, p.home));
            b.setHealth(b.getMaxHealth());
            Items_.restore(b, p.inventory);
        }
    }
    void onLeave(ServerPlayer p) {
        if (p instanceof BotPlayer || get() == null) return;
        stopCamera(p);
        if (freeCameras.containsKey(p.getUUID())) freeCamera(p);
        if (controlling.containsKey(p.getUUID())) { if (recorder.active()) stopRecording(); release(p); }
        markerViewers.remove(p.getUUID());
        boolean anyoneLeft = server.getPlayerList().getPlayers().stream().anyMatch(o -> o != p && !(o instanceof BotPlayer) && o.hasPermissions(2));
        if (anyoneLeft) return;
        switch (project.settings.onLeave) {
            case PAUSE -> paused = true;
            case KEEP -> {}
            case DESPAWN_TEMPORARY -> project.bots.values().stream().filter(x -> x.temporary).toList().forEach(this::delete);
            case RESET -> reset();
        }
        save();
    }
    private void enforceBounds() {
        Pos a = project.settings.boundsMin, z = project.settings.boundsMax;
        if (a == null || z == null) return;
        AABB box = new AABB(a.x, a.y, a.z, z.x + 1, z.y + 1, z.z + 1);
        for (var e : bots.entrySet()) {
            Profile p = project.bots.get(e.getKey());
            BotPlayer b = e.getValue();
            if (box.contains(b.position())) continue;
            if (p.outOfBounds == OutOfBounds.FREEZE) p.frozen = true;
            else if (p.outOfBounds == OutOfBounds.RETURN_HOME) b.teleportTo(level(p.home.dim), p.home.x, p.home.y, p.home.z, p.home.yaw, p.home.pitch);
        }
    }

    // ---- staged reactions ----

    void react(Profile p, String kind) {
        BotPlayer b = bots.get(p.id);
        if (b == null) return;
        Vec3 ahead = b.position().add(b.getLookAngle().multiply(1, 0, 1));
        switch (kind) {
            case "stagger", "push" -> { b.serverLevel().broadcastDamageEvent(b, b.damageSources().generic()); shove(b, ahead, kind.equals("push") ? 0.9 : 0.4); }
            case "stumble" -> { shove(b, b.position().add(b.position().subtract(ahead)), 0.3); crouch(b, 12); }
            case "fall" -> { b.holdPose = b.forcedPose = Pose.SWIMMING; b.serverLevel().broadcastDamageEvent(b, b.damageSources().generic()); }
            case "injured" -> { crouch(b, Integer.MAX_VALUE - clock); b.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0.05); }
            case "recover" -> { b.holdPose = b.forcedPose = null; b.sneakUntil = 0; b.setShiftKeyDown(false); applyBody(b, p); }
            case "disarm", "drop" -> production.disarm(p);
            case "nod" -> { for (int i = 0; i < 6; i++) { int k = i; later(1 + i * 4, () -> b.setXRot(k % 2 == 0 ? 25 : -5)); } }
            case "shake" -> { float y = b.getYHeadRot(); for (int i = 0; i < 6; i++) { int k = i; later(1 + i * 4, () -> b.setYHeadRot(y + (k % 2 == 0 ? 30 : -30))); } later(25, () -> b.setYHeadRot(y)); }
            case "bow" -> { crouch(b, 30); b.setXRot(45); later(30, () -> b.setXRot(0)); }
            case "point" -> b.swing(InteractionHand.MAIN_HAND, true);
            case "clap" -> { for (int i = 0; i < 4; i++) later(1 + i * 6, () -> { b.swing(InteractionHand.MAIN_HAND, true); b.swing(InteractionHand.OFF_HAND, true); }); }
            case "lie" -> b.holdPose = b.forcedPose = Pose.SLEEPING;
            case "shieldbreak" -> { b.stopUsingItem(); b.getCooldowns().addCooldown(net.minecraft.world.item.Items.SHIELD, 100); }
            case "kneel" -> crouch(b, Integer.MAX_VALUE - clock);
            case "stand" -> { b.sneakUntil = 0; b.setShiftKeyDown(false); b.holdPose = b.forcedPose = null; }
            case "jump" -> { if (b.onGround()) b.jumpFromGround(); }
            case "wave" -> { for (int i = 0; i < 4; i++) later(1 + i * 8, () -> b.swing(InteractionHand.MAIN_HAND, true)); }
            default -> throw new IllegalStateException("Unknown reaction " + kind);
        }
    }

    private void crouch(BotPlayer b, int ticks) {
        b.sneakUntil = clock + ticks;
        b.setShiftKeyDown(true);
        later(Math.min(ticks, 100_000), () -> { if (clock >= b.sneakUntil) b.setShiftKeyDown(false); });
    }
    /** Emotes and lines performed during a recording become part of that character's track. */
    void note(Profile p, String type, String data) {
        ServerPlayer who = directorOf(p.id);
        if (who == null) who = bots.get(p.id);
        if (who != null && recorder.recording(p.id)) recorder.event(who, type, data);
    }

    // ---- cameras and markers ----

    void playCamera(ServerPlayer viewer, String shot) {
        stopCamera(viewer);
        Camera.Shot s = project.cameras.get(shot);
        if (s == null) throw new IllegalStateException("No camera shot called " + shot);
        Cam c = new Cam();
        c.shot = shot; c.before = viewer.gameMode.getGameModeForPlayer();
        c.from = at(viewer.serverLevel(), viewer.position(), viewer.getYRot(), viewer.getXRot());
        c.stand = new ArmorStand(EntityType.ARMOR_STAND, viewer.serverLevel());
        c.stand.setInvisible(true); c.stand.setNoGravity(true); c.stand.setInvulnerable(true);
        if (!place(c, s)) throw new IllegalStateException("Shot " + shot + " has no keys or its target is missing");
        viewer.serverLevel().addFreshEntity(c.stand);
        viewer.setGameMode(GameType.SPECTATOR);
        cameras.put(viewer.getUUID(), c);
        later(2, () -> { if (cameras.get(viewer.getUUID()) == c) viewer.setCamera(c.stand); });
    }
    private boolean place(Cam c, Camera.Shot s) {
        ServerPlayer t = s.target == null ? null : server.getPlayerList().getPlayerByName(s.target);
        double[] at = s.at(c.tick, t == null ? null : new double[]{t.getX(), t.getEyeY(), t.getZ()});
        if (at == null) return false;
        c.stand.moveTo(at[0], at[1] - c.stand.getEyeHeight(), at[2], (float) at[3], (float) at[4]);
        c.stand.setYHeadRot((float) at[3]);
        return true;
    }
    void stopCamera(ServerPlayer viewer) {
        Cam c = cameras.remove(viewer.getUUID());
        if (c == null) return;
        viewer.setCamera(viewer);
        c.stand.discard();
        viewer.teleportTo(level(c.from.dim), c.from.x, c.from.y, c.from.z, c.from.yaw, c.from.pitch);
        viewer.setGameMode(c.before);
    }
    private void tickCameras() {
        for (var e : new ArrayList<>(cameras.entrySet())) {
            ServerPlayer v = server.getPlayerList().getPlayer(e.getKey());
            Cam c = e.getValue();
            Camera.Shot s = project.cameras.get(c.shot);
            if (v == null) continue;
            if (s == null || (c.tick > 2 && v.getCamera() != c.stand)) { stopCamera(v); continue; }
            c.tick++;
            place(c, s);
        }
    }
    private final Map<UUID, Cam> freeCameras = new HashMap<>();
    /** Spectator flight from here; toggling again returns you to where you were. */
    void freeCamera(ServerPlayer viewer) {
        Cam c = freeCameras.remove(viewer.getUUID());
        if (c == null) {
            stopCamera(viewer);
            c = new Cam();
            c.before = viewer.gameMode.getGameModeForPlayer();
            c.from = at(viewer.serverLevel(), viewer.position(), viewer.getYRot(), viewer.getXRot());
            freeCameras.put(viewer.getUUID(), c);
            viewer.setGameMode(GameType.SPECTATOR);
        } else {
            viewer.teleportTo(level(c.from.dim), c.from.x, c.from.y, c.from.z, c.from.yaw, c.from.pitch);
            viewer.setGameMode(c.before);
        }
    }
    void markers(ServerPlayer viewer, boolean on) {
        if (on) markerViewers.add(viewer.getUUID()); else markerViewers.remove(viewer.getUUID());
    }
    /** Particles only the director receives: track paths, start marks and camera keys. */
    private void drawMarkers() {
        for (UUID u : markerViewers) {
            ServerPlayer v = server.getPlayerList().getPlayer(u);
            if (v == null || cameras.containsKey(u)) continue;
            for (Profile p : project.bots.values()) {
                v.serverLevel().sendParticles(v, ParticleTypes.HAPPY_VILLAGER, false, p.home.x, p.home.y + 2.3, p.home.z, 1, 0, 0, 0, 0);
                Timeline.Track t = p.track == null ? null : project.tracks.get(p.track);
                if (t == null) continue;
                for (int i = 0; i < t.frames.size(); i += 8) {
                    Timeline.Frame f = t.frames.get(i);
                    v.serverLevel().sendParticles(v, ParticleTypes.END_ROD, false, f.x + t.dx, f.y + t.dy + 0.1, f.z + t.dz, 1, 0, 0, 0, 0);
                }
            }
            for (Camera.Shot s : project.cameras.values()) for (Camera.Key k : s.keys)
                v.serverLevel().sendParticles(v, ParticleTypes.FLAME, false, k.x, k.y, k.z, 1, 0, 0, 0, 0);
        }
    }
    String doing(Profile p) {
        return !p.present ? "absent" : p.dead ? "dead" : recorder.recording(p.id) ? "RECORDING"
            : p.frozen ? "frozen" : puppet(p) ? "playing " + p.track
            : p.active && (p.mode == Mode.NPC || p.autonomous) ? "autonomous" : "present, idle";
    }

    /** Lists places where a recorded path now runs into blocks. */
    List<String> rehearse() {
        List<String> warnings = new ArrayList<>();
        for (Profile p : project.bots.values()) {
            Timeline.Track t = p.track == null ? null : project.tracks.get(p.track);
            if (t == null) continue;
            ServerLevel level = level(t.dim);
            for (int tick = t.offset; tick < t.offset + t.duration(); tick += 5) {
                Timeline.Frame f = t.sample(tick);
                if (f == null) continue;
                AABB box = new AABB(f.x - 0.25, f.y + 0.1, f.z - 0.25, f.x + 0.25, f.y + 1.4, f.z + 0.25);
                if (!level.noCollision(box)) {
                    warnings.add(String.format("%s is blocked at %.0f %.0f %.0f (%.1fs)", p.name, f.x, f.y, f.z, tick / 20.0));
                    break;
                }
            }
        }
        for (Profile p : project.bots.values()) {
            BotPlayer b = bots.get(p.id);
            if (b == null || p.order == null || p.order.type != OrderType.MOVE || p.order.pos == null) continue;
            ServerLevel level = b.serverLevel();
            BlockPos s = b.blockPosition(), g = BlockPos.containing(p.order.pos.x, p.order.pos.y, p.order.pos.z);
            if (!s.equals(g) && PathFinder.find((x, y, z) -> Brain.canStand(level, x, y, z), new PathFinder.Cell(s.getX(), s.getY(), s.getZ()),
                    new PathFinder.Cell(g.getX(), g.getY(), g.getZ()), 4000).isEmpty())
                warnings.add(p.name + " cannot reach their mark");
        }
        return warnings;
    }

    static void say(ServerPlayer p, String text) { p.sendSystemMessage(Component.literal(text)); }
    void broadcast(String text) { server.getPlayerList().broadcastSystemMessage(Component.literal(text), false); }
}
