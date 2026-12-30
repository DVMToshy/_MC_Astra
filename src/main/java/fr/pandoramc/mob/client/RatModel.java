package fr.pandoramc.mob.client;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import fr.pandoramc.mob.Rat;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;

/**
 * Modèle du rat : squelette et faces exportés de Blender ({@link MobGeo}), posés à chaque image
 * en mélangeant ses animations (repos, marche, course, gestes à l'arrêt, mort).
 */
public class RatModel extends EntityModel<Rat> {
    private static final float FPS = 24F / 20F; // images d'animation par tick

    private final MobGeo geo;
    private final float[] pose, other;
    private final int head;
    /** Os de la tête et de la queue : les seuls à bouger pour un geste fait assis ou couché. */
    private final boolean[] extremities;
    /** Os du collier, dessiné seulement sur un animal apprivoisé ; -1 si le modèle n'en a pas. */
    private final int collar;
    private boolean collarShown = false;
    /** Os cachés pour cet animal-là (cornes du mâle, laine tondue…). */
    private final boolean[] hidden;
    /** Grossissement de la tête (petits). */
    private float headScale = 1F;
    private final Quaternionf rotation = new Quaternionf();
    private final Quaternionf look = new Quaternionf();
    private final Vector3f normal = new Vector3f();
    private final Vector3f corner = new Vector3f();
    private float partialTick = 0F;
    /** Peau souple (format 2 de {@link MobGeo}), ou null. */
    private final @Nullable PeauSouple souple;
    private final int poitrine, neck;
    private final int[] tail;
    /** Finesse à dessiner : 0 de près, 1 de loin. */
    int finesse = 0;
    /** Une fois à terre, le corps n'est plus teinté en rouge. */
    private boolean plain = false;

    /** {@code id} : le fichier du modèle (rat, mulot, raton laveur, chenille). */
    public RatModel(String id) {
        geo = MobGeo.get(id);
        pose = new float[geo.bones() * 7];
        other = new float[geo.bones() * 7];
        head = geo.bone("tete");
        collar = geo.bone("collier");
        hidden = new boolean[geo.bones()];
        souple = geo.peau == null ? null : new PeauSouple(geo);
        poitrine = geo.bone("poitrine");
        neck = geo.bone("cou");
        tail = java.util.stream.IntStream.range(0, geo.bones()).filter(i -> geo.names[i].matches("queueb?[0-9]")).toArray();
        extremities = new boolean[geo.bones()];
        for (int i = 0; i < extremities.length; i++) {
            String name = geo.names[i];
            extremities[i] = name.startsWith("tete") || name.startsWith("oreille") || name.startsWith("queue") || name.startsWith("machoire")
                    || name.startsWith("cou") || name.startsWith("caroncule") || name.startsWith("plume");
        }
    }

    @Override
    public void prepareMobModel(Rat entity, float limbSwing, float limbSwingAmount, float partialTick) {
        this.partialTick = partialTick;
    }

    @Override
    public void setupAnim(Rat entity, float limbSwing, float limbSwingAmount, float ageInTicks, float netHeadYaw, float headPitch) {
        plain = false;
        collarShown = entity.collier();
        headScale = 1F + 0.35F * entity.enfance();
        for (int i = 0; i < hidden.length; i++) {
            String name = geo.names[i];
            if (name.length() > 2 && name.charAt(name.length() - 2) == '_') hidden[i] = !entity.montre(name);
        }
        if (geo.bones() == 0) return;
        MobGeo.Anim idle = geo.anim("idle");
        if (idle == null) return;

        // Aperçu du menu Mob : une seule animation, rejouée sans fin.
        if (entity.previewAnim != null) {
            MobGeo.Anim anim = geo.anim(entity.previewAnim);
            if (anim == null) anim = idle;
            boolean loop = switch (entity.previewAnim) {
                case "mort", "morsure", "griffe", "menace", "dresse", "hurle" -> false;
                default -> true;
            };
            float frame = entity.previewTicks * FPS;
            // Mort, attaques : la dernière pose tient une seconde avant de recommencer.
            if (!loop) frame = frame % (anim.frames() - 1 + 24);
            geo.sample(anim, frame, loop, pose);
            return;
        }

        float moving = souple != null ? allureSouple(entity, idle, ageInTicks) : allureRigide(entity, idle, limbSwing, limbSwingAmount, ageInTicks);

        // Assis, couché : la pose tenue remplace le repos.
        float held = 0F;
        MobGeo.Anim hold = geo.anim(entity.poseVue());
        if (hold != null) {
            held = smooth(entity.posePart(partialTick)) * (1F - moving);
            geo.sample(hold, ageInTicks * FPS, true, other);
            geo.blend(pose, other, held);
        }

        // Geste (renifler, fouiller le sol) : seulement à l'arrêt, avec une entrée et une sortie en douceur.
        MobGeo.Anim sniff = geo.anim(entity.gesteAnim);
        float busy = 0F;
        float sniffFrame = (entity.tickCount - entity.gesteStart + partialTick) * FPS;
        if (sniff != null && sniffFrame >= 0F && sniffFrame <= sniff.frames() - 1) {
            float w = Math.min(1F, Math.min(sniffFrame / 3F, (sniff.frames() - 1 - sniffFrame) / 3F)) ;
            // En boule, même poussé par le coup, il le reste.
            boolean ball = entity.gesteAnim.equals("boule");
            // Une attaque se voit aussi en pleine course ; les autres gestes se font à l'arrêt.
            boolean bite = entity.gesteAnim.equals("morsure") || entity.gesteAnim.equals("griffe");
            if (!ball && !bite) w *= 1F - moving;
            geo.sample(sniff, sniffFrame, false, other);
            geo.blend(pose, other, w, held > 0.5F || bite && moving > 0.5F ? extremities : null);
            // Museau au sol ou en boule : la tête ne suit plus le regard.
            if (ball || bite || entity.gesteAnim.equals("cherche") || entity.gesteAnim.equals("grignote") || entity.gesteAnim.equals("mange")) busy = w;
        }

        // Attaque : elle prend le dessus, même en pleine course, avec une entrée et une sortie en douceur.
        MobGeo.Anim attack = geo.anim(entity.attaqueAnim);
        float attackFrame = (entity.tickCount - entity.attaqueStart + partialTick) * FPS;
        if (attack != null && attackFrame >= 0F && attackFrame <= attack.frames() - 1) {
            float w = Math.min(1F, Math.min(attackFrame / 2F, (attack.frames() - 1 - attackFrame) / 3F));
            geo.sample(attack, attackFrame, false, other);
            geo.blend(pose, other, w);
            busy = Math.max(busy, 0.6F * w);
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
                // Une fois à terre, le corps se relâche.
                float mou = smooth((frame / Math.max(1, death.frames() - 1) - 0.55F) / 0.45F);
                if (souple != null && mou > 0F) {
                    geo.sample(death, death.frames() - 1, false, other);
                    souple.affaisse(pose, other, mou);
                }
            }
            plain = entity.deathTime > 12;
        }

        // Regard : la tête suit ce qu'il regarde (plus du tout une fois mort).
        if (entity.poseVue().equals("dort")) busy = Math.max(busy, held);
        float follow = (1F - dead) * (1F - busy);
        if (souple != null) {
            courbe(entity, (1F - dead) * (1F - held));
            if (follow > 0F) {
                // Le cou fait une partie du chemin, la tête le reste.
                float yaw = entity.mouvement.lacet(partialTick) * Mth.DEG_TO_RAD * follow, pitch = entity.mouvement.tangage(partialTick) * Mth.DEG_TO_RAD * follow;
                turn(neck, 0.35F * yaw, 0.3F * pitch, 0F);
                turn(head, 0.5F * yaw, 0.55F * pitch, 0F);
            }
            return;
        }
        if (follow > 0F) {
            float yaw = Mth.clamp(netHeadYaw, -40F, 40F) * Mth.DEG_TO_RAD * follow;
            float pitch = Mth.clamp(headPitch, -25F, 25F) * Mth.DEG_TO_RAD * follow;
            turn(head, yaw, pitch, 0F);
        }
    }

    /** Repos, marche, course (plus il va vite, plus la course prend le dessus). Rend la part de mouvement, de 0 à 1. */
    private float allureRigide(Rat entity, MobGeo.Anim idle, float limbSwing, float limbSwingAmount, float ageInTicks) {
        geo.sample(idle, ageInTicks * FPS, true, pose);
        float pace = limbSwingAmount * entity.allure();
        float moving = smooth(pace / 0.08F);
        if (moving > 0F) {
            float distance = limbSwing / 4F / Math.max(0.05F, entity.getScale());
            float run = smooth((pace - 0.35F) / 0.3F);
            MobGeo.Anim walk = geo.anim("marche"), gallop = geo.anim("course");
            if (walk != null && run < 1F) {
                geo.sample(walk, distance / entity.walkCycle() * (walk.frames() - 1), true, other);
                geo.blend(pose, other, moving);
            }
            if (gallop != null && run > 0F) {
                geo.sample(gallop, distance / entity.runCycle() * (gallop.frames() - 1), true, other);
                geo.blend(pose, other, moving * run);
            }
        }
        return moving;
    }

    /**
     * Repos, marche, trot, galop. L'allure dépend de la vitesse et de la hauteur des pattes, comme chez les vrais animaux ;
     * les trois partagent le même pas, donc on passe de l'une à l'autre sans que les pattes s'emmêlent.
     */
    private float allureSouple(Rat entity, MobGeo.Anim idle, float ageInTicks) {
        geo.sample(idle, (ageInTicks + entity.getId() * 37 % 400) * FPS, true, pose);
        MobGeo.Anim walk = geo.anim("marche"), trot = geo.anim("trot"), gallop = geo.anim("course");
        if (walk == null || gallop == null) return 0F;
        float scale = Math.max(0.05F, entity.getScale()), leg = Math.max(0.05F, souple.jambe * scale);
        float pace = entity.mouvement.vitesse(partialTick) * 20F / Mth.sqrt(9.8F * leg);
        float moving = smooth(pace / 0.14F), jog = trot == null ? 0F : smooth((pace - 0.55F) / 0.25F);
        float run = smooth(trot == null ? (pace - 0.7F) / 0.4F : (pace - 1.1F) / 0.35F);
        float cycle = Mth.lerp(run, trot == null ? walk.distance() : Mth.lerp(jog, walk.distance(), trot.distance()), gallop.distance()) * scale;
        float phase = entity.mouvement.phase(partialTick, Math.max(0.02F, cycle), 0.11F / (float) Math.pow(leg, 0.35));
        if (moving <= 0F) return 0F;
        if (jog < 1F && run < 1F) mix(walk, phase, moving);
        if (jog > 0F && run < 1F) mix(trot, phase, moving * jog);
        if (run > 0F) mix(gallop, phase, moving * run);
        return moving;
    }

    private void mix(MobGeo.Anim anim, float phase, float weight) {
        geo.sample(anim, phase * (anim.frames() - 1), true, other);
        geo.blend(pose, other, weight);
    }

    /** Il se courbe dans les virages, se penche en courant, sa queue traîne derrière, et le coup reçu le secoue. */
    private void courbe(Rat entity, float part) {
        float turning = entity.mouvement.tour(partialTick), late = entity.mouvement.traine(partialTick);
        float bend = Mth.clamp(turning * 1.5F, -17F, 17F) * part * Mth.DEG_TO_RAD;
        float lean = Mth.clamp(turning * entity.mouvement.vitesse(partialTick) * 4F, -9F, 9F) * part * Mth.DEG_TO_RAD;
        turn(souple.bassin, -0.45F * bend, 0F, lean);
        turn(poitrine, bend, 0F, 0F);
        turn(neck, 0.7F * bend, 0F, -0.5F * lean);
        turn(head, 0.4F * bend, 0F, -0.4F * lean);
        float sway = Mth.clamp(late * 2.4F, -26F, 26F) * part * Mth.DEG_TO_RAD / Math.max(1F, tail.length * 0.5F);
        for (int bone : tail) turn(bone, -sway, 0F, 0F);
        if (entity.hurtTime > 0 && entity.deathTime == 0) {
            float hit = Mth.sin(Mth.PI * Mth.clamp((entity.hurtTime - partialTick) / 10F, 0F, 1F)) * part * Mth.DEG_TO_RAD;
            float side = entity.getId() % 2 == 0 ? 1F : -1F;
            turn(poitrine, 5F * side * hit, 5F * hit, 0F);
            turn(neck, 9F * side * hit, -12F * hit, 6F * side * hit);
            turn(head, 8F * side * hit, 9F * hit, 0F);
        }
    }

    private static float smooth(float t) {
        t = Mth.clamp(t, 0F, 1F);
        return t * t * (3F - 2F * t);
    }

    /** Ajoute une rotation (lacet, tangage, roulis) à un os, par-dessus sa pose. */
    private void turn(int bone, float yaw, float pitch, float roll) {
        if (bone < 0) return;
        int o = bone * 7 + 3;
        look.rotationYXZ(yaw, pitch, roll);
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
        if (souple != null) {
            souple.dessine(finesse, pose, head, headScale, bone -> !hidden[bone] && (bone != collar || collarShown), poseStack.last(), buffer, packedLight, overlay, color, false);
            return;
        }
        for (int root : geo.roots) draw(root, geo.quads, poseStack, buffer, packedLight, overlay, color);
    }

    /** Vrai si ce modèle a des taches lumineuses. */
    public boolean glows() {
        if (souple != null) return souple.luit;
        for (float[] faces : geo.glow) if (faces.length > 0) return true;
        return false;
    }

    /** Les taches lumineuses, dessinées une 2e fois en pleine lumière. */
    public void renderGlow(PoseStack poseStack, VertexConsumer buffer, int color) {
        if (souple != null) {
            souple.dessine(finesse, pose, head, headScale, bone -> !hidden[bone], poseStack.last(), buffer, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, color, true);
            return;
        }
        for (int root : geo.roots) draw(root, geo.glow, poseStack, buffer, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, color);
    }

    private void draw(int bone, float[][] faces, PoseStack poseStack, VertexConsumer buffer, int light, int overlay, int color) {
        if (hidden[bone]) return;
        if (bone == collar && !collarShown) return;
        int o = bone * 7;
        poseStack.pushPose();
        poseStack.translate(pose[o], pose[o + 1], pose[o + 2]);
        poseStack.mulPose(rotation.set(pose[o + 3], pose[o + 4], pose[o + 5], pose[o + 6]));
        if (bone == head && headScale != 1F) poseStack.scale(headScale, headScale, headScale);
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
