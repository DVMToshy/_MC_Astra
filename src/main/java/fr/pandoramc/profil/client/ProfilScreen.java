package fr.pandoramc.profil.client;

import java.util.List;

import fr.pandoramc.profil.client.Exemples.Branche;
import fr.pandoramc.profil.client.Exemples.Quete;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;

/** Profil du joueur (F7) : sa fiche, son personnage qu'on fait tourner, et l'entrée des compétences et des quêtes. */
public class ProfilScreen extends FeuilleScreen {
    /** Ma fiche, envoyée par le serveur (vide = personnage pas encore créé). */
    public static CompoundTag fiche = new CompoundTag();

    private float angle = -22, vise = -22;
    private boolean tire;

    public ProfilScreen() {
        super("Profil", "fond_profil");
        Exemples.charger();
    }

    @Override
    void page(GuiGraphics g) {
        float cx = vw * 0.475F;
        if (!tire) angle += (vise - angle) * 0.2F;
        image(g, "ombre_sol", cx - 200, 760, 400, 62, true);
        joueur(g, cx, 790, 345, angle, 300);
        zone(cx - 190, 100, 380, 710, () -> tire = true);
        bouton(g, "", "ui_gauche", cx - 180, 830, 56, 48, 15, false, () -> vise -= 45);
        texteCentre(g, "Glisse pour le tourner", TEXTE, 15, cx, 854, CREME, true);
        bouton(g, "", "ui_droite", cx + 124, 830, 56, 48, 15, false, () -> vise += 45);

        tourner(g, 196, 432, -1.2F, () -> fiche(g));

        int acquises = 0, total = 0;
        for (Branche b : Exemples.BRANCHES) {
            acquises += b.acquises();
            total += b.competences.size();
        }
        float x = vw - 432;
        plaque(g, "plaque1", x, 72, "Compétences", acquises + " acquises sur " + total, Exemples.points + " points", "à dépenser",
                () -> minecraft.setScreen(new CompetencesScreen(this)));
        pose(g, "mini", x + 32, 172, 344, 152);
        g.pose().pushPose();
        g.pose().translate(x + 204, 248, 0);
        g.pose().scale(0.0907F, 0.0907F, 1);
        CompetencesScreen.reseau(g, true);
        g.pose().popPose();

        int nouvelles = 0;
        for (Quete q : Exemples.EN_COURS) if (q.nouvelle()) nouvelles++;
        String nb = Exemples.EN_COURS.size() + " en cours" + (nouvelles > 0 ? ", dont " + nouvelles + " nouvelle" + (nouvelles > 1 ? "s" : "") : "");
        plaque(g, "plaque2", x, 464, "Quêtes", nb, "Suivie :", Exemples.suivie, () -> minecraft.setScreen(new QuetesScreen(this)));
        float[] inclinaison = {-4, 3, -2, 5};
        for (int i = 0; i < Math.min(4, Exemples.EN_COURS.size()); i++) {
            float px = x + 32 + i * 88.7F;
            String t = "petit" + (i + 1);
            int c = Exemples.EN_COURS.get(i).couleur();
            tourner(g, px + 39, 640, inclinaison[i], () -> {
                pose(g, t, px, 587, 78, 106);
                rect(g, px + 14, 615, 50, 5, 0xFF4D3F28);
                for (int l = 0; l < 5; l++) rect(g, px + 14, 631 + l * 10, 50, 2, 0xFF8A7850);
                cachet(g, px + 39, 592, 28, c);
            });
        }
    }

    private void fiche(GuiGraphics g) {
        pose(g, "fiche", 24, 132, 344, 600);
        image(g, "ruban", 148, 124, 96, 24, false);
        float x = 58, w = 276;
        boolean cree = !fiche.getString("prenom").isEmpty();
        String prenom = cree ? fiche.getString("prenom") : minecraft.player == null ? "" : minecraft.player.getGameProfile().getName();
        String nom = fiche.getString("nom");
        // le nom sur une ligne s'il tient, sinon prénom puis nom
        String entier = (prenom + " " + nom).strip();
        float taille = Math.min(54, 54 * w / Math.max(1, largeur(entier, MAIN_GRAND, 54))), y = 178;
        if (taille >= 40 || nom.isEmpty()) {
            texte(g, entier, MAIN_GRAND, taille, x, y + 24, ENCRE, false);
            y += 68;
        } else {
            for (String s : new String[]{prenom, nom}) {
                texte(g, s, MAIN_GRAND, Math.min(48, 48 * w / Math.max(1, largeur(s, MAIN_GRAND, 48))), x, y + 20, ENCRE, false);
                y += 42;
            }
            y += 14;
        }
        if (!cree) {
            trait(g, x, y, w);
            paragraphe(g, "Ton personnage n’est pas encore créé. Écris /personnage dans le chat pour lui donner un nom et une histoire.",
                    MAIN, 28, 33, x, y + 14, w, ENCRE);
            return;
        }
        y = ligne(g, "Âge", fiche.getInt("age") + " ans", x, y, w);
        y = ligne(g, "Origine", fiche.getString("ville").isEmpty() ? "Inconnue" : fiche.getString("ville"), x, y, w);
        trait(g, x, y, w);
        texte(g, "Son histoire", TEXTE, 15, x, y + 34, ENCRE2, false);
        y += 48;
        String histoire = fiche.getString("histoire").isBlank() ? "Il ne parle pas de son passé." : fiche.getString("histoire");
        // une longue histoire s'écrit plus petit pour tenir sur la feuille
        float t = 28;
        List<String> lignes = couper(histoire, MAIN, t, w);
        while (t > 15 && lignes.size() * t * 1.18F > 694 - y) lignes = couper(histoire, MAIN, --t, w);
        for (String l : lignes) {
            if (y + t > 706) break;
            texte(g, l, MAIN, t, x, y + t * 0.59F, ENCRE, false);
            y += t * 1.18F;
        }
    }

    private static void trait(GuiGraphics g, float x, float y, float w) {
        rect(g, x, y, w, 2, 0x4D3C2C14);
    }

    private float ligne(GuiGraphics g, String nom, String valeur, float x, float y, float w) {
        trait(g, x, y, w);
        texte(g, nom, TEXTE, 15, x, y + 22, ENCRE2, false);
        float max = w - largeur(nom, TEXTE, 15) - 20;
        texteDroite(g, valeur, MAIN, Math.min(27, 27 * max / Math.max(1, largeur(valeur, MAIN, 27))), x + w, y + 21, ENCRE, false);
        return y + 42;
    }

    private void plaque(GuiGraphics g, String image, float x, float y, String titre, String sous, String bas1, String bas2, Runnable ouvrir) {
        boolean d = dessus(x, y, 408, 376);
        pose(g, image, x, y, 408, 376);
        if (d) rect(g, x + 4, y + 4, 400, 368, 0x12FFFFFF);
        texte(g, titre, POCHOIR, 38, x + 32, y + 47, CREME, true);
        texte(g, sous, TEXTE, 15, x + 32, y + 81, CREME, true);
        texte(g, bas1, TEXTE, 15, x + 32, y + 316, CREME, true);
        texte(g, bas2, TEXTE, 15, x + 32, y + 336, CREME, true);
        zone(x, y, 408, 376, () -> {
            papier();
            ouvrir.run();
        });
        bouton(g, "Ouvrir", null, x + 264, y + 304, 112, 44, 15, true, ouvrir);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (tire) {
            angle += (float) dragX / k * 0.9F;
            vise = angle;
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        tire = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }
}
