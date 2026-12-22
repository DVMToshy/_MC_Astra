package fr.pandoramc.profil.client;

import java.util.List;

import fr.pandoramc.profil.client.Exemples.Etape;
import fr.pandoramc.profil.client.Exemples.Quete;
import fr.pandoramc.profil.client.Exemples.Recompense;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.ItemStack;

/**
 * Quêtes reçues par le joueur : la liste à gauche, la lettre au milieu, les étapes et la récompense à droite.
 * Affichage seulement : les boutons ne changent rien pour l'instant.
 */
class QuetesScreen extends FeuilleScreen {
    private static final float[] INCLINAISON = {-0.8F, 0.7F, -0.5F, 1};

    private final Screen parent;
    /** Joueur dont le staff regarde les quêtes ; null = les miennes. */
    private final String nom;
    private boolean terminees;
    private int choix;

    QuetesScreen(Screen parent) {
        this(parent, null);
    }

    QuetesScreen(Screen parent, String nom) {
        super("Quêtes", "fond_quetes");
        this.parent = parent;
        this.nom = nom;
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    void page(GuiGraphics g) {
        bandeau(g, "Quêtes");
        if (nom != null) exemple(g, "Exemple : " + nom + " n’a pas encore de vraies quêtes");
        List<Quete> liste = terminees ? Exemples.TERMINEES : Exemples.EN_COURS;
        bouton(g, "En cours (" + Exemples.EN_COURS.size() + ")", null, 24, 100, 176, 48, 15, !terminees, () -> onglet(false));
        bouton(g, "Terminées (" + Exemples.TERMINEES.size() + ")", null, 208, 100, 176, 48, 15, terminees, () -> onglet(true));
        if (liste.isEmpty()) {
            texteCentre(g, "Aucune quête ici. Parle aux habitants ou regarde le tableau de quêtes.", MAIN, 34, vw / 2 + 180, 440, CREME, true);
            return;
        }
        choix = Math.min(choix, liste.size() - 1);
        for (int i = 0; i < Math.min(5, liste.size()); i++) bout(g, liste.get(i), i);
        Quete q = liste.get(choix);
        float toile = vw - 504, milieu = (400 + toile) / 2;
        tourner(g, milieu, 462, -1.4F, () -> lettre(g, q, milieu - 224));
        details(g, q, toile);
    }

    private void onglet(boolean fini) {
        terminees = fini;
        choix = 0;
    }

    private void bout(GuiGraphics g, Quete q, int i) {
        boolean on = i == choix;
        float x = on ? 44 : 24, y = 168 + i * 126;
        tourner(g, x + 176, y + 56, on ? 0 : INCLINAISON[i % 4], () -> {
            pose(g, "bout" + (i % 4 + 1), x, y, 352, 112);
            if (dessus(24, y, 352, 112) && !on) rect(g, x + 8, y + 8, 336, 96, 0x18FFFFFF);
            cachet(g, x + 35, y + 56, 30, q.couleur());
            float tx = x + 62, w = 254, t = Math.min(27, 27 * w / Math.max(1, largeur(q.titre(), MAIN, 27)));
            texte(g, q.titre(), MAIN, t, tx, y + 40, ENCRE, false);
            if (on) rect(g, tx, y + 54, largeur(q.titre(), MAIN, t), 3, ROUGE);
            texte(g, q.qui(), TEXTE, 14, tx, y + 74, ENCRE2, false);
            int n = q.finies(), tot = q.etapes().size();
            boolean rendre = n == tot - 1 && tot > 2;
            String etat = q.terminee() ? "Terminée" : q.nouvelle() ? "Nouvelle" : rendre ? "À rendre" : n + (n > 1 ? " étapes sur " : " étape sur ") + tot;
            texteDroite(g, etat, TEXTE, 14, tx + w, y + 74, q.terminee() || rendre ? 0xFF2C4F14 : q.nouvelle() ? 0xFF96300F : ENCRE2, false);
            if (!q.terminee() && q.titre().equals(Exemples.suivie)) {
                float sw = largeur("Suivie", POCHOIR, 13) + 18, sx = x + 338 - sw;
                tourner(g, sx + sw / 2, y + 18, 5, () -> {
                    rect(g, sx, y + 8, sw, 21, ROUGE);
                    rect(g, sx + 2, y + 10, sw - 4, 17, 0xFFCDBD94);
                    texte(g, "Suivie", POCHOIR, 13, sx + 9, y + 18.5F, ROUGE, false);
                });
            }
        });
        zone(24, y, 372, 112, () -> {
            papier();
            choix = i;
        });
    }

    private void lettre(GuiGraphics g, Quete q, float x) {
        pose(g, "feuille", x, 142, 448, 640);
        cachet(g, x + 224, 152, 84, q.couleur());
        float y = paragraphe(g, q.titre(), MAIN_GRAND, 46, 44, x + 50, 212, 348, ENCRE);
        paragraphe(g, q.texte(), MAIN, 31, 38, x + 50, y + 22, 348, ENCRE);
        texteDroite(g, q.qui(), MAIN_GRAND, 38, x + 374, 712, ENCRE, false);
    }

    private void details(GuiGraphics g, Quete q, float x0) {
        pose(g, "toile", x0, 96, 472, 776);
        float x = x0 + 40, w = 392;
        tourner(g, x + 42, 186, -3, () -> {
            rect(g, x + 2, 144, 84, 92, 0x70000000);
            rect(g, x, 140, 84, 92, 0xFFEBE3CC);
            rect(g, x + 6, 146, 72, 72, 0xFF47443C);
            image(g, "tetes/" + q.tete(), x + 9, 152, 66, 66, true);
        });
        texte(g, q.qui(), MAIN_GRAND, 36, x + 104, 160, CREME, false);
        texte(g, q.role(), TEXTE, 15, x + 104, 192, CREME, false);
        texte(g, q.lieu(), TEXTE, 14, x + 104, 216, 0xFFD8D0AE, false);

        texte(g, "Étapes", POCHOIR, 22, x, 271, CREME, false);
        float y = 292;
        for (int i = 0; i < q.etapes().size(); i++) {
            Etape e = q.etapes().get(i);
            boolean fini = e.finie();
            if (i > 0) rect(g, x, y, w, 2, 0x66141408);
            rect(g, x, y + 14, 24, 24, CREME);
            rect(g, x + 3, y + 17, 18, 18, 0xFF43482F);
            if (fini) icone(g, "ui_coche", x + 14, y + 23, 34, 0xFFB9DC8C);
            int c = fini ? 0xFFD0C8A6 : CREME;
            texte(g, e.nom(), TEXTE, 16, x + 38, y + 26, c, false);
            if (fini) rect(g, x + 38, y + 26, largeur(e.nom(), TEXTE, 16), 2, c);
            if (e.total() > 1) texteDroite(g, e.fait() + " / " + e.total(), TEXTE, 16, x + w, y + 26, c, false);
            y += 51;
        }
        y += 22;
        texte(g, "Récompense", POCHOIR, 22, x, y + 13, CREME, false);
        y += 38;
        float cw = (w - 16) / 3;
        int i = 0;
        for (Recompense r : q.recompenses()) {
            float cx = x + i++ * (cw + 8);
            image(g, "case", cx, y, cw, 136, false);
            objet(g, r.objet(), cx + cw / 2, y + 48, 66);
            legende(g, r.nom(), cx + cw / 2, y + 109, cw - 16);
            if (r.nombre() > 1) {
                g.pose().pushPose();
                g.pose().translate(0, 0, 400);
                texteDroite(g, "×" + r.nombre(), TEXTE, 15, cx + cw - 11, y + 19, CREME, true);
                g.pose().popPose();
            }
        }
        if (i < 3) {
            float cx = x + i * (cw + 8);
            image(g, "case", cx, y, cw, 136, false);
            texteCentre(g, "+1", POCHOIR, 34, cx + cw / 2, y + 48, CREME, false);
            legende(g, "Point de compétence", cx + cw / 2, y + 109, cw - 16);
        }

        if (q.terminee()) {
            texte(g, "Quête terminée, récompense reçue", MAIN, 28, x, 806, 0xFFC5E39C, false);
            return;
        }
        if (nom != null) return;
        boolean suivie = q.titre().equals(Exemples.suivie);
        bouton(g, suivie ? "Ne plus suivre" : "Suivre cette quête", null, x, 774, w - 158, 56, 16, !suivie, this::bientot);
        bouton(g, "Abandonner", null, x + w - 150, 774, 150, 56, 16, false, this::bientot);
    }

    private void bientot() {
        dire("Les quêtes arrivent bientôt.");
    }

    private void legende(GuiGraphics g, String s, float cx, float cy, float w) {
        List<String> l = couper(s, TEXTE, 13, w);
        float y = cy - (l.size() - 1) * 8.5F;
        for (String t : l) {
            texteCentre(g, t, TEXTE, 13, cx, y, CREME, false);
            y += 17;
        }
    }

    private static void objet(GuiGraphics g, ItemStack s, float cx, float cy, float taille) {
        if (s.isEmpty()) return;
        g.pose().pushPose();
        g.pose().translate(cx - taille / 2, cy - taille / 2, 0);
        g.pose().scale(taille / 16, taille / 16, 1);
        g.renderItem(s, 0, 0);
        g.pose().popPose();
    }
}
