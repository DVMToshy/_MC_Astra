package fr.pandoramc.casino;

import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.nbt.CompoundTag;

/** Les réglages d'une table, changés avec la clé de casino. Chaque table a les siens. */
public final class Reglages {
    /** {@code valeurs} : ce qu'on peut choisir ; {@code noms} : comment c'est écrit (null = le nombre suivi de {@code unite}). */
    public record Reglage(String id, String nom, String detail, int[] valeurs, String[] noms, String unite, int defaut, Set<Jeu> jeux, boolean regle) {
        public boolean oui() {
            return noms == OUI;
        }

        public int rang(int valeur) {
            int mieux = 0;
            for (int i = 0; i < valeurs.length; i++) if (Math.abs(valeurs[i] - valeur) < Math.abs(valeurs[mieux] - valeur)) mieux = i;
            return mieux;
        }

        public String texte(int valeur) {
            return noms != null ? noms[rang(valeur)] : Jetons.texte(valeur) + unite;
        }
    }

    private static final String[] OUI = {"Non", "Oui"};
    private static final int[] BOOL = {0, 1}, MISES = {1, 2, 5, 10, 20, 25, 50, 100, 200, 250, 500, 1000, 2000, 5000, 10000};
    private static final Set<Jeu> TOUS = EnumSet.allOf(Jeu.class), AUTOS = EnumSet.of(Jeu.ROULETTE, Jeu.BACCARA, Jeu.CRAPS, Jeu.GRANDE_ROUE),
            MISE = EnumSet.complementOf(EnumSet.of(Jeu.POKER)), CROUPIER = EnumSet.of(Jeu.BLACKJACK, Jeu.POKER);

    private static final Map<String, Reglage> LISTE = new LinkedHashMap<>();

    private static void r(String id, String nom, String detail, int[] v, String[] noms, String unite, int defaut, Set<Jeu> jeux, boolean regle) {
        LISTE.put(id, new Reglage(id, nom, detail, v, noms, unite, defaut, jeux, regle));
    }

    private static int[] suite(int de, int a, int pas) {
        int[] v = new int[(a - de) / pas + 1];
        for (int i = 0; i < v.length; i++) v[i] = de + i * pas;
        return v;
    }

    static {
        r("ouverte", "Table ouverte", "", BOOL, OUI, "", 1, TOUS, false);
        r("mise_min", "Mise minimum", "", MISES, null, "", 5, MISE, false);
        r("mise_max", "Mise maximum", "Par case", MISES, null, "", 500, MISE, false);
        r("plafond", "Total maximum", "Par joueur et par partie", MISES, null, "", 2000, AUTOS, false);
        r("temps_mise", "Temps pour miser", "Dès la première mise", suite(10, 120, 5), null, " s", 25, AUTOS, false);
        r("temps", "Temps pour décider", "", suite(10, 120, 5), null, " s", 30, CROUPIER, false);
        r("croupier_cle", "Croupier avec clé seulement", "Sinon, tout joueur peut tenir la table", BOOL, OUI, "", 0, CROUPIER, false);
        r("part_croupier", "Part du croupier", "Sur ce que gagne la maison", suite(0, 100, 5), null, " %", 10, CROUPIER, false);

        r("partage", "Partage sur le zéro", "Rouge, pair, manque… : la moitié est rendue", BOOL, OUI, "", 0, EnumSet.of(Jeu.ROULETTE), true);

        Set<Jeu> bj = EnumSet.of(Jeu.BLACKJACK);
        r("bj_paie", "Le blackjack paie", "", new int[] {0, 1, 2}, new String[] {"3 pour 2", "6 pour 5", "1 pour 1"}, "", 0, bj, true);
        r("tire17", "Le croupier tire à 17 souple", "", BOOL, OUI, "", 0, bj, true);
        r("doubler", "Doubler la mise", "", BOOL, OUI, "", 1, bj, true);
        r("separer", "Séparer les paires", "Nombre de fois par joueur", suite(0, 3, 1), null, "", 1, bj, true);
        r("assurance", "Assurance", "", BOOL, OUI, "", 1, bj, true);
        r("paquets", "Jeux de cartes dans le sabot", "", suite(1, 8, 1), null, "", 6, EnumSet.of(Jeu.BLACKJACK, Jeu.BACCARA), true);
        r("paiement_main", "Paiement compté à la main", "Le croupier choisit lui-même les jetons", BOOL, OUI, "", 1, bj, true);

        Set<Jeu> pk = EnumSet.of(Jeu.POKER);
        r("blinde", "Grosse blinde", "La petite en vaut la moitié", new int[] {2, 4, 10, 20, 50, 100, 200, 500, 1000}, null, "", 20, pk, true);
        r("cave_min", "Cave minimum", "En grosses blindes", new int[] {5, 10, 20, 40, 50, 100}, null, "", 20, pk, true);
        r("cave_max", "Cave maximum", "En grosses blindes", new int[] {50, 100, 150, 200, 300, 500}, null, "", 100, pk, true);
        r("commission_pot", "Commission de la maison", "Sur chaque pot où le flop est sorti", suite(0, 10, 1), null, " %", 5, pk, true);
        r("commission_max", "Commission maximum", "Par pot", MISES, null, "", 50, pk, true);

        Set<Jeu> ba = EnumSet.of(Jeu.BACCARA);
        r("commission", "Commission sur le banquier", "", suite(2, 10, 1), null, " %", 5, ba, true);
        r("egalite", "L'égalité paie", "", new int[] {8, 9}, null, " pour 1", 8, ba, true);
        r("paires", "Mises sur les paires", "", BOOL, OUI, "", 1, ba, true);

        r("champ12", "Le 12 au champ paie", "", new int[] {2, 3}, null, " pour 1", 2, EnumSet.of(Jeu.CRAPS), true);
        r("figures", "Joker et soleil paient", "", new int[] {30, 35, 40, 45, 50}, null, " pour 1", 40, EnumSet.of(Jeu.GRANDE_ROUE), true);
        r("banque", "Banque sans fin", "Réglage admin. Non : la caisse doit suffire", BOOL, OUI, "", 1, MISE, false);
    }

    public static List<Reglage> liste(Jeu jeu) {
        return LISTE.values().stream().filter(r -> r.jeux.contains(jeu)).toList();
    }

    private final Jeu jeu;
    private final Map<String, Integer> valeurs = new LinkedHashMap<>();
    public String nom = "";

    public Reglages(Jeu jeu) {
        this.jeu = jeu;
        for (Reglage r : liste(jeu)) valeurs.put(r.id, r.defaut);
        if (jeu == Jeu.BACCARA) valeurs.put("mise_min", 20);
        if (jeu == Jeu.GRANDE_ROUE) {
            valeurs.put("mise_min", 1);
            valeurs.put("mise_max", 200);
        }
    }

    public int get(String id) {
        return valeurs.getOrDefault(id, 0);
    }

    public boolean oui(String id) {
        return get(id) != 0;
    }

    public void set(String id, int valeur) {
        Reglage r = LISTE.get(id);
        if (r != null && r.jeux.contains(jeu)) valeurs.put(id, r.valeurs[r.rang(valeur)]);
    }

    public CompoundTag ecrire() {
        CompoundTag t = new CompoundTag();
        valeurs.forEach(t::putInt);
        t.putString("nom", nom);
        return t;
    }

    public Reglages lire(CompoundTag t) {
        for (String k : List.copyOf(valeurs.keySet())) if (t.contains(k)) set(k, t.getInt(k));
        String n = t.getString("nom").strip();
        nom = n.length() > 24 ? n.substring(0, 24) : n;
        // un maximum sous le minimum bloquerait la table
        if (get("mise_max") < get("mise_min")) set("mise_max", get("mise_min"));
        if (valeurs.containsKey("plafond") && get("plafond") < get("mise_max")) set("plafond", get("mise_max"));
        return this;
    }
}
