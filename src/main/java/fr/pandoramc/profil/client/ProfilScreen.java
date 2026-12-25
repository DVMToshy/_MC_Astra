package fr.pandoramc.profil.client;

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

        String pseudo = minecraft.player == null ? "" : minecraft.player.getGameProfile().getName();
        fiche(g, fiche, pseudo, 24, 132, "Ton personnage n’est pas encore créé. Écris /personnage dans le chat pour lui donner un nom et un caractère.");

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
