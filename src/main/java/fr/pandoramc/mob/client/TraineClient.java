package fr.pandoramc.mob.client;

import java.util.Iterator;
import java.util.Map;
import java.util.WeakHashMap;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.articulation.client.Genou;
import fr.pandoramc.coma.Coma;
import fr.pandoramc.mob.Fossoyeur;
import fr.pandoramc.mob.Traine;
import fr.pandoramc.station.client.Ui;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/**
 * Le joueur traîné par un {@link Fossoyeur}. Pour tout le monde : couché sur le dos, les jambes dans la gueule, il
 * racle le sol et donne des coups de pied. Pour lui : il voit ses jambes et le monstre, et se débat avec les touches
 * gauche et droite, l'une après l'autre.
 */
public final class TraineClient {
    private static final ResourceLocation JAUGE = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "traine");
    /** Temps pour se relever, en ticks. */
    private static final float RELEVE = 8F;

    private static final class Etat {
        /** De 0 (debout) à 1 (couché). */
        float k, kO;
        /** Vers où il est tourné : le monstre. */
        float face, faceO, depart;
        /** Pente du sol, du monstre à la tête du joueur. */
        float pente, penteO;
        @Nullable Fossoyeur monstre;
    }

    private static final Map<Player, Etat> ETATS = new WeakHashMap<>();
    /** Mon dernier coup de pied : null au début, sinon vrai pour la jambe droite. */
    private static @Nullable Boolean dernier;
    /** Vrai pendant qu'on dessine son propre corps à la première personne (sans la tête). */
    private static boolean premiere;

    private TraineClient() {}

    private static @Nullable Fossoyeur monstre(@Nullable Entity e) {
        return e != null && e.getVehicle() instanceof Fossoyeur f ? f : null;
    }

    /** Suis-je tenu, par un fossoyeur ou sous une marée de rats ? */
    private static boolean tenu() {
        return monstre(Minecraft.getInstance().player) != null || MareeClient.tenu();
    }

    private static float doux(float t) {
        t = Mth.clamp(t, 0F, 1F);
        return t * t * (3F - 2F * t);
    }

    /** Force du coup de pied en cours, de 0 à 1. */
    static float coup(Fossoyeur f, float partial) {
        float t = f.tickCount - f.coupStart + partial;
        return t < 0F || t > 6F ? 0F : t < 2F ? t / 2F : doux((6F - t) / 4F);
    }

    /** Balancement de la proie que le monstre secoue, de -1 à 1 ; suit l'animation « secoue ». */
    private static float secousse(@Nullable Fossoyeur f, float partial) {
        if (f == null || f.traine() != Traine.SECOUE || f.animTraine != Traine.SECOUE) return 0F;
        float image = (f.tickCount - f.animTraineStart + partial) * 1.2F;
        if (image > 15F) return 0F;
        return Mth.cos((image - 3F) / 3F * Mth.PI) * Math.min(1F, image / 3F) * Math.min(1F, (15F - image) / 3F);
    }

    // --- Suivi ------------------------------------------------------------------------------------

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            ETATS.clear();
            return;
        }
        if (mc.isPaused()) return;
        for (Player p : mc.level.players()) {
            Fossoyeur f = monstre(p);
            if (f == null) continue;
            Etat e = ETATS.get(p);
            float face = f.yBodyRot + 180F;
            if (e == null || e.monstre == null) {
                if (e == null) ETATS.put(p, e = new Etat());
                e.depart = p.yBodyRot;
                e.face = face;
                if (p == mc.player) commencer(mc);
            }
            e.monstre = f;
            e.faceO = e.face;
            e.face += Mth.wrapDegrees(face - e.face);
            e.penteO = e.pente;
            e.pente += ((float) Mth.atan2(f.getY() - p.getY(), 1.6) - e.pente) * 0.4F;
            e.kO = e.k;
            e.k = Math.min(1F, e.k + 1F / Traine.CHUTE);
            p.setForcedPose(Pose.SWIMMING);
            if (p == mc.player) regarder(mc.player, f, face);
        }
        for (Iterator<Map.Entry<Player, Etat>> it = ETATS.entrySet().iterator(); it.hasNext();) {
            var entree = it.next();
            Player p = entree.getKey();
            Etat e = entree.getValue();
            if (monstre(p) != null) continue;
            if (e.monstre != null) {
                e.monstre = null;
                if (!Coma.actif(p)) p.setForcedPose(null);
            }
            e.faceO = e.face;
            e.penteO = e.pente;
            e.kO = e.k;
            e.k -= 1F / RELEVE;
            if (e.kO <= 0F || p.isRemoved() || Coma.actif(p)) it.remove();
        }
    }

    static void commencer(Minecraft mc) {
        dernier = null;
        if (mc.screen instanceof AbstractContainerScreen<?>) mc.player.closeContainer();
        // Minecraft affiche « Appuyez sur … pour descendre » : ici il faut se débattre.
        mc.gui.setOverlayMessage(Component.empty(), false);
    }

    /** En tombant, son regard bascule vers le monstre ; ensuite la souris reste libre, dans les limites de son cou. */
    private static void regarder(LocalPlayer p, Fossoyeur f, float face) {
        if (f.priseTicks() > Traine.CHUTE + 1) return;
        p.setYRot(p.getYRot() + Mth.wrapDegrees(face - p.getYRot()) * 0.45F);
        p.setXRot(p.getXRot() + (12F - p.getXRot()) * 0.45F);
        p.setYHeadRot(p.getYRot());
    }

    // --- Corps ------------------------------------------------------------------------------------

    /** Remplace la rotation du corps ; faux si ce joueur n'est pas traîné. */
    public static boolean placer(Player player, PoseStack stack, float partial) {
        Etat e = ETATS.get(player);
        if (e == null) return false;
        float k = doux(Mth.lerp(partial, e.kO, e.k)), s = secousse(e.monstre, partial);
        float face = Mth.lerp(partial, e.faceO, e.face);
        stack.mulPose(Axis.YP.rotationDegrees(180F - (e.monstre == null ? face : e.depart + Mth.wrapDegrees(face - e.depart) * k)));
        stack.mulPose(Axis.XP.rotation(Mth.lerp(partial, e.penteO, e.pente) * k));
        // Les pieds suivent la gueule, le reste du corps traîne derrière.
        stack.mulPose(Axis.YP.rotationDegrees(14F * s));
        stack.translate(0F, 0.135F * k, -1.5F * k);
        stack.mulPose(Axis.XP.rotationDegrees(90F * k));
        return true;
    }

    /** Appelé à la fin de HumanoidModel.setupAnim. */
    public static void pose(HumanoidModel<?> m, LivingEntity entity) {
        boolean sansTete = premiere && entity == Minecraft.getInstance().player;
        if (sansTete != (m.head.xScale == 0F)) taille(m.head, sansTete ? 0F : 1F);
        Etat e = entity instanceof Player p ? ETATS.get(p) : null;
        if (e == null) {
            if (m.hat.xScale == 0F) taille(m.hat, 1F);
            return;
        }
        float partial = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true);
        float k = doux(Mth.lerp(partial, e.kO, e.k)), t = entity.tickCount + partial;
        float w = t * 0.42F, g = Mth.sin(w), coup = e.monstre == null ? 0F : coup(e.monstre, partial);
        boolean droite = e.monstre != null && e.monstre.coupDroite;
        float cou = Mth.wrapDegrees(entity.getViewYRot(partial) - Mth.lerp(partial, e.faceO, e.face)) * Mth.DEG_TO_RAD;
        vers(m.head, k, 0.75F + 0.1F * g, Mth.clamp(cou, -0.9F, 0.9F), 0F);
        m.hat.copyFrom(m.head);
        vers(m.body, k, 0F, 0F, 0F);
        // Les bras cherchent à s'accrocher au sol, au-dessus de la tête.
        vers(m.rightArm, k, -2.75F + 0.4F * g, 0F, 0.35F + 0.15F * g);
        vers(m.leftArm, k, -2.75F - 0.4F * g, 0F, -0.35F + 0.15F * g);
        jambe(m.rightLeg, k, w, 0F, droite ? coup : 0F, 0.02F);
        jambe(m.leftLeg, k, w, 2F, droite ? 0F : coup, -0.02F);
    }

    private static void taille(ModelPart part, float s) {
        part.xScale = part.yScale = part.zScale = s;
    }

    private static void vers(ModelPart part, float k, float x, float y, float z) {
        part.xRot = Mth.lerp(k, part.xRot, x);
        part.yRot = Mth.lerp(k, part.yRot, y);
        part.zRot = Mth.lerp(k, part.zRot, z);
    }

    /** La cheville reste dans la gueule ; un coup de pied ramène le genou, puis repousse. */
    private static void jambe(ModelPart part, float k, float w, float decalage, float coup, float ecart) {
        vers(part, k, -0.24F - 0.75F * coup + 0.05F * Mth.sin(w * 2F + decalage), 0F, ecart);
        Genou.plier(part, k * (0.08F + 1.5F * coup));
    }

    /** À la première personne, Minecraft ne dessine pas le corps : ici on voit ses jambes dans la gueule, ou sous les rats. */
    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || event.getCamera().isDetached() || event.getCamera().getEntity() != p || (monstre(p) == null || !ETATS.containsKey(p)) && !(MareeClient.tenu() && MareeClient.couche(p, 1F) > 0.92F)) return;
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        Vec3 ici = p.getPosition(partial).subtract(event.getCamera().getPosition());
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        var rendu = mc.getEntityRenderDispatcher();
        premiere = true;
        try {
            rendu.render(p, ici.x, ici.y, ici.z, p.getViewYRot(partial), partial, event.getPoseStack(), buffers, rendu.getPackedLightCoords(p, partial));
        } finally {
            premiere = false;
        }
        buffers.endBatch();
    }

    // --- Vue --------------------------------------------------------------------------------------

    /** Appelé à la fin de Camera.setup : il relève la tête pour voir ce qui le tient. */
    public static @Nullable Vec3 oeil(Entity entity, boolean detached, Vec3 position, float partial) {
        if (detached || !(entity instanceof Player p) || entity != Minecraft.getInstance().player) return null;
        Etat e = ETATS.get(p);
        float k = e == null ? MareeClient.couche(p, partial) : doux(Mth.lerp(partial, e.kO, e.k));
        return k <= 0F ? null : position.add(0, 0.22 * k, 0);
    }

    @SubscribeEvent
    public static void onCamera(ViewportEvent.ComputeCameraAngles event) {
        LocalPlayer p = Minecraft.getInstance().player;
        Etat e = p == null || event.getCamera().getEntity() != p || event.getCamera().isDetached() ? null : ETATS.get(p);
        if (e == null || e.monstre == null) return;
        float partial = (float) event.getPartialTick(), t = p.tickCount + partial, s = secousse(e.monstre, partial);
        float k = doux(Mth.lerp(partial, e.kO, e.k)), coup = coup(e.monstre, partial);
        event.setYaw(event.getYaw() + 7F * s);
        event.setPitch(Mth.clamp(event.getPitch() + k * 0.9F * Mth.sin(t * 1.1F) - 2.5F * coup, -90F, 90F));
        event.setRoll(event.getRoll() + k * 2F * Mth.sin(t * 0.55F) + 7F * s);
    }

    @SubscribeEvent
    public static void onHand(RenderHandEvent event) {
        if (tenu()) event.setCanceled(true);
    }

    // --- Se débattre ------------------------------------------------------------------------------

    @SubscribeEvent
    public static void onKey(InputEvent.Key event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getAction() != InputConstants.PRESS || mc.screen != null || !tenu()) return;
        if (mc.options.keyLeft.matches(event.getKey(), event.getScanCode())) frapper(false);
        else if (mc.options.keyRight.matches(event.getKey(), event.getScanCode())) frapper(true);
    }

    private static void frapper(boolean droite) {
        if (dernier != null && dernier == droite) return;
        dernier = droite;
        PacketDistributor.sendToServer(new Traine.CoupPayload(droite));
    }

    /** Ni arme, ni objet, ni inventaire tant qu'il est tenu. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onMouse(InputEvent.MouseButton.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (tenu() && mc.screen == null) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onClick(InputEvent.InteractionKeyMappingTriggered event) {
        if (!tenu()) return;
        event.setSwingHand(false);
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onScreen(ScreenEvent.Opening event) {
        if (tenu() && event.getNewScreen() instanceof AbstractContainerScreen) event.setCanceled(true);
    }

    public static void couches(RegisterGuiLayersEvent event) {
        event.registerBelow(VanillaGuiLayers.CHAT, JAUGE, TraineClient::dessiner);
    }

    /** Pas de cœurs de « monture ». */
    @SubscribeEvent
    public static void onLayer(RenderGuiLayerEvent.Pre event) {
        if (event.getName().equals(VanillaGuiLayers.VEHICLE_HEALTH) && monstre(Minecraft.getInstance().player) != null) event.setCanceled(true);
    }

    /** Les deux touches de part et d'autre de l'effort ; celle à presser est claire. */
    private static void dessiner(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui) return;
        MareeClient.voile(g);
        if (!tenu()) return;
        Fossoyeur f = monstre(mc.player);
        float effort = f != null ? f.effort() : MareeClient.effort();
        Font font = mc.font;
        int w = 140, h = 9, x = (g.guiWidth() - w) / 2, y = Math.round(g.guiHeight() * 0.7F);
        Component titre = Ui.modernBig("Débats-toi !");
        g.drawString(font, titre, (g.guiWidth() - font.width(titre)) / 2, y - 19, 0xFFFFFFFF, true);
        Ui.smoothRound(g, x, y, w, h, 4, 0xB0101216);
        int plein = Math.round((w - 2) * effort);
        if (plein >= 5) Ui.smoothRound(g, x + 1, y + 1, plein, h - 2, 3, effort > 0.7F ? 0xFF6FD08A : 0xFFE8E8E8);
        boolean droite = dernier != null && !dernier;
        touche(g, font, mc.options.keyLeft, x - 6, y + h / 2, true, !droite);
        touche(g, font, mc.options.keyRight, x + w + 6, y + h / 2, false, droite);
    }

    private static void touche(GuiGraphics g, Font font, KeyMapping cle, int x, int cy, boolean gauche, boolean active) {
        Component nom = Ui.modernBold(cle.getTranslatedKeyMessage().getString().toUpperCase(java.util.Locale.ROOT));
        int w = Math.max(24, font.width(nom) + 14), h = 24, bas = active && System.currentTimeMillis() / 110 % 2 == 0 ? 2 : 0;
        if (gauche) x -= w;
        int y = cy - h / 2;
        Ui.smoothRound(g, x, y + 2, w, h, 5, active ? 0xFF8C8F96 : 0x90101216);
        Ui.smoothRound(g, x, y + bas, w, h - 1, 5, active ? 0xFFF2F2F2 : 0xB0303339);
        g.drawString(font, nom, x + (w - font.width(nom)) / 2, y + bas + 7, active ? 0xFF15171B : 0xFFB4B8BE, false);
    }
}
