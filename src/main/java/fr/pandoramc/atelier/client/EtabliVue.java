package fr.pandoramc.atelier.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import fr.pandoramc.atelier.Atelier.Dossier;
import fr.pandoramc.atelier.Etapes;
import net.minecraft.Util;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;

/** Le travail par étapes vu par les autres : les gestes des bras et l'outil dans la main, différents à chaque étape ({@link Etapes}). */
final class EtabliVue {
    private EtabliVue() {
    }

    private static float temps() {
        return (Util.getMillis() % 1_000_000L) / 1000F;
    }

    private static float doux(float t) {
        t = Mth.clamp(t, 0F, 1F);
        return t * t * (3F - 2F * t);
    }

    static String etape(Dossier d, int coups) {
        return Etapes.de(d).get(Etapes.rang(d, coups)).icone();
    }

    /** Le marteau, de la table (0) à levé (1). */
    private static float marteau(float t) {
        float p = t % 0.8F / 0.8F;
        return p < 0.65F ? doux(p / 0.65F) : 1 - doux((p - 0.65F) / 0.14F);
    }

    /** Bras droit (x, y, z), bras gauche (x, y), tête (x, y), en degrés. */
    static float[] pose(String etape) {
        float t = temps(), s = Mth.sin(t * 2);
        return switch (etape) {
            case "tracer" -> new float[] {62 + 2 * Mth.sin(t * 3), 14 + 14 * Mth.sin(t * 1.1F), 0, 60, 26, 42, 8 * Mth.sin(t * 1.1F)};
            case "scier" -> new float[] {56 + 17 * Mth.sin(t * 8), 4, 0, 56, 26, 38, -6};
            case "raboter" -> {
                // pousse d'un coup, revient doucement
                float p = t % 1.5F / 1.5F, k = p < 0.55F ? doux(p / 0.55F) : 1 - doux((p - 0.55F) / 0.45F);
                yield new float[] {50 + 32 * k, 14, 0, 52 + 30 * k, 16, 36, 0};
            }
            case "clouer" -> new float[] {60 + 50 * marteau(t), 12, 0, 60, 26, 40, 0};
            case "vernir" -> new float[] {62 + 8 * Mth.sin(t * 4), 16 + 13 * Mth.sin(t * 2), 0, 58, 24, 40, 3 * s};
            case "couper" -> new float[] {62 + 3 * Mth.sin(t * 9), 24 - 22 * doux(t % 3 / 3), 0, 60, 24, 42, 10 * Mth.cos(t)};
            case "epingler" -> {
                float k = doux(0.5F + 0.7F * Mth.sin(t * 2.4F));
                yield new float[] {58 + 14 * k, 14 + 16 * k, 0, 60, 24, 44, 0};
            }
            case "piquer" -> new float[] {64 + 3 * Mth.sin(t * 5), 12 + 6 * Mth.sin(t * 1.6F), 0, 64 + 3 * Mth.sin(t * 5 + 1), 12 - 6 * Mth.sin(t * 1.6F), 44, 3 * s};
            case "coudre" -> {
                float k = doux(0.5F + 0.5F * Mth.sin(t * 3));
                yield new float[] {58 + 34 * k, 20 - 14 * k, 0, 60, 26, 44, 0};
            }
            case "repasser" -> new float[] {58 + 9 * Mth.sin(t * 2.2F), 10 + 18 * Mth.sin(t * 1.4F), 0, 54, 30, 38, 6 * Mth.sin(t * 1.4F)};
            default -> new float[] {60, 18, 0, 60, 20, 36, 0};
        };
    }

    /** {@code ps} dans la main droite, pouce vers le haut : +y vers les doigts tendus, +z vers le sol, en pixels / 16. */
    static void dansLaMain(PoseStack ps, MultiBufferSource buffers, int light, String etape) {
        switch (etape) {
            case "tracer" -> tenu(ps, buffers, light, Modeles.CRAYON, 0.55F, 6, 42, 0);
            case "vernir" -> tenu(ps, buffers, light, Modeles.PINCEAU, 0.6F, 7.5F, 34, 0);
            case "epingler" -> tenu(ps, buffers, light, Modeles.EPINGLE, 0.6F, 4.5F, 60, 0);
            case "coudre" -> tenu(ps, buffers, light, Modeles.AIGUILLE, 0.55F, 6, 24, 0);
            case "scier" -> tenu(ps, buffers, light, Modeles.SCIE, 0.8F, 1.5F, 14, 0);
            case "raboter" -> tenu(ps, buffers, light, Modeles.RABOT, 0.7F, 3, 0, 0);
            case "repasser" -> tenu(ps, buffers, light, Modeles.FER, 0.7F, 1.5F, 0, 0);
            case "clouer" -> tenu(ps, buffers, light, Modeles.MARTEAU, 0.74F, 4.5F, 0, 90);
            case "couper" -> {
                ps.translate(0, 4F / 16, 0);
                ps.scale(0.5F, 0.5F, 0.5F);
                ps.mulPose(Axis.YP.rotationDegrees(90));
                Modeles.ciseaux(ps, buffers, light, 9 + 8 * Mth.sin(temps() * 9));
            }
            default -> {
                // à la machine, les deux mains guident le tissu
            }
        }
    }

    /** {@code avance} : de combien l'outil dépasse vers l'avant ; {@code penche} : la pointe vers la table. */
    private static void tenu(PoseStack ps, MultiBufferSource buffers, int light, Modeles m, float taille, float avance, float penche, float roule) {
        ps.translate(0, avance / 16, 0);
        ps.mulPose(Axis.XP.rotationDegrees(penche));
        ps.mulPose(Axis.YP.rotationDegrees(roule));
        ps.scale(taille, taille, taille);
        m.dessiner(ps, buffers, light);
    }
}
