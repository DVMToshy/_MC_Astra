package fr.pandoramc.carte.client;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;

/** Ce qui est dessiné sous les noms et le joueur : la photo de Harlan, ou les zones explorées d'un monde normal. */
interface Fond {
    /** Partie du monde affichée : centre en blocs, {@code echelle} en pixels d'interface par bloc. */
    record Vue(double cx, double cz, double echelle, int largeur, int hauteur) {
        float x(double bloc) {
            return (float) ((bloc - cx) * echelle + largeur / 2.0);
        }

        float y(double bloc) {
            return (float) ((bloc - cz) * echelle + hauteur / 2.0);
        }

        double blocX(double x) {
            return (x - largeur / 2.0) / echelle + cx;
        }

        double blocZ(double y) {
            return (y - hauteur / 2.0) / echelle + cz;
        }
    }

    /** {@code pixels} : vrais pixels de l'écran par bloc. */
    void dessiner(GuiGraphics g, Vue vue, double pixels);

    /** L'écran se ferme. */
    void ranger();

    /** Dessine une texture sur un carré du monde. Les bords voisins tombent au même endroit : pas de fente entre deux images. */
    static void carre(GuiGraphics g, Vue vue, int texture, double x, double z, int cote) {
        float x0 = vue.x(x), y0 = vue.y(z), x1 = vue.x(x + cote), y1 = vue.y(z + cote);
        var m = g.pose().last().pose();
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderTexture(0, texture);
        // sinon le lissage va chercher la couleur du bord opposé
        GlStateManager._bindTexture(texture);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        b.addVertex(m, x0, y0, 0).setUv(0, 0);
        b.addVertex(m, x0, y1, 0).setUv(0, 1);
        b.addVertex(m, x1, y1, 0).setUv(1, 1);
        b.addVertex(m, x1, y0, 0).setUv(1, 0);
        BufferUploader.drawWithShader(b.buildOrThrow());
    }
}
