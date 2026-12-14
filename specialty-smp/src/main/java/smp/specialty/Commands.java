package smp.specialty;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.command.CommandSource;
import net.minecraft.command.argument.EntityArgumentType;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import java.util.*;
import static net.minecraft.server.command.CommandManager.argument;
import static net.minecraft.server.command.CommandManager.literal;

public final class Commands {
    private static final List<String> STYLES = Arrays.stream(Style.values()).map(Style::id).toList();
    private static final List<String> EFFECTS =
            List.of("wind", "piercing", "blast_guard", "breach", "feather_falling", "swift_sneak");

    public static void register(CommandDispatcher<ServerCommandSource> d) {
        d.register(literal("specialty")
            .then(literal("add").requires(CommandManager.requirePermissionLevel(CommandManager.GAMEMASTERS_CHECK))
                .then(argument("player", EntityArgumentType.player()).then(word("style", STYLES)
                    .then(argument("amount", IntegerArgumentType.integer(1, 5)).executes(c -> change(c, 1))))))
            .then(literal("remove").requires(CommandManager.requirePermissionLevel(CommandManager.GAMEMASTERS_CHECK))
                .then(argument("player", EntityArgumentType.player()).then(word("style", STYLES)
                    .then(argument("amount", IntegerArgumentType.integer(1, 5)).executes(c -> change(c, -1))))))
            .then(literal("start").requires(CommandManager.requirePermissionLevel(CommandManager.GAMEMASTERS_CHECK))
                .executes(c -> {
                    SpecialtyMod.state.started = true;
                    Combat.startGrace();
                    SpecialtyMod.state.save(SpecialtyMod.server);
                    SpecialtyMod.server.getPlayerManager().broadcast(
                        Text.literal("Season started. 5 minute grace period: no PvP, no points."), false);
                    return 1;
                }))
            .then(literal("relic").requires(CommandManager.requirePermissionLevel(CommandManager.GAMEMASTERS_CHECK))
                .then(literal("give").then(argument("player", EntityArgumentType.player())
                    .then(word("relic", Relics.IDS.keySet()).executes(Commands::giveRelic))))
                .then(literal("reset").then(word("relic", Relics.IDS.keySet()).executes(c -> {
                    SpecialtyMod.state.issuedRelics.remove(StringArgumentType.getString(c, "relic"));
                    SpecialtyMod.state.save(SpecialtyMod.server);
                    return reply(c, "That relic can be issued again.");
                }))))
            .then(literal("info").executes(c -> info(c, c.getSource().getPlayerOrThrow())))
            .then(literal("fuse").then(word("first", STYLES).then(word("second", STYLES).executes(c -> {
                ServerPlayerEntity p = c.getSource().getPlayerOrThrow();
                boolean ok = !Combat.tagged(p) && Util.data(p).fuse(style(c, "first"), style(c, "second"));
                if (ok) SpecialtyMod.state.save(SpecialtyMod.server);
                return reply(c, ok ? "Fused." : "You need two mastered specialties and no combat tag.");
            }))))
            .then(literal("choose").then(word("style", STYLES).executes(c -> {
                ServerPlayerEntity p = c.getSource().getPlayerOrThrow();
                boolean ok = !Combat.tagged(p) && Util.data(p).choose(style(c, "style"));
                if (ok) SpecialtyMod.state.save(SpecialtyMod.server);
                return reply(c, ok ? "Level 5 perk switched." : "Fuse it first, and switch outside combat.");
            })))
            .then(literal("trident").then(word("effect", EFFECTS).executes(Commands::trident)))
            .then(literal("infuse").executes(Commands::infuse)));
    }

    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<ServerCommandSource, String> word(String name, Collection<String> options) {
        return argument(name, StringArgumentType.word()).suggests((c, b) -> CommandSource.suggestMatching(options, b));
    }

    private static Style style(CommandContext<ServerCommandSource> c, String name) {
        return Style.parse(StringArgumentType.getString(c, name));
    }

    private static int reply(CommandContext<ServerCommandSource> c, String message) {
        c.getSource().sendFeedback(() -> Text.literal(message), false);
        return 1;
    }

    private static int change(CommandContext<ServerCommandSource> c, int sign) throws CommandSyntaxException {
        ServerPlayerEntity p = EntityArgumentType.getPlayer(c, "player");
        Style s = style(c, "style");
        if (s == null) return reply(c, "Unknown specialty.");
        Util.data(p).add(s, sign * IntegerArgumentType.getInteger(c, "amount"));
        SpecialtyMod.state.save(SpecialtyMod.server);
        return reply(c, p.getName().getString() + " now has " + Util.data(p).points(s) + " " + s.id() + " points.");
    }

    private static int info(CommandContext<ServerCommandSource> c, ServerPlayerEntity p) {
        PlayerData d = Util.data(p);
        StringBuilder b = new StringBuilder();
        for (Style s : Style.values()) b.append(s.id()).append(' ').append(d.points(s)).append("  ");
        b.append("| Level 5 active: ").append(d.activeMastery == null ? "none" : d.activeMastery.id());
        b.append(" | trident effects: ").append(d.tridentEffects);
        return reply(c, b.toString());
    }

    private static int giveRelic(CommandContext<ServerCommandSource> c) throws CommandSyntaxException {
        ServerPlayerEntity p = EntityArgumentType.getPlayer(c, "player");
        String id = StringArgumentType.getString(c, "relic");
        if (!Relics.IDS.containsKey(id)) return reply(c, "Unknown relic.");
        if (!SpecialtyMod.state.issuedRelics.add(id)) return reply(c, "Already issued. It is unique.");
        p.giveItemStack(Relics.create(id));
        SpecialtyMod.state.save(SpecialtyMod.server);
        return reply(c, "Relic given.");
    }

    private static int trident(CommandContext<ServerCommandSource> c) throws CommandSyntaxException {
        ServerPlayerEntity p = c.getSource().getPlayerOrThrow();
        String effect = StringArgumentType.getString(c, "effect");
        PlayerData d = Util.data(p);
        int slots = Math.max(0, d.points(Style.TRIDENT) - 3);
        if (!EFFECTS.contains(effect) || d.tridentEffects.contains(effect)) return reply(c, "Pick a different effect.");
        if (d.tridentEffects.size() >= slots) return reply(c, "No free effect slot (Trident 4 and 5 give one each).");
        d.tridentEffects.add(effect);
        SpecialtyMod.state.save(SpecialtyMod.server);
        return reply(c, "Effect chosen: " + effect);
    }

    /** Mace 5: put a Breach book (off hand) onto a Density mace (main hand). */
    private static int infuse(CommandContext<ServerCommandSource> c) throws CommandSyntaxException {
        ServerPlayerEntity p = c.getSource().getPlayerOrThrow();
        ItemStack mace = p.getMainHandStack();
        ItemStack book = p.getOffHandStack();
        int breach = Util.bookLevel(book, Enchantments.BREACH);
        if (Util.level(p, Style.MACE) < 5 || !mace.isOf(Items.MACE) || breach == 0
                || Util.enchant(mace, Enchantments.DENSITY) == 0) {
            return reply(c, "Needs Mace 5, a Density mace in hand and a Breach book in your off hand.");
        }
        NbtComponent old = mace.get(DataComponentTypes.CUSTOM_DATA);
        NbtCompound nbt = old == null ? new NbtCompound() : old.copyNbt();
        nbt.putInt("smp_breach", breach);
        Util.setCustom(mace, nbt);
        book.decrement(1);
        return reply(c, "Breach infused. It works on normal hits only.");
    }
}
