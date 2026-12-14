package dev.stagecraft.mod;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.Vec3;

/** The dedicated spawn egg. New characters are idle until a scene starts. */
public final class ActorEggItem extends Item {
    public static final ActorEggItem EGG = new ActorEggItem(new Item.Properties());
    public ActorEggItem(Item.Properties properties) { super(properties); }

    static void register() {
        Registry.register(BuiltInRegistries.ITEM, ResourceLocation.fromNamespaceAndPath("stagecraft", "actor_egg"), EGG);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        if (!(context.getPlayer() instanceof ServerPlayer sp)) return InteractionResult.SUCCESS;
        Stage stage = Stage.get();
        if (stage == null) return InteractionResult.FAIL;
        if (!sp.hasPermissions(2)) { Stage.say(sp, "You need operator permission to spawn actors."); return InteractionResult.FAIL; }
        BlockPos at = context.getClickedPos().relative(context.getClickedFace());
        try {
            var p = stage.newProfile(stage.freeName("Actor"), Stage.at(sp.serverLevel(), Vec3.atBottomCenterOf(at), sp.getYRot() + 180, 0));
            stage.add(p);
            stage.save();
            Stage.say(sp, "Spawned " + p.name + " (idle). Sneak + right-click it to set it up.");
        } catch (IllegalStateException e) { Stage.say(sp, e.getMessage()); }
        return InteractionResult.CONSUME;
    }
}
