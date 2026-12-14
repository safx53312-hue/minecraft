package dev.stagecraft.mixin;

import dev.stagecraft.mod.Stage;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Hides a controlled Actor from its director, and the director from everyone else. */
@Mixin(ServerPlayer.class)
public abstract class ServerPlayerMixin {
    @Inject(method = "broadcastToPlayer", at = @At("HEAD"), cancellable = true)
    private void stagecraft$hide(ServerPlayer viewer, CallbackInfoReturnable<Boolean> cir) {
        if (Stage.hidden((ServerPlayer) (Object) this, viewer)) cir.setReturnValue(false);
    }
}
