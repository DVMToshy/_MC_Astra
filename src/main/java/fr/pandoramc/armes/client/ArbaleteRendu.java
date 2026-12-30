package fr.pandoramc.armes.client;

import java.util.Map;
import java.util.WeakHashMap;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;

import fr.pandoramc.armes.Arbalete;
import fr.pandoramc.armes.Arbalete.Etat;
import fr.pandoramc.armes.ArbaleteItem;
import fr.pandoramc.armes.Arc;
import fr.pandoramc.articulation.client.Genou;
import fr.pandoramc.coma.client.ComaClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.CalculatePlayerTurnEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Dessin de l'arbalète : branches, poulies et corde de l'arc, couchées, et les gestes pour l'armer, la charger et viser.
 * Les gestes sont décrits une seule fois dans le repère de l'arme, pour la 1re personne et pour les autres.
 * Les cotes viennent de arbalete.py (poignée en 0, haut +y, tireur du côté +z).
 */
public final class ArbaleteRendu {
    /** Longueur du carreau. */
    static final float CARREAU = 15;
    /** Plan des branches, dessus du rail, corde au repos et corde retenue par la noix. */
    private static final float YB = 2.4F, YR = 2.85F, Z0 = -9.3F, Z1 = -0.5F;
    private static final float ECH1 = 0.034F, ECH3 = 0.62F, PX = 1 / 16F, DEG = Mth.DEG_TO_RAD;
    /** Les mains : sur la poignée, sous le fût. */
    private static final Vector3f POIGNEE = new Vector3f(0, -1.6F, 1), FUT = new Vector3f(0, -0.3F, -5.6F);

    /** Ce qu'on voit d'un joueur, suivi à chaque tick. Les valeurs avec un O sont celles du tick d'avant. */
    private static final class Vue {
        /** Corde tirée ; penché pour armer ; carreau en route ; main occupée par le carreau ; à la lunette ; arme bien en main. */
        float d, dO, pied, piedO, q, qO, main, mainO, vise, viseO, prise = 1, priseO = 1;
        int phase, lache = -1000;
        @Nullable Matrix4f place;
    }

    private static final Map<LivingEntity, Vue> VUES = new WeakHashMap<>();
    /** On vient de tirer : rien ne repart avant d'avoir relâché les boutons. */
    private static boolean bloque;
    private static float decalX, decalY;

    private ArbaleteRendu() {}

    public static void register(IEventBus bus) {
        Arbalete.tire = id -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level != null && mc.level.getEntity(id) instanceof Player p) {
                Vue v = vue(p);
                v.lache = p.tickCount;
                v.d = v.dO = v.q = v.qO = 0;
                v.phase = Arbalete.DETENDUE;
            }
        };
        bus.addListener((ModelEvent.ModifyBakingResult e) -> BuiltInRegistries.ITEM.stream().filter(i -> i instanceof ArbaleteItem).forEach(i ->
                e.getModels().computeIfPresent(ModelResourceLocation.inventory(BuiltInRegistries.ITEM.getKey(i)), (k, m) -> new ArcRendu.Modele(m))));
        bus.addListener((RegisterClientExtensionsEvent e) -> {
            Item[] armes = BuiltInRegistries.ITEM.stream().filter(i -> i instanceof ArbaleteItem).toArray(Item[]::new);
            if (armes.length > 0) e.registerItem(new IClientItemExtensions() {
                private Objet objet;

                @Override
                public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                    if (objet == null) objet = new Objet();
                    return objet;
                }
            }, armes);
        });
        NeoForge.EVENT_BUS.register(ArbaleteRendu.class);
    }

    private static final class Objet extends BlockEntityWithoutLevelRenderer {
        Objet() {
            super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
        }

        @Override
        public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
            int phase = Arbalete.etat(stack).phase();
            pose.pushPose();
            pose.translate(0.5F, 0.5F, 0.5F);
            pose.scale(PX, PX, PX);
            ArcRendu.grosseur = context == ItemDisplayContext.GUI ? 2.6F : 1;
            dessiner(stack, phase == Arbalete.DETENDUE ? 0 : 1, phase == Arbalete.CHARGEE ? 1 : 0, 0, pose, buffers, light, overlay);
            ArcRendu.grosseur = 1;
            pose.popPose();
        }
    }

    // ---------------------------------------------------------------- l'arme

    private static Vector3f corde(float d) {
        return new Vector3f(0, YR, Mth.lerp(d, Z0, Z1));
    }

    /** Milieu du carreau pendant qu'on le charge : du carquois au rail, puis glissé contre la corde. */
    private static Vector3f carreau(float q) {
        Vector3f rail = new Vector3f(0, YR + 0.15F, Z1 - CARREAU / 2);
        float a = ArcRendu.doux((q - 0.25F) / 0.5F), b = ArcRendu.doux((q - 0.75F) / 0.25F), tour = Mth.sin(a * Mth.PI);
        return new Vector3f(0, -1.75F, -11.4F).lerp(new Vector3f(rail).add(0, 0.5F, -2.5F), a).add(-4.5F * tour, 1.5F * tour, 0).lerp(rail, b);
    }

    /**
     * L'arbalète entière, dans son repère en unités.
     *
     * @param d corde : 0 au repos, 1 retenue par la noix
     * @param q carreau : 0 aucun, 1 posé
     */
    private static void dessiner(ItemStack arme, float d, float q, float vibre, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        ArcRendu.piece("arbalete_corps", new Matrix4f(), pose, buffers, light, overlay);
        // Le mécanisme de l'arc, couché : son haut va vers la droite.
        pose.pushPose();
        pose.translate(0, YB, 0);
        pose.mulPose(new Quaternionf().rotationZ(-Mth.HALF_PI));
        Vector3f n = new Vector3f(YB - YR + vibre * 0.4F, 0, corde(d).z + vibre);
        Vector3f[] axes = {new Vector3f(0, Mth.lerp(d, 9.9F, 7.7F), Mth.lerp(d, -10.8F, -8.3F)), null};
        axes[1] = new Vector3f(axes[0]).mul(1, -1, 1);
        ArcRendu.mecanisme("arc_", !Arc.cordeCassee(arme), n, 4.2F, -14.8F, axes, new float[] {9.9F, 9.9F}, new Vector3f(0.9F, 0, -6), 0.24F, false,
                pose, buffers, light, overlay);
        pose.popPose();
        int reste = arme.getOrDefault(Arc.CARQUOIS.get(), 0) - (q > 0 && q < 1 ? 1 : 0);
        for (int i = 0; i < reste; i++)
            ArcRendu.piece("arbalete_carreau", new Matrix4f().translation(0, -1.75F, -12.5F + i * 1.1F).rotateZ(Mth.HALF_PI).rotateY(i * 1.3F), pose, buffers, light, overlay);
        if (q > 0) ArcRendu.piece("arbalete_carreau", new Matrix4f().translation(carreau(q)).rotate(new Quaternionf().rotationZ(Mth.HALF_PI)
                .slerp(new Quaternionf().rotationX(-Mth.HALF_PI).rotateY(Mth.PI), ArcRendu.doux((q - 0.25F) / 0.45F))), pose, buffers, light, overlay);
    }

    // ---------------------------------------------------------------- suivi

    private static Vue vue(LivingEntity e) {
        return VUES.computeIfAbsent(e, k -> new Vue());
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.isPaused()) return;
        for (AbstractClientPlayer p : mc.level.players()) {
            if (!Arbalete.est(p.getMainHandItem())) {
                VUES.remove(p);
                continue;
            }
            Etat etat = Arbalete.etat(p.getMainHandItem());
            boolean nouveau = !VUES.containsKey(p), sert = Arbalete.utilise(p);
            Vue v = vue(p);
            v.dO = v.d;
            v.piedO = v.pied;
            v.qO = v.q;
            v.mainO = v.main;
            v.viseO = v.vise;
            v.priseO = v.prise;
            v.phase = etat.phase();
            float t = sert ? Math.max(0, p.getTicksUsingItem() - etat.depuis()) : 0;
            boolean arme = sert && v.phase == Arbalete.DETENDUE, charge = sert && v.phase == Arbalete.ARMEE;
            float a = t / Arbalete.v("armer");
            v.d = v.phase > 0 ? 1 : arme ? ArcRendu.doux((a - 0.3F) / 0.65F) : Math.max(0, v.d - 0.2F);
            v.pied = Mth.clamp(v.pied + (arme ? 0.11F : -0.11F), 0, 1);
            v.q = v.phase == Arbalete.CHARGEE ? 1 : charge ? Math.min(0.99F, t / Arbalete.v("charger")) : 0;
            v.main = Mth.clamp(v.main + (charge ? 0.2F : -0.2F), 0, 1);
            v.vise = Mth.clamp(v.vise + (Arbalete.vise(p) && v.pied == 0 ? 0.13F : -0.16F), 0, 1);
            v.prise = PortClient.mainOccupee(p) ? 0 : Math.min(1, v.prise + 0.2F);
            if (nouveau) v.dO = v.d;
            if (nouveau || v.q < v.qO) v.qO = v.q;
        }
        tirer(mc);
    }

    /** Recul et corde qui vibre juste après le tir. */
    private static float claque(Player p, Vue v) {
        float t = p.tickCount + ArcRendu.partiel() - v.lache;
        return t < 0 || t > 9 ? 0 : (float) Math.exp(-t * 0.45F);
    }

    private static float vibre(Player p, Vue v) {
        return 0.7F * claque(p, v) * Mth.cos((p.tickCount + ArcRendu.partiel() - v.lache) * 2.6F);
    }

    /** Où va une main, dans le repère de l'arme. {@code cote} : 1 à droite de l'arme, -1 à gauche. */
    private static Vector3f main(boolean poignee, float cote, float d, float pied, float q, float occupe) {
        Vector3f m = new Vector3f(poignee ? POIGNEE : FUT);
        if (!poignee) m.lerp(carreau(q).add(0, 0.2F, q < 0.5F ? 0 : 3), occupe);
        return m.lerp(corde(d).add(cote * 2.7F, 0.2F, -0.4F), pied);
    }

    // ---------------------------------------------------------------- vue des autres

    /** Rotation qui tourne le devant de l'arme vers une direction, son dessus vers une autre (repère du modèle, y vers le bas). */
    private static Quaternionf vers(Vector3f devant, Vector3f dessus) {
        Vector3f z = new Vector3f(devant).normalize().negate(), y = new Vector3f(dessus).sub(new Vector3f(z).mul(z.dot(dessus))).normalize(), x = new Vector3f(y).cross(z);
        return new Quaternionf().setFromNormalized(new Matrix4f(x.x, x.y, x.z, 0, y.x, y.y, y.z, 0, z.x, z.y, z.z, 0, 0, 0, 0, 1));
    }

    /** Appelé à la fin de HumanoidModel.setupAnim : arme en travers du corps, à l'épaule, ou debout au sol le pied dans l'étrier. */
    public static void pose(HumanoidModel<?> model, LivingEntity e) {
        if (DeuxMainsClient.dessineBras() || !(e instanceof Player p) || !Arbalete.deuxMains(e)) return;
        Vue v = vue(e);
        boolean droitier = e.getMainArm() == HumanoidArm.RIGHT;
        float s = droitier ? 1 : -1, part = ArcRendu.partiel();
        boolean slim = e instanceof AbstractClientPlayer a && a.getSkin().model() == PlayerSkin.Model.SLIM;
        float paume = slim ? 0.5F : 1;
        ModelPart tient = droitier ? model.rightArm : model.leftArm, autre = droitier ? model.leftArm : model.rightArm;
        Matrix4f simple = dansLaMain(tient, s, paume);
        boolean gene = model.swimAmount > 0 || e.isFallFlying() || e.isSleeping() || ComaClient.couche(e);
        float k = gene ? 0 : ArcRendu.doux(Mth.lerp(part, v.priseO, v.prise));
        if (k <= 0) {
            v.place = simple;
            return;
        }
        float pied = ArcRendu.doux(Mth.lerp(part, v.piedO, v.pied)), vise = ArcRendu.doux(Mth.lerp(part, v.viseO, v.vise)),
                occupe = ArcRendu.doux(Mth.lerp(part, v.mainO, v.main)), d = Mth.lerp(part, v.dO, v.d), q = Mth.lerp(part, v.qO, v.q), c = claque(p, v);

        // Le corps : l'épaule gauche en avant pour viser, penché sur l'arme pour l'armer.
        float penche = pied * Mth.lerp(d, 0.8F, 0.3F), tour = s * Mth.lerp(vise, 20, 40) * DEG * (1 - pied);
        float assis = model.riding ? 0 : 1;
        penche *= assis;
        float accroupi = pied * assis * Mth.lerp(d, 3.4F, 0.6F), bas = accroupi + 12 - 12 * Mth.cos(penche), avant = -12 * Mth.sin(penche);
        Vector3f cou = new Vector3f(0, model.body.y + bas, model.body.z + avant - 1.2F * vise);
        Quaternionf buste = new Quaternionf().rotationX(model.body.xRot + penche).rotateY(tour);
        ArcRendu.tourner(model.body, buste, k);
        model.body.y = Mth.lerp(k, model.body.y, cou.y);
        model.body.z = Mth.lerp(k, model.body.z, cou.z);
        model.head.y += k * bas;
        model.head.z += k * (avant - 1.2F * vise);
        model.head.xRot = Mth.lerp(k * pied, model.head.xRot, 0.75F + 0.3F * (1 - d));
        model.head.yRot *= 1 - k * pied;
        model.head.zRot += s * 0.16F * vise * k;
        model.hat.copyFrom(model.head);
        ModelPart jambe = droitier ? model.rightLeg : model.leftLeg, appui = droitier ? model.leftLeg : model.rightLeg;
        plier(jambe, -5.5F, accroupi, pied * assis * k);
        plier(appui, 3, accroupi, pied * assis * k);

        // L'arme : trois tenues, mélangées.
        Quaternionf ou = vers(new Vector3f(0.8F * s, 0.42F, -0.5F), new Vector3f(0, -1, -0.25F));
        Vector3f pos = new Vector3f(-2.8F * s, 6.8F, -4.8F).add(0, cou.y - bas, 0);
        Quaternionf charge = vers(new Vector3f(0.45F * s, 0.1F, -0.9F), new Vector3f(0, -1, 0));
        ou.slerp(charge, occupe);
        pos.lerp(new Vector3f(-2.6F * s, 6 + cou.y - bas, -4.2F), occupe);
        Quaternionf tete = new Quaternionf().rotationZYX(0, model.head.yRot, model.head.xRot), epaule = new Quaternionf(tete).rotateZ(Mth.PI).rotateX(0.10F * c);
        Vector3f oeil = tete.transform(new Vector3f(-2.3F * s, -3.7F, -4.7F + 1.2F * c)).add(0, model.head.y, model.head.z);
        ou.slerp(epaule, vise);
        pos.lerp(oeil.sub(epaule.transform(new Vector3f(0, 5, 6)).mul(ECH3)), vise);
        Quaternionf debout = vers(new Vector3f(0, 1, 0), new Vector3f(0, -0.12F, -1));
        ou.slerp(debout, pied);
        pos.lerp(new Vector3f(-1.9F * s, 24 - 20.6F * ECH3, -7.6F), pied);
        Matrix4f arme = new Matrix4f().translation(pos).rotate(ou).scale(ECH3);

        for (int i = 0; i < 2; i++) {
            boolean poignee = i == 0;
            float cote = poignee ? s : -s;
            Vector3f ep = buste.transform(new Vector3f(-cote * 5, 2, 0)).add(cou);
            Vector3f main = arme.transformPosition(main(poignee, cote, d, pied, q, occupe));
            ArcRendu.bras(poignee ? tient : autre, poignee != droitier, ep, main, new Vector3f(-cote * (0.9F + 0.5F * pied), 0.9F - 0.6F * pied, 0.5F), paume, k);
        }
        // Le modèle est en pixels, l'arme en blocs.
        arme = new Matrix4f().translation(new Vector3f(pos).mul(PX)).rotate(ou).scale(ECH3 * PX);
        v.place = k >= 1 ? arme : new Matrix4f().translation(simple.getTranslation(new Vector3f()).lerp(arme.getTranslation(new Vector3f()), k))
                .rotate(simple.getUnnormalizedRotation(new Quaternionf()).slerp(ou, k)).scale(ECH3 * PX);
    }

    /** Jambe pliée au genou : le pied reste au sol, avancé de {@code -z} pixels, quand les hanches descendent. */
    private static void plier(ModelPart jambe, float z, float bas, float k) {
        if (k <= 0) return;
        float y = 12 - bas, genou = 2 * (float) Math.acos(Math.min(1, Mth.sqrt(y * y + z * z) / 12));
        jambe.xRot = Mth.lerp(k, jambe.xRot, (float) Mth.atan2(z, y) - genou / 2);
        jambe.y += bas * k;
        Genou.plier(jambe, genou * k);
    }

    /** Tenue d'une seule main, bras baissé : l'avant de l'arme prolonge le bras. */
    private static Matrix4f dansLaMain(ModelPart bras, float s, float paume) {
        PoseStack ps = new PoseStack();
        bras.translateAndRotate(ps);
        float a = Genou.angle(bras);
        Vector3f main = new Vector3f(-s * paume, Genou.COUDE + 4.5F * Mth.cos(a), 4.5F * Mth.sin(a)).mul(PX);
        return new Matrix4f().translation(ps.last().pose().transformPosition(main)).rotate(ps.last().pose().getUnnormalizedRotation(new Quaternionf())
                .mul(vers(new Vector3f(0, 0.75F, -0.65F), new Vector3f(0, -0.5F, -1)))).scale(ECH3 * PX).translate(-POIGNEE.x, -POIGNEE.y, -POIGNEE.z);
    }

    /** Place de l'arbalète dans la main, pour PortClient (modèle brut, milieu en 0). */
    static Matrix4f enMain(Player p, PlayerModel<?> model) {
        boolean droitier = p.getMainArm() == HumanoidArm.RIGHT;
        boolean slim = p instanceof AbstractClientPlayer a && a.getSkin().model() == PlayerSkin.Model.SLIM;
        return dansLaMain(droitier ? model.rightArm : model.leftArm, droitier ? 1 : -1, slim ? 0.5F : 1).scale(16);
    }

    public static final class Couche extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
        public Couche(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
            super(parent);
        }

        @Override
        public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer p, float limbSwing, float limbSwingAmount,
                           float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
            if (!Arbalete.deuxMains(p) || PortClient.mainOccupee(p) || ComaClient.couche(p) || p.isInvisible()) return;
            Vue v = VUES.get(p);
            if (v == null || v.place == null) return;
            pose.pushPose();
            pose.mulPose(v.place);
            dessiner(p.getMainHandItem(), Mth.lerp(partialTick, v.dO, v.d), Mth.lerp(partialTick, v.qO, v.q), vibre(p, v), pose, buffers, light, OverlayTexture.NO_OVERLAY);
            pose.popPose();
        }
    }

    // ---------------------------------------------------------------- 1re personne

    private static Matrix4f place(float x, float y, float z, float rx, float ry, float rz) {
        return new Matrix4f().translation(x, y, z).rotateY(ry * DEG).rotateX(rx * DEG).rotateZ(rz * DEG).scale(ECH1);
    }

    private static Matrix4f entre(Matrix4f a, Matrix4f b, float k) {
        return new Matrix4f().translation(a.getTranslation(new Vector3f()).lerp(b.getTranslation(new Vector3f()), k))
                .rotate(a.getUnnormalizedRotation(new Quaternionf()).slerp(b.getUnnormalizedRotation(new Quaternionf()), k)).scale(ECH1);
    }

    /** L'œil est contre la lunette : on ne voit plus que son image. */
    private static float lunette(Player p) {
        Vue v = VUES.get(p);
        return v == null ? 0 : Mth.clamp((Mth.lerp(ArcRendu.partiel(), v.viseO, v.vise) - 0.75F) * 4, 0, 1);
    }

    private static boolean dansLaLunette(@Nullable LocalPlayer p) {
        return p != null && Arbalete.deuxMains(p) && Minecraft.getInstance().getCameraEntity() == p && Minecraft.getInstance().options.getCameraType().isFirstPerson() && lunette(p) > 0;
    }

    @SubscribeEvent
    public static void onMain(RenderHandEvent event) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || !Arbalete.deuxMains(p) || p.isScoping()) return;
        ItemStack arme = event.getItemStack();
        if (event.getHand() != InteractionHand.MAIN_HAND || !Arbalete.est(arme)) return;
        event.setCanceled(true);
        if (p.isInvisible() || dansLaLunette(p)) return;
        Vue v = vue(p);
        float part = event.getPartialTick(), equip = event.getEquipProgress(), c = claque(p, v), s = p.getMainArm() == HumanoidArm.RIGHT ? 1 : -1;
        float pied = ArcRendu.doux(Mth.lerp(part, v.piedO, v.pied)), vise = ArcRendu.doux(Mth.lerp(part, v.viseO, v.vise)),
                occupe = ArcRendu.doux(Mth.lerp(part, v.mainO, v.main)), d = Mth.lerp(part, v.dO, v.d), q = Mth.lerp(part, v.qO, v.q);
        Matrix4f m = place(0.24F * s, -0.29F, -0.62F, 2, 7 * s, -4 * s);
        m = entre(m, place(0.10F * s, -0.38F, -0.64F, 22, 10 * s, -6 * s), occupe);
        m = entre(m, place(0, -5 * ECH1, -0.52F, 0, 0, 0), vise);
        // On la regarde d'au-dessus pendant qu'on tire la corde vers soi.
        m = entre(m, place(0, -0.46F + 0.03F * d, -0.62F, 38, 0, 0), pied);
        if (c != 0) m = new Matrix4f().translation(0, 0.01F * c, 0.09F * c).rotateX(0.07F * c).mul(m);
        PoseStack geste = new PoseStack();
        if (PortClient.premierePersonne(geste, p, arme, (int) s, equip)) m = new Matrix4f(geste.last().pose()).mul(m);
        else m = new Matrix4f().translation(0, -0.8F * equip, 0).mul(m);
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        pose.mulPose(m);
        dessiner(arme, d, q, vibre(p, v), pose, event.getMultiBufferSource(), event.getPackedLight(), OverlayTexture.NO_OVERLAY);
        pose.popPose();
        for (int i = 0; i < 2; i++) {
            float cote = i == 0 ? s : -s;
            Vector3f main = m.transformPosition(main(i == 0, cote, d, pied, q, occupe));
            DeuxMainsClient.bras(event, p, cote > 0, main, new Vector3f(cote * Mth.lerp(pied, 0.85F, 0.6F), -0.85F - 0.8F * equip, -0.15F));
        }
    }

    // ---------------------------------------------------------------- lunette

    private static float zoom() {
        return Math.max(1, Arbalete.v("zoom") / 10F);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onChamp(ViewportEvent.ComputeFov event) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (!event.usedConfiguredFov() || !dansLaLunette(p)) return;
        double plein = 2 * Math.atan(Math.tan(event.getFOV() * 0.5 * DEG) / zoom()) / DEG;
        event.setFOV(Mth.lerp(lunette(p), event.getFOV(), plein));
    }

    /** L'image est grossie : la souris va moins vite d'autant. */
    @SubscribeEvent
    public static void onSouris(CalculatePlayerTurnEvent event) {
        if (!dansLaLunette(Minecraft.getInstance().player)) return;
        event.setMouseSensitivity(((event.getMouseSensitivity() * 0.6 + 0.2) / Math.cbrt(zoom()) - 0.2) / 0.6);
    }

    @SubscribeEvent
    public static void onCroix(RenderGuiLayerEvent.Pre event) {
        if (event.getName().equals(VanillaGuiLayers.CROSSHAIR) && dansLaLunette(Minecraft.getInstance().player)) event.setCanceled(true);
    }

    /** Le tour noir de la lunette et son réticule : la croix pour 20 m, puis un trait par distance, là où tombe le carreau. */
    @SubscribeEvent
    public static void onLunette(RenderGuiEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (!dansLaLunette(mc.player)) return;
        GuiGraphics g = event.getGuiGraphics();
        // En vrais pixels de l'écran, pour un rond bien net.
        float ech = (float) mc.getWindow().getGuiScale();
        int w = mc.getWindow().getWidth(), h = mc.getWindow().getHeight(), cx = w / 2, cy = h / 2, r = (int) (h * 0.44F), noir = 0xFF050607;
        g.pose().pushPose();
        g.pose().scale(1 / ech, 1 / ech, 1);
        g.fill(0, 0, w, cy - r, noir);
        g.fill(0, cy + r, w, h, noir);
        for (int y = -r; y < r; y += 2) {
            int x = (int) Math.sqrt(r * r - (y + 1) * (y + 1));
            g.fill(0, cy + y, cx - x, cy + y + 2, noir);
            g.fill(cx + x, cy + y, w, cy + y + 2, noir);
            for (int i = 0; i < 4; i++) {   // bord flou
                int e = r / 40 + 1, voile = 0xA0 - i * 0x28 << 24;
                g.fill(cx - x + i * e, cy + y, cx - x + (i + 1) * e, cy + y + 2, voile);
                g.fill(cx + x - (i + 1) * e, cy + y, cx + x - i * e, cy + y + 2, voile);
            }
        }
        int t = Math.max(1, h / 540), gros = 3 * t, encre = 0xE0101010;
        g.fill(cx - r, cy - gros / 2, cx - r / 2, cy - gros / 2 + gros, encre);
        g.fill(cx + r / 2, cy - gros / 2, cx + r, cy - gros / 2 + gros, encre);
        g.fill(cx - gros / 2, cy + r * 3 / 5, cx - gros / 2 + gros, cy + r, encre);
        g.fill(cx - r / 2, cy, cx + r / 2, cy + t, encre);
        g.fill(cx, cy - r / 2, cx + t, cy + r * 3 / 5, encre);
        double base = Arc.chute(Arc.Type.CARREAU, Arc.POINTS[0]), unite = h * 0.5 / Math.tan(ArcRendu.champ * 0.5 * DEG);
        for (int i = 0; i < Arc.POINTS.length; i++) {
            int y = cy + (int) Math.round(Math.tan(Arc.chute(Arc.Type.CARREAU, Arc.POINTS[i]) - base) * unite), l = r / (8 + 3 * i);
            if (i > 0) g.fill(cx - l, y, cx + l, y + t, encre);
            g.fill(cx - t, y - t, cx + 2 * t, y + 2 * t, 0xFFE02A20);
        }
        g.pose().popPose();
    }

    // ---------------------------------------------------------------- tirer

    /** Clic gauche, arme prête : la détente part. */
    private static void tirer(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null) return;
        boolean presse = mc.options.keyAttack.isDown();
        if (bloque) {
            if (!presse && !mc.options.keyUse.isDown()) bloque = false;
            return;
        }
        ItemStack arme = p.getMainHandItem();
        if (!presse || mc.screen != null || !Arbalete.deuxMains(p) || PortClient.mainOccupee(p) || Arbalete.etat(arme).phase() == Arbalete.DETENDUE) return;
        PacketDistributor.sendToServer(new Arbalete.Detente());
        Arbalete.tire.accept(p.getId());
        arme.set(Arbalete.ETAT.get(), new Etat(Arbalete.DETENDUE, 0));
        p.stopUsingItem();
        bloque = true;
    }

    @SubscribeEvent
    public static void onClic(InputEvent.InteractionKeyMappingTriggered event) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || !Arbalete.deuxMains(p) || !bloque && !(event.isAttack() && Arbalete.etat(p.getMainHandItem()).phase() != Arbalete.DETENDUE)) return;
        event.setCanceled(true);
        event.setSwingHand(false);
    }

    /** L'arme est lourde de l'avant : la visée flotte un peu, moins accroupi. */
    @SubscribeEvent
    public static void onImage(RenderFrameEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.isPaused()) return;
        float x = 0, y = 0;
        boolean vise = Arbalete.vise(p);
        if (vise) {
            float t = p.tickCount + ArcRendu.partiel(), ampleur = (0.10F + (float) Math.min(0.5, p.getDeltaMovement().horizontalDistance() * 5))
                    * (p.isCrouching() ? 0.4F : 1) * Arbalete.v("tremble") / 100F;
            x = ampleur * (Mth.sin(t * 0.071F) + 0.5F * Mth.sin(t * 0.19F + 1));
            y = ampleur * (Mth.sin(t * 0.059F + 2) + 0.4F * Mth.sin(t * 0.17F));
        }
        float dx = x - decalX, dy = y - decalY;
        decalX = x;
        decalY = y;
        if (!vise || dx == 0 && dy == 0) return;
        p.setYRot(p.getYRot() + dx);
        p.yRotO += dx;
        float haut = Mth.clamp(p.getXRot() + dy, -90, 90);
        p.xRotO += haut - p.getXRot();
        p.setXRot(haut);
    }
}
