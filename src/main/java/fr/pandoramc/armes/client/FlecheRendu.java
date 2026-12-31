package fr.pandoramc.armes.client;

import org.joml.Matrix4f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import fr.pandoramc.armes.Arc;
import fr.pandoramc.armes.Fleche;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/** Flèche de l'arc à poulies, en vol, plantée dans un bloc (elle vibre) ou dans un corps qu'elle suit. */
public final class FlecheRendu extends EntityRenderer<Fleche> {
    private static final float ECHELLE = 0.034F;

    public FlecheRendu(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public void render(Fleche f, float lacet, float partiel, PoseStack pose, MultiBufferSource buffers, int light) {
        Entity corps = f.dansUnCorps() ? f.corps() : null;
        Minecraft mc = Minecraft.getInstance();
        if (f.tickCount < 1 && !f.auSol() && corps == null && f.type() != Arc.Type.JAVELOT) return;   // encore dans la tête du tireur
        if (corps != null && corps == mc.getCameraEntity() && mc.options.getCameraType().isFirstPerson()) return;
        // Un javelot est long : juste après le lancer, il boucherait la vue du lanceur.
        if (f.type() == Arc.Type.JAVELOT && f.tickCount < 6 && f.getOwner() == mc.getCameraEntity() && mc.options.getCameraType().isFirstPerson()
                && f.distanceToSqr(mc.getCameraEntity().getEyePosition(partiel)) < 9) return;
        float y = Mth.rotLerp(partiel, f.yRotO, f.getYRot()), x = Mth.lerp(partiel, f.xRotO, f.getXRot()), enfonce = 3;
        pose.pushPose();
        if (corps != null) {   // collée au corps à cette image précise, sans le retard d'un tick
            Vec3 d = f.lieu(corps, partiel).subtract(f.getPosition(partiel));
            pose.translate(d.x, d.y, d.z);
            y = f.lacet(corps, partiel);
            x = f.getXRot();
            enfonce = 0;
        }
        pose.translate(0, corps != null ? 0 : 0.06, 0);
        // Il part de la main levée, à côté de la tête, et rejoint sa trajectoire en quelques blocs.
        if (f.type() == Arc.Type.JAVELOT && !f.auSol() && corps == null && f.tickCount + partiel < 7 && f.getOwner() instanceof LivingEntity l) {
            float loin = 1 - (f.tickCount + partiel) / 7, cote = (l.getMainArm() == HumanoidArm.RIGHT ? 0.5F : -0.5F) * loin * loin;
            pose.translate(-Mth.cos(y * Mth.DEG_TO_RAD) * cote, 0.12F * loin, Mth.sin(y * Mth.DEG_TO_RAD) * cote);
        }
        pose.mulPose(Axis.YP.rotationDegrees(y - 90));
        pose.mulPose(Axis.ZP.rotationDegrees(x));
        float vibre = f.shakeTime - partiel;
        if (vibre > 0) pose.mulPose(Axis.ZP.rotationDegrees(-Mth.sin(vibre * 4.5F) * vibre * 0.7F));
        pose.scale(ECHELLE, ECHELLE, ECHELLE);
        if (f.type() == Arc.Type.JAVELOT) {
            JavelotRendu.vole(corps != null, pose, buffers, light);
            pose.popPose();
            super.render(f, lacet, partiel, pose, buffers, light);
            return;
        }
        // Le modèle pointe vers le haut, son milieu au centre : la pointe vient en (0, 0, 0), un peu enfoncée.
        boolean carreau = f.type() == Arc.Type.CARREAU;
        ArcRendu.piece(carreau ? "arbalete_carreau" : "arc_" + f.type().id, new Matrix4f().rotateZ(-Mth.HALF_PI).translate(0, -(carreau ? ArbaleteRendu.CARREAU : ArcRendu.FLECHE) / 2 + enfonce, 0), pose, buffers, light, OverlayTexture.NO_OVERLAY);
        pose.popPose();
        super.render(f, lacet, partiel, pose, buffers, light);
    }

    @Override
    public ResourceLocation getTextureLocation(Fleche f) {
        return TextureAtlas.LOCATION_BLOCKS;
    }
}
