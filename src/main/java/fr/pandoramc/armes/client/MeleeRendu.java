package fr.pandoramc.armes.client;

import java.util.EnumMap;
import java.util.Map;
import java.util.WeakHashMap;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;

import fr.pandoramc.armes.Melee;
import fr.pandoramc.articulation.client.Genou;
import fr.pandoramc.coma.client.ComaClient;
import fr.pandoramc.loot.SearchAnim;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Gestes des armes de {@link Melee}. Un coup est décrit une seule fois, pour un droitier : x = sa droite, y = le haut,
 * z = devant, en pixels depuis le milieu des épaules. La vue des autres et la 1re personne en viennent toutes les deux.
 * Les coups d'une arme s'enchaînent, l'un après l'autre.
 */
public final class MeleeRendu {
    private static final float DEG = Mth.DEG_TO_RAD, PX = 1 / 16F;
    /** Taille des armes en main, et des poings (1 pixel de bras = 3 unités du modèle). */
    private static final float ECH = 0.72F, ECH_POING = 1 / 3F;
    /** Temps pendant lequel un coup de plus continue l'enchaînement, et pendant lequel on garde les poings levés, en ticks. */
    private static final int SUITE = 30;

    /** Un moment du geste : main, direction de la pointe, direction du tranchant, rotation du buste (épaule droite en arrière si positif). */
    private static float[] k(double t, double x, double y, double z, double dx, double dy, double dz, double ex, double ey, double ez, double tour) {
        return new float[]{(float) t, (float) x, (float) y, (float) z, (float) dx, (float) dy, (float) dz, (float) ex, (float) ey, (float) ez, (float) tour};
    }

    // ---------------------------------------------------------------- les coups

    /** De droite à gauche, à plat. */
    private static final float[][] REVERS_D = {
            k(.15, 6.5, -1.5, -1, .5, .7, -.7, -.2, .6, .8, 50), k(.27, 6.5, -3.5, 4.5, 1, .1, .25, -.3, 0, 1, 22), k(.34, 2, -4, 8.5, .05, 0, 1, -1, 0, 0, -5),
            k(.43, -3, -4, 7, -.9, .05, .4, -.4, 0, -1, -30), k(.58, -5, -2, 3.5, -.6, .55, -.6, -.3, .3, -.9, -42)};
    /** De gauche à droite, à plat. */
    private static final float[][] REVERS_G = {
            k(.17, -4.5, -2, 2.5, -.6, .65, -.5, .2, .5, .8, -42), k(.28, -3.5, -3.5, 6.5, -1, .1, .25, .3, 0, 1, -28), k(.35, 1, -4, 8.5, -.05, 0, 1, 1, 0, 0, 0),
            k(.45, 6, -4, 5, 1, .1, .2, .2, 0, -1, 26), k(.6, 7, -3, 1, .7, .35, -.5, -.3, .2, -.9, 42)};
    /** Par-dessus la tête, abattu devant soi. */
    private static final float[][] ABATTU = {
            k(.2, 3, 5.5, -.5, .15, .35, -1, 0, 1, .35, 16), k(.31, 2.5, 5, 5, .05, 1, .2, 0, -.2, 1, 6), k(.38, 1.5, -2, 8.5, 0, .1, 1, 0, -1, .1, -4),
            k(.45, 1, -7, 7, 0, -.55, .85, 0, -.85, -.55, -10), k(.6, 1, -6.6, 7.2, 0, -.45, .9, 0, -.9, -.45, -10)};
    /** En biais, du haut à droite vers le bas à gauche. */
    private static final float[][] BIAIS_D = {
            k(.15, 6, 4, -1.5, .4, .7, -.6, -.3, .6, .8, 46), k(.25, 5, 2, 5.5, .6, .65, .5, -.6, -.4, 1, 20), k(.33, 1, -3, 8.5, -.1, 0, 1, -.7, -.7, 0, -8),
            k(.42, -3.5, -7, 5.5, -.8, -.45, .4, -.4, -.6, -.5, -32), k(.58, -4.5, -7.5, 4, -.9, -.3, .1, -.2, -.6, -.7, -38)};
    /** En biais, du haut à gauche vers le bas à droite. */
    private static final float[][] BIAIS_G = {
            k(.17, -4, 3.5, 2.5, -.5, .7, -.5, .3, .5, .8, -38), k(.27, -2.5, 1.5, 7, -.6, .6, .5, .6, -.4, 1, -22), k(.35, 1.5, -3, 8.5, .1, 0, 1, .7, -.7, 0, 0),
            k(.45, 6, -7, 4, .8, -.45, .35, .4, -.6, -.5, 26), k(.6, 6.8, -7.4, 2, .9, -.35, 0, .2, -.6, -.7, 34)};
    /** Droit devant, la pointe la première. */
    private static final float[][] ESTOC = {
            k(.2, 6.5, -6, -4, -.3, .15, 1, -1, 0, -.3, 46), k(.34, 2.5, -3.5, 8, -.12, .05, 1, -1, 0, -.1, -16), k(.48, 2.5, -3.5, 8.4, -.12, .03, 1, -1, 0, -.1, -18)};
    /** Crochet : la lame passe derrière la cible et revient vers soi. */
    private static final float[][] CROCHET = {
            k(.16, 8, -1, 0, .9, .4, .1, 0, 0, 1, 46), k(.3, 5, -2.5, 7.5, .4, .15, 1, -1, 0, .4, 10), k(.4, 0, -4, 7.5, -.35, 0, 1, -1, 0, -.3, -18),
            k(.52, -3, -5.5, 3.5, -.7, -.1, .7, -.7, -.1, -.7, -34), k(.62, -3.5, -6, 2.5, -.7, -.1, .6, -.6, -.1, -.7, -36)};
    /** Un tour au-dessus de la tête, puis abattu. */
    private static final float[][] MOULINET = {
            k(.1, 6, 1, 3, .5, .9, .2, 0, 0, 1, 26), k(.18, 4.5, 5, 3.5, .2, .8, .6, 0, 0, 1, 20), k(.26, 2, 6, 2, -.6, .8, .1, 0, 0, 1, 14), k(.34, 3, 6, -.5, -.1, .7, -.7, 0, .5, 1, 26),
            k(.42, 5.5, 5, 1, .7, .7, 0, 0, 0, 1, 30), k(.5, 3.5, 2, 7, .1, .8, .7, 0, -.7, .8, 6), k(.57, 1, -3.5, 8.5, -.1, -.05, 1, 0, -1, 0, -10), k(.68, -1.5, -7, 6, -.35, -.5, .8, 0, -.8, -.5, -24)};
    /** Direct du bras fort, et le même de l'autre bras (retourné au moment de dessiner). */
    private static final float[][] DIRECT = {k(.2, 5.5, -4, 1, -.1, .2, 1, 0, 1, 0, 24), k(.42, 1, -.5, 9.6, -.12, .02, 1, 0, 1, 0, -36), k(.55, 1, -.5, 9.4, -.12, .02, 1, 0, 1, 0, -36)};

    /**
     * Comment on tient une arme.
     * @param prise hauteur de la main forte sur le modèle ; @param ecart place de l'autre main par rapport à elle, 0 si l'arme se tient à une main
     */
    private record Tenue(float prise, float ecart, float[] garde, float[][]... coups) {}

    private static final float[] G_EPAULE = k(0, 4, -5, 5, .4, 1, -.15, -.4, .1, 1, 24), G_TRAVERS = k(0, 5, -4.5, 4.5, .65, .7, .3, -.4, 0, 1, 20), G_POINTE = k(0, 5.5, -8, 1.5, -.4, .3, 1, -1, 0, -.4, 32),
            G_MAIN = k(0, 5.5, -6.5, 4, -.05, .5, .85, 0, -.8, .5, 8), G_POING = k(0, 3.6, -4, 6, -.15, .5, 1, 0, 1, -.5, 12);

    private static final Map<Melee, Tenue> TENUES = new EnumMap<>(Map.of(
            Melee.BATTE, new Tenue(-4, -4, G_EPAULE, REVERS_D, REVERS_G),
            Melee.MASSE, new Tenue(0, -9, G_TRAVERS, ABATTU, REVERS_D),
            Melee.MACHETTE, new Tenue(-4, 0, G_MAIN, BIAIS_D, BIAIS_G),
            Melee.PIED_DE_BICHE, new Tenue(-3, 0, G_MAIN, ABATTU, REVERS_D, REVERS_G),
            Melee.ENGRENAGE, new Tenue(-4.5F, 0, G_MAIN, BIAIS_D, BIAIS_G, ABATTU),
            Melee.HACHE, new Tenue(-1, -8, G_TRAVERS, BIAIS_D, BIAIS_G),
            Melee.PELLE, new Tenue(-9, 10, G_POINTE, ESTOC, REVERS_D),
            Melee.POINGS, new Tenue(2, 0, G_POING, DIRECT, DIRECT),
            Melee.FAUCILLE, new Tenue(-4, 0, G_MAIN, CROCHET, BIAIS_G),
            Melee.FLEAU, new Tenue(-4, 0, G_MAIN, MOULINET, BIAIS_D)));
    private static final Map<Melee, Courbe[]> COURBES = new EnumMap<>(Melee.class);
    static {
        TENUES.forEach((m, t) -> {
            Courbe[] c = new Courbe[t.coups.length];
            for (int i = 0; i < c.length; i++) c[i] = new Courbe(t.garde, t.coups[i]);
            COURBES.put(m, c);
        });
    }

    /** Passe par tous les moments d'un coup sans à-coup, et sans jamais dépasser un extrême. */
    private static final class Courbe {
        final float[][] p, d;

        Courbe(float[] garde, float[][] coup) {
            int n = coup.length + 2;
            p = new float[n][];
            d = new float[n][11];
            p[0] = garde;
            System.arraycopy(coup, 0, p, 1, coup.length);
            p[n - 1] = garde.clone();
            p[n - 1][0] = 1;
            for (int i = 1; i < n - 1; i++) for (int j = 1; j < 11; j++) {
                float a = (p[i][j] - p[i - 1][j]) / (p[i][0] - p[i - 1][0]), b = (p[i + 1][j] - p[i][j]) / (p[i + 1][0] - p[i][0]);
                d[i][j] = a * b <= 0 ? 0 : 2 * a * b / (a + b);
            }
        }

        float[] a(float t) {
            int i = 0;
            while (i < p.length - 2 && t > p[i + 1][0]) i++;
            float h = p[i + 1][0] - p[i][0], u = Mth.clamp((t - p[i][0]) / h, 0, 1), u2 = u * u, u3 = u2 * u;
            float[] r = new float[11];
            for (int j = 1; j < 11; j++) r[j] = (2 * u3 - 3 * u2 + 1) * p[i][j] + (u3 - 2 * u2 + u) * h * d[i][j] + (3 * u2 - 2 * u3) * p[i + 1][j] + (u3 - u2) * h * d[i + 1][j];
            return r;
        }
    }

    // ---------------------------------------------------------------- suivi des joueurs

    private static final class Vue {
        @Nullable Melee arme;
        int coup, pris, dernier = -1000, avant;
        boolean frappe, siffle;
        @Nullable Matrix4f place;
        /** Ce qui tourne sur l'arme : angle et élan, en radians et radians par tick. */
        float tour, tourAvant, elan;
        @Nullable Chaine loin, pres;
    }

    private static final Map<LivingEntity, Vue> VUES = new WeakHashMap<>();

    private MeleeRendu() {}

    public static void register() {
        NeoForge.EVENT_BUS.register(MeleeRendu.class);
    }

    /** Ce joueur tient une de ces armes, dessinée par {@link Couche}. */
    public static boolean tient(LivingEntity e) {
        return e instanceof Player && Melee.de(e.getMainHandItem()) != null && SearchAnim.get(e.getId()) == null;
    }

    private static float doux(float t) {
        return ArcRendu.doux(t);
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.isPaused()) return;
        for (AbstractClientPlayer p : mc.level.players()) {
            Melee m = Melee.de(p.getMainHandItem());
            if (m == null) {
                VUES.remove(p);
                continue;
            }
            Vue v = VUES.computeIfAbsent(p, e -> new Vue());
            if (v.arme != m) {
                v.arme = m;
                v.pris = p.tickCount;
                v.dernier = -1000;
                v.tour = v.tourAvant = v.elan = 0;
                Pend pend = PENDS.get(m);
                v.loin = pend == null ? null : new Chaine(pend);
                v.pres = pend == null ? null : new Chaine(pend);
            }
            v.tourAvant = v.tour;
            v.tour += v.elan;
            v.elan = v.elan < 0.02F ? 0 : v.elan * 0.94F;
            boolean frappe = p.swinging && p.swingingArm == InteractionHand.MAIN_HAND;
            if (frappe && (!v.frappe || p.swingTime < v.avant)) {
                v.coup = p.tickCount - v.dernier > SUITE + m.duree ? 0 : (v.coup + 1) % TENUES.get(m).coups.length;
                v.dernier = p.tickCount;
                v.siffle = true;
                if (m == Melee.FLEAU) bruit(p, SoundEvents.CHAIN_STEP, 0.7F, 0.9F);
            }
            // L'air déchiré, juste avant que l'arme arrive.
            if (v.siffle && p.tickCount - v.dernier >= m.duree * 0.24F) {
                v.siffle = false;
                if (ROUES.containsKey(m)) {   // l'élan du coup lance les roues, qui ralentissent ensuite toutes seules
                    v.elan = Math.min(1.3F, v.elan + 0.85F);
                    bruit(p, m == Melee.HACHE ? SoundEvents.GRINDSTONE_USE : SoundEvents.CHAIN_PLACE, 0.18F, 1.6F);
                }
                bruit(p, SoundEvents.PLAYER_ATTACK_SWEEP, 0.3F, 1.5F - m.duree * 0.04F);
            }
            v.frappe = frappe;
            v.avant = p.swingTime;
        }
    }

    private static void bruit(Player p, net.minecraft.sounds.SoundEvent son, float fort, float ton) {
        p.level().playLocalSound(p.getX(), p.getY() + 1.2, p.getZ(), son, SoundSource.PLAYERS, fort, ton * (0.94F + p.getRandom().nextFloat() * 0.12F), false);
    }

    private static boolean deux(LivingEntity e, Melee m) {
        return e.getOffhandItem().isEmpty() && (TENUES.get(m).ecart != 0 || m == Melee.POINGS);
    }

    /** Le coup est donné par l'autre poing. */
    private static boolean autrePoing(LivingEntity e, Melee m, Vue v) {
        return m == Melee.POINGS && v.coup == 1 && deux(e, m);
    }

    // ---------------------------------------------------------------- dessin

    /** Pointe vers {@code dir}, tranchant vers {@code fil}. */
    private static Quaternionf vers(Vector3f dir, Vector3f fil) {
        Vector3f y = new Vector3f(dir).normalize(), z = new Vector3f(fil).negate();
        z.sub(new Vector3f(y).mul(z.dot(y)));
        if (z.lengthSquared() < 1e-4F) z.set(Math.abs(y.x) < 0.9F ? 1 : 0, 0, Math.abs(y.x) < 0.9F ? 0 : 1).sub(new Vector3f(y).mul(y.x));
        z.normalize();
        Vector3f x = new Vector3f(y).cross(z);
        return new Quaternionf().setFromNormalized(new Matrix4f(x.x, x.y, x.z, 0, y.x, y.y, y.z, 0, z.x, z.y, z.z, 0, 0, 0, 0, 1));
    }

    /** L'arme, la main sur l'origine. */
    private static Matrix4f oriente(Vector3f main, Quaternionf q, float prise) {
        return new Matrix4f().translation(main).rotate(q).scale(ECH).translate(0, (8 - prise) * PX, 0);
    }

    private static void dessiner(ItemStack stack, Matrix4f m, PoseStack pose, MultiBufferSource buffers, int light) {
        Minecraft mc = Minecraft.getInstance();
        pose.pushPose();
        pose.mulPose(m);
        mc.getItemRenderer().renderStatic(stack, ItemDisplayContext.NONE, light, OverlayTexture.NO_OVERLAY, pose, buffers, mc.level, 0);
        pose.popPose();
    }

    private static boolean slim(LivingEntity e) {
        return e instanceof AbstractClientPlayer a && a.getSkin().model() == PlayerSkin.Model.SLIM;
    }

    /** Un vecteur du geste dans le repère du modèle du joueur, tourné de {@code penche} vers là où il regarde. */
    private static Vector3f corps(float[] c, int i, float s, float penche) {
        return new Vector3f(-s * c[i], -c[i + 1], -c[i + 2]).rotateX(penche);
    }

    /** Part du geste dans la pose : 0 au début et à la fin du coup. */
    private static float plein(float coup) {
        return Math.min(1, coup * 9) * (1 - doux((coup - 0.72F) / 0.28F));
    }

    /** Appelé à la fin de HumanoidModel.setupAnim. */
    public static void pose(HumanoidModel<?> model, LivingEntity e) {
        if (DeuxMainsClient.dessineBras() || !tient(e)) return;
        Vue v = VUES.get(e);
        Melee m = Melee.de(e.getMainHandItem());
        if (v == null || v.arme != m) return;
        Tenue tenue = TENUES.get(m);
        boolean droitier = e.getMainArm() == HumanoidArm.RIGHT, deux = deux(e, m), poings = m == Melee.POINGS;
        float s = droitier ? 1 : -1, paume = slim(e) ? 0.5F : 1, part = ArcRendu.partiel();
        ModelPart main = droitier ? model.rightArm : model.leftArm, autre = droitier ? model.leftArm : model.rightArm;
        // À une main, l'arme suit le bras, la pointe devant et un peu relevée.
        Quaternionf porte = vers(new Vector3f(0.05F * s, -0.32F, -1), new Vector3f(0, 1, -0.3F));
        if (model.swimAmount > 0 || e.isFallFlying() || e.isSleeping() || ComaClient.couche(e)) {
            v.place = place(main, s, paume, porte, tenue.prise);
            return;
        }
        float coup = model.attackTime, plein = coup > 0 ? plein(coup) : 0;
        if (coup > 0) {   // Minecraft a commencé son propre coup : on repart du corps droit
            model.body.yRot = 0;
            main.x = -5 * s;
            autre.x = 5 * s;
            main.z = autre.z = 0;
            main.setRotation(0, 0, 0);
            autre.setRotation(0, 0, 0);
        }
        float[] c = coup > 0 ? COURBES.get(m)[v.coup].a(coup) : tenue.garde;
        float w = deux && !poings ? 1 : plein;
        if (poings) w = Math.max(w, 1 - doux((e.tickCount + part - v.dernier - SUITE + 8) / 8));   // les poings restent levés un moment
        if (w < 1) {
            main.xRot = main.xRot * 0.5F + (poings ? 0 : 0.1F);
            main.zRot = s * 0.09F;
            Genou.coude(main, poings ? 0.25F : 0.5F);
            if (poings && deux) Genou.coude(autre, 0.25F);
        }
        Quaternionf q = porte;
        if (w > 0) {
            boolean gauche = coup > 0 && autrePoing(e, m, v);
            float t = gauche ? -s : s, penche = model.head.xRot * 0.7F * plein, epaule = main.y;
            float marche = Mth.sin(e.walkAnimation.position(part) * 0.6662F) * Math.min(1, e.walkAnimation.speed(part)) * (1 - plein);
            Vector3f bas = new Vector3f(0, epaule + marche * 0.5F, 0);
            Vector3f cible = corps(c, 1, t, penche).add(bas), dir = corps(c, 4, t, penche), fil = corps(c, 7, t, penche);
            float angle = c[10] * DEG + marche * 0.08F, cos = Mth.cos(angle) * 5, sin = Mth.sin(angle) * 5;
            Quaternionf vise = vers(dir, fil);
            Vector3f seconde, coude = new Vector3f(-t, 0.9F, 0.5F), coude2 = new Vector3f(t, 1, 0.3F);
            if (poings) seconde = corps(tenue.garde, 1, -t, 0).add(bas);
            else if (deux) seconde = new Vector3f(0, tenue.ecart * ECH, 0).rotate(vise).add(cible);
            else seconde = new Vector3f(6.5F * s, epaule + 6.5F, 1.5F - 3 * plein);   // le bras libre fait contrepoids
            ModelPart fort = gauche ? autre : main, faible = gauche ? main : autre;
            boolean fortGauche = fort == model.leftArm;
            float w2 = deux ? w : w * 0.7F;
            model.body.yRot = Mth.lerp(w, model.body.yRot, t * angle);
            ArcRendu.bras(fort, fortGauche, new Vector3f(-t * cos, epaule, sin), cible, coude, paume, w);
            ArcRendu.bras(faible, !fortGauche, new Vector3f(t * cos, epaule, -sin), seconde, coude2, paume, w2);
            if (plein > 0 && !model.crouching && !model.riding) {
                // Un pas dans le coup, s'il est à l'arrêt.
                float a = plein * (1 - doux(e.walkAnimation.speed(part) * 2.5F)) * (poings ? 0.22F : 0.32F);
                ModelPart pied = t > 0 ? model.leftLeg : model.rightLeg, arriere = t > 0 ? model.rightLeg : model.leftLeg;
                pied.xRot -= a;
                arriere.xRot += a;
                arriere.yRot += t * a;
            }
            q = porte.slerp(vise, w);
        }
        v.place = place(main, s, paume, q, tenue.prise);
    }

    private static Vector3f paume(ModelPart bras, float s, float paume) {
        PoseStack ps = new PoseStack();
        bras.translateAndRotate(ps);
        float a = Genou.angle(bras), l = ArcRendu.AVANT_BRAS;
        return ps.last().pose().transformPosition(new Vector3f(-s * paume, Genou.COUDE + l * Mth.cos(a), l * Mth.sin(a)).mul(PX));
    }

    private static Matrix4f place(ModelPart bras, float s, float paume, Quaternionf q, float prise) {
        return oriente(paume(bras, s, paume), q, prise);
    }

    /** Le poing clouté au bout de ce bras, dans l'axe de l'avant-bras. */
    private static Matrix4f poing(ModelPart bras, boolean droit, boolean slim) {
        PoseStack ps = new PoseStack();
        bras.translateAndRotate(ps);
        return ps.last().pose().translate((droit ? -1 : 1) * (slim ? 0.5F : 1) * PX, Genou.COUDE * PX, 0).rotateX(Genou.angle(bras))
                .translate(0, (10 - Genou.COUDE) * PX, 0).scale(slim ? ECH_POING * 0.79F : ECH_POING, ECH_POING, ECH_POING);
    }

    /** Place de l'arme en main, pour PortClient. */
    static Matrix4f enMain(Player p, PlayerModel<?> model) {
        boolean droitier = p.getMainArm() == HumanoidArm.RIGHT;
        if (Melee.de(p.getMainHandItem()) == Melee.POINGS) return poing(droitier ? model.rightArm : model.leftArm, droitier, slim(p));
        Vue v = VUES.get(p);
        if (v != null && v.place != null) return new Matrix4f(v.place);
        return place(droitier ? model.rightArm : model.leftArm, droitier ? 1 : -1, slim(p) ? 0.5F : 1, vers(new Vector3f(0, -0.32F, -1), new Vector3f(0, 1, 0)), -4);
    }

    public static final class Couche extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
        public Couche(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
            super(parent);
        }

        @Override
        public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer p, float limbSwing, float limbSwingAmount,
                           float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
            Vue v = VUES.get(p);
            if (v == null || v.place == null || !tient(p) || PortClient.mainOccupee(p) || ComaClient.couche(p) || p.isInvisible()) return;
            ItemStack stack = p.getMainHandItem();
            Melee m = Melee.de(stack);
            if (m == Melee.POINGS) {
                boolean slim = slim(p), droitier = p.getMainArm() == HumanoidArm.RIGHT;
                if (droitier || deux(p, m)) dessiner(stack, poing(getParentModel().rightArm, true, slim), pose, buffers, light);
                if (!droitier || deux(p, m)) dessiner(stack, poing(getParentModel().leftArm, false, slim), pose, buffers, light);
            } else if (corps(m, v, v.place, partialTick, pose, buffers, light)) {
                if (v.loin == null) return;
                // Du repère du modèle à celui du monde, et retour.
                float corps = Mth.rotLerp(partialTick, p.yBodyRotO, p.yBodyRot) * DEG, sin = Mth.sin(corps), cos = Mth.cos(corps);
                Vec3 ici = p.getPosition(partialTick);
                Matrix4f monde = new Matrix4f(cos, 0, sin, 0, 0, -1, 0, 0, sin, 0, -cos, 0, 0, 1.501F, 0, 1).scale(0.9375F);
                v.loin.avance(monde, v.place, p.tickCount + partialTick, ici, ici.y, 0.3F, 0);
                v.loin.dessiner(monde, pose, buffers, light);
            } else {
                dessiner(stack, v.place, pose, buffers, light);
            }
        }
    }

    // ---------------------------------------------------------------- les pièces qui bougent

    /** Une roue de l'arme : sa pièce, le milieu de son axe (unités du modèle, depuis l'axe du manche), sa vitesse. Elle tourne autour de y, ou de x. */
    private record Roue(String piece, boolean surX, float y, float z, float vitesse) {}

    /**
     * Ce qui pend à l'arme (voir PEND dans armes.py) : point d'attache, nombre de morceaux, longueur d'un morceau, du dernier au milieu du bout.
     * @param croise un morceau sur deux tourné d'un quart de tour, comme une chaîne ; @param lourd part du bout dans les mouvements ; @param frein ce qui reste de l'élan par tick
     */
    private record Pend(String fil, String bout, float y, float z, int n, float maille, float fin, boolean croise, float lourd, float poids, float frein) {}

    /** La partie fixe des armes dessinées en plusieurs pièces. */
    private static final Map<Melee, String> CORPS = Map.of(Melee.FLEAU, "fleau_manche", Melee.ENGRENAGE, "melee_engrenage_corps", Melee.HACHE, "melee_hache_corps",
            Melee.BATTE, "melee_batte_corps", Melee.MACHETTE, "melee_machette_corps", Melee.FAUCILLE, "melee_faucille_corps");
    private static final Map<Melee, Roue[]> ROUES = Map.of(
            Melee.ENGRENAGE, new Roue[]{new Roue("melee_engrenage_roue1", false, 0, 0, 1), new Roue("melee_engrenage_roue2", false, 0, 0, -1.45F)},
            Melee.HACHE, new Roue[]{new Roue("melee_hache_scie", true, 12.2F, -4.1F, 1.2F)});
    private static final Map<Melee, Pend> PENDS = Map.of(
            Melee.FLEAU, new Pend("fleau_maillon", "fleau_cadenas", 6.3F, 0, 5, 1.6F, 3.6F, true, 0.85F, 0.035F, 0.93F),
            Melee.BATTE, new Pend("melee_batte_fil", "melee_batte_bout", 7, -1.5F, 3, 1.15F, 1.3F, true, 0.7F, 0.035F, 0.88F),
            Melee.MACHETTE, new Pend("melee_machette_fil", "melee_machette_bout", -9.1F, 0, 4, 1.25F, 0.8F, false, 0.5F, 0.022F, 0.78F),
            Melee.FAUCILLE, new Pend("melee_faucille_fil", "melee_faucille_bout", -8.4F, 0, 3, 1.2F, 1.3F, false, 0.7F, 0.035F, 0.9F));

    /** Dessine le corps de l'arme et ses roues ; faux si l'arme est d'un seul bloc. */
    private static boolean corps(Melee m, Vue v, Matrix4f place, float part, PoseStack pose, MultiBufferSource buffers, int light) {
        String corps = CORPS.get(m);
        if (corps == null) return false;
        Matrix4f unite = new Matrix4f(place).scale(PX);
        ArcRendu.piece(corps, unite, pose, buffers, light, OverlayTexture.NO_OVERLAY);
        for (Roue r : ROUES.getOrDefault(m, new Roue[0])) {
            float a = Mth.lerp(part, v.tourAvant, v.tour) * r.vitesse;
            Matrix4f q = new Matrix4f(unite).translate(0, r.y - 8, r.z);
            if (r.surX) q.rotateX(a);
            else q.rotateY(a);
            ArcRendu.piece(r.piece, q.translate(0, 8 - r.y, -r.z), pose, buffers, light, OverlayTexture.NO_OVERLAY);
        }
        return true;
    }

    /** Ce qui pend : de vrais poids, tirés par l'arme. Les points sont dans le monde. */
    private static final class Chaine {
        final Pend c;
        final int N;
        final Vec3[] p, o;
        private final Vector3f[] l;

        Chaine(Pend c) {
            this.c = c;
            N = c.n + 1;
            p = new Vec3[N + 1];
            o = new Vec3[N + 1];
            l = new Vector3f[N + 1];
        }

        float temps = -1000;

        void avance(Matrix4f monde, Matrix4f arme, float t, Vec3 ici, double sol, float rayon, float oeil) {
            float ech = monde.getScale(new Vector3f()).y * ECH * PX;
            Vector3f a = monde.transformPosition(arme.transformPosition(new Vector3f(0, (c.y - 8) * PX, c.z * PX)));
            Vec3 tete = ici.add(a.x, a.y, a.z);
            float dt = t - temps;
            if (p[0] == null || dt > 20 || dt < -1 || p[0].distanceToSqr(tete) > 9) {
                for (int i = 0; i <= N; i++) p[i] = o[i] = tete.add(0, -(i < N ? i * c.maille : (N - 1) * c.maille + c.fin) * ech, 0);
                temps = t;
                return;
            }
            if (dt <= 0) {   // redessiné pour la même image (ombres, inventaire) : la chaîne suit sans bouger
                Vec3 d = tete.subtract(p[0]);
                for (int i = 0; i <= N; i++) {
                    p[i] = p[i].add(d);
                    o[i] = o[i].add(d);
                }
                return;
            }
            temps = t;
            int pas = Math.max(1, Mth.ceil(dt / 0.1F));
            double h = dt / pas, g = c.poids * h * h, frein = Math.pow(c.frein, h);
            Vec3 depart = p[0];
            for (int n = 1; n <= pas; n++) {
                p[0] = depart.lerp(tete, n / (double) pas);
                for (int i = 1; i <= N; i++) {
                    Vec3 q = p[i];
                    p[i] = q.add(q.subtract(o[i]).scale(frein)).add(0, -g, 0);
                    o[i] = q;
                }
                for (int k = 0; k < 14; k++) for (int i = 0; i < N; i++) {
                    double l = (i < N - 1 ? c.maille : c.fin) * ech;
                    Vec3 d = p[i + 1].subtract(p[i]);
                    double f = (d.length() - l) / Math.max(1e-6, d.length()), b = i == 0 ? 1 : i == N - 1 ? 1 - c.lourd : 0.5;   // le bout est lourd
                    p[i + 1] = p[i + 1].subtract(d.scale(f * b));
                    if (i > 0) p[i] = p[i].add(d.scale(f * (1 - b)));
                }
                for (int i = 1; i <= N; i++) {
                    double marge = i == N && c.lourd > 0.8F ? 0.1 : 0.03;
                    if (p[i].y < sol + marge) p[i] = new Vec3(p[i].x, sol + marge, p[i].z);
                    if (rayon > 0 && p[i].y < ici.y + 1.85) {   // autour du corps
                        double x = p[i].x - ici.x, z = p[i].z - ici.z, r = Math.sqrt(x * x + z * z), min = rayon + marge;
                        if (r < min && r > 1e-4) p[i] = new Vec3(ici.x + x / r * min, p[i].y, ici.z + z / r * min);
                    }
                    if (oeil > 0) {
                        Vec3 d = p[i].subtract(ici);
                        if (d.length() < oeil) p[i] = ici.add(d.normalize().scale(oeil));
                    }
                }
            }
            for (int i = 0; i <= N; i++) local(i, ici);
        }

        private void local(int i, Vec3 ici) {
            l[i] = p[i].subtract(ici).toVector3f();
        }

        void dessiner(Matrix4f monde, PoseStack pose, MultiBufferSource buffers, int light) {
            if (l[0] == null) return;
            Matrix4f retour = new Matrix4f(monde).invert();
            float ech = ECH * PX;
            Vector3f[] q = new Vector3f[N + 1];
            for (int i = 0; i <= N; i++) q[i] = retour.transformPosition(new Vector3f(l[i]));
            for (int i = 0; i < N; i++) {
                Vector3f d = new Vector3f(q[i + 1]).sub(q[i]).normalize();
                if (!d.isFinite()) return;
                Matrix4f m = new Matrix4f().translation(i < N - 1 ? new Vector3f(q[i]).add(q[i + 1]).mul(0.5F) : q[N]).rotate(new Quaternionf().rotationTo(new Vector3f(0, -1, 0), d));
                if (c.croise && (i % 2 == 1 || i == N - 1)) m.rotateY(Mth.HALF_PI);
                ArcRendu.piece(i < N - 1 ? c.fil : c.bout, m.scale(ech), pose, buffers, light, OverlayTexture.NO_OVERLAY);
            }
        }
    }

    // ---------------------------------------------------------------- 1re personne

    /** La main dans la vue, en blocs : le même geste, un peu plus loin et plus haut pour qu'on le voie. */
    private static Vector3f vue(float[] c, float s) {
        // Les coups qui finissent bas resteraient sous l'écran, ceux qui montent cacheraient tout avec le bras.
        float y = c[2] < -4 ? -0.44F + (c[2] + 4) * 0.022F : c[2] < 0 ? c[2] * 0.06F - 0.2F : c[2] * 0.04F - 0.2F;
        return new Vector3f(s * (c[1] * 0.065F + 0.1F), y, -(c[3] * 0.05F + 0.62F));
    }

    private static Vector3f axe(float[] c, int i, float s) {
        return new Vector3f(s * c[i], i == 4 && c[i + 1] < 0 ? c[i + 1] * 0.4F : c[i + 1], -c[i + 2]);
    }

    @SubscribeEvent
    public static void onMain(RenderHandEvent event) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || event.getHand() != InteractionHand.MAIN_HAND || p.isScoping() || SearchAnim.get(p.getId()) != null) return;
        ItemStack stack = event.getItemStack();
        Melee m = Melee.de(stack);
        if (m == null) return;
        event.setCanceled(true);
        if (p.isInvisible()) return;
        Tenue tenue = TENUES.get(m);
        Vue v = VUES.get(p);
        boolean droitier = p.getMainArm() == HumanoidArm.RIGHT, enMain = v != null && v.arme == m && Melee.de(p.getMainHandItem()) == m, deux = deux(p, m);
        float s = droitier ? 1 : -1, part = event.getPartialTick(), coup = enMain ? event.getSwingProgress() : 0;
        // Minecraft baisse l'arme tant qu'elle recharge : on ne la baisse que pour en changer.
        float equip = enMain ? 1 - doux((p.tickCount + part - v.pris) / 6) : event.getEquipProgress();
        float[] c = coup > 0 ? COURBES.get(m)[v.coup].a(coup) : tenue.garde;
        PoseStack ps = new PoseStack();
        Matrix4f geste = PortClient.premierePersonne(ps, p, stack, (int) s, equip) ? new Matrix4f(ps.last().pose()) : new Matrix4f().translation(0, -0.9F * equip, 0);
        float baisse = -0.8F * equip;
        if (m == Melee.POINGS) {
            boolean gauche = coup > 0 && autrePoing(p, m, v);
            for (int i = 0; i < (deux ? 2 : 1); i++) {
                float cote = i == 0 ? s : -s;
                float[] a = gauche == (i == 1) ? c : tenue.garde;
                Vector3f main = geste.transformPosition(vue(a, cote).add(cote * 0.06F, 0.06F, 0)), epaule = new Vector3f(0.62F * cote, -1.15F + baisse, 0.05F);
                DeuxMainsClient.bras(event, p, cote > 0, main, epaule);
                Vector3f dir = new Vector3f(main).sub(epaule).normalize();
                boolean slim = slim(p);
                dessiner(stack, new Matrix4f().translation(main).rotate(new Quaternionf().rotationTo(new Vector3f(0, 1, 0), dir)).translate(0, 1.4F * PX, 0)
                        .scale(slim ? ECH_POING * 0.79F : ECH_POING, ECH_POING, ECH_POING), event.getPoseStack(), event.getMultiBufferSource(), event.getPackedLight());
            }
            return;
        }
        Vector3f main = vue(c, s);
        Quaternionf q = vers(axe(c, 4, s), axe(c, 7, s));
        Matrix4f arme = new Matrix4f(geste).mul(oriente(main, q, tenue.prise));
        if (enMain && corps(m, v, arme, part, event.getPoseStack(), event.getMultiBufferSource(), event.getPackedLight())) {
            if (v.pres != null) {
                Matrix4f monde = new Matrix4f().rotation(new Quaternionf().rotationYXZ(Mth.PI - p.getViewYRot(part) * DEG, -p.getViewXRot(part) * DEG, 0));
                Vec3 oeil = p.getEyePosition(part);
                v.pres.avance(monde, arme, p.tickCount + part, oeil, oeil.y - 1.6, 0, 0.4F);
                v.pres.dessiner(monde, event.getPoseStack(), event.getMultiBufferSource(), event.getPackedLight());
            }
        } else {
            dessiner(stack, arme, event.getPoseStack(), event.getMultiBufferSource(), event.getPackedLight());
        }
        DeuxMainsClient.bras(event, p, droitier, geste.transformPosition(new Vector3f(main)), new Vector3f(0.75F * s, -1.35F + baisse, -0.1F));
        if (deux) DeuxMainsClient.bras(event, p, !droitier, geste.transformPosition(new Vector3f(0, tenue.ecart * ECH * PX, 0).rotate(q).add(main)), new Vector3f(-0.6F * s, -1.35F + baisse, -0.2F));
    }
}
