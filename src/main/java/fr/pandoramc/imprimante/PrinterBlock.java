package fr.pandoramc.imprimante;

import com.mojang.serialization.MapCodec;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.content.ContentBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Vieille imprimante : trois blocs de contenu (vide, avec papier, en train d'imprimer) qui se remplacent.
 * Clic droit : interface avec une case « papier vierge » et une case où sortent les impressions (voir Printers).
 * Le bloc montre du papier tant qu'il y a du papier vierge dans la case.
 */
public class PrinterBlock extends ContentBlock {
    public enum Etat { VIDE, PAPIER, IMPRESSION }

    private final Etat etat;
    private final ResourceLocation vide, papier, impression;
    private final MapCodec<PrinterBlock> codec;

    public PrinterBlock(Properties properties, double[][] boxes, Etat etat, ResourceLocation vide, ResourceLocation papier, ResourceLocation impression) {
        super(properties, boxes);
        this.etat = etat;
        this.vide = vide;
        this.papier = papier;
        this.impression = impression;
        this.codec = simpleCodec(p -> new PrinterBlock(p, boxes, etat, vide, papier, impression));
    }

    /** "imprimante": {"vide": id, "papier": id, "impression": id} ; l'état de ce bloc = celui qui porte son id. */
    public static PrinterBlock fromJson(Properties properties, double[][] boxes, String id, com.google.gson.JsonObject g) {
        String v = g.get("vide").getAsString(), p = g.get("papier").getAsString(), i = g.get("impression").getAsString();
        Etat etat = id.equals(p) ? Etat.PAPIER : id.equals(i) ? Etat.IMPRESSION : Etat.VIDE;
        return new PrinterBlock(properties, boxes, etat, rl(v), rl(p), rl(i));
    }

    /** Seule l'imprimante vide est rangée dans l'inventaire créatif. */
    public static boolean shownInTab(String id, com.google.gson.JsonObject g) {
        return g.get("vide").getAsString().equals(id);
    }

    private static ResourceLocation rl(String id) {
        return ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, id);
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return codec;
    }

    /** Montre (ou retire) le papier selon la case « papier vierge » ; on ne touche pas à une impression en cours. */
    void showPaper(Level level, BlockPos pos, BlockState state, boolean paper) {
        if (etat == Etat.IMPRESSION) return;
        ResourceLocation id = paper ? papier : vide;
        if ((etat == Etat.PAPIER) == paper) return;
        Block target = BuiltInRegistries.BLOCK.get(id);
        if (!(target instanceof PrinterBlock)) return;
        level.setBlock(pos, target.defaultBlockState().setValue(FACING, state.getValue(FACING)), Block.UPDATE_ALL);
    }

    /** Passe en « impression » (ou en revient, avec ou sans papier visible). */
    void showPrinting(Level level, BlockPos pos, BlockState state, boolean on, boolean paper) {
        ResourceLocation id = on ? impression : paper ? papier : vide;
        Block target = BuiltInRegistries.BLOCK.get(id);
        if (!(target instanceof PrinterBlock) || target == this) return;
        level.setBlock(pos, target.defaultBlockState().setValue(FACING, state.getValue(FACING)), Block.UPDATE_ALL);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer sp && level instanceof ServerLevel sl) Printers.open(sp, sl, pos.immutable());
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
