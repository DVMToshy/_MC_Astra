package fr.pandoramc.generateur;

import com.mojang.brigadier.context.CommandContext;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;

/**
 * Générateur incassable tant que sa faction existe : personne ne le casse, ni en créatif ni OP, ni une explosion.
 * Pour le casser : supprimer la faction (F6 › Systèmes › Faction) ou retirer la protection avec
 * /generateur deproteger (sur le générateur visé ou le plus proche, ou à une position), /generateur proteger la remet.
 */
public final class Protection {
    private Protection() {}

    @SubscribeEvent
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getState().getBlock() instanceof GeneratorBlock)) return;
        String key = Bases.key(level, event.getPos());
        if (!Bases.protege(level.getServer(), key)) return;
        event.setCanceled(true);
        if (event.getPlayer() instanceof ServerPlayer sp) {
            String text = "Générateur protégé : la faction « " + Bases.name(level.getServer(), key) + " » doit d'abord être dissoute.";
            if (BaseAdmin.isAdmin(sp)) text += " (admin : /generateur deproteger)";
            sp.displayClientMessage(Component.literal(text).withStyle(ChatFormatting.RED), true);
        }
    }

    @SubscribeEvent
    public static void onExplosion(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        event.getAffectedBlocks().removeIf(p -> level.getBlockState(p).getBlock() instanceof GeneratorBlock
                && (Piece.CHASSIS.dans(level.getBlockState(p).getValue(GeneratorBlock.PIECES)) || Bases.protege(level.getServer(), Bases.key(level, p))));
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("generateur")
                .requires(s -> s.getPlayer() == null ? s.hasPermission(2) : BaseAdmin.isAdmin(s.getPlayer()))
                .then(Commands.literal("deproteger")
                        .executes(ctx -> run(ctx, null, false))
                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .executes(ctx -> run(ctx, BlockPosArgument.getLoadedBlockPos(ctx, "pos"), false))))
                .then(Commands.literal("proteger")
                        .executes(ctx -> run(ctx, null, true))
                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .executes(ctx -> run(ctx, BlockPosArgument.getLoadedBlockPos(ctx, "pos"), true)))));
    }

    private static int run(CommandContext<CommandSourceStack> ctx, BlockPos at, boolean on) {
        CommandSourceStack src = ctx.getSource();
        ServerLevel level = src.getLevel();
        BlockPos gen = at;
        if (gen == null && src.getEntity() instanceof ServerPlayer p) {
            HitResult hit = p.pick(8.0, 0f, false);
            if (hit instanceof BlockHitResult bh && level.getBlockState(bh.getBlockPos()).getBlock() instanceof GeneratorBlock) gen = bh.getBlockPos();
        }
        if (gen == null) gen = Bases.nearest(level, BlockPos.containing(src.getPosition()));
        if (gen == null || !(level.getBlockState(gen).getBlock() instanceof GeneratorBlock)) {
            src.sendFailure(Component.literal("Aucun générateur ici : vise-le, approche-toi ou donne sa position."));
            return 0;
        }
        String key = Bases.key(level, gen);
        String nom = Bases.name(level.getServer(), key);
        if (!Bases.setProtege(level.getServer(), key, on)) {
            src.sendFailure(Component.literal("Ce générateur n'a pas de faction : il n'est pas protégé."));
            return 0;
        }
        src.sendSuccess(() -> Component.literal(on
                ? "Générateur de « " + nom + " » de nouveau incassable."
                : "Protection retirée : le générateur de « " + nom + " » peut être cassé (la faction n'est pas supprimée)."), true);
        return 1;
    }
}
