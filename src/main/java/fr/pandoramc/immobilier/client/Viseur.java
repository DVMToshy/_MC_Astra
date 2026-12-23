package fr.pandoramc.immobilier.client;

import java.awt.image.BufferedImage;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.immobilier.Immobilier;
import fr.pandoramc.immobilier.Immobilier.Bien;
import fr.pandoramc.immobilier.ImmobilierNetwork;
import fr.pandoramc.immobilier.Metre;
import fr.pandoramc.immobilier.MetreItem;
import fr.pandoramc.immobilier.ImmobilierNetwork.ViserPayload;
import fr.pandoramc.immobilier.Photos;
import fr.pandoramc.station.client.Ui;
import net.minecraft.Util;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.CalculatePlayerTurnEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.RenderLivingEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

/**
 * L'appareil photo de l'agent : le joueur marche et vise à travers un cadre 16:9. Clic gauche = photo (exactement ce que montre
 * le cadre), molette = zoom, clic droit ou Échap = terminer. Montre aussi le terrain pendant qu'on le délimite.
 */
public final class Viseur {
    private static final float ZOOM_MAX = 4F;
    private static ViserPayload p;
    private static float zoom;
    private static int prises;
    private static boolean armee, relache;
    private static long ouvertA, photoA = -10_000;
    private static CameraType avant;

    private Viseur() {}

    public static boolean actif() {
        return p != null;
    }

    static void ouvrir(ViserPayload v) {
        Minecraft mc = Minecraft.getInstance();
        mc.setScreen(null);
        if (p == null) avant = mc.options.getCameraType();
        p = v;
        zoom = 1;
        prises = v.prises();
        armee = relache = false;
        ouvertA = Util.getMillis();
        mc.options.setCameraType(CameraType.FIRST_PERSON);
        ClientImmo.lire();
    }

    private static void fermer(boolean fiche) {
        if (p == null) return;
        int bien = p.bien();
        p = null;
        armee = false;
        Minecraft.getInstance().options.setCameraType(avant);
        if (fiche) ClientImmo.action(ImmobilierNetwork.OUVRIR, bien);
    }

    /** Le cadre, en part de l'écran : { x, y, largeur, hauteur } sur une fenêtre de w × h. */
    private static float[] cadre(float w, float h) {
        float ch = Math.min(h * 0.74F, w * 0.86F * 9 / 16), cw = ch * 16 / 9;
        return new float[]{(w - cw) / 2, (h - ch) / 2 - h * 0.03F, cw, ch};
    }

    private static void tirer() {
        long now = Util.getMillis();
        if (armee || now - photoA < 500) return;
        photoA = now;
        if (prises >= p.max()) {
            Minecraft.getInstance().gui.setOverlayMessage(Component.literal("Pellicule pleine : retire une photo de la fiche pour en refaire une."), false);
            return;
        }
        armee = true;
    }

    /** Lit l'image affichée, la recadre et l'envoie (le travail se fait hors du fil du jeu). */
    private static void capturer() {
        armee = false;
        Minecraft mc = Minecraft.getInstance();
        int bien = p.bien();
        int[] taille = Immobilier.TAILLES[Math.clamp(p.taille(), 0, Immobilier.TAILLES.length - 1)];
        NativeImage ecran = Screenshot.takeScreenshot(mc.getMainRenderTarget());
        float[] c = cadre(ecran.getWidth(), ecran.getHeight());
        int x0 = Math.round(c[0]), y0 = Math.round(c[1]), w = Math.min(Math.round(c[2]), ecran.getWidth() - x0), h = Math.min(Math.round(c[3]), ecran.getHeight() - y0);
        prises++;
        photoA = Util.getMillis();
        mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.SPYGLASS_USE, 1.4F, 1F));
        Util.backgroundExecutor().execute(() -> {
            try (ecran) {
                BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
                for (int y = 0; y < h; y++) {
                    for (int x = 0; x < w; x++) {
                        int v = ecran.getPixelRGBA(x0 + x, y0 + y);
                        img.setRGB(x, y, (v & 255) << 16 | v & 0xFF00 | v >> 16 & 255);
                    }
                }
                img = Photos.reduire(img, taille[0], taille[1]);
                byte[] jpeg = null;
                for (float q = 0.88F; q > 0.2F && (jpeg == null || jpeg.length > Photos.MAX_OCTETS); q -= 0.12F) jpeg = Photos.jpeg(img, q);
                byte[] pret = jpeg;
                mc.execute(() -> {
                    if (mc.getConnection() != null) ImmobilierNetwork.envoyer(bien, pret);
                });
            } catch (Exception e) {
                PandoraMC.LOGGER.error("PandoraMC : photo impossible à préparer", e);
            }
        });
    }

    // ---------------------------------------------------------------- prise de vue

    /** Le monde est dessiné, pas encore la main ni l'interface. */
    @SubscribeEvent
    public static void apresMonde(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL && armee && p != null && p.main()) capturer();
        else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS && mesure() != null) terrain(event);
    }

    @SubscribeEvent
    public static void main(RenderHandEvent event) {
        if (p != null && p.main()) event.setCanceled(true);
    }

    /** Ni joueurs ni monstres, seulement le temps de la photo : dans le viseur on les voit toujours arriver. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void vivant(RenderLivingEvent.Pre<?, ?> event) {
        if (armee && p != null && p.cacher() && (event.getEntity() instanceof Player || event.getEntity() instanceof Enemy)) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void fov(ViewportEvent.ComputeFov event) {
        if (p != null && event.usedConfiguredFov()) event.setFOV(event.getFOV() / zoom);
    }

    @SubscribeEvent
    public static void souris(CalculatePlayerTurnEvent event) {
        if (p != null) event.setMouseSensitivity(event.getMouseSensitivity() / Math.sqrt(zoom));
    }

    // ---------------------------------------------------------------- commandes

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void clic(InputEvent.InteractionKeyMappingTriggered event) {
        if (p == null) return;
        event.setCanceled(true);
        event.setSwingHand(false);
        if (event.isAttack()) tirer();
        else if (event.isUseItem() && relache) fermer(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void molette(InputEvent.MouseScrollingEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null) return;
        Metre.MesurePayload d = mesure();
        if (p == null && agent() && (d == null || d.etape() != Metre.OPPOSE) && mc.player.isShiftKeyDown() && event.getScrollDeltaY() != 0) {
            event.setCanceled(true);
            ClientImmo.action(ImmobilierNetwork.HAUTEUR, event.getScrollDeltaY() > 0 ? 1 : -1);
            return;
        }
        if (p == null) return;
        event.setCanceled(true);
        zoom = Math.clamp(zoom * (float) Math.pow(1.15, event.getScrollDeltaY()), 1F, ZOOM_MAX);
    }

    @SubscribeEvent
    public static void ecran(ScreenEvent.Opening event) {
        if (p == null || event.getNewScreen() == null) return;
        if (event.getNewScreen() instanceof PauseScreen) {
            event.setCanceled(true);
            fermer(true);
        } else if (!(event.getNewScreen() instanceof net.minecraft.client.gui.screens.ChatScreen)) fermer(false);
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (p == null) return;
        Minecraft mc = Minecraft.getInstance();
        // Le clic droit qui a sorti l'appareil ne doit pas le ranger aussitôt.
        if (!mc.options.keyUse.isDown() && Util.getMillis() - ouvertA > 250) relache = true;
        if (mc.player == null || !mc.player.isAlive()) fermer(false);
        else mc.options.setCameraType(CameraType.FIRST_PERSON);
    }

    @SubscribeEvent
    public static void depart(ClientPlayerNetworkEvent.LoggingOut event) {
        fermer(false);
    }

    // ---------------------------------------------------------------- dessin

    /** Dans le viseur, il ne reste de l'interface que les messages et la discussion. */
    @SubscribeEvent
    public static void couche(RenderGuiLayerEvent.Pre event) {
        if (p != null && !event.getName().equals(VanillaGuiLayers.OVERLAY_MESSAGE) && !event.getName().equals(VanillaGuiLayers.CHAT)) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void interfaceJeu(RenderGuiEvent.Pre event) {
        if (p != null) {
            if (armee && !p.main()) capturer();
            viseur(event.getGuiGraphics());
        } else if (mesure() != null) {
            Font f = Minecraft.getInstance().font;
            GuiGraphics g = event.getGuiGraphics();
            Metre.MesurePayload d = mesure();
            String nom = d.nom().isEmpty() ? "" : "« " + d.nom() + " » : ";
            int[] t = boite(d);
            String titre = d.etape() == Metre.PREMIER ? "clic droit au sol, dans un coin (murs compris)" : d.etape() == Metre.OPPOSE ? "clic droit sur le coin opposé"
                    : "clic droit pour valider";
            if (nom.isEmpty()) titre = Character.toUpperCase(titre.charAt(0)) + titre.substring(1);
            bulle(g, f, Ui.modernBold(nom + titre), g.guiWidth() / 2, 12, 0xE0141619, 0xFFFFFFFF);
            int y = 31;
            if (t != null && d.etape() != Metre.PREMIER) {
                int x = t[3] - t[0] + 1, z = t[5] - t[2] + 1;
                bulle(g, f, Ui.modernBold(x + " × " + z + " blocs, soit " + x * z + " m²" + (d.etape() == Metre.PRET ? ", hauteur " + d.haut() : "")), g.guiWidth() / 2, y, 0xE0141619, 0xFFE8B84A);
                y += 19;
            }
            bulle(g, f, Ui.modern((d.etape() == Metre.PRET ? "Maj + molette : hauteur  ·  " : d.etape() == Metre.PREMIER ? "Maj + molette : autre bien  ·  " : "") + "Clic gauche sur un bloc : annuler"), g.guiWidth() / 2, y, 0xB0141619, 0xFFB4B8BE);
        } else if (agent() && Minecraft.getInstance().screen == null) {
            Font f = Minecraft.getInstance().font;
            GuiGraphics g = event.getGuiGraphics();
            bulle(g, f, Ui.modernBold("Nouveau bien : clic droit au sol, dans un coin (murs compris)"), g.guiWidth() / 2, 12, 0xE0141619, 0xFFFFFFFF);
            bulle(g, f, Ui.modern("Maj + molette : mesurer un bien déjà créé"), g.guiWidth() / 2, 31, 0xB0141619, 0xFFB4B8BE);
        }
    }

    /** La mesure en cours à montrer, seulement quand on tient le mètre. */
    private static Metre.MesurePayload mesure() {
        Metre.MesurePayload d = Metre.encours;
        Minecraft mc = Minecraft.getInstance();
        return d == null || mc.player == null || !tientMetre() ? null : d;
    }

    private static boolean tientMetre() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && mc.player.getMainHandItem().getItem() instanceof MetreItem;
    }

    /** Il a le mètre en main et travaille pour une agence. */
    private static boolean agent() {
        return tientMetre() && (ImmobilierNetwork.metiers.staff() || !ImmobilierNetwork.metiers.agences().isEmpty());
    }

    /** x1, y1, z1, x2, y2, z2 de la boîte mesurée, jusqu'au bloc visé tant que le coin opposé n'est pas posé ; null si on ne vise rien. */
    private static int[] boite(Metre.MesurePayload d) {
        BlockPos vise = Minecraft.getInstance().hitResult instanceof BlockHitResult bh && bh.getType() == HitResult.Type.BLOCK ? bh.getBlockPos() : null;
        BlockPos a = d.etape() == Metre.PREMIER ? vise : d.a(), b = d.etape() == Metre.PRET ? d.b() : vise == null ? a : vise;
        if (a == null) return null;
        int y = Math.min(a.getY(), b.getY()), haut = d.etape() == Metre.PRET ? d.haut() : Math.max(1, Math.abs(a.getY() - b.getY()) + 1);
        return new int[]{Math.min(a.getX(), b.getX()), y, Math.min(a.getZ(), b.getZ()), Math.max(a.getX(), b.getX()), y + haut - 1, Math.max(a.getZ(), b.getZ())};
    }

    private static void bulle(GuiGraphics g, Font f, Component c, int cx, int y, int fond, int color) {
        int w = f.width(c) + 18;
        Ui.smoothRound(g, cx - w / 2, y, w, 16, 6, fond);
        g.drawString(f, c, cx - w / 2 + 9, y + 3, color, false);
    }

    private static void viseur(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        Font f = mc.font;
        int w = g.guiWidth(), h = g.guiHeight();
        float[] c = cadre(w, h);
        int x = Math.round(c[0]), y = Math.round(c[1]), cw = Math.round(c[2]), ch = Math.round(c[3]);
        g.fill(0, 0, w, y, 0xB0000000);
        g.fill(0, y + ch, w, h, 0xB0000000);
        g.fill(0, y, x, y + ch, 0xB0000000);
        g.fill(x + cw, y, w, y + ch, 0xB0000000);
        // Tiers, puis les quatre coins du cadre.
        for (int i = 1; i < 3; i++) {
            g.fill(x + cw * i / 3, y, x + cw * i / 3 + 1, y + ch, 0x38FFFFFF);
            g.fill(x, y + ch * i / 3, x + cw, y + ch * i / 3 + 1, 0x38FFFFFF);
        }
        int l = 16;
        for (int cx = 0; cx < 2; cx++) {
            for (int cy = 0; cy < 2; cy++) {
                int px = cx == 0 ? x : x + cw, py = cy == 0 ? y : y + ch, dx = cx == 0 ? l : -l, dy = cy == 0 ? l : -l;
                g.fill(Math.min(px, px + dx), cy == 0 ? py : py - 2, Math.max(px, px + dx), cy == 0 ? py + 2 : py, 0xFFFFFFFF);
                g.fill(cx == 0 ? px : px - 2, Math.min(py, py + dy), cx == 0 ? px + 2 : px, Math.max(py, py + dy), 0xFFFFFFFF);
            }
        }
        Bien b = ClientImmo.etat.bien(p.bien());
        g.drawString(f, Ui.modernBig(p.nom().isEmpty() ? "Bien sans nom" : p.nom()), x, y - 14, 0xFFFFFFFF, false);
        Component z = Ui.modern("Zoom × " + String.format(java.util.Locale.FRENCH, "%.1f", zoom));
        g.drawString(f, z, x + cw - f.width(z), y - 13, 0xFFD6D9DE, false);
        if (b != null && b.terrain != null && ClientImmo.etat.reglages.surTerrain()) {
            boolean dedans = b.terrain.contient(mc.player, ClientImmo.etat.reglages.marge());
            bulle(g, f, Ui.modernBold(dedans ? "Photo possible ici" : "Trop loin du bien"), w / 2, y + 5, dedans ? 0xD030A55E : 0xD0B23A2E, 0xFFFFFFFF);
        }
        // Pellicule : les photos déjà collées dans la fiche.
        int py = y + ch + 7, n = p.max(), vh = Math.min(26, h - py - 6), vw = vh * 16 / 9;
        // La pellicule laisse la place de l'aide, à droite.
        int libre = cw - Math.max(f.width(Ui.modernBold("Clic gauche : photographier")), f.width(Ui.modern("Molette : zoom  ·  Clic droit : terminer"))) - 8;
        if (n > 0 && n * (vw + 4) > libre) {
            vw = Math.max(8, libre / n - 4);
            vh = vw * 9 / 16;
        }
        for (int i = 0; i < n; i++) {
            int px = x + i * (vw + 4);
            Ui.smoothRound(g, px, py, vw, vh, 3, i < prises ? 0x66FFFFFF : 0x24FFFFFF);
            if (b == null || i >= b.photos.size()) continue;
            ResourceLocation t = ClientImmo.image(b.photos.get(i).id(), true);
            if (t != null) g.blit(t, px + 1, py + 1, vw - 2, vh - 2, 0, 0, 1, 1, 1, 1);
        }
        Component[] aide = {Ui.modernBold("Clic gauche : photographier"), Ui.modern("Molette : zoom  ·  Clic droit : terminer")};
        for (int i = 0; i < 2; i++) g.drawString(f, aide[i], x + cw - f.width(aide[i]), py + 1 + i * 11, i == 0 ? 0xFFFFFFFF : 0xFFD6D9DE, false);
        long age = Util.getMillis() - photoA;
        if (prises > p.prises() && age < 160) g.fill(x, y, x + cw, y + ch, Ui.alpha(0xFFFFFF, 0.85F * (1 - age / 160F)));
    }

    /** Le terrain en cours de mesure : ses arêtes, et un trait à chaque bloc de hauteur. */
    private static void terrain(RenderLevelStageEvent event) {
        Metre.MesurePayload d = mesure();
        int[] t = boite(d);
        if (t == null) return;
        Vec3 cam = event.getCamera().getPosition();
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);
        MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        VertexConsumer lines = buffers.getBuffer(RenderType.lines());
        AABB box = new AABB(t[0], t[1], t[2], t[3] + 1, t[4] + 1, t[5] + 1).inflate(0.01);
        LevelRenderer.renderLineBox(pose, lines, box, 0.91F, 0.72F, 0.29F, 1F);
        for (int y = t[1] + 1; y <= t[4]; y++) {
            LevelRenderer.renderLineBox(pose, lines, new AABB(box.minX, y, box.minZ, box.maxX, y, box.maxZ), 0.91F, 0.72F, 0.29F, 0.35F);
        }
        pose.popPose();
        buffers.endBatch(RenderType.lines());
    }
}
