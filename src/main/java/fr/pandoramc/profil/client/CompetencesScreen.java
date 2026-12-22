package fr.pandoramc.profil.client;

import java.util.List;

import com.mojang.math.Axis;

import fr.pandoramc.profil.client.Exemples.Branche;
import fr.pandoramc.profil.client.Exemples.Competence;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;

/**
 * Compétences : une grande carte avec le joueur au centre et une branche par métier tout autour.
 * On la déplace en glissant et on zoome à la molette. Affichage seulement : « Débloquer » ne fait rien pour l'instant.
 */
class CompetencesScreen extends FeuilleScreen {
    private static final float CARTE_W = 2340, CARTE_H = 1500, RAYON = 32;
    private static final float VX = 24, VY = 90, VH = 726;
    private static final float ZMIN = 0.44F, ZMAX = 1.3F, Z0 = 0.78F;

    private final Screen parent;
    /** Personnage montré au centre et son nom ; {@code staff} : on regarde le profil d'un autre joueur. */
    private final LivingEntity modele;
    private final String nom;
    private final boolean staff;
    /** Point de la carte au centre de la vue (0, 0 = le joueur) et zoom ; puis ceux vers lesquels on glisse. */
    private float x, y, z = Z0, vx, vy, vz = Z0;
    private boolean tire, glisse;
    private float parcouru;
    private Competence choisie, visee;

    CompetencesScreen(Screen parent) {
        this(parent, null, null);
    }

    /** {@code nom} null = mes compétences ; sinon celles d'un autre joueur, vues par le staff. */
    CompetencesScreen(Screen parent, LivingEntity modele, String nom) {
        super("Compétences", "fond_carte");
        this.parent = parent;
        this.staff = nom != null;
        this.modele = staff ? modele : Minecraft.getInstance().player;
        String moi = ProfilScreen.fiche.getString("prenom");
        this.nom = staff ? nom : !moi.isEmpty() || this.modele == null ? moi : Minecraft.getInstance().player.getGameProfile().getName();
        for (Branche b : Exemples.BRANCHES) for (Competence c : b.competences) if (choisie == null && c.ouverte()) choisie = c;
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    private float vueW() {
        return vw * 275 / 360 - 20 - VX;
    }

    private void viser(float nx, float ny, float nz) {
        vz = Mth.clamp(nz, ZMIN, ZMAX);
        // la carte reste toujours dans la vue
        float dx = Math.max(0, CARTE_W / 2 + 40 / vz - vueW() / 2 / vz), dy = Math.max(0, CARTE_H / 2 + 40 / vz - VH / 2 / vz);
        vx = Mth.clamp(nx, -dx, dx);
        vy = Mth.clamp(ny, -dy, dy);
    }

    @Override
    void page(GuiGraphics g) {
        bandeau(g, "Compétences");
        if (staff) exemple(g, "Exemple : " + nom + " n’a pas encore de vraies compétences");
        else {
            image(g, "ruban", vw - 312, 12, 288, 48, false);
            texteCentre(g, points(Exemples.points) + " à dépenser", MAIN, 28, vw - 168, 36, ENCRE, false);
        }

        float w = vueW();
        viser(vx, vy, vz);
        float e = tire ? 1 : 0.25F;
        x += (vx - x) * e;
        y += (vy - y) * e;
        z += (vz - z) * e;

        rect(g, VX - 12, VY - 12, w + 24, VH + 24, 0xFF1A1917);
        rect(g, VX - 8, VY - 8, w + 16, VH + 16, 0xFF6B655A);
        rect(g, VX - 4, VY - 4, w + 8, VH + 8, 0xFF23211E);
        rect(g, VX, VY, w, VH, 0xFF171613);
        g.enableScissor(Math.round(VX * k), Math.round((VY + oy) * k), Math.round((VX + w) * k), Math.round((VY + oy + VH) * k));
        zone(VX, VY, w, VH, () -> {
            tire = true;
            glisse = false;
            parcouru = 0;
            visee = null;
            Competence c = sous();
            if (c != null) visee = c;
        });
        g.pose().pushPose();
        g.pose().translate(VX + w / 2 - x * z, VY + VH / 2 - y * z, 0);
        g.pose().scale(z, z, 1);
        carte(g);
        g.pose().popPose();
        g.pose().pushPose();
        g.pose().translate(0, 0, 600);
        legende(g, VX + 14, VY + VH - 54);
        float bx = VX + w - 14 - 104, by = VY + VH - 58;
        bouton(g, "Tout voir", null, bx, by, 104, 44, 15, false, () -> viser(0, 0, ZMIN));
        bouton(g, "Centrer", null, bx - 110, by, 104, 44, 15, false, () -> viser(0, 0, Z0));
        bouton(g, "", "ui_plus", bx - 164, by, 48, 44, 15, false, () -> viser(vx, vy, vz * 1.25F));
        bouton(g, "", "ui_moins", bx - 218, by, 48, 44, 15, false, () -> viser(vx, vy, vz / 1.25F));
        g.pose().popPose();
        g.disableScissor();

        // un bouton par branche, pour y aller tout de suite
        int n = Math.max(1, Exemples.BRANCHES.size());
        float bw = (w + 8 - 8 * (n - 1)) / n;
        for (int i = 0; i < Exemples.BRANCHES.size(); i++) {
            Branche b = Exemples.BRANCHES.get(i);
            float x0 = VX - 4 + i * (bw + 8), y0 = 836;
            boolean d = dessus(x0, y0, bw, 46);
            rect(g, x0, y0 + 3, bw, 46, 0x80000000);
            rect(g, x0, y0, bw, 46, melange(b.couleur, 0xFFFFFFFF, 0.24F));
            rect(g, x0 + 2, y0 + 2, bw - 4, 42, d ? melange(b.couleur, 0xFFFFFFFF, 0.12F) : b.couleur);
            String nb = b.acquises() + "/" + b.competences.size();
            float tw = largeur(b.nom, POCHOIR, 19), nw = largeur(nb, TEXTE, 14), tx = x0 + (bw - tw - 9 - nw) / 2;
            texte(g, b.nom, POCHOIR, 19, tx, y0 + 23, 0xFFFBF4E0, false);
            texte(g, nb, TEXTE, 14, tx + tw + 9, y0 + 23, 0xFFFBF4E0, false);
            zone(x0, y0, bw, 46, () -> {
                papier();
                allerA(b);
            });
        }
        note(g);
    }

    private void allerA(Branche b) {
        float x1 = Float.MAX_VALUE, x2 = -x1, y1 = x1, y2 = -x1;
        for (Competence c : b.competences) {
            x1 = Math.min(x1, c.x);
            x2 = Math.max(x2, c.x);
            y1 = Math.min(y1, c.y);
            y2 = Math.max(y2, c.y);
        }
        viser((x1 + x2) / 2, (y1 + y2) / 2, 0.86F);
    }

    static String points(int n) {
        return n + (n > 1 ? " points" : " point");
    }

    // --- Carte ---------------------------------------------------------------------------------

    private void carte(GuiGraphics g) {
        image(g, "carte", -CARTE_W / 2, -CARTE_H / 2, CARTE_W, CARTE_H, false);
        reseau(g, false);
        for (Branche b : Exemples.BRANCHES) {
            // grand titre au bout de la branche
            float tx = b.sy == 0 ? b.sx * 6.75F * Exemples.PAS_X : b.sx * 5.6F * Exemples.PAS_X, ty = b.sy * 4.5F * Exemples.PAS_Y;
            rect(g, tx - 115, ty - 26, 230, 58, 0x66281C0C);
            rect(g, tx - 115, ty - 29, 230, 58, melange(b.couleur, 0xFFFFFFFF, 0.24F));
            rect(g, tx - 112, ty - 26, 224, 52, b.couleur);
            String nb = b.acquises() + "/" + b.competences.size();
            float w = largeur(b.nom, POCHOIR, 30), l = largeur(nb, TEXTE, 20), x0 = tx - (w + 12 + l) / 2;
            texte(g, b.nom, POCHOIR, 30, x0, ty, 0xFFFBF4E0, false);
            texte(g, nb, TEXTE, 20, x0 + w + 12, ty, 0xFFFBF4E0, false);
            if (z > 0.56F) for (Competence c : b.competences) nom(g, c);
        }
        if (choisie != null) image(g, "entoure", choisie.x - 47, choisie.y - 47, 94, 94, true);
        polaroid(g);
    }

    private void nom(GuiGraphics g, Competence c) {
        List<String> lignes = couper(c.nom, TEXTE, 18, c.colonne ? 136 : 172);
        boolean haut = c.y < 0;
        float cy = c.colonne ? c.y - 9 - (lignes.size() - 1) * 10.5F : haut ? c.y - 51 - (lignes.size() - 1) * 21 : c.y + 49;
        for (String l : lignes) {
            float w = largeur(l, TEXTE, 18);
            float tx = !c.colonne ? c.x - w / 2 : c.x > 0 ? c.x - 40 - w : c.x + 40;
            // un peu de clair autour des lettres, pour les lire par-dessus les traits
            for (int[] d : new int[][]{{-2, 0}, {2, 0}, {0, -2}, {0, 2}}) texte(g, l, TEXTE, 18, tx + d[0], cy + d[1], 0xB0D3C6A2, false);
            texte(g, l, TEXTE, 18, tx, cy, c.acquise || c.ouverte() ? ENCRE : 0xFF4F4329, false);
            cy += 21;
        }
    }

    private void polaroid(GuiGraphics g) {
        tourner(g, 0, -2, -2.5F, () -> {
            rect(g, -72, -82, 148, 172, 0x70281C0A);
            rect(g, -74, -88, 148, 172, 0xFFEBE3CC);
            rect(g, -64, -78, 128, 122, 0xFF47443C);
            float t = Math.min(26, 26 * 134 / Math.max(1, largeur(nom, MAIN, 26)));
            texteCentre(g, nom, MAIN, t, 0, 63, ENCRE, false);
        });
        // la photo : le vrai joueur, coupé au bord du cadre
        float cx = VX + vueW() / 2 - x * z, cy = VY + oy + VH / 2 - y * z;
        g.enableScissor(Math.round((cx - 62 * z) * k), Math.round((cy - 75 * z) * k), Math.round((cx + 62 * z) * k), Math.round((cy + 39 * z) * k));
        personnage(g, modele, 0, 212, 146, 14, 250);
        g.disableScissor();
        g.pose().pushPose();
        g.pose().translate(0, 0, 500);
        tourner(g, 0, -90, 0.5F, () -> image(g, "ruban", -48, -101, 96, 24, false));
        g.pose().popPose();
    }

    /** Traits et ronds de toutes les branches, centrés sur (0, 0). {@code mini} : version épaisse pour la plaque du profil. */
    static void reseau(GuiGraphics g, boolean mini) {
        g.drawManaged(() -> {
            for (int passe = 0; passe < 2; passe++) for (Branche b : Exemples.BRANCHES) for (Competence c : b.competences) {
                if (c.acquise == (passe == 1)) lien(g, c, mini);
            }
        });
        for (Branche b : Exemples.BRANCHES) for (Competence c : b.competences) {
            int coul = b.couleur;
            boolean ouverte = c.ouverte();
            float r = mini ? 42 : RAYON;
            int bord = c.acquise ? melange(coul, 0xFF140E06, 0.45F) : ouverte ? coul : 0xFF9C8D68;
            disque(g, c.x, c.y, r, bord);
            disque(g, c.x, c.y, r - (mini ? 16 : ouverte ? 4 : 3), c.acquise ? coul : ouverte ? 0xFFEFE5C8 : 0xFFB9AB86);
            if (mini) continue;
            icone(g, c.icone, c.x, c.y, 34, c.acquise ? 0xFFFBF4E0 : ouverte ? coul : 0xFF6A5C40);
            if (!ouverte) {
                disque(g, c.x + 26, c.y + 25, 12.5F, 0xFFCDBF99);
                disque(g, c.x + 26, c.y + 25, 10.5F, c.acquise ? ENCRE : 0xFF76684A);
                icone(g, c.acquise ? "ui_coche" : "ui_cadenas", c.x + 26, c.y + 25, 13, 0xFFF6EED7);
            }
        }
        if (mini) disque(g, 0, 0, 80, ENCRE);
    }

    /** Trait de métro entre une compétence et la précédente : droit, puis en biais. */
    private static void lien(GuiGraphics g, Competence c, boolean mini) {
        boolean vif = c.acquise || c.ouverte();
        int coul = vif ? c.branche.couleur : 0xFFA39470;
        float ep = mini ? (c.acquise ? 34 : 18) : c.acquise ? 13 : 7;
        boolean plein = c.acquise || mini;
        float ax = c.apres == null ? 0 : c.apres.x, ay = c.apres == null ? 0 : c.apres.y;
        float dx = c.x - ax, dy = c.y - ay, m = Math.min(Math.abs(dx), Math.abs(dy));
        float px, py;
        if (c.apres == null) { // d'abord vers le haut ou le bas, puis en biais
            px = ax;
            py = c.y - Math.signum(dy) * m;
            if (dy == 0) py = ay;
        } else {
            px = c.x - Math.signum(dx) * m;
            py = ay;
        }
        if (Math.hypot(px - ax, py - ay) > 1) trait(g, ax, ay, px, py, ep, coul, plein);
        trait(g, px, py, c.x, c.y, ep, coul, plein);
        if (plein && !mini) trait(g, px - ep / 3, py, px + ep / 3, py, ep * 0.7F, coul, true);
    }

    private static void trait(GuiGraphics g, float ax, float ay, float bx, float by, float ep, int coul, boolean plein) {
        float l = (float) Math.hypot(bx - ax, by - ay);
        if (l < 0.5F) return;
        g.pose().pushPose();
        g.pose().translate(ax, ay, 0);
        g.pose().mulPose(Axis.ZP.rotation((float) Math.atan2(by - ay, bx - ax)));
        g.pose().translate(0, -ep / 2, 0);
        g.pose().scale(1, ep, 1);
        if (plein) g.fill(0, 0, Math.round(l), 1, coul);
        else for (float d = 0; d < l; d += 21) g.fill(Math.round(d), 0, Math.round(Math.min(l, d + 13)), 1, coul);
        g.pose().popPose();
    }

    private void legende(GuiGraphics g, float x0, float y0) {
        String[] noms = {"Acquise", "Disponible", "Fermée"};
        float w = 28 - 18;
        for (String s : noms) w += 15 + 8 + largeur(s, TEXTE, 14) + 18;
        rect(g, x0, y0, w, 40, 0xE61C1A16);
        float tx = x0 + 14, cy = y0 + 20;
        for (int i = 0; i < 3; i++) {
            disque(g, tx + 7.5F, cy, 7.5F, i == 2 ? 0xFF7D725A : CREME);
            if (i == 1) disque(g, tx + 7.5F, cy, 4.5F, 0xFF1C1A16);
            texte(g, noms[i], TEXTE, 14, tx + 23, cy, CREME, false);
            tx += 23 + largeur(noms[i], TEXTE, 14) + 18;
        }
    }

    // --- Note de droite ------------------------------------------------------------------------

    private void note(GuiGraphics g) {
        float x0 = vw * 275 / 360 + (vw * 85 / 360 - 304) / 2, y0 = 106;
        pose(g, "note", x0, y0, 304, 760);
        tourner(g, x0 + 152, y0 + 2, -2, () -> image(g, "ruban", x0 + 104, y0 - 10, 96, 24, false));
        Competence c = choisie;
        if (c == null) return;
        int coul = c.branche.couleur;
        boolean ouverte = c.ouverte();
        float tx = x0 + 28, w = 248, y1 = y0 + 44;
        disque(g, tx + 42, y1 + 42, 42, c.acquise ? melange(coul, 0xFF140E06, 0.45F) : ouverte ? coul : 0xFF9C8D68);
        disque(g, tx + 42, y1 + 42, 38, c.acquise ? coul : ouverte ? 0xFFEFE5C8 : 0xFFB9AB86);
        icone(g, c.icone, tx + 42, y1 + 42, 46, c.acquise ? 0xFFFBF4E0 : ouverte ? coul : 0xFF6A5C40);
        texte(g, c.branche.nom, POCHOIR, 20, tx, y1 + 118, coul, false);
        float yy = paragraphe(g, c.nom, MAIN_GRAND, 42, 42, tx, y1 + 132, w, ENCRE);
        yy = paragraphe(g, c.effet, MAIN, 28, 34, tx, yy + 16, w, ENCRE) + 26;
        rect(g, tx, yy, w, 2, 0x4D3C2C14);
        texte(g, "Coût", TEXTE, 15, tx, yy + 25, ENCRE2, false);
        texteDroite(g, points(c.cout), TEXTE, 15, tx + w, yy + 25, ENCRE, false);
        yy += 47;
        rect(g, tx, yy, w, 2, 0x4D3C2C14);
        texte(g, "Demande", TEXTE, 15, tx, yy + 25, ENCRE2, false);
        texteDroite(g, c.apres == null ? "Rien" : c.apres.nom, TEXTE, 15, tx + w, yy + 25, ENCRE, false);

        if (staff) return;
        int reste = Exemples.points - c.cout;
        String dit = c.acquise ? "Tu l’as déjà." : !ouverte ? "Débloque d’abord " + c.apres.nom + "."
                : reste > 0 ? "Il te restera " + points(reste) + "." : reste == 0 ? "Tu n’auras plus de point." : "Il te manque " + points(-reste) + ".";
        List<String> l = couper(dit, MAIN, 24, w);
        paragraphe(g, dit, MAIN, 24, 27, tx, y0 + 656 - l.size() * 27, w, ENCRE2);
        boolean peut = ouverte && reste >= 0;
        bouton(g, c.acquise ? "Acquise" : ouverte ? "Débloquer" : "Fermée", null, tx, y0 + 670, w, 56, 17, peut, () -> {
            if (peut) dire("Les compétences arrivent bientôt.");
        });
    }

    // --- Souris --------------------------------------------------------------------------------

    /** La compétence sous la souris. */
    private Competence sous() {
        float cx = (mx - VX - vueW() / 2) / z + x, cy = (my - VY - VH / 2) / z + y;
        for (Branche b : Exemples.BRANCHES) for (Competence c : b.competences) {
            if (Math.hypot(c.x - cx, c.y - cy) < RAYON + 4) return c;
        }
        return null;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (!tire) return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
        parcouru += (float) Math.hypot(dragX, dragY) / k;
        if (parcouru > 6) glisse = true;
        if (glisse) viser(vx - (float) dragX / k / z, vy - (float) dragY / k / z, vz);
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (tire && !glisse && visee != null) {
            choisie = visee;
            papier();
        }
        tire = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        float w = vueW();
        if (!dessus(VX, VY, w, VH)) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        // le point sous la souris ne bouge pas
        float nz = Mth.clamp(vz * (float) Math.exp(scrollY * 0.16), ZMIN, ZMAX), sx = mx - VX - w / 2, sy = my - VY - VH / 2;
        viser(vx + sx / vz - sx / nz, vy + sy / vz - sy / nz, nz);
        return true;
    }
}
