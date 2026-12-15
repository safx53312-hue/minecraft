package dev.stagecraft.mod;

import com.mojang.authlib.GameProfile;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Pose;

/** A real ServerPlayer (tab list, selectors, combat) with no client behind it. */
public final class BotPlayer extends ServerPlayer {
    public final String profileId;
    public Pose forcedPose;
    /** A staged reaction holding a pose or crouch over whatever the track says. */
    Pose holdPose;
    int sneakUntil;

    public BotPlayer(MinecraftServer server, ServerLevel level, GameProfile game, String profileId) {
        super(server, level, game, ClientInformation.createDefault());
        this.profileId = profileId;
        // show all outer skin layers
        this.entityData.set(DATA_PLAYER_MODE_CUSTOMISATION, (byte) 0x7f);
    }

    @Override
    public void tick() {
        if (getServer().getTickCount() % 10 == 0) {
            connection.resetPosition();
            serverLevel().getChunkSource().move(this);
        }
        Stage stage = Stage.get();
        if (stage != null) stage.beforeBotTick(this);
        super.tick();
        doTick(); // normally driven by packets from a client
    }

    @Override
    protected void updatePlayerPose() {
        if (forcedPose != null) setPose(forcedPose); else super.updatePlayerPose();
    }
}
