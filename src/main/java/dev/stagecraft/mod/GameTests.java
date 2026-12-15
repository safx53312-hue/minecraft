package dev.stagecraft.mod;

import dev.stagecraft.core.Model.*;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.ServerOpListEntry;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.List;

/**
 * Runs on a real server in CI (only when the game test system is enabled).
 * Every test is its own batch so they run one after another on the shared stage.
 */
public final class GameTests implements FabricGameTest {
    // ---- helpers ----
    private static String exec(GameTestHelper h, CommandSourceStack source, String command, boolean mustWork) {
        List<String> said = new ArrayList<>();
        CommandSource out = new CommandSource() {
            public void sendSystemMessage(Component c) { said.add(c.getString()); }
            public boolean acceptsSuccess() { return true; }
            public boolean acceptsFailure() { return true; }
            public boolean shouldInformAdmins() { return false; }
        };
        int result = 0;
        try {
            result = h.getLevel().getServer().getCommands().getDispatcher().execute(command, source.withSource(out));
        } catch (Exception e) {
            said.add(String.valueOf(e.getMessage()));
        }
        String text = String.join(" ", said);
        if (mustWork && result == 0) h.fail("Command failed: " + command + " : " + text);
        return text;
    }
    private static CommandSourceStack console(GameTestHelper h, double x, double z) {
        return h.getLevel().getServer().createCommandSourceStack().withLevel(h.getLevel()).withPosition(h.absoluteVec(new Vec3(x, 2, z)));
    }
    private static String run(GameTestHelper h, String command) { return exec(h, console(h, 2.5, 2.5), command, true); }
    private static String as(GameTestHelper h, ServerPlayer p, String command) {
        return exec(h, p.createCommandSourceStack().withPermission(4), command, true);
    }
    private static Stage stage() { return Stage.get(); }
    private static ServerPlayer bot(GameTestHelper h, String name) {
        ServerPlayer p = h.getLevel().getServer().getPlayerList().getPlayerByName(name);
        if (p == null) h.fail("No player " + name);
        return p;
    }
    /** Empty stage, default settings, flat stone floor. */
    private static void fresh(GameTestHelper h) {
        Stage s = stage();
        s.stopRecording();
        s.playing = false; s.paused = false; s.countdown = -1;
        for (Profile p : new ArrayList<>(s.project.bots.values())) s.delete(p);
        s.project = new Project();
        s.reset();
        for (int x = -1; x < 16; x++) for (int z = -1; z < 16; z++) {
            h.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
            for (int y = 2; y < 6; y++) h.setBlock(new BlockPos(x, y, z), Blocks.AIR);
        }
    }
    private static ServerPlayer director(GameTestHelper h) {
        ServerPlayer d = h.makeMockServerPlayerInLevel();
        var list = h.getLevel().getServer().getPlayerList();
        list.getOps().add(new ServerOpListEntry(d.getGameProfile(), 4, false));
        d.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        place(h, d, 2.5, 2.5);
        return d;
    }
    private static void place(GameTestHelper h, ServerPlayer p, double x, double z) {
        Vec3 v = h.absoluteVec(new Vec3(x, 2, z));
        p.teleportTo(h.getLevel(), v.x, v.y, v.z, 0, 0);
    }
    private static double relX(GameTestHelper h, ServerPlayer p) { return p.getX() - h.absoluteVec(Vec3.ZERO).x; }
    private static void leave(GameTestHelper h, ServerPlayer d) {
        stage().release(d);
        h.getLevel().getServer().getPlayerList().getOps().remove(d.getGameProfile());
        h.getLevel().getServer().getPlayerList().remove(d);
    }

    // ---- workflows 1 and 2 ----
    @GameTest(template = EMPTY_STRUCTURE, batch = "a_egg", timeoutTicks = 100)
    public void eggSpawnsAnIdleRealPlayer(GameTestHelper h) {
        fresh(h);
        ServerPlayer d = director(h);
        ItemStack egg = new ItemStack(ActorEggItem.EGG);
        d.setItemInHand(InteractionHand.MAIN_HAND, egg);
        BlockPos floor = h.absolutePos(new BlockPos(5, 1, 5));
        d.gameMode.useItemOn(d, h.getLevel(), egg, InteractionHand.MAIN_HAND,
            new BlockHitResult(Vec3.atCenterOf(floor).add(0, 0.5, 0), Direction.UP, floor, false));
        h.assertTrue(stage().project.bots.size() == 1, "egg made one character");
        Profile p = stage().project.bots.values().iterator().next();
        ServerPlayer b = bot(h, p.name);
        Vec3 start = b.position();
        h.runAfterDelay(40, () -> {
            h.assertTrue(!p.active && b.position().distanceTo(start) < 0.5, "idle until started");
            h.assertTrue(h.getLevel().players().contains(b), "in the level player list");
            h.assertTrue(h.getLevel().getServer().getPlayerList().getPlayers().contains(b), "in the tab list");
            run(h, "data get entity " + p.name + " Health");
            run(h, "tp @a[name=" + p.name + "] ~ ~ ~1");
            run(h, "stage remove " + p.name);
            leave(h, d);
            h.succeed();
        });
    }

    // ---- workflows 3, 7, 8, 9 ----
    @GameTest(template = EMPTY_STRUCTURE, batch = "b_battle", timeoutTicks = 700)
    public void factionsFightAfterStart(GameTestHelper h) {
        fresh(h);
        h.getLevel().getServer().setPvpAllowed(true);
        exec(h, console(h, 2.5, 2.5), "stage spawn Red 3", true);
        exec(h, console(h, 2.5, 10.5), "stage spawn Blue 3", true);
        run(h, "stage set Red* faction red");
        run(h, "stage set Blue* faction blue");
        run(h, "stage group red set enemy blue");
        run(h, "stage group blue set enemy red");
        run(h, "stage group red set leader Red1");
        run(h, "stage group red set formation WEDGE");
        run(h, "stage set all tag +attack-enemy-team");
        run(h, "stage set all difficulty EXPERT");
        run(h, "stage set all temperament AGGRESSIVE");
        run(h, "stage set Red1 target Blue1");
        exec(h, console(h, 2.5, 2.5), "stage cue open TIME 1 : setblock " + abs(h, 14, 2, 14) + " minecraft:gold_block", true);
        run(h, "stage phase name 1 battle");
        run(h, "start");
        h.assertTrue(!stage().playing, "countdown first");
        h.runAfterDelay(40, () -> h.assertTrue(!stage().playing, "still counting"));
        h.runAfterDelay(400, () -> {
            h.assertTrue(stage().playing, "playing");
            h.assertTrue(!stage().recorder.active(), "/start does not record");
            h.assertBlockPresent(Blocks.GOLD_BLOCK, new BlockPos(14, 2, 14));
            boolean hurt = stage().bots().stream().anyMatch(b -> b.getHealth() < b.getMaxHealth() || b.isDeadOrDying())
                || stage().bots().size() < 6;
            if (!hurt) for (BotPlayer b : stage().bots())
                Stage.LOG.info("PERF debug {} at {} hp {} state {}", b.getGameProfile().getName(), b.position().subtract(h.absoluteVec(Vec3.ZERO)),
                    b.getHealth(), stage().doing(stage().project.bots.get(b.profileId)));
            h.assertTrue(hurt, "somebody got hurt");
            run(h, "stage call hold faction:red");
            run(h, "stage order faction:blue RETREAT");
            run(h, "stage phase next");
            run(h, "stage status");
            run(h, "stage reset");
            h.assertTrue(stage().bots().size() == 6, "everyone is back");
            h.assertTrue(stage().bots().stream().allMatch(b -> b.getHealth() == b.getMaxHealth()), "healed");
            h.succeed();
        });
    }
    private static String abs(GameTestHelper h, int x, int y, int z) {
        BlockPos p = h.absolutePos(new BlockPos(x, y, z));
        return p.getX() + " " + p.getY() + " " + p.getZ();
    }

    // ---- workflows 4, 5, 6, 10 ----
    @GameTest(template = EMPTY_STRUCTURE, batch = "c_record", timeoutTicks = 900)
    public void recordStopWithShiftSwapAndReplay(GameTestHelper h) {
        fresh(h);
        ServerPlayer d = director(h);
        exec(h, console(h, 2.5, 4.5), "stage spawn Hero", true);
        exec(h, console(h, 2.5, 8.5), "stage spawn Rival", true);
        run(h, "stage set Hero mode ACTOR");
        run(h, "stage set Rival mode ACTOR");
        Profile hero = stage().project.bot("Hero"), rival = stage().project.bot("Rival");

        as(h, d, "stage record start Hero");
        h.assertTrue(stage().recorder.active(), "recording");
        h.assertTrue(stage().directorOf(hero.id) == d, "director controls the Actor");
        for (int i = 1; i <= 30; i++) {
            int k = i;
            h.runAfterDelay(i, () -> place(h, d, 2.5 + k * 0.2, 4.5));
        }
        h.runAfterDelay(10, () -> { d.getInventory().setItem(0, new ItemStack(Items.IRON_SWORD)); d.getInventory().selected = 0; });
        h.runAfterDelay(15, () -> as(h, d, "stage gesture me wave"));
        h.runAfterDelay(20, () -> as(h, d, "stage say me For the gate!"));
        h.runAfterDelay(45, () -> {
            d.setShiftKeyDown(true);
            boolean swallowed = Stage.onAction(d, ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND);
            h.assertTrue(swallowed && !stage().recorder.active(), "shift + swap stops the recording");
            d.setShiftKeyDown(false);
            h.assertTrue(!Stage.onAction(d, ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND), "normal swapping untouched");
            stage().release(d);
            h.assertTrue(d.getInventory().getItem(0).isEmpty(), "director got own inventory back");
            var track = stage().project.tracks.get(hero.track);
            h.assertTrue(track != null && track.duration() >= 40, "track saved");
            h.assertTrue(track.events.stream().anyMatch(e -> e.type.equals("equip")), "inventory recorded");
            h.assertTrue(track.events.stream().anyMatch(e -> e.type.equals("gesture")), "gesture recorded");
            h.assertTrue(track.events.stream().anyMatch(e -> e.type.equals("say")), "line recorded");

            // timeline editing commands used by the screen
            String t = hero.track;
            run(h, "stage track copy " + t + " spare");
            run(h, "stage track rotkey spare 5 45 0");
            run(h, "stage track posekey spare 8 crouch");
            run(h, "stage track movekey spare 8 12");
            run(h, "stage track copykey spare 12 20");
            run(h, "stage track delkey spare 20");
            run(h, "stage track speed spare 1.5");
            run(h, "stage track trim spare 2 30");
            run(h, "stage track offset spare 10");
            run(h, "stage undo");
            run(h, "stage redo");
            run(h, "stage track delete spare");
            run(h, "stage clip save walk " + t);
            run(h, "stage rehearse");

            // record the second Actor while the first one's track plays
            run(h, "stage reset");
            h.assertTrue(Math.abs(relX(h, bot(h, "Hero")) - 2.5) < 0.6, "reset to start");
            as(h, d, "stage record start Rival");
        });
        h.runAfterDelay(80, () -> {
            h.assertTrue(relX(h, bot(h, "Hero")) > 5, "first Actor replays while the second records, x=" + relX(h, bot(h, "Hero")));
            h.assertTrue(bot(h, "Hero").getInventory().contains(new ItemStack(Items.IRON_SWORD)), "replayed inventory");
            as(h, d, "stage record stop");
            stage().release(d);
            h.assertTrue(rival.track != null && hero.track != null && !rival.track.equals(hero.track), "two tracks");
            run(h, "stage set all mood ANGRY");
            run(h, "stage take save take1 good fight");
            run(h, "stage reset");
            run(h, "start");
        });
        h.runAfterDelay(200, () -> {
            h.assertTrue(stage().playing, "playing both");
            h.assertTrue(relX(h, bot(h, "Hero")) > 7, "same end point on a retake, x=" + relX(h, bot(h, "Hero")));
            run(h, "stage set Hero mood AFRAID");
            run(h, "stage reset");
            h.assertTrue(stage().project.bot("Hero").mood != Mood.AFRAID, "reset restores mood");
            run(h, "stage take load take1");
            h.assertTrue(stage().project.tracks.size() == 2 && stage().project.bot("Rival") != null, "take reloaded");
            run(h, "stage seek 1");
            run(h, "stage stop");
            leave(h, d);
            h.succeed();
        });
    }

    // ---- direction tools and safety ----
    @GameTest(template = EMPTY_STRUCTURE, batch = "d_direction", timeoutTicks = 500)
    public void cuesScriptsZonesAndSafety(GameTestHelper h) {
        fresh(h);
        exec(h, console(h, 2.5, 2.5), "stage spawn Ann", true);
        exec(h, console(h, 4.5, 2.5), "stage spawn Ben", true);
        exec(h, console(h, 8.5, 8.5), "stage mark set gate", false);
        run(h, "stage script s at 1 : setblock " + abs(h, 12, 2, 12) + " minecraft:emerald_block");
        run(h, "stage script s assign Ann");
        run(h, "stage set Ann mode ACTOR");
        run(h, "stage set Ann active on");
        exec(h, console(h, 10.5, 2.5), "stage zone create camp 4 CHEER", true);
        run(h, "stage zone camp assign Ben");
        run(h, "stage config blockdamage off");
        run(h, "stage config death REMAIN_DEAD");
        h.setBlock(new BlockPos(6, 2, 12), Blocks.DIRT);
        run(h, "start");
        h.runAfterDelay(100, () -> {
            h.assertBlockPresent(Blocks.EMERALD_BLOCK, new BlockPos(12, 2, 12));
            run(h, "stage combo list");
            run(h, "stage combo play exchange Ann Ben");
            run(h, "stage gesture Ben bow");
            run(h, "stage gesture Ben lie");
            run(h, "stage gesture Ben stand");
            run(h, "stage mood all CELEBRATORY 1 2");
            run(h, "stage slowmo 10 1");
            run(h, "stage slowmo off");
            run(h, "summon minecraft:tnt " + abs(h, 7, 2, 12) + " {fuse:5}");
        });
        h.runAfterDelay(140, () -> {
            h.assertBlockPresent(Blocks.DIRT, new BlockPos(6, 2, 12));
            run(h, "stage cleanup");
            run(h, "stage continuity");
            run(h, "stage stop");
            h.succeed();
        });
    }

    // ---- PNG skins ----
    @GameTest(template = EMPTY_STRUCTURE, batch = "d2_skin", timeoutTicks = 100)
    public void pngSkinsAreSavedValidatedAndRemembered(GameTestHelper h) throws java.io.IOException {
        fresh(h);
        run(h, "stage spawn Skinny");
        var img = new java.awt.image.BufferedImage(64, 64, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        var out = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(img, "png", out);
        Skins.save("tester", out.toByteArray());
        var wrong = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(64, 32, java.awt.image.BufferedImage.TYPE_INT_ARGB), "png", wrong);
        boolean refused = false;
        try { Skins.save("bad", wrong.toByteArray()); } catch (IllegalArgumentException e) { refused = e.getMessage().contains("64x64"); }
        h.assertTrue(refused && !Skins.exists("bad"), "wrong size refused");
        h.assertTrue(exec(h, console(h, 2.5, 2.5), "stage set Skinny skin file:nothere", false).contains("No skin PNG"), "missing file explained");
        run(h, "stage set Skinny skin file:tester");
        h.assertTrue("file:tester".equals(stage().project.bot("Skinny").skin), "skin set");
        h.assertTrue(run(h, "stage skins").contains("tester"), "listed");
        stage().despawn(stage().project.bot("Skinny").id);
        stage().spawn(stage().project.bot("Skinny"), stage().project.bot("Skinny").home);
        h.assertTrue("file:tester".equals(stage().project.bot("Skinny").skin), "kept across respawn");
        run(h, "stage set Skinny skin none");
        h.assertTrue(stage().project.bot("Skinny").skin == null, "back to normal");
        h.succeed();
    }

    // ---- the example scenes in the docs must run ----
    private static void example(GameTestHelper h, String name) {
        try (var in = GameTests.class.getResourceAsStream("/data/stagecraft/examples/" + name + ".txt")) {
            h.assertTrue(in != null, "example " + name + " is in the jar");
            for (String line : new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).split("\\R"))
                if (!line.isBlank() && !line.startsWith("#")) run(h, line.trim());
        } catch (java.io.IOException e) {
            h.fail(e.toString());
        }
    }
    @GameTest(template = EMPTY_STRUCTURE, batch = "e_example_duel", timeoutTicks = 500)
    public void duelExampleRuns(GameTestHelper h) {
        fresh(h);
        example(h, "duel");
        h.runAfterDelay(380, () -> {
            h.assertTrue(stage().bots().size() == 2, "both alive after a cinematic duel");
            run(h, "stage stop");
            h.succeed();
        });
    }
    @GameTest(template = EMPTY_STRUCTURE, batch = "f_example_battle", timeoutTicks = 1200)
    public void battleExampleRuns(GameTestHelper h) {
        fresh(h);
        h.getLevel().getServer().setPvpAllowed(true);
        example(h, "gate-battle");
        h.runAfterDelay(900, () -> {
            run(h, "stage status");
            run(h, "stage reset");
            h.assertTrue(stage().bots().size() == 16, "all sixteen return");
            h.succeed();
        });
    }

    // ---- several at once, death rules, leaving, saving (workflows 6 and 11) ----
    @GameTest(template = EMPTY_STRUCTURE, batch = "g_multi", timeoutTicks = 900)
    public void recordManyAtOnceThenDeathLeaveAndSave(GameTestHelper h) {
        fresh(h);
        var server = h.getLevel().getServer();
        server.setPvpAllowed(true);
        ServerPlayer d = director(h);
        run(h, "stage spawn F 50");
        run(h, "stage set F* tag +attack-enemy-team");
        for (int i = 1; i <= 50; i++) run(h, "stage set F" + i + " faction " + (i % 2 == 0 ? "a" : "b"));
        run(h, "stage group a set enemy b");
        run(h, "stage config cinematic on");
        as(h, d, "stage record start F*");
        h.runAfterDelay(150, () -> {
            Stage.LOG.info("PERF recording 50 fighting characters: {} ms per server tick",
                String.format("%.2f", server.getAverageTickTimeNanos() / 1_000_000.0));
            as(h, d, "stage record stop");
            h.assertTrue(stage().project.tracks.size() == 50, "fifty synchronized tracks");
            h.assertTrue(stage().project.tracks.values().stream().map(t -> t.frames.size()).distinct().count() == 1, "same length");
            run(h, "stage reset");
            run(h, "start");
        });
        h.runAfterDelay(340, () -> {
            Stage.LOG.info("PERF playing back 50 tracks: {} ms per server tick",
                String.format("%.2f", server.getAverageTickTimeNanos() / 1_000_000.0));
            var saved = stage().store;
            stage().save();
            Project loaded = saved.loadProject();
            h.assertTrue(loaded.bots.size() == 50 && loaded.tracks.size() == 50, "saved and readable");
            run(h, "stage stop");
            run(h, "stage set F1 death RESPAWN");
            run(h, "stage set F1 respawndelay 2");
            run(h, "stage set F2 death REMOVE");
            run(h, "stage setstart");
            run(h, "kill F1");
            run(h, "kill F2");
        });
        h.runAfterDelay(365, () ->
            h.assertTrue(h.getLevel().getServer().getPlayerList().getPlayerByName("F1") == null, "F1 really died"));
        h.runAfterDelay(440, () -> {
            h.assertTrue(stage().project.bot("F1") != null && !stage().project.bot("F1").dead, "F1 respawned");
            h.assertTrue(stage().project.bot("F2") == null, "F2 removed");
            run(h, "stage reset");
            h.assertTrue(stage().project.bot("F2") != null, "reset brings F2 back");
            run(h, "stage config onleave PAUSE");
            run(h, "start");
        });
        h.runAfterDelay(520, () -> {
            h.getLevel().getServer().getPlayerList().getOps().remove(d.getGameProfile());
            stage().onLeave(d); // a mock connection never fires the disconnect event itself
            h.getLevel().getServer().getPlayerList().remove(d);
            h.assertTrue(stage().paused, "leaving pauses the scene");
            run(h, "stage stop");
            h.succeed();
        });
    }

    // ---- mass spawning (section 20) ----
    @GameTest(template = EMPTY_STRUCTURE, batch = "z_mass", timeoutTicks = 3000)
    public void massSpawningAndTickCost(GameTestHelper h) {
        fresh(h);
        var server = h.getLevel().getServer();
        int[] sizes = {10, 50, 100, 200};
        int step = 0;
        for (int size : sizes) {
            int at = step++ * 260 + 1;
            h.runAfterDelay(at, () -> {
                run(h, "stage stop");
                for (Profile p : new ArrayList<>(stage().project.bots.values())) stage().delete(p);
                long before = System.nanoTime();
                run(h, "stage spawn M " + size);
                Stage.LOG.info("PERF spawn {} characters: {} ms", size, (System.nanoTime() - before) / 1_000_000);
                h.assertTrue(stage().bots().size() == size, "all " + size + " spawned");
                run(h, "stage set M* faction mob");
                run(h, "stage set M* tag +attack-enemy-team");
                run(h, "stage order faction:mob WANDER");
                run(h, "start");
            });
            h.runAfterDelay(at + 200, () -> {
                Stage.LOG.info("PERF {} active characters: {} ms per server tick; screen data {} chars", size,
                    String.format("%.2f", server.getAverageTickTimeNanos() / 1_000_000.0), Sync.json(stage(), "").length());
            });
        }
        h.runAfterDelay(step * 260 + 20, () -> {
            String refused = exec(h, console(h, 2.5, 2.5), "stage spawn Extra 5", false);
            h.assertTrue(refused.contains("Nothing spawned"), "over-limit message: " + refused);
            for (Profile p : new ArrayList<>(stage().project.bots.values())) stage().delete(p);
            h.succeed();
        });
    }
}
