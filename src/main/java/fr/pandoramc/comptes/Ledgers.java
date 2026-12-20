package fr.pandoramc.comptes;

import java.util.ArrayList;
import java.util.List;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Livres de comptes (champ "comptes" des blocs) : posés devant un marchand, il y écrit une ligne après chaque série de trocs
 * et tourne la page quand la double page est pleine. Géométrie du modèle livre_comptes (pixels, modèle tourné vers le nord,
 * texte lisible depuis le nord) : voir aussi encre.py (texture d'encre) dans les fichiers du projet.
 */
public final class Ledgers {
    /** Ouvre l'écran de lecture du livre (côté client ; branché par PandoraMCClient). */
    public static java.util.function.Consumer<BlockPos> opener = pos -> {};

    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, PandoraMC.MODID);

    private static final List<DeferredBlock<? extends Block>> BLOCKS = new ArrayList<>();

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<LedgerBlockEntity>> LEDGER =
            BLOCK_ENTITIES.register("livre_comptes", () -> BlockEntityType.Builder.of(LedgerBlockEntity::new,
                    BLOCKS.stream().map(DeferredBlock::get).toArray(Block[]::new)).build(null));

    public static void add(DeferredBlock<? extends Block> block) {
        BLOCKS.add(block);
    }

    // ---- Géométrie des pages (pixels du modèle) ----
    /** Lignes par page ; une double page = 2 x LINES. */
    public static final int LINES = 12;
    /** Pli central (x), bords des pages. */
    public static final float GX = 8F, X1 = 13F, Z1 = 11.5F;
    /** Largeur d'une page (u de 0 à W, de gauche à droite vu par le marchand) et hauteur (v de 0 à H, de haut en bas). */
    public static final float W = 4.85F, H = 7F;
    /** Colonnes (u) : date | libellé | montant. */
    public static final float COL_DATE = 0.8F, COL_AMOUNT = 3.95F;
    /** Réglure : haut de la ligne i = LINE0 + i * LINE_H ; en-tête de 0 à LINE0. */
    public static final float LINE0 = 1.15F, LINE_H = 0.4375F;
    /** Marches de la page bombée : distance au pli où commence la marche, hauteur du dessus. */
    public static final float[] STEP_D = {0F, 0.45F, 1.2F, 2.6F, 3.9F};
    public static final float[] STEP_Y = {0.82F, 0.92F, 0.97F, 0.92F, 0.84F};

    // ---- Minutage (ticks) ----
    /** La page tourne en FLIP ticks ; une ligne s'écrit en WRITE ticks. */
    public static final int FLIP = 16, WRITE = 52;

    /** Point du modèle (pixels, page p : 0 = gauche, 1 = droite) -> x du modèle. */
    public static float pageX(int p, float u) {
        return p == 0 ? X1 - u : GX - 0.15F - u;
    }

    /** Hauteur du dessus de la page à cette distance du pli. */
    public static float topAt(float d) {
        float y = STEP_Y[0];
        for (int i = 0; i < STEP_D.length; i++) if (d >= STEP_D[i]) y = STEP_Y[i];
        return y;
    }

    /** Angle (degrés) dont on tourne le modèle pour cette orientation, comme pour le modèle du bloc. */
    public static float yRot(BlockState state) {
        if (!state.hasProperty(HorizontalDirectionalBlock.FACING)) return 0F;
        return switch (state.getValue(HorizontalDirectionalBlock.FACING)) {
            case EAST -> 90F;
            case SOUTH -> 180F;
            case WEST -> 270F;
            default -> 0F;
        };
    }

    /** Point du modèle (pixels) -> position dans le monde, en tenant compte de l'orientation du bloc. */
    public static Vec3 toWorld(BlockPos pos, BlockState state, double mx, double my, double mz) {
        double a = Math.toRadians(-yRot(state));
        double x = mx / 16 - 0.5, z = mz / 16 - 0.5;
        // Même rotation que PoseStack.mulPose(Axis.YP.rotationDegrees(-yRot)) autour du centre du bloc.
        double rx = x * Math.cos(a) + z * Math.sin(a), rz = -x * Math.sin(a) + z * Math.cos(a);
        return new Vec3(pos.getX() + 0.5 + rx, pos.getY() + my / 16, pos.getZ() + 0.5 + rz);
    }

    /** Une ligne du livre : jour du monde, libellé (ce qui a été vendu, et ce qui a été donné en troc), « troc ». */
    public record Entry(int day, String text, String amount) {
        public net.minecraft.nbt.CompoundTag save() {
            net.minecraft.nbt.CompoundTag t = new net.minecraft.nbt.CompoundTag();
            t.putInt("Jour", day);
            t.putString("Texte", text);
            t.putString("Montant", amount);
            return t;
        }

        public static Entry load(net.minecraft.nbt.CompoundTag t) {
            // Anciennes lignes payées en argent (« +10 ») : le monde n'a plus d'argent, on n'affiche plus le montant.
            String amount = t.getString("Montant");
            return new Entry(t.getInt("Jour"), t.getString("Texte"), amount.startsWith("+") ? "" : amount);
        }
    }

    private Ledgers() {}
}
