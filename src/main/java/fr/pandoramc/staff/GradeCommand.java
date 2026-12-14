package fr.pandoramc.staff;

import java.util.Collection;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * Commande OP : {@code /grade <joueurs> <administrateur|moderateur|animateur|builder|aucun>}
 * et {@code /grade voir [joueur]}.
 */
public final class GradeCommand {
    private static final SimpleCommandExceptionType UNKNOWN = new SimpleCommandExceptionType(
            Component.literal("Grade inconnu : administrateur, moderateur, animateur, builder ou aucun."));

    private GradeCommand() {}

    @SubscribeEvent
    public static void onRegister(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("grade")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("voir")
                        .executes(ctx -> show(ctx.getSource(), ctx.getSource().getPlayerOrException()))
                        .then(Commands.argument("joueur", EntityArgument.player())
                                .executes(ctx -> show(ctx.getSource(), EntityArgument.getPlayer(ctx, "joueur")))))
                .then(Commands.argument("joueurs", EntityArgument.players())
                        .then(Commands.argument("grade", StringArgumentType.word())
                                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(
                                        java.util.Arrays.stream(Grade.values()).map(Grade::id), builder))
                                .executes(GradeCommand::set))));
    }

    private static int set(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        String id = StringArgumentType.getString(ctx, "grade");
        Grade grade = null;
        for (Grade g : Grade.values()) if (g.id().equals(id)) grade = g;
        if (grade == null) throw UNKNOWN.create();
        Collection<ServerPlayer> players = EntityArgument.getPlayers(ctx, "joueurs");
        for (ServerPlayer player : players) Staff.set(player, grade);
        String who = players.size() == 1 ? players.iterator().next().getGameProfile().getName() : players.size() + " joueurs";
        String text = "Grade de " + who + " : " + grade.label;
        ctx.getSource().sendSuccess(() -> Component.literal(text), true);
        return players.size();
    }

    private static int show(CommandSourceStack source, ServerPlayer player) {
        String text = player.getGameProfile().getName() + " : " + Staff.get(player).label;
        source.sendSuccess(() -> Component.literal(text), false);
        return 1;
    }
}
