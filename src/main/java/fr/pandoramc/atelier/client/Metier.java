package fr.pandoramc.atelier.client;

import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

/**
 * Un travail par étapes, qui occupe tout l'écran de la table (448×252) : décor, pièce et outils en 3D, étincelles et poussières,
 * repères, bandeau des étapes et fondu. La forge ({@link Forgeage}) et les tables ({@link Etabli}) y jouent leurs règles.
 */
abstract class Metier extends Geste {
    static final float ENTREE = 0.45F;

    /** Pause au début d'une étape, le temps de voir ce qui change. */
    protected float entree = ENTREE;
    /** Depuis le début, puis lueur verte d'un geste réussi, puis secousse d'un coup. */
    protected float age, bravo, choc;
    /** Le décor change : l'étape commence par un fondu. */
    protected boolean change = true;
    /** Étincelles, copeaux et vapeur : x, y, vx, vy, vie, durée, taille, poids. */
    private final List<float[]> grains = new ArrayList<>();
    private final List<Integer> teintes = new ArrayList<>();

    Metier(Fabrication f, float cx, float cy) {
        super(f, cx, cy);
    }

    /** Les règles, à chaque image. */
    abstract void avancer(float dt, float mx, float my);

    /** Le décor, la pièce et les outils ; {@code taille} : celle de l'objet couché. */
    abstract void tableau(GuiGraphics g, Minecraft mc, ItemStack stack, float taille, double t);

    /** Jauges et cibles, par-dessus tout le reste. */
    abstract void reperes(GuiGraphics g, double t);

    abstract void bandeau(GuiGraphics g, float neuf, double t);

    abstract boolean fini();

    /** Force du fondu au noir. */
    float voile() {
        return Math.max(1 - age / 0.4F, change ? entree / ENTREE : 0);
    }

    final void scene(GuiGraphics g, Minecraft mc, ItemStack stack, float taille, float mx, float my, long now) {
        float dt = pas(now);
        age += dt;
        choc = Math.max(0, choc - dt * 4);
        bravo = Math.max(0, bravo - dt * 1.8F);
        for (int i = grains.size() - 1; i >= 0; i--) {
            float[] p = grains.get(i);
            p[0] += p[2] * dt;
            p[1] += p[3] * dt;
            p[3] += p[7] * dt;
            if ((p[4] -= dt) <= 0) {
                grains.remove(i);
                teintes.remove(i);
            }
        }
        avancer(dt, mx, my);
        double t = (now % 1_000_000L) / 1000.0;
        PoseStack ps = g.pose();
        ps.pushPose();
        // la table tremble sous le coup
        if (choc > 0.4F) ps.translate(0, 2.2F * (choc - 0.4F) * Mth.sin(choc * 40), 0);
        tableau(g, mc, stack, taille, t);
        ps.translate(0, 0, 400);
        grains(g);
        ps.popPose();
        ps.pushPose();
        ps.translate(0, 0, 420);
        reperes(g, t);
        bandeau(g, Math.max(0, entree / ENTREE), t);
        float noir = voile();
        if (noir > 0) g.fill(0, 0, ForgeScene.W, ForgeScene.H, ForgeScene.voile(0x080504, noir));
        ps.popPose();
        g.flush();
    }

    /** L'anneau vert d'un geste réussi. */
    final void onde(GuiGraphics g, float x, float y) {
        float l = 50 + 190 * (1 - bravo);
        if (bravo > 0) ForgeScene.image(g, "onde", x, y, l, l * 0.77F, 0, ForgeScene.voile(VERT, bravo), true);
    }

    /** Un effet placé devant les outils. */
    static void devant(GuiGraphics g, float z, Runnable r) {
        g.pose().pushPose();
        g.pose().translate(0, 0, z);
        r.run();
        g.pose().popPose();
    }

    /** {@code taille} au-dessus de 3 : une bouffée de fumée ; en dessous, un trait, lumineux si sa couleur est claire et opaque. */
    final void grain(float x, float y, float vx, float vy, float vie, int couleur, float taille, float poids) {
        if (grains.size() > 260) return;
        grains.add(new float[] {x, y, vx, vy, vie, vie, taille, poids});
        teintes.add(couleur);
    }

    private static boolean lumineux(int couleur) {
        return couleur >>> 24 == 255 && (couleur >> 16 & 255) > 128;
    }

    private void grains(GuiGraphics g) {
        for (int s = 0; s < 3; s++) {
            ForgeScene.Lot lot = new ForgeScene.Lot(g, "fumee" + s, false);
            for (int i = 0; i < grains.size(); i++) {
                float[] p = grains.get(i);
                if (p[6] <= 3 || (int) Math.abs(p[2] * 7) % 3 != s) continue;
                float k = p[4] / p[5], l = p[6] * (3.4F - 2 * k);
                lot.pose(p[0], p[1], l, l, p[2] * 0.2F + (1 - k), ForgeScene.voile(teintes.get(i), (teintes.get(i) >>> 24) / 255F * Mth.sin(k * Mth.PI) * 1.5F));
            }
            lot.fin();
        }
        for (int i = 0; i < grains.size(); i++) {
            float[] p = grains.get(i);
            if (p[6] > 3) continue;
            // les étincelles laissent un trait ; les copeaux et les poussières restent courts
            float k = Math.min(1, 1.6F * p[4] / p[5]), l = lumineux(teintes.get(i)) ? 0.045F : 0.014F;
            Dessin.ligne(g, p[0], p[1], p[0] - p[2] * l, p[1] - p[3] * l - 0.6F, p[6] * 1.1F * k, ForgeScene.voile(teintes.get(i), k));
        }
        ForgeScene.Lot lot = new ForgeScene.Lot(g, "halo", true);
        for (int i = 0; i < grains.size(); i++) {
            float[] p = grains.get(i);
            if (p[6] <= 3 && lumineux(teintes.get(i))) lot.pose(p[0], p[1], 13 * p[6], 13 * p[6], 0, ForgeScene.voile(teintes.get(i), 0.7F * Math.min(1, 1.4F * p[4] / p[5])));
        }
        lot.fin();
    }

    @Override
    final void dessiner(GuiGraphics g, float mx, float my, boolean bas, long now) {
        // tout est dans scene()
    }
}
