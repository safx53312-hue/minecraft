package dev.stagecraft.mixin;

import dev.stagecraft.mod.Stage;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
public abstract class PacketListenerMixin {
    @Shadow public ServerPlayer player;

    @Inject(method = "handleAnimate", at = @At("HEAD"))
    private void stagecraft$swing(ServerboundSwingPacket packet, CallbackInfo ci) {
        // HEAD also runs on the network thread; only act on the server thread.
        if (player.getServer().isSameThread()) Stage.onSwing(player, packet.getHand());
    }

    /** Sneak + swap-hands stops a recording. Follows whatever key the client has bound to swap-hands. */
    @Inject(method = "handlePlayerAction", at = @At("HEAD"), cancellable = true)
    private void stagecraft$action(ServerboundPlayerActionPacket packet, CallbackInfo ci) {
        if (player.getServer().isSameThread() && Stage.onAction(player, packet.getAction())) ci.cancel();
    }
}
