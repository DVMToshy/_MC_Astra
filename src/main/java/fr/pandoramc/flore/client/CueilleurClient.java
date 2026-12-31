package fr.pandoramc.flore.client;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;

import fr.pandoramc.articulation.client.Genou;
import fr.pandoramc.defibrillateur.client.DefibrillateurClient;
import fr.pandoramc.flore.Cueillette;
import fr.pandoramc.flore.FloreBlock;
import fr.pandoramc.flore.FloreReglages;
import fr.pandoramc.mob.client.DepeceurClient;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.model.data.ModelData;

/**
 * Le geste de celui qui cueille, vu par tous : à genoux devant la plante (debout si elle est haute), les mains sur la tige.
 * Il tire et la plante s'étire vers lui, ou il passe la lame et la tige s'ouvre ({@link Tige}). Puis il la ramène contre lui.
 * À la 1re personne, on voit ses deux bras et le couteau dans le monde. Le mini-jeu est dans {@link CueilletteClient}.
 */
public final class CueilleurClient {
    private static final float GENOUX_MS = 450, SORTIE_MS = 750, TAILLE_MS = 240;
    /** Longueur du bras, et du manche au bout de la lame en pixels du modèle et dans le monde. */
    private static final float BRAS = 10, POING = 2, PIXEL = 0.9375F / 16;

    /** La cueillette d'un joueur : les valeurs affichées rejoignent en douceur celles reçues. */
    static final class Vue {
        final ClientLevel level;
        final BlockPos pos;
        final BlockState state;
        final Tige tige;
        final int coupes;
        /** Le couteau, et le côté de la main qui le tient : 1 à droite, -1 à gauche. */
        final ItemStack lame;
        final float cote;
        final boolean genoux;
        /** Au couteau, {@code tension} est la place de la lame sur la ligne. */
        float progres, tension, butProgres, butTension, penche = -1, avance = 0;
        int etape = Cueillette.TIRE;
        long startAt = Util.getMillis(), endAt = 0, crackAt = -10_000, image = startAt;
        @Nullable Vector3f pointe;

        Vue(ClientLevel level, BlockPos pos, BlockState state, @Nullable LivingEntity who) {
            this.level = level;
            this.pos = pos;
            this.state = state;
            InteractionHand main = who == null ? null : Cueillette.knife(who);
            lame = main == null ? ItemStack.EMPTY : who.getItemInHand(main).copy();
            coupes = main == null ? 0 : FloreReglages.get().couteau().coupes();
            cote = main == null || (who.getMainArm() == HumanoidArm.RIGHT) == (main == InteractionHand.MAIN_HAND) ? 1 : -1;
            tige = new Tige(level, pos, state, coupes);
            genoux = who == null || prise().y - who.getY() < 1.2;
        }

        /** Où la main tient la tige, dans le monde. */
        Vec3 prise() {
            return tige.pied.add(new Vec3(new Vector3f(tige.dir).mul(tige.prise())));
        }

        /** Il s'installe puis se relève en douceur, de 0 à 1. */
        float force() {
            long now = Util.getMillis();
            float tenue = etape == Cueillette.OK ? SORTIE_MS - 150 : 0;
            return Tige.doux(Math.min((now - startAt) / GENOUX_MS, etape == Cueillette.TIRE ? 1 : 1 - (now - endAt - tenue) / GENOUX_MS));
        }

        /** Entièrement relevé. */
        boolean over(long now) {
            return etape != Cueillette.TIRE && now - endAt > (etape == Cueillette.OK ? SORTIE_MS - 150 : 0) + GENOUX_MS;
        }

        /** La lame vient d'entamer la tige : de 1 à 0. */
        float taillade() {
            return tige.faites == 0 ? 0 : Mth.clamp(1 - (Util.getMillis() - tige.coupeA[tige.faites - 1]) / 420F, 0, 1);
        }

        void avance(LivingEntity who, boolean moi, float partial) {
            long now = Util.getMillis();
            float dt = Math.min(100, now - image);
            image = now;
            if (moi && etape == Cueillette.TIRE) CueilletteClient.raconte(this);
            float k = 1 - (float) Math.exp(-dt / 110);
            progres += (butProgres - progres) * k;
            tension += (butTension - tension) * (moi && coupes > 0 ? 1 : coupes > 0 ? 1 - (float) Math.exp(-dt / 60) : k);
            tige.now = now;
            tige.regarde(who.getPosition(partial));
            tige.craque = Math.max(0, 1 - (now - crackAt) / 320F);
            tige.tension = coupes > 0 ? 0.25F + 0.5F * taillade() : tension;
            tige.progres = coupes > 0 ? 0 : progres;
            int f = etape == Cueillette.OK ? coupes : Math.min(coupes, Math.round(butProgres * coupes));
            while (tige.faites < f) tige.coupeA[tige.faites++] = now;
            tige.part = etape == Cueillette.OK ? Mth.clamp((now - endAt) / SORTIE_MS, 0, 1) : 0;
            if (tige.part > 0) {
                Vec3 sac = who.getPosition(partial).add(0, genoux ? 0.72 : 1.05, 0).add(new Vec3(tige.devant()).multiply(1, 0, 1).scale(-0.42));
                tige.emporte.set(sac.subtract(tige.pied).toVector3f().sub(tige.main(0, 0)).mul(Tige.doux(tige.part * 1.15F)));
                tige.emporte.y += 0.12F * Mth.sin(tige.part * Mth.PI);
            }
            if (coupes > 0) lame(dt);
        }

        /** La pointe va et vient devant la ligne ; dans le vert, elle traverse la tige d'un coup. */
        private void lame(float dt) {
            int i = Math.min(tige.faites, coupes - 1);
            Vector3f but = tige.ligne(i, tension);
            float c = tige.faites == 0 ? 1 : (Util.getMillis() - tige.coupeA[tige.faites - 1]) / TAILLE_MS;
            if (c < 1) {
                float e = Tige.doux(c);
                but = tige.ligne(tige.faites - 1, cote > 0 ? 1.1F - 1.2F * e : 1.2F * e - 0.1F).sub(new Vector3f(tige.devant()).mul(0.1F * Mth.sin(c * Mth.PI)));
            }
            pointe = pointe == null ? but : pointe.lerp(but, 1 - (float) Math.exp(-dt / 28));
        }

        /** Une main, depuis le pied de la plante ; {@code s} : 1 à droite, -1 à gauche. */
        Vector3f main(float s) {
            if (coupes > 0) return s == cote ? poing() : tige.tenue(0.03F * s, 0);
            // À deux mains, l'une au-dessus de l'autre.
            float d = Math.min(0.05F, tige.haut * 0.12F);
            return tige.tenue(0.045F * s, s > 0 ? d : -d);
        }

        /** Le manche part vers lui, du côté de la main. */
        Vector3f manche() {
            return new Vector3f(tige.devant()).mul(0.62F).add(new Vector3f(tige.droite).mul(0.62F * cote)).add(0, 0.12F, 0).normalize();
        }

        float longueur() {
            return cueillette(lame) ? 0.37F : 0.5F;
        }

        private Vector3f poing() {
            Vector3f p = manche().mul(longueur()).add(pointe == null ? tige.ligne(0, 0.5F) : pointe);
            // La tige est coupée : la lame s'écarte.
            float s = Tige.doux(tige.part * 2);
            return p.add(new Vector3f(tige.droite).mul(0.2F * cote * s)).add(new Vector3f(tige.devant()).mul(0.1F * s));
        }
    }

    private static boolean cueillette(ItemStack s) {
        return BuiltInRegistries.ITEM.getKey(s.getItem()).equals(Cueillette.COUTEAU);
    }

    private static final Map<Integer, Vue> VUES = new HashMap<>();

    private CueilleurClient() {}

    @Nullable
    static Vue vue(int entity) {
        return VUES.get(entity);
    }

    /** Il cueille, ou se relève. */
    public static boolean active(LivingEntity entity) {
        return !VUES.isEmpty() && entity instanceof Player && VUES.containsKey(entity.getId());
    }

    static void recevoir(Cueillette.Vue p) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        Vue v = VUES.get(p.entity());
        boolean moi = mc.player != null && mc.player.getId() == p.entity();
        if (p.etape() != Cueillette.TIRE && p.etape() != Cueillette.RATE) {
            if (v == null || !v.pos.equals(p.pos())) return;
            finit(v, p.etape());
            if (moi && p.etape() == Cueillette.ABANDON) CueilletteClient.arrete(p.pos());
            return;
        }
        if (v == null || !v.pos.equals(p.pos()) || v.etape != Cueillette.TIRE) {
            BlockState state = mc.level.getBlockState(p.pos());
            if (!(state.getBlock() instanceof FloreBlock)) return;
            Vue neuve = new Vue(mc.level, p.pos(), state, mc.level.getEntity(p.entity()) instanceof LivingEntity l ? l : null);
            // Encore à genoux de la plante d'avant : il ne se relève pas.
            if (v != null && v.genoux == neuve.genoux) neuve.startAt -= (long) (v.force() * GENOUX_MS);
            VUES.put(p.entity(), v = neuve);
        }
        if (p.etape() == Cueillette.RATE) v.crackAt = Util.getMillis();
        v.butProgres = p.progres();
        v.butTension = p.tension();
    }

    static void finit(@Nullable Vue v, int etape) {
        if (v == null || v.etape != Cueillette.TIRE) return;
        v.etape = etape;
        v.endAt = Util.getMillis();
        if (etape == Cueillette.ABANDON) v.butProgres = 0;
        if (v.coupes == 0) v.butTension = 0;
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        VUES.clear();
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || VUES.isEmpty()) return;
        long now = Util.getMillis();
        VUES.entrySet().removeIf(e -> {
            Vue v = e.getValue();
            return v.over(now) || v.level != mc.level || !(mc.level.getEntity(e.getKey()) instanceof Player)
                    || v.etape == Cueillette.TIRE && !mc.level.getBlockState(v.pos).is(v.state.getBlock());
        });
        for (var e : VUES.entrySet()) {
            Vue v = e.getValue();
            if (v.etape != Cueillette.TIRE || !(mc.level.getEntity(e.getKey()) instanceof Player p)) continue;
            Vec3 d = v.prise().subtract(p.position());
            if (d.horizontalDistanceSqr() > 0.01) p.yBodyRot = Mth.approachDegrees(p.yBodyRot, (float) (Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90F, 18F);
            CueilletteClient.effects(mc.level, v);
        }
    }

    // ---- la plante et ses bras à la 1re personne ----

    @SubscribeEvent
    public static void onMonde(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || VUES.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        Vec3 cam = event.getCamera().getPosition();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        for (var e : VUES.entrySet()) {
            Vue v = e.getValue();
            if (!(mc.level.getEntity(e.getKey()) instanceof LivingEntity who)) continue;
            v.avance(who, who == mc.player, partial);
            // Le bloc ne montre que les racines tant qu'on la cueille ; cueillie, elle part dans sa main.
            BlockState ici = mc.level.getBlockState(v.pos);
            boolean tenue = ici.hasProperty(FloreBlock.CUEILLIE) && ici.getValue(FloreBlock.CUEILLIE);
            if (v.etape == Cueillette.OK ? v.tige.part < 1 : v.etape != Cueillette.FAIL && tenue) plante(event.getPoseStack(), buffers, mc, v, cam);
        }
        buffers.endBatch();
        Vue v = VUES.get(mc.player.getId());
        if (v != null && !event.getCamera().isDetached() && mc.getCameraEntity() == mc.player) mesBras(event.getPoseStack(), buffers, mc.player, v, cam);
        buffers.endBatch();
    }

    private static void plante(PoseStack ps, MultiBufferSource buffers, Minecraft mc, Vue v, Vec3 cam) {
        BakedModel model = PousseModel.plant(mc.getBlockRenderer().getBlockModelShaper(), v.state);   // sans les racines : elles restent au sol
        RandomSource random = RandomSource.create();
        long seed = v.state.getSeed(v.pos);
        random.setSeed(seed);
        PoseStack droite = new PoseStack();
        droite.translate(v.pos.getX() - v.tige.pied.x, v.pos.getY() - v.tige.pied.y, v.pos.getZ() - v.tige.pied.z);
        Vector3f lieu = v.tige.pied.subtract(cam).toVector3f();
        for (RenderType type : model.getRenderTypes(v.state, random, ModelData.EMPTY)) {
            Tige.Plieur pli = v.tige.new Plieur(ps.last(), buffers.getBuffer(type), lieu);
            mc.getBlockRenderer().getModelRenderer().tesselateBlock(mc.level, model, v.state, v.pos, droite, pli,
                    false, random, seed, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, type);
            pli.fin();
        }
    }

    private static void mesBras(PoseStack ps, MultiBufferSource buffers, LocalPlayer p, Vue v, Vec3 cam) {
        float k = v.force(), bas = 0.6F * (1 - k);
        int lum = LevelRenderer.getLightColor(p.level(), BlockPos.containing(p.getX(), p.getY() + 0.8, p.getZ()));
        Matrix4f vue = new Matrix4f().rotation(Minecraft.getInstance().gameRenderer.getMainCamera().rotation()), retour = new Matrix4f(vue).invert();
        Vector3f o = v.tige.pied.subtract(cam).toVector3f();
        float tremble = v.coupes > 0 ? 0 : 0.005F * v.tension * (float) Math.sin(Util.getMillis() / 23.0);
        for (int i = 0; i < 2; i++) {
            float s = i == 0 ? 1 : -1;
            boolean couteau = v.coupes > 0 && s == v.cote;
            // Tout est posé dans le repère de la vue : x à droite, y en haut, z vers nous.
            Vector3f main = new Vector3f(0.28F * s, -0.4F, -0.6F).lerp(retour.transformPosition(v.main(s).add(o)), k);
            main.y += tremble - bas;
            if (couteau) {
                Vector3f prise = vue.transformPosition(new Vector3f(main));
                lame(ps, buffers, lum, p, v, prise, v.manche().negate().add(prise), new Vector3f(v.tige.devant()).negate(), 16);
            }
            // Le poing se referme autour de la tige ou du manche : le bras va un peu plus loin.
            // Les bras viennent des côtés : on voit la tige entre les deux.
            Vector3f epaule = new Vector3f(0.85F * s, -0.62F - bas, -0.12F);
            main.add(new Vector3f(main).sub(epaule).normalize().mul(couteau ? POING * PIXEL : 0.05F));
            DepeceurClient.bras(ps, buffers, p, vue, main, epaule, s, lum);
        }
    }

    /** Le couteau, du poing vers la pointe ; {@code bloc} : pixels de cette pose dans un bloc du monde. */
    private static void lame(PoseStack ps, MultiBufferSource buffers, int lum, Player p, Vue v, Vector3f prise, Vector3f pointe, Vector3f fil, float bloc) {
        Vector3f y = new Vector3f(pointe).sub(prise).normalize(), z = new Vector3f(fil).negate();
        z.sub(new Vector3f(y).mul(z.dot(y)));
        if (z.lengthSquared() < 1.0E-4F) z.set(y.z, y.x, y.y).sub(new Vector3f(y).mul(z.dot(y)));
        z.normalize();
        Vector3f x = new Vector3f(y).cross(z);
        // Hauteur de la prise et longueur jusqu'à la pointe, dans le modèle de l'objet.
        boolean petit = cueillette(v.lame);
        float tient = petit ? 3.5F : 3, longueur = petit ? 13 : 22;
        ps.pushPose();
        ps.mulPose(new Matrix4f(x.x, x.y, x.z, 0, y.x, y.y, y.z, 0, z.x, z.y, z.z, 0, prise.x, prise.y, prise.z, 1)
                .scale(v.longueur() * bloc / longueur).translate(0, (8 - tient) / 16, 0.5F / 16));
        Minecraft.getInstance().getItemRenderer().renderStatic(p, v.lame, ItemDisplayContext.NONE, false, ps, buffers, p.level(), lum, OverlayTexture.NO_OVERLAY, 0);
        ps.popPose();
    }

    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p != null && active(p)) event.setCanceled(true);
    }

    /** À genoux, les yeux descendent vers la plante ; ils partent un peu en arrière quand il tire. */
    @Nullable
    public static Vec3 oeil(Entity entity, boolean dehors, Vec3 position, float partiel) {
        Vue v = dehors || VUES.isEmpty() ? null : VUES.get(entity.getId());
        if (v == null || !v.genoux || entity != Minecraft.getInstance().player || entity.isPassenger()) return null;
        Vec3 devant = Vec3.directionFromRotation(0, entity.getViewYRot(partiel)).scale(0.06 - (v.coupes > 0 ? 0 : 0.08 * v.tension) - 0.12 * v.tige.part);
        return position.lerp(entity.getPosition(partiel).add(devant).add(0, DepeceurClient.OEIL, 0), v.force());
    }

    // ---- vu de l'extérieur ----

    /** Un point compté depuis le pied de la plante, dans le modèle du joueur, en pixels. */
    private static Vector3f modele(Player p, Vue v, Vector3f point, float partiel) {
        return DepeceurClient.repere(p, partiel).invert().transformPosition(new Vector3f(point).add(v.tige.pied.subtract(p.getPosition(partiel)).toVector3f()));
    }

    /** Appelé à la fin de HumanoidModel.setupAnim. */
    public static void pose(HumanoidModel<?> model, LivingEntity entity) {
        if (VUES.isEmpty() || !(entity instanceof Player player) || player.isPassenger()) return;
        Vue v = VUES.get(player.getId());
        Minecraft mc = Minecraft.getInstance();
        if (v == null || player == mc.player && mc.options.getCameraType().isFirstPerson() && mc.screen == null) return;
        float partiel = mc.getTimer().getGameTimeDeltaPartialTick(true), k = v.force();
        Vector3f[] mains = {modele(player, v, v.main(1), partiel), modele(player, v, v.main(-1), partiel)};
        Vector3f regard = modele(player, v, v.tige.tenue(0, 0), partiel);
        ModelPart[] bras = {model.rightArm, model.leftArm};
        if (v.genoux) {
            float[] a = agenouille(model, mains, regard, v.penche, v.avance, k);
            v.penche = a[0];
            v.avance = a[1];
        } else {
            for (int i = 0; i < 2; i++) tend(bras[i], new Vector3f(bras[i].x, bras[i].y, bras[i].z), mains[i], k);
        }
        model.hat.copyFrom(model.head);
        if (model instanceof PlayerModel<?> pm) {
            pm.jacket.copyFrom(model.body);
            pm.rightPants.copyFrom(model.rightLeg);
            pm.leftPants.copyFrom(model.leftLeg);
            pm.rightSleeve.copyFrom(model.rightArm);
            pm.leftSleeve.copyFrom(model.leftArm);
        }
    }

    /**
     * À genoux, les deux mains sur ces points (dans le modèle du joueur, en pixels). {@code penche} (-1 la première fois) et
     * {@code avance} sont ceux de l'image d'avant ; rend les nouveaux.
     */
    public static float[] agenouille(HumanoidModel<?> model, Vector3f[] mains, Vector3f regard, float penche, float avance, float k) {
        ModelPart[] bras = {model.rightArm, model.leftArm}, jambes = {model.rightLeg, model.leftLeg};
        // Il se penche juste assez pour que ses deux mains arrivent, puis s'avance sur les genoux.
        float veut = 0.3F;
        while (veut < 0.8F && loin(mains, veut) > 0) veut += 0.03F;
        float suit = penche < 0 ? 1 : 0.18F;
        penche = penche < 0 ? veut : Mth.lerp(suit, penche, veut);
        avance = Mth.lerp(suit, avance, Mth.clamp(loin(mains, penche), 0, 8));
        float cuisse = -DefibrillateurClient.cuisse(penche);
        for (Vector3f m : mains) m.z += avance;
        Vector3f bassin = DefibrillateurClient.bassin(penche);
        float haut = bassin.y - DefibrillateurClient.DOS * Mth.cos(penche), avant = bassin.z - DefibrillateurClient.DOS * Mth.sin(penche);
        model.body.setRotation(Mth.lerp(k, model.body.xRot, penche), model.body.yRot * (1 - k), 0);
        model.body.y = Mth.lerp(k, model.body.y, haut);
        model.body.z = Mth.lerp(k, model.body.z, avant);
        model.head.y = Mth.lerp(k, model.head.y, haut);
        model.head.z = Mth.lerp(k, model.head.z, avant);
        float baisse = (float) Mth.atan2(regard.y - haut + 4, Math.max(2, avant - regard.z - avance));
        model.head.setRotation(Mth.lerp(k, model.head.xRot, Mth.clamp(baisse, 0, 1.1F)), model.head.yRot * (1 - k), 0);
        for (int i = 0; i < 2; i++) {
            ModelPart jambe = jambes[i];
            jambe.y = Mth.lerp(k, jambe.y, bassin.y);
            jambe.z = Mth.lerp(k, jambe.z, bassin.z);
            jambe.setRotation(Mth.lerp(k, jambe.xRot, cuisse), Mth.lerp(k, jambe.yRot, i == 0 ? 0.12F : -0.12F), Mth.lerp(k, jambe.zRot, i == 0 ? 0.04F : -0.04F));
            Genou.plier(jambe, k * (Mth.HALF_PI - cuisse));
            tend(bras[i], DefibrillateurClient.epaule(i, penche, 0), mains[i], k);
        }
        for (ModelPart m : List.of(model.body, model.head, model.rightArm, model.leftArm, model.rightLeg, model.leftLeg)) m.z -= avance * k;
        return new float[] {penche, avance};
    }

    /** Ce qui manque au bras le plus court pour arriver, quand il est penché de cet angle. */
    private static float loin(Vector3f[] mains, float penche) {
        return Math.max(DefibrillateurClient.epaule(0, penche, 0).distance(mains[0]), DefibrillateurClient.epaule(1, penche, 0).distance(mains[1])) - BRAS;
    }

    /** Le bras se tend de l'épaule vers la main. */
    public static void tend(ModelPart bras, Vector3f epaule, Vector3f main, float k) {
        float[] a = DefibrillateurClient.angles(new Vector3f(main).sub(epaule).normalize());
        bras.x = Mth.lerp(k, bras.x, epaule.x);
        bras.y = Mth.lerp(k, bras.y, epaule.y);
        bras.z = Mth.lerp(k, bras.z, epaule.z);
        bras.setRotation(Mth.lerp(k, bras.xRot, a[0]), bras.yRot * (1 - k), Mth.lerp(k, bras.zRot, a[1]));
    }

    /** Le couteau dans la main de celui qui cueille (à la place de l'objet tenu). */
    public static final class CouteauLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
        public CouteauLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
            super(parent);
        }

        @Override
        public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer player, float limbSwing,
                           float limbSwingAmount, float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
            Vue v = VUES.get(player.getId());
            if (v == null || v.coupes == 0 || player.isInvisible()) return;
            ModelPart bras = v.cote > 0 ? getParentModel().rightArm : getParentModel().leftArm;
            Matrix4f m = new Matrix4f().translate(bras.x, bras.y, bras.z).rotateZYX(bras.zRot, bras.yRot, bras.xRot);
            Vector3f prise = m.transformPosition(new Vector3f(-v.cote, BRAS - POING, 0));
            // Debout, la lame prolonge la main vers l'avant ; devant la plante, elle va à la tige.
            Vector3f devant = m.transformDirection(new Vector3f(0, 0, -1));
            Matrix4f monde = DepeceurClient.repere(player, partialTick).invert();
            devant.lerp(monde.transformDirection(v.manche().negate()).normalize(), v.force());
            Vector3f fil = monde.transformDirection(new Vector3f(v.tige.devant()).negate());
            pose.pushPose();
            pose.scale(1 / 16F, 1 / 16F, 1 / 16F);
            lame(pose, buffers, light, player, v, prise, devant.add(prise), fil, 16 / PIXEL);
            pose.popPose();
        }
    }
}
