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

/** Texas Hold'em sans limite, tenu par un joueur : il mélange, donne, rassemble les mises, pose les cartes communes et pousse le pot. */
public final class Poker extends Partie {
    public static final int ATTENTE = 0, DONNE = 1, ENCHERES = 2, RAMASSER = 3, POSER = 4, ABATTAGE = 5, FIN = 6;
    private static final String[] RUES = {"", "le flop", "le tournant", "la rivière"};

    public static final class Siege {
        public @Nullable UUID joueur;
        public String nom = "";
        /** Jetons devant lui, mise de ce tour, total engagé dans le coup. */
        public int tapis, mise, engage;
        /** Deux cartes au plus ; -1 = face cachée. */
        public final List<Integer> cartes = new ArrayList<>();
        public boolean couche, montre;
        private boolean parle;
        private int absences;
        /** Ce qu'il vient de faire, ou de gagner. */
        public String mot = "";

        public boolean dedans() {
            return !cartes.isEmpty() && !couche;
        }
    }

    private record Pot(int montant, List<Integer> gagnants) {}

    public final Siege[] sieges = new Siege[6];
    public final List<Integer> tableau = new ArrayList<>();
    private final List<Integer> paquet = new ArrayList<>();
    private final List<Pot> pots = new ArrayList<>();
    public int pot, bouton = -1, tour = -1, haute, relance, rue;
    /** Numéro du coup : les cartes privées reçues pour un autre coup ne valent plus rien. */
    public int numero;

    Poker(CasinoBlockEntity t) {
        super(t);
        for (int i = 0; i < 6; i++) sieges[i] = new Siege();
    }

    public int siege(UUID j) {
        for (int i = 0; i < 6; i++) if (j.equals(sieges[i].joueur)) return i;
        return -1;
    }

    private int blinde() {
        return t.regles.get("blinde");
    }

    private float[] lieu(int i, String nom) {
        return t.jeu.fiche.place(i, nom);
    }

    private float[] potLieu() {
        return t.jeu.fiche.point("pot");
    }

    /** Prochaine place après {@code de} qui répond au critère, -1 sinon. */
    private int apres(int de, java.util.function.Predicate<Siege> p) {
        for (int k = 1; k <= 6; k++) if (p.test(sieges[Math.floorMod(de + k, 6)])) return Math.floorMod(de + k, 6);
        return -1;
    }

    private int compte(java.util.function.Predicate<Siege> p) {
        int n = 0;
        for (Siege s : sieges) if (p.test(s)) n++;
        return n;
    }

    private static boolean pret(Siege s) {
        return s.joueur != null && s.tapis > 0;
    }

    /** Place à servir pendant la donne : un tour de cartes, puis l'autre, en partant à gauche du bouton. */
    private int aServir() {
        for (int r = 1; r <= 2; r++) for (int k = 1; k <= 6; k++) {
            int i = Math.floorMod(bouton + k, 6);
            if (sieges[i].parle && sieges[i].cartes.size() < r) return i;
        }
        return -1;
    }

    @Override
    public @Nullable Etape etape() {
        switch (phase) {
            case ATTENTE:
                return compte(Poker::pret) < 2 ? Etape.attente("Il faut au moins deux joueurs assis avec des jetons") : Etape.bouton("Tout le monde est prêt", "Mélanger et donner");
            case DONNE: {
                int i = aServir();
                return i < 0 ? null : Etape.point("Donne une carte à " + sieges[i].nom, lieu(i, "cartes"));
            }
            case ENCHERES:
                return Etape.attente(tour < 0 ? "" : sieges[tour].nom + " réfléchit");
            case RAMASSER:
                return Etape.point("Rassemble les mises dans le pot", potLieu());
            case POSER:
                return Etape.point("Brûle une carte et pose " + RUES[rue + 1], t.jeu.fiche.point("tableau", tableau.size()));
            case ABATTAGE: {
                if (pots.isEmpty()) return null;
                Pot p = pots.getFirst();
                String noms = String.join(" et ", p.gagnants.stream().map(i -> sieges[i].nom).toList());
                return Etape.point((p.gagnants.size() > 1 ? "Partage " : "Pousse ") + Jetons.texte(p.montant) + (p.gagnants.size() > 1 ? " entre " : " vers ") + noms, potLieu());
            }
            default:
                return null;
        }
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
                commencer();
            }
            case DONNE -> {
                int i = aServir();
                int c = paquet.removeLast();
                t.carte("p/" + i + "/" + sieges[i].cartes.size(), -1, t.jeu.fiche.point("paquet"), lieu(i, "cartes"), t.croupier);
                sieges[i].cartes.add(c);
                if (aServir() < 0) {
                    for (Siege s : sieges) s.parle = false;
                    for (int k = 0; k < 6; k++) t.privee(sieges[k].joueur, numero, sieges[k].cartes);
                    phase = ENCHERES;
                    fin = 0;
                    parler();
                }
            }
            case RAMASSER -> ramasser();
            case POSER -> poser();
            case ABATTAGE -> pousser();
            default -> {}
        }
        t.change();
    }

    // ---- déroulement ----

    private void commencer() {
        numero++;
        paquet.clear();
        paquet.addAll(Cartes.paquets(1));
        tableau.clear();
        pots.clear();
        pot = rue = 0;
        annonce = "";
        for (Siege s : sieges) {
            s.cartes.clear();
            s.couche = s.montre = false;
            s.engage = s.mise = 0;
            s.mot = "";
            s.parle = pret(s);   // pendant la donne : participe au coup
        }
        bouton = apres(bouton, Poker::pret);
        boolean duel = compte(Poker::pret) == 2;
        int petite = duel ? bouton : apres(bouton, Poker::pret), grosse = apres(petite, Poker::pret);
        mettre(petite, Math.max(1, blinde() / 2), "Petite blinde");
        mettre(grosse, blinde(), "Grosse blinde");
        haute = blinde();
        relance = blinde();
        tour = grosse;
        phase = DONNE;
        t.son(Casino.SON_CARTE.get(), 1, 0.6F);
    }

    /** Avance des jetons du tapis vers la mise. */
    private void mettre(int i, int combien, String mot) {
        Siege s = sieges[i];
        int n = Math.min(combien, s.tapis);
        s.tapis -= n;
        s.mise += n;
        s.engage += n;
        s.mot = s.tapis == 0 ? "Tapis" : mot;
        if (n > 0) t.jetons("m/" + i, n, lieu(i, "tapis"), lieu(i, "mise"), s.joueur);
    }

    /** Donne la parole au suivant, ou termine le tour d'enchères. */
    private void parler() {
        int peuvent = compte(s -> s.dedans() && s.tapis > 0);
        int i = compte(Siege::dedans) < 2 ? -1 : apres(tour, s -> s.dedans() && s.tapis > 0 && (!s.parle || s.mise < haute));
        if (i >= 0 && peuvent == 1 && sieges[i].mise >= haute) i = -1;   // plus personne à relancer
        if (i >= 0) {
            tour = i;
            fin = now() + 20L * t.regles.get("temps");
            return;
        }
        tour = -1;
        fin = 0;
        // ce que personne n'a suivi retourne à son joueur
        int un = -1, max = 0, second = 0;
        for (int k = 0; k < 6; k++) {
            if (sieges[k].mise > max) {
                second = max;
                max = sieges[k].mise;
                un = k;
            } else second = Math.max(second, sieges[k].mise);
        }
        if (un >= 0 && max > second) {
            Siege s = sieges[un];
            s.mise -= max - second;
            s.engage -= max - second;
            s.tapis += max - second;
            t.jetons("", max - second, lieu(un, "mise"), lieu(un, "tapis"), s.joueur);
        }
        if (compte(s -> s.mise > 0) > 0) phase = RAMASSER;
        else continuer();
    }

    private void ramasser() {
        for (int i = 0; i < 6; i++) {
            if (sieges[i].mise == 0) continue;
            t.jetons("pot", sieges[i].mise, lieu(i, "mise"), potLieu(), t.croupier);
            pot += sieges[i].mise;
            sieges[i].mise = 0;
        }
        continuer();
    }

    private void continuer() {
        haute = 0;
        if (compte(Siege::dedans) < 2 || rue == 3) {
            abattre();
            return;
        }
        if (compte(s -> s.dedans() && s.tapis > 0) < 2) for (Siege s : sieges) s.montre |= s.dedans();   // tout le monde à tapis : cartes sur table
        phase = POSER;
    }

    private void poser() {
        t.carte("", -1, t.jeu.fiche.point("paquet"), t.jeu.fiche.point("defausse"), t.croupier);
        paquet.removeLast();
        rue++;
        for (int k = rue == 1 ? 3 : 1; k > 0; k--) {
            int c = paquet.removeLast();
            t.carte("t/" + tableau.size(), c, t.jeu.fiche.point("paquet"), t.jeu.fiche.point("tableau", tableau.size()), t.croupier);
            tableau.add(c);
        }
        for (Siege s : sieges) {
            s.parle = false;
            if (s.dedans()) s.mot = s.tapis == 0 ? "Tapis" : "";
        }
        relance = blinde();
        phase = ENCHERES;
        tour = bouton;
        parler();
    }

    private int force(Siege s) {
        List<Integer> l = new ArrayList<>(s.cartes);
        l.addAll(tableau);
        return Cartes.valeur(l);
    }

    private void abattre() {
        boolean montrer = compte(Siege::dedans) > 1;
        for (Siege s : sieges) s.montre |= montrer && s.dedans();
        int commission = rue == 0 ? 0 : Math.min(pot * t.regles.get("commission_pot") / 100, t.regles.get("commission_max"));
        pots.clear();
        int avant = 0, compte = 0;
        while (true) {
            int niveau = Integer.MAX_VALUE;
            for (Siege s : sieges) if (s.dedans() && s.engage > avant) niveau = Math.min(niveau, s.engage);
            if (niveau == Integer.MAX_VALUE) break;
            int n = 0;
            for (Siege s : sieges) n += Math.max(0, Math.min(s.engage, niveau) - avant);
            List<Integer> g = new ArrayList<>();
            int mieux = -1;
            for (int k = 1; k <= 6; k++) {
                int i = Math.floorMod(bouton + k, 6);
                if (!sieges[i].dedans() || sieges[i].engage < niveau) continue;
                int f = montrer ? force(sieges[i]) : 0;
                if (f > mieux) g.clear();
                if (f >= mieux) g.add(i);
                mieux = Math.max(mieux, f);
            }
            compte += n;
            Pot d = pots.isEmpty() ? null : pots.getLast();
            // mêmes gagnants : un seul pot à pousser
            if (d != null && d.gagnants.equals(g)) pots.set(pots.size() - 1, new Pot(d.montant + n, g));
            else pots.add(new Pot(n, g));
            avant = niveau;
        }
        Pot p = pots.getFirst();
        commission = Math.min(commission, p.montant);
        pots.set(0, new Pot(p.montant + pot - compte - commission, p.gagnants));
        pot -= commission;
        if (commission > 0) {
            t.caisse += commission;
            t.stat(commission, 0);
            t.part(commission);
            t.jetons("", commission, potLieu(), t.jeu.fiche.point("rack"), t.croupier);
        }
        phase = ABATTAGE;
        Siege s = sieges[p.gagnants.getFirst()];
        annonce = p.gagnants.size() > 1 ? "Pot partagé avec " + Cartes.nomMain(force(s)) : s.nom + " gagne" + (montrer ? " avec " + Cartes.nomMain(force(s)) : "");
    }

    private void pousser() {
        Pot p = pots.removeFirst();
        int k = p.gagnants.size(), part = p.montant / k, reste = p.montant - part * k;
        for (int i : p.gagnants) {
            int n = part + (reste-- > 0 ? 1 : 0);
            sieges[i].tapis += n;
            sieges[i].mot = "+" + Jetons.texte(n);
            t.jetons("", n, potLieu(), lieu(i, "tapis"), t.croupier);
        }
        pot -= p.montant;
        if (!pots.isEmpty()) return;
        pot = 0;
        t.parties++;
        t.son(Casino.SON_GAIN.get(), 0.7F, 1);
        phase = FIN;
        fin = now() + 110;
    }

    private void ranger() {
        for (int i = 0; i < 6; i++) {
            Siege s = sieges[i];
            if (!s.cartes.isEmpty() && !s.couche) t.carte("", -1, lieu(i, "cartes"), t.jeu.fiche.point("defausse"), t.croupier);
            s.cartes.clear();
            s.engage = s.mise = 0;
            s.couche = s.montre = false;
            s.mot = "";
            if (s.joueur != null && (!t.presents.containsKey(s.joueur) || s.absences >= 2)) lever(i);
        }
        tableau.clear();
        phase = ATTENTE;
        fin = 0;
    }

    private void lever(int i) {
        Siege s = sieges[i];
        if (s.joueur == null) return;
        if (s.tapis > 0) t.jetons("", s.tapis, lieu(i, "tapis"), t.bord(s.joueur), s.joueur);
        t.payer(s.joueur, s.tapis);
        s.joueur = null;
        s.nom = s.mot = "";
        s.tapis = s.absences = 0;
    }

    private void coucher(int i) {
        Siege s = sieges[i];
        s.couche = true;
        s.parle = true;
        s.mot = "Couché";
        t.carte("", -1, lieu(i, "cartes"), t.jeu.fiche.point("defausse"), s.joueur);
    }

    @Override
    void tick() {
        if (phase == ENCHERES && tour >= 0) {
            Siege s = sieges[tour];
            boolean la = t.presents.containsKey(s.joueur);
            if (la && now() < fin) return;
            if (la) s.absences++;
            if (la && s.mise >= haute) {
                s.parle = true;
                s.mot = "Parole";
            } else coucher(tour);
            parler();
            t.change();
        } else if (phase == FIN && now() >= fin) {
            ranger();
            t.change();
        }
    }

    // ---- joueurs ----

    /** Plus petite relance permise (mise totale de ce tour), sans dépasser son tapis. */
    public int relanceMin(Siege s) {
        return Math.min(haute + Math.max(relance, 1), s.mise + s.tapis);
    }

    @Override
    void geste(ServerPlayer p, Action a, String cible, int montant) {
        UUID j = p.getUUID();
        if (j.equals(t.croupier)) return;
        int i = siege(j);
        if (a == Action.CAVE) cave(p, j, i, cible, montant);
        else if (a == Action.LEVER) partir(j);
        else {
            if (phase != ENCHERES || i < 0 || i != tour) return;
            Siege s = sieges[i];
            switch (a) {
                case SE_COUCHER -> coucher(i);
                case SUIVRE -> {
                    int n = haute - s.mise;
                    if (n > 0) mettre(i, n, "Suit " + Jetons.texte(Math.min(n, s.tapis)));
                    else {
                        s.mot = "Parole";
                        t.main(j, lieu(i, "mise"));
                        t.son(Casino.SON_JETON.get(), 0.5F, 0.6F);
                    }
                }
                case RELANCER -> {
                    int vers = Math.clamp(montant, relanceMin(s), s.mise + s.tapis);
                    if (vers <= haute) {
                        mettre(i, vers - s.mise, "Suit");
                        break;
                    }
                    relance = Math.max(relance, vers - haute);
                    haute = vers;
                    mettre(i, vers - s.mise, "Relance à " + Jetons.texte(vers));
                }
                default -> {
                    return;
                }
            }
            s.parle = true;
            s.absences = 0;
            parler();
        }
        t.change();
    }

    private void cave(ServerPlayer p, UUID j, int i, String cible, int montant) {
        int k;
        try {
            k = Integer.parseInt(cible);
        } catch (NumberFormatException e) {
            return;
        }
        if (k < 0 || k > 5 || montant <= 0) return;
        if (i >= 0 && i != k) k = i;
        Siege s = sieges[k];
        int min = t.regles.get("cave_min") * blinde(), max = Math.max(min, t.regles.get("cave_max") * blinde());
        if (s.joueur != null && !s.joueur.equals(j)) t.avis(p, "Cette place est prise par " + s.nom);
        else if (!t.regles.oui("ouverte")) t.avis(p, "La table est fermée");
        else if (s.dedans()) t.avis(p, "Attends la fin du coup pour ajouter des jetons");
        else if (s.tapis + montant < min) t.avis(p, "Il faut au moins " + Jetons.texte(min) + " pour s'asseoir");
        else if (s.tapis + montant > max) t.avis(p, "Pas plus de " + Jetons.texte(max) + " devant toi");
        else if (!Jetons.prendre(p, montant)) t.avis(p, "Tu n'as pas assez de jetons");
        else {
            s.joueur = j;
            s.nom = t.presents.getOrDefault(j, "");
            s.tapis += montant;
            s.absences = 0;
            t.jetons("s/" + k, montant, t.bord(p), lieu(k, "tapis"), j);
        }
    }

    @Override
    boolean libre() {
        return phase == ATTENTE;
    }

    @Override
    void partir(UUID j) {
        int i = siege(j);
        if (i < 0) return;
        Siege s = sieges[i];
        if (phase == DONNE && s.parle || phase == FIN && !s.cartes.isEmpty()) return;   // rangé à la fin du coup
        if (!s.cartes.isEmpty()) {
            // il se couche ; à tapis, ses cartes continuent sans lui
            if (phase == ENCHERES && s.dedans() && s.tapis > 0) {
                coucher(i);
                if (tour == i || compte(Siege::dedans) < 2) parler();
                t.change();
            }
            return;
        }
        lever(i);
        t.change();
    }

    @Override
    void rembourser() {
        // coup en cours : chacun reprend ce qu'il y a mis ; déjà jugé : chaque pot va à ses gagnants
        if (phase >= DONNE && phase <= POSER) for (Siege s : sieges) s.tapis += s.engage;
        for (Pot p : pots) for (int k = 0; k < p.gagnants.size(); k++) {
            sieges[p.gagnants.get(k)].tapis += p.montant / p.gagnants.size() + (k < p.montant % p.gagnants.size() ? 1 : 0);
        }
        pots.clear();
        for (Siege s : sieges) {
            if (s.joueur != null) t.payer(s.joueur, s.tapis);
            s.joueur = null;
            s.tapis = 0;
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
            q.putInt("tapis", s.tapis);
            q.putInt("mise", s.mise);
            q.putInt("engage", s.engage);
            q.putIntArray("cartes", tout || s.montre ? s.cartes : s.cartes.stream().map(c -> -1).toList());
            q.putBoolean("couche", s.couche);
            q.putBoolean("montre", s.montre);
            q.putBoolean("parle", s.parle);
            q.putInt("absences", s.absences);
            q.putString("mot", s.mot);
            l.add(q);
        }
        n.put("sieges", l);
        n.putIntArray("tableau", tableau);
        n.putInt("pot", pot);
        n.putInt("bouton", bouton);
        n.putInt("tour", tour);
        n.putInt("haute", haute);
        n.putInt("relance", relance);
        n.putInt("rue", rue);
        n.putInt("numero", numero);
        if (!tout) return;
        n.putIntArray("paquet", paquet);
        ListTag ps = new ListTag();
        for (Pot p : pots) {
            CompoundTag q = new CompoundTag();
            q.putInt("montant", p.montant);
            q.putIntArray("gagnants", p.gagnants);
            ps.add(q);
        }
        n.put("pots", ps);
    }

    @Override
    void lire(CompoundTag n) {
        ListTag l = n.getList("sieges", Tag.TAG_COMPOUND);
        for (int i = 0; i < 6; i++) {
            Siege s = sieges[i];
            CompoundTag q = l.getCompound(i);
            s.joueur = q.hasUUID("joueur") ? q.getUUID("joueur") : null;
            s.nom = q.getString("nom");
            s.tapis = q.getInt("tapis");
            s.mise = q.getInt("mise");
            s.engage = q.getInt("engage");
            s.cartes.clear();
            for (int c : q.getIntArray("cartes")) s.cartes.add(c);
            s.couche = q.getBoolean("couche");
            s.montre = q.getBoolean("montre");
            s.parle = q.getBoolean("parle");
            s.absences = q.getInt("absences");
            s.mot = q.getString("mot");
        }
        tableau.clear();
        for (int c : n.getIntArray("tableau")) tableau.add(c);
        pot = n.getInt("pot");
        bouton = n.contains("bouton") ? n.getInt("bouton") : -1;
        tour = n.contains("tour") ? n.getInt("tour") : -1;
        haute = n.getInt("haute");
        relance = n.getInt("relance");
        rue = n.getInt("rue");
        numero = n.getInt("numero");
        paquet.clear();
        for (int c : n.getIntArray("paquet")) paquet.add(c);
        pots.clear();
        ListTag ps = n.getList("pots", Tag.TAG_COMPOUND);
        for (int k = 0; k < ps.size(); k++) {
            List<Integer> g = new ArrayList<>();
            for (int i : ps.getCompound(k).getIntArray("gagnants")) g.add(i);
            pots.add(new Pot(ps.getCompound(k).getInt("montant"), g));
        }
    }

    /** Nom de la meilleure main avec ces deux cartes et le tableau. */
    public String mainDe(int a, int b) {
        List<Integer> l = new ArrayList<>(List.of(a, b));
        l.addAll(tableau);
        return Cartes.nomMain(Cartes.valeur(l));
    }
}
