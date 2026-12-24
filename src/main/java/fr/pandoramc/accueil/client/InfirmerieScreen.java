package fr.pandoramc.accueil.client;

import java.io.IOException;

import org.joml.Matrix4f;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;

import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/** L'infirmerie dans le noir : la lampe torche suit la souris, et le Veilleur n'est visible que hors de la lumière. */
final class InfirmerieScreen extends AccueilScreen {
    private static final ResourceLocation LIEN = Accueil.id("accueil_lien");
    private static final float RAYON = 320, TITRE_L = 1348 / 2F, TITRE_H = 320 / 2F;
    /** Lumière de la lampe, du centre au bord : distance puis force. */
    private static final float[][] FAISCEAU = {{0, 1}, {0.3F, 1}, {0.5F, 0.78F}, {0.7F, 0.38F}, {0.85F, 0.12F}, {1, 0}};
    private static final int COTES = 48;

    private float lampeX = Float.NaN, lampeY, sourisX = Float.NaN, sourisY;
    private long bouge, avant;

    @Override
    void charger() throws IOException {
        photo("infirmerie_noir");
        photo("infirmerie_lum");
    }

    @Override
    void decor(GuiGraphics g, float mx, float my) {
        image(g, decorId("infirmerie_noir"), dx, dy, 1920 * e, 1080 * e, -1, false);
        viser(mx, my);
        float t = secondes(), c = t % 7;
        // la pile faiblit un instant toutes les 7 secondes
        float force = c < 0.35F && Mth.sin(c * 55) > 0 ? 0.35F : 1;
        faisceau(g, force);
        degrade(g, 0, vh - 190, vw, vh - 85, 0x00000406, 0x00000406, 0xEB000406, 0xEB000406, false);
        rect(g, 0, vh - 85, vw, 85, 0xEB000406);
    }

    /** La lampe suit la souris ; sans mouvement pendant 4 secondes, elle balaie la pièce toute seule. */
    private void viser(float mx, float my) {
        long ms = Util.getMillis();
        if (mx != sourisX || my != sourisY) {
            // la toute première position n'est pas un mouvement
            if (!Float.isNaN(sourisX)) bouge = ms;
            sourisX = mx;
            sourisY = my;
        }
        float t = secondes(), x = mx, y = my;
        if (bouge == 0 || ms - bouge > 4000) {
            x = dx + e * 1.2F * (380 + 170 * Mth.sin(t * 0.6F));
            y = dy + e * 1.2F * (560 + 36 * Mth.sin(t * 0.9F));
        }
        if (Float.isNaN(lampeX)) {
            lampeX = x;
            lampeY = y;
        }
        // elle glisse vers sa cible au lieu d'y sauter
        float a = 1 - (float) Math.exp(-Math.min(200, ms - avant) / (bouge != 0 && ms - bouge <= 4000 ? 45F : 450F));
        avant = ms;
        lampeX += (x - lampeX) * a;
        lampeY += (y - lampeY) * a;
    }

    private void faisceau(GuiGraphics g, float force) {
        g.flush();
        RenderSystem.setShaderTexture(0, decorId("infirmerie_lum"));
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        melange(false);
        Matrix4f m = g.pose().last().pose();
        BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (int r = 1; r < FAISCEAU.length; r++) {
            for (int i = 0; i < COTES; i++) {
                // dans ce sens, sinon la carte graphique croit voir le dos et ne dessine rien
                point(b, m, r - 1, i, force);
                point(b, m, r - 1, i + 1, force);
                point(b, m, r, i + 1, force);
                point(b, m, r, i, force);
            }
        }
        BufferUploader.drawWithShader(b.buildOrThrow());
    }

    private void point(BufferBuilder b, Matrix4f m, int rang, int cote, float force) {
        float a = cote * Mth.TWO_PI / COTES, r = RAYON * FAISCEAU[rang][0];
        float x = lampeX + r * Mth.cos(a), y = lampeY + r * Mth.sin(a);
        b.addVertex(m, x, y, 0).setUv((x - dx) / (1920 * e), (y - dy) / (1080 * e)).setColor(alpha(0xFFFFFF, FAISCEAU[rang][1] * force));
    }

    // --- Menu ----------------------------------------------------------------------------------

    @Override
    void page(GuiGraphics g) {
        dessin(g, "titre_infirmerie", 84, 60, TITRE_L, TITRE_H, -1, false);
        mentions(g, vw - 60, 72, true, 0xFF9DB6BC);
    }

    @Override
    void liens() {
        boolean discord = !Accueil.reglage("discord").isEmpty();
        String[] noms = discord ? new String[]{"Rejoindre le serveur", "Solo", "Options", "Discord", "Quitter"}
                : new String[]{"Rejoindre le serveur", "Solo", "Options", "Quitter"};
        Runnable[] actions = discord ? new Runnable[]{this::rejoindre, this::solo, this::options, this::discord, this::quitter}
                : new Runnable[]{this::rejoindre, this::solo, this::options, this::quitter};
        float total = 64 * (noms.length - 1);
        for (int i = 0; i < noms.length; i++) total += largeur(noms[i], LIEN, i == 0 ? 54 : 38);
        float x = (vw - total) / 2;
        for (int i = 0; i < noms.length; i++) {
            float taille = i == 0 ? 54 : 38, w = largeur(noms[i], LIEN, taille);
            int couleur = i == 0 ? 0xFFFFFFFF : 0xFFC6DDE2;
            // zone de clic plus large que le mot
            lien(noms[i], x - 16, vh - 100, w + 32, 66, actions[i], (g, l, choisi) -> {
                texte(g, l.nom, LIEN, taille, l.x + 16, l.y + 33, choisi ? 0xFF9CF0FF : couleur);
                if (choisi) rect(g, l.x + 16, l.y + 33 + taille * 0.5F, l.w - 32, 3, 0xFF9CF0FF);
            });
            x += w + 64;
        }
    }
}
