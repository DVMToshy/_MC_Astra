package fr.pandoramc.accueil.client;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;

import com.mojang.logging.LogUtils;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;

/**
 * Film en boucle posé sur une {@link Photo}, qui est sa première image. Chaque image suivante ne contient que les
 * carreaux de 16 pixels qui ont changé, rangés dans un petit JPEG. Un fil à part les décode un peu en avance.
 *
 * <p>Fichier : images par seconde, nombre d'images, puis pour chacune le nombre de carreaux, leurs numéros (deux octets
 * chacun, de gauche à droite puis de haut en bas), la taille du JPEG et le JPEG. La première image du fichier ramène de
 * la fin au début.
 */
final class Film implements AutoCloseable {
    private static final int CARREAU = 16, PAR_LIGNE = 64;

    private record Pas(int[] carreaux, Photo.Pixels image) {
        void fermer() {
            if (image != null) image.close();
        }
    }

    private final Photo photo;
    private final ResourceLocation fichier;
    private final BlockingQueue<Pas> suite = new ArrayBlockingQueue<>(4);
    private final Thread fil;
    private volatile boolean ferme;
    private volatile float parSeconde = 15;
    private double prochain = -1;

    Film(Photo photo, ResourceLocation fichier) {
        this.photo = photo;
        this.fichier = fichier;
        fil = new Thread(this::decoder, "PandoraMC accueil");
        fil.setDaemon(true);
        fil.start();
    }

    /** Montre les images dont l'heure est venue. */
    void avancer() {
        double ms = Util.getMillis(), duree = 1000 / parSeconde;
        // au départ, ou après une longue pause du jeu, on reprend d'ici au lieu de rattraper
        if (prochain < 0 || ms - prochain > 1000) prochain = ms;
        while (prochain <= ms) {
            Pas pas = suite.poll();
            if (pas == null) return;
            poser(pas);
            prochain += duree;
        }
    }

    private void poser(Pas pas) {
        if (pas.image != null) {
            photo.bind();
            int colonnes = photo.largeur / CARREAU;
            int[] c = pas.carreaux;
            for (int i = 0, n; i < c.length; i += n) {
                // les carreaux voisins partent d'un coup
                n = 1;
                while (i + n < c.length && c[i + n] == c[i] + n && c[i + n] % colonnes != 0 && (i + n) % PAR_LIGNE != 0) n++;
                int y = c[i] / colonnes * CARREAU;
                pas.image.envoyer(c[i] % colonnes * CARREAU, y, i % PAR_LIGNE * CARREAU, i / PAR_LIGNE * CARREAU,
                        n * CARREAU, Math.min(CARREAU, photo.hauteur - y));
            }
        }
        pas.fermer();
    }

    private void decoder() {
        try {
            for (boolean debut = true; !ferme; debut = false) {
                try (DataInputStream in = new DataInputStream(new BufferedInputStream(Minecraft.getInstance().getResourceManager().open(fichier), 1 << 16))) {
                    parSeconde = in.readUnsignedByte();
                    int images = in.readUnsignedShort();
                    for (int k = 0; k < images && !ferme; k++) {
                        int[] carreaux = new int[in.readUnsignedShort()];
                        for (int i = 0; i < carreaux.length; i++) carreaux[i] = in.readUnsignedShort();
                        byte[] jpeg = in.readNBytes(in.readInt());
                        if (debut && k == 0) continue;
                        Pas pas = new Pas(carreaux, carreaux.length == 0 ? null : Photo.decoder(jpeg));
                        try {
                            suite.put(pas);
                        } catch (InterruptedException e) {
                            pas.fermer();
                            return;
                        }
                    }
                }
            }
        } catch (IOException e) {
            // l'écran reste utilisable, il ne bouge simplement plus
            if (!ferme) LogUtils.getLogger().warn("Film de l'écran d'accueil illisible", e);
        } finally {
            if (ferme) vider();
        }
    }

    private void vider() {
        for (Pas p; (p = suite.poll()) != null;) p.fermer();
    }

    @Override
    public void close() {
        ferme = true;
        fil.interrupt();
        vider();
    }
}
