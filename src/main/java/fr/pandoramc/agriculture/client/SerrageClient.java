package fr.pandoramc.agriculture.client;

import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import fr.pandoramc.agriculture.ArrosoirItem;
import fr.pandoramc.agriculture.FuiteBlockEntity;
import fr.pandoramc.agriculture.Serrage;
import fr.pandoramc.agriculture.TuyauBlock;
import net.minecraft.Util;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Resserrer une vis à la souris : la caméra s'en approche, la clé se pose dessus, et on la fait tourner en gardant le clic. Aucun
 * texte ni jauge à l'écran : c'est la vraie vis du tuyau qui tourne et s'enfonce.
 */
public final class SerrageClient {
    /** Du milieu du tuyau au dessous de la tête serrée, et de combien la vis desserrée ressort, en pixels. */
    static final float BAS = 3.2F, SORTIE = 1.9F;
    /** Champ de vision de près ; taille de la clé ; degrés par milliseconde au plus. */
    private static final float CHAMP = 50, TAILLE = 0.8F, VITE = 0.72F;
    private static final long APPROCHE = 450, ARRET = 500;

    /** Où se place la caméra. */
    public record Vue(Vec3 oeil, float yaw, float pitch) {}

    @Nullable
    private static BlockPos pos;
    /** Le collier : milieu de la tête de vis, le long du tuyau, vers l'extérieur, et le troisième axe. */
    private static Vec3 tete = Vec3.ZERO, ax = Vec3.ZERO, ay = Vec3.ZERO, az = Vec3.ZERO;
    private static Vue vue = new Vue(Vec3.ZERO, 0, 0);
    private static float serre, angle, avant;
    private static int envoye, cran;
    private static boolean prise, dedans, ferme;
    private static long ouvert, fermeA, finA, image;

    private SerrageClient() {}

    public static void init() {
        Serrage.ouvreur = SerrageClient::ouvrir;
    }

    static boolean actif() {
        return pos != null;
    }

    static boolean sur(BlockPos p) {
        return p.equals(pos);
    }

    static float serre() {
        return serre;
    }

    private static void ouvrir(BlockPos p) {
        Minecraft mc = Minecraft.getInstance();
        BlockState s = mc.level == null ? null : mc.level.getBlockState(p);
        if (mc.player == null || mc.screen != null || !TuyauBlock.fuit(s) || !(mc.level.getBlockEntity(p) instanceof FuiteBlockEntity f)) {
            PacketDistributor.sendToServer(new Serrage.Tourne(-1));
            return;
        }
        Direction[] c = TuyauBlock.collier(mc.level, p, s);
        ax = Vec3.atLowerCornerOf(c[0].getNormal());
        ay = Vec3.atLowerCornerOf(c[1].getNormal());
        az = ax.cross(ay);
        tete = Vec3.atLowerCornerOf(p).add(TuyauBlock.noeud(s).add(ay.scale(BAS + 0.8)).scale(1 / 16.0));
        // La caméra se met au-dessus de la vis, un peu du côté du joueur.
        Vec3 cote = mc.player.getEyePosition().subtract(tete);
        cote = cote.subtract(ay.scale(cote.dot(ay)));
        cote = cote.lengthSqr() < 0.01 ? az : cote.normalize();
        Vec3 oeil = tete.add(ay.scale(1.15)).add(cote.scale(0.6));
        HitResult mur = mc.level.clip(new ClipContext(tete.add(ay.scale(0.1)), oeil, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, mc.player));
        if (mur.getType() != HitResult.Type.MISS) oeil = mur.getLocation().lerp(tete, 0.12);
        Vec3 v = tete.subtract(oeil).normalize();
        float yaw = v.horizontalDistanceSqr() < 1.0E-4 ? mc.player.getYRot() : (float) (Mth.atan2(v.z, v.x) * Mth.RAD_TO_DEG) - 90;
        vue = new Vue(oeil, yaw, (float) (-Mth.atan2(v.y, v.horizontalDistance()) * Mth.RAD_TO_DEG));
        // Le manche part vers le joueur, sur sa droite ; la mâchoire reste sur deux plats de la vis.
        angle = Math.round((Mth.atan2(cote.dot(ax), cote.dot(az)) * Mth.RAD_TO_DEG + 30) / 60) * 60;
        serre = f.serre() / 100F;
        envoye = f.serre();
        cran = (int) (serre * Serrage.tours() * 12);
        prise = dedans = ferme = false;
        finA = fermeA = 0;
        ouvert = image = Util.getMillis();
        pos = p;
        mc.setScreen(new Atelier());
    }

    /** De 0 (vue normale) à 1 (de près). */
    private static float approche() {
        if (pos == null) return 0;
        long now = Util.getMillis();
        float k = Mth.clamp((now - ouvert) / (float) APPROCHE, 0, 1);
        if (ferme) k = Math.min(k, 1 - (now - fermeA) / (float) APPROCHE);
        if (k <= 0 && ferme) pos = null;
        k = Math.max(0, k);
        return k * k * (3 - 2 * k);
    }

    /** Appelé quand la caméra est placée ({@link fr.pandoramc.mixin.client.CameraMixin}). */
    @Nullable
    public static Vue camera(Vec3 oeil, float yaw, float pitch) {
        if (pos == null) return null;
        float k = approche();
        if (k <= 0) return null;
        return new Vue(oeil.lerp(vue.oeil, k), yaw + Mth.wrapDegrees(vue.yaw - yaw) * k, Mth.lerp(k, pitch, vue.pitch));
    }

    /** La clé, posée sur la tête de vis ; elle arrive d'en haut et s'enlève à la fin. */
    static void cle(PoseStack ps, MultiBufferSource buffer, Level level, int light, int overlay) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || !ArrosoirItem.est(p.getMainHandItem(), Serrage.CLE)) return;
        long now = Util.getMillis();
        float pose = Mth.clamp((now - ouvert - 200) / 350F, 0, 1);
        if (finA > 0) pose = Math.min(pose, 1 - Mth.clamp((now - finA - 250) / 300F, 0, 1));
        else if (ferme) pose = Math.min(pose, 1 - Mth.clamp((now - fermeA) / 200F, 0, 1));
        if (pose <= 0) return;
        float haut = (1 - pose) * (1 - pose) * 9;
        ps.pushPose();
        // Le repère tourne déjà avec la vis : la clé aussi.
        ps.mulPose(Axis.YP.rotationDegrees(angle));
        ps.translate(0, (0.85F + haut) / 16, 0);
        ps.mulPose(Axis.XP.rotationDegrees(-90 + haut * 3));
        ps.scale(TAILLE, TAILLE, TAILLE);
        ps.translate(0, -5 / 16F, 0);   // la mâchoire tient la vis en (8, 13)
        Minecraft.getInstance().getItemRenderer().renderStatic(p.getMainHandItem(), ItemDisplayContext.NONE, light, overlay, ps, buffer, level, 0);
        ps.popPose();
    }

    /** L'angle de la souris autour de la vis, en degrés, ou NaN si elle est trop près du milieu. */
    private static float souris(Minecraft mc) {
        Camera c = mc.gameRenderer.getMainCamera();
        double h = Math.tan(CHAMP * Mth.DEG_TO_RAD / 2), w = mc.getWindow().getScreenWidth(), e = mc.getWindow().getScreenHeight();
        double sx = (mc.mouseHandler.xpos() / w * 2 - 1) * h * w / e, sy = (1 - mc.mouseHandler.ypos() / e * 2) * h;
        Vector3f d = new Vector3f(c.getLookVector()).add(new Vector3f(c.getLeftVector()).mul((float) -sx)).add(new Vector3f(c.getUpVector()).mul((float) sy));
        Vec3 dir = new Vec3(d), o = c.getPosition().subtract(tete);
        double pente = dir.dot(ay);
        if (Math.abs(pente) < 1.0E-3) return Float.NaN;
        Vec3 q = o.add(dir.scale(-o.dot(ay) / pente));
        double x = q.dot(ax), z = q.dot(az);
        return x * x + z * z < 0.0035 ? Float.NaN : (float) (Mth.atan2(x, z) * Mth.RAD_TO_DEG);
    }

    /** À chaque image : la clé suit la souris tant que le clic est gardé, et la vis résiste de plus en plus. */
    private static void suivre(Minecraft mc) {
        long now = Util.getMillis();
        float dt = Math.min(100, now - image);
        image = now;
        if (!prise || ferme || finA > 0 || now - ouvert < APPROCHE) {
            dedans = false;
            return;
        }
        float a = souris(mc);
        if (Float.isNaN(a)) {
            dedans = false;
            return;
        }
        if (dedans) tourner(Mth.clamp(-Mth.wrapDegrees(a - avant), -VITE * dt, VITE * dt));
        avant = a;
        dedans = true;
    }

    /** {@code degres} : dans le sens des aiguilles d'une montre, on serre. */
    private static void tourner(float degres) {
        float dur = 1 - 0.55F * serre * serre * serre;
        serre = Mth.clamp(serre + degres * dur / (360 * Serrage.tours()), 0, 1);
        var sons = Minecraft.getInstance().getSoundManager();
        int c = (int) (serre * Serrage.tours() * 12);
        if (c != cran) sons.play(SimpleSoundInstance.forUI(SoundEvents.CHAIN_STEP, 0.75F + serre * 0.7F, 0.5F));
        cran = c;
        if (serre < 1) return;
        finA = Util.getMillis();
        sons.play(SimpleSoundInstance.forUI(SoundEvents.ANVIL_LAND, 1.9F, 0.18F));
    }

    private static void fermer() {
        if (ferme) return;
        ferme = true;
        fermeA = Util.getMillis();
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof Atelier) mc.setScreen(null);
        if (mc.getConnection() != null) PacketDistributor.sendToServer(new Serrage.Tourne(-1));
    }

    /** Un écran sans rien dessus : il rend juste la souris au joueur pour attraper la clé. */
    private static final class Atelier extends Screen {
        private int ticks;

        private Atelier() {
            super(Component.translatable("item.pandoramc." + Serrage.CLE));
        }

        @Override
        public void render(GuiGraphics g, int x, int y, float partiel) {
            suivre(minecraft);
        }

        @Override
        public boolean isPauseScreen() {
            return false;
        }

        @Override
        public boolean mouseClicked(double x, double y, int bouton) {
            prise = true;
            return true;
        }

        @Override
        public boolean mouseReleased(double x, double y, int bouton) {
            prise = false;
            return true;
        }

        @Override
        public boolean keyPressed(int touche, int scan, int mods) {
            if (touche != GLFW.GLFW_KEY_ESCAPE && !minecraft.options.keyInventory.matches(touche, scan)) return false;
            fermer();
            return true;
        }

        @Override
        public void tick() {
            LocalPlayer p = minecraft.player;
            ticks++;
            boolean fuit = pos != null && minecraft.level != null && TuyauBlock.fuit(minecraft.level.getBlockState(pos));
            int n = (int) (serre * 100);
            // La vis est serrée quand le serveur l'a dit ; on lui redit tant qu'il ne l'a pas fait.
            if (fuit && ticks % 2 == 0 && (n != envoye || n == 100)) PacketDistributor.sendToServer(new Serrage.Tourne(envoye = n));
            boolean la = p != null && p.isAlive() && ArrosoirItem.est(p.getMainHandItem(), Serrage.CLE) && p.getEyePosition().distanceTo(tete) <= Serrage.PORTEE - 0.3;
            if (!la || finA == 0 && !fuit || finA > 0 && Util.getMillis() - finA > (fuit ? 4000 : ARRET)) fermer();
        }

        @Override
        public void removed() {
            fermer();
        }
    }

    // ---- la vue de près ----

    @SubscribeEvent
    public static void onFov(ViewportEvent.ComputeFov event) {
        float k = approche();
        if (k > 0) event.setFOV(Mth.lerp(k, event.getFOV(), CHAMP));
    }

    @SubscribeEvent
    public static void onMain(RenderHandEvent event) {
        if (pos != null) event.setCanceled(true);
    }

    /** Ni viseur ni barres pendant qu'on serre. */
    @SubscribeEvent
    public static void onGui(RenderGuiEvent.Pre event) {
        if (pos != null) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        pos = null;
    }
}
