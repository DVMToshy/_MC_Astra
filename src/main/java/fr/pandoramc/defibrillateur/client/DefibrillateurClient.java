package fr.pandoramc.defibrillateur.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import fr.pandoramc.articulation.client.Genou;
import fr.pandoramc.blessures.Blessures;
import fr.pandoramc.blessures.Impact;
import fr.pandoramc.blessures.client.SoinsAnimations;
import fr.pandoramc.coma.client.ComaClient;
import fr.pandoramc.defibrillateur.Defibrillateur;
import fr.pandoramc.defibrillateur.Defibrillateur.Appareil;
import fr.pandoramc.defibrillateur.Defibrillateur.Lien;
import fr.pandoramc.loot.client.SearchAnimations;
import net.minecraft.Util;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.RenderNameTagEvent;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Le défibrillateur en service, vu par tout le monde : deux câbles vont de l'appareil aux électrodes, dans les mains du
 * soignant puis collées sur la poitrine du joueur couché, et son corps se soulève à chaque choc.
 */
public final class DefibrillateurClient {
    private static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath("neoforge", "white");
    private static final int PANS = 5;
    private static final double RAYON = Fil.RAYON;
    private static final int[] CABLES = {0xFF2B2D33, 0xFF8C2B2B};
    private static final int COQUE = 0xFFE9ECEF, GEL = 0xFF5E93C4, BOUTON = 0xFF3A3D44;
    /** Bras tendus de celui qui tient les électrodes. */
    private static final float BRAS_X = -1.0F, BRAS_Y = -0.12F, BAISSE = -0.4F;
    /** Durée de la secousse d'un choc. */
    private static final float CHOC_MS = 520;
    /** Trajet des électrodes quand elles changent de mains, et leur taille pour ceux qui regardent. */
    private static final float TRAJET_MS = 380, LEVER_MS = 500, GRANDE = 1.3F;
    /** Temps pour s'agenouiller, et pour appuyer sur une électrode avant de la lâcher. */
    private static final float GENOUX_MS = 450, APPUI_MS = 550;
    /** Hauteur de l'électrode tenue au-dessus de la peau, en pixels. */
    public static final float SURVOL = 3;
    /** À genoux : place des genoux au sol, en pixels du modèle, puis angles de la tête et du buste au repos. */
    private static final float GENOU_Y = 22, GENOU_Z = 0.2F, TETE = 0.3F, REPOS = 0.32F;
    /** Longueurs, en pixels (le bas du buste recouvre un peu le haut des jambes) : du bassin au cou, du bassin aux épaules, et de l'épaule au bout de la main. */
    private static final float DOS = 10.7F, EPAULE = 8.7F, BRAS = 10;
    /** À la 1re personne, taille de nos bras, un peu réduite pour voir la poitrine. */
    private static final float FIN = 0.68F, PIXEL = 0.9375F / 16;
    /** Du modèle d'un joueur, en pixels, à son corps couché. */
    private static final Matrix4f MODELE = new Matrix4f().scale(-0.9375F, -0.9375F, 0.9375F).translate(0, -1.501F, 0).scale(1 / 16F);

    /** Où se collent les électrodes, en pixels du buste : sous la clavicule droite, et sur les côtes à gauche. */
    public static final Vector3f[] PLACES = {new Vector3f(-2.1F, 2.6F, -2.5F), new Vector3f(2.3F, 7.6F, -2.5F)};

    /** Les câbles d'un appareil. */
    private static final class Tendu {
        final ClientLevel level;
        final Lien lien;
        /** Les électrodes retournent à l'appareil, puis disparaissent. */
        final boolean range;
        final long depuis = Util.getMillis();
        /** Il vient de les prendre dans l'appareil : ses mains remontent avec. */
        final boolean pris;
        /** Où elles étaient avant, et où elles sont : elles glissent toujours de l'un à l'autre. */
        final Matrix4f[] avant, vues = new Matrix4f[2];
        /** Les deux câbles, et d'où ils sortent de l'électrode : du bord (0) quand une main la tient, du bouton (1) sur la poitrine. */
        final Fil[] fils;
        final float[] sortie;
        long image = depuis;

        Tendu(ClientLevel level, Lien lien, boolean range, @Nullable Tendu avant) {
            this.level = level;
            this.lien = lien;
            this.range = range;
            pris = avant == null && !range && lien.cible() < 0;
            this.avant = avant == null ? new Matrix4f[2] : avant.vues;
            fils = avant == null ? new Fil[] {new Fil(), new Fil()} : avant.fils;
            sortie = avant == null ? new float[2] : avant.sortie;
        }
    }

    /** Un soignant à genoux contre le joueur couché, et ce que font ses mains. */
    private static final class Geste {
        final ClientLevel level;
        final Lien lien;
        final long debut = Util.getMillis();
        long fin = Long.MAX_VALUE, image = debut;
        /** Vrai si l'électrode de la main droite va sur les côtes : chaque main pose celle qui est de son côté. */
        boolean inverse;
        /** Électrodes sur le buste : x et y en pixels, et hauteur au-dessus de la peau. */
        final float[][] plaques = new float[2][];
        /** Moment où chacune a été collée, 0 avant. */
        final long[] collees = new long[2];
        /** Moment du dernier choc, 0 avant. */
        long choc;
        /** Chaque main : de l'attente (0) à la poitrine (1), puis lâchée (1) ; et les deux qui s'écartent pour le choc. */
        final float[] pose = new float[2], lachee = new float[2];
        float ecart;
        /** Bout de chaque main sur la poitrine, dans le modèle du soignant, puis angles du buste, penché et tourné, pour l'atteindre. */
        final Vector3f[] bouts = new Vector3f[2];
        float penche = REPOS, tourne;

        Geste(ClientLevel level, Lien lien) {
            this.level = level;
            this.lien = lien;
        }

        /** Il s'agenouille puis se relève en douceur, 0 à 1. */
        float force() {
            long now = Util.getMillis();
            return doux(Math.min((now - debut) / GENOUX_MS, fin == Long.MAX_VALUE ? 1 : 1 - (now - fin) / GENOUX_MS));
        }
    }

    private static float doux(float k) {
        k = Mth.clamp(k, 0F, 1F);
        return k * k * (3 - 2 * k);
    }

    /** Par soignant. */
    private static final Map<Integer, Geste> GESTES = new HashMap<>();
    /** Où notre main tient l'électrode, en pixels du buste. */
    private static float viseX, viseY = 8;

    private static final Map<BlockPos, Tendu> LIENS = new HashMap<>();
    /** Joueur → moment de son dernier choc. */
    private static final Map<Integer, Long> CHOCS = new HashMap<>();
    /** Le clic droit doit être relâché avant de servir à nouveau. */
    private static boolean attendre;
    /** Vue d'avant le mini-jeu, qui se joue à la première personne. */
    @Nullable
    private static CameraType avant;

    private DefibrillateurClient() {}

    public static void init() {
        Defibrillateur.receveur = p -> {
            Minecraft mc = Minecraft.getInstance();
            attendre = true;
            if (mc.level == null) return;
            Tendu avant = LIENS.get(p.pos());
            if (avant != null && avant.level != mc.level) avant = null;
            Geste g = avant == null ? null : GESTES.get(avant.lien.soignant());
            if (g != null && g.fin == Long.MAX_VALUE) g.fin = Util.getMillis();
            if (p.soignant() < 0) {
                if (avant != null && !avant.range) LIENS.put(p.pos(), new Tendu(mc.level, avant.lien, true, avant));
                return;
            }
            LIENS.put(p.pos(), new Tendu(mc.level, p, false, avant));
            if (p.cible() >= 0) GESTES.put(p.soignant(), new Geste(mc.level, p));
        };
        Defibrillateur.choqueur = p -> {
            CHOCS.put(p.cible(), Util.getMillis());
            for (Geste g : GESTES.values()) if (g.lien.cible() == p.cible()) g.choc = Util.getMillis();
        };
    }

    /** Les électrodes que ce joueur tient ou a posées, ou null. */
    @Nullable
    private static Lien lien(@Nullable Player player) {
        if (player == null || LIENS.isEmpty()) return null;
        for (Tendu t : LIENS.values()) if (!t.range && t.level == player.level() && t.lien.soignant() == player.getId()) return t.lien;
        return null;
    }

    /** Ses mains remontent de l'appareil avec les électrodes qu'il vient de prendre, 0 à 1. */
    private static float leve(Player player) {
        for (Tendu t : LIENS.values()) {
            if (t.pris && t.level == player.level() && t.lien.soignant() == player.getId()) return doux((Util.getMillis() - t.depuis) / LEVER_MS);
        }
        return 1;
    }

    /** Il a les électrodes en main, sans mini-jeu en cours. */
    private static boolean tient(@Nullable Player player) {
        Lien l = lien(player);
        return l != null && l.cible() < 0;
    }

    // --- Commandes --------------------------------------------------------------------------------

    @SubscribeEvent
    public static void onClic(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isUseItem()) return;
        Minecraft mc = Minecraft.getInstance();
        HitResult vise = mc.hitResult;
        BlockPos bloc = vise instanceof BlockHitResult b && vise.getType() == HitResult.Type.BLOCK ? b.getBlockPos() : null;
        Lien l = lien(mc.player);
        if (l == null && (!attendre || bloc == null || Defibrillateur.appareil(mc.level, bloc) == null)) return;
        event.setCanceled(true);
        event.setSwingHand(l != null && !attendre);
        if (l == null || attendre || event.getHand() != InteractionHand.MAIN_HAND) return;
        attendre = true;
        PacketDistributor.sendToServer(new Defibrillateur.Clic(l.pos().equals(bloc)));
    }

    /** Au bout du câble, on ne peut plus s'éloigner. */
    @SubscribeEvent
    public static void onTick(ClientTickEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (!mc.options.keyUse.isDown()) attendre = false;
        if (!CHOCS.isEmpty()) CHOCS.values().removeIf(d -> Util.getMillis() - d > CHOC_MS);
        LIENS.values().removeIf(t -> t.level != mc.level || t.range && Util.getMillis() - t.depuis > TRAJET_MS);
        GESTES.values().removeIf(g -> g.level != mc.level || g.fin != Long.MAX_VALUE && Util.getMillis() - g.fin > GENOUX_MS);
        LocalPlayer p = mc.player;
        Lien l = lien(p);
        if (l != null && l.cible() >= 0) {
            if (avant == null) avant = mc.options.getCameraType();
            mc.options.setCameraType(CameraType.FIRST_PERSON);
        } else if (avant != null) {
            mc.options.setCameraType(avant);
            avant = null;
        }
        if (l == null) return;
        if (l.cible() >= 0) {
            // Il se glisse contre le joueur couché.
            Vec3 reste = new Vec3(l.place()).subtract(p.position()).multiply(1, 0, 1);
            double pas = Math.min(reste.length(), 0.13);
            Vec3 v = reste.lengthSqr() < 1.0E-5 ? Vec3.ZERO : reste.normalize().scale(pas);
            p.setDeltaMovement(v.x, p.getDeltaMovement().y, v.z);
            return;
        }
        Vec3 d = p.position().subtract(Vec3.atBottomCenterOf(l.pos()));
        double loin = d.length(), max = Appareil.de(l.appareil()).cable();
        if (loin <= max || d.horizontalDistanceSqr() < 1.0E-4) return;
        Vec3 n = new Vec3(d.x, 0, d.z).normalize(), v = p.getDeltaMovement();
        double dehors = v.x * n.x + v.z * n.z, tire = Math.min(0.25, (loin - max) * 0.3);
        p.setDeltaMovement(v.subtract(n.scale(Math.max(0, dehors) + tire)));
    }

    // --- Le choc ----------------------------------------------------------------------------------

    /** Force de la secousse, de 1 à 0. */
    public static float secousse(@Nullable LivingEntity e) {
        Long d = e == null || CHOCS.isEmpty() ? null : CHOCS.get(e.getId());
        if (d == null) return 0;
        float t = (Util.getMillis() - d) / CHOC_MS;
        return t >= 1 ? 0 : (1 - t) * (1 - t);
    }

    /** Le corps couché se cambre, puis retombe. À appeler une fois le corps placé. */
    public static void secouer(LivingEntity e, PoseStack stack) {
        Matrix4f saut = saut(e);
        if (saut != null) stack.mulPose(saut);
    }

    @Nullable
    private static Matrix4f saut(LivingEntity e) {
        float s = secousse(e);
        if (s <= 0) return null;
        float saut = Mth.sin(Mth.sqrt(1 - Mth.sqrt(s)) * Mth.PI);
        return new Matrix4f().translate(0, 0.751F, -0.16F * saut).rotate(Axis.XP.rotationDegrees(-9F * saut))
                .rotate(Axis.ZP.rotationDegrees(2.5F * s * Mth.sin(Util.getMillis() * 0.06F))).translate(0, -0.751F, 0);
    }

    // --- Les bras du soignant ---------------------------------------------------------------------

    /** Appelé à la fin de HumanoidModel.setupAnim. */
    public static void pose(HumanoidModel<?> model, LivingEntity entity) {
        if (LIENS.isEmpty() && GESTES.isEmpty() || !(entity instanceof Player player)) return;
        Geste g = GESTES.get(player.getId());
        if (g == null && !tient(player)) return;
        Minecraft mc = Minecraft.getInstance();
        if (player == mc.player && mc.options.getCameraType().isFirstPerson() && mc.screen == null) return;
        if (tient(player) || g != null && g.fin == Long.MAX_VALUE) {
            float x = Mth.lerp(leve(player), BAISSE, BRAS_X);
            model.rightArm.setRotation(x, BRAS_Y, 0);
            model.leftArm.setRotation(x, -BRAS_Y, 0);
        }
        if (g != null) agenouiller(model, player, g);
        if (model instanceof PlayerModel<?> pm) {
            pm.rightSleeve.copyFrom(model.rightArm);
            pm.leftSleeve.copyFrom(model.leftArm);
        }
    }

    private static void agenouiller(HumanoidModel<?> model, Player player, Geste g) {
        float k = g.force(), partiel = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true);
        avancer(g, player, corps(player, partiel), partiel);
        // Le buste se penche autour du bassin : la tête et les épaules le suivent toujours.
        Vector3f bassin = bassin(g.penche);
        float haut = bassin.y - DOS * Mth.cos(g.penche), avant = bassin.z - DOS * Mth.sin(g.penche), cuisse = -cuisse(g.penche);
        Vector3f buste = new Quaternionf().rotateX(g.penche).rotateY(g.tourne).getEulerAnglesZYX(new Vector3f());
        model.body.setRotation(Mth.lerp(k, model.body.xRot, buste.x), Mth.lerp(k, model.body.yRot, buste.y), k * buste.z);
        model.body.y = Mth.lerp(k, model.body.y, haut);
        model.body.z = Mth.lerp(k, model.body.z, avant);
        model.head.y = Mth.lerp(k, model.head.y, haut);
        model.head.z = Mth.lerp(k, model.head.z, avant);
        model.head.setRotation(Mth.lerp(k, model.head.xRot, TETE), model.head.yRot * (1 - k), 0);
        for (int i = 0; i < 2; i++) {
            ModelPart jambe = i == 0 ? model.rightLeg : model.leftLeg, bras = i == 0 ? model.rightArm : model.leftArm;
            // La cuisse presque droite, le tibia à plat sur le sol derrière lui.
            jambe.y = Mth.lerp(k, jambe.y, bassin.y);
            jambe.z = Mth.lerp(k, jambe.z, bassin.z);
            jambe.setRotation(Mth.lerp(k, jambe.xRot, cuisse), Mth.lerp(k, jambe.yRot, i == 0 ? 0.12F : -0.12F), Mth.lerp(k, jambe.zRot, i == 0 ? 0.04F : -0.04F));
            Genou.plier(jambe, k * (Mth.HALF_PI - cuisse));
            Vector3f epaule = epaule(i, g.penche, g.tourne);
            float[] a = angles(bras(g, i));
            bras.x = Mth.lerp(k, bras.x, epaule.x);
            bras.y = Mth.lerp(k, bras.y, epaule.y);
            bras.z = Mth.lerp(k, bras.z, epaule.z);
            bras.setRotation(Mth.lerp(k, bras.xRot, a[0]), bras.yRot * (1 - k), Mth.lerp(k, bras.zRot, a[1]));
        }
        model.hat.copyFrom(model.head);
        if (model instanceof PlayerModel<?> pm) {
            pm.jacket.copyFrom(model.body);
            pm.rightPants.copyFrom(model.rightLeg);
            pm.leftPants.copyFrom(model.leftLeg);
        }
    }

    // --- Les gestes du soignant à genoux ----------------------------------------------------------

    /** Place sur le buste de l'électrode que tient cette main (0 droite, 1 gauche). */
    public static Vector3f place(int soignant, int i) {
        Geste g = GESTES.get(soignant);
        return PLACES[g != null && g.inverse ? 1 - i : i];
    }

    /** Notre souris, en pixels du buste. */
    public static void viser(float x, float y) {
        viseX = Mth.clamp(x, -7, 7);
        viseY = Mth.clamp(y, -2, 13);
    }

    /** La même chose, pour l'envoyer aux autres. */
    public static float[] raconter() {
        return new float[] {viseX / 4, (viseY - 6) / 4};
    }

    /** Du modèle du soignant, en pixels, au monde autour de ses pieds. */
    private static Matrix4f corps(Player j, float partiel) {
        Geste g = GESTES.get(j.getId());
        float yaw = Mth.rotLerp(partiel, j.yBodyRotO, j.yBodyRot);
        // À la 1re personne, son corps n'est pas dessiné : ses bras partent tout de suite du bon côté.
        if (g != null && moi(j) && g.level.getEntity(g.lien.cible()) instanceof Player c) yaw = vers(g, c);
        return Impact.base(Blessures.pose(j, yaw));
    }

    private static boolean moi(Player j) {
        Minecraft mc = Minecraft.getInstance();
        return j == mc.player && mc.options.getCameraType().isFirstPerson();
    }

    /** Direction de la poitrine, vue de sa place. */
    private static float vers(Geste g, Player cible) {
        Vector3f v = SoinsAnimations.partie(cible, 1, Impact.CORPS).transformPosition(new Vector3f(0, 5, 0));
        Vec3 d = cible.position().add(v.x, v.y, v.z).subtract(new Vec3(g.lien.place()));
        return (float) (Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90F;
    }

    /** Fait suivre aux mains et aux électrodes l'avancée du mini-jeu. */
    private static void avancer(Geste g, Player soignant, Matrix4f corps, float partiel) {
        long now = Util.getMillis();
        float dt = Math.min(0.1F, (now - g.image) / 1000F);
        boolean debut = g.plaques[0] == null;
        if (dt <= 0 && !debut || g.fin != Long.MAX_VALUE) return;
        if (!(g.level.getEntity(g.lien.cible()) instanceof Player cible)) return;
        g.image = now;
        Matrix4f buste = SoinsAnimations.partie(cible, partiel, Impact.CORPS);
        if (debut) {
            float a = (vers(g, cible) + 90F) * Mth.DEG_TO_RAD;
            Vector3f devant = new Vector3f(Mth.cos(a), 0, Mth.sin(a)), droite = new Vector3f(devant).cross(0, 1, 0);
            g.inverse = buste.transformDirection(new Vector3f(PLACES[0]).sub(PLACES[1])).dot(droite) < 0;
        }
        Vec3 ecart = cible.getPosition(partiel).subtract(soignant.getPosition(partiel));
        Matrix4f vers = new Matrix4f(corps).invert().translate((float) ecart.x, (float) ecart.y, (float) ecart.z).mul(buste);
        float etapes = SoinsAnimations.avance(g.lien.soignant()) * (2 + 2 * Appareil.de(g.lien.appareil()).chocs);
        float[] main = SoinsAnimations.main(g.lien.soignant());
        boolean nous = soignant == Minecraft.getInstance().player;
        g.ecart = suivre(g.ecart, secousse(cible) > 0 ? 1 : 0, dt * 9);
        float penche = REPOS, tourne = 0;
        for (int i = 0; i < 2; i++) {
            Vector3f place = PLACES[g.inverse ? 1 - i : i];
            if (etapes > i + 0.85F && g.collees[i] == 0) g.collees[i] = now;
            // Collée, ou tenue au-dessus de la poitrine. La deuxième attend son tour dans l'autre main.
            boolean collee = g.collees[i] > 0, tour = collee || i == 0 || g.collees[0] > 0 && now - g.collees[0] > APPUI_MS * 0.6F;
            float[] but = collee ? new float[] {place.x, place.y, 0} : new float[] {nous ? viseX : 4 * main[0], nous ? viseY : 6 + 4 * main[1], SURVOL};
            if (g.plaques[i] == null || g.pose[i] == 0) g.plaques[i] = but;
            float k = nous && !collee ? 26 : 15;
            for (int j = 0; j < 3; j++) g.plaques[i][j] = suivre(g.plaques[i][j], but[j], dt * k);
            if (tour) g.pose[i] = suivre(g.pose[i], 1, dt * 8);
            if (collee && now - g.collees[i] > APPUI_MS) g.lachee[i] = suivre(g.lachee[i], 1, dt * 6);
            g.bouts[i] = vers.transformPosition(new Vector3f(g.plaques[i][0], g.plaques[i][1], PLACES[0].z - g.plaques[i][2])).add(0, -0.9F, 0);
            float l = g.pose[i] * (1 - g.lachee[i]), a = atteindre(i, g.bouts[i]);
            penche = Mth.lerp(l, penche, a);
            tourne = Mth.lerp(l, tourne, tourne(i, a));
        }
        g.penche = penche;
        g.tourne = tourne;
    }

    private static float suivre(float de, float vers, float vite) {
        return de + (vers - de) * (1 - (float) Math.exp(-vite));
    }

    /** Plus il se penche en avant, plus ses cuisses partent en arrière, pour garder l'équilibre. */
    private static float cuisse(float penche) {
        return 0.05F + 0.13F * penche;
    }

    private static Vector3f bassin(float penche) {
        float a = cuisse(penche);
        return new Vector3f(0, GENOU_Y - Genou.HAUT * Mth.cos(a), GENOU_Z + Genou.HAUT * Mth.sin(a));
    }

    /** Épaule droite (0) ou gauche (1), quand le buste est penché puis tourné de ces angles. */
    private static Vector3f epaule(int i, float penche, float tourne) {
        return bassin(penche).add(new Vector3f(i == 0 ? -5 : 5, -EPAULE, 0).rotateY(tourne).rotateX(penche));
    }

    /** En se penchant loin, il avance l'épaule du bras qui pose l'électrode. */
    private static float tourne(int i, float penche) {
        return Math.min(0.6F, 0.8F * penche) * (i == 0 ? -1 : 1);
    }

    /** De combien se pencher pour que la main, au bout du bras tendu, touche ce point. */
    private static float atteindre(int i, Vector3f point) {
        float a = 0, b = 1.3F;
        for (int k = 0; k < 14; k++) {
            float m = (a + b) / 2;
            if (epaule(i, m, tourne(i, m)).distance(point) > BRAS) a = m;
            else b = m;
        }
        return a;
    }

    /** Direction du bras, de l'épaule vers la main. */
    private static Vector3f bras(Geste g, int i) {
        float cote = i == 0 ? -1 : 1;
        // Il garde la deuxième électrode au-dessus du joueur couché, même penché.
        Vector3f d = auDessus(i, g, new Vector3f(0.16F * cote, 0.72F, -0.68F).normalize(), 14.5F);
        if (g.bouts[i] != null) d.lerp(new Vector3f(g.bouts[i]).sub(epaule(i, g.penche, g.tourne)).normalize(), g.pose[i]);
        // Une fois l'électrode collée, le bras retombe ; pendant le choc, il s'écarte du corps.
        Vector3f repos = new Vector3f(0.1F * cote, 0.97F, -0.22F).lerp(new Vector3f(0.5F * cote, 0.78F, -0.38F), g.ecart).normalize();
        repos = auDessus(i, g, repos, 18.5F);
        return d.lerp(repos, g.lachee[i]).normalize();
    }

    /** Relève un bras vers l'avant et le côté pour que sa main ne descende pas plus bas que {@code sol}, en pixels du modèle. */
    private static Vector3f auDessus(int i, Geste g, Vector3f d, float sol) {
        float y = (sol - epaule(i, g.penche, g.tourne).y) / BRAS;
        if (d.y <= y) return d;
        float reste = Mth.sqrt(1 - y * y), x = Mth.clamp(d.x * 2.5F, -0.4F, 0.4F) * reste;
        return new Vector3f(x, y, -Mth.sqrt(Math.max(0, reste * reste - x * x)));
    }

    /** Angles x et z d'un bras qui pointe dans cette direction. */
    private static float[] angles(Vector3f d) {
        return new float[] {(float) Math.asin(Mth.clamp(d.z, -1, 1)), (float) Mth.atan2(-d.x, d.y)};
    }

    /** Il se tourne vers la poitrine. */
    @SubscribeEvent
    public static void onTourne(ClientTickEvent.Post event) {
        for (Geste g : GESTES.values()) {
            if (g.fin == Long.MAX_VALUE && g.level.getEntity(g.lien.soignant()) instanceof Player s && g.level.getEntity(g.lien.cible()) instanceof Player c) {
                s.yBodyRot = Mth.approachDegrees(s.yBodyRot, vers(g, c), 24F);
            }
        }
    }

    /** À genoux, ses yeux descendent vers le joueur couché. */
    @Nullable
    public static ComaClient.Vue camera(Entity entity, boolean dehors, Vec3 position, float yaw, float pitch, float partiel) {
        Geste g = dehors || GESTES.isEmpty() ? null : GESTES.get(entity.getId());
        if (g == null || entity != Minecraft.getInstance().player || !(g.level.getEntity(g.lien.cible()) instanceof Player c)) return null;
        Vec3 devant = Vec3.directionFromRotation(0, vers(g, c));
        return new ComaClient.Vue(position.lerp(entity.getPosition(partiel).add(devant.x * 0.05, 1.05, devant.z * 0.05), g.force()), yaw, pitch);
    }

    /** Le soignant range les bras du joueur couché le long de son corps : ils cacheraient sa poitrine et passeraient dans ses genoux. À appeler une fois sa pose placée. */
    public static void degager(HumanoidModel<?> model, LivingEntity entity) {
        if (GESTES.isEmpty()) return;
        for (Geste g : GESTES.values()) {
            if (g.lien.cible() != entity.getId() || g.level != entity.level()) continue;
            float k = g.force();
            for (boolean droite : new boolean[] {true, false}) {
                ModelPart bras = droite ? model.rightArm : model.leftArm;
                bras.setRotation(Mth.lerp(k, bras.xRot, 0F), Mth.lerp(k, bras.yRot, 0F), Mth.lerp(k, bras.zRot, droite ? 0.08F : -0.08F));
                if (model instanceof PlayerModel<?> pm) (droite ? pm.rightSleeve : pm.leftSleeve).copyFrom(bras);
            }
        }
    }

    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (!tient(p)) return;
        event.setCanceled(true);
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        event.getPoseStack().translate(0, -0.45F * (1 - leve(p)), 0);
        for (boolean droite : new boolean[] {true, false}) {
            SearchAnimations.arm(event.getPoseStack(), event.getMultiBufferSource(), event.getPackedLight(), p, droite, 0.45F);
        }
    }

    /** Pendant le mini-jeu, le nom au-dessus du joueur couché cacherait sa poitrine et les électrodes. */
    @SubscribeEvent
    public static void onNom(RenderNameTagEvent event) {
        for (Tendu t : LIENS.values()) if (!t.range && t.lien.cible() == event.getEntity().getId()) event.setCanRender(TriState.FALSE);
    }

    // --- Câbles et électrodes ---------------------------------------------------------------------

    @SubscribeEvent
    public static void onMonde(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || LIENS.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        float partiel = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        Vec3 camera = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        TextureAtlasSprite s = mc.getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(TEXTURE);
        PoseStack ps = event.getPoseStack();
        ps.pushPose();
        ps.translate(-camera.x, -camera.y, -camera.z);
        for (Tendu t : LIENS.values()) {
            if (t.level != mc.level || !(mc.level.getEntity(t.lien.soignant()) instanceof Player soignant)) continue;
            BlockState etat = mc.level.getBlockState(t.lien.pos());
            if (!etat.hasProperty(HorizontalDirectionalBlock.FACING)) continue;
            Geste g = t.range || t.lien.cible() < 0 ? null : GESTES.get(t.lien.soignant());
            if (g != null) avancer(g, soignant, corps(soignant, partiel), partiel);
            long now = Util.getMillis();
            float k = t.pris ? 1 : doux((now - t.depuis) / TRAJET_MS), dt = Math.min(0.1F, (now - t.image) / 1000F);
            t.image = now;
            List<Fil.Boite> corps = corps(t, soignant, partiel);
            for (int i = 0; i < 2; i++) {
                Vec3 prise = prise(etat, t.lien, i);
                Matrix4f rangee = new Matrix4f().translate((float) prise.x, (float) prise.y, (float) prise.z).rotateX(Mth.HALF_PI).scale(0.02F);
                Matrix4f but = t.range ? new Matrix4f(rangee) : g != null && g.plaques[i] != null ? posee(g, soignant, i, partiel) : null;
                if (but == null) but = enMain(soignant, i, partiel);
                Matrix4f m = k >= 1 ? but : new Matrix4f(t.avant[i] == null ? rangee : t.avant[i]).lerp(but, k);
                // Tirées par leur câble, elles passent par-dessus le corps.
                if (t.range && k < 1) m = new Matrix4f().translate(0, 0.35F * Mth.sin(k * Mth.PI), 0).mul(m);
                t.vues[i] = m;
                t.sortie[i] = suivre(t.sortie[i], g != null ? g.pose[i] : 0, dt * 12);
                float bord = m.transformDirection(new Vector3f(0, 1, 0)).y < 0 ? 1 : -1;
                Vector3f v = m.transformPosition(new Vector3f(0, 1.7F * bord, -0.1F).lerp(new Vector3f(0, 0, -0.55F), t.sortie[i]));
                Vector3f sens = m.transformDirection(new Vector3f(0, bord, 0).lerp(new Vector3f(0, 0, -1), t.sortie[i])).normalize();
                Vec3 bout = new Vec3(v.x, v.y, v.z);
                cable(ps, buffers.getBuffer(Sheets.solidBlockSheet()), s, mc.level, t.fils[i].avancer(mc.level, prise, bout, new Vec3(sens.x, sens.y, sens.z), corps), CABLES[i]);
                dessiner(ps, buffers.getBuffer(Sheets.solidBlockSheet()), s, m, LevelRenderer.getLightColor(mc.level, BlockPos.containing(bout.x, bout.y + 0.1, bout.z)));
            }
        }
        if (mc.player != null && moi(mc.player) && GESTES.get(mc.player.getId()) instanceof Geste g) mesBras(ps, buffers, mc.player, g, partiel);
        buffers.endBatch(Sheets.solidBlockSheet());
        for (Tendu t : LIENS.values()) {
            Geste g = t.range || t.level != mc.level ? null : GESTES.get(t.lien.soignant());
            if (g == null || g.choc == 0) continue;
            for (int i = 0; i < 2; i++) if (g.collees[i] > 0 && t.vues[i] != null) Arcs.dessiner(ps, buffers, camera, t.vues[i], g.choc, i);
        }
        ps.popPose();
    }

    /** Les corps que les câbles ne traversent pas : le soignant, et les joueurs couchés tout près. */
    private static List<Fil.Boite> corps(Tendu t, Player soignant, float partiel) {
        List<Fil.Boite> r = new ArrayList<>();
        Geste g = GESTES.get(soignant.getId());
        Vec3 pieds = soignant.getPosition(partiel);
        Matrix4f modele = corps(soignant, partiel);
        if (g != null && g.fin == Long.MAX_VALUE && g.force() > 0.5F) {
            Vector3f bassin = bassin(g.penche);
            r.add(new Fil.Boite(pieds, modele, false, -4.5F, 20, -1.8F, 4.5F, 24, 6.5F));
            r.add(new Fil.Boite(pieds, modele, false, -4.3F, bassin.y, -1.8F, 4.3F, 24, 3.5F));
            r.add(new Fil.Boite(pieds, new Matrix4f(modele).translate(0, bassin.y, bassin.z).rotateX(g.penche), false, -4, -12, -2, 4, 0, 2));
        } else r.add(new Fil.Boite(pieds, modele, false, -4, 0, -2.5F, 4, 24, 2.5F));
        for (Player j : t.level.players()) {
            Matrix4f buste = j == soignant || j.distanceToSqr(soignant) > 100 ? null : ComaClient.buste(j);
            if (buste == null) continue;
            float bras = 4;
            for (Geste o : GESTES.values()) if (o.lien.cible() == j.getId()) bras = Mth.lerp(o.force(), 4, 8.2F);
            Vec3 p = j.getPosition(partiel);
            r.add(new Fil.Boite(p, buste, true, -bras, 0, -2, bras, 12, 2));
            r.add(new Fil.Boite(p, buste, true, -4.4F, 12, -2, 4.4F, 24, 2));
            r.add(new Fil.Boite(p, buste, true, -4, -8, -4, 4, 0, 4));
        }
        return r;
    }

    /** Où le câble sort de l'appareil. */
    private static Vec3 prise(BlockState etat, Lien l, int i) {
        // Pixels du modèle, l'avant au nord.
        double[] p = switch (Appareil.de(l.appareil())) {
            case SIMPLE -> new double[] {5 + 6 * i, 6.5, 5.9};
            case PORTABLE -> new double[] {13.9, 4 + 2 * i, 7 + 2 * i};
            case HOPITAL -> new double[] {4.5 + 7 * i, 10.6, 10.8};
        };
        double x = p[0] / 16 - 0.5, z = p[2] / 16 - 0.5;
        float a = etat.getValue(HorizontalDirectionalBlock.FACING).toYRot() * Mth.DEG_TO_RAD - Mth.PI;
        return new Vec3(l.pos().getX() + 0.5 + x * Mth.cos(a) - z * Mth.sin(a), l.pos().getY() + p[1] / 16, l.pos().getZ() + 0.5 + x * Mth.sin(a) + z * Mth.cos(a));
    }

    /** Main droite (0) ou gauche (1) de celui qui tient les électrodes. */
    private static Vec3 main(Player j, int i, float partiel) {
        double cote = i == 0 ? 1 : -1;
        if (j == Minecraft.getInstance().player && Minecraft.getInstance().options.getCameraType().isFirstPerson()) {
            Vec3 f = j.getViewVector(partiel), d = Vec3.directionFromRotation(0, j.getViewYRot(partiel) + 90);
            return j.getEyePosition(partiel).add(d.scale(0.3 * cote)).add(d.cross(f).scale(-0.36 - 0.45 * (1 - leve(j)))).add(f.scale(0.66));
        }
        Vector3f v = bras(j, i, partiel).transformPosition(new Vector3f(0, 10.5F, 0));
        return new Vec3(v.x, v.y, v.z);
    }

    /** Du bras tendu, en pixels autour de l'épaule, au monde. */
    private static Matrix4f bras(Player j, int i, float partiel) {
        float cote = i == 0 ? 1 : -1;
        Vec3 pieds = j.getPosition(partiel);
        return new Matrix4f().translate((float) pieds.x, (float) pieds.y, (float) pieds.z)
                .mul(Impact.base(Blessures.pose(j, Mth.rotLerp(partiel, j.yBodyRotO, j.yBodyRot))))
                .translate(-5 * cote, 2, 0).rotateY(BRAS_Y * cote).rotateX(Mth.lerp(leve(j), BAISSE, BRAS_X));
    }

    /** Une électrode pendant le mini-jeu, dans la main du soignant puis sur la poitrine : des pixels au monde, le gel vers +z. */
    @Nullable
    private static Matrix4f posee(Geste g, Player soignant, int i, float partiel) {
        if (!(g.level.getEntity(g.lien.cible()) instanceof Player cible)) return null;
        Matrix4f buste = SoinsAnimations.partie(cible, partiel, Impact.CORPS), saut = g.collees[i] > 0 ? saut(cible) : null;
        // Collée, elle se soulève avec le corps.
        if (saut != null) buste.mul(new Matrix4f(MODELE).invert()).mul(saut).mul(MODELE);
        Vec3 pieds = cible.getPosition(partiel);
        float[] p = g.plaques[i];
        boolean moi = moi(soignant);
        Matrix4f dessus = new Matrix4f().translate((float) pieds.x, (float) pieds.y, (float) pieds.z).mul(buste).translate(p[0], p[1], PLACES[0].z - p[2])
                .rotateZ((g.inverse ? 1 - i : i) == 0 ? 0.35F : 0.5F).scale(moi ? 1.1F : GRANDE);
        if (g.pose[i] > 0.999F) return dessus;
        Matrix4f main;
        if (moi) main = regard(attente(i, g)).rotateX(-0.6F).scale(1.1F * PIXEL, -1.1F * PIXEL, -1.1F * PIXEL);
        else {
            Vector3f e = epaule(i, g.penche, g.tourne);
            float[] a = angles(bras(g, i));
            Vec3 s = soignant.getPosition(partiel);
            main = tenue(new Matrix4f().translate((float) s.x, (float) s.y, (float) s.z).mul(corps(soignant, partiel)).translate(e.x, e.y, e.z).rotateZ(a[1]).rotateX(a[0]));
        }
        return main.lerp(dessus, g.pose[i]);
    }

    /** Une électrode dans la main de celui qui les porte. */
    private static Matrix4f enMain(Player soignant, int i, float partiel) {
        if (!moi(soignant)) return tenue(bras(soignant, i, partiel));
        Vec3 m = main(soignant, i, partiel);
        return new Matrix4f().translate((float) m.x, (float) m.y, (float) m.z).rotateY((180 - soignant.getViewYRot(partiel)) * Mth.DEG_TO_RAD)
                .rotateX(-soignant.getViewXRot(partiel) * Mth.DEG_TO_RAD).rotateX(-0.9F).rotateZ(i == 0 ? 0.3F : -0.3F).scale(0.05F, -0.05F, -0.05F);
    }

    /** Repère de notre vue, posé à cet endroit : x à droite, y en haut, z vers nous. */
    private static Matrix4f regard(Vector3f ici) {
        Camera c = Minecraft.getInstance().gameRenderer.getMainCamera();
        Vector3f x = new Vector3f(c.getLeftVector()).negate(), y = c.getUpVector(), z = new Vector3f(c.getLookVector()).negate();
        Vec3 o = c.getPosition();
        Vector3f p = new Vector3f(x).mul(ici.x).add(new Vector3f(y).mul(ici.y)).add(new Vector3f(z).mul(ici.z)).add((float) o.x, (float) o.y, (float) o.z);
        return new Matrix4f(x.x, x.y, x.z, 0, y.x, y.y, y.z, 0, z.x, z.y, z.z, 0, p.x, p.y, p.z, 1);
    }

    /** À la 1re personne, où attend la main qui tient encore son électrode : en bas de l'écran. */
    private static Vector3f attente(int i, Geste g) {
        return new Vector3f(i == 0 ? 0.32F : -0.32F, -0.2F - 0.5F * (1 - g.force()), -0.62F);
    }

    /** À la 1re personne : nos deux bras viennent du bas de l'écran, comme toujours, et leurs mains vont sur la poitrine. */
    private static void mesBras(PoseStack ps, MultiBufferSource buffers, LocalPlayer p, Geste g, float partiel) {
        if (g.plaques[0] == null || !(g.level.getEntity(g.lien.cible()) instanceof Player cible)) return;
        PlayerRenderer rendu = (PlayerRenderer) Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(p);
        Vec3 pieds = cible.getPosition(partiel);
        Matrix4f buste = new Matrix4f().translate((float) pieds.x, (float) pieds.y, (float) pieds.z).mul(SoinsAnimations.partie(cible, partiel, Impact.CORPS));
        int lum = LevelRenderer.getLightColor(p.level(), BlockPos.containing(p.getX(), p.getY() + 0.6, p.getZ()));
        float bas = 0.5F * (1 - g.force());
        Matrix4f vue = regard(new Vector3f());
        for (int i = 0; i < 2; i++) {
            float cote = i == 0 ? 1 : -1;
            Vector3f epaule = vue.transformPosition(new Vector3f(0.45F * cote, -0.42F - bas, -0.12F));
            Vector3f main = regard(attente(i, g)).transformPosition(new Vector3f(0, -0.03F, 0.03F));
            // Les doigts tiennent le bord de l'électrode, qu'on voit dépasser.
            Vector3f dessus = buste.transformPosition(new Vector3f(g.plaques[i][0], g.plaques[i][1], PLACES[0].z - g.plaques[i][2] - 0.7F));
            dessus.add(new Vector3f(epaule).sub(dessus).normalize(0.055F));
            main.lerp(dessus, g.pose[i]).lerp(vue.transformPosition(new Vector3f(0.42F * cote, -0.38F - 0.12F * g.ecart - bas, -0.62F)), g.lachee[i]);
            // L'épaule reste toujours hors de l'écran : le bras s'allonge un peu s'il le faut.
            Vector3f y = new Vector3f(main).sub(epaule);
            float taille = PIXEL * FIN, longueur = Math.max(1, y.length() / (12 * taille));
            y.normalize();
            Vector3f z = vue.transformDirection(new Vector3f(0, -1, -1));
            z.sub(new Vector3f(y).mul(z.dot(y))).normalize();
            Vector3f x = new Vector3f(y).cross(z), o = new Vector3f(main).sub(new Vector3f(y).mul(BRAS * taille * longueur));
            ps.pushPose();
            // Le jeu dessine le bras autour de sa propre épaule.
            ps.mulPose(new Matrix4f(x.x, x.y, x.z, 0, y.x, y.y, y.z, 0, z.x, z.y, z.z, 0, o.x, o.y, o.z, 1)
                    .scale(16 * taille, 16 * taille * longueur, 16 * taille).translate(0.3125F * cote, -0.125F, 0));
            if (i == 0) rendu.renderRightHand(ps, buffers, lum, p);
            else rendu.renderLeftHand(ps, buffers, lum, p);
            ps.popPose();
        }
    }

    /** Au bout d'un bras tendu, le gel vers l'avant. */
    private static Matrix4f tenue(Matrix4f bras) {
        return bras.translate(0, 10.7F, 0).rotateX(-Mth.HALF_PI).scale(GRANDE);
    }

    /** Une plaque blanche, son gel bleu dessous et le bouton du câble dessus. */
    private static void dessiner(PoseStack ps, VertexConsumer vc, TextureAtlasSprite s, Matrix4f m, int lum) {
        boite(ps, vc, s, m, -1.35F, -1.75F, -0.25F, 1.35F, 1.75F, 0.1F, COQUE, lum);
        boite(ps, vc, s, m, -1.1F, -1.5F, 0.1F, 1.1F, 1.5F, 0.2F, GEL, lum);
        boite(ps, vc, s, m, -0.45F, -0.45F, -0.6F, 0.45F, 0.45F, -0.25F, BOUTON, lum);
    }

    private static void boite(PoseStack ps, VertexConsumer vc, TextureAtlasSprite s, Matrix4f m, float x1, float y1, float z1, float x2, float y2, float z2,
                              int couleur, int lum) {
        Vector3f milieu = new Vector3f((x1 + x2) / 2, (y1 + y2) / 2, (z1 + z2) / 2), demi = new Vector3f((x2 - x1) / 2, (y2 - y1) / 2, (z2 - z1) / 2);
        for (Direction d : Direction.values()) {
            Vector3f n = d.step(), u = d.getAxis() == Direction.Axis.Y ? new Vector3f(1, 0, 0) : new Vector3f(0, 1, 0), w = new Vector3f(n).cross(u);
            Vector3f dehors = m.transformDirection(new Vector3f(n)).normalize();
            for (int k = 0; k < 4; k++) {
                float a = k == 0 || k == 3 ? 1 : -1, b = k < 2 ? 1 : -1;
                Vector3f q = m.transformPosition(new Vector3f(milieu.x + demi.x * (n.x + u.x * a + w.x * b), milieu.y + demi.y * (n.y + u.y * a + w.y * b),
                        milieu.z + demi.z * (n.z + u.z * a + w.z * b)));
                point(ps, vc, s, q.x, q.y, q.z, dehors.x, dehors.y, dehors.z, couleur, lum);
            }
        }
    }

    /** Un câble rond qui passe par ces points. */
    private static void cable(PoseStack ps, VertexConsumer vc, TextureAtlasSprite s, Level level, Vec3[] v, int couleur) {
        int n = v.length;
        Vec3[][] rond = new Vec3[n][PANS];
        int[] lum = new int[n];
        Vec3 u = new Vec3(0, 1, 0);
        for (int i = 0; i < n; i++) {
            Vec3 d = v[Math.min(n - 1, i + 1)].subtract(v[Math.max(0, i - 1)]).normalize();
            u = u.subtract(d.scale(u.dot(d)));
            u = u.lengthSqr() < 1.0E-4 ? d.cross(new Vec3(1, 0, 0.3)).normalize() : u.normalize();
            Vec3 w = d.cross(u);
            for (int k = 0; k < PANS; k++) rond[i][k] = u.scale(Mth.cos(k * Mth.TWO_PI / PANS)).add(w.scale(Mth.sin(k * Mth.TWO_PI / PANS)));
            lum[i] = LevelRenderer.getLightColor(level, BlockPos.containing(v[i].x, v[i].y + 0.1, v[i].z));
        }
        for (int i = 1; i < n; i++) for (int k = 0; k < PANS; k++) {
            int m = (k + 1) % PANS;
            rond(ps, vc, s, v[i - 1], rond[i - 1][k], couleur, lum[i - 1]);
            rond(ps, vc, s, v[i - 1], rond[i - 1][m], couleur, lum[i - 1]);
            rond(ps, vc, s, v[i], rond[i][m], couleur, lum[i]);
            rond(ps, vc, s, v[i], rond[i][k], couleur, lum[i]);
        }
    }

    private static void rond(PoseStack ps, VertexConsumer vc, TextureAtlasSprite s, Vec3 c, Vec3 n, int couleur, int lum) {
        point(ps, vc, s, (float) (c.x + n.x * RAYON), (float) (c.y + n.y * RAYON), (float) (c.z + n.z * RAYON), (float) n.x, (float) n.y, (float) n.z, couleur, lum);
    }

    private static void point(PoseStack ps, VertexConsumer vc, TextureAtlasSprite s, float x, float y, float z, float nx, float ny, float nz, int couleur, int lum) {
        vc.addVertex(ps.last(), x, y, z).setColor(couleur).setUv(s.getU(0.5F), s.getV(0.5F)).setOverlay(OverlayTexture.NO_OVERLAY).setLight(lum)
                .setNormal(ps.last(), nx, ny, nz);
    }
}
