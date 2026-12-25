package fr.pandoramc.plateau.client;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import com.mojang.math.Axis;

import fr.pandoramc.plateau.PlateauBlock;
import fr.pandoramc.plateau.PlateauBlockEntity;
import fr.pandoramc.plateau.Plateaux;
import net.minecraft.Util;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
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
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * La vraie table du monde sert d'écran de jeu : la caméra du joueur se penche au-dessus du plateau. Et le bras de celui qui joue se tend
 * vers la pièce qu'il déplace, vu par tous.
 */
public final class PlateauVue {
    private static final float APPROCHE_MS = 450;

    public record Camera(Vec3 oeil, float yaw, float pitch) {}

    /** Plateau regardé, ou null. */
    private static @Nullable BlockPos pos;
    private static int cote;
    private static long depuis;
    private static @Nullable CameraType avant;
    private static @Nullable Matrix4f inverse;
    private static Vec3 oeil = Vec3.ZERO;
    /** Coups en train d'être joués, par joueur. */
    private static final Map<UUID, PlateauBlockEntity> GESTES = new HashMap<>();
    /** Vrai pendant le dessin de la main du joueur au-dessus du plateau : elle est déjà placée. */
    static boolean mainPosee;

    private PlateauVue() {}

    public static void init() {
        Plateaux.opener = p -> Minecraft.getInstance().setScreen(new PlateauScreen(p));
        Plateaux.surCoup = be -> {
            UUID joueur = be.joueur(be.position().noirs() ? 0 : 1);
            if (joueur != null) GESTES.put(joueur, be);
        };
    }

    static @Nullable PlateauBlockEntity plateau() {
        Minecraft mc = Minecraft.getInstance();
        return pos != null && mc.level != null && mc.level.getBlockEntity(pos) instanceof PlateauBlockEntity be ? be : null;
    }

    static boolean regarde(PlateauBlockEntity be) {
        return be.getBlockPos().equals(pos);
    }

    static void ouvrir(BlockPos p, int cotePlateau) {
        Minecraft mc = Minecraft.getInstance();
        pos = p;
        cote = cotePlateau;
        depuis = Util.getMillis();
        avant = mc.options.getCameraType();
        mc.options.setCameraType(CameraType.FIRST_PERSON);
    }

    static void fermer() {
        if (avant != null) Minecraft.getInstance().options.setCameraType(avant);
        avant = null;
        pos = null;
        inverse = null;
    }

    static void asseoir(int cotePlateau) {
        cote = cotePlateau;
    }

    private static float force() {
        float k = Mth.clamp((Util.getMillis() - depuis) / APPROCHE_MS, 0, 1);
        return k * k * (3 - 2 * k);
    }

    // ---- caméra ----

    /** Vers le côté du joueur (0 = blancs), dans le monde. */
    private static Vec3 versJoueur(BlockState state, int cote) {
        Vec3 v = Vec3.atLowerCornerOf(state.getValue(PlateauBlock.FACING).getNormal());
        return cote == 0 ? v : v.reverse();
    }

    private static Vec3 cible(PlateauBlockEntity be) {
        return Vec3.atLowerCornerOf(be.getBlockPos()).add(0.5, 1 / 16D, 0.5).add(versJoueur(be.getBlockState(), cote).scale(0.05));
    }

    private static Vec3 place(PlateauBlockEntity be) {
        Minecraft mc = Minecraft.getInstance();
        Vec3 c = cible(be), o = c.add(versJoueur(be.getBlockState(), cote).scale(0.88)).add(0, 1.55, 0);
        // plafond bas, étagère : la caméra reste dessous
        HitResult h = mc.level.clip(new ClipContext(c.add(0, 0.3, 0), o, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, mc.player));
        return h.getType() == HitResult.Type.MISS ? o : c.lerp(h.getLocation(), 0.9);
    }

    /** Appelé à la fin de Camera.setup. */
    public static @Nullable Camera camera(Vec3 depart, float yaw, float pitch) {
        PlateauBlockEntity be = plateau();
        if (be == null) return null;
        Vec3 o = place(be), d = cible(be).subtract(o);
        float k = force(), y = (float) (Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90, p = (float) -(Mth.atan2(d.y, d.horizontalDistance()) * Mth.RAD_TO_DEG);
        return new Camera(depart.lerp(o, k), yaw + Mth.wrapDegrees(y - yaw) * k, Mth.lerp(k, pitch, p));
    }

    /** Le plateau remplit l'écran de la même façon quel que soit le champ de vision choisi. */
    @SubscribeEvent
    public static void onFov(ViewportEvent.ComputeFov event) {
        PlateauBlockEntity be = plateau();
        if (be == null || !event.usedConfiguredFov()) return;
        double loin = place(be).distanceTo(cible(be));
        event.setFOV(Mth.lerp(force(), event.getFOV(), 2 * Math.toDegrees(Math.atan(0.64 / loin))));
    }

    @SubscribeEvent
    public static void onStage(RenderLevelStageEvent event) {
        if (pos == null || event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        inverse = new Matrix4f(event.getProjectionMatrix()).mul(event.getModelViewMatrix()).invert();
        oeil = event.getCamera().getPosition();
    }

    /** Barre d'objets, vie et viseur cachés pendant la partie ; la discussion reste. */
    @SubscribeEvent
    public static void onLayer(RenderGuiLayerEvent.Pre event) {
        if (pos != null && !event.getName().equals(VanillaGuiLayers.CHAT) && !event.getName().equals(VanillaGuiLayers.SUBTITLE_OVERLAY)) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onHand(RenderHandEvent event) {
        if (pos != null) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        GESTES.clear();
        fermer();
    }

    // ---- souris ----

    /** Départ et direction du rayon de la souris, dans le repère du plateau (pixels du modèle) ; null avant la première image. */
    static Vector3f @Nullable [] rayon(PlateauBlockEntity be, double sx, double sy) {
        if (inverse == null) return null;
        Vector4f a = inverse.transform(new Vector4f((float) sx, (float) sy, -1, 1)), b = inverse.transform(new Vector4f((float) sx, (float) sy, 1, 1));
        a.div(a.w);
        b.div(b.w);
        Vec3 o = oeil.subtract(be.getBlockPos().getX() + 0.5, be.getBlockPos().getY(), be.getBlockPos().getZ() + 0.5);
        var tour = Axis.YP.rotationDegrees(PlateauRenderer.angle(be.getBlockState()));
        Vector3f p = new Vector3f((float) o.x + a.x, (float) o.y + a.y, (float) o.z + a.z).rotate(tour).mul(16).add(8, 0, 8);
        return new Vector3f[] {p, new Vector3f(b.x - a.x, b.y - a.y, b.z - a.z).rotate(tour).normalize()};
    }

    // ---- bras tendu ----

    /** Appelé à la fin de HumanoidModel.setupAnim : la main suit la pièce que ce joueur déplace. */
    public static void pose(HumanoidModel<?> model, LivingEntity entity) {
        if (GESTES.isEmpty() || mainPosee || !(entity instanceof Player)) return;
        PlateauBlockEntity be = GESTES.get(entity.getUUID());
        if (be == null) return;
        float k = be.isRemoved() ? 0 : PlateauRenderer.tendu(be);
        if (k <= 0) {
            GESTES.remove(entity.getUUID());
            return;
        }
        Vec3 piece = PlateauRenderer.monde(be, PlateauRenderer.main(be));
        // repère du corps : devant, à gauche, en haut, depuis l'épaule
        boolean droite = entity.getMainArm() == HumanoidArm.RIGHT;
        float corps = entity.yBodyRot * Mth.DEG_TO_RAD;
        Vec3 devant = new Vec3(-Mth.sin(corps), 0, Mth.cos(corps)), gauche = new Vec3(devant.z, 0, -devant.x);
        Vec3 d = piece.subtract(entity.position().add(0, entity.getEyeHeight() - 0.25, 0).add(gauche.scale(droite ? -0.31 : 0.31)));
        double f = d.dot(devant), g = d.dot(gauche);
        ModelPart bras = droite ? model.rightArm : model.leftArm;
        bras.xRot = Mth.lerp(k, bras.xRot, (float) -(Math.PI / 2 + Math.atan2(d.y, Math.hypot(f, g))));
        bras.yRot = Mth.lerp(k, bras.yRot, (float) -Mth.clamp(Math.atan2(g, f), -1.2, 1.2));
        bras.zRot = Mth.lerp(k, bras.zRot, 0);
        if (model instanceof PlayerModel<?> pm) (droite ? pm.rightSleeve : pm.leftSleeve).copyFrom(bras);
    }
}
