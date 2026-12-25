package fr.pandoramc.atelier;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import fr.pandoramc.armes.Composants.Ingredient;
import fr.pandoramc.armes.Composants.Recette;
import fr.pandoramc.atelier.Atelier.Dossier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;

/**
 * Les étapes du travail à chaque table, dans l'ordre (la forge a les siennes, {@link Forge}). Aux tables de {@link #NOUVELLES}, elles se
 * déduisent de l'objet et de ses ingrédients ({@link Matiere}) : une recette ajoutée au F6 a tout de suite les siennes. Les règles de
 * chaque étape sont dans client.Taches (tables nouvelles) et client.Etabli.
 */
public final class Etapes {
    /**
     * {@code icone} : nom de l'étape et de son dessin ; {@code coups} : gestes réussis pour passer à la suivante ; le son s'entend autour de
     * la table ; {@code sujet} : l'ingrédient travaillé, ou vide.
     */
    public record Etape(String icone, String nom, int coups, SoundEvent son, float volume, float ton, String sujet) {
        Etape(String icone, String nom, int coups, SoundEvent son, float volume, float ton) {
            this(icone, nom, coups, son, volume, ton, "");
        }
    }

    /** Les tables où les étapes dépendent de l'objet fabriqué. */
    private static final Set<Dossier> NOUVELLES = EnumSet.of(Dossier.MENUISIER);
    private static final int MIN = 3, MAX = 6;

    private static final Map<Dossier, List<Etape>> TOUTES = new EnumMap<>(Dossier.class);

    static {
        TOUTES.put(Dossier.COUTURE, List.of(
                new Etape("couper", "Couper le tissu", 2, SoundEvents.SHEEP_SHEAR, 0.7F, 1),
                new Etape("epingler", "Épingler", 3, SoundEvents.WOOL_PLACE, 0.7F, 1.5F),
                new Etape("piquer", "Piquer à la machine", 2, SoundEvents.WOOL_HIT, 0.8F, 1.2F),
                new Etape("coudre", "Finir à la main", 3, SoundEvents.ARMOR_EQUIP_LEATHER.value(), 0.7F, 1.4F),
                new Etape("repasser", "Repasser", 1, SoundEvents.FIRE_EXTINGUISH, 0.4F, 1.4F)));
        TOUTES.put(Dossier.PHARMACIE, List.of(
                new Etape("peser", "Peser les poudres", 2, SoundEvents.SAND_PLACE, 0.6F, 1.4F),
                new Etape("broyer", "Broyer", 2, SoundEvents.GRINDSTONE_USE, 0.4F, 1.5F),
                new Etape("verser", "Verser les solutions", 3, SoundEvents.BOTTLE_FILL, 0.8F, 1),
                new Etape("chauffer", "Chauffer le mélange", 1, SoundEvents.BREWING_STAND_BREW, 0.8F, 1),
                new Etape("filtrer", "Filtrer", 2, SoundEvents.POINTED_DRIPSTONE_DRIP_WATER, 1, 1.2F)));
        TOUTES.put(Dossier.MUNITIONS, List.of(
                new Etape("ecouvillonner", "Nettoyer les douilles", 2, SoundEvents.BRUSH_GENERIC, 0.8F, 1.2F),
                new Etape("amorcer", "Placer les amorces", 3, SoundEvents.LEVER_CLICK, 0.7F, 1.6F),
                new Etape("doser", "Doser la poudre", 3, SoundEvents.SAND_PLACE, 0.6F, 1.2F),
                new Etape("poser", "Poser les ogives", 3, SoundEvents.CHAIN_PLACE, 0.7F, 1.5F),
                new Etape("sertir", "Sertir à la presse", 2, SoundEvents.PISTON_EXTEND, 0.4F, 1.3F)));
        TOUTES.put(Dossier.ELECTRONIQUE, List.of(
                new Etape("denuder", "Dénuder les fils", 3, SoundEvents.WOOL_BREAK, 0.6F, 1.6F),
                new Etape("composants", "Placer les pièces", 3, SoundEvents.LEVER_CLICK, 0.6F, 1.8F),
                new Etape("souder", "Souder", 3, SoundEvents.LAVA_EXTINGUISH, 0.25F, 1.8F),
                new Etape("cabler", "Brancher les fils", 3, SoundEvents.COMPARATOR_CLICK, 0.8F, 1.3F),
                new Etape("tester", "Régler le signal", 2, SoundEvents.NOTE_BLOCK_BIT.value(), 0.6F, 1.4F)));
        TOUTES.put(Dossier.MECANICIEN, List.of(
                new Etape("degripper", "Enlever la rouille", 1, SoundEvents.BRUSH_GRAVEL, 0.9F, 1.2F),
                new Etape("engrenages", "Monter les engrenages", 3, SoundEvents.CHAIN_PLACE, 0.8F, 0.8F),
                new Etape("visser", "Visser le couvercle", 3, SoundEvents.CHAIN_STEP, 0.9F, 1.4F),
                new Etape("serrer", "Serrer les boulons", 3, SoundEvents.ANVIL_PLACE, 0.2F, 1.8F),
                new Etape("demarrer", "Lancer le moteur", 2, SoundEvents.MINECART_RIDING, 0.6F, 1.2F)));
        TOUTES.put(Dossier.FORTUNE, List.of(
                new Etape("trier", "Trier la ferraille", 3, SoundEvents.CHAIN_HIT, 0.7F, 1.2F),
                new Etape("redresser", "Redresser la tôle", 3, SoundEvents.ANVIL_LAND, 0.2F, 1.6F),
                new Etape("percer", "Percer", 2, SoundEvents.GRINDSTONE_USE, 0.4F, 1.3F),
                new Etape("enrouler", "Bander le montage", 2, SoundEvents.WOOL_PLACE, 0.8F, 1.3F),
                new Etape("nouer", "Attacher", 2, SoundEvents.LEASH_KNOT_PLACE, 0.9F, 1)));
    }

    private Etapes() {
    }

    /** Les étapes de cette table (vide pour la forge). */
    public static List<Etape> de(Dossier d) {
        return TOUTES.getOrDefault(d, List.of());
    }

    static int coups(List<Etape> l) {
        return l.stream().mapToInt(Etape::coups).sum();
    }

    /** Le rang de l'étape en cours après {@code faits} gestes réussis (la dernière quand tout est fini). */
    public static int rang(List<Etape> l, int faits) {
        for (int i = 0; i < l.size(); i++) if ((faits -= l.get(i).coups()) < 0) return i;
        return l.size() - 1;
    }

    /** Gestes réussis avant le début de cette étape. */
    public static int debut(Dossier d, int rang) {
        return coups(de(d).subList(0, rang));
    }

    // ---- étapes selon l'objet ----

    /** Toutes les étapes possibles ; le nombre est l'importance : s'il y en a trop, les plus petites sautent. */
    private record Modele(Etape etape, int poids) {
    }

    private static final Map<String, Modele> MODELES = new HashMap<>();

    private static void modele(int poids, String icone, String nom, int coups, SoundEvent son, float volume, float ton) {
        MODELES.put(icone, new Modele(new Etape(icone, nom, coups, son, volume, ton), poids));
    }

    static {
        modele(4, "tracer", "Tracer la forme", 2, SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, 0.6F, 1.3F);
        modele(9, "scier", "Scier", 3, SoundEvents.WOOD_BREAK, 0.8F, 0.9F);
        modele(9, "couper", "Couper aux ciseaux", 3, SoundEvents.SHEEP_SHEAR, 0.7F, 1);
        modele(9, "cisailler", "Couper à la cisaille", 3, SoundEvents.CHAIN_BREAK, 0.8F, 0.9F);
        modele(9, "tailler", "Tailler au couteau", 1, SoundEvents.AXE_STRIP, 0.8F, 1.1F);
        modele(8, "tronconner", "Couper le tuyau", 1, SoundEvents.GRINDSTONE_USE, 0.4F, 1.5F);
        modele(3, "limer", "Limer les bords", 1, SoundEvents.GRINDSTONE_USE, 0.35F, 1.7F);
        modele(5, "poncer", "Poncer", 1, SoundEvents.BRUSH_SAND, 0.9F, 1.2F);
        modele(4, "vernir", "Vernir", 1, SoundEvents.HONEY_BLOCK_SLIDE, 0.7F, 1.2F);
        modele(6, "derouiller", "Enlever la rouille", 1, SoundEvents.BRUSH_GRAVEL, 0.9F, 1.2F);
        modele(5, "redresser", "Redresser au marteau", 3, SoundEvents.ANVIL_LAND, 0.2F, 1.6F);
        modele(2, "percer", "Percer", 2, SoundEvents.GRINDSTONE_USE, 0.4F, 1.3F);
        modele(8, "clouer", "Clouer", 3, SoundEvents.WOOD_HIT, 1, 0.8F);
        modele(8, "visser", "Visser", 3, SoundEvents.CHAIN_STEP, 0.9F, 1.4F);
        modele(8, "boulonner", "Serrer les boulons", 2, SoundEvents.ANVIL_PLACE, 0.2F, 1.8F);
        modele(7, "coller", "Coller", 1, SoundEvents.HONEY_BLOCK_PLACE, 0.8F, 1.2F);
        modele(8, "nouer", "Attacher à la corde", 2, SoundEvents.LEASH_KNOT_PLACE, 0.9F, 1);
        modele(8, "bander", "Serrer au ruban adhésif", 2, SoundEvents.WOOL_PLACE, 0.8F, 1.3F);
        modele(8, "coudre", "Coudre à la main", 3, SoundEvents.ARMOR_EQUIP_LEATHER.value(), 0.7F, 1.4F);
        modele(6, "monter", "Monter :", 1, SoundEvents.CHAIN_PLACE, 0.8F, 1);
        modele(6, "affuter", "Affûter la lame", 1, SoundEvents.GRINDSTONE_USE, 0.5F, 1.4F);
        modele(4, "polir", "Astiquer au chiffon", 1, SoundEvents.WOOL_STEP, 0.9F, 1.3F);
    }

    /** Pendant la construction : dans l'ordre, une étape une seule fois sauf « monter ». */
    private static final class Suite {
        private final List<Etape> l = new ArrayList<>();

        Suite plus(String icone) {
            return plus(icone, 0, "");
        }

        /** {@code coups} : 0, comme d'habitude. */
        Suite plus(String icone, int coups, String sujet) {
            if (!icone.equals("monter") && l.stream().anyMatch(e -> e.icone().equals(icone))) return this;
            Etape m = MODELES.get(icone).etape();
            l.add(new Etape(icone, m.nom(), coups == 0 ? m.coups() : coups, m.son(), m.volume(), m.ton(), sujet));
            return this;
        }

        List<Etape> fin(String... remplir) {
            for (String r : remplir) if (l.size() < MIN) plus(r);
            while (l.size() > MAX) {
                int i = 0;
                for (int k = 1; k < l.size(); k++) if (MODELES.get(l.get(k).icone()).poids() <= MODELES.get(l.get(i).icone()).poids()) i = k;
                l.remove(i);
            }
            return List.copyOf(l);
        }
    }

    /** Les étapes pour fabriquer cet objet à cette table (vide pour la forge) : les mêmes pour le serveur et pour le joueur. */
    public static List<Etape> pour(Dossier d, Recette r) {
        return NOUVELLES.contains(d) ? atelier(d, r) : de(d);
    }

    public static boolean nouvelle(Dossier d) {
        return NOUVELLES.contains(d);
    }

    /** L'étape découpe-t-elle l'objet dans une plaque ? */
    public static boolean decoupe(String icone) {
        return icone.equals("scier") || icone.equals("couper") || icone.equals("cisailler");
    }

    /** La matière dont est faite la pièce au début : bois, toile, cuir ou tole. */
    public static String matiere(Dossier d, Recette r) {
        Matiere m = principale(d, r);
        if (m == null && metal(r)) return "tole";
        return switch (m == null ? defaut(d) : m) {
            case TISSU -> "toile";
            case CUIR, CAOUTCHOUC -> "cuir";
            case TOLE, FERRAILLE, TUYAU, LAME -> "tole";
            default -> "bois";
        };
    }

    /** Un tuyau, de la ferraille ou une lame, sans rien à découper. */
    private static boolean metal(Recette r) {
        return r.ingredients().stream().map(i -> Matiere.de(i.item())).anyMatch(m -> m == Matiere.TUYAU || m == Matiere.FERRAILLE || m == Matiere.LAME);
    }

    private static Matiere defaut(Dossier d) {
        return switch (d) {
            case COUTURE -> Matiere.TISSU;
            case MENUISIER -> Matiere.BOIS;
            default -> Matiere.TOLE;
        };
    }

    /** Ce qui se découpe à la forme de l'objet : d'abord la matière du métier, puis la première de la recette. */
    private static Matiere principale(Dossier d, Recette r) {
        List<Matiere> l = r.ingredients().stream().map(i -> Matiere.de(i.item())).filter(Matiere::forme).toList();
        Matiere metier = defaut(d);
        if (l.contains(metier)) return metier;
        if (metier == Matiere.BOIS && l.contains(Matiere.BRANCHE)) return Matiere.BRANCHE;
        if (metier == Matiere.TISSU && l.contains(Matiere.CUIR)) return Matiere.CUIR;
        return l.isEmpty() ? null : l.get(0);
    }

    private static List<Etape> atelier(Dossier d, Recette r) {
        Suite s = new Suite();
        Matiere base = principale(d, r);
        boolean lame = Matiere.lame(r.item());
        // préparer les ingrédients
        for (Ingredient i : r.ingredients()) switch (Matiere.de(i.item())) {
            case FERRAILLE -> s.plus("derouiller", 0, i.item()).plus("redresser", 0, i.item());
            case TUYAU -> s.plus("tronconner", 0, i.item());
            default -> {
            }
        }
        // donner sa forme à la pièce
        if (base != null) switch (base) {
            case BOIS -> s.plus("tracer").plus("scier").plus("poncer");
            case BRANCHE -> s.plus("tailler");
            case TISSU, CUIR, CAOUTCHOUC -> s.plus("tracer").plus("couper");
            case TOLE -> s.plus("tracer").plus("cisailler").plus("limer");
            default -> {
            }
        }
        // assembler, dans l'ordre de la recette
        boolean trous = r.ingredients().stream().map(i -> Matiere.de(i.item())).anyMatch(m -> m == Matiere.VIS || m == Matiere.BOULONS);
        if (trous) s.plus("percer");
        boolean premier = true;
        for (Ingredient i : r.ingredients()) {
            Matiere m = Matiere.de(i.item());
            int n = Math.clamp(i.nombre(), 2, 4);
            switch (m) {
                case CLOUS -> s.plus("clouer", n, "");
                case VIS -> s.plus("visser", Math.min(3, n), "");
                case BOULONS -> s.plus("boulonner", 2, "");
                case COLLE -> s.plus("coller");
                case CORDE -> s.plus("nouer");
                case ADHESIF -> s.plus("bander");
                case FIL, AIGUILLE -> s.plus("coudre");
                case FERRAILLE, TUYAU -> {
                    // déjà travaillé ; il se monte s'il s'ajoute à une autre matière
                    if (base != null && base != m) s.plus("monter", 0, i.item());
                }
                default -> {
                    if (m == base && premier) premier = false;
                    else s.plus("monter", Math.clamp(i.nombre(), 1, 2), i.item());
                }
            }
        }
        // finir
        if (lame) s.plus("affuter");
        if (base == Matiere.BOIS || base == Matiere.BRANCHE || base == null && d == Dossier.MENUISIER && !metal(r)) return s.plus("vernir").fin("poncer", "clouer");
        return s.fin("polir", "bander", "percer");
    }
}
