package fr.pandoramc.casino;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import fr.pandoramc.casino.Casino.Action;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/** Blackjack tenu par un joueur : il ouvre les mises, donne chaque carte, sert les joueurs, tire pour lui, puis paie. */
public final class Blackjack extends Partie {
    public static final int ATTENTE = 0, MISES = 1, DONNE = 2, ASSURANCE = 3, JOUEURS = 4, CROUPIER = 5, PAIEMENT = 6, FIN = 7;
    /** Issues d'une main. */
    public static final int PERDU = 1, EGALITE = 2, GAGNE = 3, NATUREL = 4;
    static final int CARTE = 1, DOUBLER = 2, SEPARER = 3;

    public static final class Main {
        public final List<Integer> cartes = new ArrayList<>();
        public int mise, issue;
        public boolean finie, separee, payee;

        Main(int mise) {
            this.mise = mise;
        }

        public int total() {
            return Cartes.total(cartes);
        }

        public boolean naturel() {
            return cartes.size() == 2 && !separee && total() == 21;
        }
    }

    public static final class Siege {
        public @Nullable UUID joueur;
        public String nom = "";
        /** Mise posée avant la donne. */
        public int mise;
        public final List<Main> mains = new ArrayList<>();
        /** -1 = pas répondu, 0 = non, sinon la somme. */
        public int assurance;
    }

    public final Siege[] sieges = new Siege[5];
    public final List<Integer> banque = new ArrayList<>();
    /** La deuxième carte du croupier est encore face cachée. */
    public boolean cachee;
    private final List<Integer> sabot = new ArrayList<>();
    /** À qui le tour : place et main. */
    public int place = -1, main;
    /** Ce que le joueur demande au croupier. */
    public int demande;
    /** Ce que la maison gagne sur cette partie. */
    private int profit;

    Blackjack(CasinoBlockEntity t) {
        super(t);
        for (int i = 0; i < 5; i++) sieges[i] = new Siege();
    }

    public int siege(UUID j) {
        for (int i = 0; i < 5; i++) if (j.equals(sieges[i].joueur)) return i;
        return -1;
    }

    /** La main qui joue, ou null. */
    public @Nullable Main enCours() {
        return phase == JOUEURS && place >= 0 && main < sieges[place].mains.size() ? sieges[place].mains.get(main) : null;
    }

    private float[] lieu(int i, String nom) {
        return t.jeu.fiche.place(i, nom);
    }

    private float[] banqueLieu() {
        return t.jeu.fiche.point("banque");
    }

    // ---- ce que le croupier doit faire ----

    /** Place à servir pendant la donne, 5 = le croupier, -1 = fini. */
    private int aServir() {
        for (int r = 1; r <= 2; r++) {
            for (int i = 0; i < 5; i++) if (!sieges[i].mains.isEmpty() && sieges[i].mains.getFirst().cartes.size() < r) return i;
            if (banque.size() < r) return 5;
        }
        return -1;
    }

    private int[] aPayer() {
        for (int i = 0; i < 5; i++) for (int k = 0; k < sieges[i].mains.size(); k++) if (!sieges[i].mains.get(k).payee) return new int[] {i, k};
        return null;
    }

    private boolean doitTirer() {
        boolean reste = false;
        for (Siege s : sieges) for (Main m : s.mains) reste |= m.total() <= 21 && !m.naturel();
        int n = Cartes.total(banque);
        return reste && !(banque.size() == 2 && n == 21) && (n < 17 || n == 17 && Cartes.souple(banque) && t.regles.oui("tire17"));
    }

    private int du(Main m) {
        return m.issue == GAGNE ? m.mise : m.issue != NATUREL ? 0 : switch (t.regles.get("bj_paie")) {
            case 0 -> m.mise * 3 / 2;
            case 1 -> m.mise * 6 / 5;
            default -> m.mise;
        };
    }

    @Override
    public @Nullable Etape etape() {
        switch (phase) {
            case ATTENTE:
                return Etape.bouton("Ouvre les mises quand tu veux", "Faites vos jeux");
            case MISES: {
                for (Siege s : sieges) if (s.mise > 0) return Etape.bouton("Ferme quand tout le monde a misé", "Rien ne va plus");
                return Etape.attente("Les joueurs misent");
            }
            case DONNE: {
                int i = aServir();
                return i < 0 ? null : i == 5 ? Etape.point(banque.isEmpty() ? "Pose ta première carte" : "Pose ta carte cachée", banqueLieu())
                        : Etape.point("Donne une carte à " + sieges[i].nom, lieu(i, "cartes"));
            }
            case ASSURANCE:
                for (Siege s : sieges) if (s.assurance < 0) return Etape.attente("Tu as un as : ils choisissent l'assurance");
                return Etape.bouton("Tout le monde a répondu", "Continuer");
            case JOUEURS: {
                if (enCours() == null) return null;
                String n = sieges[place].nom;
                float[] p = lieu(place, "cartes");
                return switch (demande) {
                    case CARTE -> Etape.point("Carte pour " + n, p);
                    case DOUBLER -> Etape.point(n + " double : une seule carte", p);
                    case SEPARER -> Etape.point("Sépare la paire de " + n, p);
                    default -> Etape.attente(n + " réfléchit");
                };
            }
            case CROUPIER:
                return Etape.point(cachee ? "Retourne ta carte" : "Tu as " + Cartes.total(banque) + " : tire une carte", banqueLieu());
            case PAIEMENT: {
                int[] q = aPayer();
                if (q == null) return null;
                Siege s = sieges[q[0]];
                Main m = s.mains.get(q[1]);
                float[] p = lieu(q[0], "mise");
                if (m.issue == PERDU) return Etape.point("Ramasse la mise de " + s.nom, p);
                if (m.issue == EGALITE) return Etape.point("Égalité : rends sa mise à " + s.nom, p);
                return new Etape("Paie " + s.nom + " : " + Jetons.texte(du(m)), "", p[0], p[1], du(m), true);
            }
            default:
                return null;
        }
    }

    private int carte() {
        if (sabot.isEmpty()) sabot.addAll(Cartes.paquets(t.regles.get("paquets")));
        return sabot.removeLast();
    }

    private void donner(Siege s, int i, int k) {
        Main m = s.mains.get(k);
        int c = carte();
        t.carte("c/" + i + "/" + k + "/" + m.cartes.size(), c, t.jeu.fiche.point("sabot"), lieu(i, "cartes"), t.croupier);
        m.cartes.add(c);
    }

    private void banque(boolean montree) {
        int c = carte();
        t.carte("b/" + banque.size(), montree ? c : -1, t.jeu.fiche.point("sabot"), banqueLieu(), t.croupier);
        banque.add(c);
    }

    @Override
    void faire(int montant, boolean seul) {
        Etape e = etape();
        if (e == null || !e.actif()) return;
        switch (phase) {
            case ATTENTE -> {
                if (!t.regles.oui("ouverte")) {
                    t.avis(t.croupierPresent(), "La table est fermée dans les réglages");
                    return;
                }
                if (sabot.size() < t.regles.get("paquets") * 13) sabot.clear();
                phase = MISES;
                annonce = "";
            }
            case MISES -> {
                for (Siege s : sieges) {
                    s.assurance = 0;
                    if (s.mise > 0) s.mains.add(new Main(s.mise));
                    s.mise = 0;
                }
                profit = 0;
                cachee = true;
                phase = DONNE;
            }
            case DONNE -> {
                int i = aServir();
                if (i == 5) banque(banque.isEmpty());
                else donner(sieges[i], i, 0);
                if (aServir() < 0) apresDonne();
            }
            case ASSURANCE -> regarder();
            case JOUEURS -> servir();
            case CROUPIER -> {
                if (cachee) retourner();
                else banque(true);
                if (!doitTirer()) comparer();
            }
            case PAIEMENT -> {
                if (!seul && e.montant() > 0 && t.regles.oui("paiement_main") && montant != e.montant()) {
                    t.avis(t.croupierPresent(), "Il faut " + Jetons.texte(e.montant()) + ", tu as compté " + Jetons.texte(montant));
                    return;
                }
                payer();
            }
            default -> {}
        }
        t.change();
    }

    // ---- déroulement ----

    private void apresDonne() {
        for (Siege s : sieges) for (Main m : s.mains) m.finie = m.total() == 21;
        if (Cartes.rang(banque.getFirst()) == 0 && t.regles.oui("assurance")) {
            phase = ASSURANCE;
            fin = now() + 20 * 15;
            for (Siege s : sieges) s.assurance = s.mains.isEmpty() || s.mains.getFirst().mise < 2 || !t.presents.containsKey(s.joueur) ? 0 : -1;
        } else regarder();
    }

    /** Le croupier vérifie sa carte cachée : s'il a blackjack, personne ne joue. */
    private void regarder() {
        for (Siege s : sieges) s.assurance = Math.max(0, s.assurance);
        fin = 0;
        if (Cartes.total(banque) == 21) {
            phase = CROUPIER;
            return;
        }
        phase = JOUEURS;
        place = 0;
        main = 0;
        demande = 0;
        suivant();
    }

    /** Passe à la prochaine main qui doit jouer. */
    private void suivant() {
        demande = 0;
        for (; place < 5; place++, main = 0) for (; main < sieges[place].mains.size(); main++) {
            if (sieges[place].mains.get(main).finie) continue;
            fin = now() + 20L * t.regles.get("temps");
            return;
        }
        place = -1;
        main = 0;
        fin = 0;
        phase = CROUPIER;
    }

    private void servir() {
        Main m = enCours();
        if (m == null) return;
        if (demande == SEPARER) {
            Siege s = sieges[place];
            Main b = new Main(m.mise);
            b.cartes.add(m.cartes.removeLast());
            m.separee = b.separee = true;
            s.mains.add(main + 1, b);
            boolean as = Cartes.rang(m.cartes.getFirst()) == 0;
            donner(s, place, main);
            donner(s, place, main + 1);
            m.finie = as || m.total() == 21;
            b.finie = as || b.total() == 21;
        } else {
            donner(sieges[place], place, main);
            m.finie = demande == DOUBLER || m.total() >= 21;
        }
        suivant();
    }

    private void retourner() {
        cachee = false;
        t.son(Casino.SON_CARTE.get(), 0.8F, 0.8F);
        boolean bj = Cartes.total(banque) == 21;
        for (int i = 0; i < 5; i++) {
            Siege s = sieges[i];
            if (s.assurance <= 0) continue;
            t.stat(s.assurance, bj ? 3 * s.assurance : 0);
            gagner(bj ? -2 * s.assurance : s.assurance);
            t.jetons("", bj ? 3 * s.assurance : s.assurance, lieu(i, "mise"), bj ? t.bord(s.joueur) : t.jeu.fiche.point("rack"), t.croupier);
            if (bj) t.payer(s.joueur, 3 * s.assurance);
            s.assurance = 0;
        }
    }

    private void gagner(int n) {
        profit += n;
        t.caisse += n;
    }

    private void comparer() {
        int b = Cartes.total(banque);
        boolean bj = banque.size() == 2 && b == 21;
        for (Siege s : sieges) for (Main m : s.mains) {
            int n = m.total();
            m.issue = m.naturel() ? bj ? EGALITE : NATUREL : n > 21 || bj ? PERDU : b > 21 || n > b ? GAGNE : n == b ? EGALITE : PERDU;
        }
        annonce = bj ? "Le croupier a blackjack" : b > 21 ? "Le croupier saute avec " + b : "Le croupier a " + b;
        phase = PAIEMENT;
    }

    private void payer() {
        int[] q = aPayer();
        Siege s = sieges[q[0]];
        Main m = s.mains.get(q[1]);
        m.payee = true;
        int gain = du(m), rendu = m.issue == PERDU ? 0 : m.mise + gain;
        gagner(m.issue == PERDU ? m.mise : -gain);
        t.stat(m.mise, rendu);
        if (gain > 0) t.jetons("", gain, t.jeu.fiche.point("rack"), lieu(q[0], "mise"), t.croupier);
        if (rendu > 0) t.jetons("", rendu, lieu(q[0], "mise"), t.bord(s.joueur), gain > 0 ? null : t.croupier);
        else t.jetons("", m.mise, lieu(q[0], "mise"), t.jeu.fiche.point("rack"), t.croupier);
        t.payer(s.joueur, rendu);
        if (aPayer() != null) return;
        t.parties++;
        t.part(profit);
        phase = FIN;
        fin = now() + 60;
    }

    private void ranger() {
        for (int i = 0; i < 5; i++) {
            for (Main m : sieges[i].mains) if (!m.cartes.isEmpty()) t.carte("", m.cartes.getFirst(), lieu(i, "cartes"), t.jeu.fiche.point("defausse"), t.croupier);
            sieges[i].mains.clear();
            if (sieges[i].joueur != null && !t.presents.containsKey(sieges[i].joueur)) liberer(sieges[i]);
        }
        if (!banque.isEmpty()) t.carte("", banque.getFirst(), banqueLieu(), t.jeu.fiche.point("defausse"), t.croupier);
        banque.clear();
        cachee = false;
        phase = ATTENTE;
        fin = 0;
    }

    private static void liberer(Siege s) {
        s.joueur = null;
        s.nom = "";
        s.mise = 0;
    }

    private void rendre(int i) {
        Siege s = sieges[i];
        if (s.mise <= 0) return;
        t.jetons("", s.mise, lieu(i, "mise"), t.bord(s.joueur), s.joueur);
        t.payer(s.joueur, s.mise);
        s.mise = 0;
    }

    @Override
    void tick() {
        switch (phase) {
            case MISES -> {
                if (t.croupier != null && t.regles.oui("ouverte")) break;
                for (int i = 0; i < 5; i++) rendre(i);
                phase = ATTENTE;
                t.change();
            }
            case ASSURANCE -> {
                if (now() >= fin) {
                    regarder();
                    t.change();
                }
            }
            case JOUEURS -> {
                Main m = enCours();
                if (m == null || demande != 0 || now() < fin && t.presents.containsKey(sieges[place].joueur)) break;
                m.finie = true;
                suivant();
                t.change();
            }
            case FIN -> {
                if (now() >= fin) {
                    ranger();
                    t.change();
                }
            }
            default -> {}
        }
    }

    // ---- joueurs ----

    /** La caisse peut payer si la maison ne tourne pas sur une banque sans fin. */
    private boolean couvert(int enPlus) {
        if (t.regles.oui("banque")) return true;
        long n = enPlus;
        for (Siege s : sieges) {
            n += s.mise;
            for (Main m : s.mains) n += m.mise;
        }
        return n * 3 / 2 <= t.caisse;
    }

    public boolean peutDoubler(Main m) {
        return t.regles.oui("doubler") && m.cartes.size() == 2;
    }

    public boolean peutSeparer(Siege s, Main m) {
        return m.cartes.size() == 2 && s.mains.size() <= t.regles.get("separer")
                && Math.min(9, Cartes.rang(m.cartes.get(0))) == Math.min(9, Cartes.rang(m.cartes.get(1)));
    }

    @Override
    void geste(ServerPlayer p, Action a, String cible, int montant) {
        UUID j = p.getUUID();
        if (j.equals(t.croupier)) return;
        int i = siege(j);
        switch (a) {
            case MISER -> miser(p, j, i, cible, montant);
            case ANNULER -> {
                if (i < 0 || phase != MISES) return;
                rendre(i);
            }
            case LEVER -> partir(j);
            case ASSURANCE -> {
                if (i < 0 || phase != ASSURANCE || sieges[i].assurance >= 0) return;
                int n = sieges[i].mains.getFirst().mise / 2;
                if (montant > 0 && !Jetons.prendre(p, n)) {
                    t.avis(p, "Tu n'as pas assez de jetons");
                    return;
                }
                sieges[i].assurance = montant > 0 ? n : 0;
                if (montant > 0) t.jetons("", n, t.bord(p), lieu(i, "mise"), j);
            }
            case CARTE, RESTER, DOUBLER, SEPARER -> {
                Main m = enCours();
                if (m == null || i != place || demande != 0) return;
                if (a == Action.RESTER) {
                    m.finie = true;
                    suivant();
                } else if (a == Action.CARTE) demande = CARTE;
                else {
                    if (a == Action.DOUBLER ? !peutDoubler(m) : !peutSeparer(sieges[i], m)) return;
                    if (!couvert(m.mise)) {
                        t.avis(p, "La caisse ne pourrait pas payer");
                        return;
                    }
                    if (!Jetons.prendre(p, m.mise)) {
                        t.avis(p, "Il te faut encore " + Jetons.texte(m.mise) + " en jetons");
                        return;
                    }
                    t.jetons("", m.mise, t.bord(p), lieu(i, "mise"), j);
                    if (a == Action.DOUBLER) m.mise *= 2;
                    demande = a == Action.DOUBLER ? DOUBLER : SEPARER;
                }
                t.main(j, lieu(i, "cartes"));
            }
            default -> {
                return;
            }
        }
        t.change();
    }

    private void miser(ServerPlayer p, UUID j, int i, String cible, int montant) {
        int k = t.jeu.fiche.cases.indexOf(t.jeu.fiche.trouver(cible));
        if (k < 0 || montant < 0 || montant > 10000) return;
        Siege s = sieges[k];
        if (s.joueur != null && !s.joueur.equals(j)) {
            t.avis(p, "Cette place est prise par " + s.nom);
            return;
        }
        if (i != k) {
            if (i >= 0 && (sieges[i].mise > 0 || !sieges[i].mains.isEmpty())) {
                t.avis(p, "Tu joues déjà à une autre place");
                return;
            }
            if (i >= 0) liberer(sieges[i]);
            s.joueur = j;
            s.nom = t.presents.getOrDefault(j, "");
        }
        if (phase != MISES) {
            if (i == k) t.avis(p, t.croupier == null ? "Il faut un joueur derrière la table pour faire le croupier" : phase == ATTENTE ? "Attends que le croupier ouvre les mises" : "Les jeux sont faits");
            return;
        }
        int max = t.regles.get("mise_max");
        montant = Math.max(montant, t.regles.get("mise_min") - s.mise);
        if (s.mise + montant > max) t.avis(p, "Maximum " + Jetons.texte(max));
        else if (!couvert(montant)) t.avis(p, "La caisse ne pourrait pas payer cette mise");
        else if (!Jetons.prendre(p, montant)) t.avis(p, "Tu n'as pas assez de jetons");
        else {
            s.mise += montant;
            t.jetons("m/" + k, montant, t.bord(p), lieu(k, "mise"), j);
        }
    }

    @Override
    boolean libre() {
        return phase == ATTENTE;
    }

    @Override
    void partir(UUID j) {
        int i = siege(j);
        if (i < 0 || !sieges[i].mains.isEmpty()) return;   // sa main se finit sans lui
        rendre(i);
        liberer(sieges[i]);
        t.change();
    }

    @Override
    void rembourser() {
        for (Siege s : sieges) {
            int n = s.mise + Math.max(0, s.assurance);
            for (Main m : s.mains) if (!m.payee) n += m.mise;
            if (s.joueur != null) t.payer(s.joueur, n);
            s.mains.clear();
            liberer(s);
            s.assurance = 0;
        }
    }

    @Override
    public boolean joue(UUID j) {
        return siege(j) >= 0;
    }

    // ---- enregistrement ----

    @Override
    void ecrire(CompoundTag n, boolean tout) {
        ListTag l = new ListTag();
        for (Siege s : sieges) {
            CompoundTag q = new CompoundTag();
            if (s.joueur != null) q.putUUID("joueur", s.joueur);
            q.putString("nom", s.nom);
            q.putInt("mise", s.mise);
            q.putInt("assurance", s.assurance);
            ListTag ms = new ListTag();
            for (Main m : s.mains) {
                CompoundTag k = new CompoundTag();
                k.putIntArray("cartes", m.cartes);
                k.putInt("mise", m.mise);
                k.putInt("issue", m.issue);
                k.putBoolean("finie", m.finie);
                k.putBoolean("separee", m.separee);
                k.putBoolean("payee", m.payee);
                ms.add(k);
            }
            q.put("mains", ms);
            l.add(q);
        }
        n.put("sieges", l);
        List<Integer> b = new ArrayList<>(banque);
        if (cachee && !tout && b.size() > 1) b.set(1, -1);
        n.putIntArray("banque", b);
        n.putBoolean("cachee", cachee);
        n.putInt("place", place);
        n.putInt("main", main);
        n.putInt("demande", demande);
        if (!tout) return;
        n.putIntArray("sabot", sabot);
        n.putInt("profit", profit);
    }

    @Override
    void lire(CompoundTag n) {
        ListTag l = n.getList("sieges", Tag.TAG_COMPOUND);
        for (int i = 0; i < 5; i++) {
            Siege s = sieges[i];
            CompoundTag q = l.getCompound(i);
            s.joueur = q.hasUUID("joueur") ? q.getUUID("joueur") : null;
            s.nom = q.getString("nom");
            s.mise = q.getInt("mise");
            s.assurance = q.getInt("assurance");
            s.mains.clear();
            ListTag ms = q.getList("mains", Tag.TAG_COMPOUND);
            for (int k = 0; k < ms.size(); k++) {
                CompoundTag c = ms.getCompound(k);
                Main m = new Main(c.getInt("mise"));
                for (int x : c.getIntArray("cartes")) m.cartes.add(x);
                m.issue = c.getInt("issue");
                m.finie = c.getBoolean("finie");
                m.separee = c.getBoolean("separee");
                m.payee = c.getBoolean("payee");
                s.mains.add(m);
            }
        }
        banque.clear();
        for (int x : n.getIntArray("banque")) banque.add(x);
        cachee = n.getBoolean("cachee");
        place = n.getInt("place");
        main = n.getInt("main");
        demande = n.getInt("demande");
        sabot.clear();
        for (int x : n.getIntArray("sabot")) sabot.add(x);
        profit = n.getInt("profit");
    }
}
