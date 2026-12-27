package fr.pandoramc.mob.client;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import fr.pandoramc.mob.Fossoyeur;
import fr.pandoramc.mob.Traine;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;

/**
 * Modèle du Fossoyeur : squelette et faces exportés de Blender ({@link MobGeo}), posés à chaque image
 * en mélangeant ses animations (repos, marche, galop, morsure, griffe, mort).
 */
public class FossoyeurModel extends EntityModel<Fossoyeur> {
    /** Distance parcourue pendant un cycle de marche et un cycle de galop, en blocs. */
    private static final float WALK_CYCLE = 0.7F, RUN_CYCLE = 4.0F, DRAG_CYCLE = 1.06F;
    private static final float FPS = 24F / 20F; // images d'animation par tick

    private final MobGeo geo = MobGeo.get(Fossoyeur.ID);
    private final float[] pose = new float[geo.bones() * 7];
    private final float[] other = new float[geo.bones() * 7];
    private final float[] extra = new float[geo.bones() * 7];
    private final int neck = geo.bone("cou"), head = geo.bone("tete");
    private final Quaternionf rotation = new Quaternionf();
    private final Quaternionf look = new Quaternionf();
    private final Vector3f normal = new Vector3f();
    private final Vector3f corner = new Vector3f();
    private float partialTick = 0F;
    /** Une fois à terre, le corps n'est plus teinté en rouge. */
    private boolean plain = false;

    @Override
    public void prepareMobModel(Fossoyeur entity, float limbSwing, float limbSwingAmount, float partialTick) {
        this.partialTick = partialTick;
    }

    @Override
    public void setupAnim(Fossoyeur entity, float limbSwing, float limbSwingAmount, float ageInTicks, float netHeadYaw, float headPitch) {
        plain = false;
        if (geo.bones() == 0) return;
        MobGeo.Anim idle = geo.anim("idle");
        if (idle == null) return;

        // Aperçu du menu Mob : une seule animation, rejouée sans fin.
        if (entity.previewAnim != null) {
            MobGeo.Anim anim = geo.anim(entity.previewAnim);
            if (anim == null) anim = idle;
            String name = entity.previewAnim;
            boolean loop = name.equals("idle") || name.equals("marche") || name.equals("course") || name.equals("traine");
            float frame = entity.previewTicks * FPS;
            // Attaques et mort : la dernière pose tient une seconde avant de recommencer.
            if (!loop) frame = frame % (anim.frames() - 1 + 24);
            geo.sample(anim, frame, loop, pose);
            return;
        }

        // Allure : repos, pas, galop.
        geo.sample(idle, ageInTicks * FPS, true, pose);
        float moving = smooth(limbSwingAmount / 0.12F);
        if (moving > 0F) {
            float distance = limbSwing / 4F; // la « position de marche » de Minecraft avance de 4 par bloc
            float run = Mth.lerp(partialTick, entity.runO, entity.run);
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

        // Attaque en cours : elle prend le dessus, avec une entrée et une sortie en douceur.
        float busy = 0F;
        if (entity.animAttack != Fossoyeur.NONE) {
            MobGeo.Anim attack = geo.anim(entity.animAttack == Fossoyeur.BITE ? "morsure" : "griffe");
            float frame = (entity.tickCount - entity.animAttackStart + partialTick) * FPS;
            if (attack != null && frame >= 0F && frame <= attack.frames() - 1) {
                busy = Math.min(1F, Math.min(frame / 2F, (attack.frames() - 1 - frame) / 3F));
                geo.sample(attack, frame, false, other);
                geo.blend(pose, other, busy);
            }
        }

        // Traînée par les jambes : il attrape, tire en reculant, secoue sa proie ou reçoit un coup de pied.
        float drag = Mth.lerp(partialTick, entity.tireO, entity.tire);
        if (drag > 0F && entity.animTraine != Traine.RIEN) {
            float time = entity.tickCount - entity.animTraineStart + partialTick;
            MobGeo.Anim pull = geo.anim("traine"), clip = geo.anim(switch (entity.animTraine) {
                case Traine.SECOUE -> "secoue";
                case Traine.REPOUSSE -> "repousse";
                default -> "saisie";
            });
            if (pull != null && clip != null) {
                float step = limbSwing / 4F / DRAG_CYCLE * (pull.frames() - 1);
                if (entity.animTraine == Traine.TIRE) {
                    geo.sample(clip, clip.frames() - 1, false, other);
                    geo.sample(pull, step, true, extra);
                    geo.blend(other, extra, smooth(time / 4F));
                } else {
                    geo.sample(clip, time * FPS, false, other);
                    if (entity.animTraine != Traine.SAISIE && time < 3F) {
                        geo.sample(pull, step, true, extra);
                        geo.blend(other, extra, 1F - smooth(time / 3F));
                    }
                }
                geo.blend(pose, other, smooth(drag));
                busy = Math.max(busy, smooth(drag) * 1.67F);
                // Chaque coup de pied lui déporte la tête.
                float hit = TraineClient.coup(entity, partialTick);
                if (hit > 0F) turn(head, (entity.coupDroite ? -0.3F : 0.3F) * hit, -0.22F * hit);
            }
        }

        // Mort : il s'effondre et reste couché sur le flanc.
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

        // Regard : le cou et la tête suivent ce qu'il regarde (moins pendant une attaque, plus du tout mort).
        float follow = (1F - dead) * Math.max(0F, 1F - 0.6F * busy);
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
        for (int root : geo.roots) draw(root, geo.quads, poseStack, buffer, packedLight, overlay, color);
    }

    /** Les yeux, dessinés une 2e fois en pleine lumière (ils brillent dans le noir). */
    public void renderGlow(PoseStack poseStack, VertexConsumer buffer, int color) {
        for (int root : geo.roots) draw(root, geo.glow, poseStack, buffer, 15728640, OverlayTexture.NO_OVERLAY, color);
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
                for (int v = i + 3; v < i + MobGeo.QUAD; v += 5) {
                    Vector3f p = matrix.transformPosition(q[v], q[v + 1], q[v + 2], corner);
                    buffer.addVertex(p.x(), p.y(), p.z(), color, q[v + 3], q[v + 4], overlay, light, nx, ny, nz);
                }
            }
        }
        for (int child : geo.children[bone]) draw(child, faces, poseStack, buffer, light, overlay, color);
        poseStack.popPose();
    }
}
