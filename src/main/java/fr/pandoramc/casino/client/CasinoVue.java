package fr.pandoramc.casino.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import fr.pandoramc.casino.Casino;
import fr.pandoramc.casino.CasinoBlockEntity;
import fr.pandoramc.casino.CasinoBlockEntity.Evenement;
import net.minecraft.Util;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/** La vraie table sert d'écran : la caméra se penche dessus. Retient aussi ce qui vole sur les tables et les bras tendus, vus par tous. */
public final class CasinoVue {
    private static final float APPROCHE_MS = 500;
    /** Durée d'un jeton ou d'une carte en l'air ; décalage entre deux départs en même temps. */
    static final int VOL_MS = 340, DECALAGE_MS = 85;
    private static final int TEND_MS = 170, TENU_MS = 480, FIN_MS = 760;

    public record Camera(Vec3 oeil, float yaw, float pitch) {}

    record Vol(BlockPos pos, Evenement e, long debut) {
        /** 0 au départ, 1 à l'arrivée, négatif s'il attend. */
        float avance() {
            return (Util.getMillis() - debut) / (float) VOL_MS;
        }
    }

    private record Bras(CasinoBlockEntity be, float u, float v, long debut) {
        float tendu() {
            long t = Util.getMillis() - debut;
            float k = Mth.clamp(Math.min(t / (float) TEND_MS, (FIN_MS - t) / (float) (FIN_MS - TENU_MS)), 0, 1);
            return t > FIN_MS ? 0 : Math.max(0.001F, k * k * (3 - 2 * k));
        }
    }

    private static @Nullable BlockPos pos;
    private static boolean derriere;
    private static long depuis;
    private static @Nullable CameraType avant;
    private static @Nullable Matrix4f projection, inverse;
    private static Vec3 oeil = Vec3.ZERO;

    private static final List<Vol> VOLS = new ArrayList<>();
    private static final Map<UUID, Bras> BRAS = new HashMap<>();
    static final Map<BlockPos, Casino.Privee> PRIVEES = new HashMap<>();
    static boolean mainPosee;

    private CasinoVue() {}

    public static void init() {
        Casino.opener = p -> Minecraft.getInstance().setScreen(new CasinoScreen(p));
        Casino.surPrivee = p -> PRIVEES.put(p.pos(), p);
        Casino.surReglages = r -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.screen instanceof ReglagesScreen s && s.pos.equals(r.pos())) s.recevoir(r.donnees());
            else if (mc.level != null && mc.level.getBlockEntity(r.pos()) instanceof CasinoBlockEntity be) mc.setScreen(new ReglagesScreen(be, r.donnees()));
        };
        Casino.surAvis = t -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.screen instanceof CasinoScreen s) s.avis(t);
            else if (mc.screen instanceof ReglagesScreen s) s.avis(t);
            else if (mc.player != null) mc.player.displayClientMessage(Component.literal(t), true);
        };
        Casino.surGeste = CasinoVue::geste;
    }

    private static void geste(CasinoBlockEntity be, Evenement e) {
        long now = Util.getMillis(), debut = now;
        VOLS.removeIf(v -> now - v.debut > 5000);
        if (e.type() == CasinoBlockEntity.JETONS || e.type() == CasinoBlockEntity.CARTE) {
            for (Vol v : VOLS) if (v.pos.equals(be.getBlockPos())) debut = Math.max(debut, v.debut + DECALAGE_MS);
            VOLS.add(new Vol(be.getBlockPos(), e, debut));
        }
        if (e.acteur() == null || be.getLevel() == null) return;
        Player p = be.getLevel().getPlayerByUUID(e.acteur());
        if (p == null) return;
        // la main va au point le plus loin de lui : là où il pose, ou là où il ramasse
        float[] ici = be.table(p.position());
        boolean arrivee = Mth.square(e.u1() - ici[0]) + Mth.square(e.v1() - ici[1]) >= Mth.square(e.u0() - ici[0]) + Mth.square(e.v0() - ici[1]);
        BRAS.put(e.acteur(), new Bras(be, arrivee ? e.u1() : e.u0(), arrivee ? e.v1() : e.v0(), Math.min(debut, now + 300)));
    }

    static List<Vol> vols(CasinoBlockEntity be) {
        VOLS.removeIf(v -> v.avance() >= 1);
        return VOLS.stream().filter(v -> v.pos.equals(be.getBlockPos())).toList();
    }

    /** Somme encore en l'air vers cette pile, ou 1 par carte. */
    static int enVol(List<Vol> vols, String cle) {
        int n = 0;
        for (Vol v : vols) if (v.e.cle().equals(cle)) n += v.e.type() == CasinoBlockEntity.CARTE ? 1 : v.e.valeur();
        return n;
    }

    // ---- ouverture ----

    static @Nullable CasinoBlockEntity table() {
        Minecraft mc = Minecraft.getInstance();
        return pos != null && mc.level != null && mc.level.getBlockEntity(pos) instanceof CasinoBlockEntity be ? be : null;
    }

    static boolean regarde(CasinoBlockEntity be) {
        return be.getBlockPos().equals(pos);
    }

    static void ouvrir(BlockPos p) {
        Minecraft mc = Minecraft.getInstance();
        pos = p;
        derriere = false;
        depuis = Util.getMillis();
        avant = mc.options.getCameraType();
        mc.options.setCameraType(CameraType.FIRST_PERSON);
    }

    static void fermer() {
        if (avant != null) Minecraft.getInstance().options.setCameraType(avant);
        avant = null;
        pos = null;
        projection = inverse = null;
    }

    /** Le croupier voit la table depuis son poste. */
    static void poste(boolean croupier) {
        if (derriere != croupier) depuis = Util.getMillis();
        derriere = croupier;
    }

    static boolean derriere() {
        return derriere;
    }

    private static float force() {
        float k = Mth.clamp((Util.getMillis() - depuis) / APPROCHE_MS, 0, 1);
        return k * k * (3 - 2 * k);
    }

    // ---- caméra ----

    private static Vec3 point(CasinoBlockEntity be, String nom) {
        float[] p = be.jeu.fiche.point(derriere ? nom + "_croupier" : nom);
        return be.monde(p[0], p[1], p[2]);
    }

    private static Vec3 place(CasinoBlockEntity be) {
        Minecraft mc = Minecraft.getInstance();
        Vec3 c = point(be, "cible"), o = point(be, "oeil"), haut = be.centre().add(0, 0.6, 0);
        // plafond bas : la caméra reste dessous
        HitResult h = mc.level.clip(new ClipContext(haut, o, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, mc.player));
        return h.getType() == HitResult.Type.MISS ? o : c.lerp(h.getLocation(), 0.92);
    }

    /** Appelé à la fin de Camera.setup. */
    public static @Nullable Camera camera(Vec3 depart, float yaw, float pitch) {
        CasinoBlockEntity be = table();
        if (be == null) return null;
        Vec3 o = place(be), d = point(be, "cible").subtract(o);
        float k = force(), y = (float) (Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90, p = (float) -(Mth.atan2(d.y, d.horizontalDistance()) * Mth.RAD_TO_DEG);
        return new Camera(depart.lerp(o, k), yaw + Mth.wrapDegrees(y - yaw) * k, Mth.lerp(k, pitch, p));
    }

    /** La table remplit l'écran de la même façon quel que soit le champ de vision choisi. */
    @SubscribeEvent
    public static void onFov(ViewportEvent.ComputeFov event) {
        CasinoBlockEntity be = table();
        if (be == null || !event.usedConfiguredFov()) return;
        var w = Minecraft.getInstance().getWindow();
        double champ = be.jeu.fiche.json.get("champ").getAsDouble() / 16 * Math.max(1, 16 / 9.0 * w.getHeight() / w.getWidth());
        event.setFOV(Mth.lerp(force(), event.getFOV(), 2 * Math.toDegrees(Math.atan(champ / place(be).distanceTo(point(be, "cible"))))));
    }

    @SubscribeEvent
    public static void onStage(RenderLevelStageEvent event) {
        if (pos == null || event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        projection = new Matrix4f(event.getProjectionMatrix()).mul(event.getModelViewMatrix());
        inverse = new Matrix4f(projection).invert();
        oeil = event.getCamera().getPosition();
    }

    @SubscribeEvent
    public static void onLayer(RenderGuiLayerEvent.Pre event) {
        if (pos != null && !event.getName().equals(VanillaGuiLayers.SUBTITLE_OVERLAY)) event.setCanceled(true);
    }

    /** Les voisins debout juste sous la caméra cacheraient la table. */
    @SubscribeEvent
    public static void onJoueur(net.neoforged.neoforge.client.event.RenderPlayerEvent.Pre event) {
        if (pos == null || event.getEntity() == Minecraft.getInstance().player) return;
        Vec3 d = event.getEntity().position().subtract(oeil);
        if (d.horizontalDistance() < 1.3 && d.y < 0) event.setCanceled(true);
    }

    /** Pas de contour du bloc visé sur le tapis. */
    @SubscribeEvent
    public static void onContour(net.neoforged.neoforge.client.event.RenderHighlightEvent.Block event) {
        if (pos != null) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onHand(RenderHandEvent event) {
        if (pos != null) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        VOLS.clear();
        BRAS.clear();
        PRIVEES.clear();
        fermer();
    }

    // ---- écran et table ----

    /** Point du tapis sous la souris ({@code sx}, {@code sy} de -1 à 1), ou null. */
    static float @Nullable [] viser(CasinoBlockEntity be, double sx, double sy) {
        if (inverse == null) return null;
        Vector4f a = inverse.transform(new Vector4f((float) sx, (float) sy, -1, 1)), b = inverse.transform(new Vector4f((float) sx, (float) sy, 1, 1));
        a.div(a.w);
        b.div(b.w);
        double y = be.getBlockPos().getY() + be.jeu.fiche.dessus / 16 - oeil.y, k = (y - a.y) / (b.y - a.y);
        return k <= 0 ? null : be.table(oeil.add(a.x + (b.x - a.x) * k, y, a.z + (b.z - a.z) * k));
    }

    /** Où un point de la table tombe à l'écran, de 0 à 1 ; null s'il est derrière la caméra. */
    static float @Nullable [] ecran(CasinoBlockEntity be, float u, float v) {
        if (projection == null) return null;
        Vec3 p = be.monde(u, v, be.jeu.fiche.dessus).subtract(oeil);
        Vector4f q = projection.transform(new Vector4f((float) p.x, (float) p.y, (float) p.z, 1));
        return q.w <= 0 ? null : new float[] {(q.x / q.w + 1) / 2, (1 - q.y / q.w) / 2};
    }

    // ---- bras tendu ----

    /** Le point que touche la main de ce joueur et la force du geste {u, v, 0 à 1}, ou null. */
    static float @Nullable [] main(UUID joueur, CasinoBlockEntity be) {
        Bras b = BRAS.get(joueur);
        float k = b == null || b.be != be ? 0 : b.tendu();
        return k <= 0 ? null : new float[] {b.u, b.v, k};
    }

    /** Appelé à la fin de HumanoidModel.setupAnim : la main va vers ce que ce joueur pose ou ramasse. */
    public static void pose(HumanoidModel<?> model, LivingEntity entity) {
        if (BRAS.isEmpty() || mainPosee || !(entity instanceof Player)) return;
        Bras b = BRAS.get(entity.getUUID());
        if (b == null) return;
        float k = b.be.isRemoved() ? 0 : b.tendu();
        if (k <= 0) {
            BRAS.remove(entity.getUUID());
            return;
        }
        Vec3 but = b.be.monde(b.u, b.v, b.be.jeu.fiche.dessus + 2);
        boolean droite = entity.getMainArm() == HumanoidArm.RIGHT;
        float corps = entity.yBodyRot * Mth.DEG_TO_RAD;
        Vec3 devant = new Vec3(-Mth.sin(corps), 0, Mth.cos(corps)), gauche = new Vec3(devant.z, 0, -devant.x);
        Vec3 d = but.subtract(entity.position().add(0, entity.getEyeHeight() - 0.25, 0).add(gauche.scale(droite ? -0.31 : 0.31)));
        double f = d.dot(devant), g = d.dot(gauche);
        ModelPart bras = droite ? model.rightArm : model.leftArm;
        bras.xRot = Mth.lerp(k, bras.xRot, (float) -(Math.PI / 2 + Math.atan2(d.y, Math.hypot(f, g))));
        bras.yRot = Mth.lerp(k, bras.yRot, (float) -Mth.clamp(Math.atan2(g, f), -1.2, 1.2));
        bras.zRot = Mth.lerp(k, bras.zRot, 0);
        if (model instanceof PlayerModel<?> pm) (droite ? pm.rightSleeve : pm.leftSleeve).copyFrom(bras);
    }
}
