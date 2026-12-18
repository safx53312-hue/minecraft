package net.specialtysmp;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.Optional;

/**
 * The Elytra Level 5 "elytra slot". Vanilla's inventory screen cannot gain a slot without a client mod,
 * so this is a one-slot menu (/specialty elytra). The elytra put in it is saved with the player's data and
 * is used for the armored takeoff (chestplate stays on, elytra is swapped in while gliding).
 */
public final class ElytraSlot {
	private static final int SLOT = 13; // middle of a 3x9 chest

	public static String encode(MinecraftServer server, ItemStack st) {
		if (st == null || st.isEmpty()) return null;
		var ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
		Optional<JsonElement> enc = ItemStack.CODEC.encodeStart(ops, st).result();
		return enc.map(JsonElement::toString).orElse(null);
	}

	public static ItemStack decode(MinecraftServer server, String json) {
		if (json == null || json.isEmpty()) return ItemStack.EMPTY;
		try {
			var ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
			Optional<ItemStack> st = ItemStack.CODEC.parse(ops, JsonParser.parseString(json)).result();
			return st.orElse(ItemStack.EMPTY);
		} catch (Exception e) {
			return ItemStack.EMPTY;
		}
	}

	/** Returns an error message, or null when the menu opened. */
	public static String open(ServerPlayer p) {
		PlayerData d = Manager.get(p);
		if (d.elytraSwapped) return "Your elytra is in use right now. Land first.";
		MinecraftServer server = p.level().getServer();
		ItemStack stored = decode(server, d.elytraSlot);
		if (!d.has(Specialty.ELYTRA, 5) && stored.isEmpty()) return "The elytra slot unlocks at Elytra Level 5.";

		SlotContainer c = new SlotContainer();
		if (!stored.isEmpty()) c.setItem(SLOT, stored);
		c.onChange = () -> {
			ItemStack cur = c.getItem(SLOT);
			d.elytraSlot = cur.isEmpty() ? null : encode(server, cur);
			DataStore.save();
		};
		p.openMenu(new SimpleMenuProvider((id, inv, pl) -> new Menu(id, inv, c), Component.literal("Elytra Slot")));
		return null;
	}

	private static final class SlotContainer extends SimpleContainer {
		Runnable onChange;

		SlotContainer() {
			super(27);
			for (int i = 0; i < 27; i++) {
				if (i == SLOT) continue;
				ItemStack pane = new ItemStack(Items.GRAY_STAINED_GLASS_PANE);
				pane.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Component.literal(i == SLOT - 1 || i == SLOT + 1 ? "Elytra Slot" : " "));
				setItem(i, pane);
			}
		}

		@Override
		public boolean canPlaceItem(int slot, ItemStack st) {
			return slot == SLOT && st.is(Items.ELYTRA);
		}

		@Override
		public void setChanged() {
			super.setChanged();
			if (onChange != null) onChange.run();
		}
	}

	private static final class Menu extends ChestMenu {
		Menu(int id, Inventory inv, Container c) {
			super(MenuType.GENERIC_9x3, id, inv, c, 3);
		}

		@Override
		public void clicked(int slotId, int button, ClickType type, Player player) {
			// Decoration slots can never be touched (no pane theft, no swapping with the hotbar).
			if (slotId >= 0 && slotId < 27 && slotId != SLOT) return;
			super.clicked(slotId, button, type, player);
		}

		@Override
		public ItemStack quickMoveStack(Player player, int idx) {
			if (idx < 0 || idx >= slots.size()) return ItemStack.EMPTY;
			Slot slot = slots.get(idx);
			if (slot == null || !slot.hasItem()) return ItemStack.EMPTY;
			ItemStack st = slot.getItem();
			ItemStack copy = st.copy();
			if (idx == SLOT) {
				if (!moveItemStackTo(st, 27, 63, true)) return ItemStack.EMPTY;
			} else if (idx >= 27) {
				if (!st.is(Items.ELYTRA) || !moveItemStackTo(st, SLOT, SLOT + 1, false)) return ItemStack.EMPTY;
			} else {
				return ItemStack.EMPTY;
			}
			if (st.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
			else slot.setChanged();
			return copy;
		}
	}
}
