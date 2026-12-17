package net.specialtysmp;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.Arrays;

/** /specialty and its sub-commands. */
public final class SpecialtyCommands {
	public static void register() {
		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> build(dispatcher));
	}

	private static void build(CommandDispatcher<CommandSourceStack> d) {
		LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("specialty")
			.executes(ctx -> status(ctx))
			.then(Commands.literal("select")
				.then(Commands.argument("style", StringArgumentType.word())
					.suggests((c, b) -> SharedSuggestionProvider.suggest(Arrays.asList(Specialty.suggestions()), b))
					.executes(ctx -> select(ctx))))
			.then(Commands.literal("combine")
				.then(Commands.argument("style1", StringArgumentType.word())
					.suggests((c, b) -> SharedSuggestionProvider.suggest(Arrays.asList(Specialty.suggestions()), b))
					.then(Commands.argument("style2", StringArgumentType.word())
						.suggests((c, b) -> SharedSuggestionProvider.suggest(Arrays.asList(Specialty.suggestions()), b))
						.executes(ctx -> combine(ctx)))))
			.then(Commands.literal("split")
				.executes(ctx -> split(ctx, null))
				.then(Commands.argument("style", StringArgumentType.word())
					.suggests((c, b) -> SharedSuggestionProvider.suggest(Arrays.asList(Specialty.suggestions()), b))
					.executes(ctx -> split(ctx, StringArgumentType.getString(ctx, "style")))))
			.then(Commands.literal("ultimate")
				.executes(ctx -> ultimate(ctx, null))
				.then(Commands.argument("style", StringArgumentType.word())
					.suggests((c, b) -> SharedSuggestionProvider.suggest(Arrays.asList(Specialty.suggestions()), b))
					.executes(ctx -> ultimate(ctx, StringArgumentType.getString(ctx, "style")))))
			.then(Commands.literal("add")
				.requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
				.then(Commands.argument("player", EntityArgument.player())
					.then(Commands.argument("style", StringArgumentType.word())
						.suggests((c, b) -> SharedSuggestionProvider.suggest(Arrays.asList(Specialty.suggestions()), b))
						.then(Commands.argument("amount", IntegerArgumentType.integer(0, 100))
							.executes(ctx -> admin(ctx, +1))))))
			.then(Commands.literal("kit")
				.requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
				.then(Commands.argument("style", StringArgumentType.word())
					.suggests((c, b) -> SharedSuggestionProvider.suggest(Arrays.asList(Specialty.suggestions()), b))
					.then(Commands.literal("set").executes(ctx -> kitSet(ctx)))
					.then(Commands.literal("reset").executes(ctx -> kitReset(ctx)))
					.then(Commands.literal("show").executes(ctx -> kitShow(ctx)))
					.then(Commands.literal("give")
						.executes(ctx -> kitGive(ctx, false))
						.then(Commands.argument("player", EntityArgument.player()).executes(ctx -> kitGive(ctx, true))))))
			.then(Commands.literal("grace")
				.requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
				.executes(ctx -> grace(ctx, null))
				.then(Commands.literal("off").executes(ctx -> grace(ctx, 0)))
				.then(Commands.argument("minutes", IntegerArgumentType.integer(1, 1440)).executes(ctx -> grace(ctx, IntegerArgumentType.getInteger(ctx, "minutes")))))
			.then(Commands.literal("remove")
				.requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
				.then(Commands.argument("player", EntityArgument.player())
					.then(Commands.argument("style", StringArgumentType.word())
						.suggests((c, b) -> SharedSuggestionProvider.suggest(Arrays.asList(Specialty.suggestions()), b))
						.then(Commands.argument("amount", IntegerArgumentType.integer(0, 100))
							.executes(ctx -> admin(ctx, -1))))));
		d.register(root);
	}

	private static void fail(CommandContext<CommandSourceStack> ctx, String msg) {
		ctx.getSource().sendFailure(Component.literal(msg));
	}

	private static void ok(CommandContext<CommandSourceStack> ctx, Component c) {
		ctx.getSource().sendSuccess(() -> c, false);
	}

	private static int status(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		ServerPlayer p = ctx.getSource().getPlayerOrException();
		PlayerData d = Manager.get(p);
		ok(ctx, Component.literal("=== Your Specialties ===").withStyle(ChatFormatting.GOLD));
		for (Specialty s : Specialty.values()) {
			int lvl = d.level(s);
			boolean active = d.isActive(s);
			long cd = Manager.ultRemainingMs(d, s);
			String cdText = cd > 0 ? Manager.fmt(cd) : "READY";
			Component line = Component.literal(s.number() + ". " + s.display + " - " + (lvl >= 5 ? "MASTERED (5)" : "Level " + lvl))
				.withStyle(active ? ChatFormatting.GREEN : ChatFormatting.GRAY)
				.append(Component.literal("  [" + s.ultimate + ": " + cdText + "]")
					.withStyle(cd > 0 ? ChatFormatting.RED : ChatFormatting.AQUA))
				.append(Component.literal(active ? "  <- active" : "").withStyle(ChatFormatting.YELLOW));
			ok(ctx, line);
		}
		if (d.isCombo()) {
			long lock = Manager.comboLockRemainingMs(d);
			ok(ctx, Component.literal("Combo: " + Specialty.parse(d.comboA).display + " + " + Specialty.parse(d.comboB).display
				+ (lock > 0 ? "  (combo lockout " + Manager.fmt(lock) + ")" : "")).withStyle(ChatFormatting.LIGHT_PURPLE));
		} else {
			Specialty sel = Specialty.parse(d.selected);
			ok(ctx, Component.literal("Selected: " + (sel == null ? "none" : sel.display)).withStyle(ChatFormatting.LIGHT_PURPLE));
		}
		if (Manager.inGrace()) {
			ok(ctx, Component.literal("PvP grace period: " + Manager.fmt(DataStore.graceRemainingMs) + " left").withStyle(ChatFormatting.YELLOW));
		}
		long lock = Manager.switchLockRemaining(d);
		if (lock > 0) ok(ctx, Component.literal("Switch lock: " + lock + "s").withStyle(ChatFormatting.YELLOW));
		return 1;
	}

	private static int select(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		ServerPlayer p = ctx.getSource().getPlayerOrException();
		Specialty s = Specialty.parse(StringArgumentType.getString(ctx, "style"));
		if (s == null) {
			fail(ctx, "Unknown style. Use sword, axe, cart, mace, spear, elytra or 1-6.");
			return 0;
		}
		String err = Manager.select(p, s);
		if (err != null) {
			fail(ctx, err);
			return 0;
		}
		ok(ctx, Component.literal("Selected " + s.display + " (Level " + Manager.get(p).level(s) + ").").withStyle(ChatFormatting.GREEN));
		return 1;
	}

	private static int combine(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		ServerPlayer p = ctx.getSource().getPlayerOrException();
		Specialty a = Specialty.parse(StringArgumentType.getString(ctx, "style1"));
		Specialty b = Specialty.parse(StringArgumentType.getString(ctx, "style2"));
		if (a == null || b == null) {
			fail(ctx, "Unknown style. Use sword, axe, cart, mace, spear, elytra or 1-6.");
			return 0;
		}
		String err = Manager.combine(p, a, b);
		if (err != null) {
			fail(ctx, err);
			return 0;
		}
		ok(ctx, Component.literal("Combined " + a.display + " + " + b.display + "!").withStyle(ChatFormatting.LIGHT_PURPLE));
		return 1;
	}

	private static int split(CommandContext<CommandSourceStack> ctx, String keepRaw) throws CommandSyntaxException {
		ServerPlayer p = ctx.getSource().getPlayerOrException();
		Specialty keep = null;
		if (keepRaw != null) {
			keep = Specialty.parse(keepRaw);
			if (keep == null) {
				fail(ctx, "Unknown style.");
				return 0;
			}
		}
		String err = Manager.split(p, keep);
		if (err != null) {
			fail(ctx, err);
			return 0;
		}
		ok(ctx, Component.literal("Combo ended. Now using " + Specialty.parse(Manager.get(p).selected).display + ".").withStyle(ChatFormatting.YELLOW));
		return 1;
	}

	private static int ultimate(CommandContext<CommandSourceStack> ctx, String styleRaw) throws CommandSyntaxException {
		ServerPlayer p = ctx.getSource().getPlayerOrException();
		PlayerData d = Manager.get(p);
		Specialty s;
		if (styleRaw != null) {
			s = Specialty.parse(styleRaw);
			if (s == null) {
				fail(ctx, "Unknown style.");
				return 0;
			}
		} else if (d.isCombo()) {
			// Use the ultimate matching the held weapon; otherwise the player must choose.
			s = Combat.weaponStyle(p.getMainHandItem());
			if (s == null || !d.isActive(s)) {
				fail(ctx, "You are in a combo - specify which: /specialty ultimate <"
					+ Specialty.parse(d.comboA).id() + "|" + Specialty.parse(d.comboB).id() + ">");
				return 0;
			}
		} else {
			s = Specialty.parse(d.selected);
			if (s == null) {
				fail(ctx, "No specialty selected.");
				return 0;
			}
		}
		String err = Manager.activateUltimate(p, s);
		if (err != null) {
			fail(ctx, err);
			return 0;
		}
		return 1;
	}

	private static int admin(CommandContext<CommandSourceStack> ctx, int sign) throws CommandSyntaxException {
		ServerPlayer target = EntityArgument.getPlayer(ctx, "player");
		Specialty s = Specialty.parse(StringArgumentType.getString(ctx, "style"));
		int amount = IntegerArgumentType.getInteger(ctx, "amount");
		if (s == null) {
			fail(ctx, "Unknown style. Use sword, axe, cart, mace, spear, elytra or 1-6.");
			return 0;
		}
		PlayerData d = Manager.get(target);
		int before = d.level(s);
		int after = Manager.addPoints(target.getUUID(), target.getName().getString(), s, sign * amount, true);
		ok(ctx, Component.literal(target.getName().getString() + " " + s.display + ": " + before + " -> " + after)
			.withStyle(ChatFormatting.AQUA));
		return 1;
	}

	private static Specialty kitStyle(CommandContext<CommandSourceStack> ctx) {
		Specialty s = Specialty.parse(StringArgumentType.getString(ctx, "style"));
		if (s == null) fail(ctx, "Unknown style. Use sword, axe, cart, mace, spear, elytra or 1-6.");
		return s;
	}

	private static int kitSet(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		ServerPlayer admin = ctx.getSource().getPlayerOrException();
		Specialty s = kitStyle(ctx);
		if (s == null) return 0;
		int n = Kits.setFromInventory(ctx.getSource().getServer(), admin, s);
		if (n == 0) {
			fail(ctx, "Your inventory is empty - put the kit items in your inventory first.");
			return 0;
		}
		ok(ctx, Component.literal(s.display + " kit saved from your inventory (" + n + " stacks). New players get it from now on.")
			.withStyle(ChatFormatting.GREEN));
		return 1;
	}

	private static int kitReset(CommandContext<CommandSourceStack> ctx) {
		Specialty s = kitStyle(ctx);
		if (s == null) return 0;
		Kits.reset(s);
		ok(ctx, Component.literal(s.display + " kit reset to the defaults in config/specialtysmp.json.").withStyle(ChatFormatting.YELLOW));
		return 1;
	}

	private static int kitShow(CommandContext<CommandSourceStack> ctx) {
		Specialty s = kitStyle(ctx);
		if (s == null) return 0;
		var stacks = Kits.stacksFor(ctx.getSource().getServer(), s);
		ok(ctx, Component.literal(s.display + " kit (" + (Kits.hasCustom(s) ? "custom" : "config default") + "):").withStyle(ChatFormatting.GOLD));
		if (stacks.isEmpty()) ok(ctx, Component.literal("  (empty)"));
		for (var st : stacks) {
			ok(ctx, Component.literal("  " + st.getCount() + "x ").append(st.getHoverName()));
		}
		return 1;
	}

	private static int kitGive(CommandContext<CommandSourceStack> ctx, boolean named) throws CommandSyntaxException {
		Specialty s = kitStyle(ctx);
		if (s == null) return 0;
		ServerPlayer target = named ? EntityArgument.getPlayer(ctx, "player") : ctx.getSource().getPlayerOrException();
		int n = Kits.give(ctx.getSource().getServer(), target, s);
		ok(ctx, Component.literal("Gave " + target.getName().getString() + " the " + s.display + " kit (" + n + " stacks).").withStyle(ChatFormatting.AQUA));
		return 1;
	}

	private static int grace(CommandContext<CommandSourceStack> ctx, Integer minutes) {
		if (minutes == null) {
			ok(ctx, Component.literal(Manager.inGrace() ? "PvP grace period: " + Manager.fmt(DataStore.graceRemainingMs) + " left"
				: "PvP grace period is over.").withStyle(ChatFormatting.YELLOW));
			return 1;
		}
		DataStore.graceRemainingMs = minutes * 60_000L;
		DataStore.save();
		broadcastPlain(minutes == 0 ? "PvP grace period ended - PvP is now enabled!" : "PvP grace period set to " + minutes + " minutes.");
		return 1;
	}

	private static void broadcastPlain(String text) {
		if (SpecialtySMP.server != null) {
			SpecialtySMP.server.getPlayerList().broadcastSystemMessage(Component.literal(text).withStyle(ChatFormatting.YELLOW), false);
		}
	}
}
