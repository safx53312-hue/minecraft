package smp.specialty;

import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ItemEnchantmentsComponent;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttribute;
import net.minecraft.entity.attribute.EntityAttributeInstance;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;

public final class Util {
    public static Identifier id(String path) { return Identifier.of("specialtysmp", path); }

    public static PlayerData data(ServerPlayerEntity p) { return SpecialtyMod.state.get(p.getUuid()); }

    public static int level(ServerPlayerEntity p, Style s) { return data(p).level(s); }

    /** The style a held item belongs to, or null. */
    public static Style styleOf(ItemStack s) {
        if (s.isIn(ItemTags.SWORDS)) return Style.SWORD;
        if (s.isIn(ItemTags.AXES)) return Style.AXE;
        if (s.isIn(ItemTags.SPEARS)) return Style.SPEAR;
        if (s.isOf(Items.MACE)) return Style.MACE;
        if (s.isOf(Items.TRIDENT)) return Style.TRIDENT;
        return null;
    }

    public static boolean holding(ServerPlayerEntity p, Style s) { return styleOf(p.getMainHandStack()) == s; }

    public static String relicId(ItemStack s) {
        NbtComponent c = s.get(DataComponentTypes.CUSTOM_DATA);
        return c == null ? "" : c.copyNbt().getString("smp_relic", "");
    }

    public static int customInt(ItemStack s, String key) {
        NbtComponent c = s.get(DataComponentTypes.CUSTOM_DATA);
        return c == null ? 0 : c.copyNbt().getInt(key, 0);
    }

    public static void setCustom(ItemStack s, NbtCompound nbt) {
        s.set(DataComponentTypes.CUSTOM_DATA, NbtComponent.of(nbt));
    }

    public static RegistryEntry<Enchantment> enchantment(RegistryKey<Enchantment> key) {
        return SpecialtyMod.server.getRegistryManager().getOrThrow(RegistryKeys.ENCHANTMENT).getOrThrow(key);
    }

    public static int enchant(ItemStack s, RegistryKey<Enchantment> key) {
        return EnchantmentHelper.getLevel(enchantment(key), s);
    }

    public static int bookLevel(ItemStack book, RegistryKey<Enchantment> key) {
        ItemEnchantmentsComponent c = book.get(DataComponentTypes.STORED_ENCHANTMENTS);
        return c == null ? 0 : c.getLevel(enchantment(key));
    }

    public static void modifier(LivingEntity e, RegistryEntry<EntityAttribute> attr, String name, double value,
                                EntityAttributeModifier.Operation op) {
        EntityAttributeInstance inst = e.getAttributeInstance(attr);
        if (inst == null) return;
        Identifier id = id(name);
        inst.removeModifier(id);
        if (value != 0) inst.addTemporaryModifier(new EntityAttributeModifier(id, value, op));
    }

    public static void effect(LivingEntity e, RegistryEntry<StatusEffect> type, int ticks, int amplifier) {
        e.addStatusEffect(new StatusEffectInstance(type, ticks, amplifier, true, false, true));
    }

    public static void launch(ServerPlayerEntity p, Vec3d velocity) {
        p.setVelocity(velocity);
        sync(p);
    }

    public static void sync(ServerPlayerEntity p) {
        p.networkHandler.sendPacket(new EntityVelocityUpdateS2CPacket(p));
    }
}
