package net.specialtysmp;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;

/** Withdrawing specialty points as items, and redeeming them again with a right-click. */
public final class Points {
	private static final String KEY = "specialtysmp_point";

	/** Takes levels off a specialty and gives them as items. Returns an error message or null. */
	public static String withdraw(ServerPlayer p, Specialty s, int amount) {
		PlayerData d = Manager.get(p);
		if (amount < 1) return "Amount must be at least 1.";
		if (Manager.combatTagged(d, Manager.now())) return "You can't withdraw points while in combat.";
		if (d.level(s) < amount) return "You only have " + d.level(s) + " " + s.display + " point(s).";
		Manager.addPoints(p.getUUID(), p.getName().getString(), s, -amount, false);
		ItemStack st = make(s, amount);
		if (!p.getInventory().add(st)) p.drop(st, false);
		return null;
	}

	public static ItemStack make(Specialty s, int amount) {
		ItemStack st = new ItemStack(Items.NETHER_STAR, amount);
		st.set(DataComponents.CUSTOM_NAME, Component.literal(s.display + " Specialty Point").withStyle(
			net.minecraft.network.chat.Style.EMPTY.withItalic(false).withColor(ChatFormatting.AQUA)));
		CustomData.update(DataComponents.CUSTOM_DATA, st, tag -> tag.putString(KEY, s.id()));
		return st;
	}

	private static Specialty of(ItemStack st) {
		if (!st.is(Items.NETHER_STAR)) return null;
		String id = st.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getStringOr(KEY, "");
		return id.isEmpty() ? null : Specialty.parse(id);
	}

	/** Right-click with a point item: +1 level. Returns true if the click was used. */
	public static boolean redeem(ServerPlayer p, ItemStack st) {
		Specialty s = of(st);
		if (s == null) return false;
		PlayerData d = Manager.get(p);
		if (d.level(s) >= 5) {
			p.sendSystemMessage(Component.literal(s.display + " is already mastered.").withStyle(ChatFormatting.RED), true);
			return true;
		}
		st.shrink(1);
		Manager.addPoints(p.getUUID(), p.getName().getString(), s, 1, false);
		p.sendSystemMessage(Component.literal("Redeemed a " + s.display + " point (now Level " + d.level(s) + ").").withStyle(ChatFormatting.GREEN));
		return true;
	}
}
