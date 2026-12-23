package fr.pandoramc.laptop.client;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import fr.pandoramc.catalogue.Catalogues;
import fr.pandoramc.catalogue.Catalogues.Lot;
import fr.pandoramc.immobilier.Expulsions;
import fr.pandoramc.immobilier.Immobilier;
import fr.pandoramc.immobilier.Immobilier.Agent;
import fr.pandoramc.immobilier.Immobilier.Bien;
import fr.pandoramc.immobilier.Immobilier.Categorie;
import fr.pandoramc.immobilier.Immobilier.Choix;
import fr.pandoramc.immobilier.Immobilier.Etat;
import fr.pandoramc.immobilier.ImmobilierPc;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * L'appli « Immobilier » des PC de faction : l'agence de la faction. Onglets Propriétés (tous les biens : état, prix, qui y habite),
 * Gérer (réserver, loger quelqu'un, publier, changer le prix) et Agents (nommer un membre, régler ses droits). Ce qui s'affiche
 * dépend du grade ; tout est revérifié par le serveur (voir {@link ImmobilierPc}).
 */
public final class ImmobilierApp {
    private static final int INK = LaptopScreen.INK, MUTED = LaptopScreen.MUTED_INK, WHITE = 0xFFFFFFFF, LINE = 0xFFE3E8EE, CLAIR = 0xFFDCE3EB,
            GREEN = 0xFF1E8F5A, RED = 0xFFB3261E, AMBER = 0xFFB7791F;
    private static final int[] COULEURS = {GREEN, AMBER, RED};
    private static final int PROPRIETES = 0, GERER = 1, AGENTS = 2, LIGNE = 17;

    /** Dernière réponse du serveur ; null = pas encore reçue. */
    private static Etat etat;
    private static boolean voir, nommer, expulser, refus, change;
    private static String msg = "";
    private static long msgAt;
    /** Bien que le serveur demande de montrer (celui qu'on vient d'ajouter). */
    private static int montrer;

    public static void install() {
        ImmobilierPc.surEtat = p -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null) return;
            if (!p.etat().isEmpty()) {
                refus = p.etat().getBoolean("Refus");
                etat = Etat.load(p.etat(), mc.level.registryAccess());
                voir = p.etat().getBoolean("Voir");
                nommer = p.etat().getBoolean("Nommer");
                expulser = p.etat().getBoolean("Expulser");
            }
            if (!p.msg().isEmpty()) dire(p.msg());
            if (p.bien() != 0) montrer = p.bien();
        };
    }

    /** Une agence a changé sur le serveur : l'appli la relit au prochain affichage. */
    public static void changement() {
        change = true;
    }

    private static void dire(String s) {
        msg = s;
        msgAt = System.currentTimeMillis();
    }

    private final LaptopScreen s;
    private final BlockPos pos;
    private int tab, scroll, filtre = -1, rayon, bien;
    /** Le bien choisi n'est peut-être pas dans la partie visible de la liste : y défiler. */
    private boolean suivre;
    private UUID agent;
    /** Bouton rouge cliqué une fois, qui attend sa confirmation. */
    private String arme = "";
    /** Prix en cours de réglage : 0 = aucun, 1 = loyer, 2 = cession ; et ses objets, envoyés avec « Valider ». */
    private int prix;
    private final List<Lot> lots = new ArrayList<>();
    /** Bien dont on règle l'expulsion (0 = aucun), son délai en jours et son message. */
    private int expulsion, jours = 3;
    private final LaptopScreen.Field motif = new LaptopScreen.Field(Expulsions.MESSAGE, false, true, "Le message écrit sur l'avis…");
    private final LaptopScreen.Field nom = new LaptopScreen.Field(Immobilier.NOM, false, false, "Nom du bien");
    private final LaptopScreen.Field lieu = new LaptopScreen.Field(Immobilier.LIEU, false, false, "Lieu");
    private final LaptopScreen.Field habitant = new LaptopScreen.Field(Immobilier.PSEUDO, false, false, "Pseudo du joueur");
    /** Textes du serveur au dernier affichage : un champ que l'on n'a pas touché les suit. */
    private String nomVu = "", lieuVu = "";

    ImmobilierApp(LaptopScreen screen, BlockPos pos) {
        this.s = screen;
        this.pos = pos;
        etat = null;
        refus = false;
        montrer = 0;
        nom.onEnter = lieu.onEnter = this::enregistrer;
        lire();
    }

    private void lire() {
        change = false;
        envoyer("lire", 0, new CompoundTag());
    }

    private void envoyer(String op, int id, CompoundTag t) {
        PacketDistributor.sendToServer(new ImmobilierPc.ActionPc(pos, op, id, t));
    }

    private void envoyer(String op, java.util.function.Consumer<CompoundTag> remplir) {
        CompoundTag t = new CompoundTag();
        remplir.accept(t);
        envoyer(op, bien, t);
    }

    void scrolled(double dy) {
        scroll = Math.max(0, scroll - (int) Math.signum(dy));
    }

    private void aller(int onglet) {
        tab = onglet;
        scroll = 0;
        arme = "";
        prix = 0;
        expulsion = 0;
        s.focus = null;
    }

    private void choisir(int id) {
        bien = id;
        suivre = true;
        arme = "";
        prix = 0;
        habitant.value = "";
        nom.value = lieu.value = nomVu = lieuVu = "";
        s.focus = null;
    }

    private static boolean ajoute() {
        return etat.admin || etat.moi != null && (etat.moi.droits() & Immobilier.AJOUTER) != 0;
    }

    void render(GuiGraphics g, int x, int y, int w, int h, long now) {
        if (change) lire();
        if (etat == null) {
            LaptopScreen.spinner(g, x + w / 2, y + h / 2 - 6, 5, 0x5B6B7E);
            s.textC(g, "Chargement…", x + w / 2, y + h / 2 + 6, MUTED, 0, false);
            return;
        }
        if (refus) {
            s.textC(g, "Accès refusé pour ton grade.", x + w / 2, y + h / 2 - 8, INK, 1, false);
            s.textC(g, "Il faut le droit « Voir les biens immobiliers ».", x + w / 2, y + h / 2 + 4, MUTED, 0, false);
            return;
        }
        boolean gere = etat.admin || etat.moi != null;
        if (montrer != 0 && etat.bien(montrer) != null) {
            aller(GERER);
            choisir(montrer);
            montrer = 0;
        }
        if (tab == GERER && !gere || tab == AGENTS && !voir) aller(PROPRIETES);
        String[] tabs = {"Propriétés", "Gérer", "Agents"};
        int tx = x + 8;
        for (int k = 0; k < tabs.length; k++) {
            if (k == GERER && !gere || k == AGENTS && !voir) continue;
            int tw = s.width(tabs[k], 1) + 16, t = k;
            bouton(g, tx, y + 6, tw, 18, tabs[k], tab == k, () -> aller(t));
            tx += tw + 4;
        }
        String f = s.fit(etat.faction, Math.max(20, x + w - 16 - tx), 1);
        s.text(g, f, x + w - 10 - s.width(f, 1), y + 11, INK, 1, false);
        int cx = x + 10, cy = y + 30, cw = w - 20, ch = h - 34;
        s.clipBegin(g, x, cy, x + w, y + h);
        Bien vise = expulsion == 0 ? null : etat.bien(expulsion);
        if (vise == null || !expulser || !Expulsions.habite(vise)) expulsion = 0;
        if (expulsion != 0) expulsion(g, vise, cx, cy, cw);
        else switch (tab) {
            case GERER -> gerer(g, cx, cy, cw, ch);
            case AGENTS -> agents(g, cx, cy, cw, ch);
            default -> proprietes(g, cx, cy, cw, ch);
        }
        s.clipEnd(g);

        long age = System.currentTimeMillis() - msgAt;
        if (!msg.isEmpty() && age < 3500) {
            String m = s.fit(msg, w - 40, 1);
            int mw = s.width(m, 1) + 20, mx = x + (w - mw) / 2, my = y + h - 22;
            g.pose().pushPose();
            g.pose().translate(0, 0, 200);   // au-dessus des objets
            round(g, mx, my, mw, 16, 6, INK);
            s.text(g, m, mx + 10, my + 4, WHITE, 1, false);
            g.pose().popPose();
        }
    }

    // --- Propriétés ----------------------------------------------------------------------------------

    private void proprietes(GuiGraphics g, int x, int y, int w, int h) {
        List<Bien> tous = etat.ordre();
        if (etat.categorie(rayon) == null) rayon = 0;
        int[] n = new int[4];
        List<Bien> l = new ArrayList<>();
        for (Bien b : tous) {
            if (rayon != 0 && b.categorie != rayon) continue;
            n[0]++;
            n[b.etat + 1]++;
            if (filtre < 0 || b.etat == filtre) l.add(b);
        }
        String[] noms = {"Tous", "Libres", "Réservés", "Occupés"};
        int fx = x;
        for (int k = 0; k < noms.length; k++) {
            String t = noms[k] + " " + n[k];
            int fw = s.width(t, 0) + 14, e = k - 1;
            bouton(g, fx, y, fw, 15, t, filtre == e, () -> {
                filtre = e;
                scroll = 0;
            });
            fx += fw + 3;
        }
        Categorie r = etat.categorie(rayon);
        String rn = s.fit(r == null ? "Toutes catégories" : r.nom(), 100, 0) + " ›";
        int rw = s.width(rn, 0) + 14;
        bouton(g, x + w - rw, y, rw, 15, rn, r != null, () -> {
            int i = r == null ? 0 : etat.categories.indexOf(r) + 1;
            rayon = i < etat.categories.size() ? etat.categories.get(i).id() : 0;
            scroll = 0;
        });

        // Colonnes : bien, état, loyer, cession, habitant.
        int cEtat = x + w * 29 / 100, cLoyer = cEtat + 50, cHab = x + w - Math.max(90, w / 4), cCession = cLoyer + (cHab - cLoyer) / 2, ty = y + 20;
        s.text(g, "Bien", x + 6, ty, MUTED, 0, false);
        s.text(g, "État", cEtat, ty, MUTED, 0, false);
        s.text(g, "Loyer", cLoyer, ty, MUTED, 0, false);
        s.text(g, "Cession", cCession, ty, MUTED, 0, false);
        s.text(g, "Habitant", cHab, ty, MUTED, 0, false);
        ty += 11;
        int bas = y + h - 24, visible = Math.max(1, (bas - ty) / LIGNE);
        scroll = Mth.clamp(scroll, 0, Math.max(0, l.size() - visible));
        if (l.isEmpty()) {
            s.textC(g, tous.isEmpty() ? "La faction n'a encore aucun bien." : "Aucun bien ici.", x + w / 2, ty + 20, INK, 0, false);
            if (tous.isEmpty() && ajoute()) s.textC(g, "Ajoute le premier depuis l'onglet Gérer.", x + w / 2, ty + 32, MUTED, 0, false);
        }
        Bien vu = null;
        for (int k = scroll; k < l.size() && k < scroll + visible; k++) {
            Bien b = l.get(k);
            Categorie c = etat.categorie(b.categorie);
            int ry = ty + (k - scroll) * LIGNE;
            boolean hov = s.over(x, ry, w, LIGNE - 1);
            if (hov) vu = b;
            round(g, x, ry, w, LIGNE - 2, 4, hov ? CLAIR : WHITE);
            s.text(g, s.fit(titre(b) + (b.montre ? "" : " (caché)"), cEtat - x - 12, 0), x + 6, ry + 4, b.montre ? INK : MUTED, 0, false);
            s.text(g, Immobilier.ETATS[b.etat], cEtat, ry + 4, COULEURS[b.etat], 0, false);
            if (c != null && c.louer()) objets(g, b.loyer, cLoyer, ry + 1, cCession - cLoyer - 4);
            else s.text(g, "—", cLoyer, ry + 4, MUTED, 0, false);
            if (c != null && c.ceder()) objets(g, b.cession, cCession, ry + 1, cHab - cCession - 4);
            else s.text(g, "—", cCession, ry + 4, MUTED, 0, false);
            String qui = b.habitantNom.isEmpty() ? "—" : b.habitantNom + (b.expulsion != null ? " (expulsion)" : b.proprietaire(c) ? " (prop.)" : " (loc.)");
            s.text(g, s.fit(qui, x + w - cHab - 4, 0), cHab, ry + 4, b.habitantNom.isEmpty() ? MUTED : INK, 0, false);
            boolean expulsable = expulser && Expulsions.habite(b);
            if (etat.peut(b, 0) || expulsable) s.hit(x, ry, w, LIGNE - 1, LaptopScreen.HitKind.CLICK, () -> {
                if (!etat.peut(b, 0)) {
                    expulser(b);
                    return;
                }
                aller(GERER);
                choisir(b.id);
            });
        }
        barre(g, x + w + 3, ty, visible * LIGNE, l.size(), visible);
        // En bas : le détail du bien survolé.
        if (vu == null) {
            if (!l.isEmpty()) s.text(g, "Passe la souris sur un bien pour voir le détail.", x, bas + 6, MUTED, 0, false);
            return;
        }
        Categorie c = etat.categorie(vu.categorie);
        String a = (vu.lieu.isEmpty() ? "" : vu.lieu + " · ") + (c == null ? "" : c.nom()) + " · Agent : " + (vu.agentNom.isEmpty() ? "aucun" : vu.agentNom)
                + (vu.habitantNom.isEmpty() ? "" : " · " + role(vu, c) + " " + vu.habitantNom);
        List<String> p = new ArrayList<>();
        if (c != null && c.louer()) p.add("Loyer : " + texte(vu.loyer) + (vu.loyer.isEmpty() ? "" : " " + c.rythme()));
        if (c != null && c.ceder()) p.add("Cession : " + texte(vu.cession));
        s.text(g, s.fit(a, w, 0), x, bas + 2, INK, 0, false);
        s.text(g, s.fit(String.join(" · ", p), w, 0), x, bas + 13, AMBER, 0, false);
    }

    private static String titre(Bien b) {
        return b.nom.isEmpty() ? "Sans nom" : b.nom;
    }

    /** Ce qu'est l'habitant pour ce bien. */
    private static String role(Bien b, Categorie c) {
        return b.etat == Immobilier.RESERVE ? "Réservé pour" : b.proprietaire(c) ? "Propriétaire :" : "Locataire :";
    }

    private static String texte(List<Lot> l) {
        if (l.isEmpty()) return "à discuter";
        List<String> t = new ArrayList<>();
        for (Lot o : l) t.add(o.qte() + "× " + o.item().getHoverName().getString());
        return String.join(", ", t);
    }

    /** Les objets d'un prix, en petit, avec leur quantité ; ce qui ne tient pas devient « … ». */
    private void objets(GuiGraphics g, List<Lot> l, int x, int y, int w) {
        if (l.isEmpty()) {
            s.text(g, s.fit("à discuter", w, 0), x, y + 3, MUTED, 0, false);
            return;
        }
        int fin = x + w;
        for (int i = 0; i < l.size(); i++) {
            String q = "×" + l.get(i).qte();
            int lw = 13 + s.width(q, 0) + 4;
            if (x + lw - 4 + (i < l.size() - 1 ? 8 : 0) > fin) {
                s.text(g, "…", x, y + 3, INK, 0, false);
                return;
            }
            objet(g, l.get(i).item(), x, y, 12);
            s.text(g, q, x + 13, y + 3, INK, 0, false);
            x += lw;
        }
    }

    private static void objet(GuiGraphics g, ItemStack item, int x, int y, int taille) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(taille / 16F, taille / 16F, 1F);
        g.renderItem(item, 0, 0);
        g.pose().popPose();
    }

    // --- Gérer ---------------------------------------------------------------------------------------

    private void gerer(GuiGraphics g, int x, int y, int w, int h) {
        int lw = Math.min(150, w * 32 / 100), ly = y;
        if (ajoute()) {
            s.button(g, x, ly, lw - 44, 16, "+ Ajouter", LaptopScreen.BLUE, WHITE, () -> envoyer("ajouter", rayon, new CompoundTag()));
            bouton(g, x + lw - 40, ly, 40, 16, "Mètre", false, () -> envoyer("metre", 0, new CompoundTag()));
            ly += 20;
        }
        List<Bien> l = new ArrayList<>();
        for (Bien b : etat.ordre()) if (etat.peut(b, 0)) l.add(b);
        if (l.isEmpty()) {
            s.text(g, "Aucun bien à gérer.", x, ly + 4, MUTED, 0, false);
            return;
        }
        if (l.stream().noneMatch(b -> b.id == bien)) choisir(l.get(0).id);
        int visible = Math.max(1, (y + h - ly) / LIGNE);
        if (suivre) {
            suivre = false;
            for (int k = 0; k < l.size(); k++) if (l.get(k).id == bien) scroll = Mth.clamp(scroll, k - visible + 1, k);
        }
        scroll = Mth.clamp(scroll, 0, Math.max(0, l.size() - visible));
        for (int k = scroll; k < l.size() && k < scroll + visible; k++) {
            Bien b = l.get(k);
            int ry = ly + (k - scroll) * LIGNE;
            boolean on = b.id == bien;
            round(g, x, ry, lw, LIGNE - 2, 4, on ? INK : s.over(x, ry, lw, LIGNE - 1) ? CLAIR : WHITE);
            round(g, x + 5, ry + 5, 5, 5, 3, on && b.etat == Immobilier.LIBRE ? WHITE : COULEURS[b.etat]);
            s.text(g, s.fit(titre(b), lw - 18, 0), x + 14, ry + 4, on ? WHITE : !b.montre ? MUTED : INK, 0, false);
            s.hit(x, ry, lw, LIGNE - 1, LaptopScreen.HitKind.CLICK, () -> choisir(b.id));
        }
        barre(g, x + lw + 2, ly, visible * LIGNE, l.size(), visible);
        fiche(g, etat.bien(bien), x + lw + 10, y, w - lw - 10, h);
    }

    private void fiche(GuiGraphics g, Bien b, int x, int y, int w, int h) {
        Categorie c = etat.categorie(b.categorie);
        // Un champ pas encore modifié suit le serveur.
        if (nom.value.equals(nomVu)) nom.value = b.nom;
        if (lieu.value.equals(lieuVu)) lieu.value = b.lieu;
        nomVu = b.nom;
        lieuVu = b.lieu;
        boolean modifie = !nom.value.strip().equals(b.nom) || !lieu.value.strip().equals(b.lieu);
        int fw = (w - 4 - (modifie ? 34 : 0)) / 2;
        s.field(g, nom, x, y, fw, 16, false, false);
        s.field(g, lieu, x + fw + 4, y, fw, 16, false, false);
        if (modifie) s.button(g, x + w - 30, y, 30, 16, "OK", LaptopScreen.BLUE, WHITE, this::enregistrer);
        y += 21;
        if (prix != 0) {
            reglerPrix(g, b, c, x, y, w);
            return;
        }
        boolean statut = etat.peut(b, Immobilier.ETAT), tarif = etat.peut(b, Immobilier.PRIX);
        int v = x + 62, vw = w - 62;   // colonne des valeurs

        etiquette(g, "État", x, y);
        int bw = (vw - 8) / 3;
        for (int k = 0; k < 3; k++) {
            int e = k;
            if (statut) bouton(g, v + k * (bw + 4), y, bw, 15, Immobilier.ETATS[k], b.etat == k, () -> {
                if (e == Immobilier.LIBRE && b.habitant != null && !Expulsions.habite(b) && !confirme("libre", "Rendre le bien libre retire aussi " + b.habitantNom + ".")) return;
                envoyer("etat", t -> t.putInt("Etat", e));
                arme = "";
            });
            else if (b.etat == k) s.text(g, Immobilier.ETATS[k], v, y + 4, COULEURS[k], 0, false);
        }
        y += 20;

        boolean louer = c == null || c.louer() || !c.ceder(), ceder = c != null && c.ceder();
        etiquette(g, b.etat == Immobilier.RESERVE ? "Réservé pour" : "Habitant", x, y);
        if (b.habitant != null) {
            boolean proprio = b.proprietaire(c);
            // Un logement occupé ne se reprend pas d'un clic : il faut expulser son habitant.
            boolean habite = Expulsions.habite(b), bouton = habite ? expulser : statut;
            int rw = !bouton ? 0 : habite ? 52 : 42, tw = 62;
            s.text(g, s.fit(b.habitantNom, vw - rw - tw - 10, 1), v, y + 4, INK, 1, false);
            String r = proprio ? "Propriétaire" : "Locataire";
            int rx = v + vw - rw - tw - (bouton ? 4 : 0);
            if (statut && louer && ceder) bouton(g, rx, y, tw, 15, r + " ›", false, () -> loger(b.habitantNom, !proprio));
            else s.text(g, r, rx + 4, y + 4, MUTED, 0, false);
            if (bouton && habite) s.button(g, v + vw - rw, y, rw, 15, b.expulsion == null ? "Expulser" : "Expulsion", RED, WHITE, () -> expulser(b));
            else if (bouton) bouton(g, v + vw - rw, y, rw, 15, "Retirer", false, () -> loger("", false));
        } else if (statut) {
            int n = (louer ? 1 : 0) + (ceder ? 1 : 0), tw = 58, bx = v + vw - n * (tw + 3) + 3;
            s.field(g, habitant, v, y, bx - v - 4, 15, false, false);
            habitant.onEnter = () -> loger(habitant.value, !louer);
            if (louer) {
                bouton(g, bx, y, tw, 15, "Locataire", false, () -> loger(habitant.value, false));
                bx += tw + 3;
            }
            if (ceder) bouton(g, bx, y, tw, 15, "Propriétaire", false, () -> loger(habitant.value, true));
        } else s.text(g, "Personne", v, y + 4, MUTED, 0, false);
        y += 20;

        if (louer) y = lignePrix(g, "Loyer", b.loyer, 1, tarif, x, v, y, vw);
        if (ceder) y = lignePrix(g, "Cession", b.cession, 2, tarif, x, v, y, vw);

        etiquette(g, "Catégorie", x, y);
        List<Categorie> cats = etat.categories.stream().filter(k -> etat.admin || etat.moi.gere(k.id())).toList();
        bouton(g, v, y, vw, 15, s.fit(c == null ? "Aucune" : c.nom(), vw - 20, 0) + " ›", false, () -> {
            if (!cats.isEmpty()) envoyer("categorie", t -> t.putInt("Cat", cats.get((cats.indexOf(c) + 1) % cats.size()).id()));
        });
        y += 20;

        etiquette(g, "Agent", x, y);
        String an = b.agentNom.isEmpty() ? "Aucun" : b.agentNom;
        if (etat.admin && !etat.agents.isEmpty()) bouton(g, v, y, vw, 15, s.fit(an, vw - 20, 0) + " ›", false, () -> {
            int i = 0;
            for (int k = 0; k < etat.agents.size(); k++) if (etat.agents.get(k).id().equals(b.agent)) i = k + 1;
            Agent suivant = i < etat.agents.size() ? etat.agents.get(i) : null;
            envoyer("agent", t -> {
                if (suivant != null) t.putUUID("Agent", suivant.id());
            });
        });
        else s.text(g, s.fit(an, vw, 0), v, y + 4, INK, 0, false);
        y += 20;

        int tiers = (w - 8) / 3;
        s.button(g, x, y, tiers, 17, b.montre ? "Cacher" : "Publier", LaptopScreen.BLUE, WHITE,
                () -> envoyer("publier", t -> t.putBoolean("Montre", !b.montre)));
        bouton(g, x + tiers + 4, y, tiers, 17, "Sonnette", !b.sonnette.isEmpty(), () -> envoyer("sonnette", b.id, new CompoundTag()));
        if (etat.peut(b, Immobilier.SUPPRIMER)) {
            s.button(g, x + 2 * tiers + 8, y, w - 2 * tiers - 8, 17, arme.equals("supprimer") ? "Confirmer" : "Supprimer", RED, WHITE, () -> {
                if (!confirme("supprimer", "Clique encore pour supprimer « " + titre(b) + " ».")) return;
                arme = "";
                envoyer("supprimer", b.id, new CompoundTag());
            });
        }
        y += 21;
        s.text(g, s.fit("Photos (" + b.photos.size() + ") et description : avec le livre. Terrain : avec le mètre.", w, 0), x, y, MUTED, 0, false);
    }

    // --- Expulsion -----------------------------------------------------------------------------------

    private static final String[][] MOTIFS = {
            {"Loyer impayé", "Le loyer n'a pas été payé malgré nos rappels."},
            {"Dégradations", "Le logement a été dégradé et n'est plus entretenu."},
            {"Reprise", "La faction reprend ce logement pour son propre usage."}};

    private void expulser(Bien b) {
        expulsion = b.id;
        arme = "";
        jours = b.expulsion == null ? 3 : b.expulsion.jours();
        motif.value = b.expulsion == null ? "" : b.expulsion.message();
        s.focus = null;
    }

    /** Délai et message, puis l'avis à imprimer et à coller sur la sonnette. */
    private void expulsion(GuiGraphics g, Bien b, int x, int y, int w) {
        bouton(g, x + w - 50, y, 50, 15, "Retour", false, () -> expulsion = 0);
        s.text(g, s.fit("Expulsion : " + titre(b), w - 60, 2), x, y + 2, INK, 2, false);
        y += 18;
        s.text(g, s.fit(role(b, etat.categorie(b.categorie)) + " " + b.habitantNom, w, 0), x, y, MUTED, 0, false);
        y += 16;
        if (b.expulsion != null) {
            avis(g, b, x, y, w);
            return;
        }
        int v = x + 62;
        etiquette(g, "Délai", x, y);
        bouton(g, v, y, 18, 15, "−", false, () -> jours = Math.max(Expulsions.JOURS_MIN, jours - (Screen.hasShiftDown() ? 7 : 1)));
        s.textC(g, jours(jours), v + 50, y + 4, INK, 1, false);
        bouton(g, v + 82, y, 18, 15, "+", false, () -> jours = Math.min(Expulsions.JOURS_MAX, jours + (Screen.hasShiftDown() ? 7 : 1)));
        s.text(g, s.fit("jours réels, 1 au moins", x + w - v - 108, 0), v + 108, y + 4, MUTED, 0, false);
        y += 21;
        etiquette(g, "Message", x, y);
        int mw = (x + w - v - 8) / 3;
        for (int i = 0; i < MOTIFS.length; i++) {
            String m = MOTIFS[i][1];
            bouton(g, v + i * (mw + 4), y, mw, 15, MOTIFS[i][0], motif.value.equals(m), () -> motif.value = m);
        }
        y += 19;
        s.field(g, motif, v, y, x + w - v, 48, false, false);
        y += 54;
        s.button(g, v, y, 130, 17, arme.equals("expulser") ? "Confirmer" : "Valider l'expulsion", RED, WHITE, () -> {
            if (!confirme("expulser", "Clique encore pour expulser " + b.habitantNom + " sous " + jours(jours) + ".")) return;
            arme = "";
            envoyer("expulser", b.id, avec(jours, motif.value.replace('\n', ' ').strip()));
        });
        y += 23;
        s.text(g, s.fit("Le délai part quand l'avis est collé sur la sonnette.", x + w - v, 0), v, y, MUTED, 0, false);
    }

    /** L'expulsion est décidée : ce qu'il reste à faire, ou le temps qu'il reste. */
    private void avis(GuiGraphics g, Bien b, int x, int y, int w) {
        long fin = b.expulsion.fin(), reste = Math.max(0, fin - System.currentTimeMillis());
        if (fin == 0) {
            s.text(g, "1. Imprime l'avis (" + jours(b.expulsion.jours()) + ").", x, y, INK, 1, false);
            s.text(g, s.fit("2. Colle-le sur la sonnette du logement : le délai commence.", w, 1), x, y + 13, INK, 1, false);
            if (b.sonnette.isEmpty()) s.text(g, s.fit("Attention : sa sonnette n'est pas posée.", w, 0), x, y + 27, RED, 0, false);
            y += 42;
            s.button(g, x, y, 110, 17, "Imprimer l'avis", LaptopScreen.BLUE, WHITE, () -> envoyer("avis", b.id, new CompoundTag()));
        } else {
            long h = (reste + 3_599_999L) / 3_600_000L;
            s.text(g, "Avis affiché. Départ dans " + (h >= 24 ? h / 24 + " j " + h % 24 + " h" : h + " h") + " au plus tard.", x, y, INK, 1, false);
            s.text(g, s.fit(b.habitantNom + " garde le logement jusque-là, puis il redevient libre.", w, 0), x, y + 14, MUTED, 0, false);
            y += 42;
        }
        s.button(g, fin == 0 ? x + 116 : x, y, 110, 17, arme.equals("annuler") ? "Confirmer" : "Annuler l'expulsion", RED, WHITE, () -> {
            if (!confirme("annuler", "Clique encore pour annuler l'expulsion.")) return;
            arme = "";
            envoyer("annuler", b.id, new CompoundTag());
        });
        y += 26;
        if (b.expulsion.message().isEmpty()) return;
        s.text(g, "Message", x, y, MUTED, 0, false);
        y += 11;
        for (net.minecraft.util.FormattedCharSequence l : s.wrap(b.expulsion.message(), w, 0)) {
            g.drawString(Minecraft.getInstance().font, l, x, y, INK, false);
            y += 10;
        }
    }

    private static String jours(int n) {
        return n + (n > 1 ? " jours" : " jour");
    }

    private static CompoundTag avec(int jours, String message) {
        CompoundTag t = new CompoundTag();
        t.putInt("Jours", jours);
        t.putString("Message", message);
        return t;
    }

    private void etiquette(GuiGraphics g, String t, int x, int y) {
        s.text(g, s.fit(t, 60, 0), x, y + 4, MUTED, 0, false);
    }

    /** Vrai au deuxième clic ; le premier explique. */
    private boolean confirme(String quoi, String explication) {
        if (arme.equals(quoi)) return true;
        arme = quoi;
        dire(explication);
        return false;
    }

    private void enregistrer() {
        envoyer("fiche", t -> {
            t.putString("Nom", nom.value.strip());
            t.putString("Lieu", lieu.value.strip());
        });
        nomVu = nom.value;
        lieuVu = lieu.value;
        s.focus = null;
    }

    private void loger(String pseudo, boolean acquis) {
        if (pseudo.isBlank() && etat.bien(bien).habitant == null) {
            dire("Écris d'abord le pseudo du joueur.");
            return;
        }
        envoyer("loger", t -> {
            t.putString("Nom", pseudo.strip());
            t.putBoolean("Acquis", acquis);
        });
        habitant.value = "";
        s.focus = null;
    }

    private int lignePrix(GuiGraphics g, String nom, List<Lot> l, int lequel, boolean tarif, int x, int v, int y, int vw) {
        etiquette(g, nom, x, y);
        objets(g, l, v, y + 1, vw - (tarif ? 50 : 0));
        if (tarif) bouton(g, v + vw - 46, y, 46, 15, "Changer", false, () -> {
            prix = lequel;
            lots.clear();
            lots.addAll(l);
            s.focus = null;
        });
        return y + 20;
    }

    /** Réglage d'un prix : jusqu'à trois objets, pris parmi ceux que le joueur a sur lui. */
    private void reglerPrix(GuiGraphics g, Bien b, Categorie c, int x, int y, int w) {
        s.text(g, prix == 1 ? "Loyer " + (c == null ? "" : c.rythme()) : "Prix de cession", x, y + 2, INK, 1, false);
        y += 14;
        if (lots.isEmpty()) s.text(g, "Aucun objet : le prix sera « à discuter ».", x, y + 4, MUTED, 0, false);
        for (int k = 0; k < lots.size(); k++) {
            Lot l = lots.get(k);
            int i = k, ry = y + k * LIGNE;
            round(g, x, ry, w, LIGNE - 2, 4, WHITE);
            objet(g, l.item(), x + 3, ry + 1, 13);
            s.text(g, s.fit(l.item().getHoverName().getString(), w - 118, 0), x + 20, ry + 4, INK, 0, false);
            int bx = x + w - 94;
            bouton(g, bx, ry + 1, 14, 13, "−", false, () -> quantite(i, -1));
            s.textC(g, "×" + l.qte(), bx + 30, ry + 4, INK, 1, false);
            bouton(g, bx + 46, ry + 1, 14, 13, "+", false, () -> quantite(i, 1));
            bouton(g, bx + 74, ry + 1, 16, 13, "×", false, () -> lots.remove(i));
        }
        y += Math.max(1, lots.size()) * LIGNE + 3;
        s.button(g, x, y, 60, 16, "Valider", LaptopScreen.BLUE, WHITE, () -> {
            ListTag l = new ListTag();
            for (Lot o : lots) l.add(o.save(Minecraft.getInstance().level.registryAccess()));
            String cle = prix == 1 ? "Loyer" : "Cession";
            envoyer("prix", t -> t.put(cle, l));
            prix = 0;
        });
        bouton(g, x + 64, y, 60, 16, "Annuler", false, () -> prix = 0);
        s.text(g, s.fit("Maj + clic : par 10", w - 132, 0), x + 132, y + 5, MUTED, 0, false);
        y += 21;
        boolean plein = lots.size() >= Catalogues.MAX_PRIX;
        s.text(g, s.fit(plein ? "Trois objets au plus." : "Clique un objet de ton inventaire pour l'ajouter :", w, 0), x, y, MUTED, 0, false);
        y += 11;
        if (plein) return;
        List<ItemStack> choix = new ArrayList<>();
        for (ItemStack i : Minecraft.getInstance().player.getInventory().items) {
            if (!i.isEmpty() && choix.stream().noneMatch(o -> ItemStack.isSameItemSameComponents(o, i))) choix.add(i);
        }
        if (choix.isEmpty()) s.text(g, "Tu n'as rien sur toi.", x, y + 2, INK, 0, false);
        int par = Math.max(1, w / 18);
        for (int k = 0; k < choix.size(); k++) {
            ItemStack i = choix.get(k);
            int ix = x + k % par * 18, iy = y + k / par * 18;
            round(g, ix, iy, 17, 17, 3, s.over(ix, iy, 17, 17) ? CLAIR : WHITE);
            objet(g, i, ix + 1, iy + 1, 15);
            s.hit(ix, iy, 17, 17, LaptopScreen.HitKind.CLICK, () -> lots.add(new Lot(i.copyWithCount(1), 1)));
        }
    }

    private void quantite(int i, int sens) {
        Lot l = lots.get(i);
        lots.set(i, new Lot(l.item(), Mth.clamp(l.qte() + sens * (Screen.hasShiftDown() ? 10 : 1), 1, Catalogues.MAX_QTE)));
    }

    // --- Agents --------------------------------------------------------------------------------------

    private void agents(GuiGraphics g, int x, int y, int w, int h) {
        int lw = Math.min(170, w * 38 / 100);
        // Une ligne = un agent (Agent), un titre (String) ou un membre à nommer (Choix).
        List<Object> l = new ArrayList<>(etat.agents);
        if (l.isEmpty()) l.add("Aucun agent");
        if (nommer) {
            l.add("Nommer un membre :");
            if (etat.candidats.isEmpty()) l.add("(tous sont agents)");
            l.addAll(etat.candidats);
        }
        if (agent == null || etat.agent(agent) == null) agent = etat.agents.isEmpty() ? null : etat.agents.get(0).id();
        int visible = Math.max(1, h / LIGNE);
        scroll = Mth.clamp(scroll, 0, Math.max(0, l.size() - visible));
        for (int k = scroll; k < l.size() && k < scroll + visible; k++) {
            int ry = y + (k - scroll) * LIGNE;
            if (l.get(k) instanceof String t) {
                s.text(g, s.fit(t, lw, 0), x, ry + 5, MUTED, 0, false);
            } else if (l.get(k) instanceof Agent a) {
                boolean on = a.id().equals(agent);
                round(g, x, ry, lw, LIGNE - 2, 4, on ? INK : s.over(x, ry, lw, LIGNE - 1) ? CLAIR : WHITE);
                String n = biens(a) + "/" + a.max();
                s.text(g, s.fit(a.nom(), lw - 16 - s.width(n, 0), 1), x + 6, ry + 4, on ? WHITE : INK, 1, false);
                s.text(g, n, x + lw - 6 - s.width(n, 0), ry + 4, on ? WHITE : MUTED, 0, false);
                s.hit(x, ry, lw, LIGNE - 1, LaptopScreen.HitKind.CLICK, () -> {
                    agent = a.id();
                    arme = "";
                });
            } else if (l.get(k) instanceof Choix c) {
                round(g, x, ry, lw, LIGNE - 2, 4, WHITE);
                s.text(g, s.fit(c.nom(), lw - 56, 0), x + 6, ry + 4, INK, 0, false);
                bouton(g, x + lw - 46, ry + 1, 44, LIGNE - 4, "Nommer", false, () -> {
                    UUID id = UUID.fromString(c.cle());
                    agent = id;
                    nommer(new Agent(id, c.nom(), Immobilier.TOUS & ~Immobilier.SUPPRIMER, List.of(), 10));
                });
            }
        }
        barre(g, x + lw + 2, y, visible * LIGNE, l.size(), visible);
        Agent a = agent == null ? null : etat.agent(agent);
        int rx = x + lw + 12, rw = w - lw - 12;
        if (a == null) {
            s.text(g, s.fit(nommer ? "Nomme un membre pour qu'il s'occupe des biens." : "Ton grade ne permet pas de nommer un agent.", rw, 0), rx, y + 5, MUTED, 0, false);
            return;
        }
        // Sans gérer l'agence, on ne touche pas à son propre rôle.
        boolean regle = nommer && (etat.admin || !a.id().equals(Minecraft.getInstance().player.getUUID()));
        s.text(g, s.fit(a.nom(), rw - 70, 2), rx, y + 2, INK, 2, false);
        if (regle) s.button(g, rx + rw - 66, y, 66, 15, arme.equals("virer") ? "Confirmer" : "Retirer", RED, WHITE, () -> {
            if (!confirme("virer", "Clique encore : " + a.nom() + " ne sera plus agent.")) return;
            arme = "";
            envoyer("virer", 0, a.save());
        });
        y += 19;
        for (int i = 0; i < Immobilier.DROITS.length; i++) {
            int bit = 1 << i;
            coche(g, Immobilier.DROITS[i], (a.droits() & bit) != 0, regle, rx, y, rw,
                    () -> nommer(new Agent(a.id(), a.nom(), a.droits() ^ bit, a.categories(), a.max())));
            y += 13;
        }
        y += 3;
        s.text(g, "Catégories qu'il gère", rx, y, MUTED, 0, false);
        y += 11;
        List<Categorie> cats = etat.categories;
        for (int k = 0; k < cats.size(); k++) {
            Categorie c = cats.get(k);
            coche(g, c.nom(), a.gere(c.id()), regle, rx + k % 2 * (rw / 2), y + k / 2 * 13, rw / 2 - 4, () -> {
                List<Integer> n = new ArrayList<>(a.categories().isEmpty() ? cats.stream().map(Categorie::id).toList() : a.categories());
                if (!n.remove((Integer) c.id())) n.add(c.id());
                // Vide voudrait dire « toutes » : la dernière reste.
                if (n.isEmpty()) dire("Il lui faut au moins une catégorie.");
                else nommer(new Agent(a.id(), a.nom(), a.droits(), n.size() == cats.size() ? List.of() : List.copyOf(n), a.max()));
            });
        }
        y += (cats.size() + 1) / 2 * 13 + 3;
        s.text(g, "Biens au maximum : " + a.max(), rx, y + 3, INK, 0, false);
        if (regle) {
            bouton(g, rx + rw - 34, y, 15, 14, "−", false, () -> maximum(a, -1));
            bouton(g, rx + rw - 15, y, 15, 14, "+", false, () -> maximum(a, 1));
        }
    }

    private static long biens(Agent a) {
        return etat.biens.stream().filter(b -> b.supprime == 0 && a.id().equals(b.agent)).count();
    }

    private void maximum(Agent a, int sens) {
        nommer(new Agent(a.id(), a.nom(), a.droits(), a.categories(), Mth.clamp(a.max() + sens * (Screen.hasShiftDown() ? 10 : 1), 1, Immobilier.MAX_BIENS)));
    }

    private void nommer(Agent a) {
        // Montré tout de suite : deux clics rapides s'ajoutent au lieu de s'annuler.
        for (int i = 0; i < etat.agents.size(); i++) if (etat.agents.get(i).id().equals(a.id())) etat.agents.set(i, a);
        envoyer("nommer", 0, a.save());
    }

    // --- Dessin --------------------------------------------------------------------------------------

    private void coche(GuiGraphics g, String t, boolean on, boolean actif, int x, int y, int w, Runnable action) {
        round(g, x, y, 10, 10, 3, on ? LaptopScreen.BLUE : LINE);
        if (on) round(g, x + 3, y + 3, 4, 4, 2, WHITE);
        s.text(g, s.fit(t, w - 14, 0), x + 14, y + 1, actif ? INK : MUTED, 0, false);
        if (actif) s.hit(x, y, w, 12, LaptopScreen.HitKind.CLICK, action);
    }

    private void bouton(GuiGraphics g, int x, int y, int w, int h, String t, boolean on, Runnable action) {
        round(g, x, y, w, h, 5, on ? INK : s.over(x, y, w, h) ? CLAIR : LINE);
        s.textC(g, t, x + w / 2, y + (h - 7) / 2, on ? WHITE : INK, 0, false);
        s.hit(x, y, w, h, LaptopScreen.HitKind.CLICK, action);
    }

    private void barre(GuiGraphics g, int x, int y, int h, int total, int visible) {
        if (total <= visible) return;
        int th = Math.max(12, h * visible / total);
        g.fill(x, y, x + 3, y + h, LINE);
        int ty = y + (h - th) * scroll / (total - visible);
        g.fill(x, ty, x + 3, ty + th, MUTED);
    }

    private static void round(GuiGraphics g, int x, int y, int w, int h, int r, int color) {
        fr.pandoramc.station.client.Ui.smoothRound(g, x, y, w, h, r, color);
    }
}
