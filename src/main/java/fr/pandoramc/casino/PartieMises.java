package fr.pandoramc.casino;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import fr.pandoramc.casino.Casino.Action;
import fr.pandoramc.casino.Jeu.Case;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/** Tables sans croupier : on mise, la table lance (bille, dés, cartes, roue), puis elle paie. */
public abstract class PartieMises extends Partie {
    public static final int MISES = 0, LANCE = 1, RESULTAT = 2;

    /** {@code rendu} : jetons donnés au joueur, mise comprise si elle est rendue. {@code reste} : la mise reste sur le tapis. */
    public record Issue(int rendu, boolean reste) {
        static final Issue PERDU = new Issue(0, false), RESTE = new Issue(0, true);
    }

    protected final Random hasard = new java.security.SecureRandom();
    public final Map<UUID, Map<String, Integer>> mises = new LinkedHashMap<>();
    private final Map<UUID, Map<String, Integer>> dernieres = new HashMap<>();
    public final Set<UUID> prets = new HashSet<>();
    public final List<Integer> historique = new ArrayList<>();
    /** Le dernier tirage, vide avant le premier. */
    public int[] tirage = {};
    /** Angles du rotor ou de la roue avant et après le lancer, en degrés. */
    public int angleAvant, angle;
    public final Map<UUID, Integer> gains = new LinkedHashMap<>();

    protected PartieMises(CasinoBlockEntity t) {
        super(t);
    }

    // ---- propre à chaque jeu ----

    abstract int[] tirer();

    abstract Issue regler(Case c, int mise, int[] r);

    /** Tous les tirages qui comptent, pour savoir si la caisse peut payer. */
    abstract List<int[]> possibles();

    public abstract int duree();

    abstract int memoire(int[] r);

    abstract String texte(int[] r);

    /** null si on peut miser ici maintenant, sinon la raison. */
    @Nullable String refus(Case c) {
        return null;
    }

    boolean bloquee(String id) {
        return false;
    }

    int apres() {
        return 100;
    }

    void suite() {}

    // ---- mises ----

    public int total(UUID j) {
        int n = 0;
        for (int m : mises.getOrDefault(j, Map.of()).values()) n += m;
        return n;
    }

    /** Ce que rapporterait cette mise si elle gagnait, au mieux. */
    public int gain(Case c, int mise) {
        int g = 0;
        for (int[] r : possibles()) {
            Issue i = regler(c, mise, r);
            g = Math.max(g, i.reste ? i.rendu : i.rendu - mise);
        }
        return g;
    }

    /** Le plus que la maison puisse perdre au prochain lancer. */
    private long risque() {
        long pire = 0;
        for (int[] r : possibles()) {
            long perte = 0;
            for (var j : mises.values()) for (var m : j.entrySet()) {
                Issue i = regler(t.jeu.fiche.trouver(m.getKey()), m.getValue(), r);
                perte += i.rendu - (i.reste ? 0 : m.getValue());
            }
            pire = Math.max(pire, perte);
        }
        return pire;
    }

    private boolean miser(ServerPlayer p, String id, int montant) {
        Case c = t.jeu.fiche.trouver(id);
        if (c == null || montant <= 0 || montant > 10000) return false;
        if (phase != MISES) return t.avis(p, "Les jeux sont faits");
        if (!t.regles.oui("ouverte")) return t.avis(p, "La table est fermée");
        String non = refus(c);
        if (non != null) return t.avis(p, non);
        UUID j = p.getUUID();
        Map<String, Integer> siennes = mises.computeIfAbsent(j, k -> new LinkedHashMap<>());
        int deja = siennes.getOrDefault(id, 0), min = t.regles.get("mise_min"), max = t.regles.get("mise_max");
        montant = Math.max(montant, min - deja);
        String pb = deja + montant > max ? "Maximum " + Jetons.texte(max) + " par case"
                : total(j) + montant > t.regles.get("plafond") ? "Maximum " + Jetons.texte(t.regles.get("plafond")) + " sur la table" : null;
        if (pb == null) {
            siennes.put(id, deja + montant);
            if (!t.regles.oui("banque") && risque() > t.caisse) pb = "La caisse ne pourrait pas payer cette mise";
            else if (!Jetons.prendre(p, montant)) pb = "Tu n'as pas assez de jetons";
        }
        if (pb != null) {
            if (deja > 0) siennes.put(id, deja);
            else siennes.remove(id);
            if (siennes.isEmpty()) mises.remove(j);
            return t.avis(p, pb);
        }
        prets.remove(j);
        if (fin == 0) fin = now() + 20L * t.regles.get("temps_mise");
        t.jetons("m/" + id + "/" + j, montant, t.bord(p), new float[] {c.u(), c.v()}, j);
        t.change();
        return true;
    }

    /** Rend les mises que ce joueur a encore le droit de retirer ; {@code id} vide : toutes. */
    private void retirer(UUID j, String id) {
        Map<String, Integer> siennes = mises.get(j);
        if (siennes == null || phase != MISES) return;
        int n = 0;
        for (String k : List.copyOf(siennes.keySet())) {
            if (!id.isEmpty() && !id.equals(k) || bloquee(k)) continue;
            Case c = t.jeu.fiche.trouver(k);
            int m = siennes.remove(k);
            n += m;
            t.jetons("", m, new float[] {c.u(), c.v()}, t.bord(j), j);
        }
        if (siennes.isEmpty()) mises.remove(j);
        prets.remove(j);
        t.payer(j, n);
        t.change();
    }

    @Override
    void geste(ServerPlayer p, Action a, String cible, int montant) {
        UUID j = p.getUUID();
        switch (a) {
            case MISER -> miser(p, cible, montant);
            case ANNULER -> retirer(j, cible);
            case REJOUER -> {
                Map<String, Integer> l = dernieres.get(j);
                if (l == null) t.avis(p, "Rien à rejouer pour l'instant");
                else for (var m : l.entrySet()) {
                    int deja = mises.getOrDefault(j, Map.of()).getOrDefault(m.getKey(), 0);
                    if (deja < m.getValue() && !miser(p, m.getKey(), m.getValue() - deja)) break;
                }
            }
            case PRET -> {
                if (phase != MISES || !mises.containsKey(j)) return;
                if (!prets.remove(j)) prets.add(j);
                t.change();
            }
            default -> {}
        }
    }

    // ---- déroulement ----

    void lancer() {
        prets.clear();
        for (var e : mises.entrySet()) dernieres.put(e.getKey(), new LinkedHashMap<>(e.getValue()));
        tirage = tirer();
        phase = LANCE;
        fin = now() + duree();
        annonce = "";
        t.change();
    }

    @Override
    void tick() {
        if (phase == MISES) {
            if (mises.isEmpty()) {
                if (fin != 0) {
                    fin = 0;
                    t.change();
                }
            } else if (fin == 0) {
                fin = now() + 20L * t.regles.get("temps_mise");
                t.change();
            } else if (now() >= fin || prets.containsAll(mises.keySet())) lancer();
        } else if (now() >= fin) {
            if (phase == LANCE) resultat();
            else {
                phase = MISES;
                fin = 0;
                gains.clear();
                t.change();
            }
        }
    }

    private void resultat() {
        gains.clear();
        Set<UUID> joueurs = Set.copyOf(mises.keySet());
        for (UUID j : joueurs) {
            Map<String, Integer> siennes = mises.get(j);
            int rendu = 0, net = 0;
            for (String k : List.copyOf(siennes.keySet())) {
                Case c = t.jeu.fiche.trouver(k);
                int m = siennes.get(k);
                Issue i = regler(c, m, tirage);
                rendu += i.rendu;
                net += i.rendu - (i.reste ? 0 : m);
                float[] ici = {c.u(), c.v()};
                if (!i.reste) {
                    siennes.remove(k);
                    t.stat(m, i.rendu);
                    if (i.rendu == 0) t.jetons("", m, ici, t.maison(), null);
                } else t.stat(0, i.rendu);
                if (i.rendu > 0) t.jetons("", i.rendu, ici, t.bord(j), null);
            }
            if (siennes.isEmpty()) mises.remove(j);
            t.caisse -= net;
            t.payer(j, rendu);
            gains.put(j, net);
        }
        historique.add(0, memoire(tirage));
        while (historique.size() > 12) historique.removeLast();
        annonce = texte(tirage);
        t.parties++;
        suite();
        if (gains.values().stream().anyMatch(g -> g > 0)) t.son(Casino.SON_GAIN.get(), 0.7F, 1);
        phase = RESULTAT;
        fin = now() + apres();
        t.change();
    }

    @Override
    boolean libre() {
        return phase == MISES && mises.isEmpty();
    }

    @Override
    void partir(UUID j) {
        retirer(j, "");
        prets.remove(j);
    }

    @Override
    void rembourser() {
        for (UUID j : Set.copyOf(mises.keySet())) t.payer(j, total(j));
        mises.clear();
    }

    @Override
    public boolean joue(UUID j) {
        return mises.containsKey(j);
    }

    // ---- enregistrement ----

    @Override
    void ecrire(CompoundTag n, boolean tout) {
        CompoundTag l = new CompoundTag();
        mises.forEach((j, m) -> {
            CompoundTag s = new CompoundTag();
            m.forEach(s::putInt);
            l.put(j.toString(), s);
        });
        n.put("mises", l);
        CompoundTag g = new CompoundTag();
        gains.forEach((j, v) -> g.putInt(j.toString(), v));
        n.put("gains", g);
        CompoundTag p = new CompoundTag();
        prets.forEach(j -> p.putBoolean(j.toString(), true));
        n.put("prets", p);
        n.putIntArray("historique", historique);
        n.putIntArray("tirage", tirage);
        n.putInt("angleAvant", angleAvant);
        n.putInt("angle", angle);
    }

    @Override
    void lire(CompoundTag n) {
        mises.clear();
        CompoundTag l = n.getCompound("mises");
        for (String j : l.getAllKeys()) {
            Map<String, Integer> m = new LinkedHashMap<>();
            CompoundTag s = l.getCompound(j);
            for (String k : s.getAllKeys()) if (t.jeu.fiche.trouver(k) != null) m.put(k, s.getInt(k));
            if (!m.isEmpty()) mises.put(UUID.fromString(j), m);
        }
        gains.clear();
        CompoundTag g = n.getCompound("gains");
        for (String j : g.getAllKeys()) gains.put(UUID.fromString(j), g.getInt(j));
        prets.clear();
        for (String j : n.getCompound("prets").getAllKeys()) prets.add(UUID.fromString(j));
        historique.clear();
        for (int i : n.getIntArray("historique")) historique.add(i);
        tirage = n.getIntArray("tirage");
        angleAvant = n.getInt("angleAvant");
        angle = n.getInt("angle");
    }

    // ---- roulette ----

    public static final class Roulette extends PartieMises {
        public static final int[] CYLINDRE = {0, 32, 15, 19, 4, 21, 2, 25, 17, 34, 6, 27, 13, 36, 11, 30, 8, 23, 10, 5, 24, 16, 33, 1, 20, 14, 31, 9, 22, 18, 29, 7, 28, 12, 35, 3, 26};
        private static final Set<Integer> ROUGES = Set.of(1, 3, 5, 7, 9, 12, 14, 16, 18, 19, 21, 23, 25, 27, 30, 32, 34, 36);

        Roulette(CasinoBlockEntity t) {
            super(t);
        }

        public static boolean rouge(int n) {
            return ROUGES.contains(n);
        }

        @Override
        int[] tirer() {
            angleAvant = angle;
            angle = hasard.nextInt(360);
            t.son(Casino.SON_BILLE.get(), 1, 1);
            return new int[] {hasard.nextInt(37)};
        }

        @Override
        Issue regler(Case c, int m, int[] r) {
            if (c.a(r[0])) return new Issue(m * (c.x() + 1), false);
            return r[0] == 0 && c.x() == 1 && t.regles.oui("partage") ? new Issue(m / 2, false) : Issue.PERDU;
        }

        @Override
        List<int[]> possibles() {
            List<int[]> l = new ArrayList<>();
            for (int i = 0; i < 37; i++) l.add(new int[] {i});
            return l;
        }

        @Override
        public int duree() {
            return 160;
        }

        @Override
        int memoire(int[] r) {
            return r[0];
        }

        @Override
        String texte(int[] r) {
            int n = r[0];
            return n == 0 ? "Le zéro" : n + " " + (rouge(n) ? "rouge" : "noir") + ", " + (n % 2 == 0 ? "pair" : "impair") + " et " + (n < 19 ? "manque" : "passe");
        }
    }

    // ---- grande roue ----

    public static final class GrandeRoue extends PartieMises {
        GrandeRoue(CasinoBlockEntity t) {
            super(t);
        }

        public String segment(int i) {
            return t.jeu.fiche.json.getAsJsonArray("segments").get(i).getAsString();
        }

        @Override
        int[] tirer() {
            int i = hasard.nextInt(54);
            angleAvant = angle;
            // jamais pile sur un clou : le secteur gagnant se lit sans doute
            angle = Math.floorMod(Math.round(-i * 360F / 54) + hasard.nextInt(5) - 2, 360);
            t.son(Casino.SON_ROUE.get(), 1, 1);
            return new int[] {i};
        }

        @Override
        Issue regler(Case c, int m, int[] r) {
            if (!segment(r[0]).equals(c.id())) return Issue.PERDU;
            int x = c.id().equals("joker") || c.id().equals("soleil") ? t.regles.get("figures") : c.x();
            return new Issue(m * (x + 1), false);
        }

        @Override
        List<int[]> possibles() {
            List<int[]> l = new ArrayList<>();
            for (int i = 0; i < 54; i++) l.add(new int[] {i});
            return l;
        }

        @Override
        public int duree() {
            return 170;
        }

        @Override
        int memoire(int[] r) {
            return r[0];
        }

        @Override
        String texte(int[] r) {
            String s = segment(r[0]);
            return s.equals("joker") ? "Le joker !" : s.equals("soleil") ? "Le soleil !" : "Le " + s;
        }
    }

    // ---- baccara ----

    public static final class Baccara extends PartieMises {
        private final List<Integer> sabot = new ArrayList<>();

        Baccara(CasinoBlockEntity t) {
            super(t);
        }

        private int carte() {
            return sabot.removeLast();
        }

        /** Cartes du joueur (3) puis du banquier (3), -1 = pas de troisième. */
        @Override
        int[] tirer() {
            if (sabot.size() < 20) {
                sabot.clear();
                sabot.addAll(Cartes.paquets(t.regles.get("paquets")));
            }
            int[] r = {carte(), 0, -1, 0, 0, -1};
            r[3] = carte();
            r[1] = carte();
            r[4] = carte();
            int j = Cartes.points(r[0], r[1]), b = Cartes.points(r[3], r[4]);
            if (j >= 8 || b >= 8) return r;
            if (j <= 5) r[2] = carte();
            boolean tire;
            if (r[2] < 0) tire = b <= 5;
            else {
                int k = Cartes.points(r[2]);
                tire = switch (b) {
                    case 0, 1, 2 -> true;
                    case 3 -> k != 8;
                    case 4 -> k >= 2 && k <= 7;
                    case 5 -> k >= 4 && k <= 7;
                    case 6 -> k == 6 || k == 7;
                    default -> false;
                };
            }
            if (tire) r[5] = carte();
            return r;
        }

        /** 0 = joueur, 1 = banquier, 2 = égalité. */
        public static int gagnant(int[] r) {
            int j = Cartes.points(r[0], r[1], r[2]), b = Cartes.points(r[3], r[4], r[5]);
            return j > b ? 0 : b > j ? 1 : 2;
        }

        public static int points(int[] r, int cote, int cartes) {
            int n = 0;
            for (int i = 0; i < cartes; i++) if (r[cote * 3 + i] >= 0) n += Cartes.points(r[cote * 3 + i]);
            return n % 10;
        }

        @Override
        @Nullable String refus(Case c) {
            return c.id().startsWith("paire") && !t.regles.oui("paires") ? "Pas de mise sur les paires à cette table" : null;
        }

        @Override
        Issue regler(Case c, int m, int[] r) {
            int g = gagnant(r);
            return switch (c.id()) {
                case "joueur" -> g == 0 ? new Issue(2 * m, false) : g == 2 ? new Issue(m, false) : Issue.PERDU;
                case "banquier" -> g == 1 ? new Issue(m + m * (100 - t.regles.get("commission")) / 100, false) : g == 2 ? new Issue(m, false) : Issue.PERDU;
                case "egalite" -> g == 2 ? new Issue(m * (t.regles.get("egalite") + 1), false) : Issue.PERDU;
                default -> {
                    int k = c.id().equals("paire_joueur") ? 0 : 3;
                    yield Cartes.rang(r[k]) == Cartes.rang(r[k + 1]) ? new Issue(m * (c.x() + 1), false) : Issue.PERDU;
                }
            };
        }

        @Override
        List<int[]> possibles() {
            // une main de chaque sorte : gagne ou perd, avec ou sans paire
            int[][] fort = {{8, 12}, {3, 16}}, nul = {{11, 12}, {12, 25}};
            List<int[]> l = new ArrayList<>();
            for (int[] a : fort) for (int[] b : nul) {
                l.add(new int[] {a[0], a[1], -1, b[0], b[1], -1});
                l.add(new int[] {b[0], b[1], -1, a[0], a[1], -1});
            }
            for (int[] a : nul) for (int[] b : nul) l.add(new int[] {a[0], a[1], -1, b[0], b[1], -1});
            return l;
        }

        /** Départ (ticks) de la carte de ce rang : joueur, banquier, joueur, banquier, puis les troisièmes. */
        public static int depart(int[] r, int cote, int i) {
            return i < 2 ? 10 + (i * 2 + cote) * 16 : 90 + (cote == 1 && r[2] >= 0 ? 26 : 0);
        }

        @Override
        void tick() {
            if (phase == LANCE) {
                long passe = duree() - (fin - now());
                for (int c = 0; c < 2; c++) for (int i = 0; i < 3; i++) {
                    if (tirage[c * 3 + i] >= 0 && depart(tirage, c, i) == passe) t.son(Casino.SON_CARTE.get(), 0.8F, 1);
                }
            }
            super.tick();
        }

        @Override
        public int duree() {
            return 90 + (tirage.length > 5 ? (tirage[2] >= 0 ? 26 : 0) + (tirage[5] >= 0 ? 26 : 0) : 0);
        }

        @Override
        int apres() {
            return 120;
        }

        @Override
        int memoire(int[] r) {
            return gagnant(r);
        }

        @Override
        String texte(int[] r) {
            int j = points(r, 0, 3), b = points(r, 1, 3), g = gagnant(r);
            return g == 2 ? "Égalité, " + j + " partout" : g == 0 ? "Joueur gagne, " + j + " à " + b : "Banquier gagne, " + b + " à " + j;
        }

        @Override
        void ecrire(CompoundTag n, boolean tout) {
            super.ecrire(n, tout);
            if (tout) n.putIntArray("sabot", sabot);
        }

        @Override
        void lire(CompoundTag n) {
            super.lire(n);
            sabot.clear();
            for (int c : n.getIntArray("sabot")) sabot.add(c);
            if (tirage.length != 6) tirage = new int[0];
        }
    }

    // ---- craps ----

    public static final class Craps extends PartieMises {
        /** 0 = premier lancer, sinon 4, 5, 6, 8, 9 ou 10. */
        public int point;
        public @Nullable UUID lanceur;

        Craps(CasinoBlockEntity t) {
            super(t);
        }

        @Override
        int[] tirer() {
            t.son(Casino.SON_DES.get(), 1, 1);
            return new int[] {1 + hasard.nextInt(6), 1 + hasard.nextInt(6)};
        }

        @Override
        @Nullable String refus(Case c) {
            return point != 0 && c.id().startsWith("passe") ? "Trop tard : le point est déjà " + point : null;
        }

        /** Une fois le point sorti, la passe reste jusqu'au bout. */
        @Override
        boolean bloquee(String id) {
            return point != 0 && id.equals("passe");
        }

        @Override
        Issue regler(Case c, int m, int[] r) {
            int s = r[0] + r[1];
            boolean doubles = r[0] == r[1], cinqOnze = s == 7 || s == 11, craps = s == 2 || s == 3 || s == 12;
            Issue gagne = new Issue(2 * m, false);
            switch (c.id()) {
                case "passe":
                    if (point == 0) return cinqOnze ? gagne : craps ? Issue.PERDU : Issue.RESTE;
                    return s == point ? gagne : s == 7 ? Issue.PERDU : Issue.RESTE;
                case "passe_pas":
                    if (point == 0) return cinqOnze ? Issue.PERDU : s == 12 ? new Issue(m, false) : craps ? gagne : Issue.RESTE;
                    return s == 7 ? gagne : s == point ? Issue.PERDU : Issue.RESTE;
                case "champ":
                    return !c.a(s) ? Issue.PERDU : new Issue(m * (1 + (s == 2 ? 2 : s == 12 ? t.regles.get("champ12") : 1)), false);
                case "sept", "craps", "onze":
                    return c.a(s) ? new Issue(m * (c.x() + 1), false) : Issue.PERDU;
                default:
            }
            if (c.id().startsWith("dur")) {
                return s == 7 || c.a(s) && !doubles ? Issue.PERDU : c.a(s) ? new Issue(m * (c.x() + 1), false) : Issue.RESTE;
            }
            // placer un nombre : arrêté pendant le premier lancer
            if (point == 0) return Issue.RESTE;
            if (s == 7) return Issue.PERDU;
            int n = c.n()[0];
            return s != n ? Issue.RESTE : new Issue(n == 4 || n == 10 ? m * 9 / 5 : n == 5 || n == 9 ? m * 7 / 5 : m * 7 / 6, true);
        }

        @Override
        public int gain(Case c, int mise) {
            int g = super.gain(c, mise);
            if (g > 0) return g;
            int n = c.n().length > 0 ? c.n()[0] : 0;
            return n == 4 || n == 10 ? mise * 9 / 5 : n == 5 || n == 9 ? mise * 7 / 5 : mise * 7 / 6;
        }

        @Override
        List<int[]> possibles() {
            List<int[]> l = new ArrayList<>();
            for (int a = 1; a < 7; a++) for (int b = a; b < 7; b++) l.add(new int[] {a, b});
            return l;
        }

        @Override
        public int duree() {
            return 34;
        }

        @Override
        int apres() {
            return 50;
        }

        @Override
        int memoire(int[] r) {
            return r[0] * 10 + r[1];
        }

        @Override
        String texte(int[] r) {
            int s = r[0] + r[1];
            if (point == 0) return s == 7 || s == 11 ? s + " : la passe gagne" : s == 2 || s == 3 || s == 12 ? s + " : craps, la passe perd" : s + " : c'est le point";
            return s == point ? s + " : point réussi, la passe gagne" : s == 7 ? "7 : la passe perd, les dés changent de main" : s + ", on relance";
        }

        @Override
        void suite() {
            int s = tirage[0] + tirage[1];
            if (point == 0) point = s == 7 || s == 11 || s == 2 || s == 3 || s == 12 ? 0 : s;
            else if (s == 7) {
                point = 0;
                passer();
            } else if (s == point) point = 0;
        }

        /** Les dés vont au joueur présent suivant, de préférence quelqu'un qui a misé. */
        private void passer() {
            List<UUID> l = new ArrayList<>(t.presents.keySet());
            int i = l.indexOf(lanceur);
            UUID choix = null;
            for (int k = 1; k <= l.size(); k++) {
                UUID j = l.get(Math.floorMod(i + k, l.size()));
                if (mises.containsKey(j)) {
                    choix = j;
                    break;
                }
                if (choix == null) choix = j;
            }
            lanceur = choix;
        }

        @Override
        void tick() {
            if (phase == MISES && (lanceur == null || !t.presents.containsKey(lanceur)
                    || !mises.isEmpty() && !mises.containsKey(lanceur)) && !t.presents.isEmpty()) {
                UUID avant = lanceur;
                passer();
                if (lanceur != null && !lanceur.equals(avant)) t.change();
            }
            // parti pendant le lancer : on lui rend ce qui peut l'être
            if (phase == MISES) for (UUID j : List.copyOf(mises.keySet())) {
                if (!t.presents.containsKey(j) && !mises.get(j).keySet().stream().allMatch(this::bloquee)) partir(j);
            }
            super.tick();
        }

        @Override
        void geste(ServerPlayer p, Action a, String cible, int montant) {
            if (a != Action.LANCER) {
                super.geste(p, a, cible, montant);
                return;
            }
            if (phase != MISES) return;
            if (!p.getUUID().equals(lanceur)) t.avis(p, "Ce n'est pas à toi de lancer les dés");
            else if (!mises.containsKey(p.getUUID())) t.avis(p, "Mise d'abord, puis lance les dés");
            else lancer();
        }

        @Override
        void lancer() {
            super.lancer();
            t.lancerDes(lanceur);
        }

        @Override
        void ecrire(CompoundTag n, boolean tout) {
            super.ecrire(n, tout);
            n.putInt("point", point);
            if (lanceur != null) n.putUUID("lanceur", lanceur);
        }

        @Override
        void lire(CompoundTag n) {
            super.lire(n);
            point = n.getInt("point");
            lanceur = n.hasUUID("lanceur") ? n.getUUID("lanceur") : null;
        }
    }
}
