package fr.pandoramc.atelier.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import fr.pandoramc.ambiance.AmbianceBlock;
import fr.pandoramc.armes.ArmurierBlock;
import fr.pandoramc.atelier.Forge;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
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
    private static final ResourceLocation BOIS = bloc("spruce_planks"), CUIR = bloc("brown_wool"), FER = bloc("anvil"), POIL = bloc("iron_block"), CHAUD = bloc("white_concrete"), EAU = bloc("light_blue_concrete");

    private ForgeVue() {
    }

    private static ResourceLocation bloc(String nom) {
        return ResourceLocation.withDefaultNamespace("textures/block/" + nom + ".png");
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
            case SOUFFLER, CHAUFFER, RECHAUFFER -> -68;
            case TREMPER -> 62;
            default -> 0;
        };
    }

    /** De combien le corps se détourne de l'enclume, en degrés. */
    static float cap(int coups, long ms) {
        float avant = coups == 0 ? 0 : cap(Forge.etape(coups - 1));
        return Mth.lerp(doux(ms / 450F), avant, cap(Forge.etape(coups)));
    }

    /** La pièce, du froid (0) au blanc (1). */
    private static float chaleur(Forge e, long ms) {
        return switch (e) {
            case SOUFFLER, BROSSER -> 0;
            case CHAUFFER -> 0.75F * doux(ms / 4000F);
            case RECHAUFFER -> 0.5F + 0.25F * doux(ms / 3000F);
            case DEGROSSIR, AFFINER -> 0.62F;
            case TREMPER -> 0.6F * (1 - doux((ms - 600) / 2600F));
        };
    }

    /** Bras droit (x, y, z), bras gauche (x, y), tête (x, y), en degrés. */
    static float[] pose(int coups) {
        float t = temps();
        return switch (Forge.etape(coups)) {
            case SOUFFLER -> {
                float k = soufflet(t);
                yield new float[] {64 + 15 * k, 20, 0, 64 - 9 * k, 20, 20, 0};
            }
            case CHAUFFER, RECHAUFFER -> new float[] {75 + 3 * Mth.sin(t * 2.4F), 10 + 4 * Mth.sin(t * 1.7F), 0, 52, 30, 24, 4 * Mth.sin(t * 1.1F)};
            case DEGROSSIR, AFFINER -> new float[] {52 + 88 * marteau(t), 14, 0, 58, 24, 30, 0};
            case TREMPER -> new float[] {36 + 7 * Mth.sin(t * 2.6F), 24, 0, 30, 14, 38, 0};
            case BROSSER -> new float[] {58 + 5 * Mth.sin(t * 13), 16 + 13 * Mth.sin(t * 13), 0, 60, 24, 38, 3 * Mth.sin(t * 2)};
        };
    }

    // ---- dans les mains ----

    /** Une boîte texturée, en pixels. */
    private static void boite(PoseStack ps, MultiBufferSource buffers, ResourceLocation tex, int light, float x0, float y0, float z0, float x1, float y1, float z1) {
        boite(ps, buffers, tex, light, -1, x0, y0, z0, x1, y1, z1);
    }

    private static void boite(PoseStack ps, MultiBufferSource buffers, ResourceLocation tex, int light, int couleur, float x0, float y0, float z0, float x1, float y1, float z1) {
        VertexConsumer v = buffers.getBuffer(RenderType.entityCutoutNoCull(tex));
        float[][] p = {{x0, y0, z0}, {x1, y0, z0}, {x1, y1, z0}, {x0, y1, z0}, {x0, y0, z1}, {x1, y0, z1}, {x1, y1, z1}, {x0, y1, z1}};
        int[][] f = {{0, 1, 2, 3}, {5, 4, 7, 6}, {4, 0, 3, 7}, {1, 5, 6, 2}, {3, 2, 6, 7}, {4, 5, 1, 0}};
        float[][] n = {{0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}, {0, 1, 0}, {0, -1, 0}};
        for (int i = 0; i < 6; i++) {
            float l = (float) dist(p[f[i][0]], p[f[i][1]]) / 16, h = (float) dist(p[f[i][1]], p[f[i][2]]) / 16;
            float[][] uv = {{0, 0}, {l, 0}, {l, h}, {0, h}};
            for (int j = 0; j < 4; j++) {
                float[] q = p[f[i][j]];
                v.addVertex(ps.last().pose(), q[0] / 16, q[1] / 16, q[2] / 16).setColor(couleur).setUv(uv[j][0], uv[j][1])
                        .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(ps.last(), n[i][0], n[i][1], n[i][2]);
            }
        }
    }

    private static double dist(float[] a, float[] b) {
        return Math.abs(a[0] - b[0]) + Math.abs(a[1] - b[1]) + Math.abs(a[2] - b[2]);
    }

    /** {@code ps} dans la main droite, pouce vers le haut : +y vers les doigts tendus, en pixels / 16. */
    static void dansLaMain(PoseStack ps, MultiBufferSource buffers, int light, int coups, long ms, ItemStack piece) {
        Forge e = Forge.etape(coups);
        if (e == Forge.SOUFFLER) {
            // tenu à deux mains devant le ventre, le bec en avant
            float k = 1 + 13 * soufflet(temps());
            ps.translate(2.5F / 16, 0, 0);
            for (int s = -1; s <= 1; s += 2) {
                ps.pushPose();
                ps.translate(0, 9F / 16, 0);
                ps.mulPose(Axis.XP.rotationDegrees(s * k));
                boite(ps, buffers, BOIS, light, -2.6F, -9, s < 0 ? -1.1F : 0.4F, 2.6F, 0, s < 0 ? -0.4F : 1.1F);
                boite(ps, buffers, BOIS, light, -0.7F, -12, s < 0 ? -1.1F : 0.4F, 0.7F, -9, s < 0 ? -0.4F : 1.1F);
                boite(ps, buffers, CUIR, light, -2.2F, -8.4F, s < 0 ? -0.4F : 0, 2.2F, 0, s < 0 ? 0 : 0.4F);
                ps.popPose();
            }
            for (int i = 0; i < 6; i++) {
                float y = 0.4F + i * 1.5F, o = (9 - y) * Mth.sin(k * Mth.DEG_TO_RAD);
                boite(ps, buffers, CUIR, light, -2.1F, y, -o - 0.3F, 2.1F, y + 1.1F, o + 0.3F);
            }
            boite(ps, buffers, FER, light, -0.6F, 8.6F, -0.6F, 0.6F, 14, 0.6F);
            return;
        }
        if (e == Forge.BROSSER) {
            boite(ps, buffers, BOIS, light, -0.8F, -3, -0.6F, 0.8F, 7, 0.6F);
            boite(ps, buffers, POIL, light, -0.7F, 2.4F, 0.6F, 0.7F, 6.8F, 2);
            return;
        }
        for (int s = -1; s <= 1; s += 2) {
            ps.pushPose();
            ps.mulPose(Axis.ZP.rotationDegrees(s * 4));
            boite(ps, buffers, FER, light, s * 0.7F - 0.35F, -4, -0.35F, s * 0.7F + 0.35F, 10, 0.35F);
            ps.popPose();
        }
        ps.translate(0, 13F / 16, 0);
        piece(ps, buffers, light, piece, coups, ms, e == Forge.TREMPER ? 0.2F : 0.34F);
    }

    // ---- la pièce ----

    /** L'objet encore en masse, rougi par le feu. */
    private static void piece(PoseStack ps, MultiBufferSource buffers, int light, ItemStack stack, int coups, long ms, float taille) {
        float c = chaleur(Forge.etape(coups), ms), e = Forgeage.etire(coups), t = taille * (0.62F + 0.38F * e);
        float[] k = Forgeage.teinte(c);
        if (Forgeage.lingot(coups)) {
            int rgb = 0xFF000000 | Math.min(255, (int) (95 * k[0])) << 16 | Math.min(255, (int) (92 * k[1])) << 8 | Math.min(255, (int) (90 * k[2]));
            float l = 2.6F + 3 * e, w = 1.3F - 0.5F * e;
            boite(ps, buffers, CHAUD, c > 0.3F ? LightTexture.FULL_BRIGHT : light, rgb, -w, -l, -w, w, l, w);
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
    static void surLEnclume(PoseStack ps, MultiBufferSource buffers, BlockState state, Vec3 cam, Vec3 p, ItemStack stack, int coups, long ms, int light) {
        Forge e = Forge.etape(coups);
        if (e == Forge.SOUFFLER || e.feu() || e == Forge.TREMPER) return;
        ps.pushPose();
        ps.translate(p.x - cam.x, p.y + (Forgeage.lingot(coups) ? -0.05 : 0.03) - cam.y, p.z - cam.z);
        ps.mulPose(Axis.YP.rotationDegrees(-90F * ArmurierBlock.tour(state)));
        ps.mulPose(Axis.XP.rotationDegrees(90));
        piece(ps, buffers, light, stack, coups, ms, 0.5F);
        ps.popPose();
    }

    static void seau(PoseStack ps, MultiBufferSource buffers, BlockPos pos, BlockState state, Vec3 cam, int coups, int light) {
        if (Forge.etape(coups) != Forge.TREMPER) return;
        Vec3 p = AmbianceBlock.point(pos, state, SEAU_X, 0, SEAU_Z);
        ps.pushPose();
        ps.translate(p.x - cam.x, p.y - cam.y, p.z - cam.z);
        for (int i = 0; i < 4; i++) {
            ps.mulPose(Axis.YP.rotationDegrees(90));
            boite(ps, buffers, FER, light, -3.5F, 0, 3, 3.5F, 7.5F, 3.5F);
            boite(ps, buffers, POIL, light, -3.7F, 7, 2.9F, 3.7F, 7.7F, 3.7F);
        }
        boite(ps, buffers, FER, light, -3, 0, -3, 3, 0.5F, 3);
        boite(ps, buffers, EAU, light, -3, 6, -3, 3, 6.2F, 3);
        ps.popPose();
    }

    // ---- étincelles, flammes, vapeur ----

    static void particules(Level level, BlockPos pos, BlockState state, int coups, double enclume, double haut) {
        RandomSource r = level.random;
        float t = temps(), avant = t - 0.05F;
        switch (Forge.etape(coups)) {
            case SOUFFLER -> {
                if (soufflet(t) < soufflet(avant)) for (int i = 0; i < 2; i++) jet(level, ParticleTypes.SMALL_FLAME,
                        AmbianceBlock.point(pos, state, 3 + 10 * r.nextDouble(), 13, 1.5 + 4 * r.nextDouble()), 0.01, 0.01 + 0.015 * r.nextDouble());
            }
            case CHAUFFER, RECHAUFFER -> {
                if (r.nextInt(4) == 0) jet(level, ParticleTypes.SMALL_FLAME, AmbianceBlock.point(pos, state, 3 + 10 * r.nextDouble(), 13, 1.5 + 4 * r.nextDouble()), 0.01, 0.01);
            }
            case DEGROSSIR, AFFINER -> {
                // l'instant où le marteau touche
                if (t % 0.9F / 0.9F >= 0.79F && avant % 0.9F / 0.9F < 0.79F) for (int i = 0; i < 9; i++)
                    jet(level, i < 3 ? ParticleTypes.SMALL_FLAME : ParticleTypes.ELECTRIC_SPARK, AmbianceBlock.point(pos, state, enclume, haut, 7), i < 3 ? 0.06 : 0.5, i < 3 ? 0.04 : 0.25);
            }
            case TREMPER -> {
                if (r.nextInt(3) == 0) jet(level, ParticleTypes.CLOUD, AmbianceBlock.point(pos, state, SEAU_X - 2 + 4 * r.nextDouble(), 8, SEAU_Z - 2 + 4 * r.nextDouble()), 0.02, 0.05 + 0.04 * r.nextDouble());
            }
            case BROSSER -> {
            }
        }
    }

    private static void jet(Level level, ParticleOptions p, Vec3 at, double large, double haut) {
        level.addParticle(p, at.x, at.y, at.z, (level.random.nextDouble() - 0.5) * 2 * large, haut, (level.random.nextDouble() - 0.5) * 2 * large);
    }
}
