package dev.stagecraft.mod;

import dev.stagecraft.core.Model.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import java.util.function.Consumer;

/** Chest-window menu, so it works on unmodified clients. Left-click steps forward, right-click back. */
final class Menu {
    private Menu() {}

    private static final class Gui extends ChestMenu {
        private final Consumer<Integer>[] actions;
        Gui(int id, Inventory inv, SimpleContainer box, Consumer<Integer>[] actions) {
            super(MenuType.GENERIC_9x3, id, inv, box, 3);
            this.actions = actions;
        }
        @Override public void clicked(int slot, int button, ClickType type, Player player) {
            if (slot >= 0 && slot < actions.length && actions[slot] != null && type == ClickType.PICKUP)
                actions[slot].accept(button == 1 ? -1 : 1);
            sendAllDataToRemote(); // undo any client-side guess that an item moved
        }
        @Override public ItemStack quickMoveStack(Player player, int index) { return ItemStack.EMPTY; }
    }

    private static <E extends Enum<E>> E step(E value, int dir) {
        E[] all = value.getDeclaringClass().getEnumConstants();
        return all[Math.floorMod(value.ordinal() + dir, all.length)];
    }

    @SuppressWarnings("unchecked")
    static void open(Stage stage, ServerPlayer viewer, Profile p) {
        SimpleContainer box = new SimpleContainer(27);
        Consumer<Integer>[] act = new Consumer[27];
        class B {
            void at(int slot, Item icon, String label, Consumer<Integer> onClick) {
                box.setItem(slot, Items_.named(icon, label));
                act[slot] = dir -> {
                    try { onClick.accept(dir); }
                    catch (IllegalStateException e) { Stage.say(viewer, e.getMessage()); }
                    stage.save();
                };
            }
        }
        B b = new B();
        Runnable again = () -> open(stage, viewer, p);
        b.at(0, Items.NAME_TAG, "Mode: " + p.mode, d -> { p.mode = step(p.mode, d); again.run(); });
        b.at(1, Items.ENDER_EYE, "Take control", d -> { viewer.closeContainer(); stage.control(viewer, p); });
        b.at(2, Items.REDSTONE, stage.recorder.active() ? "Stop recording" : "Record", d -> {
            viewer.closeContainer();
            if (stage.recorder.active()) stage.stopRecording();
            else { stage.control(viewer, p); stage.startRecording(viewer, java.util.List.of(p)); }
        });
        b.at(3, Items.CHEST, "Edit inventory", d -> openInventory(stage, viewer, p));
        b.at(4, Items.PAPER, "Track: " + p.track + " | playback " + onOff(p.playback), d -> { p.playback = !p.playback; again.run(); });
        b.at(9, Items.IRON_SWORD, "Style: " + p.style, d -> { p.style = step(p.style, d); again.run(); });
        b.at(10, Items.TARGET, "Difficulty: " + p.difficulty, d -> { p.difficulty = step(p.difficulty, d); again.run(); });
        b.at(11, Items.GOLDEN_APPLE, "Strength: " + p.capability, d -> {
            p.capability = step(p.capability, d);
            BotPlayer bot = stage.bot(p.id);
            if (bot != null) { stage.applyBody(bot, p); bot.setHealth(bot.getMaxHealth()); }
            again.run();
        });
        b.at(12, Items.PLAYER_HEAD, "Temperament: " + p.temperament, d -> { p.temperament = step(p.temperament, d); again.run(); });
        b.at(13, Items.GLOWSTONE_DUST, "Mood: " + p.mood, d -> { p.mood = step(p.mood, d); again.run(); });
        b.at(14, Items.SHIELD, "Role: " + p.role, d -> { p.role = step(p.role, d); again.run(); });
        b.at(18, Items.LEVER, "Active: " + onOff(p.active), d -> { p.active = !p.active; again.run(); });
        b.at(19, Items.COMPARATOR, "Autonomous: " + onOff(p.autonomous), d -> { p.autonomous = !p.autonomous; again.run(); });
        b.at(20, Items.PACKED_ICE, "Frozen: " + onOff(p.frozen), d -> { p.frozen = !p.frozen; again.run(); });
        b.at(21, Items.SKELETON_SKULL, "On death: " + p.death, d -> { p.death = step(p.death, d); again.run(); });
        b.at(22, Items.BOOK, "Save as template", d -> {
            BotPlayer bot = stage.bot(p.id);
            if (bot != null) p.inventory = Items_.snapshot(bot);
            stage.project.templates.put(p.name, Commands_.copy(p));
            Stage.say(viewer, "Template saved: " + p.name);
        });
        b.at(26, Items.BARRIER, "Remove character (permanent)", d -> { viewer.closeContainer(); stage.delete(p); });
        viewer.openMenu(new SimpleMenuProvider((id, inv, pl) -> new Gui(id, inv, box, act),
            Component.literal(p.name + " | " + p.faction + " | tags " + p.tags)));
    }
    private static String onOff(boolean v) { return v ? "on" : "off"; }

    /** Rows 1-4: main inventory and hotbar. Row 5: boots, leggings, chestplate, helmet, offhand. */
    private static void openInventory(Stage stage, ServerPlayer viewer, Profile p) {
        BotPlayer bot = stage.bot(p.id);
        if (bot == null) throw new IllegalStateException(p.name + " is not in the world");
        SimpleContainer box = new SimpleContainer(45);
        for (int i = 0; i < 41; i++) box.setItem(i, bot.getInventory().getItem(i).copy());
        viewer.openMenu(new SimpleMenuProvider((id, inv, pl) -> new ChestMenu(MenuType.GENERIC_9x5, id, inv, box, 5) {
            @Override public void removed(Player player) {
                super.removed(player);
                for (int i = 0; i < 41; i++) bot.getInventory().setItem(i, box.getItem(i).copy());
                for (int i = 41; i < 45; i++) if (!box.getItem(i).isEmpty()) player.getInventory().placeItemBackInInventory(box.getItem(i));
                p.inventory = Items_.snapshot(bot);
                stage.save();
            }
        }, Component.literal(p.name + ": 37-40 armour, 41 offhand")));
    }
}
