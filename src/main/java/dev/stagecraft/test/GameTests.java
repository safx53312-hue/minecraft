package dev.stagecraft.test;

import dev.stagecraft.mod.Stage;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** Runs on a real server in CI. Only active when the game test system is enabled. */
public final class GameTests implements FabricGameTest {
    private static void run(GameTestHelper h, String command) {
        var server = h.getLevel().getServer();
        Vec3 at = h.absoluteVec(new Vec3(2.5, 2, 2.5));
        try {
            server.getCommands().getDispatcher().execute(command,
                server.createCommandSourceStack().withLevel(h.getLevel()).withPosition(at));
        } catch (Exception e) {
            h.fail("Command failed: " + command + " : " + e.getMessage());
        }
    }
    private static ServerPlayer bot(GameTestHelper h, String name) {
        ServerPlayer p = h.getLevel().getServer().getPlayerList().getPlayerByName(name);
        if (p == null) h.fail("No player " + name);
        return p;
    }
    private static void floor(GameTestHelper h) {
        for (int x = 0; x < 8; x++) for (int z = 0; z < 8; z++)
            h.setBlock(new BlockPos(x, 1, z), net.minecraft.world.level.block.Blocks.STONE);
    }

    @GameTest(template = EMPTY_STRUCTURE, batch = "spawn", timeoutTicks = 100)
    public void spawnedCharacterIsARealPlayer(GameTestHelper h) {
        floor(h);
        run(h, "stage spawn Solo");
        ServerPlayer p = bot(h, "Solo");
        h.runAfterDelay(20, () -> {
            h.assertTrue(p.isAlive(), "alive");
            h.assertTrue(h.getLevel().players().contains(p), "in the level player list");
            run(h, "data get entity Solo Health");
            run(h, "tp Solo ~ ~ ~1");
            run(h, "stage remove Solo");
            h.assertTrue(h.getLevel().getServer().getPlayerList().getPlayerByName("Solo") == null, "removed");
            h.succeed();
        });
    }
}
