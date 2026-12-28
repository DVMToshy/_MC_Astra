package fr.pandoramc.mob.client;

import org.joml.Quaternionf;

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
 * Dessine le rat mutant. Dans une marée ({@link Maree}), chaque rat est suivi de plusieurs autres, dessinés seulement :
 * ils courent avec lui, puis grimpent et tournent autour du joueur englouti.
 */
public class RatMutantRenderer extends RatRenderer {
    /** Rats dessinés en plus pour chaque vrai rat ; leur taille par rapport à lui. */
    private static final float[] TAILLES = {0.74F, 0.82F, 0.76F, 0.7F};
    /** Leur place dans la vague : de côté, en hauteur, en arrière. */
    private static final float[][] VAGUE = {{0.5F, 0F, 0.75F}, {-0.45F, 0F, 1.25F}, {0.12F, 0.5F, 0.5F}, {-0.65F, 0F, 0.15F}};
    /** Durée des attaques jouées en boucle, en ticks. */
    private static final float MORSURE = 23F, GRIFFE = 25.5F;

    private final Quaternionf debout = new Quaternionf(), agrippe = new Quaternionf();
    // Place autour du joueur, calculée par autour().
    private float px, py, pz;
    private String anim = "course";
    private float temps;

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
        float masse = Mth.lerp(partial, rat.masseO, rat.masse), prise = doux(Mth.lerp(partial, rat.priseO, rat.prise));
        if (masse <= 0F || rat.deathTime > 0 || rat.previewAnim != null) {
            super.render(entity, yaw, partial, stack, buffer, light);
            return;
        }
        Player proie = prise > 0F && rat.level().getEntity(rat.proieVue) instanceof Player p ? p : null;
        if (proie == null) {
            prise = 0F;
            super.render(entity, yaw, partial, stack, buffer, light);
        }
        Minecraft mc = Minecraft.getInstance();
        boolean moi = proie != null && proie == mc.player && !mc.gameRenderer.getMainCamera().isDetached();
        Vec3 vers = proie == null ? Vec3.ZERO : proie.getPosition(partial).subtract(rat.getPosition(partial));
        float t = rat.tickCount + partial, corps = Mth.rotLerp(partial, rat.yBodyRotO, rat.yBodyRot), taille = rat.getScale() / rat.grandeur();
        debout.rotationY(-corps * Mth.DEG_TO_RAD);

        float bo = rat.yBodyRotO, b = rat.yBodyRot, to = rat.yHeadRotO, te = rat.yHeadRot, xo = rat.xRotO, x = rat.getXRot();
        rat.yBodyRotO = rat.yBodyRot = rat.yHeadRotO = rat.yHeadRot = rat.xRotO = 0F;
        rat.setXRot(0F);
        try {
            int i = rat.placeVue;
            // Très nombreux, ils n'ont pas besoin d'autant de renforts.
            int suite = rat.placesVues > 9 && i % 2 == 1 ? 2 : TAILLES.length;
            for (int n = proie == null ? 0 : -1; n < suite; n++) {
                float s = n < 0 ? 1F : TAILLES[n] * doux(masse * 1.6F - 0.15F * n);
                if (s <= 0.02F) continue;
                float vx = 0F, vy = 0F, vz = 0F;
                if (n >= 0) {
                    float cote = VAGUE[n][0] * (i % 2 == 0 ? 1F : -1F), arriere = VAGUE[n][2] + 0.12F * Mth.sin(t * 0.11F + i * 1.7F + n);
                    float sin = Mth.sin(corps * Mth.DEG_TO_RAD), cos = Mth.cos(corps * Mth.DEG_TO_RAD);
                    vx = (cote * cos + arriere * sin) * taille;
                    vz = (cote * sin - arriere * cos) * taille;
                    vy = VAGUE[n][1] * masse * (1F + 0.12F * Mth.sin(t * 0.16F + i)) * taille;
                }
                if (prise > 0F) {
                    if (!autour(n, i, rat.placesVues, t, taille, moi)) continue;
                    vx = Mth.lerp(prise, vx, (float) vers.x + px);
                    vy = Mth.lerp(prise, vy, (float) vers.y + py);
                    vz = Mth.lerp(prise, vz, (float) vers.z + pz);
                }
                if (prise < 0.35F) {
                    boolean court = rat.walkAnimation.speed(partial) > 0.45F;
                    anim = court ? "course" : "marche";
                    float distance = rat.walkAnimation.position(partial) / 4F / Math.max(0.05F, rat.getScale() * Math.max(0.3F, s));
                    temps = court ? distance / rat.runCycle() * 13F / 1.2F : distance / rat.walkCycle() * 27F / 1.2F;
                    temps += 5F * n + 3F * i;
                }
                stack.pushPose();
                stack.translate(vx, vy, vz);
                stack.mulPose(prise > 0F ? debout.slerp(agrippe, prise, new Quaternionf()) : debout);
                stack.scale(s, s, s);
                rat.previewAnim = anim;
                rat.previewTicks = temps;
                super.render(rat, 0F, partial, stack, buffer, light);
                stack.popPose();
            }
        } finally {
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

    /**
     * Place du rat {@code n} (-1 : le vrai) autour du joueur : au pied, agrippé au corps, en ronde autour du tas, ou sur
     * les épaules. Faux s'il ne faut pas le dessiner ({@code moi} : vu par les yeux du joueur englouti).
     */
    private boolean autour(int n, int i, int places, float t, float taille, boolean moi) {
        float pas = Mth.TWO_PI / places, angle = i * pas, sens = i % 2 == 0 ? 1F : -1F;
        float rayon, haut, pente, cap;
        switch (n) {
            // Dressé contre lui, les pattes arrière au sol.
            case -1 -> {
                rayon = 0.8F + 0.04F * Mth.sin(t * 0.19F + i * 2F);
                haut = 0.3F;
                pente = 38F + 5F * Mth.sin(t * 0.15F + i);
                cap = 10F * Mth.sin(t * 0.08F + i * 1.3F);
                attaque(t + i * 17F);
            }
            // Agrippé au corps, il monte et redescend.
            case 0 -> {
                angle += pas * 0.5F + 0.35F * Mth.sin(t * 0.021F + i);
                rayon = 0.4F;
                haut = 0.86F + 0.2F * Mth.sin(t * 0.06F + i * 2.1F);
                pente = 80F;
                cap = 28F * Mth.sin(t * 0.045F + i * 1.9F);
                if (i % 2 == 0) attaque(t * 1.1F + i * 11F);
                else boucle("marche", t * 1.6F + i * 7F);
            }
            // En ronde autour du tas, au sol.
            case 1 -> {
                angle += pas * 0.5F + t * 0.032F;
                rayon = 1.62F + 0.12F * (i % 3);
                haut = 0F;
                pente = 0F;
                cap = -90F;
                boucle("marche", t * 0.032F * rayon / (0.39F * 1.4F * TAILLES[1]) * 27F / 1.2F + i * 5F);
            }
            // Par-dessus les autres, vers lui.
            case 2 -> {
                angle += pas * 0.5F + 0.2F * Mth.sin(t * 0.03F + i * 1.1F);
                rayon = 0.98F + 0.1F * Mth.sin(t * 0.07F + i);
                haut = 0.5F;
                pente = 42F;
                cap = 22F * sens * Mth.sin(t * 0.05F + i);
                if (i % 3 == 0) attaque(t + i * 23F);
                else boucle("marche", t * 1.4F + i * 9F);
            }
            // Sur les épaules : un sur trois.
            default -> {
                if (i % 3 != 0 || moi) return false;
                angle += 0.6F + t * 0.018F * sens;
                rayon = 0.38F;
                haut = 1.32F;
                pente = 66F;
                cap = 35F * Mth.sin(t * 0.05F + i);
                attaque(t * 1.15F + i * 29F);
            }
        }
        // Par ses propres yeux, ils restent assez loin pour ne pas couper l'image.
        if (moi && n != 1) rayon += n == 0 ? 0.28F : 0.12F;
        px = Mth.cos(angle) * rayon;
        py = haut * (n < 0 ? taille : 1F);
        pz = Mth.sin(angle) * rayon;
        agrippe.rotationY(Mth.HALF_PI - angle).rotateX(pente * Mth.DEG_TO_RAD).rotateY(Mth.PI + cap * Mth.DEG_TO_RAD);
        return true;
    }

    /** Une morsure, puis un coup de griffe, sans arrêt. */
    private void attaque(float t) {
        t = Mth.positiveModulo(t, MORSURE + GRIFFE);
        if (t < MORSURE) boucle("morsure", t);
        else boucle("griffe", t - MORSURE);
    }

    private void boucle(String nom, float t) {
        anim = nom;
        temps = t;
    }
}
