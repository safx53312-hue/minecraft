package smp.specialty.mixin;

import net.minecraft.network.packet.c2s.play.HandSwingC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.server.network.ServerPlayNetworkHandler;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import smp.specialty.Abilities;

@Mixin(ServerPlayNetworkHandler.class)
public abstract class NetworkHandlerMixin {
    @Shadow public ServerPlayerEntity player;

    // Packet handlers run once on the network thread and again on the server thread.
    private boolean specialty$onServerThread() {
        return ((ServerWorld) player.getEntityWorld()).getServer().isOnThread();
    }

    @Inject(method = "onPlayerAction", at = @At("HEAD"), cancellable = true)
    private void specialty$swap(PlayerActionC2SPacket packet, CallbackInfo ci) {
        if (!specialty$onServerThread()) return;
        if (packet.getAction() == PlayerActionC2SPacket.Action.SWAP_ITEM_WITH_OFFHAND && player.isSneaking()
                && Abilities.onSneakSwap(player)) {
            ci.cancel();
        }
    }

    @Inject(method = "onHandSwing", at = @At("HEAD"))
    private void specialty$swing(HandSwingC2SPacket packet, CallbackInfo ci) {
        if (specialty$onServerThread()) Abilities.onSwingHand(player);
    }
}
