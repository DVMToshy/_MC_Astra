package fr.pandoramc.atelier;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import fr.pandoramc.armes.Composants;
import fr.pandoramc.armes.Composants.Ingredient;
import fr.pandoramc.armes.Composants.Recette;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;

/**
 * Ce que l'on récupère en démontant un objet à la table de désassemblage, et ses chances de réussite : réglé dans F6 › Systèmes ›
 * Craft › Désassemblage. Le travail lui-même passe par {@link Atelier} (dossier DEMONTAGE) : une fiche s'y lit comme une recette dont
 * le seul ingrédient est l'objet démonté. Le tirage se fait une fois l'objet ouvert, avant de sortir les pièces. Une sauvegarde ne
 * garde que ce qu'un admin a changé des fiches livrées avec le mod.
 */
public final class Demontage {
    public static final int MAX_FICHES = 2048, MAX_BUTINS = 9;
    /** Les erreurs ne font pas descendre les chances de réussite plus bas (en %). */
    private static final int CHANCE_MIN = 5;
    public static final int MAX_PAR_ERREUR = 50, MAX_ERREURS = 6, MAX_ECART = 50;
    /** Le niveau de la meilleure table : elle démonte tout. */
    public static final int NIVEAU_MAX = 2;

    /**
     * Pour tous les objets : ce que chaque erreur retire de chances (en %), et le nombre d'erreurs qui casse l'objet ; {@code malus} et
     * {@code bonus} : chances perdues à la table de niveau 1 et gagnées à celle de niveau 2 ; {@code enPlus} : au niveau 2, la chance (en %)
     * de récupérer un exemplaire de plus de chaque pièce obtenue.
     */
    public record Regles(int parErreur, int erreurs, int malus, int bonus, int enPlus) {
        public Regles {
            malus = Math.clamp(malus, 0, MAX_ECART);
            bonus = Math.clamp(bonus, 0, MAX_ECART);
            enPlus = Math.clamp(enPlus, 0, 100);
            parErreur = Math.clamp(parErreur, 0, MAX_PAR_ERREUR);
            erreurs = Math.clamp(erreurs, 1, MAX_ERREURS);
        }
    }

    public static final Regles REGLES_DE_BASE = new Regles(10, 4, 15, 10, 30);

    /** Début du message quand l'objet cède : le client le montre en morceaux. */
    public static final String CASSE = "Cassé ! ";

    /** {@code chance} : en %, une fois l'objet ouvert sans le casser. */
    public record Butin(String item, int nombre, int chance) {
    }

    /** Un geste du mini-jeu ({@link #GESTES}) et combien de fois le réussir. */
    public record Geste(String etape, int fois) {
    }

    /** Les gestes possibles pour ouvrir un objet, dans l'ordre où ils se jouent ; les pièces se récupèrent toujours ensuite. */
    public static final List<String> GESTES = List.of("devisser", "decoudre", "casser", "forcer");
    public static final int MAX_FOIS = 4;

    /** {@code niveau} : la plus petite table qui le démonte. {@code gestes} : le mini-jeu choisi par un admin ; vide = d'après les pièces. {@code reussite} : chances en % d'ouvrir l'objet sans le casser ; {@code temps} : secondes de travail au moins. */
    public record Fiche(String item, int reussite, int temps, List<Butin> butins, List<Geste> gestes, int niveau) {
        /** Les gestes à jouer, choisis ou déduits des pièces. */
        List<Geste> aJouer() {
            return gestes.isEmpty() ? Etapes.gestes(butins) : gestes;
        }

        Recette recette() {
            return new Recette(item, 1, temps, List.of(new Ingredient(item, 1)));
        }

        /** Les chances à une table de ce niveau, après ces erreurs. */
        public int chances(int table, int erreurs) {
            int r = Math.clamp(table < NIVEAU_MAX ? reussite - regles.malus() : reussite + regles.bonus(), Math.min(CHANCE_MIN, reussite), 100);
            return erreurs == 0 ? r : Math.max(Math.min(CHANCE_MIN, r), r - erreurs * regles.parErreur());
        }

        /** Ce qu'on sort de l'objet pendant le travail : trois sortes de pièces au plus, les plus sûres d'abord. */
        public List<Butin> visibles() {
            return butins.stream().filter(b -> !Composants.stack(b.item(), 1).isEmpty()).sorted((a, b) -> b.chance() - a.chance()).limit(3).toList();
        }
    }

    /** Trop compliqués ou trop solides pour la table de fortune du niveau 1 : électronique, protections, armes. */
    private static final Set<String> APPAREILS = Set.of("telephone_casse", "manette_cassee", "baladeur_cassette", "seche_cheveux", "disque_dur", "carte_mere", "radio", "camera", "ventilateur",
            "masque_perce", "bouclier_brise", "gilet_crible", "pistolet_detruit", "mitraillette_detruite", "fusil_detruit", "arme_lourde_detruite");

    /** Les fiches livrées avec le mod, par objet : celles écrites ici, puis celles de data/pandoramc/desassemblage_de_base.txt. */
    private static final Map<String, Fiche> DEFAUTS = new LinkedHashMap<>();
    /** Celles que connaissent les sauvegardes d'avant le fichier, qui gardaient la liste entière. */
    private static final Set<String> ANCIENS;

    static {
        premieres().forEach(f -> DEFAUTS.put(f.item(), f));
        ANCIENS = Set.copyOf(DEFAUTS.keySet());
        for (String l : Base.lignes("desassemblage_de_base")) {
            Fiche f = ligne(l.split(" "));
            DEFAUTS.putIfAbsent(f.item(), f);
        }
    }

    private static volatile Regles regles = REGLES_DE_BASE;
    private static volatile Map<String, Fiche> parObjet = DEFAUTS;
    private static volatile List<Fiche> fiches = List.copyOf(DEFAUTS.values());
    private static volatile List<Recette> recettes = fiches.stream().map(Fiche::recette).toList();

    private Demontage() {
    }

    public static List<Fiche> fiches() {
        return fiches;
    }

    public static Regles regles() {
        return regles;
    }

    static List<Recette> recettes() {
        return recettes;
    }

    public static Fiche fiche(String item) {
        return parObjet.get(item);
    }

    /** La fiche de cet objet livrée avec le mod, ou null. */
    public static Fiche base(String item) {
        return DEFAUTS.get(item);
    }

    /** Cet objet se démonte-t-il à une table de ce niveau ? */
    public static boolean permis(String item, int table) {
        Fiche f = fiche(item);
        return f == null || f.niveau() <= table;
    }

    /** Les fiches et les règles livrées avec le mod. */
    static void defaut() {
        remplacer(DEFAUTS.values(), REGLES_DE_BASE);
    }

    static void remplacer(CompoundTag tag) {
        remplacer(read(tag), tag.contains("Erreurs") ? new Regles(tag.getInt("ParErreur"), tag.getInt("Erreurs"), entier(tag, "Malus", REGLES_DE_BASE.malus()),
                entier(tag, "Bonus", REGLES_DE_BASE.bonus()), entier(tag, "EnPlus", REGLES_DE_BASE.enPlus())) : REGLES_DE_BASE);
    }

    /** Une valeur ajoutée après coup : absente des anciennes sauvegardes. */
    private static int entier(CompoundTag tag, String nom, int sinon) {
        return tag.contains(nom) ? tag.getInt(nom) : sinon;
    }

    private static void remplacer(Collection<Fiche> l, Regles r) {
        Map<String, Fiche> m = new LinkedHashMap<>();
        l.forEach(f -> m.put(f.item(), f));
        regles = r;
        parObjet = m;
        fiches = List.copyOf(l);
        recettes = fiches.stream().map(Fiche::recette).toList();
    }

    /** Les objets récupérés cette fois, à une table de ce niveau. */
    static List<Ingredient> tirer(Fiche f, int table, RandomSource hasard) {
        List<Ingredient> out = new ArrayList<>();
        for (Butin b : f.butins()) {
            int n = 0;
            for (int i = 0; i < b.nombre(); i++) if (hasard.nextInt(100) < b.chance()) n++;
            if (n > 0 && table >= NIVEAU_MAX && hasard.nextInt(100) < regles.enPlus()) n++;
            if (n > 0) out.add(new Ingredient(b.item(), n));
        }
        return out;
    }

    // ---- fiches de départ ----

    /** {@code butins} : objet, quantité, et la chance en % quand elle n'est pas de 100 (« 1/30 » : un, avec 30 %). */
    private static Fiche f(String item, int reussite, int temps, Object... butins) {
        List<Butin> l = new ArrayList<>();
        for (int i = 0; i < butins.length; i += 2) {
            String[] n = String.valueOf(butins[i + 1]).split("/");
            l.add(new Butin("pandoramc:" + butins[i], Integer.parseInt(n[0]), n.length > 1 ? Integer.parseInt(n[1]) : 100));
        }
        return new Fiche("pandoramc:" + item, reussite, temps, List.copyOf(l), List.of(), APPAREILS.contains(item) ? NIVEAU_MAX : 1);
    }

    /** Une ligne du fichier : objet, niveau, réussite, temps, puis les pièces « item*nombre » ou « item*nombre/chance ». */
    private static Fiche ligne(String[] m) {
        List<Butin> l = Arrays.stream(m).skip(4).map(s -> {
            String[] b = s.split("[*/]");
            return new Butin(Base.id(b[0]), Integer.parseInt(b[1]), b.length > 2 ? Integer.parseInt(b[2]) : 100);
        }).toList();
        return new Fiche(Base.id(m[0]), Integer.parseInt(m[2]), Integer.parseInt(m[3]), l, List.of(), Integer.parseInt(m[1]));
    }

    /** Les objets « à démonter » du mod, et ce qui traîne de cassé ou d'usé. */
    private static List<Fiche> premieres() {
        return List.of(
                // tissus
                f("ballot_de_vetements", 90, 8, "tissu_sale", 2, "toile_de_jean", 1, "boutons", 1, "bobine_de_fil", 1),
                f("couverture_mitee", 90, 6, "laine", 3),
                f("oreiller_eventre", 95, 5, "ouate", 2, "tissu", 1),
                f("peluche_abimee", 90, 5, "ouate", 1, "fourrure", 1, "boutons", 1),
                f("manteau_mite", 80, 8, "fourrure", 2, "boutons", 1),
                f("valise_cassee", 80, 8, "toile_epaisse", 2, "fermeture_eclair", 1, "boucle_metallique", 1),
                f("parapluie_casse", 85, 6, "bache", 1, "bobine_de_fil_de_fer", 1),
                f("ceinture_de_securite", 90, 5, "sangle", 2, "boucle_metallique", 1),
                f("chaussure_depareillee", 85, 6, "semelle_en_caoutchouc", 1, "lacets", 1),
                f("chambre_a_air", 95, 5, "elastique", 2, "caoutchouc", 1),
                f("ballon_creve", 90, 5, "cuir_tanne", 1, "caoutchouc", 1),
                f("tapis_de_gym", 95, 5, "plaque_de_mousse", 2),
                f("parachute_dechire", 70, 12, "toile_camouflage", 2, "sangle", 1, "corde", 1),
                // sport et chantier
                f("casque_fendu", 80, 6, "plastique_dur", 1, "sangle", 1),
                f("patin_casse", 80, 7, "plastique_dur", 1, "roulement_a_billes", 1, "bande_agrippante", 1),
                f("cone_de_chantier", 90, 5, "plastique_dur", 1, "bande_reflechissante", 1),
                // appareils
                f("reveil_casse", 70, 8, "mecanisme_de_montre", 1, "ressort", 1, "pile", 1),
                f("telephone_casse", 60, 10, "circuit_imprime", 1, "ecran_lcd", 1, "chute_d_or", "1/20"),
                f("manette_cassee", 75, 8, "circuit_electrique", 1, "plastique_dur", 1, "vis", 2),
                f("baladeur_cassette", 70, 8, "petit_moteur_electrique", 1, "courroie", 1, "haut_parleur", 1),
                f("seche_cheveux", 75, 8, "petit_moteur_electrique", 1, "fil_electrique", 1, "plastique_dur", 1),
                f("disque_dur", 65, 9, "aimant", 1, "roulement_a_billes", 1, "vis", 2),
                f("carte_mere", 60, 10, "circuit_avance", 1, "chute_d_or", "1/30"),
                f("grille_pain", 80, 8, "chute_de_tole", 1, "ressort", 1, "fil_electrique", 1),
                f("guirlande_electrique", 85, 6, "ampoule", 1, "fil_electrique", 2),
                // vitres et protections
                f("vitre_de_guichet", 70, 7, "plexiglas", 2),
                f("masque_perce", 65, 8, "filtre_de_masque", 1, "plexiglas", 1, "caoutchouc", 1),
                f("bouclier_brise", 65, 10, "plexiglas", 2, "plaque_de_mousse", 1, "sangle", 1),
                f("gilet_crible", 60, 12, "fibre_balistique", 2, "bande_agrippante", 1, "plaque_balistique", "1/25"),
                // métal et bouteilles
                f("casserole_trouee", 95, 5, "chute_de_tole", 2),
                f("trophee_terni", 90, 5, "plaque_de_cuivre", 1),
                f("bijou_casse", 85, 5, "chute_d_or", 1),
                f("cartouche_d_encre", 80, 5, "teinture_noire", "1/60", "teinture_bleue", "1/60"),
                f("bidon_de_javel", 90, 5, "teinture_blanche", 1),
                // objets d'avant et épaves
                f("radio", 70, 9, "circuit_electrique", 1, "haut_parleur", 1, "antenne", 1, "vis", 2),
                f("camera", 60, 10, "circuit_imprime", 1, "ecran_lcd", 1, "vis", 2),
                f("telecommande", 80, 6, "circuit_electrique", 1, "pile", 1),
                f("lampe", 85, 6, "ampoule", 1, "fil_electrique", 1, "interrupteur", 1),
                f("ventilateur", 80, 8, "petit_moteur_electrique", 1, "chute_de_tole", 1, "vis", 2),
                f("conserve_ouverte_1", 95, 4, "chute_de_tole", 1),
                f("conserve_ouverte_2", 95, 4, "chute_de_tole", 1),
                f("conserve_ouverte_3", 95, 4, "chute_de_tole", 1),
                f("pistolet_detruit", 70, 9, "ferraille", 1, "ressort", 1, "vis", 2),
                f("mitraillette_detruite", 70, 10, "ferraille", 1, "tuyau_en_metal", "1/50", "ressort", 1, "vis", 2),
                f("fusil_detruit", 70, 10, "ferraille", 1, "tuyau_en_metal", "1/50", "planche", "1/50", "vis", 2),
                f("arme_lourde_detruite", 65, 12, "ferraille", 2, "tuyau_en_metal", 1, "plaque_de_fer", "1/50", "vis", 2));
    }

    // ---- lecture / écriture (sauvegarde et réseau) ----

    /** Seulement ce qui change des fiches livrées avec le mod, et celles qui sont retirées. */
    public static CompoundTag write(List<Fiche> list, Regles regles) {
        CompoundTag tag = new CompoundTag();
        tag.putBoolean("Differences", true);
        Set<String> gardes = new HashSet<>();
        list.forEach(f -> gardes.add(f.item()));
        ListTag retirees = new ListTag();
        for (String s : DEFAUTS.keySet()) if (!gardes.contains(s)) retirees.add(StringTag.valueOf(s));
        tag.put("Retirees", retirees);
        tag.putInt("ParErreur", regles.parErreur());
        tag.putInt("Erreurs", regles.erreurs());
        tag.putInt("Malus", regles.malus());
        tag.putInt("Bonus", regles.bonus());
        tag.putInt("EnPlus", regles.enPlus());
        ListTag out = new ListTag();
        for (Fiche f : list) {
            if (f.equals(DEFAUTS.get(f.item()))) continue;
            CompoundTag t = new CompoundTag();
            t.putString("Item", f.item());
            t.putInt("Reussite", f.reussite());
            t.putInt("Temps", f.temps());
            t.putInt("Niveau", f.niveau());
            ListTag l = new ListTag();
            for (Butin b : f.butins()) {
                CompoundTag bt = new CompoundTag();
                bt.putString("Item", b.item());
                bt.putInt("Nombre", b.nombre());
                bt.putInt("Chance", b.chance());
                l.add(bt);
            }
            t.put("Butins", l);
            CompoundTag g = new CompoundTag();
            f.gestes().forEach(e -> g.putInt(e.etape(), e.fois()));
            if (!g.isEmpty()) t.put("Gestes", g);
            out.add(t);
        }
        tag.put("Fiches", out);
        return tag;
    }

    private static boolean valide(String id) {
        return !id.isEmpty() && id.length() <= 120 && ResourceLocation.tryParse(id) != null;
    }

    /** Les fiches d'avant les niveaux : celui livré avec le mod, sinon la grande table. */
    private static int niveau(CompoundTag t, String item) {
        if (t.contains("Niveau")) return Math.clamp(t.getInt("Niveau"), 1, NIVEAU_MAX);
        Fiche f = DEFAUTS.get(item);
        return f == null ? NIVEAU_MAX : f.niveau();
    }

    /** Celles d'un admin d'abord, puis celles du mod, à leur place même si un admin les a changées. */
    private static List<Fiche> read(CompoundTag tag) {
        Map<String, Fiche> changees = changees(tag);
        Set<String> retirees = new HashSet<>();
        if (tag.getBoolean("Differences")) tag.getList("Retirees", Tag.TAG_STRING).forEach(t -> retirees.add(t.getAsString()));
        else retirees.addAll(ANCIENS);
        List<Fiche> base = new ArrayList<>();
        for (Fiche f : DEFAUTS.values()) {
            Fiche c = changees.remove(f.item());
            if (c != null) base.add(c);
            else if (!retirees.contains(f.item())) base.add(f);
        }
        List<Fiche> out = new ArrayList<>(changees.values());
        out.addAll(base);
        return out;
    }

    /** Lit et nettoie les fiches écrites : valeurs bornées, un objet et un butin une seule fois. */
    private static Map<String, Fiche> changees(CompoundTag tag) {
        Map<String, Fiche> out = new LinkedHashMap<>();
        for (Tag e : tag.getList("Fiches", Tag.TAG_COMPOUND)) {
            CompoundTag t = (CompoundTag) e;
            String item = t.getString("Item");
            if (out.size() >= MAX_FICHES || !valide(item) || out.containsKey(item)) continue;
            List<Butin> l = new ArrayList<>();
            Set<String> dedans = new HashSet<>();
            for (Tag be : t.getList("Butins", Tag.TAG_COMPOUND)) {
                CompoundTag b = (CompoundTag) be;
                String id = b.getString("Item");
                if (l.size() >= MAX_BUTINS || !valide(id) || !dedans.add(id)) continue;
                l.add(new Butin(id, Math.clamp(b.getInt("Nombre"), 1, Composants.MAX_NOMBRE), Math.clamp(b.getInt("Chance"), 1, 100)));
            }
            CompoundTag g = t.getCompound("Gestes");
            List<Geste> gestes = GESTES.stream().filter(n -> g.getInt(n) > 0).map(n -> new Geste(n, Math.min(g.getInt(n), MAX_FOIS))).toList();
            out.put(item, new Fiche(item, Math.clamp(t.getInt("Reussite"), 1, 100), Math.clamp(t.getInt("Temps"), Composants.MIN_TEMPS, Composants.MAX_TEMPS), List.copyOf(l), gestes, niveau(t, item)));
        }
        return out;
    }
}
