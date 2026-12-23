package fr.pandoramc.armes;

import com.google.gson.JsonObject;
import com.mojang.serialization.MapCodec;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.ContentBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Machine à composants : clic droit = fabriquer les pièces des armes (voir {@link Composants}). Deux blocs de contenu qui se
 * remplacent : à l'arrêt, et en marche (lampe allumée ; les parties qui tournent sont dessinées par client.UsinageClient).
 */
public class ComposantsBlock extends ContentBlock {
    /** Devant quoi se tient celui qui travaille, en pixels sur le modèle (entre le volant et le mandrin). */
    static final double PLACE = 6.5;

    private final boolean marche;
    private final ResourceLocation idArret, idMarche;
    private final MapCodec<ComposantsBlock> codec;

    public ComposantsBlock(Properties properties, double[][] boxes, boolean marche, ResourceLocation idArret, ResourceLocation idMarche) {
        super(properties, boxes);
        this.marche = marche;
        this.idArret = idArret;
        this.idMarche = idMarche;
        this.codec = simpleCodec(p -> new ComposantsBlock(p, boxes, marche, idArret, idMarche));
    }

    /** "composants": {"arret": id, "marche": id} ; l'état de ce bloc = celui qui porte son id. */
    public static ComposantsBlock fromJson(Properties properties, double[][] boxes, String id, JsonObject g) {
        String a = g.get("arret").getAsString(), m = g.get("marche").getAsString();
        return new ComposantsBlock(properties, boxes, id.equals(m), rl(a), rl(m));
    }

    /** Seule la machine à l'arrêt est rangée dans l'inventaire créatif. */
    public static boolean shownInTab(String id, JsonObject g) {
        return g.get("arret").getAsString().equals(id);
    }

    private static ResourceLocation rl(String id) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, id);
    }

    public boolean marche() {
        return marche;
    }

    /** Met la machine de cet endroit en marche ou à l'arrêt, en gardant son orientation. */
    static void tourner(Level level, BlockPos pos, boolean marche) {
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof ComposantsBlock block) || block.marche == marche) return;
        if (BuiltInRegistries.BLOCK.get(marche ? block.idMarche : block.idArret) instanceof ComposantsBlock to) {
            level.setBlock(pos, to.defaultBlockState().setValue(FACING, state.getValue(FACING)), Block.UPDATE_ALL);
        }
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return codec;
    }

    /** En marche, elle vérifie chaque seconde que quelqu'un travaille : sinon (serveur coupé en plein travail) elle s'arrête. */
    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, level, pos, old, moving);
        if (marche && !level.isClientSide) level.scheduleTick(pos, this, 20);
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        super.tick(state, level, pos, random);
        if (!marche) return;
        if (Usinage.active(level, pos)) level.scheduleTick(pos, this, 20);
        else tourner(level, pos, false);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer sp) {
            if (!ArmurierBlock.devant(state, pos, player)) sp.displayClientMessage(Component.literal("Mets-toi devant la machine, tout près."), true);
            else if (Usinage.occupe(sp, pos)) sp.displayClientMessage(Component.literal("Quelqu'un travaille déjà sur cette machine."), true);
            else Composants.open(sp, pos.immutable());
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
