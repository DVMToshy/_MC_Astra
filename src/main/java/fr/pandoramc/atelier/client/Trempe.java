package fr.pandoramc.atelier.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import com.mojang.math.Axis;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;

/**
 * La trempe, vue à travers la vitre de la cuve : plonger la pièce sans faire trop de vapeur, puis la remuer jusqu'à ce qu'elle soit
 * froide, et la ressortir. La pièce refroidit par bandes, en commençant par le bas ; la surface de l'eau est une vraie vague.
 */
final class Trempe {
    /** Bords intérieurs de la cuve et niveau de l'eau, contre la vitre puis contre le fond (plan 448×252). */
    private static final float G = 87, D = 361, EAU = 103, G2 = 98, D2 = 350, EAU2 = 92, SOL = 203;
    private static final float HAUT = 58, BAS = 153, DEMI = 40, PAS = 4;
    private static final int BANDES = 12, N = (int) ((D - G) / PAS) + 1;
    private static final ResourceLocation BLANC = ResourceLocation.withDefaultNamespace("textures/misc/white.png");

    /** Vapeur à l'air libre, dessinée avec les autres particules de la forge. */
    interface Fumee {
        void souffle(float x, float y, float vx, float vy, float vie, int couleur, float taille, float poids);
    }

    private final Random hasard = new Random();
    private final Fumee fumee;
    private final float[] chaud = new float[BANDES], vague = new float[N], elan = new float[N];
    /** x, y, vitesse, rayon, phase. */
    private final List<float[]> bulles = new ArrayList<>();
    /** x, y, vx, vy. */
    private final List<float[]> gouttes = new ArrayList<>();
    private float x = 224, vx, y = HAUT, avantY = HAUT, enfonce, vapeur, sortie, reste;

    Trempe(float chaleur, Fumee fumee) {
        this.fumee = fumee;
        java.util.Arrays.fill(chaud, Math.max(0.74F, chaleur));
    }

    boolean plongee() {
        return enfonce >= 1;
    }

    float vapeur() {
        return vapeur;
    }

    float chaleur() {
        float s = 0;
        for (float c : chaud) s += c;
        return s / BANDES;
    }

    boolean sort() {
        return sortie > 0;
    }

    /** Sortie de l'eau, propre et froide : l'étape est réussie. */
    boolean finie() {
        return sortie >= 1;
    }

    /** Trop de vapeur d'un coup : renvoie vrai une fois, la pièce remonte un peu. */
    boolean fendue() {
        if (vapeur < 1) return false;
        vapeur = 0.35F;
        enfonce = Math.max(0, enfonce - 0.25F);
        eclabousse(26, 150);
        return true;
    }

    // ---- avancer ----

    void avancer(float dt, float mx, boolean tient) {
        float but = Float.isNaN(mx) || sortie > 0 ? 224 : Mth.clamp(mx, G + 52, D - 52);
        vx += ((but - x) * 60 - vx * 11) * dt;
        x += vx * dt;
        if (sortie > 0) sortie = Math.min(1, sortie + dt * 0.75F);
        else if (enfonce < 1) {
            if (tient) {
                enfonce = Math.min(1, enfonce + dt * 0.34F);
                vapeur += dt * (0.85F - 0.25F * enfonce);
                if (hasard.nextFloat() < dt * 12) Fabrication.son(SoundEvents.FIRE_EXTINGUISH, 1.3F + hasard.nextFloat() * 0.4F, 0.12F);
            } else vapeur = Math.max(0, vapeur - dt * 0.7F);
        } else {
            vapeur = Math.max(0, vapeur - dt * 0.5F);
            if (chaleur() < 0.05F) sortie = 0.01F;
        }
        y = Mth.lerp(enfonce, HAUT, BAS) - (BAS - HAUT) * sortie * sortie * (3 - 2 * sortie);
        float remue = Math.min(1, Math.abs(vx) / 150), vy = (y - avantY) / Math.max(dt, 0.001F);
        avantY = y;
        for (int i = 0; i < BANDES; i++) {
            float yb = bande(i);
            if (yb < EAU) {
                // hors de l'eau, une bande chaude réchauffe un peu sa voisine
                chaud[i] = Math.max(0, chaud[i] - dt * (sortie > 0 ? 0.5F : 0.015F));
                continue;
            }
            float avant = chaud[i];
            chaud[i] = Math.max(0, avant - dt * (0.045F + 0.26F * remue + 0.10F * avant));
            // des bulles tant que le métal est chaud
            if (avant > 0.05F && hasard.nextFloat() < dt * (3 + 12 * avant + 8 * remue * avant)) bulle(x + hasard.nextInt(61) - 30, yb + hasard.nextInt(9) - 4);
        }
        float passe = Mth.clamp((y + DEMI - EAU) / 12, 0, 1) * Mth.clamp((EAU + 6 - (y - DEMI)) / 12, 0, 1);
        // la vapeur sort là où le métal chaud touche la surface, et des bulles qui crèvent
        if (hasard.nextFloat() < dt * (passe * 46 * vapeur + (tient && enfonce < 1 ? 16 * passe : 0) + (plongee() ? 9 * chaleur() * (1 + 2 * remue) : 0)))
            fumee.souffle(x - 38 + hasard.nextInt(77), EAU - 6 + hasard.nextInt(6), hasard.nextInt(41) - 20, -30 - hasard.nextInt(46), 1.7F, 0x62E8F0F0, 14 + hasard.nextInt(13), -6);
        if (sortie > 0.15F && hasard.nextFloat() < dt * 40 * (1.2F - sortie)) gouttes.add(new float[] {x - 30 + hasard.nextInt(61), y + DEMI * (0.4F + 0.5F * hasard.nextFloat()), hasard.nextInt(9) - 4, 10});
        // remous : la pièce pousse l'eau devant elle
        for (int i = 0; i < N; i++) {
            float d = (G + i * PAS - x) / 24;
            if (Math.abs(d) > 2) continue;
            float k = (float) Math.exp(-d * d) * (passe > 0 ? 1 : 0.35F) * (y + DEMI > EAU ? 1 : 0);
            elan[i] += k * dt * (vy * 5 + vx * 3.2F * d + (hasard.nextFloat() - 0.5F) * 900 * vapeur * passe);
        }
        if (passe > 0 && Math.abs(vx) > 130 && hasard.nextFloat() < dt * 24) gouttes.add(new float[] {x + Math.signum(vx) * 34, EAU - 3, vx * 0.35F + hasard.nextInt(31) - 15, -50 - hasard.nextInt(50)});
        ondes(dt);
        for (int i = bulles.size() - 1; i >= 0; i--) {
            float[] b = bulles.get(i);
            b[4] += dt * 7;
            b[1] -= b[2] * dt;
            b[0] += 9 * Mth.sin(b[4]) * dt;
            if (b[1] > surface(b[0])) continue;
            pousse(b[0], -9 * b[3]);
            bulles.remove(i);
        }
        for (int i = gouttes.size() - 1; i >= 0; i--) {
            float[] p = gouttes.get(i);
            p[3] += 330 * dt;
            p[0] += p[2] * dt;
            p[1] += p[3] * dt;
            if (p[3] < 0 || p[1] < surface(p[0]) - 2) continue;
            pousse(p[0], 30);
            gouttes.remove(i);
        }
    }

    private static float milieu(int i) {
        return (i + 0.5F) / BANDES * 2 - 1;
    }

    /** Hauteur à l'écran de la bande {@code i}, de haut en bas. */
    private float bande(int i) {
        return y + DEMI * milieu(i);
    }

    private void bulle(float bx, float by) {
        if (bulles.size() < 150 && by > EAU + 3) bulles.add(new float[] {Mth.clamp(bx, G + 6, D - 6), Math.min(by, SOL - 4), 42 + hasard.nextInt(46), 1.2F + 2.6F * hasard.nextFloat() * hasard.nextFloat(), hasard.nextFloat() * 6});
    }

    void eclabousse(int n, float force) {
        for (int i = 0; i < n; i++) gouttes.add(new float[] {x + hasard.nextInt(61) - 30, EAU - 3, hasard.nextInt(161) - 80, -force * (0.4F + 0.6F * hasard.nextFloat())});
        for (int i = -6; i <= 6; i++) pousse(x + i * PAS, force * (1.6F - Math.abs(i) * 0.5F));
        Fabrication.son(SoundEvents.GENERIC_SPLASH, 1.2F, 0.25F);
    }

    private void pousse(float px, float v) {
        int i = Math.round((px - G) / PAS);
        if (i >= 0 && i < N) elan[i] += v;
    }

    /** Chaque colonne d'eau est un ressort tiré par ses voisines. */
    private void ondes(float dt) {
        reste = Math.min(0.1F, reste + dt);
        for (float p = 1 / 120F; reste >= p; reste -= p) {
            for (int i = 0; i < N; i++) {
                float g = vague[Math.max(0, i - 1)], d = vague[Math.min(N - 1, i + 1)];
                elan[i] += p * (900 * (g + d - 2 * vague[i]) - 26 * vague[i] - 1.5F * elan[i]);
            }
            for (int i = 0; i < N; i++) vague[i] = Mth.clamp(vague[i] + p * elan[i], -9, 9);
        }
    }

    private float surface(float px) {
        float a = Mth.clamp((px - G) / PAS, 0, N - 1.001F);
        int i = (int) a;
        return EAU + Mth.lerp(a - i, vague[i], vague[i + 1]);
    }

    // ---- dessin ----

    interface Piece {
        /** L'objet froid en (x, y), penché d'un angle ; {@code lueur} se dessine sur lui. */
        void dessine(float x, float y, Runnable lueur);
    }

    void dessiner(GuiGraphics g, Piece piece, double t) {
        ForgeScene.decor(g, "cuve_fond", 1);
        float c = chaleur(), sous = Mth.clamp((y + DEMI - EAU) / (2 * DEMI), 0, 1), lueur = c * (0.35F + 0.65F * sous);
        eauDerriere(g, lueur, t);
        // la pièce balance au bout des tenailles
        var plan = new org.joml.Matrix4f(g.pose().last().pose());
        g.pose().pushPose();
        g.pose().rotateAround(Axis.ZP.rotationDegrees(Mth.clamp(vx * 0.05F, -11, 11)), x, y - 90, 0);
        float tord = 1.3F * Mth.sin((float) (t * 5 % 6283));
        ForgeScene.clip(g, plan, 0, EAU - 2, () -> piece.dessine(x, y, () -> metal(g, x)));
        if (y + DEMI + 14 > EAU) ForgeScene.clip(g, plan, EAU - 2, ForgeScene.H, () -> piece.dessine(x + tord, y, () -> metal(g, x + tord)));
        ForgeScene.outil(g, x, y - DEMI * 0.45F, 190, 6.2F, -12, 1.1F, q -> {
            q.mulPose(Axis.ZP.rotationDegrees(180));
            q.mulPose(Axis.YP.rotationDegrees(24));
            q.translate(0, -11.4F / 16, 0);
            ForgeModele.tenailles(q, g.bufferSource(), LightTexture.FULL_BRIGHT, 4);
        });
        g.pose().popPose();
        g.pose().pushPose();
        g.pose().translate(0, 0, 300);
        eauDevant(g, lueur, t);
        ForgeScene.decor(g, "cuve_avant", 1);
        for (float[] p : gouttes) {
            Dessin.ligne(g, p[0], p[1], p[0] - p[2] * 0.03F, p[1] - p[3] * 0.03F - 1, 1.7F, 0xC0BFE6EE);
            Dessin.disque(g, p[0], p[1], 1.2F, 0xE0E8FAFF);
        }
        g.flush();
        g.pose().popPose();
    }

    /** La lumière du métal, bande par bande. */
    private void metal(GuiGraphics g, float px) {
        ForgeScene.Lot lot = new ForgeScene.Lot(g, "braise", true);
        for (int passe = 0; passe < 2; passe++) for (int i = -1; i < BANDES; i++) {
            float a = chaud[Math.max(0, i)], b = chaud[Math.min(BANDES - 1, i + 1)];
            if (a < 0.03F && b < 0.03F) continue;
            float y0 = i < 0 ? y - 100 : bande(i), y1 = i == BANDES - 1 ? y + 100 : bande(i + 1);
            float l = passe == 0 ? 90 : 34, k = passe == 0 ? 1 : 0.6F;
            lot.quad(px - l, y0, y1, px + l, y0, y1, ForgeScene.couleur(ForgeScene.lueur(a), k), ForgeScene.couleur(ForgeScene.lueur(b), k), 0.1F, (y0 - y) / 200, 0.9F, (y1 - y) / 200);
        }
        lot.fin();
    }

    private static int eau(float r, float v, float b, float lueur, float alpha) {
        return ForgeScene.couleur(new float[] {r + 0.42F * lueur, v + 0.10F * lueur, b - 0.03F * lueur}, alpha);
    }

    private void eauDerriere(GuiGraphics g, float lueur, double t) {
        ForgeScene.Lot fond = new ForgeScene.Lot(g, BLANC, false);
        fond.quad(G2, EAU2, SOL - 8, D2, EAU2, SOL - 8, eau(0.05F, 0.22F, 0.27F, lueur, 0.62F), eau(0.02F, 0.11F, 0.15F, lueur * 0.5F, 0.86F), 0, 0, 1, 1);
        fond.fin();
        // reflets de l'eau sur la tôle du fond, plus faibles en bas
        for (int i = 0; i < 2; i++) {
            float u = (float) (t * (i == 0 ? 0.014 : -0.010) % 1) + 0.4F * i, v = (float) (t * 0.012 % 1), k = i == 0 ? 1.6F : 1.1F;
            int haut = eau(0.35F, 0.78F, 0.82F, lueur, 0.26F + 0.25F * vapeur), bas = eau(0.35F, 0.78F, 0.82F, lueur, 0.03F);
            ForgeScene.Lot lot = new ForgeScene.Lot(g, "eau", true);
            lot.quad(G2, EAU2, SOL - 8, D2, EAU2, SOL - 8, haut, bas, u, v, u + k, v + k * 0.5F).fin();
        }
        // rayons de lumière
        ForgeScene.Lot rai = new ForgeScene.Lot(g, "halo", true);
        for (int i = 0; i < 5; i++) rai.pose(128 + i * 48 + 9 * Mth.sin((float) (t * 0.5 % 6283) + i * 2), 136, 26 + 7 * (i % 3), 130, 0.28F, ForgeScene.voile(0x9FE4EE, 0.11F + 0.05F * Mth.sin((float) (t * 0.9 % 6283) + i * 1.7F)));
        rai.fin();
        // la surface, entre le fond et la vitre
        ForgeScene.Lot plan = new ForgeScene.Lot(g, BLANC, false), brille;
        for (int i = 0; i < N - 1; i++) surface(plan, i, t, eau(0.16F, 0.40F, 0.46F, lueur, 0.72F), eau(0.10F, 0.33F, 0.39F, lueur, 0.80F), 0);
        plan.fin();
        brille = new ForgeScene.Lot(g, "eau", true);
        for (int i = 0; i < N - 1; i++) surface(brille, i, t, eau(0.6F, 0.85F, 0.88F, lueur, 0.5F), eau(0.6F, 0.85F, 0.88F, lueur, 0.35F), (float) (t * 0.02 % 1));
        brille.fin();
        ForgeScene.halo(g, x, (EAU + EAU2) / 2, 150, 34, 0xFF7A28, 0.8F * lueur);
    }

    private void surface(ForgeScene.Lot lot, int i, double t, int haut, int bas, float glisse) {
        float a = i / (N - 1F), b = (i + 1) / (N - 1F);
        lot.quad(Mth.lerp(a, G2, D2), EAU2 + 0.35F * vague[i], devant(i, t), Mth.lerp(b, G2, D2), EAU2 + 0.35F * vague[i + 1], devant(i + 1, t), haut, bas, a * 2 + glisse, 0.1F, b * 2 + glisse, 0.24F);
    }

    private float devant(int i, double t) {
        return EAU + vague[i] + 0.7F * Mth.sin((float) (t * 1.8 % 6283) + i * 0.35F);
    }

    private void eauDevant(GuiGraphics g, float lueur, double t) {
        // la lueur du métal dans l'eau, puis l'eau elle-même
        ForgeScene.halo(g, x, Math.min(SOL - 30, Math.max(EAU + 14, y + 6)), 230, 150, 0xFF6A20, 1.15F * lueur * (0.9F + 0.1F * Mth.sin((float) (t * 9 % 6283))));
        ForgeScene.Lot lot = new ForgeScene.Lot(g, BLANC, false);
        int haut = eau(0.10F, 0.36F, 0.42F, lueur, 0.34F), bas = eau(0.03F, 0.17F, 0.22F, lueur * 0.5F, 0.52F);
        for (int i = 0; i < N - 1; i++) lot.quad(G + i * PAS, devant(i, t), SOL, G + (i + 1) * PAS, devant(i + 1, t), SOL, haut, bas, 0, 0, 1, 1);
        lot.fin();
        lot = new ForgeScene.Lot(g, "onde", true);
        for (float[] b : bulles) lot.pose(b[0], b[1], b[3] * 2.9F, b[3] * 2.7F, 0, eau(0.80F, 0.96F, 1, 0, 0.85F));
        lot.fin();
        lot = new ForgeScene.Lot(g, "halo", true);
        for (float[] b : bulles) lot.pose(b[0] - b[3] * 0.4F, b[1] - b[3] * 0.4F, b[3] * 2, b[3] * 2, 0, 0xD0FFFFFF);
        lot.fin();
        // la ligne d'eau contre la vitre, blanche d'écume quand ça bout
        for (int i = 0; i < N - 1; i++) {
            float ecume = Mth.clamp(vapeur * (1.3F - Math.abs(G + i * PAS - x) / 60), 0, 1), xa = G + i * PAS;
            Dessin.ligne(g, xa, devant(i, t) + 1.2F, xa + PAS + 0.2F, devant(i + 1, t) + 1.2F, 2.6F, ForgeScene.voile(0x8CCAD4, 0.30F));
            Dessin.ligne(g, xa, devant(i, t), xa + PAS + 0.2F, devant(i + 1, t), 1.1F + 1.8F * ecume, ForgeScene.voile(0xE4F8FC, 0.75F + 0.2F * ecume));
        }
        g.flush();
    }
}
