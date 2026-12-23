package fr.pandoramc.mob.client;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import fr.pandoramc.mob.Rat;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;

/**
 * Modèle du rat : squelette et faces exportés de Blender ({@link MobGeo}), posés à chaque image
 * en mélangeant ses animations (repos, marche, course, gestes à l'arrêt, mort).
 */
public class RatModel extends EntityModel<Rat> {
    /** Distance parcourue pendant un cycle de marche et un cycle de course, en blocs (pour un rat de taille normale). */
    private static final float WALK_CYCLE = 0.25F, RUN_CYCLE = 0.9F;
    private static final float FPS = 24F / 20F; // images d'animation par tick

    private final MobGeo geo;
    private final float[] pose, other;
    private final int head;
    private final Quaternionf rotation = new Quaternionf();
    private final Quaternionf look = new Quaternionf();
    private final Vector3f normal = new Vector3f();
    private final Vector3f corner = new Vector3f();
    private float partialTick = 0F;
    /** Une fois à terre, le corps n'est plus teinté en rouge. */
    private boolean plain = false;

    /** {@code id} : le fichier du modèle (rat, mulot ou raton laveur, même squelette). */
    public RatModel(String id) {
        geo = MobGeo.get(id);
        pose = new float[geo.bones() * 7];
        other = new float[geo.bones() * 7];
        head = geo.bone("tete");
    }

    @Override
    public void prepareMobModel(Rat entity, float limbSwing, float limbSwingAmount, float partialTick) {
        this.partialTick = partialTick;
    }

    @Override
    public void setupAnim(Rat entity, float limbSwing, float limbSwingAmount, float ageInTicks, float netHeadYaw, float headPitch) {
        plain = false;
        if (geo.bones() == 0) return;
        MobGeo.Anim idle = geo.anim("idle");
        if (idle == null) return;

        // Aperçu du menu Mob : une seule animation, rejouée sans fin.
        if (entity.previewAnim != null) {
            MobGeo.Anim anim = geo.anim(entity.previewAnim);
            if (anim == null) anim = idle;
            boolean loop = !entity.previewAnim.equals("mort");
            float frame = entity.previewTicks * FPS;
            // Mort : la dernière pose tient une seconde avant de recommencer.
            if (!loop) frame = frame % (anim.frames() - 1 + 24);
            geo.sample(anim, frame, loop, pose);
            return;
        }

        // Allure : repos, marche, course (plus il va vite, plus la course prend le dessus).
        geo.sample(idle, ageInTicks * FPS, true, pose);
        float moving = smooth(limbSwingAmount / 0.08F);
        if (moving > 0F) {
            float distance = limbSwing / 4F / Math.max(0.05F, entity.getScale() * entity.stride());
            float run = smooth((limbSwingAmount - 0.35F) / 0.3F);
            MobGeo.Anim walk = geo.anim("marche"), gallop = geo.anim("course");
            if (walk != null && run < 1F) {
                geo.sample(walk, distance / WALK_CYCLE * (walk.frames() - 1), true, other);
                geo.blend(pose, other, moving);
            }
            if (gallop != null && run > 0F) {
                geo.sample(gallop, distance / RUN_CYCLE * (gallop.frames() - 1), true, other);
                geo.blend(pose, other, moving * run);
            }
        }

        // Geste (renifler, fouiller le sol) : seulement à l'arrêt, avec une entrée et une sortie en douceur.
        MobGeo.Anim sniff = geo.anim(entity.gesteAnim);
        float busy = 0F;
        float sniffFrame = (entity.tickCount - entity.gesteStart + partialTick) * FPS;
        if (sniff != null && sniffFrame >= 0F && sniffFrame <= sniff.frames() - 1) {
            float w = Math.min(1F, Math.min(sniffFrame / 3F, (sniff.frames() - 1 - sniffFrame) / 3F)) * (1F - moving);
            geo.sample(sniff, sniffFrame, false, other);
            geo.blend(pose, other, w);
            // Museau au sol : la tête ne suit plus le regard.
            if (entity.gesteAnim.equals("cherche")) busy = w;
        }

        // Mort : il tombe et reste couché sur le flanc.
        float dead = 0F;
        if (entity.deathTime > 0) {
            MobGeo.Anim death = geo.anim("mort");
            float frame = (entity.deathTime - 1 + partialTick) * FPS;
            if (death != null) {
                dead = Math.min(1F, frame / 3F);
                geo.sample(death, frame, false, other);
                geo.blend(pose, other, dead);
            }
            plain = entity.deathTime > 12;
        }

        // Regard : la tête suit ce qu'il regarde (plus du tout une fois mort).
        float follow = (1F - dead) * (1F - busy);
        if (follow > 0F) {
            float yaw = Mth.clamp(netHeadYaw, -40F, 40F) * Mth.DEG_TO_RAD * follow;
            float pitch = Mth.clamp(headPitch, -25F, 25F) * Mth.DEG_TO_RAD * follow;
            turn(head, yaw, pitch);
        }
    }

    private static float smooth(float t) {
        t = Mth.clamp(t, 0F, 1F);
        return t * t * (3F - 2F * t);
    }

    /** Ajoute une rotation (lacet puis tangage) à un os, par-dessus sa pose. */
    private void turn(int bone, float yaw, float pitch) {
        if (bone < 0) return;
        int o = bone * 7 + 3;
        look.rotationYXZ(yaw, pitch, 0F);
        rotation.set(pose[o], pose[o + 1], pose[o + 2], pose[o + 3]);
        look.mul(rotation, rotation);
        pose[o] = rotation.x;
        pose[o + 1] = rotation.y;
        pose[o + 2] = rotation.z;
        pose[o + 3] = rotation.w;
    }

    @Override
    public void renderToBuffer(PoseStack poseStack, VertexConsumer buffer, int packedLight, int packedOverlay, int color) {
        int overlay = plain ? OverlayTexture.NO_OVERLAY : packedOverlay;
        for (int root : geo.roots) draw(root, poseStack, buffer, packedLight, overlay, color);
    }

    private void draw(int bone, PoseStack poseStack, VertexConsumer buffer, int light, int overlay, int color) {
        int o = bone * 7;
        poseStack.pushPose();
        poseStack.translate(pose[o], pose[o + 1], pose[o + 2]);
        poseStack.mulPose(rotation.set(pose[o + 3], pose[o + 4], pose[o + 5], pose[o + 6]));
        float[] q = geo.quads[bone];
        if (q.length > 0) {
            PoseStack.Pose last = poseStack.last();
            Matrix4f matrix = last.pose();
            for (int i = 0; i + MobGeo.QUAD <= q.length; i += MobGeo.QUAD) {
                Vector3f n = last.normal().transform(q[i], q[i + 1], q[i + 2], normal).normalize();
                float nx = n.x(), ny = n.y(), nz = n.z();
                for (int v = i + 3; v < i + MobGeo.QUAD; v += 5) {
                    Vector3f p = matrix.transformPosition(q[v], q[v + 1], q[v + 2], corner);
                    buffer.addVertex(p.x(), p.y(), p.z(), color, q[v + 3], q[v + 4], overlay, light, nx, ny, nz);
                }
            }
        }
        for (int child : geo.children[bone]) draw(child, poseStack, buffer, light, overlay, color);
        poseStack.popPose();
    }
}
