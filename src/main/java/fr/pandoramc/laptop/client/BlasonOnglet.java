package fr.pandoramc.laptop.client;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;

import com.google.gson.Gson;
import com.google.gson.JsonObject;

import fr.pandoramc.blason.Blason;
import fr.pandoramc.blason.client.BlasonImages;
import fr.pandoramc.blason.client.BlasonImages.Forme;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;

/**
 * Onglet « Blason » de l'appli Administration : couleur de la faction, motif, symbole et dessin à la souris. On travaille sur
 * un brouillon ; rien ne change pour les autres avant « Enregistrer ».
 */
final class BlasonOnglet {
    private static final Gson GSON = new Gson();
    private static final int INK = LaptopScreen.INK, MUTED = LaptopScreen.MUTED_INK, WHITE = 0xFFFFFFFF, LINE = 0xFFE3E8EE;
    private static final String[] SECTIONS = {"Couleurs", "Motif", "Symboles", "Style", "Dessin"};
    private static final String[] CIBLES = {"Couleur de la faction", "2e couleur (motif)", "Symbole devant", "Symbole derrière"};
    /** Côté du blason à l'écran : 3 pixels par case du dessin. */
    private static final int COTE = 96;

    private enum Outil {
        CRAYON("Crayon"), GOMME("Gomme"), REMPLIR("Remplir");

        final String nom;

        Outil(String nom) {
            this.nom = nom;
        }
    }

    private final LaptopScreen s;
    private final java.util.function.BiConsumer<String, JsonObject> envoi;
    /** Le brouillon, et ce que le serveur a enregistré. */
    private Blason blason, enregistre;
    private int couleur, couleurEnregistree;
    private JsonObject suivi;
    private int section, cible;
    /** Symboles et Style : on règle celui de derrière ; catégorie de symboles affichée. */
    private boolean fond;
    private int categorie;
    private Outil outil = Outil.CRAYON;
    private int encre = 5;
    private final Deque<String> avant = new ArrayDeque<>();
    private final LaptopScreen.Field hexa = new LaptopScreen.Field(7, false, false, "#RRVVBB");
    /** Zone du dessin à l'écran ; dernière case touchée pendant un trait, ou -1. */
    private int zx, zy, casePrec = -1;

    BlasonOnglet(LaptopScreen s, java.util.function.BiConsumer<String, JsonObject> envoi) {
        this.s = s;
        this.envoi = envoi;
    }

    /** État reçu du serveur : on le suit tant que le brouillon n'a pas été touché. */
    private void suivre(JsonObject st) {
        if (st == suivi) return;
        suivi = st;
        Blason b = st.has("blason") ? GSON.fromJson(st.get("blason"), Blason.class) : Blason.DEFAUT;
        int c = st.get("couleur").getAsInt();
        boolean touche = enregistre != null && modifie();
        enregistre = b;
        couleurEnregistree = c;
        if (!touche) annuler();
    }

    private boolean modifie() {
        return couleur != couleurEnregistree || !blason.equals(enregistre);
    }

    private void annuler() {
        blason = enregistre;
        couleur = couleurEnregistree;
        avant.clear();
    }

    private static void image(GuiGraphics g, net.minecraft.resources.ResourceLocation t, int x, int y, int w, int h) {
        LaptopScreen.image(g, t, x, y, w, h, w, h, 1F);
    }

    void render(GuiGraphics g, JsonObject st, boolean droit, int x, int y, int w, int h) {
        suivre(st);
        // À gauche : le blason en grand, puis ce que ça donne.
        zx = x + 2;
        zy = y + 2;
        round(g, zx - 2, zy - 2, COTE + 4, COTE + 4, INK);
        image(g, BlasonImages.image("brouillon", couleur, blason, Forme.CARRE), zx, zy, COTE, COTE);
        int ay = y + COTE + 6;
        // L'endroit du drapeau est la moitié gauche de son image.
        g.blit(BlasonImages.image("brouillon", couleur, blason, Forme.DRAPEAU), x, ay + 4, 51, 34, 0, 0, 51, 34, 102, 34);
        image(g, BlasonImages.image("brouillon", couleur, blason, Forme.MUR), x + 56, ay, 25, 41);
        image(g, BlasonImages.image("brouillon", couleur, blason, Forme.ECU), x + 85, ay + 12, 18, 21);
        if (!droit) {
            s.text(g, "Tu peux voir le blason, pas le modifier.", x + 112, y + 4, MUTED, 0, false);
            return;
        }
        boolean change = modifie();
        int by = ay + 46;
        s.button(g, x, by, 58, 18, "Enregistrer", change ? LaptopScreen.BLUE : LINE, change ? WHITE : MUTED, () -> {
            if (!modifie()) return;
            JsonObject o = new JsonObject();
            o.addProperty("couleur", couleur);
            o.add("blason", GSON.toJsonTree(blason));
            envoi.accept("faction.blason", o);
            // Le serveur répond avec le même blason : le brouillon n'est plus « en cours ».
            enregistre = blason;
            couleurEnregistree = couleur;
        });
        if (change) s.smallButton(g, x + 61, by, 41, 18, "Annuler", this::annuler);

        int rx = x + 112, rw = w - 112, tx = rx;
        for (int k = 0; k < SECTIONS.length; k++) {
            int tw = s.width(SECTIONS[k], 0) + 14;
            boolean on = section == k;
            round(g, tx, y, tw, 15, on ? INK : s.over(tx, y, tw, 15) ? 0xFFDCE3EB : LINE);
            s.textC(g, SECTIONS[k], tx + tw / 2, y + 4, on ? WHITE : INK, 0, false);
            final int n = k;
            clic(tx, y, tw, 15, () -> {
                section = n;
                s.focus = null;
            });
            tx += tw + 3;
        }
        int ry = y + 22;
        switch (section) {
            case 1 -> motifs(g, rx, ry, rw);
            case 2 -> symboles(g, rx, ry, rw);
            case 3 -> style(g, rx, ry);
            case 4 -> dessin(g, rx, ry, rw);
            default -> couleurs(g, rx, ry, rw);
        }
    }

    private void clic(int x, int y, int w, int h, Runnable action) {
        s.hit(x, y, w, h, LaptopScreen.HitKind.CLICK, action);
    }

    // ---- couleurs ----

    private int couleurDe(int cible) {
        return cible == 0 ? couleur : cible == 1 ? blason.couleur2() : blason.couche(cible == 3).couleur();
    }

    private void teinter(int c) {
        if (cible == 0) couleur = c;
        else blason = cible == 1 ? blason.avecCouleur2(c) : blason.avecCouche(cible == 3, blason.couche(cible == 3).avecCouleur(c));
    }

    private void couleurs(GuiGraphics g, int x, int y, int w) {
        for (int k = 0; k < CIBLES.length; k++) {
            boolean on = cible == k;
            int ry = y + k / 2 * 19, cx = x + k % 2 * 141;
            round(g, cx, ry, 138, 16, on ? INK : s.over(cx, ry, 138, 16) ? 0xFFDCE3EB : WHITE);
            pastille(g, cx + 4, ry + 3, 18, 10, couleurDe(k));
            s.text(g, CIBLES[k], cx + 28, ry + 4, on ? WHITE : INK, 0, false);
            final int n = k;
            clic(cx, ry, 138, 16, () -> {
                cible = n;
                hexa.value = "";
            });
        }
        y += 46;
        palette(g, x, y, w, couleurDe(cible), i -> teinter(Blason.PALETTE[i]));
        y += 36;
        s.text(g, "Ou un code couleur :", x, y + 5, MUTED, 0, false);
        int fx = x + s.width("Ou un code couleur :", 0) + 8;
        s.field(g, hexa, fx, y, 64, 18, false, false);
        s.smallButton(g, fx + 68, y, 50, 18, "Mettre", () -> {
            String h = hexa.value.strip().replace("#", "").toLowerCase(Locale.ROOT);
            if (!h.matches("[0-9a-f]{6}")) {
                FactionAdminApp.dire("Écris 6 caractères, par exemple #8E1F1A.");
                return;
            }
            teinter(Integer.parseInt(h, 16));
            hexa.value = "";
            s.focus = null;
        });
    }

    /** Les couleurs, sur deux rangées de 16. */
    private void palette(GuiGraphics g, int x, int y, int w, int choisie, IntConsumer action) {
        int pas = Math.min(17, w / 16);
        for (int i = 0; i < Blason.PALETTE.length; i++) {
            int px = x + i % 16 * pas, py = y + i / 16 * 16;
            if (Blason.PALETTE[i] == choisie) round(g, px - 1, py - 1, pas, 15, LaptopScreen.BLUE);
            pastille(g, px, py, pas - 2, 13, Blason.PALETTE[i]);
            final int n = i;
            clic(px, py, pas - 1, 14, () -> action.accept(n));
        }
    }

    /** Vraie couleur, même sur l'écran vert. */
    private void pastille(GuiGraphics g, int x, int y, int w, int h, int rgb) {
        s.realColors(() -> {
            g.fill(x, y, x + w, y + h, 0xFF4A5A4A);
            g.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFF000000 | rgb);
        });
    }

    // ---- motif, symbole ----

    private void motifs(GuiGraphics g, int x, int y, int w) {
        List<String> tous = Blason.MOTIFS;
        for (int i = 0; i < tous.size(); i++) {
            String m = tous.get(i);
            int px = x + 2 + i % 8 * 35, py = y + 2 + i / 8 * 28;
            cadre(g, px, py, 30, 22, m.equals(blason.motif()));
            image(g, BlasonImages.image("motif_" + m, couleur, Blason.DEFAUT.avecCouleur2(blason.couleur2()).avecMotif(m), Forme.MOTIF), px, py, 30, 22);
            clic(px, py, 30, 22, () -> blason = blason.avecMotif(m));
        }
        s.text(g, "Les couleurs se choisissent dans « Couleurs ».", x, y + 118, MUTED, 0, false);
    }

    /** Rangée de choix ; rend la largeur prise. */
    private int choix(GuiGraphics g, int x, int y, List<String> noms, int choisi, IntConsumer action) {
        int tx = x;
        for (int k = 0; k < noms.size(); k++) {
            int tw = s.width(noms.get(k), 0) + 12;
            boolean on = k == choisi;
            round(g, tx, y, tw, 14, on ? INK : s.over(tx, y, tw, 14) ? 0xFFDCE3EB : LINE);
            s.textC(g, noms.get(k), tx + tw / 2, y + 3, on ? WHITE : INK, 0, false);
            final int n = k;
            clic(tx, y, tw, 14, () -> action.accept(n));
            tx += tw + 3;
        }
        return tx - x;
    }

    private void changer(Blason.Couche c) {
        blason = blason.avecCouche(fond, c);
    }

    private void symboles(GuiGraphics g, int x, int y, int w) {
        choix(g, x, y, List.of("Devant", "Derrière"), fond ? 1 : 0, n -> fond = n == 1);
        choix(g, x, y + 18, Blason.CATEGORIES.stream().map(Blason.Categorie::nom).toList(), categorie, n -> categorie = n);
        y += 38;
        Blason.Couche c = blason.couche(fond);
        List<String> liste = Blason.CATEGORIES.get(categorie).symboles();
        for (int i = 0; i <= liste.size(); i++) {
            String sy = i == 0 ? "" : liste.get(i - 1);
            int px = x + 2 + i % 10 * 28, py = y + i / 10 * 28;
            cadre(g, px, py, 24, 24, sy.equals(c.symbole()));
            round(g, px, py, 24, 24, s.over(px, py, 24, 24) ? 0xFFDCE3EB : WHITE);
            if (i == 0) s.textC(g, "Rien", px + 12, py + 8, INK, 0, false);
            else LaptopScreen.image(g, BlasonImages.symbole(sy), px + 2, py + 2, 20, 20, 20, 20, 1F);
            clic(px, py, 24, 24, () -> changer(blason.couche(fond).avecSymbole(sy)));
        }
    }

    // ---- style des symboles ----

    private void style(GuiGraphics g, int x, int y) {
        Blason.Couche c = blason.couche(fond);
        ligne(g, "Symbole", x, y);
        choix(g, x + 70, y, List.of("Devant", "Derrière"), fond ? 1 : 0, n -> fond = n == 1);
        ligne(g, "Taille", x, y + 20);
        choix(g, x + 70, y + 20, List.of("1", "2", "3", "4", "5"), c.taille() - 1, n -> changer(c.avecTaille(n + 1)));
        ligne(g, "Combien", x, y + 40);
        choix(g, x + 70, y + 40, Blason.DISPOSITIONS, c.disposition(), n -> changer(c.avecDisposition(n)));
        ligne(g, "Contour", x, y + 60);
        choix(g, x + 70, y + 60, Blason.CONTOURS, c.contour(), n -> changer(c.avecContour(n)));
        ligne(g, "Sens", x, y + 80);
        s.smallButton(g, x + 70, y + 80, 60, 14, "Tourner", () -> changer(c.avecTour(c.tour() & 4 | c.tour() + 1 & 3)));
        s.smallButton(g, x + 133, y + 80, 60, 14, "Retourner", () -> changer(c.avecTour(c.tour() ^ 4)));
        if (c.symbole().isEmpty()) s.text(g, "Choisis d'abord un symbole dans « Symboles ».", x, y + 101, MUTED, 0, false);
        s.smallButton(g, x, y + 116, 110, 16, "Blason au hasard", this::hasard);
    }

    private void ligne(GuiGraphics g, String nom, int x, int y) {
        s.text(g, nom, x, y + 3, MUTED, 0, false);
    }

    /** Un blason tiré au hasard, avec des couleurs qui se voient ; le dessin fait à la main est gardé. */
    private void hasard() {
        RandomSource r = RandomSource.create();
        couleur = Blason.PALETTE[r.nextInt(Blason.PALETTE.length)];
        int c2 = contraste(r, couleur, couleur), c3 = contraste(r, couleur, c2);
        String devant = Blason.SYMBOLES.get(r.nextInt(Blason.SYMBOLES.size())), derriere = r.nextInt(4) == 0 ? Blason.SYMBOLES.get(r.nextInt(Blason.SYMBOLES.size())) : "";
        blason = new Blason(c2, Blason.MOTIFS.get(r.nextInt(Blason.MOTIFS.size())), new Blason.Couche(devant, c3, 3 + r.nextInt(2), r.nextInt(4) == 0 ? 1 + r.nextInt(4) : 0, r.nextInt(3), 0),
                new Blason.Couche(derriere, contraste(r, couleur, c3), 5, 0, 0, 0), blason.dessin());
    }

    /** La plus différente de ces deux couleurs, parmi quelques tirages. */
    private static int contraste(RandomSource r, int a, int b) {
        int mieux = 0, ecart = -1;
        for (int i = 0; i < 6; i++) {
            int c = Blason.PALETTE[r.nextInt(Blason.PALETTE.length)], e = Math.min(ecart(c, a), ecart(c, b));
            if (e > ecart) {
                ecart = e;
                mieux = c;
            }
        }
        return mieux;
    }

    private static int ecart(int a, int b) {
        return Math.abs((a >> 16 & 255) - (b >> 16 & 255)) + 2 * Math.abs((a >> 8 & 255) - (b >> 8 & 255)) + Math.abs((a & 255) - (b & 255));
    }

    private void cadre(GuiGraphics g, int x, int y, int w, int h, boolean choisi) {
        if (choisi) round(g, x - 2, y - 2, w + 4, h + 4, LaptopScreen.BLUE);
    }

    // ---- dessin ----

    private void dessin(GuiGraphics g, int x, int y, int w) {
        s.text(g, "Dessine avec la souris directement sur le blason.", x, y, INK, 0, false);
        y += 14;
        int tx = x;
        for (Outil o : Outil.values()) {
            int tw = s.width(o.nom, 0) + 14;
            boolean on = outil == o;
            round(g, tx, y, tw, 16, on ? INK : LINE);
            s.textC(g, o.nom, tx + tw / 2, y + 4, on ? WHITE : INK, 0, false);
            clic(tx, y, tw, 16, () -> outil = o);
            tx += tw + 3;
        }
        y += 24;
        palette(g, x, y, w, Blason.PALETTE[encre], i -> {
            encre = i;
            if (outil == Outil.GOMME) outil = Outil.CRAYON;
        });
        y += 40;
        s.smallButton(g, x, y, 90, 16, "Trait précédent", () -> {
            if (!avant.isEmpty()) blason = blason.avecDessin(avant.pop());
        });
        s.smallButton(g, x + 94, y, 90, 16, "Effacer le dessin", () -> {
            if (blason.dessin().isEmpty()) return;
            retenir();
            blason = blason.avecDessin("");
        });
        s.text(g, "Le dessin passe par-dessus le motif et le symbole.", x, y + 24, MUTED, 0, false);

        // La case visée, et le début du trait.
        int c = caseA(s.mx, s.my);
        if (c >= 0) {
            int px = zx + c % Blason.COTE * 3, py = zy + c / Blason.COTE * 3;
            s.realColors(() -> {
                g.fill(px - 1, py - 1, px + 4, py + 4, 0xFFFFFFFF);
                g.fill(px, py, px + 3, py + 3, 0xFF000000 | (outil == Outil.GOMME ? couleur : Blason.PALETTE[encre]));
            });
        }
        clic(zx, zy, COTE, COTE, () -> {
            retenir();
            casePrec = -1;
            toucher(caseA(s.mx, s.my));
        });
    }

    private void retenir() {
        avant.push(blason.dessin());
        if (avant.size() > 40) avant.removeLast();
    }

    private int caseA(double mx, double my) {
        int cx = Mth.floor((mx - zx) / 3), cy = Mth.floor((my - zy) / 3);
        return cx < 0 || cy < 0 || cx >= Blason.COTE || cy >= Blason.COTE ? -1 : cy * Blason.COTE + cx;
    }

    private void toucher(int c) {
        if (c < 0) return;
        char[] d = (blason.dessin().isEmpty() ? "0".repeat(Blason.COTE * Blason.COTE) : blason.dessin()).toCharArray();
        char v = outil == Outil.GOMME ? '0' : Character.forDigit(encre + 1, 36);
        if (outil == Outil.REMPLIR) {
            remplir(d, c, v);
        } else {
            // Un trait rapide saute des cases : on les relie.
            int x0 = casePrec < 0 ? c % Blason.COTE : casePrec % Blason.COTE, y0 = casePrec < 0 ? c / Blason.COTE : casePrec / Blason.COTE;
            int x1 = c % Blason.COTE, y1 = c / Blason.COTE, n = Math.max(1, Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0)));
            for (int i = 0; i <= n; i++) d[Math.round(Mth.lerp(i / (float) n, y0, y1)) * Blason.COTE + Math.round(Mth.lerp(i / (float) n, x0, x1))] = v;
        }
        casePrec = c;
        blason = blason.avecDessin(new String(d));
    }

    private static void remplir(char[] d, int depart, char v) {
        char vieux = d[depart];
        if (vieux == v) return;
        Deque<Integer> file = new ArrayDeque<>();
        file.add(depart);
        d[depart] = v;
        while (!file.isEmpty()) {
            int c = file.poll(), x = c % Blason.COTE;
            int[] voisins = {x > 0 ? c - 1 : -1, x < Blason.COTE - 1 ? c + 1 : -1, c - Blason.COTE, c + Blason.COTE};
            for (int n : voisins) if (n >= 0 && n < d.length && d[n] == vieux) {
                d[n] = v;
                file.add(n);
            }
        }
    }

    /** Trait en cours : vrai si l'onglet s'occupe de la souris. */
    boolean glisser(double mx, double my) {
        if (casePrec < 0 || section != 4) return false;
        int c = caseA(mx, my);
        if (c >= 0 && c != casePrec && outil != Outil.REMPLIR) toucher(c);
        return true;
    }

    void lacher() {
        casePrec = -1;
    }

    private static void round(GuiGraphics g, int x, int y, int w, int h, int argb) {
        fr.pandoramc.station.client.Ui.smoothRound(g, x, y, w, h, 4, argb);
    }
}
