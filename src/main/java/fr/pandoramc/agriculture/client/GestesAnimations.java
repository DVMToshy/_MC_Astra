package fr.pandoramc.agriculture.client;

import java.util.HashMap;
import java.util.Map;

import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import fr.pandoramc.agriculture.Gestes;
import fr.pandoramc.agriculture.Gestes.Type;
import fr.pandoramc.agriculture.Lance;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;

/**
 * Gestes de l'agriculture : sachet secoué, arrosoir penché, récolte, plante arrachée, moisissure coupée, table de semis.
 * Le serveur annonce le début et la fin (voir {@link Gestes.Vue}) : tous les joueurs autour voient les bras bouger.
 */
public final class GestesAnimations {
    private static final float DEG = Mth.DEG_TO_RAD;
    private static final long FONDU = 160, COURT = 750, JAMAIS = Long.MAX_VALUE / 2;

    private static final class Vue {
        final Type type;
        final long debut = Util.getMillis();
        long fin = JAMAIS;

        Vue(Type type) {
            this.type = type;
        }

        /** Le bras monte au début et redescend à la fin, 0 à 1. */
        float force(long now) {
            float k = Math.min(Mth.clamp((now - debut) / (float) FONDU, 0, 1), Mth.clamp((fin + FONDU - now) / (float) FONDU, 0, 1));
            return k * k * (3 - 2 * k);
        }

        float secondes(long now) {
            return (now - debut) / 1000F;
        }
    }

    private static final Map<Integer, Vue> VUES = new HashMap<>();

    private GestesAnimations() {}

    static void recevoir(Gestes.Vue v) {
        Type[] types = Type.values();
        if (v.geste() < 0 || v.geste() >= types.length) return;
        if (v.debut()) {
            VUES.put(v.joueur(), new Vue(types[v.geste()]));
            return;
        }
        Vue u = VUES.get(v.joueur());
        // Un geste d'un instant dure quand même assez pour être vu.
        if (u != null && u.fin == JAMAIS) u.fin = u.type == Type.ARROSER || u.type == Type.SEMER || u.type == Type.ENGRAIS || u.type == Type.SERRER && u.debut + COURT < Util.getMillis() ? Util.getMillis() : Math.max(Util.getMillis() + 250, u.debut + (u.type == Type.GREFFER ? 2 * COURT : COURT));
    }

    private static Vue vue(LivingEntity entity) {
        Vue v = VUES.get(entity.getId());
        if (v != null && Util.getMillis() > v.fin + FONDU) {
            VUES.remove(entity.getId());
            return null;
        }
        return v;
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        VUES.clear();
    }

    private static float onde(float s, float vitesse) {
        return Mth.sin(s * vitesse);
    }

    /** Appelé à la fin de HumanoidModel.setupAnim : les bras suivent le regard, vers le bac. */
    public static void pose(HumanoidModel<?> model, LivingEntity entity) {
        if (!(entity instanceof AbstractClientPlayer)) return;
        if (entity.getMainHandItem().getItem() instanceof Lance) {
            lance(model, entity);
            return;
        }
        if (VUES.isEmpty()) return;
        Vue v = vue(entity);
        if (v == null) return;
        long now = Util.getMillis();
        float k = v.force(now), s = v.secondes(now), tete = model.head.xRot / DEG;
        boolean droite = entity.getMainArm() == HumanoidArm.RIGHT;
        ModelPart main = droite ? model.rightArm : model.leftArm, autre = droite ? model.leftArm : model.rightArm;
        float c = droite ? 1 : -1, y = model.head.yRot / DEG;
        switch (v.type) {
            case SEMER -> bras(main, k, tete - 78 + 11 * onde(s, 26), y - c * 14, c * 9 * onde(s, 26));
            case ARROSER -> {
                bras(main, k, tete - 66 + 2 * onde(s, 5), y - c * (14 + 7 * onde(s, 2.6F)), 0);
                bras(autre, k, tete - 58 + 2 * onde(s, 5), y + c * (30 - 7 * onde(s, 2.6F)), 0);
            }
            case RECOLTER -> {
                float tire = 10 * Math.abs(onde(s, 5));
                bras(main, k, tete - 84 + tire, y - c * 14, 0);
                bras(autre, k, tete - 84 + tire, y + c * 14, 0);
            }
            case ARRACHER -> {
                float leve = 34 * Mth.clamp((s - 0.25F) / 0.25F, 0, 1);
                bras(main, k, tete - 72 - leve, y - c * 12, 0);
                bras(autre, k, tete - 72 - leve, y + c * 12, 0);
            }
            case SOIGNER -> {
                bras(main, k, tete - 74 + 6 * onde(s, 18), y - c * (18 + 5 * onde(s, 18)), 0);
                bras(autre, k, tete - 82, y + c * 16, 0);
            }
            case TABLE -> {
                bras(main, k, tete - 68 + 9 * onde(s, 16), y - c * 16, 0);
                bras(autre, k, tete - 68 - 9 * onde(s, 16), y + c * 16, 0);
            }
            case ENGRAIS -> {
                bras(main, k, tete - 70 + 6 * onde(s, 14), y - c * (12 + 20 * onde(s, 5)), c * 30);
                bras(autre, k, tete - 40, y + c * 22, 0);
            }
            case GREFFER -> {
                bras(main, k, tete - 80 + 5 * onde(s, 7), y - c * (22 + 4 * onde(s, 22)), 0);
                bras(autre, k, tete - 76, y + c * 24, 0);
            }
            case SERRER -> {
                float tour = 26 * onde(s, 5);   // la clé fait des quarts de tour
                bras(main, k, tete - 72 + tour * 0.5F, y - c * 16, c * tour);
                bras(autre, k, tete - 78, y + c * 20, 0);
            }
            case REMPLIR -> bras(main, k, tete - 52 + 5 * onde(s, 9), y - c * 8, 0);
            default -> {}
        }
        if (model instanceof PlayerModel<?> pm) {
            pm.leftSleeve.copyFrom(model.leftArm);
            pm.rightSleeve.copyFrom(model.rightArm);
        }
    }

    /** Tuyau à eau : les deux mains sur la lance, qui recule et tremble quand l'eau part. */
    private static void lance(HumanoidModel<?> model, LivingEntity entity) {
        boolean droite = entity.getMainArm() == HumanoidArm.RIGHT, jet = Lance.arrose(entity);
        float c = droite ? 1 : -1, tete = model.head.xRot / DEG, y = model.head.yRot / DEG, s = Util.getMillis() % 100000 / 1000F, t = jet ? 1.6F * onde(s, 34) : 0;
        bras(droite ? model.rightArm : model.leftArm, 1, jet ? tete - 72 + t : -38, y - c * 12, 0);
        bras(droite ? model.leftArm : model.rightArm, 1, jet ? tete - 78 + t : -52, y + c * 38, 0);
        if (model instanceof PlayerModel<?> pm) {
            pm.leftSleeve.copyFrom(model.leftArm);
            pm.rightSleeve.copyFrom(model.rightArm);
        }
    }

    private static void bras(ModelPart b, float k, float x, float y, float z) {
        b.xRot = Mth.lerp(k, b.xRot, x * DEG);
        b.yRot = Mth.lerp(k, b.yRot, y * DEG);
        b.zRot = Mth.lerp(k, b.zRot, z * DEG);
    }

    /** Première personne : la main va vers le milieu de l'écran et fait le geste. */
    @SubscribeEvent
    public static void onMain(RenderHandEvent event) {
        AbstractClientPlayer p = Minecraft.getInstance().player;
        Vue v = p == null ? null : vue(p);
        if (v == null) return;
        if (event.getHand() == InteractionHand.OFF_HAND) {
            event.setCanceled(true);
            return;
        }
        long now = Util.getMillis();
        float k = v.force(now), s = v.secondes(now), c = p.getMainArm() == HumanoidArm.RIGHT ? 1 : -1;
        PoseStack ps = event.getPoseStack();
        // Là où la main tient l'objet, devant la caméra.
        Vector3f prise = new Vector3f(c * 0.56F, -0.52F, -0.72F);
        switch (v.type) {
            case SEMER -> autour(ps, prise, k, -c * 0.26F, 0.24F + 0.05F * onde(s, 26), -0.1F, -22 + 8 * onde(s, 26), 0, c * (128 + 10 * onde(s, 26)));
            case ARROSER -> autour(ps, prise, k, -c * (0.22F + 0.05F * onde(s, 2.6F)), 0.2F, -0.08F, -10, 0, c * (26 + 2 * onde(s, 5)));
            case RECOLTER -> autour(ps, prise, k, -c * 0.3F, 0.12F, -0.2F + 0.12F * Math.abs(onde(s, 5)), 0, 0, 0);
            case ARRACHER -> autour(ps, prise, k, -c * 0.3F, 0.02F + 0.35F * Mth.clamp((s - 0.25F) / 0.25F, 0, 1), -0.15F, 0, 0, 0);
            case SOIGNER -> autour(ps, prise, k, -c * (0.3F + 0.03F * onde(s, 18)), 0.16F, -0.15F, -20 + 6 * onde(s, 18), 0, 0);
            case TABLE -> autour(ps, prise, k, -c * 0.25F, 0.1F + 0.05F * onde(s, 16), -0.12F, -15, 0, 0);
            case ENGRAIS -> autour(ps, prise, k, -c * (0.26F + 0.16F * onde(s, 5)), 0.24F + 0.02F * onde(s, 14), -0.12F, -38 + 6 * onde(s, 14), 0, c * 24);
            case GREFFER -> autour(ps, prise, k, -c * (0.34F + 0.02F * onde(s, 22)), 0.2F + 0.04F * onde(s, 7), -0.16F, -34, 0, c * 10);
            case SERRER -> autour(ps, prise, k, -c * 0.02F, -0.06F, -0.12F, -14, 0, c * (8 + 16 * onde(s, 5)));
            case REMPLIR -> autour(ps, prise, k, -c * 0.12F, -0.12F * Mth.sin(Math.min(1, s / 0.7F) * Mth.PI), -0.15F, -14, 0, c * 14);
            default -> {}
        }
    }

    private static void autour(PoseStack ps, Vector3f o, float k, float x, float y, float z, float rx, float ry, float rz) {
        ps.translate(o.x + x * k, o.y + y * k, o.z + z * k);
        ps.mulPose(Axis.ZP.rotationDegrees(rz * k));
        ps.mulPose(Axis.YP.rotationDegrees(ry * k));
        ps.mulPose(Axis.XP.rotationDegrees(rx * k));
        ps.translate(-o.x, -o.y, -o.z);
    }
}
