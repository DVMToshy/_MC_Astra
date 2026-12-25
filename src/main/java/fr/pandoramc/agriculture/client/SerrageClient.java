package fr.pandoramc.agriculture.client;

import org.jetbrains.annotations.Nullable;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import fr.pandoramc.agriculture.AgriReglages;
import fr.pandoramc.agriculture.ArrosoirItem;
import fr.pandoramc.agriculture.Serrage;
import fr.pandoramc.agriculture.TuyauBlock;
import fr.pandoramc.station.client.Ui;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Mini-jeu de la clé à molette : l'aiguille tourne autour du boulon, clic droit quand elle passe dans le vert. */
public final class SerrageClient {
    /** Un tour d'aiguille, en millisecondes ; moitié de la zone verte, en degrés. */
    private static final float TOUR = 1700, DEMI = 24;
    private static final int RAYON = 36;

    @Nullable
    private static BlockPos pos;
    private static int tours;
    private static float vert;
    private static long debut, coupA, rateA, finA;

    private SerrageClient() {}

    public static void init() {
        Serrage.ouvreur = p -> {
            pos = p;
            tours = 0;
            debut = Util.getMillis();
            coupA = rateA = finA = 0;
            vert = 200;
        };
    }

    static boolean actif() {
        return pos != null;
    }

    private static float aiguille(long now) {
        return (now - debut) % (long) TOUR * 360 / TOUR;
    }

    private static float demi() {
        return Math.min(150, DEMI * AgriReglages.g("zone") / 100F);
    }

    private static void frapper() {
        long now = Util.getMillis();
        if (finA > 0 || now - debut < 250 || now - coupA < 200) return;
        var sons = Minecraft.getInstance().getSoundManager();
        if (Math.abs(Mth.wrapDegrees(aiguille(now) - vert)) > demi()) {
            rateA = now;
            sons.play(SimpleSoundInstance.forUI(SoundEvents.SHIELD_BLOCK, 1.6F, 0.4F));
            return;
        }
        coupA = now;
        tours++;
        // La zone suivante est plus loin devant l'aiguille : on a le temps de la voir venir.
        vert = Mth.wrapDegrees(aiguille(now) + 130 + (float) Math.random() * 120);
        PacketDistributor.sendToServer(new Serrage.Coup(true));
        if (tours >= Serrage.TOURS) {
            finA = now;
            sons.play(SimpleSoundInstance.forUI(SoundEvents.EXPERIENCE_ORB_PICKUP, 1.5F, 0.5F));
        }
    }

    // ---- les clics ----

    @SubscribeEvent
    public static void onSouris(InputEvent.MouseButton.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (pos == null || mc.screen != null || event.getAction() != InputConstants.PRESS || !mc.options.keyUse.matchesMouse(event.getButton())) return;
        event.setCanceled(true);
        frapper();
    }

    @SubscribeEvent
    public static void onTouche(InputEvent.Key event) {
        Minecraft mc = Minecraft.getInstance();
        if (pos != null && mc.screen == null && event.getAction() == InputConstants.PRESS && mc.options.keyUse.matches(event.getKey(), event.getScanCode())) frapper();
    }

    /** Pendant le mini-jeu, le clic ne fait rien d'autre. */
    @SubscribeEvent
    public static void onClic(InputEvent.InteractionKeyMappingTriggered event) {
        if (pos == null || !event.isUseItem()) return;
        event.setCanceled(true);
        event.setSwingHand(false);
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (pos == null) return;
        if (finA > 0) {
            if (Util.getMillis() - finA > 700) pos = null;
            return;
        }
        boolean la = mc.player != null && mc.level != null && mc.player.isAlive() && ArrosoirItem.est(mc.player.getMainHandItem(), Serrage.CLE)
                && mc.player.getEyePosition().distanceTo(Vec3.atCenterOf(pos)) <= Serrage.PORTEE - 0.5 && TuyauBlock.fuit(mc.level.getBlockState(pos))
                && mc.player.getLookAngle().dot(Vec3.atCenterOf(pos).subtract(mc.player.getEyePosition()).normalize()) > 0.75;
        if (la) return;
        pos = null;
        if (mc.getConnection() != null) PacketDistributor.sendToServer(new Serrage.Coup(false));
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        pos = null;
    }

    // ---- le dessin ----

    @SubscribeEvent
    public static void onGui(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (pos == null || mc.screen != null || mc.player == null) return;
        GuiGraphics g = event.getGuiGraphics();
        long now = Util.getMillis();
        int cx = g.guiWidth() / 2, cy = g.guiHeight() / 2;
        boolean fini = finA > 0, rate = now - rateA < 250;
        Ui.smoothRound(g, cx - RAYON - 9, cy - RAYON - 9, 2 * RAYON + 18, 2 * RAYON + 18, RAYON + 9, 0xB0141619);
        float d = demi(), a = aiguille(now);
        boolean dedans = Math.abs(Mth.wrapDegrees(a - vert)) <= d;
        for (int i = 0; i < 120; i++) {
            float x = i * 3;
            boolean v = !fini && Math.abs(Mth.wrapDegrees(x - vert)) <= d;
            trait(g, cx, cy, x, RAYON - 3, RAYON + 3, 1.1F, fini ? 0xFF4FD58A : v ? dedans ? 0xFF6BF0A6 : 0xFF3FB574 : rate ? 0xFFB5504A : 0xFF3A4046);
        }
        if (!fini) trait(g, cx, cy, a, RAYON - 7, RAYON + 6, 1.2F, 0xFFFFFFFF);
        // Le boulon et la clé tournent d'un sixième de tour à chaque réussite, et la clé glisse un peu quand c'est raté.
        float t = Mth.clamp((now - coupA) / 180F, 0, 1), angle = (tours - 1 + (coupA == 0 ? 1 : t * t * (3 - 2 * t))) * 60 + (rate ? 6 * Mth.sin((now - rateA) / 12F) : 0);
        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(cx, cy, 0);
        ps.mulPose(Axis.ZP.rotationDegrees(angle));
        for (int i = 0; i < 3; i++) {
            ps.pushPose();
            ps.mulPose(Axis.ZP.rotationDegrees(60 * i + 15));
            ps.scale(0.62F, 0.62F, 1);
            g.fill(-12, -7, 12, 7, 0xFFC99A2E);
            ps.popPose();
        }
        ps.scale(3.4F, 3.4F, 1);
        ps.translate(-12, -4, -100);
        g.renderItem(mc.player.getMainHandItem(), 0, 0);
        ps.popPose();
        Component c = Ui.modernBold(fini ? "Serré !" : "Clic droit dans le vert  " + tours + " / " + Serrage.TOURS);
        int w = mc.font.width(c), y = cy + RAYON + 16;
        Ui.smoothRound(g, cx - w / 2 - 7, y - 4, w + 14, 16, 6, 0xC0141619);
        g.drawString(mc.font, c, cx - w / 2, y, fini ? 0xFF7BD88F : Ui.TEXT, false);
    }

    /** Un petit trait vers l'extérieur, à cet angle (0 en haut, dans le sens de l'horloge). */
    private static void trait(GuiGraphics g, int cx, int cy, float angle, float de, float a, float demi, int couleur) {
        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(cx, cy, 0);
        ps.mulPose(Axis.ZP.rotationDegrees(angle));
        ps.translate(-demi, -a, 0);
        ps.scale(2 * demi, a - de, 1);
        g.fill(0, 0, 1, 1, couleur);
        ps.popPose();
    }
}
