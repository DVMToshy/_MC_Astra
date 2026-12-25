package fr.pandoramc.atelier.client;

import java.util.Locale;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import fr.pandoramc.ambiance.AmbianceBlock;
import fr.pandoramc.armes.ArmurierBlock;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Le forgeron vu par les autres : tourné vers le feu avec le soufflet puis les tenailles, à l'enclume avec le marteau, vers le
 * seau pour tremper, puis penché sur la pièce avec la brosse. {@code ms} : temps depuis le dernier geste réussi.
 */
final class ForgeVue {
    /** Le seau de trempe, posé à droite du forgeron (pixels du modèle de la forge). */
    private static final double SEAU_X = -17, SEAU_Z = -1.5;

    /** Les étapes jouées debout devant la forge ; les autres se font comme à un établi ({@link EtabliVue}). */
    private enum Forge {
        SOUFFLER, ROUGIR, DEGROSSIR, RECHAUFFER, AFFINER, TREMPER, BROSSER;

        static Forge de(String etape) {
            for (Forge f : values()) if (f.name().toLowerCase(Locale.ROOT).equals(etape)) return f;
            return null;
        }

        /** Encore un lingot : on reconnaît l'objet à partir de la deuxième chauffe. */
        boolean lingot() {
            return ordinal() < RECHAUFFER.ordinal();
        }

        /** De l'épaisse ébauche (0) à la forme finie (1). */
        float etire() {
            return this == DEGROSSIR ? 0.3F : this == RECHAUFFER ? 0.5F : this == AFFINER ? 0.75F : lingot() ? 0 : 1;
        }
    }

    private ForgeVue() {
    }

    /** Cette étape se fait-elle devant la forge ? */
    static boolean concerne(String etape) {
        return Forge.de(etape) != null;
    }

    /** Couleur du métal chaud, du gris au blanc, en multiplicateurs. */
    private static float[] teinte(float chaleur) {
        return ForgeScene.degrade(chaleur, new float[][] {{1, 1, 1}, {1.25F, 0.5F, 0.4F}, {1.9F, 0.62F, 0.28F}, {2.5F, 1.3F, 0.4F}, {3, 2.7F, 1.7F}});
    }

    private static float temps() {
        return (Util.getMillis() % 1_000_000L) / 1000F;
    }

    private static float doux(float t) {
        t = Mth.clamp(t, 0F, 1F);
        return t * t * (3F - 2F * t);
    }

    /** Le soufflet, de fermé (0) à ouvert (1) : il s'ouvre doucement et se ferme d'un coup. */
    private static float soufflet(float t) {
        float p = t % 1.1F / 1.1F;
        return p < 0.62F ? doux(p / 0.62F) : 1 - doux((p - 0.62F) / 0.2F);
    }

    /** Le marteau, de l'enclume (0) à levé (1). */
    private static float marteau(float t) {
        float p = t % 0.9F / 0.9F;
        return p < 0.65F ? doux(p / 0.65F) : 1 - doux((p - 0.65F) / 0.14F);
    }

    private static float cap(Forge e) {
        return switch (e) {
            case SOUFFLER, ROUGIR, RECHAUFFER -> -68;
            case TREMPER -> 62;
            default -> 0;
        };
    }

    /** De combien le corps se détourne de l'enclume, en degrés. */
    static float cap(String avant, String etape, long ms) {
        Forge a = Forge.de(avant), e = Forge.de(etape);
        return Mth.lerp(doux(ms / 450F), a == null ? 0 : cap(a), e == null ? 0 : cap(e));
    }

    /** La pièce, du froid (0) au blanc (1). */
    private static float chaleur(Forge e, long ms) {
        return switch (e) {
            case SOUFFLER, BROSSER -> 0;
            case ROUGIR -> 0.75F * doux(ms / 4000F);
            case RECHAUFFER -> 0.5F + 0.25F * doux(ms / 3000F);
            case DEGROSSIR, AFFINER -> 0.62F;
            case TREMPER -> 0.6F * (1 - doux((ms - 600) / 2600F));
        };
    }

    /** Bras droit (x, y, z), bras gauche (x, y), tête (x, y), en degrés. */
    static float[] pose(String etape) {
        float t = temps();
        return switch (Forge.de(etape)) {
            case SOUFFLER -> {
                float k = soufflet(t);
                yield new float[] {64 + 15 * k, 20, 0, 64 - 9 * k, 20, 20, 0};
            }
            case ROUGIR, RECHAUFFER -> new float[] {75 + 3 * Mth.sin(t * 2.4F), 10 + 4 * Mth.sin(t * 1.7F), 0, 52, 30, 24, 4 * Mth.sin(t * 1.1F)};
            case DEGROSSIR, AFFINER -> new float[] {68 + 74 * marteau(t), 14, 0, 58, 24, 30, 0};
            case TREMPER -> new float[] {36 + 7 * Mth.sin(t * 2.6F), 24, 0, 30, 14, 38, 0};
            case BROSSER -> new float[] {68 + 4 * Mth.sin(t * 13), 16 + 13 * Mth.sin(t * 13), 0, 60, 24, 38, 3 * Mth.sin(t * 2)};
        };
    }

    // ---- dans les mains ----

    /** {@code ps} dans la main droite, pouce vers le haut : +y vers les doigts tendus, +z vers le sol, en pixels / 16. */
    static void dansLaMain(PoseStack ps, MultiBufferSource buffers, int light, String etape, long ms, ItemStack piece) {
        Forge e = Forge.de(etape);
        switch (e) {
            case SOUFFLER -> {
                // tenu à deux mains devant le ventre, le bec en avant
                ps.translate(2.5F / 16, 3F / 16, 0);
                ps.scale(0.68F, 0.68F, 0.68F);
                Modeles.soufflet(ps, buffers, light, soufflet(temps()));
            }
            case BROSSER -> {
                ps.translate(0, 0.5F / 16, 0);
                ps.scale(0.62F, 0.62F, 0.62F);
                Modeles.BROSSE.dessiner(ps, buffers, light);
            }
            case DEGROSSIR, AFFINER -> {
                ps.translate(0, 4.5F / 16, 0);
                ps.scale(0.72F, 0.72F, 0.72F);
                ps.mulPose(Axis.YP.rotationDegrees(90));
                Modeles.MASSE.dessiner(ps, buffers, light);
            }
            default -> {
                ps.pushPose();
                ps.translate(0, 3F / 16, 0);
                ps.scale(0.66F, 0.66F, 0.66F);
                Modeles.tenailles(ps, buffers, light, e.lingot() ? 5 : 2);
                ps.popPose();
                ps.translate(0, 13F / 16, 0);
                piece(ps, buffers, light, piece, etape, ms, e == Forge.TREMPER ? 0.2F : 0.34F);
            }
        }
    }

    // ---- la pièce ----

    /** L'objet encore en masse, rougi par le feu. */
    private static void piece(PoseStack ps, MultiBufferSource buffers, int light, ItemStack stack, String etape, long ms, float taille) {
        Forge f = Forge.de(etape);
        float c = chaleur(f, ms), e = f.etire(), t = taille * (0.62F + 0.38F * e);
        float[] k = teinte(c);
        if (f.lingot()) {
            float gris = 0.45F + 0.25F * c;
            ps.pushPose();
            ps.scale(taille * (1.05F - 0.3F * e), taille * (0.95F + 0.55F * e), taille * (1.05F - 0.45F * e));
            Modeles.LINGOT.dessiner(ps, buffers, c > 0.3F ? LightTexture.FULL_BRIGHT : light, Math.min(1, gris * k[0]), Math.min(1, gris * k[1]), Math.min(1, gris * k[2]));
            ps.popPose();
            return;
        }
        ps.scale(t, t, taille * (1.9F - 0.9F * e));
        MultiBufferSource.BufferSource b = c > 0.05F && buffers instanceof MultiBufferSource.BufferSource s ? s : null;
        if (b != null) {
            b.endBatch();
            RenderSystem.setShaderColor(k[0], k[1], k[2], 1);
        }
        Minecraft mc = Minecraft.getInstance();
        mc.getItemRenderer().renderStatic(stack, ItemDisplayContext.FIXED, c > 0.3F ? LightTexture.FULL_BRIGHT : light, OverlayTexture.NO_OVERLAY, ps, buffers, mc.level, 0);
        if (b != null) {
            b.endBatch();
            RenderSystem.setShaderColor(1, 1, 1, 1);
        }
    }

    /** Sur l'enclume, quand elle n'est pas dans les tenailles. */
    static void surLEnclume(PoseStack ps, MultiBufferSource buffers, BlockState state, Vec3 cam, Vec3 p, ItemStack stack, String etape, long ms, int light) {
        Forge e = Forge.de(etape);
        if (e == null || e == Forge.SOUFFLER || e == Forge.ROUGIR || e == Forge.RECHAUFFER || e == Forge.TREMPER) return;
        ps.pushPose();
        ps.translate(p.x - cam.x, p.y + (Forge.de(etape).lingot() ? -0.05 : 0.03) - cam.y, p.z - cam.z);
        ps.mulPose(Axis.YP.rotationDegrees(-90F * ArmurierBlock.tour(state)));
        ps.mulPose(Axis.XP.rotationDegrees(90));
        piece(ps, buffers, light, stack, etape, ms, 0.5F);
        ps.popPose();
    }

    static void seau(PoseStack ps, MultiBufferSource buffers, BlockPos pos, BlockState state, Vec3 cam, String etape, int light) {
        if (Forge.de(etape) != Forge.TREMPER) return;
        Vec3 p = AmbianceBlock.point(pos, state, SEAU_X, 0, SEAU_Z);
        ps.pushPose();
        ps.translate(p.x - cam.x, p.y - cam.y, p.z - cam.z);
        Modeles.SEAU.dessiner(ps, buffers, light);
        ps.popPose();
    }

    // ---- étincelles, flammes, vapeur ----

    static void particules(Level level, BlockPos pos, BlockState state, String etape, double enclume, double haut) {
        RandomSource r = level.random;
        float t = temps(), avant = t - 0.05F;
        switch (Forge.de(etape)) {
            case SOUFFLER -> {
                if (soufflet(t) < soufflet(avant)) for (int i = 0; i < 2; i++) jet(level, ParticleTypes.SMALL_FLAME,
                        AmbianceBlock.point(pos, state, 3 + 10 * r.nextDouble(), 13, 1.5 + 4 * r.nextDouble()), 0.01, 0.01 + 0.015 * r.nextDouble());
            }
            case ROUGIR, RECHAUFFER -> {
                if (r.nextInt(4) == 0) jet(level, ParticleTypes.SMALL_FLAME, AmbianceBlock.point(pos, state, 3 + 10 * r.nextDouble(), 13, 1.5 + 4 * r.nextDouble()), 0.01, 0.01);
            }
            case DEGROSSIR, AFFINER -> {
                // l'instant où le marteau touche
                if (t % 0.9F / 0.9F >= 0.79F && avant % 0.9F / 0.9F < 0.79F) for (int i = 0; i < 9; i++)
                    jet(level, i < 3 ? ParticleTypes.SMALL_FLAME : ParticleTypes.ELECTRIC_SPARK, AmbianceBlock.point(pos, state, enclume, haut, 7), i < 3 ? 0.06 : 0.5, i < 3 ? 0.04 : 0.25);
            }
            case TREMPER -> {
                if (r.nextInt(3) == 0) jet(level, ParticleTypes.WHITE_SMOKE, AmbianceBlock.point(pos, state, SEAU_X - 2 + 4 * r.nextDouble(), 8, SEAU_Z - 2 + 4 * r.nextDouble()), 0.02, 0.05 + 0.04 * r.nextDouble());
            }
            case BROSSER -> {
            }
        }
    }

    private static void jet(Level level, ParticleOptions p, Vec3 at, double large, double haut) {
        level.addParticle(p, at.x, at.y, at.z, (level.random.nextDouble() - 0.5) * 2 * large, haut, (level.random.nextDouble() - 0.5) * 2 * large);
    }
}
