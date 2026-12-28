package fr.pandoramc.accueil.client;

import java.io.IOException;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;

/** Le camp de survivants dans la grande rue d'Ashwood : un film de 32 secondes en boucle, avec la lueur et la fumée du feu en direct. */
final class AshwoodScreen extends AccueilScreen {
    /** Le feu de camp, en pixels du décor. */
    private static final float FEU_X = 1399, FEU_Y = 738;
    private static final int DUREE = 32;

    private Film film;

    @Override
    void charger() throws IOException {
        film = new Film(photo("ashwood"), Accueil.id("accueil/ashwood.film"));
    }

    @Override
    public void removed() {
        if (film != null) film.close();
        film = null;
        super.removed();
    }

    @Override
    void decor(GuiGraphics g, float mx, float my) {
        if (film != null) film.avancer();
        float t = secondes(), tour = t * Mth.TWO_PI / DUREE;
        // léger mouvement de caméra, un aller-retour par boucle
        float zoom = 1.025F + 0.012F * Mth.sin(tour);
        g.pose().pushPose();
        g.pose().translate(vw / 2 + 9 * Mth.cos(tour), vh / 2 + 4 * Mth.sin(tour * 2), 0);
        g.pose().scale(zoom, zoom, 1);
        g.pose().translate(-vw / 2 + dx, -vh / 2 + dy, 0);
        g.pose().scale(e, e, 1);
        image(g, decorId("ashwood"), 0, 0, 1920, 1080, -1, false);
        lueur(g, t);
        fumee(g, t);
        g.pose().popPose();
    }

    /** Le feu danse : sa lumière monte et descend sur le camp. */
    private void lueur(GuiGraphics g, float t) {
        float feu = 0.5F + 0.22F * Mth.sin(t * 5.3F) + 0.16F * Mth.sin(t * 8.7F + 1) + 0.12F * Mth.sin(t * 15.1F + 2);
        halo(g, 560, alpha(0xFF7A28, 0.02F + 0.08F * feu));
        halo(g, 170, alpha(0xFFA040, 0.05F + 0.15F * feu));
    }

    private void fumee(GuiGraphics g, float t) {
        for (int i = 0; i < 8; i++) {
            float v = (t / 8 + i / 8F) % 1, r = 28 + 105 * v;
            float x = FEU_X + 18 * Mth.sin(i * 2.4F + v * 4) * v - 14 * v, y = FEU_Y - 190 - 400 * v;
            dessin(g, "halo", x - r, y - r, 2 * r, 2 * r, alpha(0xC9AE9A, 0.13F * Mth.sin(v * Mth.PI)), false);
        }
    }

    private void halo(GuiGraphics g, float r, int argb) {
        dessin(g, "halo", FEU_X - r, FEU_Y - r, 2 * r, 2 * r, argb, true);
    }
}
