package fr.pandoramc.polaroid.client;

import java.awt.image.BufferedImage;

import com.mojang.blaze3d.platform.NativeImage;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.immobilier.Photos;
import fr.pandoramc.polaroid.Polaroid;
import fr.pandoramc.station.client.Ui;
import net.minecraft.Util;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.CalculatePlayerTurnEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.RenderNameTagEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * L'œil dans le viseur de l'appareil instantané : une fenêtre carrée. Clic gauche = la photo (exactement ce que montre la fenêtre),
 * molette = zoom, clic droit ou Échap = baisser l'appareil. Une photo prise, l'appareil se baisse et elle sort.
 */
public final class ViseurPolaroid {
    private static final float ZOOM_MAX = 2.5F;
    private static final int ECLAIR_MS = 320;
    private static boolean actif, armee, relache;
    private static float zoom = 1;
    private static long ouvertA, photoA;
    private static CameraType avant;

    private ViseurPolaroid() {}

    public static boolean actif() {
        return actif;
    }

    public static void ouvrir() {
        if (actif) return;
        Minecraft mc = Minecraft.getInstance();
        actif = true;
        armee = relache = false;
        zoom = 1;
        photoA = 0;
        ouvertA = Util.getMillis();
        avant = mc.options.getCameraType();
        mc.options.setCameraType(CameraType.FIRST_PERSON);
        PacketDistributor.sendToServer(new Polaroid.ViserPayload(true));
    }

    private static void fermer() {
        if (!actif) return;
        actif = armee = false;
        Minecraft mc = Minecraft.getInstance();
        mc.options.setCameraType(avant);
        if (photoA == 0 && mc.getConnection() != null) PacketDistributor.sendToServer(new Polaroid.ViserPayload(false));
    }

    /** La fenêtre carrée : { x, y, côté } sur un écran de w × h. */
    private static float[] cadre(float w, float h) {
        float c = Math.min(h * 0.78F, w * 0.8F);
        return new float[]{(w - c) / 2, (h - c) / 2 - h * 0.02F, c};
    }

    /** Lit l'image affichée, la recadre, la vieillit un peu et l'envoie (hors du fil du jeu). */
    private static void capturer() {
        armee = false;
        Minecraft mc = Minecraft.getInstance();
        NativeImage ecran = Screenshot.takeScreenshot(mc.getMainRenderTarget());
        photoA = Util.getMillis();
        float[] c = cadre(ecran.getWidth(), ecran.getHeight());
        int x0 = Math.round(c[0]), y0 = Math.round(c[1]), n = Math.min(Math.round(c[2]), Math.min(ecran.getWidth() - x0, ecran.getHeight() - y0));
        Util.backgroundExecutor().execute(() -> {
            try (ecran) {
                BufferedImage img = new BufferedImage(n, n, BufferedImage.TYPE_INT_RGB);
                for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) {
                    int v = ecran.getPixelRGBA(x0 + x, y0 + y);
                    img.setRGB(x, y, (v & 255) << 16 | v & 0xFF00 | v >> 16 & 255);
                }
                if (n < Polaroid.COTE) {   // très petite fenêtre : on agrandit
                    BufferedImage g = new BufferedImage(Polaroid.COTE, Polaroid.COTE, BufferedImage.TYPE_INT_RGB);
                    g.createGraphics().drawImage(img, 0, 0, Polaroid.COTE, Polaroid.COTE, null);
                    img = g;
                }
                img = pellicule(Photos.reduire(img, Polaroid.COTE, Polaroid.COTE));
                byte[] jpeg = null;
                for (float q = 0.92F; q > 0.2F && (jpeg == null || jpeg.length > Polaroid.MAX_OCTETS); q -= 0.08F) jpeg = Photos.jpeg(img, q);
                byte[] pret = jpeg;
                mc.execute(() -> {
                    if (mc.getConnection() != null) PacketDistributor.sendToServer(new Polaroid.PrendrePayload(pret));
                });
            } catch (Exception e) {
                PandoraMC.LOGGER.error("PandoraMC : photo instantanée impossible à préparer", e);
            }
        });
    }

    /** Le rendu d'une vieille pellicule : le flash éclaire le noir, couleurs un peu passées et chaudes, bords plus sombres, grain. */
    private static BufferedImage pellicule(BufferedImage img) {
        int n = img.getWidth();
        int[] p = img.getRGB(0, 0, n, n, null, 0, n);
        double somme = 0;
        for (int c : p) somme += 0.3 * (c >> 16 & 255) + 0.59 * (c >> 8 & 255) + 0.11 * (c & 255);
        double gain = Math.clamp(118 / Math.max(12, somme / p.length), 1, 2.6);
        java.util.Random r = new java.util.Random();
        for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) {
            int c = p[y * n + x];
            double dx = (x + 0.5) / n - 0.5, dy = (y + 0.5) / n - 0.5, d = Math.sqrt(dx * dx + dy * dy);
            // Le flash porte au centre, les coins tombent dans l'ombre.
            double k = (1 + (gain - 1) * Math.max(0, 1 - d * 0.8)) * (1 - 0.45 * Math.max(0, d - 0.4) / 0.31), grain = (r.nextDouble() - 0.5) * 9;
            double rr = (c >> 16 & 255) * k, vv = (c >> 8 & 255) * k, bb = (c & 255) * k, gris = 0.3 * rr + 0.59 * vv + 0.11 * bb;
            rr = 14 + (gris + (rr - gris) * 0.82) * 0.97 + grain;
            vv = 11 + (gris + (vv - gris) * 0.82) * 0.93 + grain;
            bb = 13 + (gris + (bb - gris) * 0.82) * 0.80 + grain;
            p[y * n + x] = borne(rr) << 16 | borne(vv) << 8 | borne(bb);
        }
        img.setRGB(0, 0, n, n, p, 0, n);
        return img;
    }

    private static int borne(double v) {
        return (int) Math.clamp(v, 0, 255);
    }

    // ---------------------------------------------------------------- prise de vue

    @SubscribeEvent
    public static void apresMonde(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL && actif && armee) capturer();
    }

    @SubscribeEvent
    public static void main(RenderHandEvent event) {
        if (actif) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void contour(RenderHighlightEvent.Block event) {
        if (actif) event.setCanceled(true);
    }

    /** Pas de pseudo au-dessus des têtes sur la photo. */
    @SubscribeEvent
    public static void pseudo(RenderNameTagEvent event) {
        if (actif) event.setCanRender(TriState.FALSE);
    }

    @SubscribeEvent
    public static void fov(ViewportEvent.ComputeFov event) {
        if (actif && event.usedConfiguredFov()) event.setFOV(event.getFOV() / zoom);
    }

    @SubscribeEvent
    public static void souris(CalculatePlayerTurnEvent event) {
        if (actif) event.setMouseSensitivity(event.getMouseSensitivity() / Math.sqrt(zoom));
    }

    // ---------------------------------------------------------------- commandes

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void clic(InputEvent.InteractionKeyMappingTriggered event) {
        if (!actif) return;
        event.setCanceled(true);
        event.setSwingHand(false);
        if (event.isAttack() && photoA == 0 && Util.getMillis() - ouvertA > 200) armee = true;
        else if (event.isUseItem() && relache && photoA == 0) fermer();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void molette(InputEvent.MouseScrollingEvent event) {
        if (!actif || Minecraft.getInstance().screen != null) return;
        event.setCanceled(true);
        zoom = Math.clamp(zoom * (float) Math.pow(1.12, event.getScrollDeltaY()), 1F, ZOOM_MAX);
    }

    @SubscribeEvent
    public static void ecran(ScreenEvent.Opening event) {
        if (!actif || event.getNewScreen() == null) return;
        if (event.getNewScreen() instanceof PauseScreen) event.setCanceled(true);
        if (!(event.getNewScreen() instanceof ChatScreen)) fermer();
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (!actif) return;
        Minecraft mc = Minecraft.getInstance();
        // Le clic droit qui a levé l'appareil ne doit pas le baisser aussitôt.
        if (!mc.options.keyUse.isDown() && Util.getMillis() - ouvertA > 250) relache = true;
        if (mc.player == null || !mc.player.isAlive() || Polaroid.appareil(mc.player).isEmpty() || photoA != 0 && Util.getMillis() - photoA > ECLAIR_MS) fermer();
        else mc.options.setCameraType(CameraType.FIRST_PERSON);
    }

    @SubscribeEvent
    public static void depart(ClientPlayerNetworkEvent.LoggingOut event) {
        fermer();
    }

    // ---------------------------------------------------------------- dessin

    @SubscribeEvent
    public static void couche(RenderGuiLayerEvent.Pre event) {
        if (actif && !event.getName().equals(VanillaGuiLayers.OVERLAY_MESSAGE) && !event.getName().equals(VanillaGuiLayers.CHAT)) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void interfaceJeu(RenderGuiEvent.Pre event) {
        if (!actif) return;
        GuiGraphics g = event.getGuiGraphics();
        int w = g.guiWidth(), h = g.guiHeight();
        float[] c = cadre(w, h);
        int x = Math.round(c[0]), y = Math.round(c[1]), n = Math.round(c[2]);
        // L'intérieur noir du viseur, avec un bord de plastique usé.
        int noir = 0xF20B0B0C;
        g.fill(0, 0, w, y, noir);
        g.fill(0, y + n, w, h, noir);
        g.fill(0, y, x, y + n, noir);
        g.fill(x + n, y, w, y + n, noir);
        for (int i = 0; i < 4; i++) {
            int k = 0x33 - i * 9, coul = 0xFF000000 | k << 16 | k << 8 | k + 2;
            g.fill(x - i - 1, y - i - 1, x + n + i + 1, y - i, coul);
            g.fill(x - i - 1, y + n + i, x + n + i + 1, y + n + i + 1, coul);
            g.fill(x - i - 1, y - i, x - i, y + n + i, coul);
            g.fill(x + n + i, y - i, x + n + i + 1, y + n + i, coul);
        }
        for (int i = 0; i < 14; i++) {   // ombre dans les bords de la fenêtre
            int a = (14 - i) * 5 << 24;
            g.fill(x + i, y + i, x + n - i, y + i + 1, a);
            g.fill(x + i, y + n - i - 1, x + n - i, y + n - i, a);
            g.fill(x + i, y + i + 1, x + i + 1, y + n - i - 1, a);
            g.fill(x + n - i - 1, y + i + 1, x + n - i, y + n - i - 1, a);
        }
        // Repères gravés : un petit rond au milieu et quatre traits.
        int cx = x + n / 2, cy = y + n / 2, clair = 0x70FFFFFF;
        for (int a = 0; a < 40; a++) {
            int px = cx + (int) Math.round(Math.cos(a * Math.PI / 20) * 9), py = cy + (int) Math.round(Math.sin(a * Math.PI / 20) * 9);
            g.fill(px, py, px + 1, py + 1, clair);
        }
        for (int s = -1; s <= 1; s += 2) {
            g.fill(cx + s * 22 - 5, cy, cx + s * 22 + 5, cy + 1, clair);
            g.fill(cx, cy + s * 22 - 5, cx + 1, cy + s * 22 + 5, clair);
        }
        // Une rayure sur le verre.
        for (int i = 0; i < 34; i++) g.fill(x + n - 60 + i, y + 24 + i / 3, x + n - 59 + i, y + 25 + i / 3, 0x28FFFFFF);
        Font f = Minecraft.getInstance().font;
        Component aide = Ui.modern("Clic gauche : photographier  ·  Molette : zoom  ·  Clic droit : baisser l'appareil");
        g.drawString(f, aide, (w - f.width(aide)) / 2, Math.min(h - 11, y + n + 9), 0xFFB4B8BE, false);
        if (photoA != 0) {
            float a = 1 - (Util.getMillis() - photoA) / (float) ECLAIR_MS;
            if (a > 0) g.fill(0, 0, w, h, Ui.alpha(0xFFFFFF, Math.min(1, a * 1.4F)));
        }
    }
}
