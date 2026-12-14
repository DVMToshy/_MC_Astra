package fr.pandoramc.money;

import java.util.Collection;
import java.util.List;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * Commande OP pour gérer l'argent (en banque par défaut, « poche » pour les espèces) :
 * <pre>
 * /argent donner &lt;montant&gt; [joueurs] [banque|poche]
 * /argent retirer &lt;montant&gt; [joueurs] [banque|poche]
 * /argent definir &lt;montant&gt; [joueurs] [banque|poche]
 * /argent voir [joueur]
 * </pre>
 * Sans joueur, la commande s'applique à soi-même.
 */
public final class MoneyCommand {
    private enum Op { GIVE, TAKE, SET }

    private MoneyCommand() {}

    @SubscribeEvent
    public static void onRegister(RegisterCommandsEvent event) {
        register(event.getDispatcher());
    }

    private static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("argent")
                .requires(source -> source.hasPermission(2))
                .then(operation("donner", Op.GIVE))
                .then(operation("retirer", Op.TAKE))
                .then(operation("definir", Op.SET))
                .then(Commands.literal("voir")
                        .executes(ctx -> show(ctx.getSource(), ctx.getSource().getPlayerOrException()))
                        .then(Commands.argument("joueur", EntityArgument.player())
                                .executes(ctx -> show(ctx.getSource(), EntityArgument.getPlayer(ctx, "joueur"))))));
    }

    private static ArgumentBuilder<CommandSourceStack, ?> operation(String name, Op op) {
        return Commands.literal(name)
                .then(Commands.argument("montant", DoubleArgumentType.doubleArg(0, Money.MAX / 100.0))
                        .executes(ctx -> apply(ctx, op, self(ctx), true))
                        .then(Commands.argument("joueurs", EntityArgument.players())
                                .executes(ctx -> apply(ctx, op, EntityArgument.getPlayers(ctx, "joueurs"), true))
                                .then(Commands.literal("banque")
                                        .executes(ctx -> apply(ctx, op, EntityArgument.getPlayers(ctx, "joueurs"), true)))
                                .then(Commands.literal("poche")
                                        .executes(ctx -> apply(ctx, op, EntityArgument.getPlayers(ctx, "joueurs"), false)))));
    }

    private static Collection<ServerPlayer> self(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        return List.of(ctx.getSource().getPlayerOrException());
    }

    private static int apply(CommandContext<CommandSourceStack> ctx, Op op, Collection<ServerPlayer> players, boolean bank) {
        long cents = Math.round(DoubleArgumentType.getDouble(ctx, "montant") * 100);
        String where = bank ? "en banque" : "en poche";
        for (ServerPlayer player : players) {
            long before = Money.get(player, bank);
            long after = switch (op) {
                case GIVE -> before + cents;
                case TAKE -> before - cents;
                case SET -> cents;
            };
            Money.set(player, bank, after);
        }
        String amount = Money.format(cents);
        String who = players.size() == 1 ? players.iterator().next().getGameProfile().getName() : players.size() + " joueurs";
        String text = switch (op) {
            case GIVE -> amount + " ajoutés " + where + " pour " + who;
            case TAKE -> amount + " retirés " + where + " pour " + who;
            case SET -> "Solde " + where + " de " + who + " fixé à " + amount;
        };
        if (players.size() == 1) {
            text += " (solde : " + Money.format(Money.get(players.iterator().next(), bank)) + ")";
        }
        String message = text;
        ctx.getSource().sendSuccess(() -> Component.literal(message), true);
        return players.size();
    }

    private static int show(CommandSourceStack source, ServerPlayer player) {
        String text = player.getGameProfile().getName() + " : " + Money.format(Money.get(player, false)) + " en poche, "
                + Money.format(Money.get(player, true)) + " en banque";
        source.sendSuccess(() -> Component.literal(text), false);
        return 1;
    }
}
