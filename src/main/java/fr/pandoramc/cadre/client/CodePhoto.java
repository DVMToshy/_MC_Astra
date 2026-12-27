package fr.pandoramc.cadre.client;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;

import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import com.mojang.blaze3d.platform.NativeImage;

import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;
import net.neoforged.neoforge.client.model.IQuadTransformer;

/**
 * Le code d'un coffre énigme, écrit au feutre noir ou rouge sur la photo d'un cadre. Les chiffres viennent de block/cadre/code.png
 * (11 colonnes : les chiffres et le tiret des codes coupés en deux ; 2 écritures en noir, 2 en rouge, les mêmes avec un liseré clair
 * pour les photos sombres, puis 2 à la craie).
 * L'endroit et la couleur dépendent de la photo et du code : là où ça se lit le mieux, et pareil chez tous les joueurs.
 */
final class CodePhoto {
    private static final int LARGEUR = 13, HAUTEUR = 17, PAS = 10, LISERE = 4, CRAIE = 8;
    /** Taille des chiffres sur les autres supports (les photos : 1). */
    private static final Map<String, Float> ECHELLES = Map.of("postit", 1.25F, "note", 1.2F, "ardoise", 1.9F, "graffiti", 2.2F);
    /** Place que prennent les 4 chiffres, en pixels de photo. */
    private static final int BLOC_L = 40, BLOC_H = 14;
    private static final int[][] ENCRES = {{26, 22, 24}, {178, 22, 20}, {233, 230, 220}};
    /** Contraste (somme des écarts rouge + vert + bleu) en dessous duquel on change d'encre ou on ajoute le liseré. */
    private static final int LISIBLE = 215;

    private record Image(int w, int h, int[] pixels) {}

    private record Place(int x, int y, int contraste) {}

    private static volatile Map<String, Image> images = Map.of();
    private static final Map<String, Place[]> PLACES = new ConcurrentHashMap<>();
    @Nullable
    private static volatile TextureAtlasSprite chiffres;

    private CodePhoto() {}

    static void charger(Map<String, TextureAtlasSprite> photos, TextureAtlasSprite feuille) {
        Map<String, Image> lues = new HashMap<>();
        photos.forEach((nom, sprite) -> {
            NativeImage n = sprite.contents().getOriginalImage();
            int w = sprite.contents().width(), h = sprite.contents().height();
            int[] p = new int[w * h];
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) p[y * w + x] = n.getPixelRGBA(x, y);
            lues.put(nom, new Image(w, h, p));
        });
        images = lues;
        PLACES.clear();
        chiffres = feuille;
    }

    /** Le meilleur endroit pour chaque encre : bien contrasté, et plutôt en haut ou en bas pour laisser voir le sujet. */
    private static Place[] places(Image im, String support) {
        Float echelle = ECHELLES.get(support);
        int l = Math.round(BLOC_L * (echelle == null ? 1 : echelle)), h = Math.round(BLOC_H * (echelle == null ? 1 : echelle));
        Place[] out = new Place[ENCRES.length];
        int[] ecarts = new int[((l + 2) / 3) * ((h + 2) / 3)];
        for (int e = 0; e < ENCRES.length; e++) {
            double max = Double.NEGATIVE_INFINITY;
            for (int y = 3; y < im.h - h - 2; y++) for (int x = 3; x < im.w - l - 2; x += 2) {
                int n = 0;
                for (int b = y; b < y + h; b += 3) for (int a = x; a < x + l; a += 3) {
                    int p = im.pixels[b * im.w + a];   // ABGR
                    ecarts[n++] = echelle != null && p >>> 24 < 128 ? 0 : Math.abs((p & 255) - ENCRES[e][0]) + Math.abs((p >> 8 & 255) - ENCRES[e][1]) + Math.abs((p >> 16 & 255) - ENCRES[e][2]);
                }
                Arrays.sort(ecarts, 0, n);
                // Sur un post-it ou une note, plutôt au milieu : c'est la place laissée vide.
                double dy = Math.abs(y + h / 2.0 - im.h / 2.0) / im.h, dx = Math.abs(x + l / 2.0 - im.w / 2.0) / im.w;
                double note = ecarts[n / 8] + ecarts[n / 2] * 0.3 + (echelle == null ? dy * 90 : -90 * (dx + dy));
                if (note > max) {
                    max = note;
                    out[e] = new Place(x, y, ecarts[n / 8]);
                }
            }
            if (out[e] == null) out[e] = new Place(Math.max(0, (im.w - l) / 2), Math.max(0, (im.h - h) / 2), 0);
        }
        return out;
    }

    /**
     * Ajoute les chiffres juste devant la photo.
     *
     * @param face   la face de la photo, déjà à sa place dans le bloc
     * @param sprite l'image d'exemple de cette face (pour savoir quel sommet est quel coin de la photo)
     */
    static void ecrire(List<BakedQuad> out, BakedQuad face, TextureAtlasSprite sprite, Direction cote, String photo, String code) {
        TextureAtlasSprite feuille = chiffres;
        Image im = images.get(photo);
        if (feuille == null || im == null || !code.matches("[0-9_]{4}")) return;
        int[] v = face.getVertices();
        float mu = (sprite.getU0() + sprite.getU1()) / 2, mv = (sprite.getV0() + sprite.getV1()) / 2;
        Vector3f coin = null, droite = null, bas = null;
        boolean[] aDroite = new boolean[4], enBas = new boolean[4];
        for (int i = 0; i < 4; i++) {
            int k = i * IQuadTransformer.STRIDE;
            aDroite[i] = Float.intBitsToFloat(v[k + IQuadTransformer.UV0]) > mu;
            enBas[i] = Float.intBitsToFloat(v[k + IQuadTransformer.UV0 + 1]) > mv;
            Vector3f p = new Vector3f(Float.intBitsToFloat(v[k]), Float.intBitsToFloat(v[k + 1]), Float.intBitsToFloat(v[k + 2]));
            if (!aDroite[i] && !enBas[i]) coin = p;
            else if (aDroite[i] && !enBas[i]) droite = p;
            else if (!aDroite[i]) bas = p;
        }
        if (coin == null || droite == null || bas == null) return;
        droite.sub(coin).div(im.w);   // un pixel de photo vers la droite, vers le bas, puis un peu vers le joueur
        bas.sub(coin).div(im.h);
        Vector3f devant = new Vector3f(bas).cross(droite).normalize(0.004F);

        Random r = new Random(code.hashCode() * 31L + photo.hashCode());
        String support = photo.substring(0, photo.indexOf('/'));
        float echelle = ECHELLES.getOrDefault(support, 1F);
        Place[] places = PLACES.computeIfAbsent(photo, n -> places(im, support));
        boolean craie = support.equals("ardoise");
        int encre = craie ? 2 : r.nextInt(2);
        if (!craie && places[encre].contraste < LISIBLE && places[1 - encre].contraste > places[encre].contraste) encre = 1 - encre;
        Place ici = places[encre];
        int ligne = (craie ? CRAIE : encre * 2 + (ici.contraste < LISIBLE ? LISERE : 0)) + r.nextInt(2);
        double penche = Math.toRadians(r.nextDouble() * 10 - 5), cos = Math.cos(penche), sin = Math.sin(penche);
        double cx = ici.x + BLOC_L * echelle / 2.0, cy = ici.y + BLOC_H * echelle / 2.0;
        float feuilleL = feuille.contents().width(), feuilleH = feuille.contents().height();
        for (int c = 0; c < 4; c++) {
            int chiffre = code.charAt(c) == '_' ? 10 : code.charAt(c) - '0';
            double x0 = ici.x + (c * PAS - 2) * echelle, y0 = ici.y + (r.nextInt(3) - 2.5) * echelle;
            int[] q = v.clone();
            for (int i = 0; i < 4; i++) {
                double x = x0 + (aDroite[i] ? LARGEUR * echelle : 0) - cx, y = y0 + (enBas[i] ? HAUTEUR * echelle : 0) - cy;
                float px = (float) (cx + x * cos - y * sin), py = (float) (cy + x * sin + y * cos);
                int k = i * IQuadTransformer.STRIDE;
                q[k] = Float.floatToRawIntBits(coin.x + droite.x * px + bas.x * py + devant.x);
                q[k + 1] = Float.floatToRawIntBits(coin.y + droite.y * px + bas.y * py + devant.y);
                q[k + 2] = Float.floatToRawIntBits(coin.z + droite.z * px + bas.z * py + devant.z);
                // Un cheveu à l'intérieur de la case, pour ne pas prendre le chiffre voisin.
                q[k + IQuadTransformer.UV0] = Float.floatToRawIntBits(feuille.getU((chiffre + (aDroite[i] ? 0.995F : 0.005F)) * LARGEUR / feuilleL));
                q[k + IQuadTransformer.UV0 + 1] = Float.floatToRawIntBits(feuille.getV((ligne + (enBas[i] ? 0.995F : 0.005F)) * HAUTEUR / feuilleH));
            }
            out.add(new BakedQuad(q, face.getTintIndex(), cote, feuille, face.isShade(), face.hasAmbientOcclusion()));
        }
    }
}
