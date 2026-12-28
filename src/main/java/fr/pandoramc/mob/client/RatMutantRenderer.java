package fr.pandoramc.mob.client;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;

import fr.pandoramc.mob.Maree;
import fr.pandoramc.mob.Rat;
import fr.pandoramc.mob.RatMutant;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * Dessine le rat mutant. Quand une marée ({@link Maree}) engloutit un joueur, chaque rat prend sa place sur lui selon
 * leur nombre : la moitié se dresse contre ses jambes, les autres grimpent dans les intervalles, un sur trois jusqu'aux
 * épaules. Si l'un d'eux meurt, les autres se répartissent de nouveau.
 */
public class RatMutantRenderer extends RatRenderer {
    /** Durée des attaques jouées en boucle, en ticks. */
    private static final float MORSURE = 23F, GRIFFE = 25.5F;

    private final Quaternionf debout = new Quaternionf(), agrippe = new Quaternionf(), avant = new Quaternionf();
    private final Vector3f place = new Vector3f(), placeAvant = new Vector3f();

    public RatMutantRenderer(EntityRendererProvider.Context context) {
        super(context, RatMutant.ID, RatMutant.COLORS, 0.35F);
    }

    private static float doux(float t) {
        t = Mth.clamp(t, 0F, 1F);
        return t * t * (3F - 2F * t);
    }

    @Override
    public void render(Rat entity, float yaw, float partial, PoseStack stack, MultiBufferSource buffer, int light) {
        RatMutant rat = (RatMutant) entity;
        float prise = doux(Mth.lerp(partial, rat.priseO, rat.prise));
        if (prise <= 0F || rat.deathTime > 0 || rat.previewAnim != null || !(rat.level().getEntity(rat.proieVue) instanceof Player proie)) {
            super.render(entity, yaw, partial, stack, buffer, light);
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        boolean moi = proie == mc.player && !mc.gameRenderer.getMainCamera().isDetached();
        float t = rat.tickCount + partial, taille = rat.getScale() / rat.grandeur();
        autour(rat.placeVue, rat.placesVues, t, taille, moi, place, agrippe);
        float passage = doux(Mth.lerp(partial, rat.passageO, rat.passage));
        if (passage < 1F) {
            autour(rat.placeAvant, rat.placesAvant, t, taille, moi, placeAvant, avant);
            placeAvant.lerp(place, passage, place);
            avant.slerp(agrippe, passage, agrippe);
        }
        Vec3 vers = proie.getPosition(partial).subtract(rat.getPosition(partial));
        debout.rotationY(-Mth.rotLerp(partial, rat.yBodyRotO, rat.yBodyRot) * Mth.DEG_TO_RAD).slerp(agrippe, prise);

        float bo = rat.yBodyRotO, b = rat.yBodyRot, to = rat.yHeadRotO, te = rat.yHeadRot, xo = rat.xRotO, x = rat.getXRot();
        rat.yBodyRotO = rat.yBodyRot = rat.yHeadRotO = rat.yHeadRot = rat.xRotO = 0F;
        rat.setXRot(0F);
        // Une morsure, puis un coup de griffe, sans arrêt, chacun à son rythme.
        float a = Mth.positiveModulo(t + rat.placeVue * 17F, MORSURE + GRIFFE);
        rat.previewAnim = a < MORSURE ? "morsure" : "griffe";
        rat.previewTicks = a < MORSURE ? a : a - MORSURE;
        stack.pushPose();
        stack.translate(((float) vers.x + place.x) * prise, ((float) vers.y + place.y) * prise, ((float) vers.z + place.z) * prise);
        stack.mulPose(debout);
        try {
            super.render(rat, 0F, partial, stack, buffer, light);
        } finally {
            stack.popPose();
            rat.previewAnim = null;
            rat.previewTicks = 0F;
            rat.yBodyRotO = bo;
            rat.yBodyRot = b;
            rat.yHeadRotO = to;
            rat.yHeadRot = te;
            rat.xRotO = xo;
            rat.setXRot(x);
        }
    }

    /** Position et orientation du rat à cette place, par rapport aux pieds du joueur ({@code moi} : vu par ses yeux). */
    private static void autour(int i, int places, float t, float taille, boolean moi, Vector3f ou, Quaternionf sens) {
        int auPied = Maree.auPied(places), dessus = places - auPied;
        float angle = (float) Maree.angle(i, places), rayon, haut, pente, cap;
        if (i % 2 == 0) {
            // Dressé contre lui, les pattes arrière au sol.
            rayon = 0.8F + 0.06F * Math.max(0, auPied - 5) + 0.04F * Mth.sin(t * 0.19F + i * 2F);
            haut = 0.3F;
            pente = 38F + 5F * Mth.sin(t * 0.15F + i);
            cap = 9F * Mth.sin(t * 0.08F + i * 1.3F);
        } else if (i / 2 % 3 != 2) {
            // Agrippé au corps, il monte et redescend un peu.
            angle += 0.12F * Mth.sin(t * 0.05F + i);
            rayon = 0.38F + 0.06F * Math.max(0, dessus - 4);
            haut = 0.84F + 0.1F * Mth.sin(t * 0.09F + i * 2.1F);
            pente = 79F;
            cap = 13F * Mth.sin(t * 0.07F + i * 1.9F);
        } else {
            // Monté jusqu'aux épaules.
            angle += 0.15F * Mth.sin(t * 0.04F + i);
            rayon = 0.4F + 0.05F * Math.max(0, dessus - 4);
            haut = 1.2F + 0.06F * Mth.sin(t * 0.08F + i);
            pente = 70F;
            cap = 16F * Mth.sin(t * 0.06F + i);
        }
        // Par ses propres yeux, ceux qui grimpent restent assez loin pour ne pas couper l'image.
        if (moi) rayon += i % 2 == 0 ? 0.12F : 0.3F;
        ou.set(Mth.cos(angle) * rayon, haut * (i % 2 == 0 ? taille : 1F), Mth.sin(angle) * rayon);
        sens.rotationY(Mth.HALF_PI - angle).rotateX(pente * Mth.DEG_TO_RAD).rotateY(Mth.PI + cap * Mth.DEG_TO_RAD);
    }
}
