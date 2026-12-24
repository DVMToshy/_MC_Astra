package fr.pandoramc.agriculture;

import fr.pandoramc.agriculture.AgriReglages.Fiche;
import fr.pandoramc.agriculture.AgriReglages.Page;
import fr.pandoramc.agriculture.AgriReglages.Param;
import fr.pandoramc.guide.Guides;
import fr.pandoramc.guide.Guides.Ligne;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import net.minecraft.world.item.BlockItem;

/** Ce que le guide de l'agriculture ({@code guides/agriculture.json}) cite des réglages de ce serveur. */
final class GuideAgriculture {
    private static final int VERT = 0x3F8F55, OCRE = 0xB07A2E, BLEU = 0x2F78B0, VIOLET = 0x7A5BC0;

    private GuideAgriculture() {}

    static void init() {
        // Chaque réglage se cite par sa clé : {general.tout.tenue}, {engrais.fumier.effet}…
        for (Page p : AgriReglages.PAGES) for (Fiche f : p.fiches()) for (Param x : f.params()) {
            String cle = AgriReglages.cle(p.id(), f.id(), x.id());
            Guides.valeur(cle, () -> x.texte(AgriReglages.v(p.id(), f.id(), x.id())));
            Guides.condition(cle, () -> AgriReglages.v(p.id(), f.id(), x.id()) > 0);
        }
        Guides.liste("agri.legumes", () -> plantes(p -> !p.champignon));
        Guides.liste("agri.champignons", () -> plantes(p -> p.champignon));
        Guides.liste("agri.bacs", () -> {
            List<Ligne> l = new ArrayList<>();
            for (Bac b : Bac.values()) if (b.v("actif") > 0) {
                int seche = b.v("seche"), vite = b.v("vitesse");
                List<String> t = new ArrayList<>();
                if (Plante.item(b.id()) instanceof BlockItem i && i.getBlock() instanceof BacBlock bloc) t.add(bloc.places().length + " plants");
                t.add(b.blocs == 1 ? "1 bloc" : b.blocs + " blocs");
                if (seche < 100) t.add("garde mieux l'eau");
                if (seche > 100) t.add("sèche plus vite");
                if (vite != 100) t.add("pousse à " + vite + " %");
                if (b.v("conso") > 0) t.add("courant " + texte("bacs", b.id(), "conso"));
                if (b.sansTerreau()) t.add("sans terreau");
                l.add(new Ligne(List.of(b.id()), b.nom, VERT, String.join(", ", t) + "."));
            }
            return l;
        });
        Guides.liste("agri.lampes", () -> {
            List<Ligne> l = new ArrayList<>();
            for (Materiel m : Materiel.values()) if (m.genre == Materiel.Genre.LAMPE && m.v("actif") > 0) {
                l.add(new Ligne(List.of(m.id()), m.nom, OCRE, "Lumière " + texte("lampes", m.id(), "lumiere").toLowerCase(Locale.ROOT) + " sur " + m.v("bacs") + (m.v("bacs") > 1 ? " blocs" : " bloc")
                        + ". Courant : " + texte("lampes", m.id(), "conso") + "."
                        + (m.v("vitesse") > 0 ? " Pousse +" + m.v("vitesse") + " %." : "") + (m.v("seche") > 0 ? " Sèche +" + m.v("seche") + " %." : "") + (m.v("grille") > 0 ? " Peut griller." : "")));
            }
            return l;
        });
        Guides.liste("agri.traits", () -> {
            List<Ligne> l = new ArrayList<>();
            for (Trait t : Trait.values()) if (t.v("actif") > 0) l.add(new Ligne(List.of(t.donneur), t.nom, VIOLET, t.texte + ". " + t.reglage + " : " + texte("ogm", t.id(), "effet") + "."));
            return l;
        });
        Guides.liste("agri.chenilles", Chenilles::menus);
        Guides.liste("agri.etats", () -> List.of(
                etat("Feuilles molles et jaunies", "Trop sec. Arrose. Meurt après {mort_sec}.", "mort_sec", OCRE),
                etat("Feuilles sombres, sol détrempé", "Trop d'eau. N'arrose plus. Meurt après {mort_noye}.", "mort_noye", BLEU),
                etat("Feuilles sombres, il pleut", "La pluie dure trop. Mets un toit. Meurt après {mort_pluie}.", "mort_pluie", BLEU),
                etat("Plante bleue et givrée", "Il neige dessus. Mets un toit, elle dégèle. Meurt après {mort_gel}.", "mort_gel", 0x3F8FB0),
                etat("Plante pâle et maigre", "Pas de lumière. Ajoute une lampe. Meurt après {mort_pale}.", "mort_pale", 0x8A8A4A),
                etat("Bords bruns et secs", "Trop de lumière, ou deux engrais. Meurt après {mort_brule}.", "mort_brule", 0xB0522E),
                etat("Taches de moisissure", "Malade. Coupe avec des ciseaux ou un couteau. Meurt après {mort_malade}.", "mort_malade", VERT)));
    }

    private static Ligne etat(String nom, String texte, String delai, int couleur) {
        int v = AgriReglages.g(delai);
        return new Ligne(List.of(), nom, couleur, v == 0 ? texte.substring(0, texte.indexOf(" Meurt")) + " Ne meurt pas." : texte.replace("{" + delai + "}", v + " min"));
    }

    private static List<Ligne> plantes(Predicate<Plante> garde) {
        List<Ligne> l = new ArrayList<>();
        for (Plante p : Plante.values()) if (garde.test(p) && p.v("actif") > 0) {
            int min = p.v("min"), max = Math.max(min, p.v("max")), eau = p.v("eau");
            l.add(new Ligne(List.of(p.recolte), p.nom, p.champignon ? VIOLET : VERT, (p.v("lumiere") == 0 ? "Ombre" : "Lumière " + texte("plantes", p.id(), "lumiere").toLowerCase(Locale.ROOT))
                    + ". " + p.v("minutes") + " min. Donne " + (min == max ? "" + max : min + " à " + max) + "." + (eau > 110 ? " Boit beaucoup." : eau < 90 ? " Boit peu." : "")));
        }
        return l;
    }

    private static String texte(String page, String fiche, String param) {
        for (Page p : AgriReglages.PAGES) if (p.id().equals(page)) for (Fiche f : p.fiches()) if (f.id().equals(fiche)) for (Param x : f.params()) {
            if (x.id().equals(param)) return x.texte(AgriReglages.v(page, fiche, param));
        }
        return "";
    }
}
