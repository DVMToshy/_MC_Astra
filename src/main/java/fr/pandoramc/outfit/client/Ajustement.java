package fr.pandoramc.outfit.client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import fr.pandoramc.inventory.EquipSync;
import fr.pandoramc.outfit.OutfitAccessoryItem;
import fr.pandoramc.outfit.OutfitItem;
import fr.pandoramc.outfit.Outfits;
import fr.pandoramc.outfit.Outfits.Bone;
import fr.pandoramc.outfit.client.OutfitModels.Mesh;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

/**
 * Pose les accessoires par-dessus les vêtements : un gilet porté sur un gros manteau est écarté du corps
 * de ce qu'il faut pour ne pas rentrer dedans. On compare l'épaisseur des pièces vue de face, de dos,
 * des deux côtés (et du dessus pour la tête). Le calcul n'est refait que quand la tenue change.
 */
public final class Ajustement {
    /** Précision (cases par pixel) et taille de la grille : x de -16 à 16, y de -18 à 26, en pixels du modèle. */
    private static final int R = 4, NU = 128, NV = 176;
    private static final int FACE = 23;
    private static final float VIDE = -99f;
    /** Écartement maximal, en pixels ; sur les flancs du torse il y a les bras, donc beaucoup moins. */
    private static final float MAX = 2.6f, MAX_FLANC = 0.4f;
    /** Côtés : avant, arrière, x+, x-, dessus. Pour chacun : axe horizontal, axe vertical, axe de profondeur, sens. */
    private static final int[][] COTES = {{0, 1, 2, -1}, {0, 1, 2, 1}, {2, 1, 0, 1}, {2, 1, 0, -1}, {0, 2, 1, -1}};
    /** Ordre d'habillage : ce qui est mis en dernier passe par-dessus. */
    private static final List<String> ORDRE = List.of("cagoule", "head", "gilet", "collier", "sac", "montre");
    private static final Map<String, List<String>> DESSOUS = Map.of(
            "cagoule", List.of(), "head", List.of("cagoule"), "gilet", List.of("chest", "legs", "feet"),
            "collier", List.of("chest", "legs", "gilet"), "sac", List.of("chest", "legs", "feet", "gilet"),
            "montre", List.of("chest", "gilet"));

    /** Une pièce portée ; type = case d'équipement, ou head, chest, legs, feet pour un vêtement. */
    record Porte(String type, Mesh mesh) {}

    private record Cache(List<Porte> porte, List<Mesh> resultat, Epaisseur epaisseur) {}

    /** Ce que la tenue ajoute au corps, en pixels, là où se rangent les armes : dans le dos, et sur chaque hanche. */
    public record Epaisseur(float dos, float droite, float gauche) {
        static final Epaisseur NUE = new Epaisseur(0, 0, 0);
    }

    private static final Map<LivingEntity, Cache> CACHE = new WeakHashMap<>();
    private static final Map<Mesh, Map<Bone, float[][]>> GRILLES = new IdentityHashMap<>();

    private Ajustement() {}

    static void vider() {
        CACHE.clear();
        GRILLES.clear();
    }

    /** Tout ce que porte l'entité, dans l'ordre du dessin, déjà ajusté. */
    static List<Mesh> tenue(LivingEntity entity) {
        return cache(entity).resultat;
    }

    public static Epaisseur epaisseur(LivingEntity entity) {
        return cache(entity).epaisseur;
    }

    private static Cache cache(LivingEntity entity) {
        List<Porte> porte = new ArrayList<>(9);
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.FEET, EquipmentSlot.LEGS, EquipmentSlot.CHEST, EquipmentSlot.HEAD}) {
            if (entity.getItemBySlot(slot).getItem() instanceof OutfitItem item && item.piece().slot() == slot) ajoute(porte, slot.getName(), item.piece());
        }
        List<ItemStack> equipment = EquipSync.CLIENT.get(entity.getId());
        if (equipment != null) for (ItemStack stack : equipment) {
            if (stack.getItem() instanceof OutfitAccessoryItem item) ajoute(porte, item.piece().equipement(), item.piece());
        }
        Cache cache = CACHE.get(entity);
        if (cache == null || !pareil(cache.porte, porte)) {
            List<Mesh> resultat = habille(porte);
            cache = new Cache(porte, resultat, mesure(resultat));
            CACHE.put(entity, cache);
        }
        return cache;
    }

    private static Epaisseur mesure(List<Mesh> tenue) {
        float dos = 0, droite = 0, gauche = 0;
        for (Mesh mesh : tenue) for (Map.Entry<Bone, float[][]> e : grille(mesh).entrySet()) {
            Bone bone = e.getKey();
            if (bone == Bone.BODY) dos = Math.max(dos, relief(e.getValue()[1], -4, 4, 0, 12, 2));
            if (bone == Bone.BODY || bone == Bone.LEFT_LEG) gauche = Math.max(gauche, relief(e.getValue()[2], -2, 2, 11, 17, 4));
            if (bone == Bone.BODY || bone == Bone.RIGHT_LEG) droite = Math.max(droite, relief(e.getValue()[3], -2, 2, 11, 17, 4));
        }
        return dos + droite + gauche == 0 ? Epaisseur.NUE : new Epaisseur(dos, droite, gauche);
    }

    /** Hauteur d'une pièce au-dessus du corps dans un rectangle, sans compter les quelques points les plus hauts. */
    private static float relief(float[] g, float u0, float u1, float v0, float v1, float corps) {
        float[] haut = new float[NU * NV];
        int n = 0;
        for (int v = (int) ((v0 + 18) * R); v < (v1 + 18) * R; v++) for (int u = (int) ((u0 + 16) * R); u < (u1 + 16) * R; u++) {
            if (g[v * NU + u] > corps) haut[n++] = g[v * NU + u] - corps;
        }
        if (n == 0) return 0;
        Arrays.sort(haut, 0, n);
        return haut[Math.min(n - 1, (int) (n * 0.95f))];
    }

    private static void ajoute(List<Porte> porte, String type, Outfits.Piece piece) {
        Mesh mesh = OutfitModels.mesh(piece);
        if (mesh != null) porte.add(new Porte(type, mesh));
    }

    private static boolean pareil(List<Porte> a, List<Porte> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) if (a.get(i).mesh != b.get(i).mesh) return false;
        return true;
    }

    private static List<Mesh> habille(List<Porte> porte) {
        Map<Porte, Map<Bone, float[]>> poussees = new IdentityHashMap<>();
        for (String type : ORDRE) for (Porte p : porte) {
            if (!p.type.equals(type)) continue;
            List<Porte> sous = porte.stream().filter(o -> DESSOUS.get(type).contains(o.type)).toList();
            if (type.equals("head")) poussees.put(p, coiffe(p, sous, poussee(p, sous, poussees)));
            else if (!sous.isEmpty()) poussees.put(p, poussee(p, sous, poussees));
        }
        return porte.stream().map(p -> deplace(p.mesh, poussees.get(p))).toList();
    }

    /** De combien écarter chaque partie de l'accessoire, pour chacun des 5 côtés. */
    private static Map<Bone, float[]> poussee(Porte p, List<Porte> sous, Map<Porte, Map<Bone, float[]>> poussees) {
        Map<Bone, float[]> out = new EnumMap<>(Bone.class);
        grille(p.mesh).forEach((bone, g) -> {
            float[] d = new float[5];
            for (int c = 0; c < 5; c++) {
                if (g[c] == null || !utile(bone, c)) continue;
                boolean flanc = bone == Bone.BODY && (c == 2 || c == 3);
                List<float[]> dessous = new ArrayList<>();
                List<Float> deja = new ArrayList<>();
                for (Porte s : sous) for (Map.Entry<Bone, float[][]> e : grille(s.mesh).entrySet()) {
                    if (e.getValue()[c] == null || !compare(bone, e.getKey(), flanc)) continue;
                    dessous.add(e.getValue()[c]);
                    Map<Bone, float[]> q = poussees.get(s);
                    deja.add(q == null ? 0f : q.get(e.getKey())[c]);
                }
                if (dessous.isEmpty()) continue;
                float surface = surface(bone, c) - 0.05f;
                float[] manque = new float[NU * NV];
                int n = 0, caches = 0;
                for (int i = 0; i < NU * NV; i++) {
                    float a = g[c][i];
                    if (a <= surface || flanc && sousLeBras(i)) continue;
                    float m = VIDE;
                    for (int k = 0; k < dessous.size(); k++) {
                        float b = dessous.get(k)[i];
                        if (b > -50) m = Math.max(m, b + deja.get(k) - a);
                    }
                    manque[n++] = m;
                    if (m > 0.02f) caches++;
                }
                if (n == 0 || caches <= 0.02f * n) continue;
                // On laisse de côté les 4 % les plus hauts (un bouton, un coin de col) pour ne pas écarter tout l'accessoire à cause d'eux.
                Arrays.sort(manque, 0, n);
                float max = flanc && !p.type.equals("sac") ? MAX_FLANC : MAX;
                d[c] = Math.clamp(manque[Math.min(n - 1, (int) (n * 0.96f))] + 0.06f, 0f, max);
            }
            out.put(bone, d);
        });
        return out;
    }

    /**
     * Les chapeaux sont ronds et la tête est carrée : sans ça, les coins du crâne (ou d'une cagoule intégrale)
     * dépassent. Ici on compte donc le moindre coin, sauf si la coiffe est ouverte exprès (bandeau, visière).
     */
    private static Map<Bone, float[]> coiffe(Porte p, List<Porte> sous, Map<Bone, float[]> poussees) {
        float[][] g = grille(p.mesh).get(Bone.HEAD);
        float[] d = poussees.get(Bone.HEAD);
        if (g == null || d == null) return poussees;
        for (int c = 0; c < 5; c++) {
            float surface = surface(Bone.HEAD, c), max = 0;
            float[] cagoule = null;
            for (Porte s : sous) if (integrale(s.mesh)) cagoule = grille(s.mesh).get(Bone.HEAD)[c];
            int n = 0, peau = 0;
            for (int i = 0; i < NU * NV; i++) {
                float a = g[c][i];
                if (a <= surface - 1.2f) continue;
                n++;
                float u = (i % NU + 0.5f) / R - 16, v = (i / NU + 0.5f) / R - (c == 4 ? 16 : 18);
                boolean tete = Math.abs(u) < 4 && (c == 4 ? Math.abs(v) < 4 : v > -8 && v < 0);
                float b = Math.max(tete ? surface : VIDE, cagoule == null ? VIDE : cagoule[i]);
                if (b - a <= 0.02f) continue;
                peau++;
                max = Math.max(max, b - a);
            }
            if (peau > 0 && peau < 0.12f * n) d[c] = Math.max(d[c], Math.min(max + 0.05f, 0.9f));
        }
        return poussees;
    }

    /** Une cagoule qui couvre aussi le dessus du crâne. */
    private static boolean integrale(Mesh mesh) {
        float[][] g = grille(mesh).get(Bone.HEAD);
        if (g == null) return false;
        int n = 0;
        for (float a : g[4]) if (a > 7.9f) n++;
        return n > 0.6f * 64 * R * R;
    }

    private static boolean utile(Bone bone, int c) {
        return switch (c) {
            case 2 -> bone != Bone.RIGHT_ARM && bone != Bone.RIGHT_LEG;
            case 3 -> bone != Bone.LEFT_ARM && bone != Bone.LEFT_LEG;
            case 4 -> bone == Bone.HEAD;
            default -> true;
        };
    }

    private static boolean compare(Bone accessoire, Bone vetement, boolean flanc) {
        if ((accessoire == Bone.HEAD) != (vetement == Bone.HEAD)) return false;
        boolean bras = vetement == Bone.RIGHT_ARM || vetement == Bone.LEFT_ARM;
        return !bras || !flanc && accessoire != Bone.RIGHT_LEG && accessoire != Bone.LEFT_LEG;
    }

    private static boolean sousLeBras(int i) {
        float z = (i % NU + 0.5f) / R - 16, y = (i / NU + 0.5f) / R - 18;
        return y > 0 && y < 12 && Math.abs(z) < 2.5f;
    }

    // ------------------------------------------------------------------ géométrie

    private static float[] pivot(Bone bone) {
        return OutfitModels.PIVOTS.get(bone);
    }

    /** Centre d'une partie du corps par rapport à son pivot, et demi-taille, dans l'ordre x, y, z. */
    private static float[] centre(Bone bone) {
        return switch (bone) {
            case HEAD -> new float[]{0, -4, 0};
            case BODY, RIGHT_LEG, LEFT_LEG -> new float[]{0, 6, 0};
            case RIGHT_ARM -> new float[]{-1, 4, 0};
            case LEFT_ARM -> new float[]{1, 4, 0};
        };
    }

    private static float[] demi(Bone bone) {
        return switch (bone) {
            case HEAD -> new float[]{4, 4, 4};
            case BODY -> new float[]{4, 6, 2};
            default -> new float[]{2, 6, 2};
        };
    }

    private static float surface(Bone bone, int c) {
        int axe = COTES[c][2];
        return (centre(bone)[axe] + pivot(bone)[axe]) * COTES[c][3] + demi(bone)[axe];
    }

    /** Relief de chaque partie d'une pièce, vu de chaque côté (distance la plus grande dans chaque case). */
    private static Map<Bone, float[][]> grille(Mesh mesh) {
        Map<Bone, float[][]> deja = GRILLES.get(mesh);
        if (deja != null) return deja;
        if (GRILLES.size() > 150) GRILLES.clear();
        Map<Bone, float[][]> out = new EnumMap<>(Bone.class);
        for (Map<Bone, float[]> parTexture : mesh.faces()) parTexture.forEach((bone, d) -> {
            float[][] g = out.computeIfAbsent(bone, b -> {
                float[][] vide = new float[5][];
                for (int c = 0; c < 5; c++) {
                    if (c == 4 && b != Bone.HEAD) continue;
                    vide[c] = new float[NU * NV];
                    Arrays.fill(vide[c], VIDE);
                }
                return vide;
            });
            float[] pv = pivot(bone);
            float[][] p = new float[4][3];
            for (int i = 0; i + FACE <= d.length; i += FACE) {
                for (int v = 0; v < 4; v++) for (int k = 0; k < 3; k++) p[v][k] = d[i + v * 5 + k] + pv[k];
                for (int c = 0; c < 5; c++) {
                    if (g[c] == null) continue;
                    triangle(g[c], COTES[c], p[0], p[1], p[2]);
                    triangle(g[c], COTES[c], p[0], p[2], p[3]);
                }
            }
        });
        GRILLES.put(mesh, out);
        return out;
    }

    private static void triangle(float[] g, int[] cote, float[] a, float[] b, float[] c) {
        int u = cote[0], v = cote[1], w = cote[2];
        float haut = v == 1 ? 18 : 16;
        float ax = (a[u] + 16) * R, bx = (b[u] + 16) * R, cx = (c[u] + 16) * R;
        float ay = (a[v] + haut) * R, by = (b[v] + haut) * R, cy = (c[v] + haut) * R;
        float aire = (by - cy) * (ax - cx) + (cx - bx) * (ay - cy);
        if (Math.abs(aire) < 1e-6f) return;
        int x0 = Math.max(0, (int) Math.min(ax, Math.min(bx, cx))), x1 = Math.min(NU - 1, (int) Math.max(ax, Math.max(bx, cx)));
        int y0 = Math.max(0, (int) Math.min(ay, Math.min(by, cy))), y1 = Math.min(NV - 1, (int) Math.max(ay, Math.max(by, cy)));
        for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) {
            float px = x + 0.5f - cx, py = y + 0.5f - cy;
            float k0 = ((by - cy) * px + (cx - bx) * py) / aire, k1 = ((cy - ay) * px + (ax - cx) * py) / aire, k2 = 1 - k0 - k1;
            if (k0 < -1e-5f || k1 < -1e-5f || k2 < -1e-5f) continue;
            float z = (k0 * a[w] + k1 * b[w] + k2 * c[w]) * cote[3];
            int i = y * NU + x;
            if (z > g[i]) g[i] = z;
        }
    }

    /** Copie de la pièce avec ses sommets écartés. Le déplacement grandit du centre à la surface du corps, puis reste le même : les formes ne sont pas étirées. */
    private static Mesh deplace(Mesh mesh, Map<Bone, float[]> poussees) {
        if (poussees == null || poussees.values().stream().allMatch(d -> d[0] + d[1] + d[2] + d[3] + d[4] == 0)) return mesh;
        List<Map<Bone, float[]>> faces = new ArrayList<>();
        for (Map<Bone, float[]> parTexture : mesh.faces()) {
            Map<Bone, float[]> out = new EnumMap<>(Bone.class);
            parTexture.forEach((bone, d) -> {
                float[] n = d.clone(), c = centre(bone), h = demi(bone), p = poussees.get(bone);
                for (int i = 0; i + FACE <= n.length; i += FACE) for (int v = 0; v < 4; v++) {
                    int o = i + v * 5;
                    n[o] += decale(n[o] - c[0], h[0], p[2], p[3]);
                    n[o + 2] += decale(n[o + 2] - c[2], h[2], p[1], p[0]);
                    if (n[o + 1] < c[1]) n[o + 1] += decale(n[o + 1] - c[1], h[1], 0, p[4]);
                }
                out.put(bone, n);
            });
            faces.add(out);
        }
        return new Mesh(mesh.textures(), faces, mesh.bounds());
    }

    private static float decale(float ecart, float demi, float plus, float moins) {
        float k = Math.min(1f, Math.abs(ecart) / demi);
        return ecart > 0 ? plus * k : -moins * k;
    }
}
