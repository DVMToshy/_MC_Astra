package fr.pandoramc.build

import groovy.transform.CompileStatic

import javax.imageio.ImageIO
import java.awt.image.BufferedImage

/**
 * Enlève les bords vides des textures d'un modèle : le jeu range toutes les textures des blocs et des objets dans une seule
 * image, gardée par la carte graphique, et plus de la moitié ne servait à aucune face.
 *
 * L'aspect ne change pas : on coupe seulement autour de ce que les faces utilisent, par carrés de 16 pixels
 * (pour que les versions réduites, vues de loin, restent les mêmes), et on décale les coordonnées des faces.
 */
@CompileStatic
class Recadrage {
    static final int PAS = 16

    /** Recadre sur place {@code textures} et les "uv" (0 à 16) des faces de {@code elements}. Les textures animées ne changent pas. */
    static void appliquer(List<Map> elements, List<byte[]> textures, List<Map> animations) {
        for (int t = 0; t < textures.size(); t++) {
            if (t < animations.size() && animations[t] != null) continue
            List<Map> faces = facesDe(elements, "#${t}".toString())
            if (faces.isEmpty()) continue
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(textures[t]))
            if (image == null) continue
            int w = image.width, h = image.height
            if (w % PAS != 0 || h % PAS != 0) continue
            double x1 = 16, y1 = 16, x2 = 0, y2 = 0
            for (Map f : faces) {
                List<Double> uv = uv(f)
                x1 = Math.min(x1, Math.min(uv[0], uv[2])); x2 = Math.max(x2, Math.max(uv[0], uv[2]))
                y1 = Math.min(y1, Math.min(uv[1], uv[3])); y2 = Math.max(y2, Math.max(uv[1], uv[3]))
            }
            int gauche = bas(x1 * w / 16), haut = bas(y1 * h / 16)
            int droite = Math.min(w, Math.max(gauche + PAS, haut16(x2 * w / 16))), fond = Math.min(h, Math.max(haut + PAS, haut16(y2 * h / 16)))
            if (gauche >= w) gauche = w - PAS
            if (haut >= h) haut = h - PAS
            int nw = droite - gauche, nh = fond - haut
            if (nw == w && nh == h) continue
            ByteArrayOutputStream png = new ByteArrayOutputStream()
            ImageIO.write(image.getSubimage(gauche, haut, nw, nh), 'png', png)
            textures[t] = png.toByteArray()
            for (Map f : faces) {
                List<Double> uv = uv(f)
                f.put('uv', [coin(uv[0], w, gauche, nw), coin(uv[1], h, haut, nh), coin(uv[2], w, gauche, nw), coin(uv[3], h, haut, nh)])
            }
        }
    }

    private static List<Map> facesDe(List<Map> elements, String nom) {
        List<Map> out = []
        for (Map e : elements) for (Object f : ((Map) e.get('faces')).values()) if (nom == ((Map) f).get('texture')) out.add((Map) f)
        return out
    }

    private static List<Double> uv(Map face) {
        List<Double> out = []
        for (Object v : (List) face.get('uv')) out.add(((Number) v).doubleValue())
        return out
    }

    private static int bas(double px) { ((int) Math.floor(px + 0.01d)).intdiv(PAS) * PAS }

    private static int haut16(double px) { ((int) Math.ceil(px - 0.01d) + PAS - 1).intdiv(PAS) * PAS }

    /** Même point de l'image, compté dans l'image recadrée. */
    private static double coin(double v, int taille, int debut, int neuf) {
        double c = (v * taille / 16 - debut) * 16 / neuf
        return Math.max(0d, Math.min(16d, Math.round(c * 1000000d) / 1000000d))
    }
}
