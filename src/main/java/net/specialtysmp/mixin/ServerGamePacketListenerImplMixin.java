package net.specialtysmp.mixin;

import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.specialtysmp.Perks;
import net.specialtysmp.SpecialtySMP;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Detects left-clicks so "crouch + left-click" can trigger ultimates, even in the air. */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplMixin {
	@Shadow
	public ServerPlayer player;

	@Inject(method = "handleAnimate", at = @At("HEAD"))
	private void specialtysmp$onSwing(ServerboundSwingPacket packet, CallbackInfo ci) {
		MinecraftServer server = SpecialtySMP.server;
		if (server == null || !server.isSameThread()) return; // ignore the network-thread pass
		Perks.onSwing(this.player, packet.getHand());
	}

	/**
	 * A spear's left-click "jab" is sent as a STAB player action rather than a plain swing, so it has to be
	 * listened for separately. (Matched by name so this still compiles if the enum constant moves.)
	 */
	@Inject(method = "handlePlayerAction", at = @At("HEAD"))
	private void specialtysmp$onStab(ServerboundPlayerActionPacket packet, CallbackInfo ci) {
		MinecraftServer server = SpecialtySMP.server;
		if (server == null || !server.isSameThread()) return;
		if (!"STAB".equals(packet.getAction().name())) return;
		Perks.onSwing(this.player, InteractionHand.MAIN_HAND);
		Perks.onSpearJab(this.player);
	}
}
