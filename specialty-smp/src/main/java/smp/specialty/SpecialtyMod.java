package smp.specialty;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.fabricmc.fabric.api.event.player.*;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class SpecialtyMod implements ModInitializer {
    public static final Logger LOG = LoggerFactory.getLogger("specialtysmp");
    public static State state;
    public static MinecraftServer server;
    public static final Rules RULES = new Rules();

    @Override
    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(s -> { server = s; state = State.load(s); });
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> state.save(s));
        ServerTickEvents.END_SERVER_TICK.register(Abilities::tick);
        CommandRegistrationCallback.EVENT.register((d, access, env) -> Commands.register(d));

        ServerPlayConnectionEvents.JOIN.register((handler, sender, s) -> Kit.onJoin(handler.player));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, s) -> Combat.onLogout(handler.player));

        AttackEntityCallback.EVENT.register(Combat::onSwingAtEntity);
        ServerLivingEntityEvents.ALLOW_DAMAGE.register(Combat::allowDamage);
        ServerLivingEntityEvents.AFTER_DAMAGE.register(Combat::afterDamage);
        ServerLivingEntityEvents.ALLOW_DEATH.register(Relics::beforeDeath);
        ServerLivingEntityEvents.AFTER_DEATH.register(Combat::afterDeath);
        ServerPlayerEvents.AFTER_RESPAWN.register((oldP, newP, alive) -> Relics.afterRespawn(newP));

        UseItemCallback.EVENT.register(Abilities::onUseItem);
        UseBlockCallback.EVENT.register(Abilities::onUseBlock);
        ServerEntityEvents.ENTITY_LOAD.register(Abilities::onEntityLoad);
    }
}
