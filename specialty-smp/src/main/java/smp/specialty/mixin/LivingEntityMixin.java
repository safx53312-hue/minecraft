package smp.specialty.mixin;

import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import smp.specialty.Abilities;
import smp.specialty.Combat;

@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {
    @ModifyVariable(method = "damage(Lnet/minecraft/server/world/ServerWorld;Lnet/minecraft/entity/damage/DamageSource;F)Z",
            at = @At("HEAD"), argsOnly = true)
    private float specialty$modify(float amount, ServerWorld world, DamageSource source) {
        return Combat.modifyDamage((LivingEntity) (Object) this, source, amount);
    }

    @Inject(method = "damage(Lnet/minecraft/server/world/ServerWorld;Lnet/minecraft/entity/damage/DamageSource;F)Z",
            at = @At("RETURN"))
    private void specialty$after(ServerWorld world, DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        LivingEntity self = (LivingEntity) (Object) this;
        Combat.clearArmorIgnore(self);
        if (cir.getReturnValue() && source.getAttacker() instanceof ServerPlayerEntity a && a != self
                && !Combat.inGrace() && Abilities.isWitherShot(a, source.getSource())) {
            Abilities.onWitherArrowHit(a, self);
        }
    }
}
