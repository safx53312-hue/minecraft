package net.specialtysmp.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.specialtysmp.Perks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Lets perks change the damage amount before vanilla applies armor and enchantments. */
@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {
	@ModifyVariable(method = "hurtServer", at = @At("HEAD"), argsOnly = true)
	private float specialtysmp$modifyDamage(float amount, ServerLevel level, DamageSource source) {
		return Perks.modifyDamage((LivingEntity) (Object) this, level, source, amount);
	}
}
