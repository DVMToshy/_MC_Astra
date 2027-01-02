package fr.pandoramc.peche.client;

import java.util.Map;
import java.util.WeakHashMap;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import fr.pandoramc.armes.client.ArcRendu;
import fr.pandoramc.armes.client.DeuxMainsClient;
import fr.pandoramc.armes.client.PortClient;
import fr.pandoramc.coma.client.ComaClient;
import fr.pandoramc.loot.SearchAnim;
import fr.pandoramc.peche.Canne;
import fr.pandoramc.peche.CanneItem;
import fr.pandoramc.peche.Ligne;
import fr.pandoramc.peche.Ligne.Etat;
import fr.pandoramc.peche.Peche;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ComputeFovModifierEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;

/**
 * La canne dans les mains de chacun, vue par les autres et en 1re personne : elle fouette au lancer, plie vers le poisson,
 * la manivelle tourne. Le fil part du scion et va jusqu'au flotteur ou à la bouche du poisson. Les cotes viennent de objets.py.
 */
public final class PecheRendu {
    private static final float DEG = Mth.DEG_TO_RAD, PX = 1 / 16F;
    /** Cotes d'une canne, en unités : début du brin, scion, brins, main forte sous le moulinet. */
    private static final float BAS = 2, BOUT = 31, LB = (BOUT - BAS) / 12, PRISE = -5;
    private static final int N = 12;
    private static final float ECH3 = 0.74F, ECH1 = 0.70F;
    /** Durée du fouet au lancer, en ticks. */
    private static final float FOUET = 12;

    static final class Vue {
        /** Bras armé, ligne dehors, combat, prise qu'on montre : avant et maintenant. */
        float arme, armeO, dehors, dehorsO, lutte, lutteO, montre, montreO, pli, pliO, tour, tourO, penche, pencheO;
        int lance = -1000;
        boolean avait;
        @Nullable Matrix4f place;
        /** Le scion dans le monde, et l'image où il a été calculé. */
        @Nullable Vec3 bout;
        int clic;
    }

    private static final Map<LivingEntity, Vue> VUES = new WeakHashMap<>();
    private static double champ = 70;
    /** La ligne vient de rentrer : il faut relâcher le bouton avant de relancer. */
    private static boolean bloque;

    private PecheRendu() {}

    static @Nullable Vue vue(LivingEntity e) {
        return VUES.get(e);
    }

    /** Ce joueur a une canne en main, dessinée par {@link Couche}. */
    public static boolean tient(LivingEntity e) {
        return e instanceof Player && Canne.de(e.getMainHandItem()) != null && SearchAnim.get(e.getId()) == null && !NasseRendu.hisse(e);
    }

    /** Les deux mains sont prises par la canne. */
    public static boolean pleine(LivingEntity e) {
        Vue v = tient(e) ? VUES.get(e) : null;
        return v != null && (v.dehors > 0.5F || v.arme > 0.5F);
    }

    private static boolean arme(Player p) {
        return Ligne.mouline(p) && Ligne.de(p) == null;
    }

    private static float doux(float t) {
        return ArcRendu.doux(t);
    }

    private static float vers(float a, float b, float pas) {
        return a < b ? Math.min(b, a + pas) : Math.max(b, a - pas);
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.isPaused()) return;
        for (AbstractClientPlayer p : mc.level.players()) {
            if (Canne.de(p.getMainHandItem()) == null) {
                VUES.remove(p);
                continue;
            }
            Vue v = VUES.computeIfAbsent(p, k -> new Vue());
            Ligne l = Ligne.de(p);
            Etat e = l == null ? null : l.etat();
            if (l != null && !v.avait && e == Etat.VOL) v.lance = p.tickCount;
            if (l == null && v.avait && p == mc.player && mc.options.keyUse.isDown()) bloque = true;
            v.avait = l != null;
            v.armeO = v.arme;
            v.dehorsO = v.dehors;
            v.lutteO = v.lutte;
            v.montreO = v.montre;
            v.pliO = v.pli;
            v.tourO = v.tour;
            v.pencheO = v.penche;
            v.arme = arme(p) ? CanneItem.elan(p.getTicksUsingItem()) * 0.75F + 0.25F * Math.min(1, p.getTicksUsingItem() / 5F) : vers(v.arme, 0, 0.25F);
            v.dehors = vers(v.dehors, l != null ? 1 : 0, 0.14F);
            v.lutte = vers(v.lutte, e == Etat.COMBAT ? 1 : 0, 0.15F);
            v.montre = vers(v.montre, e == Etat.SORT ? 1 : 0, 0.1F);
            float pli = l == null ? 0 : e == Etat.SORT ? 0.35F : e == Etat.COMBAT ? l.tension() : Ligne.mouline(p) ? 0.12F : e == Etat.MORD ? 0.15F : 0.02F;
            float t = p.tickCount - v.lance;
            if (t < 8) pli = 0.5F * Mth.cos(t * 0.9F);
            v.pli += (pli - v.pli) * 0.45F;
            float penche = 0;
            if (e == Etat.COMBAT) {
                Vec3 d = l.position().subtract(p.position());
                penche = Mth.clamp(Mth.wrapDegrees(p.getYRot() - (float) Math.toDegrees(Math.atan2(-d.x, d.z))) / 35F, -1, 1);
            }
            v.penche += (penche - v.penche) * 0.25F;
            // Le moulinet : il tourne quand on ramène, et le frein cliquette quand le poisson prend du fil.
            boolean mouline = l != null && Ligne.mouline(p) && e != Etat.SORT && e != Etat.RENTRE && e != Etat.VOL;
            float vite = mouline ? 0.75F * Mth.clamp(1.25F - l.tension() * 0.6F, 0.25F, 1) : 0;
            v.tour += vite;
            boolean frein = e == Etat.COMBAT && !mouline && l.fuite() != 0 || e == Etat.VOL;
            if (mouline && (int) (v.tour / 1.3F) != (int) (v.tourO / 1.3F) || frein && ++v.clic % (e == Etat.VOL ? 1 : 2) == 0) {
                mc.level.playLocalSound(p.getX(), p.getEyeY(), p.getZ(), Peche.SON_CLIC.get(), SoundSource.PLAYERS, frein ? 0.3F : 0.22F, (frein ? 1.35F : 1) + 0.1F * mc.level.random.nextFloat(), false);
            }
            if (e == Etat.COMBAT && l.tension() > 0.78F && p.tickCount % 9 == 0) {
                mc.level.playLocalSound(p.getX(), p.getEyeY(), p.getZ(), Peche.SON_TENSION.get(), SoundSource.PLAYERS, 0.3F + 0.4F * (l.tension() - 0.78F), 0.7F + 0.6F * l.tension(), false);
            }
        }
        if (bloque && !mc.options.keyUse.isDown()) bloque = false;
    }

    @SubscribeEvent
    public static void onClic(InputEvent.InteractionKeyMappingTriggered event) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || !event.isUseItem() || !tient(p)) return;
        if (bloque) {
            event.setCanceled(true);
            event.setSwingHand(false);
        }
    }

    /** Ligne dehors, on fixe le flotteur : léger rapprochement. */
    @SubscribeEvent
    public static void onZoom(ComputeFovModifierEvent event) {
        Vue v = VUES.get(event.getPlayer());
        if (v != null && v.dehors > 0) event.setNewFovModifier(event.getNewFovModifier() * (1 - 0.16F * doux(v.dehors) * (1 - 0.6F * doux(v.lutte)) * (1 - doux(v.montre))));
    }

    @SubscribeEvent
    public static void onChamp(ViewportEvent.ComputeFov event) {
        if (event.usedConfiguredFov()) champ = event.getFOV();
    }

    // ---------------------------------------------------------------- la canne

    /** Repère de la canne : la main sur l'origine, le scion vers {@code dir}, le moulinet du côté {@code dessous}. {@code s} : 1 droitier, -1 gaucher. */
    private static Matrix4f place(Vector3f main, Vector3f dir, Vector3f dessous, float echelle, float s) {
        Vector3f y = new Vector3f(dir).normalize(), z = new Vector3f(dessous);
        z.sub(new Vector3f(y).mul(z.dot(y))).normalize();
        Vector3f x = new Vector3f(y).cross(z);
        return new Matrix4f(x.x, x.y, x.z, 0, y.x, y.y, y.z, 0, z.x, z.y, z.z, 0, main.x, main.y, main.z, 1).scale(s * echelle * PX, echelle * PX, echelle * PX).translate(0, -PRISE, 0);
    }

    /** Là où est la poignée de la manivelle, ou la main qui tire le fil à même la canne de fortune, en unités. */
    private static Vector3f manivelle(Canne c, float tour) {
        return switch (c) {
            case FORTUNE -> new Vector3f(1.2F, 1.5F - 4.5F * (0.5F - 0.5F * Mth.cos(tour)), 1.6F + 1.2F * Math.max(0, Mth.sin(tour)));
            case MOULINET -> new Vector3f(2.6F, -6.3F - 1.9F * Mth.sin(tour), 3.3F + 1.9F * Mth.cos(tour));
            case RENFORCEE -> new Vector3f(3.5F, -5.8F - 2.6F * Mth.sin(tour), 3.4F + 2.6F * Mth.cos(tour));
        };
    }

    /**
     * Dessine la canne, pliée vers {@code cible} (dans son repère), et renvoie la place du scion dans ce repère.
     */
    private static Vector3f dessiner(Canne c, Matrix4f place, @Nullable Vector3f cible, float pli, float tour, PoseStack pose, MultiBufferSource buffers, int light) {
        pose.pushPose();
        pose.mulPose(place);
        String nom = "canne_" + c.pieces + "_";
        int o = OverlayTexture.NO_OVERLAY;
        ArcRendu.piece(nom + "corps", new Matrix4f(), pose, buffers, light, o);
        if (c != Canne.FORTUNE) {
            float y = c == Canne.MOULINET ? -6.3F : -5.8F, z = c == Canne.MOULINET ? 3.3F : 3.4F;
            ArcRendu.piece(nom + "manivelle", new Matrix4f().translation(0, y, z).rotateX(tour).translate(0, -y, -z), pose, buffers, light, o);
        }
        // Le brin plie dans le plan qui passe par la prise, jamais plus que le fil ne le tire.
        Vector3f u = new Vector3f(0, 0, 1);
        float max = 1.9F;
        if (cible != null) {
            Vector3f d = new Vector3f(cible).sub(0, 14, 0);
            float cote = Mth.sqrt(d.x * d.x + d.z * d.z);
            if (cote > 0.5F) u.set(d.x / cote, 0, d.z / cote);
            max = (float) Mth.atan2(cote, d.y) * 0.95F;
        }
        float a = Mth.clamp(pli * (c == Canne.RENFORCEE ? 1.35F : 1.7F), -0.8F, Math.max(0.05F, max));
        Vector3f p = new Vector3f(0, BAS, 0), axe = new Vector3f(0, 1, 0).cross(u);
        for (int i = 0; i < N; i++) {
            float angle = a * (float) Math.pow((i + 0.5F) / N, 1.5);
            Quaternionf q = new Quaternionf().rotationAxis(angle, axe.x, axe.y, axe.z);
            Vector3f dir = q.transform(new Vector3f(0, LB, 0));
            ArcRendu.piece(nom + "brin_" + i, new Matrix4f().translation(new Vector3f(dir).mul(0.5F).add(p)).rotate(q), pose, buffers, light, o);
            p.add(dir);
        }
        pose.popPose();
        return p;
    }

    /** La position, la direction de la canne et le côté de son moulinet. */
    private record Tenue(Vector3f main, Vector3f dir) {
        static Tenue de(float s, float x, float y, float z, float dx, float dy, float dz) {
            return new Tenue(new Vector3f(s * x, y, z), new Vector3f(s * dx, dy, dz).normalize());
        }

        Tenue vers(Tenue b, float k) {
            return k <= 0 ? this : new Tenue(new Vector3f(main).lerp(b.main, k), new Vector3f(dir).lerp(b.dir, k).normalize());
        }
    }

    /** Le fouet du lancer : 0 canne en arrière, 1 canne devant. Renvoie -1 quand c'est fini. */
    private static float fouet(Player p, Vue v, float part) {
        float t = p.tickCount + part - v.lance;
        return t < 0 || t > FOUET ? -1 : t;
    }

    // ---------------------------------------------------------------- vue des autres

    private static boolean slim(LivingEntity e) {
        return e instanceof AbstractClientPlayer a && a.getSkin().model() == PlayerSkin.Model.SLIM;
    }

    /** Appelé à la fin de HumanoidModel.setupAnim. */
    public static void pose(HumanoidModel<?> model, LivingEntity e) {
        if (DeuxMainsClient.dessineBras() || !(e instanceof Player p) || !tient(e)) return;
        Vue v = VUES.get(p);
        if (v == null) return;
        float part = ArcRendu.partiel(), s = e.getMainArm() == HumanoidArm.RIGHT ? 1 : -1, paume = slim(e) ? 0.5F : 1;
        boolean droitier = s > 0;
        ModelPart main = droitier ? model.rightArm : model.leftArm, autre = droitier ? model.leftArm : model.rightArm;
        Canne canne = Canne.de(e.getMainHandItem());
        Vector3f dessous = new Vector3f(0, 1, 0);
        if (model.swimAmount > 0 || e.isFallFlying() || e.isSleeping() || ComaClient.couche(e)) {
            PoseStack ps = new PoseStack();
            main.translateAndRotate(ps);
            v.place = place(ps.last().pose().transformPosition(new Vector3f(-s * paume, 9.5F, 0).mul(PX)), new Vector3f(0, -0.2F, -1), dessous, ECH3, s);
            return;
        }
        float ep = main.y, arme = doux(Mth.lerp(part, v.armeO, v.arme)), dehors = doux(Mth.lerp(part, v.dehorsO, v.dehors)), lutte = doux(Mth.lerp(part, v.lutteO, v.lutte)),
                montre = doux(Mth.lerp(part, v.montreO, v.montre)), penche = Mth.lerp(part, v.pencheO, v.penche), tire = lutte * Mth.clamp(Mth.lerp(part, v.pliO, v.pli), 0, 1);
        // En pixels du modèle : y vers le bas, devant vers -z.
        Tenue t = Tenue.de(-s, 5, ep + 7.5F, -4, -0.12F, -1.1F, -1);
        t = t.vers(Tenue.de(-s, 3.2F, ep + 7, -5.5F, -0.05F, -0.62F, -1), dehors);
        t = t.vers(Tenue.de(-s, 2.6F, ep + 5.5F, -5.5F + 1.5F * tire, 0, -1.25F, -1 + 0.35F * tire), lutte);
        if (lutte > 0) t.dir.add(-penche * 0.75F * lutte, 0, 0).normalize();
        t = t.vers(Tenue.de(-s, 3.5F, ep + 4, -6, 0, -1.7F, -0.75F), montre);
        t = t.vers(Tenue.de(-s, 5.5F, ep - 2.5F, 0.5F, 0.15F, -0.9F, 1.1F), arme);
        float f = fouet(p, v, part), tour = 14 * dehors + 24 * arme;
        if (f >= 0) {
            float a = doux(f / 4), b = doux((f - 5) / 6);
            Tenue fin = t;
            t = Tenue.de(-s, 5.5F, ep - 2.5F, 0.5F, 0.15F, -0.9F, 1.1F).vers(Tenue.de(-s, 3.5F, ep + 1.5F, -7.5F, 0, -0.15F, -1), a).vers(fin, b);
            tour = Mth.lerp(b, Mth.lerp(a, 38, -10), tour);
        }
        // Le regard oriente la canne avec la tête.
        Quaternionf tete = new Quaternionf().rotationY(model.head.yRot * 0.8F);
        tete.transform(t.dir);
        v.place = place(new Vector3f(t.main).mul(PX), t.dir, dessous, ECH3, s);
        float angle = s * tour * DEG, cos = Mth.cos(angle) * 5, sin = Mth.sin(angle) * 5;
        model.body.yRot = angle;
        float recule = 0.16F * tire;
        if (!model.crouching && !model.riding && recule > 0) {   // il se penche en arrière quand ça tire
            model.body.xRot = -recule;
            model.body.z = 12 * Mth.sin(recule);
            model.body.y = 12 - 12 * Mth.cos(recule);
            model.head.z = model.hat.z = 12 * Mth.sin(recule);
            float stop = 1 - doux(e.walkAnimation.speed(part) * 2.5F);
            model.rightLeg.xRot = Mth.lerp(stop, model.rightLeg.xRot, droitier ? 0.3F : -0.4F);
            model.leftLeg.xRot = Mth.lerp(stop, model.leftLeg.xRot, droitier ? -0.4F : 0.3F);
        }
        float zb = 12 * Mth.sin(recule);
        // La main dans l'espace du modèle est celle de la canne : l'épaule droite est du côté -x.
        ArcRendu.bras(main, !droitier, new Vector3f(-Math.abs(cos) * s, ep, s * sin + zb), t.main, new Vector3f(-s, 1.2F, 0.6F), paume, 1);
        float prend = Math.max(Math.max(dehors, arme), 0);
        if (prend > 0) {
            Vector3f la = v.place.transformPosition(manivelle(canne, Mth.lerp(part, v.tourO, v.tour))).mul(16);
            if (arme > 0 || f >= 0 && f < 6) {   // au lancer, l'autre main tient le bas du manche
                Vector3f bas = v.place.transformPosition(new Vector3f(0, -13, 0)).mul(16);
                la.lerp(bas, Math.max(arme, f >= 0 ? 1 - doux((f - 3) / 3) : 0));
            }
            ArcRendu.bras(autre, droitier, new Vector3f(Math.abs(cos) * s, ep, -s * sin + zb), la, new Vector3f(s, 1.2F, 0.5F), paume, prend);
        }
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
            Minecraft mc = Minecraft.getInstance();
            Vec3 cam = mc.gameRenderer.getMainCamera().getPosition();
            Ligne l = Ligne.de(p);
            Matrix4f monde = new Matrix4f(pose.last().pose()).mul(v.place);
            Vector3f cible = l == null ? null : new Matrix4f(monde).invert().transformPosition(LigneRendu.attache(l, partialTick).subtract(cam).toVector3f());
            Vector3f bout = dessiner(Canne.de(p.getMainHandItem()), v.place, cible, Mth.lerp(partialTick, v.pliO, v.pli), Mth.lerp(partialTick, v.tourO, v.tour), pose, buffers, light);
            // Dans l'inventaire, le joueur est dessiné ailleurs que dans le monde.
            if (mc.screen == null || p != mc.player) v.bout = new Vec3(monde.transformPosition(bout)).add(cam);
        }
    }

    // ---------------------------------------------------------------- le fil

    /** Le fil de ceux dont on voit la canne. En 1re personne, le morceau hors de l'eau est dessiné avec les mains. */
    @SubscribeEvent
    public static void onMonde(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || VUES.isEmpty()) return;
        float part = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        boolean rien = true;
        for (AbstractClientPlayer p : mc.level.players()) {
            Vue v = VUES.get(p);
            Ligne l = Ligne.de(p);
            if (v == null || l == null || v.bout == null) continue;
            Vec3 b = LigneRendu.attache(l, part), entree = entree(l, v.bout, b);
            VertexConsumer c = buffers.getBuffer(RenderType.lines());
            PoseStack.Pose pose = event.getPoseStack().last();
            int couleur = couleur(l);
            java.util.function.Function<Vec3, Vector3f> vu = q -> q.subtract(cam).toVector3f();
            if (!moi(mc, p)) fil(c, pose, v.bout, entree, mou(l, v, v.bout.distanceTo(entree)), surface(l), vu, couleur);
            if (entree != b) fil(c, pose, entree, b, 0, -1e9, vu, couleur & 0xFFFFFF | 0x90000000);
            rien = false;
        }
        if (!rien) buffers.endBatch(RenderType.lines());
    }

    private static boolean moi(Minecraft mc, Player p) {
        return p == mc.getCameraEntity() && mc.options.getCameraType().isFirstPerson();
    }

    /** L'endroit où le fil entre dans l'eau ; {@code b} s'il n'y entre pas. */
    private static Vec3 entree(Ligne l, Vec3 a, Vec3 b) {
        double s = l.surface();
        if (l.etat() == Etat.VOL || l.etat() == Etat.SORT || l.etat() == Etat.RENTRE || b.y >= s || a.y <= s) return b;
        return b.add(a.subtract(b).scale((s - b.y) / (a.y - b.y)));
    }

    /** Creux du fil : il pend quand rien ne tire. */
    private static float mou(Ligne l, Vue v, double longueur) {
        float t = switch (l.etat()) {
            case COMBAT -> Mth.clamp(1 - l.tension() * 3, 0, 1);
            case SORT, RENTRE -> 0;
            case VOL -> 0.35F;
            default -> v.tour != v.tourO ? 0.15F : 0.5F;
        };
        return (float) longueur * 0.09F * t;
    }

    private static int couleur(Ligne l) {
        float t = l.etat() == Etat.COMBAT ? l.tension() : 0;
        int blanc = 0xE4ECEA, jaune = 0xFFD23A, rouge = 0xFF3A2A;
        return 0xD0000000 | (t < 0.6F ? blanc : t < 0.82F ? melange(blanc, jaune, (t - 0.6F) / 0.22F) : melange(jaune, rouge, Math.min(1, (t - 0.82F) / 0.18F)));
    }

    static int melange(int a, int b, float k) {
        int r = 0;
        for (int d = 0; d <= 16; d += 8) r |= (int) Mth.lerp(k, a >> d & 255, b >> d & 255) << d;
        return r;
    }

    /** Hauteur sous laquelle un fil mou se pose sur l'eau. */
    private static double surface(Ligne l) {
        return l.etat() == Etat.ATTEND || l.etat() == Etat.APPROCHE || l.etat() == Etat.COMBAT ? l.surface() + 0.015 : -1e9;
    }

    /** Un fil entre deux points du monde, qui pend de {@code creux} et flotte à {@code mini} ; {@code vu} le place à l'image. */
    private static void fil(VertexConsumer c, PoseStack.Pose pose, Vec3 a, Vec3 b, float creux, double mini, java.util.function.Function<Vec3, Vector3f> vu, int couleur) {
        int n = creux == 0 ? 8 : 24;
        Vector3f avant = vu.apply(a);
        for (int i = 1; i <= n; i++) {
            float t = i / (float) n;
            Vec3 w = a.lerp(b, t).add(0, -4 * creux * t * (1 - t), 0);
            if (w.y < mini && i < n) w = new Vec3(w.x, mini, w.z);
            Vector3f q = vu.apply(w), d = new Vector3f(q).sub(avant);
            if (d.lengthSquared() < 1e-8F) continue;
            d.normalize();
            c.addVertex(pose, avant.x, avant.y, avant.z).setColor(couleur).setNormal(pose, d.x, d.y, d.z);
            c.addVertex(pose, q.x, q.y, q.z).setColor(couleur).setNormal(pose, d.x, d.y, d.z);
            avant = q;
        }
    }

    // ---------------------------------------------------------------- 1re personne

    @SubscribeEvent
    public static void onMain(RenderHandEvent event) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || p.isScoping() || SearchAnim.get(p.getId()) != null) return;
        Vue v = VUES.get(p);
        if (event.getHand() == InteractionHand.OFF_HAND) {   // elle tourne le moulinet : ce qu'elle tenait ne se voit plus
            if (v != null && pleine(p)) event.setCanceled(true);
            return;
        }
        Canne canne = Canne.de(event.getItemStack());
        if (canne == null) return;
        event.setCanceled(true);
        if (p.isInvisible()) return;
        float part = event.getPartialTick(), s = p.getMainArm() == HumanoidArm.RIGHT ? 1 : -1;
        if (v == null) v = new Vue();
        float arme = doux(Mth.lerp(part, v.armeO, v.arme)), dehors = doux(Mth.lerp(part, v.dehorsO, v.dehors)), lutte = doux(Mth.lerp(part, v.lutteO, v.lutte)),
                montre = doux(Mth.lerp(part, v.montreO, v.montre)), penche = Mth.lerp(part, v.pencheO, v.penche), pli = Mth.lerp(part, v.pliO, v.pli), tire = lutte * Mth.clamp(pli, 0, 1);
        float equip = 1 - Mth.clamp(1 - event.getEquipProgress(), 0, 1), bas = -0.9F * equip;
        Tenue t = Tenue.de(s, 0.50F, -0.50F, -0.85F, -0.16F, 0.75F, -1);
        t = t.vers(Tenue.de(s, 0.30F, -0.40F, -0.98F, -0.07F, 0.42F, -1), dehors);
        t = t.vers(Tenue.de(s, 0.24F, -0.40F + 0.04F * tire, -0.98F + 0.1F * tire, -0.04F, 0.85F, -1), lutte);
        if (lutte > 0) t.dir.add(penche * 0.55F * lutte, 0, 0).normalize();
        t = t.vers(Tenue.de(s, 0.36F, -0.38F, -0.95F, -0.05F, 1.35F, -0.8F), montre);
        Tenue arriere = Tenue.de(s, 0.56F, -0.04F, -0.86F, 0.18F, 1, 0.55F);
        t = t.vers(arriere, arme);
        float f = fouet(p, v, part), fouette = 0;
        if (f >= 0) {
            float a = doux(f / 4), b = doux((f - 5) / 6);
            fouette = 1 - doux((f - 3) / 3);
            t = arriere.vers(Tenue.de(s, 0.32F, -0.22F, -1, -0.03F, 0.05F, -1), a).vers(t, b);
        }
        float tremble = tire > 0.7F ? (tire - 0.7F) * 0.02F : 0, temps = p.tickCount + part;
        t.main.add(tremble * Mth.sin(temps * 2.9F), bas + tremble * Mth.sin(temps * 3.7F), 0);
        PoseStack pose = event.getPoseStack();
        Matrix4f place = place(t.main, t.dir, new Vector3f(0, -1, 0), ECH1, s);
        Ligne l = Ligne.de(p);
        // La prise, ramenée dans l'image des mains, qui n'a ni le même champ de vision ni le même retard que le monde.
        Vector3f b = null;
        Vec3 entree = null;
        Quaternionf vue = null;
        Vec3 oeil = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        float k = (float) (Math.tan(35 * DEG) / Math.tan(champ * 0.5 * DEG));
        Quaternionf retard = new Quaternionf().rotationX((p.getViewXRot(part) - Mth.lerp(part, p.xBobO, p.xBob)) * 0.1F * DEG)
                .rotateY((p.getViewYRot(part) - Mth.lerp(part, p.yBobO, p.yBob)) * 0.1F * DEG).conjugate();
        if (l != null) {
            vue = new Quaternionf().rotationYXZ(Mth.PI - p.getViewYRot(part) * DEG, -p.getViewXRot(part) * DEG, 0).conjugate();
            Vec3 a = LigneRendu.attache(l, part);
            entree = entree(l, v.bout == null ? oeil : v.bout, a);
            b = mains(entree, oeil, vue, k, retard);
        }
        Vector3f bout = place.transformPosition(dessiner(canne, place, b == null ? null : new Matrix4f(place).invert().transformPosition(new Vector3f(b)),
                pli, Mth.lerp(part, v.tourO, v.tour), pose, event.getMultiBufferSource(), event.getPackedLight()));
        if (b != null) {
            Vector3f monde = new Quaternionf(retard).conjugate().transform(new Vector3f(bout));
            monde.mul(1 / k, 1 / k, 1);
            v.bout = new Vec3(new Quaternionf(vue).conjugate().transform(monde)).add(oeil);
            Quaternionf versVue = vue;
            fil(event.getMultiBufferSource().getBuffer(RenderType.lines()), pose.last(), v.bout, entree, mou(l, v, v.bout.distanceTo(entree)), surface(l),
                    w -> mains(w, oeil, versVue, k, retard), couleur(l));
        }
        boolean droitier = s > 0;
        DeuxMainsClient.bras(event, p, droitier, new Vector3f(t.main).add(0.01F * s, -0.03F, 0), new Vector3f(0.75F * s, -1.5F + bas, -0.25F).lerp(new Vector3f(1.0F * s, -0.9F, 0.1F), Math.max(arme, fouette)));
        float prend = Math.max(dehors, arme);
        if (prend > 0.02F) {
            Vector3f la = place.transformPosition(manivelle(canne, Mth.lerp(part, v.tourO, v.tour)));
            la.lerp(place.transformPosition(new Vector3f(0, -13, 0)), Math.max(arme, fouette)).lerp(new Vector3f(-0.5F * s, -1.3F, -0.6F), 1 - prend);
            DeuxMainsClient.bras(event, p, !droitier, la, new Vector3f(-0.75F * s, -1.35F + bas, -0.3F));
        }
    }

    /** Un point du monde, placé dans l'image des mains. */
    private static Vector3f mains(Vec3 p, Vec3 oeil, Quaternionf vue, float k, Quaternionf retard) {
        Vector3f v = vue.transform(p.subtract(oeil).toVector3f());
        v.mul(k, k, 1);
        return retard.transform(v);
    }
}
