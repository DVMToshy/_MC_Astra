package fr.pandoramc.generateur;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Les pièces qui améliorent un générateur : une case chacune dans son interface (case {@link #slot()}), et un morceau
 * de plus sur le modèle posé (content/cultures/generateur_plus_*). Le numéro de la pièce est aussi son bit dans l'état du bloc.
 */
public enum Piece {
    FILTRES("filtres_longue_duree", "Filtres longue durée", "Usure 2× plus lente"),
    MOTEUR("pieces_moteur_renforcees", "Pièces moteur renforcées", "Panne dès 90 %, plus rare"),
    CHASSIS("chassis_renforce", "Châssis renforcé", "Résiste aux explosions");

    /** Risque de panne à partir de ce niveau d'usure (%) avec les pièces moteur renforcées. */
    private static final int URGENT_RENFORCE = 90;

    public final String id, nom, effet;

    Piece(String id, String nom, String effet) {
        this.id = id;
        this.nom = nom;
        this.effet = effet;
    }

    /** Sa case dans l'interface ; la 0 est celle du jerrican. */
    public int slot() {
        return ordinal() + 1;
    }

    public Item item() {
        return BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, id));
    }

    public boolean est(ItemStack stack) {
        return !stack.isEmpty() && stack.is(item());
    }

    public boolean dans(int bits) {
        return (bits >> ordinal() & 1) != 0;
    }

    /** Combien de fois l'usure monte moins vite avec ces pièces. */
    static double endurance(int bits) {
        return (FILTRES.dans(bits) ? 2 : 1) * (CHASSIS.dans(bits) ? 4 / 3.0 : 1);
    }

    /** Usure (%) à partir de laquelle il peut tomber en panne. */
    public static int urgent(int bits) {
        return MOTEUR.dans(bits) ? URGENT_RENFORCE : Carburant.MAINT_URGENT;
    }

    /** Chance de panne par seconde à ce niveau d'usure (%), sûre à 100 %. */
    static double risque(int bits, double usure) {
        if (usure >= 100) return 1;
        int seuil = urgent(bits);
        return Math.max(0, usure - seuil) / (100 - seuil) / (MOTEUR.dans(bits) ? 900 : 300);
    }
}
