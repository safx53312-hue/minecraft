package smp.specialty;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;

public final class Kit {
    public static void onJoin(ServerPlayerEntity p) {
        boolean isNew = !SpecialtyMod.state.players.containsKey(p.getUuid());
        PlayerData d = SpecialtyMod.state.get(p.getUuid());
        if (!isNew) return;
        give(p, Items.STONE_SWORD, 1);
        give(p, Items.STONE_AXE, 1);
        give(p, Items.SHIELD, 1);
        give(p, Items.BREAD, 16);
        give(p, Items.OAK_PLANKS, 32);
        switch (d.starter) {
            case SWORD -> give(p, Items.IRON_SWORD, 1);
            case AXE -> give(p, Items.IRON_AXE, 1);
            case CART -> { give(p, Items.TNT_MINECART, 1); give(p, Items.TNT_MINECART, 1); give(p, Items.RAIL, 8); give(p, Items.FLINT_AND_STEEL, 1); }
            case MACE -> give(p, Items.MACE, 1);
            case SPEAR -> give(p, Items.IRON_SPEAR, 1);
            case ELYTRA -> { give(p, Items.ELYTRA, 1); give(p, Items.FIREWORK_ROCKET, 8); }
            case TRIDENT -> give(p, Items.TRIDENT, 1);
        }
        p.sendMessage(Text.literal("Your specialty: " + d.starter.id() + " (Level 1)"), false);
        SpecialtyMod.state.save(SpecialtyMod.server);
    }

    private static void give(ServerPlayerEntity p, Item item, int count) {
        p.giveItemStack(new ItemStack(item, count));
    }
}
