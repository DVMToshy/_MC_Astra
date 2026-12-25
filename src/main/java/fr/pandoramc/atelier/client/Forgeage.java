package fr.pandoramc.atelier.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import fr.pandoramc.atelier.Forge;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/**
 * Le travail à la forge, étape par étape ({@link Forge}) : attiser le feu, chauffer, dégrossir, remettre au feu, affiner, tremper,
 * brosser. La pièce part d'une masse épaisse, rougit, s'étire sous le marteau, puis redevient de l'acier propre. Le jeu occupe tout
 * l'écran de la table (448×252) : devant le foyer, à l'enclume, puis au-dessus du bac d'eau ({@link ForgeScene}).
 */
final class Forgeage extends Geste {
    /** Le milieu du plan de travail, et la surface de l'eau. */
    private static final float X = 216, Y = 118, EAU = 136;
    /** Où tombent les coups de l'affinage : demi-largeur du va-et-vient, tolérance autour de la bosse. */
    private static final float LARGE = 84, PRES = 14;
    private static final float FEU_BAS = 0.58F, FEU_HAUT = 0.84F, CHAUD = 0.70F, BRULE = 0.88F, ENTREE = 0.45F;

    private Forge etape = Forge.SOUFFLER;
    /** Pause au début d'une étape, le temps de voir ce qui change. */
    private float entree = ENTREE;
    private boolean tient;
    private float feu = 0.15F, tenu, soufflet = 1, chaleur, choc, enfonce, vapeur;
    /** Depuis le début, puis lueur verte d'un geste réussi, puis marteau en l'air (1) ou sur la pièce (0). */
    private float age, bravo, leve = 1;
    /** Le décor d'avant, le temps du fondu. */
    private boolean change = true;
    // marteau
    private float x, y, r, attente, repere, bosse, mx, my;
    // brosse
    private final float[][] taches = new float[13][];
    private float dernierX = Float.NaN, dernierY;
    /** Étincelles, braises et vapeur : x, y, vx, vy, vie, durée, couleur, taille, poids. */
    private final List<float[]> grains = new ArrayList<>();
    private final List<Integer> teintes = new ArrayList<>();

    Forgeage(Fabrication f) {
        super(f, X, Y);
        Random r = new Random();
        for (int i = 0; i < taches.length; i++) {
            double a = i * 2.4, d = Math.sqrt((i + 0.5) / taches.length);
            taches[i] = new float[] {cx + 50 * (float) (d * Math.cos(a)) + r.nextInt(5) - 2, cy + 32 * (float) (d * Math.sin(a)) + r.nextInt(5) - 2, 1};
        }
        viser();
    }

    private void viser() {
        x = cx + hasard.nextInt(71) - 35;
        y = cy + hasard.nextInt(27) - 13;
        r = 36;
        attente = 0.3F;
        float avant = bosse;
        do bosse = hasard.nextFloat() * 84 - 38; while (Math.abs(bosse - avant) < 24);
    }

    private void reussi() {
        f.reussi();
        bravo = 1;
        Forge suite = Forge.etape(f.coups());
        if (suite == etape) return;
        change = decor(suite) != decor(etape);
        etape = suite;
        entree = ENTREE;
        tient = false;
        viser();
    }

    @Override
    String consigne() {
        return switch (etape) {
            case SOUFFLER -> "Clique pour souffler, garde le feu dans le vert";
            case CHAUFFER, RECHAUFFER -> "Maintiens au feu, lâche dans le vert";
            case DEGROSSIR -> "Frappe quand les deux cercles se touchent";
            case AFFINER -> "Frappe quand le trait passe sur la bosse";
            case TREMPER -> "Maintiens pour plonger, lâche si ça fume trop";
            case BROSSER -> "Maintiens et frotte les taches noires";
        };
    }

    private static int decor(Forge e) {
        return e == Forge.TREMPER ? 2 : e == Forge.SOUFFLER || e.feu() ? 0 : 1;
    }

    @Override
    void presser(float mx, float my) {
        if (entree > 0) return;
        switch (etape) {
            case SOUFFLER -> {
                feu += 0.15F;
                soufflet = 0;
                Fabrication.son(SoundEvents.FIRE_AMBIENT, 1.5F, 0.6F);
                for (int i = 0; i < 16; i++) grain(150 + hasard.nextInt(130), 104 + hasard.nextInt(40), hasard.nextInt(51) - 15, -50 - hasard.nextInt(70), 1.1F, 0xFFFFA030, 1, -10);
                if (feu > 1) {
                    feu = 0.45F;
                    f.rate("Trop fort, les braises s'envolent");
                    for (int i = 0; i < 50; i++) grain(120 + hasard.nextInt(200), 100 + hasard.nextInt(44), hasard.nextInt(141) - 70, -90 - hasard.nextInt(120), 1.2F, 0xFFFFC040, 1.4F, 30);
                }
            }
            case DEGROSSIR -> {
                if (attente > 0) return;
                if (r >= 8.5F && r <= 17) frappe(x, y);
                else rater(r > 17 ? "Trop tôt" : "Trop tard");
                viser();
            }
            case AFFINER -> {
                if (attente > 0) return;
                if (Math.abs(trait() - bosse) <= PRES) frappe(cx + bosse, cy);
                else rater("À côté de la bosse");
                viser();
            }
            case BROSSER -> {
                tient = !Float.isNaN(mx);
                dernierX = Float.NaN;
            }
            default -> tient = true;
        }
    }

    private void rater(String pourquoi) {
        leve = 0;
        f.rate(pourquoi);
    }

    private void frappe(float px, float py) {
        choc = 1;
        leve = 0;
        chaleur -= 0.07F;
        Fabrication.son(SoundEvents.ANVIL_PLACE, 1.3F + hasard.nextFloat() * 0.2F, 0.25F);
        for (int i = 0; i < 44; i++) {
            double a = hasard.nextDouble() * Math.PI * 2;
            float v = 60 + hasard.nextInt(170);
            grain(px, py, v * (float) Math.cos(a), v * 0.7F * (float) Math.sin(a) - 45, 0.4F + hasard.nextFloat() * 0.35F, i % 3 == 0 ? 0xFFFFF0B0 : 0xFFFFA838, 1, 190);
        }
        reussi();
    }

    @Override
    void relacher() {
        if (!tient) return;
        tient = false;
        // relâché trop tôt : la pièce peut retourner au feu, elle a seulement un peu refroidi
        if (etape.feu() && chaleur >= CHAUD) reussi();
    }

    /** Le trait qui va et vient sur la pièce. */
    private float trait() {
        return LARGE * Mth.sin(repere);
    }

    private void grain(float x, float y, float vx, float vy, float vie, int couleur, float taille, float poids) {
        if (grains.size() > 260) return;
        grains.add(new float[] {x, y, vx, vy, vie, vie, taille, poids});
        teintes.add(couleur);
    }

    // ---- avancer ----

    private void avancer(float dt, float mx, float my) {
        age += dt;
        choc = Math.max(0, choc - dt * 4);
        bravo = Math.max(0, bravo - dt * 1.8F);
        leve = Math.min(1, leve + dt * 2.6F);
        soufflet = Math.min(1, soufflet + dt * 3.2F);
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
        if (fini()) return;
        ambiance(dt);
        if (entree > 0) {
            entree -= dt;
            return;
        }
        switch (etape) {
            case SOUFFLER -> {
                feu = Math.max(0.08F, feu - dt * (0.17F + 0.1F * feu));
                if (feu >= FEU_BAS && feu <= FEU_HAUT) tenu += dt;
                if (tenu >= 2.6F) reussi();
            }
            case CHAUFFER, RECHAUFFER -> {
                if (!tient) {
                    chaleur = Math.max(0, chaleur - dt * 0.1F);
                    return;
                }
                chaleur += dt * (etape == Forge.CHAUFFER ? 0.26F : 0.34F) * (0.7F + 0.6F * chaleur);
                if (hasard.nextFloat() < dt * 14) grain(cx - 60 + hasard.nextInt(120), cy + 20, hasard.nextInt(31) - 15, -50 - hasard.nextInt(50), 0.9F, 0xFFFFA030, 1, -8);
                if (chaleur > BRULE) {
                    tient = false;
                    chaleur = 0.4F;
                    f.rate("Trop chaud, le métal brûle");
                    for (int i = 0; i < 44; i++) grain(cx, cy, hasard.nextInt(281) - 140, hasard.nextInt(201) - 150, 0.7F, 0xFFFFFFE0, 1.3F, 90);
                }
            }
            case DEGROSSIR, AFFINER -> {
                chaleur = Math.max(0.42F, chaleur - dt * 0.02F);
                repere += dt * (1.7F + 0.3F * (f.coups() - etape.debut()));
                if (attente > 0) {
                    attente -= dt;
                    return;
                }
                if (etape == Forge.AFFINER) return;
                r -= dt * (27 + 5 * (f.coups() - etape.debut()));
                if (r < 6) {
                    f.rate("Trop tard");
                    viser();
                }
            }
            case TREMPER -> {
                if (tient) {
                    enfonce = Math.min(1, enfonce + dt * 0.36F);
                    vapeur += dt * (0.85F - 0.25F * enfonce);
                    chaleur = Math.min(chaleur, 0.75F * (1 - enfonce));
                    if (hasard.nextFloat() < dt * 12) Fabrication.son(SoundEvents.FIRE_EXTINGUISH, 1.3F + hasard.nextFloat() * 0.4F, 0.12F);
                } else vapeur = Math.max(0, vapeur - dt * 0.7F);
                if (hasard.nextFloat() < dt * (tient ? 14 + 60 * vapeur : 60 * vapeur))
                    grain(cx - 34 + hasard.nextInt(84), EAU - 4 + hasard.nextInt(12), hasard.nextInt(37) - 18, -34 - hasard.nextInt(44), 1.5F, 0x58E8F0F0, 15 + hasard.nextInt(12), -6);
                if (vapeur >= 1) {
                    tient = false;
                    vapeur = 0.35F;
                    enfonce = Math.max(0, enfonce - 0.25F);
                    f.rate("Trop vite, le métal se fend");
                } else if (enfonce >= 1) reussi();
            }
            case BROSSER -> {
                chaleur = 0;
                if (tient && !Float.isNaN(dernierX)) {
                    float d = Math.min(40, (float) Math.hypot(mx - dernierX, my - dernierY));
                    boolean frotte = false;
                    for (float[] t : taches) {
                        if (t[2] <= 0 || Math.hypot(mx - t[0], my - t[1]) > 17) continue;
                        t[2] -= d / 76;
                        frotte |= d > 0.5F;
                    }
                    if (frotte) {
                        for (int i = 0; i < 2; i++) grain(mx - 8 + hasard.nextInt(17), my - 6 + hasard.nextInt(13), hasard.nextInt(81) - 40, 10 + hasard.nextInt(30), 0.6F, hasard.nextInt(4) == 0 ? 0xFFFFD070 : 0xF0241C18, 1.2F, 120);
                        if (hasard.nextFloat() < dt * 9) Fabrication.son(SoundEvents.BRUSH_GENERIC, 1.2F + hasard.nextFloat() * 0.3F, 0.5F);
                    }
                }
                dernierX = tient ? mx : Float.NaN;
                dernierY = my;
                if (reste() <= 0) reussi();
            }
        }
    }

    private float reste() {
        float s = 0;
        for (float[] t : taches) s += Math.max(0, t[2]);
        return s / taches.length;
    }

    private boolean fini() {
        return f.coups() >= Forge.COUPS;
    }

    /** Ce qui bouge tout seul : quelques braises montent du foyer, la pièce chaude fume un peu. */
    private void ambiance(float dt) {
        if (decor(etape) == 0 && hasard.nextFloat() < dt * (2 + 10 * force()))
            grain(80 + hasard.nextInt(290), 96 + hasard.nextInt(52), hasard.nextInt(21) - 10, -22 - hasard.nextInt(40), 1.6F, 0xFFFF8A28, 0.9F, -6);
        if (decor(etape) == 1 && chaleur > 0.3F && hasard.nextFloat() < dt * 5)
            grain(cx - 40 + hasard.nextInt(80), cy - 6, hasard.nextInt(13) - 6, -14 - hasard.nextInt(14), 1.6F, 0x1CC8B8A8, 14, -4);
    }

    /** Force du feu à l'écran. */
    private float force() {
        return etape == Forge.SOUFFLER ? feu : 0.62F + (tient ? 0.2F : 0);
    }

    /** Couleur du métal, du froid (0) au blanc (1), à multiplier par sa texture ; au-dessus de 1, il brille. */
    static float[] teinte(float chaleur) {
        float[][] c = {{1, 1, 1}, {1.25F, 0.5F, 0.4F}, {1.9F, 0.62F, 0.28F}, {2.5F, 1.3F, 0.4F}, {3, 2.7F, 1.7F}};
        float t = Mth.clamp(chaleur, 0, 1) * (c.length - 1);
        int i = Math.min(c.length - 2, (int) t);
        float k = t - i;
        return new float[] {Mth.lerp(k, c[i][0], c[i + 1][0]), Mth.lerp(k, c[i][1], c[i + 1][1]), Mth.lerp(k, c[i][2], c[i + 1][2])};
    }

    /** Part du martelage déjà fait, 0 à 1 : la masse épaisse devient l'objet. */
    static float etire(int coups) {
        int n = 0;
        for (Forge e : Forge.values()) if (e.marteau()) n += Mth.clamp(coups - e.debut(), 0, e.coups);
        return n / (float) (Forge.DEGROSSIR.coups + Forge.AFFINER.coups);
    }

    /** Au début, un simple lingot : on reconnaît l'objet à partir de la deuxième chauffe. */
    static boolean lingot(int coups) {
        return coups < Forge.RECHAUFFER.debut();
    }

    // ---- la scène ----

    /** Tout le travail, à la place de la table : décor, pièce, outils, lueurs, repères. {@code taille} : celle de l'objet couché. */
    void scene(GuiGraphics g, Minecraft mc, ItemStack stack, float taille, float mx, float my, long now) {
        avancer(pas(now), mx, my);
        this.mx = Mth.clamp(mx, 30, ForgeScene.W - 60);
        this.my = Mth.clamp(my, 50, 200);
        double t = (now % 1_000_000L) / 1000.0;
        PoseStack ps = g.pose();
        ps.pushPose();
        // l'enclume tremble sous le coup
        if (choc > 0.4F) ps.translate(0, 2.2F * (choc - 0.4F) * Mth.sin(choc * 40), 0);
        switch (decor(etape)) {
            case 0 -> foyer(g, mc, stack, taille, t);
            case 2 -> bac(g, mc, stack, taille, t);
            default -> enclume(g, mc, stack, taille, t);
        }
        ps.translate(0, 0, 400);
        grains(g);
        ps.popPose();
        ps.pushPose();
        ps.translate(0, 0, 420);
        if (!fini()) reperes(g, t);
        ForgeScene.etapes(g, etape, fini(), Math.max(0, entree / ENTREE), t);
        // fondu quand on change d'endroit
        float noir = Math.max(1 - age / 0.4F, change ? entree / ENTREE : 0);
        if (noir > 0) g.fill(0, 0, ForgeScene.W, ForgeScene.H, ForgeScene.voile(0x080504, noir));
        ps.popPose();
        g.flush();
    }

    private void foyer(GuiGraphics g, Minecraft mc, ItemStack stack, float taille, double t) {
        float k = force(), vif = 0.5F + 0.28F * Mth.sin((float) (t * 5.3 % 6283)) + 0.22F * Mth.sin((float) (t * 11.7 % 6283));
        ForgeScene.decor(g, "foyer_froid", 1);
        ForgeScene.decor(g, "foyer_chaud", Mth.clamp(k * 1.25F, 0, 1));
        ForgeScene.decor(g, "foyer_chaud2", Mth.clamp(k * 1.25F, 0, 1) * vif);
        ForgeScene.halo(g, 224, 120, 420, 210, 0xFF5A14, 0.32F * k + 0.06F * vif * k);
        ForgeScene.flammes(g, k, t, false);
        if (etape == Forge.SOUFFLER) {
            float o = soufflet, bouge = 5 * (1 - o);
            ForgeScene.ombre(g, 92, 196, 190, 60, 0.6F);
            ForgeScene.outil(g, 106 + bouge, 172 - bouge * 0.5F, 170, 6.2F, -24, 1.12F, p -> {
                p.mulPose(Axis.ZP.rotationDegrees(-66));
                p.mulPose(Axis.YP.rotationDegrees(62));
                ForgeModele.soufflet(p, g.bufferSource(), LightTexture.FULL_BRIGHT, o);
            });
            // le souffle qui sort du bec
            if (o < 0.6F) {
                float a = 1 - o / 0.6F;
                ps(g, 300, () -> {
                    for (int i = 0; i < 3; i++) ForgeScene.image(g, "fumee" + i, 200 + 26 * i + 60 * o, 128 - 8 * i - 10 * o, 30 + 22 * i, 22 + 14 * i, i + o, ForgeScene.voile(0xFFE0B0, 0.3F * a), true);
                });
            }
        } else {
            float haut = tient ? 6 : -10;
            piece(g, mc, stack, cx + 14, cy + haut, taille, COUCHE);
            pinces(g, cx + 14, cy + haut);
        }
        ps(g, 260, () -> ForgeScene.flammes(g, k, t, true));
    }

    private static final float COUCHE = ForgeScene.COUCHE;

    /** Un effet placé devant les outils. */
    private static void ps(GuiGraphics g, float z, Runnable r) {
        g.pose().pushPose();
        g.pose().translate(0, 0, z);
        r.run();
        g.pose().popPose();
    }

    private void enclume(GuiGraphics g, Minecraft mc, ItemStack stack, float taille, double t) {
        ForgeScene.decor(g, "enclume", 1);
        boolean fini = fini();
        float haut = fini ? 10 + 2 * Mth.sin((float) (t * 2 % 6283)) : 0;
        ForgeScene.ombre(g, cx + 5, cy + 9, 200, 84, 0.75F);
        if (chaleur > 0.2F) {
            ForgeScene.halo(g, cx, cy + 4, 330, 190, 0xFF6A1C, 0.5F * chaleur);
            ForgeScene.halo(g, cx, cy + 4, 180, 100, 0xFF8A30, 0.5F * chaleur);
        }
        if (fini) ForgeScene.halo(g, cx, cy - haut, 300, 210, 0xFFD890, 0.4F);
        piece(g, mc, stack, cx, cy - haut, taille, fini ? COUCHE + 22 : COUCHE);
        if (etape == Forge.BROSSER) {
            float sale = reste();
            if (!fini) ForgeScene.surLaPiece(g, () -> {
                for (int s = 0; s < 2; s++) {
                    ForgeScene.Lot lot = new ForgeScene.Lot(g, "calamine" + s, false);
                    for (int i = s; i < taches.length; i += 2) if (taches[i][2] > 0) lot.pose(taches[i][0], taches[i][1], 46, 38, i * 1.9F, ForgeScene.voile(0xFFFFFF, taches[i][2] * 1.3F));
                    lot.fin();
                }
            });
            // l'acier propre accroche la lumière
            float p = (float) (t * 0.55 % 1);
            if (sale < 0.5F) ForgeScene.surLaPiece(g, () -> ForgeScene.image(g, "halo", cx - 130 + 260 * p, cy - haut, 60, 260, 0.5F, ForgeScene.voile(0xFFF6E0, 0.7F * (1 - 2 * sale)), true));
            if (!fini) ForgeScene.outil(g, this.mx + 4, this.my, 290, 5, COUCHE + (tient ? 4 : 10), 1.1F, q -> {
                q.mulPose(Axis.ZP.rotationDegrees(48));
                q.mulPose(Axis.XP.rotationDegrees(-22));
                q.mulPose(Axis.YP.rotationDegrees(180));
                q.translate(0, -4.6F / 16, 0);
                ForgeModele.BROSSE.dessiner(q, g.bufferSource(), LightTexture.FULL_BRIGHT);
            });
            return;
        }
        pinces(g, cx, cy);
        // la masse attend au-dessus de l'endroit à frapper, et tombe au clic
        float but = etape == Forge.AFFINER ? cx + bosse : x, bute = etape == Forge.AFFINER ? cy : y;
        visee[0] += (but - visee[0]) * (attente > 0.15F ? 0 : 0.25F);
        visee[1] += (bute - visee[1]) * (attente > 0.15F ? 0 : 0.25F);
        float l = leve * leve * (3 - 2 * leve), s = etape == Forge.AFFINER ? 5.4F : 6.6F;
        ForgeScene.ombre(g, visee[0], visee[1] + 2, 60, 40, 0.5F * (1 - 0.6F * l));
        ForgeScene.outil(g, visee[0], visee[1], 205, s, COUCHE, 1.12F, q -> {
            q.mulPose(Axis.ZP.rotationDegrees(38));
            q.translate(0, -16F / 16, 4.4F / 16);
            q.mulPose(Axis.XP.rotationDegrees(54 * l));
            q.translate(0, 11.2F / 16, 0);
            q.mulPose(Axis.YP.rotationDegrees(-90));
            ForgeModele.MASSE.dessiner(q, g.bufferSource(), LightTexture.FULL_BRIGHT);
        });
        if (choc > 0) ps(g, 390, () -> {
            ForgeScene.halo(g, visee[0], visee[1], 230 * choc, 170 * choc, 0xFFB040, choc);
            ForgeScene.halo(g, visee[0], visee[1], 80, 60, 0xFFF4D0, choc * choc);
        });
    }

    private final float[] visee = {X, Y};

    private void bac(GuiGraphics g, Minecraft mc, ItemStack stack, float taille, double t) {
        float chaud = chaleur, px = cx + 8, haut = EAU - 50 + 74 * enfonce + 1.5F * Mth.sin((float) (t * 2.2 % 6283)), trouble = Math.min(1, 0.2F + vapeur);
        ForgeScene.eau(g, chaud * Math.min(1, enfonce * 2) * 0.5F, vapeur, t);
        ForgeScene.decor(g, "bac_fond", 1);
        ForgeScene.halo(g, px, EAU + 14, 250, 130, 0xFF6A20, chaud * (0.35F + 0.4F * enfonce));
        float demi = taille * 0.5F;
        // sous l'eau : la pièce bleuit, se tord un peu et garde sa lueur
        if (haut + demi > EAU) {
            clip(g, EAU, ForgeScene.H, () -> {
                piece(g, mc, stack, px + 2 * Mth.sin((float) (t * 6 % 6283)), haut, taille, -12);
                ForgeScene.surLaPiece(g, () -> ForgeScene.image(g, "braise", px, haut, 260, 260, 0, 0xA01A4A58, false));
            });
            ps(g, 250, () -> ForgeScene.image(g, "halo", px, EAU + 26, 190, 90, 0, ForgeScene.voile(0x16404C, 0.42F), false));
        }
        clip(g, 0, EAU, () -> piece(g, mc, stack, px, haut, taille, -12));
        // les tenailles descendent avec la pièce
        ForgeScene.outil(g, px, haut - demi * 0.5F, 190, 6.4F, -12, 1.1F, q -> {
            q.mulPose(Axis.ZP.rotationDegrees(168));
            q.mulPose(Axis.YP.rotationDegrees(30));
            q.translate(0, -11.4F / 16, 0);
            ForgeModele.tenailles(q, g.bufferSource(), LightTexture.FULL_BRIGHT, 4);
        });
        ps(g, 300, () -> {
            // ronds dans l'eau autour de la pièce
            if (haut + demi > EAU) for (int i = 0; i < 3; i++) {
                float p = (float) ((t * (0.6 + 0.5 * vapeur) + i / 3.0) % 1);
                ForgeScene.image(g, "onde", px, EAU + 3, 70 + 150 * p, 26 + 58 * p, 0, ForgeScene.voile(0xC8ECF4, (1 - p) * (0.25F + 0.5F * trouble)), true);
            }
            // le bouillon
            ForgeScene.Lot lot = new ForgeScene.Lot(g, "onde", true);
            for (int i = 0; i < 40 * vapeur; i++) {
                float p = (float) ((t * (1.6 + i % 5 * 0.3) + i * 0.37) % 1), a = i * 2.4F, d = 14 + (i * 29) % 40;
                lot.pose(px + d * Mth.cos(a), EAU + 5 + d * 0.4F * Mth.sin(a), 4 + 8 * p, 3.4F + 6 * p, 0, ForgeScene.voile(0xE8FAFF, 0.8F * (1 - p)));
            }
            lot.fin();
            ForgeScene.decor(g, "bac_avant", 1);
        });
    }

    /** Ne garde qu'une bande de l'écran, entre deux hauteurs du plan. */
    private static void clip(GuiGraphics g, float haut, float bas, Runnable r) {
        var m = g.pose().last().pose();
        var a = m.transformPosition(0, haut, 0, new org.joml.Vector3f());
        var b = m.transformPosition(ForgeScene.W, bas, 0, new org.joml.Vector3f());
        g.flush();
        g.enableScissor(Math.round(a.x), Math.round(a.y), Math.round(b.x), Math.round(b.y));
        r.run();
        g.flush();
        g.disableScissor();
    }

    /** Les tenailles qui tiennent la pièce par la gauche. */
    private void pinces(GuiGraphics g, float px, float py) {
        boolean barre = lingot(f.coups());
        float e = 2 * etire(f.coups()), bout = barre ? 38 + 16 * e : 50;
        ForgeScene.outil(g, px - bout, py + (barre ? 5 : 8), 152, barre ? 6.8F : 6, COUCHE, 1.05F, q -> {
            q.mulPose(Axis.ZP.rotationDegrees(-72));
            q.translate(0, -10.6F / 16, 0);
            ForgeModele.tenailles(q, g.bufferSource(), LightTexture.FULL_BRIGHT, barre ? 9 - 5 * e : 3);
        });
        if (chaleur > 0.3F) ps(g, 230, () -> ForgeScene.halo(g, px - bout, py + 4, 70, 50, 0xFF6A1C, 0.5F * chaleur));
    }

    /** La pièce, couchée ou droite ; le métal chaud est éclairé de l'intérieur. */
    private void piece(GuiGraphics g, Minecraft mc, ItemStack stack, float px, float py, float taille, float incline) {
        float e = etire(f.coups());
        float[] c = teinte(chaleur * 0.8F);
        for (int i = 0; i < 3; i++) c[i] *= 1 - 0.3F * Math.min(1, chaleur * 2);
        PoseStack ps = g.pose();
        g.flush();
        if (lingot(f.coups())) {
            float l = 2 * e;
            ForgeScene.outil(g, px, py, 150, 8.6F, incline, 1, q -> {
                q.mulPose(Axis.ZP.rotationDegrees(-84));
                q.scale(1.1F - 0.25F * l + 0.12F * choc, 0.95F + 0.42F * l, 0.9F - 0.35F * l - 0.2F * choc);
                RenderSystem.setShaderColor(c[0], c[1], c[2], 1);
                ForgeModele.LINGOT.dessiner(q, g.bufferSource(), LightTexture.FULL_BRIGHT, 0.48F, 0.475F, 0.47F);
            });
        } else {
            // la calamine ternit la pièce jusqu'au brossage
            float sale = etape == Forge.BROSSER ? 1 - 0.4F * reste() : etape == Forge.TREMPER ? 1 - 0.4F * enfonce : 1, k = taille * (0.72F + 0.28F * e) * (1 + 0.05F * choc);
            ps.pushPose();
            ps.translate(px, py, 150);
            ps.scale(k, -k, taille * (1.9F - 0.9F * e) * (1 - 0.35F * choc));
            ps.mulPose(Axis.XP.rotationDegrees(incline));
            Lighting.setupFor3DItems();
            RenderSystem.enableDepthTest();
            RenderSystem.setShaderColor(c[0] * sale, c[1] * sale, c[2] * sale, 1);
            mc.getItemRenderer().renderStatic(stack, ItemDisplayContext.FIXED, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, ps, g.bufferSource(), mc.level, 0);
            g.flush();
            RenderSystem.setShaderColor(1, 1, 1, 1);
            ps.popPose();
        }
        if (chaleur < 0.08F) return;
        float[] n = ForgeScene.lueur(chaleur);
        double t = (net.minecraft.Util.getMillis() % 1_000_000L) / 1000.0;
        ForgeScene.surLaPiece(g, () -> {
            float bouge = 6 * Mth.sin((float) (t * 0.7 % 6283));
            ForgeScene.image(g, "braise", px + bouge, py, 200, 200, 0, ForgeScene.couleur(n, 0.62F), true);
            // le milieu est plus chaud que les bords
            ForgeScene.halo(g, px, py, 210, 150, ForgeScene.couleur(n, 1), 0.55F);
            if (choc > 0) ForgeScene.halo(g, visee[0], visee[1], 90, 70, 0xFFE8A0, choc);
        });
    }

    // ---- étincelles, vapeur, repères ----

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
            // les étincelles laissent un trait
            float k = Math.min(1, 1.6F * p[4] / p[5]);
            Dessin.ligne(g, p[0], p[1], p[0] - p[2] * 0.045F, p[1] - p[3] * 0.045F - 0.6F, p[6] * 1.1F * k, ForgeScene.voile(teintes.get(i), k));
        }
        ForgeScene.Lot lot = new ForgeScene.Lot(g, "halo", true);
        for (int i = 0; i < grains.size(); i++) {
            float[] p = grains.get(i);
            if (p[6] <= 3 && (teintes.get(i) >> 16 & 255) > 128) lot.pose(p[0], p[1], 13 * p[6], 13 * p[6], 0, ForgeScene.voile(teintes.get(i), 0.7F * Math.min(1, 1.4F * p[4] / p[5])));
        }
        lot.fin();
    }

    private void reperes(GuiGraphics g, double t) {
        boolean pret = attente <= 0 && entree <= 0;
        switch (etape) {
            case SOUFFLER -> {
                ForgeScene.jauge(g, feu, FEU_BAS, FEU_HAUT, false, t);
                // temps passé dans le vert
                Dessin.disque(g, 376, 62, 12, 0xC00E0B09);
                Dessin.arc(g, 376, 62, 10, 3, 0, Math.PI * 2, 0xFF3A342E);
                Dessin.arc(g, 376, 62, 10, 3, -Math.PI / 2, -Math.PI / 2 + Math.PI * 2 * Math.min(1, tenu / 2.6F), VERT);
                ForgeScene.image(g, "icone_chauffer", 376, 62, 12, 12, 0, tenu > 0 ? 0xFFFFC060 : 0xFF8A857C, false);
            }
            case CHAUFFER, RECHAUFFER -> ForgeScene.jauge(g, chaleur, CHAUD, BRULE, false, t);
            case DEGROSSIR -> {
                if (!pret) break;
                boolean bon = r >= 8.5F && r <= 17;
                ForgeScene.halo(g, x, y, 54, 42, bon ? VERT : 0xFFE8C0, bon ? 0.8F : 0.35F);
                ForgeScene.cercle(g, x, y, 12.5F, 2.6F, bon ? VERT : CRAIE, 1);
                ForgeScene.cercle(g, x, y, r, 1.8F, bon ? 0xD8FFC0 : 0xFFA030, Mth.clamp((38 - r) / 6, 0, 1));
            }
            case AFFINER -> {
                float yb = 182, m = trait();
                boolean bon = Math.abs(m - bosse) <= PRES;
                Dessin.ligne(g, cx - LARGE - 8, yb, cx + LARGE + 8, yb, 13, 0xFF0C0A09);
                Dessin.ligne(g, cx - LARGE - 7, yb, cx + LARGE + 7, yb, 11, 0xFF4A4C4E);
                Dessin.ligne(g, cx - LARGE - 7, yb - 5, cx + LARGE + 7, yb - 5, 1, 0xFF7E8082);
                Dessin.ligne(g, cx - LARGE - 2, yb, cx + LARGE + 2, yb, 5.4F, 0xFF100D0B);
                for (int s = -1; s <= 1; s += 2) Dessin.disque(g, cx + s * (LARGE + 4.6F), yb, 1.5F, 0xFFB4B2AC);
                if (pret) {
                    Dessin.ligne(g, cx + bosse - PRES, yb, cx + bosse + PRES, yb, 5.4F, bon ? VERT : 0xFF5E9C4C);
                    ForgeScene.halo(g, cx + bosse, cy, 60, 46, bon ? VERT : 0xFFE8C0, bon ? 0.8F : 0.35F);
                    ForgeScene.cercle(g, cx + bosse, cy, PRES, 2.4F, bon ? VERT : CRAIE, 1);
                }
                // un rai de lumière balaie la pièce
                ForgeScene.image(g, "halo", cx + m, cy + 12, 24, 170, 0, ForgeScene.voile(bon ? 0xA8FF90 : 0xFFB050, 0.8F), true);
                Dessin.ligne(g, cx + m, cy - 40, cx + m, yb, 1, bon ? 0xD0D8FFC8 : 0xB0FFE0B0);
                Dessin.ligne(g, cx + m, yb - 6, cx + m, yb + 6, 4, 0xFF140E0A);
                Dessin.ligne(g, cx + m, yb - 5.4F, cx + m, yb + 5.4F, 2.4F, 0xFFFFE6B8);
            }
            case TREMPER -> ForgeScene.jauge(g, vapeur, 0, 0.72F, true, t);
            case BROSSER -> {
                float p = 1 - reste();
                Dessin.disque(g, 404, 62, 14, 0xC00E0B09);
                Dessin.arc(g, 404, 62, 11, 3, 0, Math.PI * 2, 0xFF3A342E);
                Dessin.arc(g, 404, 62, 11, 3, -Math.PI / 2, -Math.PI / 2 + Math.PI * 2 * p, VERT);
                ForgeScene.image(g, "icone_brosser", 404, 62, 13, 13, 0, 0xFFE8DCC0, false);
            }
        }
        g.flush();
        if (bravo > 0) {
            float px = etape.marteau() || choc > 0 ? visee[0] : 224, py = etape.marteau() || choc > 0 ? visee[1] : 118, l = 50 + 190 * (1 - bravo);
            ForgeScene.image(g, "onde", px, py, l, l * 0.77F, 0, ForgeScene.voile(VERT, bravo), true);
        }
    }

    @Override
    void dessiner(GuiGraphics g, float mx, float my, boolean bas, long now) {
        // tout est dans scene()
    }
}
