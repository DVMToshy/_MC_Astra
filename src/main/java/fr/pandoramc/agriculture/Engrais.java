package fr.pandoramc.agriculture;

import fr.pandoramc.food.Expiry;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

/** Les engrais : un bloc qui garde des doses, et ce qu'une dose fait dans un bac (F6 › Systèmes › Agriculture › Engrais). */
public enum Engrais {
    COMPOSTEUR("Composteur", "dose_de_compost", "Aliments pourris, légumes", 8, 0, 2, 10, 100, 0, false),
    SEAU_DE_CENDRE("Seau de cendre", "dose_de_cendre", "Charbon", 8, 8, 1, 0, 25, 0, false, Plante.TOMATE, Plante.COURGETTE, Plante.CAROTTE, Plante.OIGNON),
    FUMIER("Brouette de fumier", "dose_de_fumier", "Des bêtes à côté", 12, 12, 0, 10, 25, 24, false, Plante.POMME_DE_TERRE, Plante.HARICOT, Plante.PETIT_POIS, Plante.LENTILLE, Plante.LAITUE, Plante.CONCOMBRE, Plante.MAIS),
    ENGRAIS_CHIMIQUE("Engrais chimique", "dose_d_engrais_chimique", "Rien : sac à racheter", 16, 16, 0, 0, 100, 0, true),
    PURIN_DE_FOUGERE("Tonnelet de purin", "dose_de_purin", "Feuilles de fougère", 8, 0, 3, 5, 120, 24, true);

    public final String nom, dose;
    /** Ce qu'on y met pour avoir des doses. */
    public final String entree;
    /** Doses gardées, doses d'un bloc neuf, déchets et minutes pour une dose ; effet (% ou minutes) ; distance d'où il attire des bêtes. */
    final int doses, neuf, dechets, minutes, effet, attire;
    /** Utile aussi sans terreau (bacs hydroponiques). */
    final boolean sansTerreau;
    /** Plantes qui en profitent ; vide : toutes. */
    final Set<Plante> pour;

    Engrais(String nom, String dose, String entree, int doses, int neuf, int dechets, int minutes, int effet, int attire, boolean sansTerreau, Plante... pour) {
        this.nom = nom;
        this.dose = dose;
        this.entree = entree;
        this.doses = doses;
        this.neuf = neuf;
        this.dechets = dechets;
        this.minutes = minutes;
        this.effet = effet;
        this.attire = attire;
        this.sansTerreau = sansTerreau;
        this.pour = pour.length == 0 ? EnumSet.noneOf(Plante.class) : EnumSet.of(pour[0], pour);
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public int v(String param) {
        return AgriReglages.v("engrais", id(), param);
    }

    /** Se donne aux plants, une seule fois par pousse (le compost et le purin vont au bac entier). */
    boolean auPlant() {
        return this != COMPOSTEUR && this != PURIN_DE_FOUGERE;
    }

    boolean profite(Plante p) {
        return pour.isEmpty() || pour.contains(p);
    }

    /** Déchets que vaut cet item dans ce bloc ; 0 : refusé. */
    int apport(ItemStack s) {
        return switch (this) {
            case COMPOSTEUR -> s.is(Expiry.ROTTEN_FOOD.get()) || Plante.deRecolte(s) != null ? 1 : 0;
            case SEAU_DE_CENDRE -> s.is(Items.CHARCOAL) || s.is(Items.COAL) ? 1 : ArrosoirItem.est(s, "sac_de_charbon") ? 8 : 0;
            case PURIN_DE_FOUGERE -> ArrosoirItem.est(s, "feuille_de_fougere") || ArrosoirItem.est(s, "crosse_de_fougere") ? 1 : 0;
            default -> 0;
        };
    }

    @Nullable
    static Engrais deDose(ItemStack s) {
        if (s.isEmpty()) return null;
        for (Engrais e : values()) if (ArrosoirItem.est(s, e.dose)) return e;
        return null;
    }

    @Nullable
    static Engrais parId(String id) {
        for (Engrais e : values()) if (e.id().equals(id)) return e;
        return null;
    }
}
