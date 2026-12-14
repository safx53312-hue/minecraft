package dev.stagecraft.mixin;

import dev.stagecraft.mod.Stage;
import net.minecraft.world.level.Explosion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** With block damage off, explosions in a playing scene still hurt and make noise but break nothing. */
@Mixin(Explosion.class)
public abstract class ExplosionMixin {
    @Inject(method = "finalizeExplosion", at = @At("HEAD"))
    private void stagecraft$keepBlocks(boolean particles, CallbackInfo ci) {
        if (Stage.protectBlocks()) ((Explosion) (Object) this).clearToBlow();
    }
}
