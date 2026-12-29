package fr.pandoramc.carte.client;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import org.lwjgl.opengl.GL11;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.logging.LogUtils;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.accueil.client.Photo;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/**
 * Harlan vu du ciel, dessiné d'avance à partir des vrais blocs : une image de l'ensemble (1 point pour 8 blocs), puis des
 * tuiles (1 point pour 2 blocs) chargées seulement là où on regarde de près.
 */
final class FondHarlan implements Fond {
    private static final int TUILE = 1024;
    /** Nombre de tuiles gardées en mémoire (1 Mo chacune), et envoyées à la carte graphique par image. */
    private static final int GARDEES = 90, ENVOIS = 3;

    /** Dossier des images et des noms de lieux. */
    final String dossier;
    /** Taille du monde dessiné, en blocs. */
    final int cote, bord;
    private final boolean detaillee;
    private final Map<Integer, Tuile> tuiles = new HashMap<>();
    private long image;

    private static final class Tuile {
        CompletableFuture<Photo.Pixels> lecture;
        Photo photo;
        long vue;
    }

    /** {@code ancienne} : la première carte, plus petite, gardée en une seule image pour les mondes déjà créés. */
    FondHarlan(boolean ancienne) {
        dossier = ancienne ? "carte/harlan1/" : "carte/harlan/";
        cote = ancienne ? 12_288 : 14_336;
        bord = cote / 2;
        detaillee = !ancienne;
    }

    @Override
    public void dessiner(GuiGraphics g, Vue vue, double pixels) {
        image++;
        int[] envois = {ENVOIS};
        Photo ensemble = photo(-1, "ensemble", envois);
        if (ensemble != null) Fond.carre(g, vue, ensemble.getId(), -bord, -bord, cote);
        if (detaillee && pixels > 0.19) {
            int i0 = tuile(vue.blocX(0)), i1 = tuile(vue.blocX(vue.largeur())), j0 = tuile(vue.blocZ(0)), j1 = tuile(vue.blocZ(vue.hauteur()));
            for (int j = j0; j <= j1; j++) {
                for (int i = i0; i <= i1; i++) {
                    Photo p = photo(j * (cote / TUILE) + i, i + "_" + j, envois);
                    if (p == null) continue;
                    // de très près, des pixels nets plutôt que du flou
                    GlStateManager._bindTexture(p.getId());
                    GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, pixels > 1.5 ? GL11.GL_NEAREST : GL11.GL_LINEAR);
                    Fond.carre(g, vue, p.getId(), i * TUILE - bord, j * TUILE - bord, TUILE);
                }
            }
        }
        if (tuiles.size() > GARDEES) {
            tuiles.values().removeIf(t -> {
                if (image - t.vue < 60) return false;
                liberer(t);
                return true;
            });
        }
    }

    private int tuile(double bloc) {
        return Math.clamp((int) Math.floor((bloc + bord) / TUILE), 0, cote / TUILE - 1);
    }

    /** L'image si elle est prête ; sinon null, et elle arrive un peu plus tard. */
    private Photo photo(int cle, String nom, int[] envois) {
        Tuile t = tuiles.computeIfAbsent(cle, c -> new Tuile());
        t.vue = image;
        if (t.photo != null) return t.photo;
        if (t.lecture == null) {
            ResourceLocation fichier = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, dossier + nom + ".jpg");
            t.lecture = CompletableFuture.supplyAsync(() -> {
                try (var in = Minecraft.getInstance().getResourceManager().open(fichier)) {
                    return Photo.decoder(in.readAllBytes());
                } catch (Exception e) {
                    LogUtils.getLogger().warn("Image de carte illisible : {}", fichier, e);
                    return null;
                }
            }, Util.backgroundExecutor());
        } else if (t.lecture.isDone() && envois[0] > 0) {
            Photo.Pixels pixels = t.lecture.join();
            if (pixels == null) return null;
            envois[0]--;
            t.photo = new Photo(pixels);
            pixels.close();
        }
        return t.photo;
    }

    private static void liberer(Tuile t) {
        if (t.photo != null) t.photo.releaseId();
        else if (t.lecture != null) t.lecture.thenAccept(p -> {
            if (p != null) p.close();
        });
    }

    @Override
    public void ranger() {
        tuiles.values().forEach(FondHarlan::liberer);
        tuiles.clear();
    }
}
