package fr.pandoramc.peche.client;

import java.util.Map;
import java.util.WeakHashMap;

import org.joml.Matrix4f;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import fr.pandoramc.armes.client.ArcRendu;
import fr.pandoramc.peche.Appat;
import fr.pandoramc.peche.Canne;
import fr.pandoramc.peche.Espece;
import fr.pandoramc.peche.Ligne;
import fr.pandoramc.peche.Ligne.Etat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** Le flotteur, l'appât dessous, et le poisson qui nage : il approche, prend, se débat, puis pend au bout du fil. */
public final class LigneRendu extends EntityRenderer<Ligne> {
    private static final int OV = OverlayTexture.NO_OVERLAY;
    /** Là où un poisson de 20 unités plie (peche.py, COUPES). */
    private static final float[] COUPES = {-2.5F, 2, 6};

    /** Cap du poisson, suivi image par image. */
    private static final class Nage {
        float cap, temps, phase;
        boolean neuf = true;
    }

    private static final Map<Ligne, Nage> NAGES = new WeakHashMap<>();

    public LigneRendu(EntityRendererProvider.Context context) {
        super(context);
    }

    private static boolean flotte(Ligne l) {
        return !l.appat().leurre();
    }

    /** De combien le flotteur s'enfonce. */
    private static float creux(Ligne l, float part) {
        float t = l.tickCount + part, s = t - l.secousse, c = 0.015F * Mth.sin(t * 0.13F);
        if (s >= 0 && s < 9) c -= 0.1F * Mth.sin(Mth.PI * s / 9);
        if (l.etat() == Etat.MORD) c -= Math.min(0.42F, (l.depuis + part) * 0.09F) + 0.03F * Mth.sin(t * 1.7F);
        return c;
    }

    /** L'endroit où le fil est attaché. */
    static Vec3 attache(Ligne l, float part) {
        Vec3 p = l.getPosition(part);
        return flotte(l) && !l.prise() ? p.add(0, 0.1 + creux(l, part), 0) : p;
    }

    private static float grosseur(Ligne l) {
        Player moi = Minecraft.getInstance().player;
        // De loin, un flotteur à sa taille ne se verrait plus.
        return moi == null ? 1 : 1 + Math.max(0, moi.distanceTo(l) - 5) * 0.1F;
    }

    @Override
    public void render(Ligne l, float lacet, float part, PoseStack pose, MultiBufferSource buffers, int light) {
        Etat e = l.etat();
        Player p = l.pecheur();
        Canne canne = p == null ? null : Canne.de(p.getMainHandItem());
        float t = l.tickCount + part, g = grosseur(l);
        boolean prise = l.prise();
        int clair = LightTexture.pack(Math.max(LightTexture.block(light), 2), LightTexture.sky(light));
        String flotteur = canne == Canne.FORTUNE ? "peche_bouchon" : "peche_flotteur";

        if (flotte(l)) {
            if (!prise) {
                float c = e == Etat.VOL || e == Etat.RENTRE || e == Etat.A_SEC ? 0 : creux(l, part);
                pose.pushPose();
                pose.translate(0, c, 0);
                pose.mulPose(Axis.ZP.rotation(0.12F * Mth.sin(t * 0.11F) + (e == Etat.MORD ? 0.5F : 0)));
                if (e == Etat.VOL) pose.mulPose(Axis.XP.rotation(t * 0.5F));
                unites(pose, 0.034F * g);
                ArcRendu.piece(flotteur, new Matrix4f(), pose, buffers, clair, OV);
                pose.popPose();
                float fond = e == Etat.VOL || e == Etat.RENTRE || e == Etat.A_SEC ? 0.35F : l.fond() * Math.min(1, (l.tickCount + part) / 30);
                pose.pushPose();
                pose.translate(0, c - fond, 0);
                esche(l, pose, buffers, clair);
                pose.popPose();
            } else if (e == Etat.COMBAT && p != null) {
                // Le flotteur est sur le fil, un peu avant la bouche.
                PecheRendu.Vue v = PecheRendu.vue(p);
                if (v != null && v.bout != null) {
                    Vec3 d = v.bout.subtract(l.getPosition(part));
                    double k = Math.min(0.9, d.length() * 0.4);
                    d = d.normalize();
                    pose.pushPose();
                    pose.translate(d.x * k, d.y * k, d.z * k);
                    pose.mulPose(new org.joml.Quaternionf().rotationTo(new Vector3f(0, 1, 0), d.toVector3f()));
                    unites(pose, 0.034F * g);
                    ArcRendu.piece(flotteur, new Matrix4f(), pose, buffers, clair, OV);
                    pose.popPose();
                }
            }
        } else {
            pose.pushPose();
            if (p != null) pose.mulPose(Axis.YP.rotationDegrees(-vers(l, p, part)));
            boolean bouge = p != null && Ligne.mouline(p);
            boolean cuillere = l.appat() == Appat.CUILLERE;
            if (cuillere) {   // l'œillet est en haut du modèle : il pointe vers le pêcheur
                pose.mulPose(Axis.XP.rotationDegrees(bouge ? 95 : 150));
                if (bouge) pose.mulPose(Axis.YP.rotation(t * 1.1F));
            } else {
                pose.mulPose(Axis.YP.rotation(Mth.PI + (bouge ? 0.35F * Mth.sin(t * 1.2F) : 0)));
                pose.mulPose(Axis.XP.rotationDegrees(bouge ? 0 : -25));
            }
            unites(pose, 0.026F * Math.min(1.6F, g));
            ArcRendu.piece(cuillere ? "peche_cuillere" : "peche_leurre", new Matrix4f().translation(0, cuillere ? -4.6F : 0, cuillere ? 0 : 5), pose, buffers, clair, OV);
            pose.popPose();
        }

        if (!l.objet().isEmpty() && (prise || e == Etat.MORD)) {
            pose.pushPose();
            pose.translate(0, -0.25 - (e == Etat.MORD ? l.fond() : 0), 0);
            pose.mulPose(Axis.YP.rotation(t * 0.05F));
            pose.scale(0.9F, 0.9F, 0.9F);
            objet(l.objet(), pose, buffers, clair, l);
            pose.popPose();
        }
        if (l.espece() != null) poisson(l, e, part, pose, buffers, clair, p);
        super.render(l, lacet, part, pose, buffers, light);
    }

    private static void objet(ItemStack s, PoseStack pose, MultiBufferSource buffers, int light, Ligne l) {
        Minecraft.getInstance().getItemRenderer().renderStatic(s, ItemDisplayContext.GROUND, light, OV, pose, buffers, l.level(), 0);
    }

    private static void unites(PoseStack pose, float k) {
        pose.scale(k, k, k);
    }

    private static void esche(Ligne l, PoseStack pose, MultiBufferSource buffers, int light) {
        if (l.appat() == Appat.VIF) {
            pose.mulPose(Axis.YP.rotation(l.tickCount * 0.03F));
            morceaux(Espece.GARDON, 0.34F / 20, l.tickCount * 0.5F, 0.6F, pose, buffers, light);
            return;
        }
        unites(pose, 0.03F);
        String n = switch (l.appat()) {
            case VER -> "ver";
            case ASTICOTS -> "asticots";
            case PATE -> "pate";
            default -> "nu";
        };
        ArcRendu.piece("peche_esche_" + n, new Matrix4f(), pose, buffers, light, OV);
    }

    /** Direction du pêcheur vue de la ligne, en degrés. */
    private static float vers(Ligne l, Player p, float part) {
        Vec3 d = p.getPosition(part).subtract(l.getPosition(part));
        return (float) Math.toDegrees(Math.atan2(-d.x, d.z));
    }

    private static void poisson(Ligne l, Etat e, float part, PoseStack pose, MultiBufferSource buffers, int light, Player p) {
        Nage n = NAGES.computeIfAbsent(l, k -> new Nage());
        float t = l.tickCount + part, dt = Mth.clamp(t - n.temps, 0, 3);
        n.temps = t;
        float longueur = Espece.vue(l.taille()), vite, cap;
        pose.pushPose();
        if (e == Etat.SORT) {
            // Pendu par la bouche, il se tortille de moins en moins.
            longueur = Math.min(longueur, 1.5F);
            float k = Mth.clamp((l.depuis + part) / 12F, 0, 1);
            n.phase += dt * 1.3F;
            if (p != null) pose.mulPose(Axis.YP.rotationDegrees(-Mth.rotLerp(part, p.yRotO, p.getYRot()) + 90 * k + 14 * Mth.sin(t * 0.25F)));
            pose.mulPose(Axis.XP.rotationDegrees(90 * k));
            pose.translate(0, 0, longueur / 2 + 0.06F);
            morceaux(l.espece(), longueur / 20, n.phase, 1.2F - 0.6F * Mth.clamp(l.depuis / 30F, 0, 1), pose, buffers, light);
            pose.popPose();
            return;
        }
        if (e == Etat.COMBAT) {
            Vec3 v = l.position().subtract(l.xOld, l.yOld, l.zOld);
            float loin = p == null ? 0 : vers(l, p, part) + 180;
            // Il tire du côté où il fuit ; au repos, il est tourné vers la canne.
            cap = l.fuite() == 0 ? loin + 180 + 30 * Mth.sin(t * 0.08F) : loin + 57 * l.fuite();
            vite = l.fuite() == 0 ? 0.35F : 1.1F;
            float pique = v.y > 0.03 ? 40 : v.y < -0.06 ? -35 : 0;
            pose.mulPose(Axis.YP.rotationDegrees(0));
            tourner(n, cap, dt * 0.25F);
            pose.mulPose(Axis.YP.rotationDegrees(180 - n.cap));
            pose.mulPose(Axis.XP.rotationDegrees(pique));
            if (l.energie() < 0.3F) pose.mulPose(Axis.ZP.rotationDegrees(35 * (1 - l.energie() / 0.3F)));   // épuisé, il se couche
        } else if (e == Etat.APPROCHE || e == Etat.MORD) {
            float a = l.angle(), d = l.loin(), fond = flotte(l) ? l.fond() : 0;
            pose.translate(Mth.cos(a) * d, -fond - (e == Etat.MORD ? 0.25F : 0), Mth.sin(a) * d);
            cap = (float) Math.toDegrees(Math.atan2(Mth.cos(a), -Mth.sin(a)));
            vite = e == Etat.MORD ? 1.3F : d > 0.6F ? 0.5F : 0.2F;
            tourner(n, cap, dt * 0.3F);
            pose.mulPose(Axis.YP.rotationDegrees(180 - n.cap));
        } else {
            pose.popPose();
            return;
        }
        n.phase += dt * (0.25F + vite * 0.75F) / Math.max(0.6F, longueur);
        pose.translate(0, 0, longueur / 2);
        morceaux(l.espece(), longueur / 20, n.phase, 0.5F + 0.6F * vite, pose, buffers, light);
        pose.popPose();
    }

    private static void tourner(Nage n, float cap, float k) {
        n.cap = n.neuf ? cap : Mth.rotLerp(Math.min(1, k), n.cap, cap);
        n.neuf = false;
    }

    /** Les quatre morceaux d'un poisson, museau vers -z, qui ondulent l'un après l'autre. */
    static void morceaux(Espece e, float echelle, float phase, float ampleur, PoseStack pose, MultiBufferSource buffers, int light) {
        pose.pushPose();
        unites(pose, echelle);
        Matrix4f m = new Matrix4f().rotateY(0.06F * ampleur * Mth.sin(phase + 1));
        for (int i = 0; i < 4; i++) {
            if (i > 0) m.translate(0, 0, COUPES[i - 1]).rotateY((0.05F + 0.09F * i) * ampleur * Mth.sin(phase - 0.9F * i)).translate(0, 0, -COUPES[i - 1]);
            ArcRendu.piece("peche_" + e.id() + "_" + i, new Matrix4f(m), pose, buffers, light, OV);
        }
        pose.popPose();
    }

    @Override
    public ResourceLocation getTextureLocation(Ligne l) {
        return TextureAtlas.LOCATION_BLOCKS;
    }
}
