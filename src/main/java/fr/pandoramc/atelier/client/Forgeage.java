package fr.pandoramc.atelier.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import fr.pandoramc.atelier.Forge;
import fr.pandoramc.station.client.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/**
 * Le travail à la forge, étape par étape ({@link Forge}) : attiser le feu, chauffer, dégrossir, remettre au feu, affiner, tremper,
 * brosser. La pièce part d'une masse épaisse, rougit, s'étire sous le marteau, puis redevient de l'acier propre.
 */
final class Forgeage extends Geste {
    private static final ResourceLocation FOND = ResourceLocation.fromNamespaceAndPath("pandoramc", "textures/gui/atelier/forge.png");
    /** Le plateau de l'enclume sur le fond : gauche, haut, droite, bas. */
    private static final int G = 251, H = 82, D = 413, B = 173;
    private static final float FEU_BAS = 0.58F, FEU_HAUT = 0.84F, CHAUD = 0.70F, BRULE = 0.88F, ENTREE = 0.35F;

    private Forge etape = Forge.SOUFFLER;
    /** Pause au début d'une étape, le temps de voir ce qui change. */
    private float entree = ENTREE;
    private boolean tient;
    private float feu = 0.15F, tenu, soufflet = 1, chaleur, choc, enfonce, vapeur;
    // marteau
    private float x, y, r, attente, repere, bosse;
    // brosse
    private final float[][] taches = new float[13][];
    private float dernierX = Float.NaN, dernierY;
    /** Étincelles, braises et vapeur : x, y, vx, vy, vie, durée, couleur, taille, poids. */
    private final List<float[]> grains = new ArrayList<>();
    private final List<Integer> teintes = new ArrayList<>();

    Forgeage(Fabrication f) {
        super(f);
        Random r = new Random();
        for (int i = 0; i < taches.length; i++) {
            double a = i * 2.4, d = Math.sqrt((i + 0.5) / taches.length);
            taches[i] = new float[] {cx + 36 * (float) (d * Math.cos(a)) + r.nextInt(5) - 2, cy + 4 + 25 * (float) (d * Math.sin(a)) + r.nextInt(5) - 2, 1};
        }
        viser();
    }

    private void viser() {
        x = cx + hasard.nextInt(51) - 25;
        y = cy + 4 + hasard.nextInt(31) - 15;
        r = 36;
        attente = 0.3F;
        float avant = bosse;
        do bosse = hasard.nextFloat() * 68 - 34; while (Math.abs(bosse - avant) < 18);
    }

    private void reussi() {
        f.reussi();
        Forge suite = Forge.etape(f.coups());
        if (suite == etape) return;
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

    @Override
    boolean outil() {
        return etape.marteau();
    }

    @Override
    void presser(float mx, float my) {
        if (entree > 0) return;
        switch (etape) {
            case SOUFFLER -> {
                feu += 0.15F;
                soufflet = 0;
                Fabrication.son(SoundEvents.FIRE_AMBIENT, 1.5F, 0.6F);
                for (int i = 0; i < 9; i++) grain(cx - 10 + hasard.nextInt(70), B - 24, hasard.nextInt(31) - 15, -35 - hasard.nextInt(45), 0.9F, 0xFFFFA030, 1, -10);
                if (feu > 1) {
                    feu = 0.45F;
                    f.rate("Trop fort, les braises s'envolent");
                    for (int i = 0; i < 24; i++) grain(cx - 50 + hasard.nextInt(110), B - 28, hasard.nextInt(81) - 40, -60 - hasard.nextInt(70), 1.1F, 0xFFFFC040, 1.3F, 20);
                }
            }
            case DEGROSSIR -> {
                if (attente > 0) return;
                if (r >= 8.5F && r <= 17) frappe(x, y);
                else f.rate(r > 17 ? "Trop tôt" : "Trop tard");
                viser();
            }
            case AFFINER -> {
                if (attente > 0) return;
                if (Math.abs(trait() - bosse) <= 8.5F) frappe(cx + bosse, cy + 4);
                else f.rate("À côté de la bosse");
                viser();
            }
            case BROSSER -> {
                tient = !Float.isNaN(mx);
                dernierX = Float.NaN;
            }
            default -> tient = true;
        }
    }

    private void frappe(float px, float py) {
        choc = 1;
        chaleur -= 0.07F;
        Fabrication.son(SoundEvents.ANVIL_PLACE, 1.3F + hasard.nextFloat() * 0.2F, 0.25F);
        for (int i = 0; i < 26; i++) {
            double a = hasard.nextDouble() * Math.PI * 2;
            float v = 40 + hasard.nextInt(90);
            grain(px, py, v * (float) Math.cos(a), v * (float) Math.sin(a) - 25, 0.55F, i % 3 == 0 ? 0xFFFFF0B0 : 0xFFFFA838, 1, 150);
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

    /** Le trait qui va et vient sur la pièce, de -50 à 50. */
    private float trait() {
        return 50 * Mth.sin(repere);
    }

    private void grain(float x, float y, float vx, float vy, float vie, int couleur, float taille, float poids) {
        if (grains.size() > 220) return;
        grains.add(new float[] {x, y, vx, vy, vie, vie, taille, poids});
        teintes.add(couleur);
    }

    // ---- avancer ----

    private void avancer(float dt, float mx, float my) {
        choc = Math.max(0, choc - dt * 5);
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
                if (hasard.nextFloat() < dt * 14) grain(cx - 40 + hasard.nextInt(80), cy + 22, hasard.nextInt(21) - 10, -30 - hasard.nextInt(30), 0.8F, 0xFFFFA030, 1, -8);
                if (chaleur > BRULE) {
                    tient = false;
                    chaleur = 0.4F;
                    f.rate("Trop chaud, le métal brûle");
                    for (int i = 0; i < 22; i++) grain(cx, cy + 4, hasard.nextInt(141) - 70, hasard.nextInt(101) - 80, 0.6F, 0xFFFFFFE0, 1.2F, 60);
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
                if (hasard.nextFloat() < dt * (4 + 46 * vapeur))
                    grain(cx - 40 + hasard.nextInt(80), eau(), hasard.nextInt(17) - 8, -22 - hasard.nextInt(26), 1.2F, 0x70E8F0F0, 5, -6);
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
                    float d = Math.min(30, (float) Math.hypot(mx - dernierX, my - dernierY));
                    boolean frotte = false;
                    for (float[] t : taches) {
                        if (t[2] <= 0 || Math.hypot(mx - t[0], my - t[1]) > 13) continue;
                        t[2] -= d / 58;
                        frotte |= d > 0.5F;
                    }
                    if (frotte) {
                        grain(mx, my, hasard.nextInt(41) - 20, 10 + hasard.nextInt(20), 0.5F, 0xE0302A26, 1, 90);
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

    private static float eau() {
        return H + 40;
    }

    // ---- la pièce ----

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

    /** Le lingot rougi, plus long et plus fin à chaque coup. */
    private void barre(GuiGraphics g, float px, float py) {
        float e = 2 * etire(f.coups()), l = 21 + 15 * e, w = (20 - 7 * e) * (1 + 0.3F * choc);
        float dx = 0.94F, dy = 0.34F;
        int[] c = new int[3];
        for (int i = 0; i < 3; i++) {
            // le cœur est plus chaud que la peau
            float[] k = teinte(Math.max(0, chaleur * (0.88F + 0.12F * i)));
            float b = 0.3F + 0.06F * i;
            c[i] = 0xFF000000 | Math.min(255, (int) (255 * b * k[0])) << 16 | Math.min(255, (int) (250 * b * k[1])) << 8 | Math.min(255, (int) (245 * b * k[2]));
        }
        Dessin.ligne(g, px - dx * l + 2, py - dy * l + 4, px + dx * l + 2, py + dy * l + 4, w + 2, 0x70000000);
        Dessin.ligne(g, px - dx * (l + 1), py - dy * (l + 1), px + dx * (l + 1), py + dy * (l + 1), w + 2, 0xFF1A100C);
        Dessin.ligne(g, px - dx * l, py - dy * l, px + dx * l, py + dy * l, w, c[0]);
        Dessin.ligne(g, px - dx * (l - 2), py - dy * (l - 2) - 1, px + dx * (l - 2), py + dy * (l - 2) - 1, w * 0.66F, c[1]);
        Dessin.ligne(g, px - dx * (l - 5), py - dy * (l - 5) - 1.5F, px + dx * (l - 5), py + dy * (l - 5) - 1.5F, w * 0.3F, c[2]);
    }

    void piece(GuiGraphics g, Minecraft mc, ItemStack stack, float px, float py, float taille) {
        if (etape == Forge.SOUFFLER) return;
        float e = etire(f.coups()), haut = 0;
        if (etape.feu()) haut = tient ? 14 : 2;
        else if (etape == Forge.TREMPER) haut = -26 + 52 * enfonce;
        // la lueur du métal chaud
        for (int i = 0; i < 5 && chaleur > 0.25F; i++) Dessin.disque(g, px, py + haut, 16 + 8 * i, (int) (34 * Math.min(1, chaleur * 1.2F)) << 24 | 0xFF7A20);
        g.flush();
        if (lingot(f.coups())) {
            barre(g, px, py + haut);
            g.flush();
            return;
        }
        float[] c = teinte(chaleur);
        // la calamine noircit la pièce jusqu'au brossage
        float sale = etape == Forge.BROSSER ? 1 - 0.55F * reste() : etape == Forge.TREMPER ? 1 - 0.55F * enfonce : 1;
        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(px, py + haut - 2, 150);
        ps.scale(taille * (0.62F + 0.38F * e) * (1 + 0.1F * choc), -taille * (0.62F + 0.38F * e) * (1 + 0.1F * choc), taille * (1.9F - 0.9F * e) * (1 - 0.35F * choc));
        ps.mulPose(Axis.XP.rotationDegrees(24));
        ps.mulPose(Axis.YP.rotationDegrees(-16));
        g.flush();
        Lighting.setupFor3DItems();
        RenderSystem.enableDepthTest();
        RenderSystem.setShaderColor(c[0] * sale, c[1] * sale, c[2] * sale, 1);
        mc.getItemRenderer().renderStatic(stack, ItemDisplayContext.FIXED, 0xF000F0, OverlayTexture.NO_OVERLAY, ps, g.bufferSource(), mc.level, 0);
        g.flush();
        RenderSystem.setShaderColor(1, 1, 1, 1);
        ps.popPose();
    }

    // ---- décor ----

    /** Les braises du fond de l'écran, reprises en grand ; {@code force} : 0 = presque éteintes. */
    private static void braises(GuiGraphics g, int haut, int bas, float force, float voile) {
        g.flush();
        float v = 0.22F + 0.95F * force;
        RenderSystem.enableBlend();
        RenderSystem.setShaderColor(Math.min(1.25F, v * 1.1F), v * (0.6F + 0.4F * force), v * (0.5F + 0.5F * force), voile);
        g.blit(FOND, G, haut, D - G, bas - haut, 226, 20, D - G, 34, 448, 252);
        g.flush();
        RenderSystem.setShaderColor(1, 1, 1, 1);
    }

    private static void cadre(GuiGraphics g, int fond) {
        g.fill(G - 3, H - 3, D + 3, B + 3, 0xFF2A1C16);
        g.fill(G - 2, H - 2, D + 2, B + 2, 0xFF5A4236);
        g.fill(G, H, D, B, fond);
    }

    /** Les flammes du feu de Minecraft, plus hautes quand le feu est fort. */
    private static void flammes(GuiGraphics g, int bas, float force, long now) {
        var atlas = Minecraft.getInstance().getTextureAtlas(net.minecraft.world.inventory.InventoryMenu.BLOCK_ATLAS);
        g.flush();
        RenderSystem.enableBlend();
        double t = (now % 1_000_000L) / 1000.0;
        for (int i = 0; i < 9; i++) {
            float loin = i < 4 ? 0.62F : 1;
            RenderSystem.setShaderColor(loin, loin * (0.55F + 0.45F * force), loin * (0.5F + 0.5F * force), 0.94F);
            int large = 38, h = Math.round((14 + 58 * force) * (float) (0.86 + 0.14 * Math.sin(t * 3 + i * 2.3)) * (i < 4 ? 1.12F : 0.86F));
            int fx = i < 4 ? G + 2 + i * 40 : G - 1 + (i - 4) * 31;
            h = Math.min(h, bas - H);
            g.blit(Math.min(fx, D - large), bas - h, 0, large, h, atlas.apply(ResourceLocation.withDefaultNamespace(i % 2 == 0 ? "block/fire_0" : "block/fire_1")));
        }
        RenderSystem.setShaderColor(1, 1, 1, 1);
    }

    @Override
    void fond(GuiGraphics g, long now) {
        if (etape == Forge.SOUFFLER || etape.feu()) {
            cadre(g, 0xFF120A08);
            float force = etape == Forge.SOUFFLER ? feu : 0.62F + (tient ? 0.12F : 0);
            flammes(g, B - 26, force, now);
            braises(g, B - 36, B, force, 1);
        } else if (etape == Forge.TREMPER) {
            cadre(g, 0xFF1C1E20);
            g.fill(G + 3, H, D - 3, B, 0xFF2A2E30);
            g.fill(G + 3, Math.round(eau()), D - 3, B, 0xFF1C4654);
        }
        g.flush();
    }

    private static void jauge(GuiGraphics g, float x, float haut, float h, float valeur, float de, float a) {
        Dessin.ligne(g, x, haut - 3, x, haut + h + 3, 13, 0xE0100C08);
        Dessin.ligne(g, x, haut, x, haut + h, 8, 0xFF3A342E);
        Dessin.ligne(g, x, haut + h * (1 - a), x, haut + h * (1 - de), 8, 0xFF4E8A3C);
        float y = haut + h * (1 - Mth.clamp(valeur, 0, 1));
        boolean bon = valeur >= de && valeur <= a;
        Dessin.ligne(g, x, y, x, haut + h, 4, bon ? VERT : valeur > a ? 0xFFFF5A40 : 0xFFFFB040);
        Dessin.ligne(g, x - 8, y, x + 8, y, 2.4F, 0xFFFFF4DC);
    }

    /** Le soufflet, bec vers les braises ; {@code ouvert} de 0 à 1. */
    private static void soufflet(GuiGraphics g, float bx, float by, float ouvert) {
        float o = 3 + 13 * ouvert;
        Dessin.ligne(g, bx - 1, by, bx + 14, by + 3, 6, 0xFF1A1410);
        Dessin.ligne(g, bx, by, bx + 13, by + 2.6F, 3.4F, 0xFF8A8880);
        for (int i = 0; i < 12; i++) {
            float a = i / 12F, b = (i + 1) / 12F, m = (a + b) / 2;
            Dessin.ligne(g, bx - 38 * m, by - o * m - 2, bx - 38 * m, by + o * m + 2, 3.4F, i % 3 == 0 ? 0xFF3C2418 : 0xFF6A4028);
        }
        for (int s = -1; s <= 1; s += 2) {
            Dessin.ligne(g, bx + 2, by + s, bx - 52, by + s * o * 1.36F, 6.4F, 0xFF20140C);
            Dessin.ligne(g, bx + 1, by + s, bx - 51, by + s * o * 1.34F, 4, 0xFFA87844);
        }
    }

    /** Les tenailles qui tiennent la pièce. */
    private static void tenailles(GuiGraphics g, float px, float py) {
        for (int s = -1; s <= 1; s += 2) {
            Dessin.ligne(g, px, py + s * 4, px - 11, py, 5, 0xFF14100E);
            Dessin.ligne(g, px, py + s * 4, px - 11, py, 3, 0xFF5E6064);
            Dessin.ligne(g, px - 11, py, px - 62, py + 12 + s * 7, 5, 0xFF14100E);
            Dessin.ligne(g, px - 11, py, px - 62, py + 12 + s * 7, 3, 0xFF6E7074);
        }
        Dessin.disque(g, px - 11, py, 3, 0xFFA0A2A4);
    }

    private void titre(GuiGraphics g) {
        Font font = Minecraft.getInstance().font;
        Component t = Ui.modernBold("Étape " + (etape.ordinal() + 1) + " sur " + Forge.values().length + " : " + etape.nom);
        int w = font.width(t), n = Forge.values().length;
        g.fill(Math.round(cx - w / 2F) - 6, 47, Math.round(cx + w / 2F) + 6, 72, 0xD00E0C0A);
        g.drawString(font, t, Math.round(cx - w / 2F), 50, 0xFFFFE0A8, false);
        for (int i = 0; i < n; i++) {
            float px = cx + (i - (n - 1) / 2F) * 12;
            if (i > 0) Dessin.ligne(g, px - 9, 66, px - 3, 66, 1, 0x80FFFFFF);
            Dessin.disque(g, px, 66, 3, i < etape.ordinal() ? VERT : i == etape.ordinal() ? 0xFFFF9A30 : 0xFF5A544C);
            if (i == etape.ordinal()) Dessin.anneau(g, px, 66, 4.4F, 1, 0xFFFFE0A8, 0);
        }
    }

    @Override
    void dessiner(GuiGraphics g, float mx, float my, boolean bas, long now) {
        avancer(pas(now), mx, my);
        float haut = cy - 28, h = 76, xj = cx + 68;
        switch (etape) {
            case SOUFFLER -> {
                braises(g, B - 22, B, feu, 1);
                soufflet(g, G + 54, B - 30, soufflet);
                jauge(g, xj, haut, h, feu, FEU_BAS, FEU_HAUT);
                // temps passé dans le vert
                Dessin.arc(g, xj - 17, haut + 6, 6, 3, 0, Math.PI * 2, 0xC0100C08);
                Dessin.arc(g, xj - 17, haut + 6, 6, 3, -Math.PI / 2, -Math.PI / 2 + Math.PI * 2 * Math.min(1, tenu / 2.6F), VERT);
            }
            case CHAUFFER, RECHAUFFER -> {
                tenailles(g, cx - 18, cy + (tient ? 14 : 2));
                braises(g, B - 20, B, tient ? 0.8F : 0.62F, 1);
                jauge(g, xj, haut, h, chaleur, CHAUD, BRULE);
            }
            case DEGROSSIR -> {
                tenailles(g, cx - 26, cy - 1);
                if (attente <= 0 && entree <= 0) {
                    boolean bon = r >= 8.5F && r <= 17;
                    Dessin.disque(g, x, y, 12, 0x40FF7A20);
                    Dessin.anneau(g, x, y, 12.5F, 5, OMBRE, 0);
                    Dessin.anneau(g, x, y, 12.5F, 3, bon ? VERT : CRAIE, 0);
                    Dessin.anneau(g, x, y, r, 3.4F, OMBRE, 0);
                    Dessin.anneau(g, x, y, r, 1.8F, 0xFFFF9A30, 0);
                }
            }
            case AFFINER -> {
                tenailles(g, cx - 24, cy + 2);
                float yb = cy + 42, m = trait();
                boolean bon = Math.abs(m - bosse) <= 8.5F;
                Dessin.ligne(g, cx - 56, yb, cx + 56, yb, 9, 0xE0100C08);
                Dessin.ligne(g, cx - 54, yb, cx + 54, yb, 5, 0xFF3A342E);
                if (attente <= 0 && entree <= 0) {
                    Dessin.ligne(g, cx + bosse - 8, yb, cx + bosse + 8, yb, 5, VERT);
                    Dessin.disque(g, cx + bosse, cy + 4, 8.5F, 0x60FFD060);
                    Dessin.anneau(g, cx + bosse, cy + 4, 8.5F, 3.6F, OMBRE, 0);
                    Dessin.anneau(g, cx + bosse, cy + 4, 8.5F, 2, bon ? VERT : CRAIE, 0);
                }
                Dessin.ligne(g, cx + m, cy - 24, cx + m, yb + 6, 3.4F, OMBRE);
                Dessin.ligne(g, cx + m, cy - 24, cx + m, yb + 6, 1.6F, 0xFFFF9A30);
            }
            case TREMPER -> {
                tenailles(g, cx - 22, cy - 22 + 50 * enfonce);
                double t = (now % 1_000_000L) / 1000.0;
                g.fill(G + 3, Math.round(eau()), D - 3, B, 0x9C2C6E84);
                for (int i = 0; i < 31; i++) {
                    float a = G + 3 + i * 5, b = a + 5, v = 0.6F + 2.4F * vapeur;
                    Dessin.ligne(g, a, eau() + v * (float) Math.sin(t * 4 + i * 0.8), b, eau() + v * (float) Math.sin(t * 4 + (i + 1) * 0.8), 1.8F, 0xFFA8DCE8);
                }
                for (int i = 0; i < 26 * vapeur; i++) {
                    float k = (float) ((t * (0.8 + i % 5 * 0.17) + i * 0.37) % 1);
                    Dessin.anneau(g, cx - 38 + (i * 29) % 76, B - 4 - k * (B - 6 - eau()), 1.4F + i % 3 * 0.6F, 0.8F, 0xC0D8F4F8, 0);
                }
                jauge(g, xj, haut, h, vapeur, 0, 0.72F);
            }
            case BROSSER -> {
                for (float[] t : taches) {
                    if (t[2] <= 0) continue;
                    int a = (int) (215 * Math.min(1, t[2] * 1.3F)) << 24;
                    Dessin.disque(g, t[0], t[1], 6.5F, a | 0x1A1412);
                    Dessin.disque(g, t[0] + 4, t[1] + 2.5F, 4.4F, a | 0x261C18);
                    Dessin.disque(g, t[0] - 3.5F, t[1] + 3, 3.8F, a | 0x141010);
                }
                if (Math.abs(mx - cx) < 90 && Math.abs(my - cy) < 66) brosse(g, mx, my);
            }
        }
        for (int i = 0; i < grains.size(); i++) {
            float[] p = grains.get(i);
            float k = p[4] / p[5];
            int c = teintes.get(i), a = (int) ((c >>> 24) * Math.min(1, k * 1.6F)) << 24 | c & 0xFFFFFF;
            // la vapeur gonfle, les étincelles laissent un trait
            if (p[6] > 3) Dessin.disque(g, p[0], p[1], p[6] * (1.9F - k), a);
            else Dessin.ligne(g, p[0], p[1], p[0] - p[2] * 0.035F, p[1] - p[3] * 0.035F - 0.6F, p[6] * 1.3F, a);
        }
        titre(g);
    }

    /** La brosse métallique sous la souris. */
    private static void brosse(GuiGraphics g, float mx, float my) {
        for (int i = 0; i < 10; i++) Dessin.ligne(g, mx - 9 + i * 2, my - 1, mx - 10 + i * 2.2F, my + 5, 1.1F, i % 2 == 0 ? 0xFFC8CCD0 : 0xFF8A8E92);
        Dessin.ligne(g, mx - 11, my - 4, mx + 30, my - 10, 8.6F, 0xFF20140C);
        Dessin.ligne(g, mx - 10, my - 4.2F, mx + 29, my - 9.8F, 6, 0xFF9A6A3A);
        Dessin.ligne(g, mx - 10, my - 5.8F, mx + 29, my - 11.4F, 1.4F, 0xFFC8965C);
    }
}
