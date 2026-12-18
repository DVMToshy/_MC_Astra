package fr.pandoramc.mob.client;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import fr.pandoramc.mob.Veilleur;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;

/**
 * Modèle du Veilleur : squelette et faces exportés de Blender ({@link MobGeo}), posés à chaque image
 * en mélangeant ses animations (repos, marche, course, griffe, morsure mortelle, portes, mort).
 */
public class VeilleurModel extends EntityModel<Veilleur> {
    /** Distance parcourue pendant un cycle de marche et un cycle de course, en blocs (mesurées sur l'animation). */
    private static final float WALK_CYCLE = 1.278F, RUN_CYCLE = 4.167F;

    private final MobGeo geo = MobGeo.get(Veilleur.ID);
    private final float[] pose = new float[geo.bones() * 7];
    private final float[] other = new float[geo.bones() * 7];
    private final int neck = geo.bone("cou"), head = geo.bone("tete");
    private final Quaternionf rotation = new Quaternionf();
    private final Quaternionf look = new Quaternionf();
    private final Quaternionf above = new Quaternionf();
    private final Quaternionf turned = new Quaternionf();
    private final Vector3f normal = new Vector3f();
    private final Vector3f corner = new Vector3f();
    private float partialTick = 0F;
    /** Une fois à terre, le corps n'est plus teinté en rouge. */
    private boolean plain = false;
    /** Porte qui s'ouvre du côté de sa main droite : il est dessiné retourné (gauche et droite échangées). */
    private boolean mirror = false;

    @Override
    public void prepareMobModel(Veilleur entity, float limbSwing, float limbSwingAmount, float partialTick) {
        this.partialTick = partialTick;
    }

    @Override
    public void setupAnim(Veilleur entity, float limbSwing, float limbSwingAmount, float ageInTicks, float netHeadYaw, float headPitch) {
        plain = false;
        mirror = false;
        if (geo.bones() == 0) return;
        MobGeo.Anim idle = geo.anim("idle");
        if (idle == null) return;

        // Aperçu du menu Mob : une seule animation, rejouée sans fin.
        if (entity.previewAnim != null) {
            MobGeo.Anim anim = geo.anim(entity.previewAnim);
            if (anim == null) anim = idle;
            String name = entity.previewAnim;
            boolean loop = name.equals("idle") || name.equals("marche") || name.equals("course");
            float frame = entity.previewTicks * Veilleur.FPS;
            // Attaques et mort : la dernière pose tient une seconde avant de recommencer.
            if (!loop) frame = frame % (anim.frames() - 1 + 24);
            geo.sample(anim, frame, loop, pose);
            return;
        }

        // Allure : repos, pas, course.
        geo.sample(idle, ageInTicks * Veilleur.FPS, true, pose);
        float moving = smooth(limbSwingAmount / 0.12F);
        if (moving > 0F) {
            float distance = limbSwing / 4F; // la « position de marche » de Minecraft avance de 4 par bloc
            float run = Mth.lerp(partialTick, entity.runO, entity.run);
            MobGeo.Anim walk = geo.anim("marche"), sprint = geo.anim("course");
            if (walk != null && run < 1F) {
                geo.sample(walk, distance / WALK_CYCLE * (walk.frames() - 1), true, other);
                geo.blend(pose, other, moving);
            }
            if (sprint != null && run > 0F) {
                geo.sample(sprint, distance / RUN_CYCLE * (sprint.frames() - 1), true, other);
                geo.blend(pose, other, moving * run);
            }
        }

        // Attaque en cours : elle prend le dessus, avec une entrée et une sortie en douceur.
        float busy = 0F;
        boolean executing = entity.animAttack == Veilleur.EXEC;
        // Porte : il la passe accroupi. Trou dans un mur : il y glisse le bras.
        boolean door = entity.animAttack == Veilleur.PASS || entity.animAttack == Veilleur.REACH;
        if (entity.animAttack != Veilleur.NONE) {
            String clip = switch (entity.animAttack) {
                case Veilleur.EXEC -> "morsure";
                case Veilleur.PASS -> "porte_passe";
                case Veilleur.REACH -> "trou_bras";
                default -> "griffe";
            };
            MobGeo.Anim attack = geo.anim(clip);
            float frame = (entity.tickCount - entity.animAttackStart + partialTick) * Veilleur.FPS;
            if (attack != null && frame >= 0F && frame <= attack.frames() - 1) {
                busy = Math.min(1F, Math.min(frame / 2F, (attack.frames() - 1 - frame) / 3F));
                geo.sample(attack, frame, false, other);
                geo.blend(pose, other, busy);
                mirror = door && entity.doorMirror();
            }
        }

        // Mort : il s'effondre et reste couché sur le flanc.
        float dead = 0F;
        if (entity.deathTime > 0) {
            MobGeo.Anim death = geo.anim("mort");
            float frame = (entity.deathTime - 1 + partialTick) * Veilleur.FPS;
            if (death != null) {
                dead = Math.min(1F, frame / 3F);
                geo.sample(death, frame, false, other);
                geo.blend(pose, other, dead);
            }
            plain = entity.deathTime > 12;
        }

        // Regard : le cou et la tête suivent ce qu'il regarde (moins pendant un coup de griffe,
        // plus du tout pendant la morsure mortelle, sous une porte, ni une fois mort).
        float follow = (1F - dead) * (1F - (executing || door ? 1F : 0.6F) * busy);
        if (follow > 0F) {
            float yaw = Mth.clamp(netHeadYaw, -50F, 50F) * Mth.DEG_TO_RAD * follow;
            float pitch = Mth.clamp(headPitch, -30F, 30F) * Mth.DEG_TO_RAD * follow;
            turn(neck, yaw * 0.4F, pitch * 0.4F);
            turn(head, yaw * 0.6F, pitch * 0.6F);
        }
    }

    private static float smooth(float t) {
        t = Mth.clamp(t, 0F, 1F);
        return t * t * (3F - 2F * t);
    }

    /**
     * Ajoute une rotation (lacet puis tangage) à un os, par-dessus sa pose. Son dos est voûté : la rotation est
     * comptée dans le repère du monstre entier (et pas dans celui du dos penché), pour que la tête tourne bien à plat.
     */
    private void turn(int bone, float yaw, float pitch) {
        if (bone < 0) return;
        // Rotation cumulée de tous les os au-dessus de lui.
        above.identity();
        for (int p = geo.parent[bone]; p >= 0; p = geo.parent[p]) {
            int q = p * 7 + 3;
            above.premul(pose[q], pose[q + 1], pose[q + 2], pose[q + 3]);
        }
        int o = bone * 7 + 3;
        look.rotationYXZ(yaw, pitch, 0F);
        rotation.set(pose[o], pose[o + 1], pose[o + 2], pose[o + 3]);
        turned.set(above).conjugate().mul(look).mul(above).mul(rotation).normalize();
        pose[o] = turned.x;
        pose[o + 1] = turned.y;
        pose[o + 2] = turned.z;
        pose[o + 3] = turned.w;
    }

    @Override
    public void renderToBuffer(PoseStack poseStack, VertexConsumer buffer, int packedLight, int packedOverlay, int color) {
        int overlay = plain ? OverlayTexture.NO_OVERLAY : packedOverlay;
        all(geo.quads, poseStack, buffer, packedLight, overlay, color);
    }

    /** Les yeux, dessinés une 2e fois en pleine lumière (ils brillent dans le noir). */
    public void renderGlow(PoseStack poseStack, VertexConsumer buffer, int color) {
        all(geo.glow, poseStack, buffer, 15728640, OverlayTexture.NO_OVERLAY, color);
    }

    private void all(float[][] faces, PoseStack poseStack, VertexConsumer buffer, int light, int overlay, int color) {
        poseStack.pushPose();
        if (mirror) poseStack.scale(-1F, 1F, 1F);
        for (int root : geo.roots) draw(root, faces, poseStack, buffer, light, overlay, color);
        poseStack.popPose();
    }

    private void draw(int bone, float[][] faces, PoseStack poseStack, VertexConsumer buffer, int light, int overlay, int color) {
        int o = bone * 7;
        poseStack.pushPose();
        poseStack.translate(pose[o], pose[o + 1], pose[o + 2]);
        poseStack.mulPose(rotation.set(pose[o + 3], pose[o + 4], pose[o + 5], pose[o + 6]));
        float[] q = faces[bone];
        if (q.length > 0) {
            PoseStack.Pose last = poseStack.last();
            Matrix4f matrix = last.pose();
            for (int i = 0; i + MobGeo.QUAD <= q.length; i += MobGeo.QUAD) {
                Vector3f n = last.normal().transform(q[i], q[i + 1], q[i + 2], normal).normalize();
                float nx = n.x(), ny = n.y(), nz = n.z();
                for (int k = 0; k < 4; k++) {
                    // Retourné, les coins sont donnés dans l'autre sens pour que la face reste tournée vers l'extérieur.
                    int v = i + 3 + (mirror ? 3 - k : k) * 5;
                    Vector3f p = matrix.transformPosition(q[v], q[v + 1], q[v + 2], corner);
                    buffer.addVertex(p.x(), p.y(), p.z(), color, q[v + 3], q[v + 4], overlay, light, nx, ny, nz);
                }
            }
        }
        for (int child : geo.children[bone]) draw(child, faces, poseStack, buffer, light, overlay, color);
        poseStack.popPose();
    }
}
