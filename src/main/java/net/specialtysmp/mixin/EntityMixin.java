package net.specialtysmp.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.Portal;
import net.specialtysmp.Manager;
import net.specialtysmp.Perks;
import net.specialtysmp.SmpConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Stops players from entering a Nether portal while the PvP grace period is running. */
@Mixin(Entity.class)
public abstract class EntityMixin {
	@Inject(method = "setAsInsidePortal", at = @At("HEAD"), cancellable = true)
	private void specialtysmp$noNetherInGrace(Portal portal, BlockPos pos, CallbackInfo ci) {
		if (portal instanceof NetherPortalBlock && (Object) this instanceof ServerPlayer sp
			&& SmpConfig.get().lockNetherDuringGrace && Manager.inGrace()) {
			Perks.notice(sp, "The Nether is closed during the PvP grace period (" + Manager.fmt(net.specialtysmp.DataStore.graceRemainingMs) + " left).");
			ci.cancel();
		}
	}
}
