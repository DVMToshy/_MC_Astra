package fr.pandoramc.accueil.client;

import java.io.IOException;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/** Le refuge dans le tunnel : un film de 30 secondes en boucle, avec le feu, les ampoules et les braises en direct. */
final class RefugeScreen extends AccueilScreen {
    private static final ResourceLocation TEXTE = Accueil.id("accueil_texte");
    private static final float TITRE_L = 1360 / 2F, TITRE_H = 260 / 2F;
    /** Le brasero et les ampoules, en pixels du décor. */
    private static final float FEU_X = 1318, FEU_Y = 640;
    private static final float[][] AMPOULES = {{961, 287, 260}, {915, 392, 170}, {895, 436, 120}};
    private static final int BRAISES = 34;

    private Film film;

    @Override
    void charger() throws IOException {
        film = new Film(photo("refuge"), Accueil.id("accueil/refuge.film"));
    }

    @Override
    public void removed() {
        if (film != null) film.close();
        film = null;
        super.removed();
    }

    // --- Décor ---------------------------------------------------------------------------------

    @Override
    void decor(GuiGraphics g, float mx, float my) {
        if (film != null) film.avancer();
        float t = secondes(), tour = t * Mth.TWO_PI / 30;
        // léger mouvement de caméra, un aller-retour toutes les 30 secondes
        float zoom = 1.025F + 0.012F * Mth.sin(tour);
        g.pose().pushPose();
        g.pose().translate(vw / 2 + 9 * Mth.cos(tour), vh / 2 + 4 * Mth.sin(tour * 2), 0);
        g.pose().scale(zoom, zoom, 1);
        g.pose().translate(-vw / 2 + dx, -vh / 2 + dy, 0);
        g.pose().scale(e, e, 1);
        image(g, decorId("refuge"), 0, 0, 1920, 1080, -1, false);
        lueurs(g, t);
        fumee(g, t);
        braises(g, t);
        g.pose().popPose();
    }

    private void lueurs(GuiGraphics g, float t) {
        // le feu danse : la lumière monte et descend sur tout le quai
        float feu = 0.5F + 0.22F * Mth.sin(t * 7.3F) + 0.16F * Mth.sin(t * 12.7F + 1) + 0.12F * Mth.sin(t * 23.1F + 2);
        halo(g, FEU_X, FEU_Y, 760, alpha(0xFF7A28, 0.04F + 0.13F * feu));
        halo(g, FEU_X, FEU_Y - 6, 190, alpha(0xFFA040, 0.10F + 0.26F * feu));
        for (int i = 0; i < AMPOULES.length; i++) {
            float[] a = AMPOULES[i];
            halo(g, a[0], a[1], a[2] * 1.1F, alpha(0xFFD090, 0.10F + 0.03F * Mth.sin(t * 2.1F + i * 2)));
        }
        // faux contact : la deuxième ampoule saute de temps en temps
        float c = (t + 4) % 11;
        if (c < 0.9F && Mth.sin(c * 41) + Mth.sin(c * 67) > 0.2F) {
            float[] a = AMPOULES[1];
            dessin(g, "halo", a[0] - 150, a[1] - 110, 300, 240, 0xC0000000, false);
        }
    }

    private void fumee(GuiGraphics g, float t) {
        for (int i = 0; i < 7; i++) {
            float v = (t / 7 + i / 7F) % 1, r = 40 + 130 * v;
            float x = FEU_X + 26 * Mth.sin(i * 2.4F + v * 3) + 40 * v, y = FEU_Y - 50 - 330 * v;
            dessin(g, "halo", x - r, y - r, 2 * r, 2 * r, alpha(0x8A6E58, 0.11F * Mth.sin(v * Mth.PI)), false);
        }
    }

    private void braises(GuiGraphics g, float t) {
        for (int i = 0; i < BRAISES; i++) {
            float vie = 2.6F + hasard(i, 1) * 3, age = t / vie + hasard(i, 2);
            int n = (int) age;
            float v = age - n;
            // un nouveau chemin à chaque départ
            float x = FEU_X + (hasard(i, n + 3) - 0.5F) * 80 + (hasard(i, n + 9) - 0.4F) * 190 * v + 14 * Mth.sin(v * 9 + i);
            float y = FEU_Y - 26 - (200 + 260 * hasard(i, n + 5)) * v, s = 3 + 4 * hasard(i, 7) * (1 - v);
            int c = alpha(v < 0.4F ? 0xFFC65A : 0xFF7A2A, Math.min(1, v * 8) * (1 - v) * (0.75F + 0.25F * Mth.sin(t * 17 + i)));
            degrade(g, x - s / 2, y - s / 2, x + s / 2, y + s / 2, c, c, c, c, true);
        }
    }

    private void halo(GuiGraphics g, float x, float y, float r, int argb) {
        dessin(g, "halo", x - r, y - r, 2 * r, 2 * r, argb, true);
    }

    private static float hasard(int a, int b) {
        int h = a * 374761393 + b * 668265263;
        h = (h ^ h >>> 13) * 1274126177;
        return ((h ^ h >>> 16) & 0xFFFF) / 65536F;
    }

    // --- Menu ----------------------------------------------------------------------------------

    private float haut() {
        return (vh - 900) / 2;
    }

    @Override
    void page(GuiGraphics g) {
        int a = 0xE0080503, b = 0x99080503, c = 0x00080503;
        degrade(g, 0, 0, 410, vh, a, b, b, a, false);
        degrade(g, 410, 0, 820, vh, b, c, c, b, false);
        dessin(g, "titre_refuge", 80, haut() + 292, TITRE_L, TITRE_H, -1, false);
        mentions(g, 84, vh - 50, false, 0xFFB9AA92);
    }

    @Override
    void liens() {
        float y = haut() + 450;
        lien("Rejoindre le serveur", 84, y, largeur("Rejoindre le serveur", TEXTE, 32) + 64, 74, this::rejoindre, (g, l, choisi) -> {
            if (choisi) rect(g, l.x - 4, l.y - 4, l.w + 8, l.h + 8, 0xFFFFF3DC);
            rect(g, l.x, l.y, l.w, l.h, choisi ? 0xFFFFC27A : 0xFFF5A34A);
            texte(g, l.nom, TEXTE, 32, l.x + 32, l.y + l.h / 2, 0xFF241305);
        });
        y += 88;
        y = simple("Jouer en solo", y, this::solo);
        y = simple("Options", y, this::options);
        if (!Accueil.reglage("discord").isEmpty()) y = simple("Discord", y, this::discord);
        simple("Quitter", y, this::quitter);
    }

    private float simple(String nom, float y, Runnable action) {
        lien(nom, 84, y, largeur(nom, TEXTE, 32) + 24, 54, action, (g, l, choisi) ->
                texte(g, l.nom, TEXTE, 32, l.x + (choisi ? 12 : 0), l.y + l.h / 2, choisi ? 0xFFFFB35A : 0xFFF3E6CD));
        return y + 56;
    }
}
