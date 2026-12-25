package fr.pandoramc.atelier.client;

import java.util.List;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import fr.pandoramc.atelier.Atelier.Dossier;
import fr.pandoramc.atelier.Etapes;
import fr.pandoramc.atelier.Etapes.Etape;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/** Le travail à une table : un {@link Jeu} par étape ({@link Etapes}), puis l'objet fini montré au-dessus de l'établi. */
abstract class Etabli extends Metier {
    /** Le milieu du plan de travail. */
    static final float X = 224, Y = 112;
    /** On regarde le résultat d'une étape avant le fondu. */
    private static final float SORTIE = 0.75F, NOIR = 0.22F;

    private final Dossier dossier;
    private final List<Etape> etapes;
    private final String[] icones;
    private int rang;
    private Jeu jeu;
    private float sortie, ondeX = X, ondeY = Y;
    private boolean fini;

    /** La dernière image : l'objet fabriqué et sa taille. */
    ItemStack stack = ItemStack.EMPTY;
    float taille;
    /** La souris, gardée sur le plan de travail. */
    float mx = X, my = Y;

    Etabli(Fabrication f, Dossier dossier) {
        super(f, X, Y);
        this.dossier = dossier;
        etapes = Etapes.de(dossier);
        icones = etapes.stream().map(e -> "metiers/icone_" + e.icone()).toArray(String[]::new);
    }

    abstract Jeu creer(String etape);

    private Jeu jeu() {
        if (jeu == null) jeu = creer(etapes.get(rang).icone());
        return jeu;
    }

    String icone() {
        return icones[rang];
    }

    /** Gestes déjà réussis dans l'étape en cours, et le nombre à faire. */
    int faits() {
        return f.coups() - Etapes.debut(dossier, rang);
    }

    int coups() {
        return etapes.get(rang).coups();
    }

    void reussi(float x, float y) {
        f.reussi();
        bravo = 1;
        ondeX = x;
        ondeY = y;
        if (faits() >= coups()) sortie = SORTIE;
        else jeu.suivant();
    }

    @Override
    boolean fini() {
        return fini;
    }

    @Override
    String consigne() {
        return sortie > 0 ? "Bien joué" : jeu().consigne();
    }

    private boolean libre() {
        return entree <= 0 && sortie <= 0 && !fini;
    }

    /** La barre d'espace agit là où est la souris. */
    @Override
    void presser(float x, float y) {
        if (libre()) jeu().presser(Float.isNaN(x) ? mx : x, Float.isNaN(y) ? my : y);
    }

    @Override
    void relacher() {
        if (libre()) jeu().relacher();
    }

    @Override
    void avancer(float dt, float mx, float my) {
        this.mx = Mth.clamp(mx, 4, ForgeScene.W - 4);
        this.my = Mth.clamp(my, 46, 204);
        if (fini) {
            entree = Math.max(0, entree - dt);
            return;
        }
        jeu().animer(dt);
        if (sortie > 0) {
            if ((sortie -= dt) > 0) return;
            entree = ENTREE;
            if (rang + 1 < etapes.size()) {
                rang++;
                jeu = null;
            } else fini = true;
        } else if (entree > 0) entree -= dt;
        else jeu.avancer(dt, this.mx, this.my);
    }

    @Override
    float voile() {
        return Math.max(super.voile(), sortie > 0 ? 1 - sortie / NOIR : 0);
    }

    @Override
    void tableau(GuiGraphics g, Minecraft mc, ItemStack stack, float taille, double t) {
        this.stack = stack;
        this.taille = taille;
        if (!fini) {
            jeu().dessiner(g, t);
            return;
        }
        ForgeScene.decor(g, "metiers/" + dossier.id(), 1);
        float leve = 1 - entree / ENTREE, haut = 6 + 10 * leve + 2 * Mth.sin((float) (t * 2 % 6283));
        ForgeScene.ombre(g, X + 5, Y + 16, 200, 84, 0.7F);
        ForgeScene.halo(g, X, Y - haut, 320, 220, 0xFFD890, 0.4F);
        objet(g, X, Y - haut, ForgeScene.COUCHE + 24 * leve, 1);
    }

    @Override
    void reperes(GuiGraphics g, double t) {
        if (!fini && sortie <= 0) jeu().reperes(g, t);
        g.flush();
        if (!fini) onde(g, ondeX, ondeY);
    }

    @Override
    void bandeau(GuiGraphics g, float neuf, double t) {
        ForgeScene.etapes(g, icones, etapes.get(rang).nom(), rang, fini, neuf, t);
    }

    // ---- objets et outils en 3D ----

    /** L'objet fabriqué ; {@code clair} : 1, sa vraie couleur. */
    void objet(GuiGraphics g, float x, float y, float incline, float clair) {
        objet(g, x, y, incline, clair, 1);
    }

    void objet(GuiGraphics g, float x, float y, float incline, float clair, float echelle) {
        float taille = this.taille * echelle;
        PoseStack ps = g.pose();
        g.flush();
        ps.pushPose();
        ps.translate(x, y, 150);
        ps.scale(taille, -taille, taille);
        ps.mulPose(Axis.XP.rotationDegrees(incline));
        Lighting.setupFor3DItems();
        RenderSystem.enableDepthTest();
        RenderSystem.setShaderColor(clair, clair, clair, 1);
        Minecraft mc = Minecraft.getInstance();
        mc.getItemRenderer().renderStatic(stack, ItemDisplayContext.FIXED, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, ps, g.bufferSource(), mc.level, 0);
        g.flush();
        RenderSystem.setShaderColor(1, 1, 1, 1);
        ps.popPose();
    }

    /**
     * Un outil dont le point (0, {@code py}, {@code pz}) du modèle touche (x, y). {@code cap} : direction du manche sur la table, 0 = vers
     * le joueur ; {@code leve} : de combien le manche se redresse ; {@code roule} : 180 pour les outils qui travaillent par-dessous.
     */
    static void outil(GuiGraphics g, ForgeScene.Modele m, float x, float y, float z, float taille, float cap, float leve, float roule, float py, float pz) {
        ForgeScene.outil(g, x, y, z, taille, ForgeScene.COUCHE, 1.1F, q -> {
            q.mulPose(Axis.ZP.rotationDegrees(cap));
            q.mulPose(Axis.XP.rotationDegrees(-leve));
            q.mulPose(Axis.YP.rotationDegrees(roule));
            q.translate(0, -py / 16, -pz / 16);
            m.dessine(q);
        });
    }

    static void outil(GuiGraphics g, Modeles m, float x, float y, float z, float taille, float cap, float leve, float roule, float py, float pz) {
        outil(g, q -> m.dessiner(q, g.bufferSource(), LightTexture.FULL_BRIGHT), x, y, z, taille, cap, leve, roule, py, pz);
    }

    /** Une image de pièce, à sa place : cadre x, y, large, haut. */
    static void piece(GuiGraphics g, String nom, float[] cadre) {
        ForgeScene.image(g, "metiers/" + nom, cadre[0] + cadre[2] / 2, cadre[1] + cadre[3] / 2, cadre[2], cadre[3], 0, 0xFFFFFFFF, false);
    }

    /** Un morceau de cette image, découpé par quatre coins, décalé et un peu transparent. */
    static void morceau(GuiGraphics g, String nom, float[] cadre, float[][] coins, float dx, float dy, float alpha) {
        if (alpha > 0) new ForgeScene.Lot(g, "metiers/" + nom, false).morceau(cadre, coins, dx, dy, ForgeScene.voile(0xFFFFFF, alpha)).fin();
    }
}
