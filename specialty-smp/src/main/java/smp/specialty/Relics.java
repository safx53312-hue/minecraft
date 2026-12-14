package smp.specialty;

import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Unit;
import java.util.*;

public final class Relics {
    private record Def(Item item, String name, boolean weapon) {}
    public static final Map<String, Object> IDS = new LinkedHashMap<>();
    private static final Map<String, Def> DEFS = new LinkedHashMap<>();
    static {
        add("crown", Items.NETHERITE_HELMET, "Crown of the Hunter", false);
        add("chestplate", Items.NETHERITE_CHESTPLATE, "Heart of the Titan", false);
        add("greaves", Items.NETHERITE_LEGGINGS, "Warstride Greaves", false);
        add("boots", Items.NETHERITE_BOOTS, "Stormstep Boots", false);
        add("lifesteal_sword", Items.NETHERITE_SWORD, "Lifesteal Sword", true);
        add("wither_bow", Items.BOW, "Wither Bow", true);
        add("ender_mace", Items.MACE, "Ender Mace", true);
        add("flame_spear", Items.NETHERITE_SPEAR, "Flame Spear", true);
        add("hurricane_trident", Items.TRIDENT, "Hurricane Trident", true);
    }

    private static void add(String id, Item item, String name, boolean weapon) {
        DEFS.put(id, new Def(item, name, weapon));
        IDS.put(id, name);
    }

    private static final Map<UUID, List<ItemStack>> KEPT = new HashMap<>();

    public static ItemStack create(String id) {
        Def def = DEFS.get(id);
        ItemStack s = new ItemStack(def.item);
        NbtCompound nbt = new NbtCompound();
        nbt.putString("smp_relic", id);
        Util.setCustom(s, nbt);
        s.set(DataComponentTypes.CUSTOM_NAME, Text.literal(def.name));
        s.set(DataComponentTypes.UNBREAKABLE, Unit.INSTANCE);
        return s;
    }

    public static boolean wears(ServerPlayerEntity p, String id) {
        EquipmentSlot slot = switch (id) {
            case "crown" -> EquipmentSlot.HEAD;
            case "chestplate" -> EquipmentSlot.CHEST;
            case "greaves" -> EquipmentSlot.LEGS;
            default -> EquipmentSlot.FEET;
        };
        return Util.relicId(p.getEquippedStack(slot)).equals(id);
    }

    public static boolean fullSet(ServerPlayerEntity p) {
        return wears(p, "crown") && wears(p, "chestplate") && wears(p, "greaves") && wears(p, "boots");
    }

    /** One God Weapon at a time. */
    public static void enforce(ServerPlayerEntity p) {
        boolean seen = false;
        var inv = p.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            Def def = DEFS.get(Util.relicId(s));
            if (def == null || !def.weapon) continue;
            if (seen) {
                p.dropItem(s.copy(), false);
                inv.setStack(i, ItemStack.EMPTY);
                p.sendMessage(Text.literal("You can only carry one God Weapon."), true);
            }
            seen = true;
        }
    }

    public static void protect(Entity e) {
        if (e instanceof ItemEntity item && !Util.relicId(item.getStack()).isEmpty()) {
            item.setInvulnerable(true);
            item.setNeverDespawn();
        }
    }

    /** Relics drop only on PvP deaths; otherwise they are held until respawn. */
    public static boolean beforeDeath(LivingEntity entity, DamageSource source, float amount) {
        if (!(entity instanceof ServerPlayerEntity p) || Combat.killedByPlayer(p)) return true;
        // A totem will save them, so leave the inventory alone.
        if (p.getMainHandStack().isOf(Items.TOTEM_OF_UNDYING) || p.getOffHandStack().isOf(Items.TOTEM_OF_UNDYING)) return true;
        var inv = p.getInventory();
        List<ItemStack> kept = new ArrayList<>();
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (Util.relicId(s).isEmpty()) continue;
            kept.add(s.copy());
            Util.data(p).keptRelics.add(Util.relicId(s));
            inv.setStack(i, ItemStack.EMPTY);
        }
        if (!kept.isEmpty()) {
            KEPT.put(p.getUuid(), kept);
            SpecialtyMod.state.save(SpecialtyMod.server);
        }
        return true;
    }

    public static void afterRespawn(ServerPlayerEntity p) {
        List<ItemStack> kept = KEPT.remove(p.getUuid());
        if (kept == null) kept = Util.data(p).keptRelics.stream().map(Relics::create).toList();
        kept.forEach(p::giveItemStack);
        Util.data(p).keptRelics.clear();
    }
}
