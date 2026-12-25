package fr.pandoramc.atelier.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import net.minecraft.Util;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;

/** Le travail par étapes vu par les autres : les gestes des bras et l'outil dans la main, différents à chaque étape ({@link fr.pandoramc.atelier.Etapes}). */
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
            case "peser" -> new float[] {76 + 2 * Mth.sin(t * 14), 16, 10 + 10 * doux(0.5F + 0.6F * s), 56, 22, 34, 0};
            case "broyer" -> new float[] {62 + 7 * Mth.cos(t * 7), 16 + 9 * Mth.sin(t * 7), 0, 58, 24, 40, 0};
            case "verser" -> new float[] {80 + 2 * s, 18, 12 + 22 * doux(0.5F + 0.7F * Mth.sin(t * 1.5F)), 60, 20, 32, 0};
            case "chauffer" -> new float[] {52 + 5 * Mth.sin(t * 1.8F), 24 + 6 * Mth.sin(t * 1.8F), 0, 48, 14, 36 + 3 * s, 0};
            case "filtrer" -> new float[] {60, 12 + 14 * Mth.sin(t * 1.5F), 0, 60, 12 - 14 * Mth.sin(t * 1.5F), 38, 9 * Mth.sin(t * 1.5F)};
            case "ecouvillonner" -> new float[] {60 + 3 * Mth.sin(t * 8), 8 + 17 * Mth.sin(t * 8), 0, 60, 28, 40, 0};
            case "amorcer" -> {
                float k = doux(0.5F + 0.7F * Mth.sin(t * 2.2F));
                yield new float[] {58 + 12 * k, 10 + 20 * k, 0, 58, 24, 44, 0};
            }
            case "doser" -> new float[] {76 + 1.5F * Mth.sin(t * 20), 10 + 10 * Mth.sin(t * 0.9F), 0, 60, 22, 38, 0};
            case "poser" -> {
                float k = doux(0.5F + 0.7F * Mth.sin(t * 2.6F));
                yield new float[] {56 + 22 * k, 16, 0, 58, 24, 42, 0};
            }
            case "sertir" -> {
                float k = doux(0.5F + 0.6F * Mth.sin(t * 2.8F));
                yield new float[] {50 + 62 * k, -8, 0, 58, 18, 30, 0};
            }
            case "denuder" -> new float[] {60, 10 + 20 * (1 - doux(t % 1.8F / 1.8F)), 0, 60, 26, 42, 5 * s};
            case "composants", "engrenages" -> {
                float k = doux(0.5F + 0.7F * Mth.sin(t * 2.2F));
                yield new float[] {58 + 14 * k, 8 + 22 * k, 0, 58, 24, 44, 3 * s};
            }
            case "souder" -> new float[] {62 + 2 * Mth.sin(t * 5), 16 + 5 * Mth.sin(t * 0.9F), 0, 62, 28, 46, 4 * Mth.sin(t * 0.9F)};
            case "cabler" -> new float[] {62 + 6 * Mth.sin(t * 2.6F), 26 - 22 * doux(0.5F + 0.6F * Mth.sin(t * 1.3F)), 0, 60, 24 + 4 * s, 44, 6 * Mth.sin(t * 1.3F)};
            case "tester" -> new float[] {62, 10 + 3 * Mth.sin(t * 4), 18 * Mth.sin(t * 2), 60, 14, 34, 6 * s};
            case "degripper" -> new float[] {64 + 5 * Mth.sin(t * 11), 16 + 13 * Mth.sin(t * 11), 0, 60, 26, 40, 3 * s};
            case "visser" -> new float[] {74 + 2 * Mth.sin(t * 9), 18, 26 * Mth.sin(t * 4.5F), 60, 24, 42, 0};
            case "serrer" -> {
                // tire, puis reprend
                float k = t % 1.6F / 1.6F;
                yield new float[] {56 + 8 * k, 28 - 38 * (k < 0.7F ? doux(k / 0.7F) : 1 - doux((k - 0.7F) / 0.3F)), 0, 60, 26, 40, 0};
            }
            case "demarrer" -> {
                float k = t % 1.8F / 1.8F, tire = k < 0.2F ? doux(k / 0.2F) : 1 - doux((k - 0.2F) / 0.8F);
                yield new float[] {66 - 42 * tire, 14 - 20 * tire, 0, 58, 20, 32, 0};
            }
            case "trier" -> new float[] {60 + 6 * Mth.sin(t * 5), 14 + 16 * Mth.sin(t * 1.7F), 0, 60 + 6 * Mth.sin(t * 4 + 2), 18 + 12 * Mth.sin(t * 1.3F + 1), 42, 12 * Mth.sin(t * 1.5F)};
            case "redresser" -> new float[] {60 + 50 * marteau(t), 12, 0, 60, 26, 38, 0};
            case "percer" -> new float[] {84 + 3 * Mth.sin(t * 9), 20, 0, 70 + 9 * Mth.cos(t * 9), 24 + 7 * Mth.sin(t * 9), 40, 0};
            case "cisailler" -> new float[] {64 + 7 * Mth.sin(t * 5), 24 - 22 * doux(t % 3 / 3), 0, 60, 24, 42, 10 * Mth.cos(t)};
            case "tailler" -> {
                // de grands coups qui s'éloignent du corps
                float p = t % 1.1F / 1.1F, k = p < 0.4F ? doux(p / 0.4F) : 1 - doux((p - 0.4F) / 0.6F);
                yield new float[] {56 + 26 * k, 20 - 18 * k, 0, 58, 26, 40, 4 * s};
            }
            case "tronconner", "limer" -> new float[] {56 + 15 * Mth.sin(t * 6), 6, 0, 62, 24, 40, -4};
            case "poncer", "polir", "derouiller" -> new float[] {60 + 9 * Mth.cos(t * 7), 14 + 14 * Mth.sin(t * 7), 0, 58, 26, 40, 4 * s};
            case "affuter" -> new float[] {60 + 14 * Mth.sin(t * 4), 18, 0, 60 + 14 * Mth.sin(t * 4), 18, 40, 0};
            case "coller" -> new float[] {66 + 2 * s, 22 - 26 * doux(t % 4 / 4), 0, 58, 26, 42, 8 * Mth.cos(t * 1.57F)};
            case "boulonner" -> {
                float k = t % 1.6F / 1.6F;
                yield new float[] {56 + 8 * k, 28 - 38 * (k < 0.7F ? doux(k / 0.7F) : 1 - doux((k - 0.7F) / 0.3F)), 0, 60, 26, 40, 0};
            }
            case "monter" -> {
                float k = doux(0.5F + 0.7F * Mth.sin(t * 2.2F));
                yield new float[] {58 + 14 * k, 6 + 22 * k, 0, 58, 24, 44, 3 * s};
            }
            case "bander", "enrouler" -> new float[] {62 + 13 * Mth.cos(t * 5), 16 + 12 * Mth.sin(t * 5), 0, 62 - 6 * Mth.cos(t * 5), 20, 34, 2 * s};
            case "nouer" -> new float[] {60 + 12 * Mth.sin(t * 3), 20 - 14 * Mth.cos(t * 3), 0, 60 - 12 * Mth.sin(t * 3), 20 - 14 * Mth.cos(t * 3), 42, 0};
            default -> new float[] {60, 18, 0, 60, 20, 36, 0};
        };
    }

    /** {@code ps} dans la main droite, pouce vers le haut : +y vers les doigts tendus, +z vers le sol, en pixels / 16. */
    static void dansLaMain(PoseStack ps, MultiBufferSource buffers, int light, String etape) {
        switch (etape) {
            case "tracer" -> outil(ps, buffers, light, "crayon", 0.7F, 8, 20);
            case "vernir" -> outil(ps, buffers, light, "pinceau", 0.6F, 9, 34);
            case "tailler" -> outil(ps, buffers, light, "couteau", 0.55F, 11.5F, 10);
            case "limer" -> outil(ps, buffers, light, "lime", 0.6F, 12.4F, -20);
            case "scier" -> outil(ps, buffers, light, "scie_guichet", 0.7F, 14.6F, -25);
            case "tronconner" -> outil(ps, buffers, light, "scie_metaux", 0.6F, 11.6F, 0);
            case "coller" -> outil(ps, buffers, light, "colle", 0.55F, 8, 50);
            case "boulonner" -> outil(ps, buffers, light, "cle", 0.6F, 15, -25);
            case "visser" -> {
                ps.mulPose(Axis.XP.rotationDegrees(56));
                ps.mulPose(Axis.YP.rotationDegrees(temps() * 240 % 360));
                outil(ps, buffers, light, "tournevis", 0.5F, 15, 0);
            }
            case "poncer" -> sousLaPaume(ps, buffers, light, "ponceuse", 0.65F, 2.4F);
            case "polir" -> sousLaPaume(ps, buffers, light, "chiffon", 0.65F, 1.4F);
            case "derouiller" -> outil(ps, buffers, light, "brosse", 0.6F, 13.4F, -25);
            case "redresser", "clouer" -> {
                // la tête devant, la frappe vers la table
                ps.mulPose(Axis.XP.rotationDegrees(90));
                ps.mulPose(Axis.ZP.rotationDegrees(180));
                ps.scale(0.62F, 0.62F, 0.62F);
                ps.translate(0, -3.4F / 16, -13F / 16);
                Maille.de("marteau").dessiner(ps, buffers, light);
            }
            case "cisailler" -> {
                ps.mulPose(Axis.XP.rotationDegrees(190));
                ps.scale(0.5F, 0.5F, 0.5F);
                ps.translate(0, -9.5F / 16, 0);
                for (int i = -1; i <= 1; i += 2) {
                    ps.pushPose();
                    ps.mulPose(Axis.ZP.rotationDegrees(i * (9 + 7 * Mth.sin(temps() * 5))));
                    Maille.de(i < 0 ? "cisaille_b" : "cisaille_a").dessiner(ps, buffers, light);
                    ps.popPose();
                }
            }
            case "bander" -> tenu(ps, buffers, light, Modeles.ROULEAU, 0.55F, 1, -90, temps() * 300 % 360);
            case "epingler" -> tenu(ps, buffers, light, Modeles.EPINGLE, 0.6F, 4.5F, 60, 0);
            case "coudre" -> tenu(ps, buffers, light, Modeles.AIGUILLE, 0.55F, 6, 24, 0);
            case "raboter" -> tenu(ps, buffers, light, Modeles.RABOT, 0.7F, 3, 0, 0);
            case "repasser" -> tenu(ps, buffers, light, Modeles.FER, 0.7F, 1.5F, 0, 0);
            case "peser" -> tenu(ps, buffers, light, Modeles.CUILLERE, 0.6F, 7, 10, 90 + 60 * doux(0.5F + 0.6F * Mth.sin(temps() * 2)));
            case "verser" -> tenu(ps, buffers, light, Modeles.FLACON_AMBRE, 0.46F, 3, 60, 0);
            case "broyer" -> tenu(ps, buffers, light, Modeles.PILON, 0.5F, 7, -70, 0);
            case "ecouvillonner" -> tenu(ps, buffers, light, Modeles.ECOUVILLON, 0.55F, 7, 8, 0);
            case "amorcer" -> tenu(ps, buffers, light, Modeles.PINCE, 0.42F, 7.5F, 226, 0);
            case "doser" -> tenu(ps, buffers, light, Modeles.MESURE, 0.5F, 2, -90, 0);
            case "denuder" -> tenu(ps, buffers, light, Modeles.PINCE_DENUDER, 0.5F, 7, 200, 0);
            case "composants" -> tenu(ps, buffers, light, Modeles.PUCE, 0.5F, 2, -90, 0);
            case "souder" -> tenu(ps, buffers, light, Modeles.FER_SOUDER, 0.45F, 8, 214, 0);
            case "cabler" -> tenu(ps, buffers, light, Modeles.FICHE, 0.6F, 4, 200, 0);
            case "engrenages" -> tenu(ps, buffers, light, Modeles.ENGRENAGE, 0.45F, 2.5F, -90, 0);
            case "serrer" -> tenu(ps, buffers, light, Modeles.CLE, 0.55F, 9, 190, 0);
            case "demarrer" -> tenu(ps, buffers, light, Modeles.POIGNEE, 0.6F, 1, 0, 0);
            case "percer" -> {
                // la main tient la poignée, tout en haut de la perceuse
                ps.translate(0, 1.5F / 16, 0);
                ps.mulPose(Axis.XP.rotationDegrees(256));
                ps.scale(0.42F, 0.42F, 0.42F);
                ps.translate(0, -18.5F / 16, 0);
                Modeles.CHIGNOLE.dessiner(ps, buffers, light);
                Modeles.MECHE.dessiner(ps, buffers, light);
                ps.translate(1.6F / 16, 12.3F / 16, 0);
                ps.mulPose(Axis.YP.rotationDegrees(90));
                ps.mulPose(Axis.ZP.rotationDegrees(-temps() * 500 % 360));
                Modeles.ROUE.dessiner(ps, buffers, light);
            }
            case "enrouler" -> tenu(ps, buffers, light, Modeles.ROULEAU, 0.55F, 1, -90, temps() * 300 % 360);
            case "poser" -> tenu(ps, buffers, light, Modeles.BALLE, 0.7F, 1, -90, 0);
            case "couper" -> {
                ps.translate(0, 4F / 16, 0);
                ps.scale(0.5F, 0.5F, 0.5F);
                ps.mulPose(Axis.YP.rotationDegrees(90));
                Modeles.ciseaux(ps, buffers, light, 9 + 8 * Mth.sin(temps() * 9));
            }
            default -> {
                // à la machine, au réchaud, au filtre, à la presse ou pour nouer, les mains sont libres
            }
        }
    }

    /** Un modèle en triangles : la pointe à l'origine, le manche vers +y, tenu à la distance {@code prise}. */
    private static void outil(PoseStack ps, MultiBufferSource buffers, int light, String nom, float taille, float prise, float penche) {
        ps.mulPose(Axis.XP.rotationDegrees(penche + 180));
        ps.scale(taille, taille, taille);
        ps.translate(0, -prise / 16, 0);
        Maille.de(nom).dessiner(ps, buffers, light);
    }

    /** Un bloc ou un chiffon à plat sous la main. */
    private static void sousLaPaume(PoseStack ps, MultiBufferSource buffers, int light, String nom, float taille, float haut) {
        ps.translate(0, 2F / 16, 0);
        ps.mulPose(Axis.XP.rotationDegrees(-90));
        ps.scale(taille, taille, taille);
        ps.translate(0, -(1.6F / taille + haut) / 16, 0);
        Maille.de(nom).dessiner(ps, buffers, light);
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
