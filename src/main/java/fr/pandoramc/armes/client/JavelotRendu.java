package fr.pandoramc.armes.client;

import java.util.Map;
import java.util.WeakHashMap;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;

import fr.pandoramc.armes.Arc;
import fr.pandoramc.armes.Fleche;
import fr.pandoramc.armes.Javelot;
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
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ComputeFovModifierEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Gestes du javelot, vus par les autres et en 1re personne : porté à l'horizontale, coup de pointe, coup de talon,
 * bras armé derrière la tête, et bras qui part en avant quand on le lance. Les cotes viennent de javelot.py.
 */
public final class JavelotRendu {
    private static final float DEG = Mth.DEG_TO_RAD, PX = 1 / 16F;
    /** Taille vue des autres et en 1re personne ; la main au-dessus du milieu du modèle et la pointe, en unités. */
    private static final float ECH3 = 0.72F, ECH1 = 0.72F, PRISE = 1, POINTE = 24;
    /** Durée du bras qui part après le lancer, en ticks. */
    private static final float SUITE = 11;
    /** Seconde main : sa distance à la première sur la hampe, au repos et quand la pointe part (la hampe glisse dedans), en unités du modèle. */
    private static final float ECART = 9, GLISSE = 5;
    /** Durée du geste pour arracher un javelot planté, en ticks. */
    private static final float ARRACHE = 14;
    /** Tick où le javelot passe dans la main ; le serveur l'enlève de la cible au même moment. */
    private static final int EMPOIGNE = Javelot.TIRER - 1;

    private static final class Vue {
        /** Bras levé et élan : avant et maintenant. */
        float leve, leveO, e, eO;
        /** Tick du dernier lancer, et de la prise en main. */
        int lance = -1000, pris, arrache = -1000;
        /** Le javelot planté qu'il arrache. */
        @Nullable Javelot.Reprise plante;
        @Nullable Quaternionf q;
        boolean tenu, frappe, talon;
        @Nullable Matrix4f place;
    }

    private static final Map<LivingEntity, Vue> VUES = new WeakHashMap<>();
    /** On a baissé le bras au clic gauche : il faut relâcher les boutons avant de recommencer. */
    private static boolean bloque;
    private static @Nullable ItemStack modele;
    /** Le javelot planté que je regarde, à portée de main. */
    private static @Nullable Fleche visee;

    private JavelotRendu() {}

    public static void register() {
        Javelot.jete = (id, elan) -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null || !(mc.level.getEntity(id) instanceof Player p)) return;
            Vue v = VUES.computeIfAbsent(p, k -> new Vue());
            v.lance = p.tickCount;
            v.pris = p.tickCount + 9;
        };
        Javelot.repris = r -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null || !(mc.level.getEntity(r.joueur()) instanceof Player p)) return;
            Vue v = VUES.computeIfAbsent(p, k -> new Vue());
            v.plante = r;
            v.arrache = p.tickCount;
            v.lance = -1000;
            if (p.getMainHandItem().isEmpty()) v.pris = p.tickCount + EMPOIGNE;
        };
        NeoForge.EVENT_BUS.register(JavelotRendu.class);
    }

    /** Ce joueur a un javelot en main, dessiné par {@link Couche}. */
    public static boolean tient(LivingEntity e) {
        return e instanceof Player && Javelot.est(e.getMainHandItem()) && SearchAnim.get(e.getId()) == null;
    }

    /** À deux mains, sauf si l'autre main tient quelque chose. */
    private static boolean deux(LivingEntity e) {
        return tient(e) && e.getOffhandItem().isEmpty();
    }

    /** Depuis combien de ticks il arrache un javelot, ou 1000. */
    private static float arrache(Player p, @Nullable Vue v, float part) {
        float t = v == null || v.plante == null ? 1000 : p.tickCount + part - v.arrache;
        return t < 0 || t >= ARRACHE ? 1000 : t;
    }

    private static float doux(float t) {
        return ArcRendu.doux(t);
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.isPaused()) return;
        for (AbstractClientPlayer p : mc.level.players()) {
            boolean tenu = Javelot.est(p.getMainHandItem());
            Vue v = VUES.get(p);
            if (!tenu && (v == null || p.tickCount - v.lance > SUITE && p.tickCount - v.arrache > ARRACHE)) {
                VUES.remove(p);
                continue;
            }
            if (v == null) VUES.put(p, v = new Vue());
            if (tenu && !v.tenu && p.tickCount - v.lance > SUITE && p.tickCount - v.arrache > ARRACHE) v.pris = p.tickCount;
            v.tenu = tenu;
            boolean arme = Javelot.utilise(p);
            v.leveO = v.leve;
            v.eO = v.e;
            v.leve = p.tickCount - v.lance <= SUITE ? 0 : Mth.clamp(v.leve + (arme ? 0.2F : -0.2F), 0, 1);
            v.e = arme ? Javelot.elan(p.getTicksUsingItem()) : Math.max(0, v.e - 0.2F);
            if (v.leve == 0) v.leveO = 0;
            if (p.swinging && !v.frappe) v.talon = p.isCrouching();
            v.frappe = p.swinging;
        }
        LocalPlayer p = mc.player;
        if (p == null) return;
        viser(mc, p);
        if (bloque && !mc.options.keyAttack.isDown() && !mc.options.keyUse.isDown()) bloque = false;
        if (Javelot.utilise(p) && mc.options.keyAttack.isDown() && mc.screen == null) {
            PacketDistributor.sendToServer(new Javelot.Baisser());
            p.stopUsingItem();
            bloque = true;
        }
    }

    private static void viser(Minecraft mc, LocalPlayer p) {
        Fleche avant = visee;
        visee = null;
        double min = 0.3;
        if (mc.screen == null && p.isAlive()) for (Fleche f : mc.level.getEntitiesOfClass(Fleche.class, p.getBoundingBox().inflate(6), f -> Javelot.peutReprendre(p, f))) {
            Vec3 q = Javelot.vise(p, f, 1, min);
            if (q == null) continue;
            Vec3 oeil = p.getEyePosition(), r = p.getViewVector(1);
            // Pas à travers un mur.
            if (mc.level.clip(new ClipContext(oeil, q.subtract(q.subtract(oeil).normalize().scale(0.1)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p)).getType() != HitResult.Type.MISS) continue;
            min = q.subtract(oeil).cross(r).length();
            visee = f;
        }
        if (visee != null) mc.gui.setOverlayMessage(Component.literal("Clic droit : reprendre le javelot"), false);
        else if (avant != null) mc.gui.setOverlayMessage(Component.empty(), false);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onReprendre(InputEvent.InteractionKeyMappingTriggered event) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (!event.isUseItem() || p == null || visee == null || !Javelot.peutReprendre(p, visee)) return;
        event.setCanceled(true);
        event.setSwingHand(false);
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        PacketDistributor.sendToServer(new Javelot.Reprendre(visee.getId()));
        bloque = true;   // le même clic ne doit pas armer le bras ensuite
        visee = null;
        Minecraft.getInstance().gui.setOverlayMessage(Component.empty(), false);
    }

    @SubscribeEvent
    public static void onClic(InputEvent.InteractionKeyMappingTriggered event) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (!bloque || p == null || !Javelot.est(p.getMainHandItem())) return;
        event.setCanceled(true);
        event.setSwingHand(false);
    }

    /** Les yeux sur la cible : léger rapprochement, complet quand l'élan est plein. */
    @SubscribeEvent
    public static void onZoom(ComputeFovModifierEvent event) {
        Vue v = Javelot.utilise(event.getPlayer()) ? VUES.get(event.getPlayer()) : null;
        if (v != null) event.setNewFovModifier(event.getNewFovModifier() * (1 - 0.12F * doux(v.e)));
    }

    // ---------------------------------------------------------------- dessin

    /** Le modèle, la main sur l'origine et la pointe vers {@code dir}. */
    private static Matrix4f oriente(Vector3f main, Quaternionf q, float echelle) {
        return new Matrix4f().translation(main).rotate(q).scale(echelle).translate(0, -PRISE * PX, 0);
    }

    /** Pointe vers cette direction, le plat du fer toujours du même côté. */
    private static Quaternionf vers(Vector3f dir, Vector3f cote) {
        Vector3f y = new Vector3f(dir).normalize(), z = new Vector3f(cote).cross(y).normalize(), x = new Vector3f(y).cross(z);
        return new Quaternionf().setFromNormalized(new Matrix4f(x.x, x.y, x.z, 0, y.x, y.y, y.z, 0, z.x, z.y, z.z, 0, 0, 0, 0, 1));
    }

    private static void dessiner(ItemStack stack, Matrix4f m, PoseStack pose, MultiBufferSource buffers, int light) {
        Minecraft mc = Minecraft.getInstance();
        pose.pushPose();
        pose.mulPose(m);
        mc.getItemRenderer().renderStatic(stack, ItemDisplayContext.NONE, light, OverlayTexture.NO_OVERLAY, pose, buffers, mc.level, 0);
        pose.popPose();
    }

    private static ItemStack modele() {
        if (modele == null) modele = new ItemStack(Arc.Type.JAVELOT.item());
        return modele;
    }

    /** Lancé : dans le repère de {@link FlecheRendu}, qui avance vers +x, la pointe en 0. */
    static void vole(boolean corps, PoseStack pose, MultiBufferSource buffers, int light) {
        dessiner(modele(), new Matrix4f().rotateZ(-Mth.HALF_PI).scale(1.24F).translate(0, corps ? 6 - POINTE : 4 - POINTE, 0).scale(16), pose, buffers, light);
    }

    // ---------------------------------------------------------------- les gestes

    /** Coup de pointe : -1 bras en arrière, 1 bras tendu, 0 au repos. */
    private static float pique(float t) {
        if (t < 0.25F) return -doux(t / 0.25F);
        if (t < 0.5F) return -1 + 2 * doux((t - 0.25F) / 0.25F);
        return 1 - doux((t - 0.6F) / 0.4F);
    }

    /** Coup de talon : 0 au repos, 1 quand le talon arrive devant. */
    private static float retourne(float t) {
        return t < 0.45F ? doux(t / 0.45F) : 1 - doux((t - 0.6F) / 0.4F);
    }

    private static boolean slim(LivingEntity e) {
        return e instanceof AbstractClientPlayer a && a.getSkin().model() == PlayerSkin.Model.SLIM;
    }

    /** Appelé à la fin de HumanoidModel.setupAnim. */
    public static void pose(HumanoidModel<?> model, LivingEntity e) {
        if (DeuxMainsClient.dessineBras() || !(e instanceof Player p)) return;
        Vue v = VUES.get(p);
        float part = ArcRendu.partiel(), depuis = v == null ? 1000 : p.tickCount + part - v.lance;
        boolean suite = depuis >= 0 && depuis < SUITE;
        float tire = arrache(p, v, part);
        if (v == null || !tient(e) && !suite && tire > ARRACHE) return;
        boolean droitier = e.getMainArm() == HumanoidArm.RIGHT;
        float s = droitier ? 1 : -1, paume = slim(e) ? 0.5F : 1;
        ModelPart main = droitier ? model.rightArm : model.leftArm, autre = droitier ? model.leftArm : model.rightArm;
        Quaternionf porte = porte(s);
        if (model.swimAmount > 0 || e.isFallFlying() || e.isSleeping() || ComaClient.couche(e)) {
            v.place = place(main, s, paume, porte);
            return;
        }
        float coup = model.attackTime;
        if (coup > 0) {   // Minecraft a commencé son propre coup : on repart du corps droit
            model.body.yRot = 0;
            main.x = -5 * s;
            autre.x = 5 * s;
            main.z = autre.z = 0;
            main.setRotation(0, 0, 0);
            autre.setRotation(0, 0, 0);
        }
        // Porté à bout de bras, le coude un peu plié.
        if (tient(e)) {
            main.xRot = main.xRot * 0.4F + 0.12F;
            main.zRot = s * 0.09F;
            Genou.coude(main, 0.45F);
        }

        boolean deux = deux(e);
        Quaternionf tete = new Quaternionf().rotationZYX(0, model.head.yRot, model.head.xRot);
        Vector3f devant = tete.transform(new Vector3f(0, 0, -1)), cote = tete.transform(new Vector3f(-s, 0, 0));
        float haut = model.head.y, epaule = main.y, tour = 0, w = 0, wAutre = 0, ecart = ECART;
        Vector3f cible = new Vector3f(), coude = new Vector3f(-s, 1, 1), cibleAutre = new Vector3f(), dir = new Vector3f(devant);
        Vector3f garde = new Vector3f(-5.5F * s, epaule + 8, -2.5F), dirGarde = new Vector3f(0.36F * s, -0.3F, -1).normalize();
        /** Part de la seconde main sur la hampe. */
        float serre = 0;
        if (deux) {   // en garde : la main forte sur le cuir, l'autre plus loin sur la hampe
            w = wAutre = serre = 1;
            tour = 32;
            cible.set(garde);
            dir.set(dirGarde);
        }
        float k = doux(Mth.lerp(part, v.leveO, v.leve)), elan = doux(Mth.lerp(part, v.eO, v.e));
        if (suite) {
            // Le bras fouette vers l'avant, puis redescend devant le corps.
            float a = doux(depuis / 3.5F), b = doux((depuis - 3.5F) / 5);
            w = wAutre = 1 - doux((depuis - 7) / 4);
            tour = Mth.lerp(a, 62, -38) + 20 * b;
            cible = arme(devant, cote, haut, 1).lerp(new Vector3f(devant).mul(9).add(-2.5F * s, epaule - 4, 0), a).lerp(new Vector3f(2.5F * s, epaule + 7, -6), b);
            cibleAutre = new Vector3f(devant).mul(8).add(3 * s, epaule - 1, 0).lerp(new Vector3f(7 * s, epaule + 7, 4), a);
            coude.set(-s, 0.6F, 0.2F);
        } else if (k > 0) {
            w = wAutre = k;
            tour = 40 + 22 * elan;
            cible = arme(devant, cote, haut, elan);
            if (deux) {
                w = wAutre = 1;
                serre = 1 - doux(k * 2);
                tour = Mth.lerp(k, 32, tour);
                cible = new Vector3f(garde).lerp(cible, k);
            }
            // Le coude sort sur le côté, plus bas que la main.
            coude.lerp(new Vector3f(cote).add(0, 0.7F, 0.5F), k);
            // L'autre bras montre la cible.
            cibleAutre = new Vector3f(devant).mul(8).add(3 * s, epaule - 1, 0);
            Vector3f vol = new Vector3f(devant).add(0, -0.1F, 0);
            dir = deux ? new Vector3f(dirGarde).lerp(vol, k) : vol;
        } else if (coup > 0) {
            float reste = Math.min(1, coup * 8) * (1 - doux((coup - 0.78F) / 0.22F));
            w = deux ? 1 : reste;
            if (v.talon) {
                serre *= 1 - doux(retourne(coup) * 4);
                float r = retourne(coup), angle = 150 * r * DEG;
                tour = 25 - 45 * r;
                cible.set(-6 * s, epaule + 7, -3).lerp(new Vector3f(-6.5F * s, epaule + 3, -7.5F), r);
                // La pointe passe à côté de la tête.
                dir.set(-0.35F * s * r, -Mth.sin(angle), -Mth.cos(angle));
            } else {
                float q = pique(coup), av = Math.max(0, q), ar = Math.max(0, -q);
                if (deux) {
                    // Les deux mains poussent dans l'axe du regard ; la hampe glisse dans la main de devant.
                    ecart = Mth.lerp(av, ECART, GLISSE);
                    tour = 32 + 14 * ar - 34 * av;
                    cible.set(garde).lerp(new Vector3f(-6 * s, epaule + 6.5F, 3), ar).lerp(new Vector3f(devant).mul(7).add(-2.5F * s, epaule + 3, 0), av);
                    dir.set(dirGarde).lerp(new Vector3f(devant).add(0.12F * s, 0, 0), Math.max(ar, av));
                    coude.set(-s, 0.8F, 1);
                } else {
                tour = 10 + 28 * ar - 45 * av;
                cible.set(-6 * s, epaule + 6, -2).lerp(new Vector3f(-6.5F * s, epaule + 4, 4), ar).lerp(new Vector3f(devant).mul(9.5F).add(-2 * s, epaule + 1, 0), av);
                }
            }
            wAutre = deux ? 1 : w * 0.6F;
            cibleAutre.set(6 * s, epaule + 7, 2);
        }
        Quaternionf tenue = vers(dir, new Vector3f(-1, 0, 0));
        if (tire < ARRACHE && v.plante != null) {
            // Le bras se tend vers la hampe plantée, l'empoigne et la ramène.
            float a = doux(tire / EMPOIGNE), b = 1 - doux((tire - EMPOIGNE - 1) / (ARRACHE - EMPOIGNE - 1)), t = tire < EMPOIGNE ? a : b;
            float corps = Mth.rotLerp(part, p.yBodyRotO, p.yBodyRot) * DEG;
            Vec3 d = new Vec3(v.plante.lieu()).subtract(p.getPosition(part));
            Vector3f la = repere(d.x, d.y - 1.5, d.z, corps).mul(16 / 0.9375F), ep = new Vector3f(-4 * s, epaule, -3);
            Vector3f bras = new Vector3f(la).sub(ep);
            if (bras.length() > 9.5F) bras.normalize(9.5F);
            Vector3f axe = repere(v.plante.axe().x, v.plante.axe().y, v.plante.axe().z, corps);
            if (w == 0) {
                w = t;
                cible = bras.add(ep);
                tour = -25;
            } else {
                cible = new Vector3f(cible).lerp(bras.add(ep), t);
                tour = Mth.lerp(t, tour, -25);
            }
            if (tire >= EMPOIGNE) tenue.slerp(vers(axe, new Vector3f(-1, 0, 0)), t);
            serre *= 1 - doux(t * 3);
        }
        if (serre > 0) cibleAutre.lerp(new Vector3f(0, ecart * ECH3, 0).rotate(tenue).add(cible), serre);
        if (w > 0) {
            float angle = tour * DEG, cos = Mth.cos(angle) * 5, sin = Mth.sin(angle) * 5;
            model.body.yRot = Mth.lerp(w, model.body.yRot, s * angle);
            ArcRendu.bras(main, !droitier, new Vector3f(-s * cos, epaule, sin), cible, coude, paume, w);
            ArcRendu.bras(autre, droitier, new Vector3f(s * cos, epaule, -sin), cibleAutre, new Vector3f(s, 1, 0.3F), paume, wAutre);
            if ((k > 0 || suite) && !model.crouching && !model.riding) {
                // Un pied devant, l'autre derrière.
                float q = w * (1 - doux(e.walkAnimation.speed(part) * 2.5F)), pas = suite ? Mth.lerp(doux(depuis / 4), 0.42F, 0.25F) : 0.42F;
                ModelPart pied = droitier ? model.leftLeg : model.rightLeg, arriere = droitier ? model.rightLeg : model.leftLeg;
                pied.xRot = Mth.lerp(q, pied.xRot, -pas);
                arriere.xRot = Mth.lerp(q, arriere.xRot, pas);
                arriere.yRot = Mth.lerp(q, arriere.yRot, s * 0.5F);
            }
        }
        v.place = place(main, s, paume, v.q = w > 0 ? porte.slerp(tenue, w) : porte);
    }

    /** Un vecteur du monde dans le repère du modèle d'un joueur tourné de {@code corps}. */
    private static Vector3f repere(double x, double y, double z, float corps) {
        float sin = Mth.sin(corps), cos = Mth.cos(corps);
        return new Vector3f((float) (x * cos + z * sin), (float) -y, (float) (x * sin - z * cos));
    }

    /** La main du bras armé : à côté puis derrière la tête. */
    private static Vector3f arme(Vector3f devant, Vector3f cote, float haut, float elan) {
        return new Vector3f(cote).mul(7.5F).add(new Vector3f(devant).mul(1 - 7.5F * elan)).add(0, haut - 7, 0);
    }

    /** Porté : la pointe devant, un peu relevée. */
    private static Quaternionf porte(float s) {
        return vers(new Vector3f(0.04F * s, -0.16F, -1), new Vector3f(-1, 0, 0));
    }

    private static Matrix4f place(ModelPart bras, float s, float paume, Quaternionf q) {
        PoseStack ps = new PoseStack();
        bras.translateAndRotate(ps);
        float a = Genou.angle(bras), l = ArcRendu.AVANT_BRAS;
        Vector3f main = new Vector3f(-s * paume, Genou.COUDE + l * Mth.cos(a), l * Mth.sin(a)).mul(PX);
        return oriente(ps.last().pose().transformPosition(main), q, ECH3);
    }

    /** Place du javelot porté, pour PortClient, même s'il n'est déjà plus l'objet tenu. */
    static Matrix4f enMain(Player p, PlayerModel<?> model) {
        boolean droitier = p.getMainArm() == HumanoidArm.RIGHT;
        float s = droitier ? 1 : -1;
        return place(droitier ? model.rightArm : model.leftArm, s, slim(p) ? 0.5F : 1, VUES.get(p) != null && VUES.get(p).q != null ? VUES.get(p).q : porte(s));
    }

    public static final class Couche extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
        public Couche(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
            super(parent);
        }

        @Override
        public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer p, float limbSwing, float limbSwingAmount,
                           float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
            Vue v = VUES.get(p);
            // Arraché, il est déjà dans la main avant que le serveur l'y mette.
            boolean arrache = v != null && arrache(p, v, partialTick) < ARRACHE && p.getMainHandItem().isEmpty();
            if (v == null || v.place == null || !tient(p) && !arrache || p.tickCount < v.pris || PortClient.mainOccupee(p) || ComaClient.couche(p) || p.isInvisible()) return;
            dessiner(arrache ? modele() : p.getMainHandItem(), v.place, pose, buffers, light);
        }
    }

    // ---------------------------------------------------------------- 1re personne

    /** Une position de la main et la direction de la pointe, en 1re personne. */
    private record Tenue(Vector3f main, Quaternionf q) {
        static Tenue de(float s, float x, float y, float z, float dx, float dy, float dz) {
            return new Tenue(new Vector3f(s * x, y, z), vers(new Vector3f(s * dx, dy, dz), new Vector3f(1, 0, 0)));
        }

        Tenue vers(Tenue b, float k) {
            return new Tenue(new Vector3f(main).lerp(b.main, k), new Quaternionf(q).slerp(b.q, k));
        }

        private static Quaternionf vers(Vector3f d, Vector3f c) {
            return JavelotRendu.vers(d, c);
        }
    }

    @SubscribeEvent
    public static void onMain(RenderHandEvent event) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || event.getHand() != InteractionHand.MAIN_HAND || p.isScoping() || SearchAnim.get(p.getId()) != null) return;
        ItemStack stack = event.getItemStack();
        Vue v = VUES.get(p);
        float part = event.getPartialTick(), depuis = v == null ? 1000 : p.tickCount + part - v.lance;
        boolean suite = depuis >= 0 && depuis < SUITE;
        float tire = arrache(p, v, part);
        if (tire < ARRACHE && v.plante != null && (p.getMainHandItem().isEmpty() || tire >= EMPOIGNE && Javelot.est(p.getMainHandItem()))) {
            event.setCanceled(true);
            if (!p.isInvisible()) arracher(event, p, v.plante, tire);
            return;
        }
        if (!Javelot.est(stack) && !(suite && (stack.isEmpty() || p.getMainHandItem().isEmpty()))) return;
        event.setCanceled(true);
        if (p.isInvisible()) return;
        boolean droitier = p.getMainArm() == HumanoidArm.RIGHT;
        float s = droitier ? 1 : -1;
        Vector3f epaule = new Vector3f(0.8F * s, -1.55F, -0.4F);
        if (suite && depuis < 9) {   // le bras part, la main vide
            float a = doux(depuis / 3), b = doux((depuis - 3) / 5);
            Vector3f main = new Vector3f(0.60F * s, 0.05F, -0.54F).lerp(new Vector3f(0.2F * s, -0.05F, -1.1F), a).lerp(new Vector3f(-0.1F * s, -1.0F, -0.6F), b);
            DeuxMainsClient.bras(event, p, droitier, main, epaule.lerp(new Vector3f(0.6F * s, -0.7F, 0), a));
            return;
        }
        boolean enMain = Javelot.est(p.getMainHandItem());
        float equip = !enMain || v == null ? event.getEquipProgress() : 1 - doux((p.tickCount + part - v.pris) / 6);
        Tenue t = repos(s);
        // Où va la seconde main quand elle ne tient pas la hampe, et la part où elle la tient.
        boolean deux = deux(p);
        float serre = 1, ecart = ECART;
        Vector3f libre = new Vector3f(-0.5F * s, -0.75F, -0.75F);
        if (enMain && v != null) {
            float coup = event.getSwingProgress(), k = doux(Mth.lerp(part, v.leveO, v.leve)), elan = doux(Mth.lerp(part, v.eO, v.e));
            if (k > 0) {
                Tenue arme = Tenue.de(s, 0.66F, 0.12F, -0.66F, -0.26F, -0.05F, -1).vers(Tenue.de(s, 0.68F, 0.2F, -0.42F, -0.26F, -0.08F, -1), elan);
                t = t.vers(arme, k);
                epaule.lerp(new Vector3f(1.15F * s, -0.9F, 0.1F), k);
                // L'autre bras se tend vers la cible.
                serre = 1 - doux(k * 2);
                libre.set(-0.42F * s, -0.42F, -1.05F);
            } else if (coup > 0 && v.talon) {
                float r = retourne(coup), angle = 150 * DEG;
                serre = 1 - doux(r * 4);
                // Par le haut : la pointe passe au-dessus, le talon arrive devant.
                t = t.vers(Tenue.de(s, 0.4F, -0.4F, -0.95F, -0.05F, 1, -0.2F), doux(r * 2)).vers(
                        Tenue.de(s, 0.22F, -0.28F, -1.15F, 0.1F, Mth.sin(angle), -Mth.cos(angle)), doux(r * 2 - 1));
            } else if (coup > 0) {
                float q = pique(coup);
                t = t.vers(q < 0 ? Tenue.de(s, 0.54F, -0.48F, -0.62F, -0.18F, 0.14F, -1) : Tenue.de(s, 0.30F, -0.34F, -1.2F, -0.13F, 0.13F, -1), Math.abs(q));
                ecart = Mth.lerp(Math.max(0, q), ECART, GLISSE);
            }
        }
        Matrix4f m = oriente(t.main, t.q, ECH1), geste;
        PoseStack ps = new PoseStack();
        if (PortClient.premierePersonne(ps, p, stack, (int) s, equip)) geste = new Matrix4f(ps.last().pose());
        else geste = new Matrix4f().translation(0, -0.8F * equip, 0);
        dessiner(stack, new Matrix4f(geste).mul(m), event.getPoseStack(), event.getMultiBufferSource(), event.getPackedLight());
        DeuxMainsClient.bras(event, p, droitier, geste.transformPosition(new Vector3f(t.main).add(0.01F * s, -0.04F, 0)), epaule.add(0, -0.8F * equip, 0));
        if (!deux) return;
        Vector3f autre = libre.lerp(new Vector3f(0, ecart * ECH1 * PX, 0).rotate(t.q).add(t.main), serre);
        DeuxMainsClient.bras(event, p, !droitier, geste.transformPosition(autre), new Vector3f(-0.7F * s, -1.2F - 0.8F * equip, -0.45F));
    }

    private static Tenue repos(float s) {
        return Tenue.de(s, 0.54F, -0.52F, -0.80F, -0.42F, 0.3F, -1);
    }

    /** Le bras se tend vers la hampe plantée, puis ramène le javelot en garde. */
    private static void arracher(RenderHandEvent event, LocalPlayer p, Javelot.Reprise r, float tire) {
        float part = event.getPartialTick();
        boolean droitier = p.getMainArm() == HumanoidArm.RIGHT;
        float s = droitier ? 1 : -1;
        Quaternionf vue = new Quaternionf().rotationYXZ(Mth.PI - p.getViewYRot(part) * DEG, -p.getViewXRot(part) * DEG, 0).conjugate();
        Vector3f la = new Vec3(r.lieu()).subtract(p.getEyePosition(part)).toVector3f().rotate(vue), axe = new Vector3f(r.axe()).rotate(vue);
        if (la.length() > 1.3F) la.normalize(1.3F);
        la.z = Math.min(la.z, -0.7F);
        Vector3f epaule = new Vector3f(0.8F * s, -1.55F, -0.4F);
        if (tire < EMPOIGNE) {
            DeuxMainsClient.bras(event, p, droitier, new Vector3f(0.55F * s, -1, -0.7F).lerp(la, doux(tire / EMPOIGNE)), epaule);
            return;
        }
        float b = doux((tire - EMPOIGNE - 1) / (ARRACHE - EMPOIGNE - 1));
        Tenue t = new Tenue(la, vers(axe, new Vector3f(1, 0, 0))).vers(repos(s), b);
        dessiner(p.getMainHandItem().isEmpty() ? modele() : p.getMainHandItem(), oriente(t.main, t.q, ECH1), event.getPoseStack(), event.getMultiBufferSource(), event.getPackedLight());
        DeuxMainsClient.bras(event, p, droitier, new Vector3f(t.main).add(0.01F * s, -0.04F, 0), epaule);
        if (p.getOffhandItem().isEmpty()) DeuxMainsClient.bras(event, p, !droitier, new Vector3f(-0.5F * s, -1.1F, -0.75F).lerp(new Vector3f(0, ECART * ECH1 * PX, 0).rotate(t.q).add(t.main), b), new Vector3f(-0.7F * s, -1.2F, -0.45F));
    }
}
