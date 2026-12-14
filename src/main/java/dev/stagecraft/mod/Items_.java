package dev.stagecraft.mod;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import java.util.*;

/** Item saving (keeps enchantments and modded components) and the Actor egg. */
public final class Items_ {
    private Items_() {}
    private static final String EGG = "stagecraft_egg";

    public static ItemStack egg() {
        ItemStack s = new ItemStack(Items.VILLAGER_SPAWN_EGG);
        CompoundTag t = new CompoundTag();
        t.putBoolean(EGG, true);
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(t));
        s.set(DataComponents.CUSTOM_NAME, Component.literal("Actor Spawn Egg"));
        return s;
    }
    public static boolean isEgg(ItemStack s) {
        return s.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getBoolean(EGG);
    }
    public static ItemStack named(Item item, String name) {
        ItemStack s = new ItemStack(item);
        s.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        return s;
    }
    public static String save(ServerPlayer ctx, ItemStack s) {
        return s.isEmpty() ? "" : s.saveOptional(ctx.getServer().registryAccess()).toString();
    }
    public static ItemStack load(ServerPlayer ctx, String snbt) {
        if (snbt == null || snbt.isEmpty()) return ItemStack.EMPTY;
        try { return ItemStack.parseOptional(ctx.getServer().registryAccess(), TagParser.parseTag(snbt)); }
        catch (CommandSyntaxException e) {
            Stage.LOG.warn("Skipping unreadable item: {}", snbt);
            return ItemStack.EMPTY;
        }
    }
    public static Map<Integer, String> snapshot(ServerPlayer p) {
        Map<Integer, String> m = new TreeMap<>();
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++)
            if (!inv.getItem(i).isEmpty()) m.put(i, save(p, inv.getItem(i)));
        return m;
    }
    public static void restore(ServerPlayer p, Map<Integer, String> m) {
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) inv.setItem(i, load(p, m.get(i)));
        p.containerMenu.broadcastChanges();
    }
}
