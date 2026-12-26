package fr.pandoramc.coma.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.coma.Coma;
import fr.pandoramc.mob.client.MortsClient;
import net.minecraft.ChatFormatting;
import net.minecraft.client.CameraType;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.CalculatePlayerTurnEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import org.jetbrains.annotations.Nullable;

/**
 * Le coma à l'écran. Pour tout le monde : le corps qui s'écroule, couché, puis qui se relève. Pour le joueur concerné : la
 * caméra monte au-dessus de son corps, l'écran est rouge avec le temps qui reste, et ses touches ne répondent plus
 * (sauf la discussion et le menu Échap).
 */
public final class ComaClient {
    private static final ResourceLocation COUCHE = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "coma");
    private static final ResourceLocation VOILE = ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "textures/gui/coma.png");
    /** Hauteur de la caméra au-dessus du corps, et temps qu'elle met à monter. */
    private static final double HAUTEUR = 6;
    private static final float MONTEE = 50F;
    private static final float FOV = 70F;

    /** Vue d'avant (première ou troisième personne), rendue une fois relevé. */
    private static @Nullable CameraType avant;

    public record Vue(Vec3 oeil, float yaw, float pitch) {}

    private ComaClient() {}

    private static Coma.@Nullable Vu vu(@Nullable Entity e) {
        return e instanceof Player ? Coma.CLIENT.get(e.getUUID()) : null;
    }

    /** Le coma du joueur de cet écran, ou null. */
    private static Coma.@Nullable Vu moi() {
        return vu(Minecraft.getInstance().player);
    }

    // --- Corps ------------------------------------------------------------------------------------

    /** Vrai si ce joueur est couché, ou en train de tomber ou de se relever. */
    public static boolean couche(LivingEntity e) {
        return vu(e) != null;
    }

    /** Remplace la rotation du corps ; faux si ce joueur est debout. */
    public static boolean placer(Player player, PoseStack stack, float partial) {
        Coma.Vu vu = vu(player);
        if (vu == null) return false;
        float duree = MortsClient.duree();
        float time = vu.leve < 0 ? vu.depuis + partial : duree * (1F - Mth.clamp((vu.leve + partial) / Coma.RELEVE, 0F, 1F));
        MortsClient.placer(player, vu.pose, time, vu.depuis > 20, stack);
        return true;
    }

    // --- Temps, touches et écrans -----------------------------------------------------------------

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onTick(ClientTickEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.isPaused()) return;
        for (var it = Coma.CLIENT.entrySet().iterator(); it.hasNext();) {
            var entree = it.next();
            Coma.Vu vu = entree.getValue();
            Player player = mc.level.getPlayerByUUID(entree.getKey());
            if (vu.leve < 0) {
                vu.depuis++;
                vu.reste = Math.max(0, vu.reste - 1);
            } else if (++vu.leve >= Coma.RELEVE) {
                it.remove();
                if (player != null) MortsClient.oublier(player);
            }
            if (player != null) player.setForcedPose(vu.leve < 0 ? Pose.SWIMMING : null);
        }
        LocalPlayer player = mc.player;
        if (moi() == null || player == null) {
            rendreVue();
            return;
        }
        if (avant == null) {
            avant = mc.options.getCameraType();
            if (mc.screen != null && !permis(mc.screen)) player.closeContainer();
        }
        // La caméra doit être hors du corps pour que le joueur se voie.
        if (mc.options.getCameraType() != CameraType.THIRD_PERSON_BACK) mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
        mc.options.hideGui = false;
        for (KeyMapping touche : mc.options.keyMappings) {
            if (touche == mc.options.keyChat || touche == mc.options.keyCommand || touche == mc.options.keyPlayerList) continue;
            while (touche.consumeClick()) { }
            touche.setDown(false);
        }
    }

    private static void rendreVue() {
        if (avant == null) return;
        Minecraft.getInstance().options.setCameraType(avant);
        avant = null;
    }

    private static boolean permis(Screen ecran) {
        return ecran instanceof PauseScreen || ecran instanceof ChatScreen || ecran instanceof DeathScreen || ecran instanceof ReceivingLevelScreen;
    }

    /** Seuls la discussion et le menu Échap (avec ses sous-menus) s'ouvrent. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onScreen(ScreenEvent.Opening event) {
        if (moi() == null) return;
        Screen nouveau = event.getNewScreen();
        if (nouveau instanceof AbstractContainerScreen || event.getCurrentScreen() == null && !permis(nouveau)) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onMouse(InputEvent.MouseButton.Pre event) {
        if (moi() != null && Minecraft.getInstance().screen == null) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onScroll(InputEvent.MouseScrollingEvent event) {
        if (moi() != null) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onTurn(CalculatePlayerTurnEvent event) {
        // Minecraft tourne la tête de (sensibilité × 0,6 + 0,2)³ : cette valeur donne zéro.
        if (moi() != null) event.setMouseSensitivity(-1 / 3D);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        Coma.CLIENT.clear();
        rendreVue();
    }

    // --- Caméra -----------------------------------------------------------------------------------

    /** De 0 (dans ses yeux) à 1 (en haut, tout rouge). */
    private static float force(Coma.Vu vu, float partial) {
        float k = Mth.clamp((vu.depuis + partial) / MONTEE, 0F, 1F);
        if (vu.leve >= 0) k = Math.min(k, 1F - Mth.clamp((vu.leve + partial) / Coma.RELEVE, 0F, 1F));
        return k * k * (3F - 2F * k);
    }

    /** Appelé à la fin de Camera.setup : au-dessus du corps, sous le plafond s'il y en a un, en tournant très lentement. */
    public static @Nullable Vue camera(Entity entity, Vec3 position, float yaw, float pitch, float partial) {
        Coma.Vu vu = vu(entity);
        if (vu == null || entity != Minecraft.getInstance().player) return null;
        Vec3 corps = entity.getPosition(partial).add(MortsClient.centre((LivingEntity) entity)).add(0, 0.4, 0);
        double haut = HAUTEUR;
        for (int i = 0; i < 5; i++) {
            Vec3 bas = i == 0 ? corps : corps.add(i < 3 ? (i * 2 - 3) * 0.25 : 0, 0, i < 3 ? 0 : (i * 2 - 7) * 0.25);
            HitResult plafond = entity.level().clip(new ClipContext(bas, bas.add(0, HAUTEUR + 0.3, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, entity));
            // Un coin de mur au ras du corps n'est pas un plafond.
            if (plafond.getType() != HitResult.Type.MISS && (i == 0 || plafond.getLocation().y - corps.y > 0.6)) {
                haut = Math.min(haut, plafond.getLocation().y - corps.y - 0.3);
            }
        }
        float k = force(vu, partial);
        Vec3 oeil = entity.getEyePosition(partial).lerp(corps.add(0, Math.max(0.3, haut), 0), k);
        // Sa tête est vers le haut de l'écran.
        float regard = entity.getViewYRot(partial), tour = Mth.wrapDegrees(vu.pose.y - regard) + (vu.depuis + partial) * 0.05F;
        return new Vue(oeil, regard + k * tour, Mth.lerp(k, entity.getViewXRot(partial), 90F));
    }

    /** Toujours le même cadrage : un joueur immobilisé verrait sinon l'image se resserrer. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onFov(ViewportEvent.ComputeFov event) {
        Coma.Vu vu = moi();
        if (vu != null && event.usedConfiguredFov()) event.setFOV(Mth.lerp(force(vu, (float) event.getPartialTick()), event.getFOV(), FOV));
    }

    /** Pas de cadre autour du bloc visé. */
    @SubscribeEvent
    public static void onHighlight(RenderHighlightEvent.Block event) {
        if (moi() != null) event.setCanceled(true);
    }

    // --- Écran rouge ------------------------------------------------------------------------------

    public static void couches(RegisterGuiLayersEvent event) {
        event.registerBelow(VanillaGuiLayers.CHAT, COUCHE, ComaClient::dessiner);
    }

    /** Vie, barre d'objets, soif… cachées ; la discussion reste. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLayer(RenderGuiLayerEvent.Pre event) {
        if (moi() == null) return;
        ResourceLocation nom = event.getName();
        if (!nom.equals(COUCHE) && !nom.equals(VanillaGuiLayers.CHAT) && !nom.equals(VanillaGuiLayers.TAB_LIST)
                && !nom.equals(VanillaGuiLayers.DEBUG_OVERLAY) && !nom.equals(VanillaGuiLayers.SUBTITLE_OVERLAY)) event.setCanceled(true);
    }

    private static void dessiner(GuiGraphics g, DeltaTracker delta) {
        Coma.Vu vu = moi();
        if (vu == null) return;
        float partial = delta.getGameTimeDeltaPartialTick(false), k = force(vu, partial);
        int w = g.guiWidth(), h = g.guiHeight();
        // Le rouge bat lentement, comme un cœur au ralenti.
        float bat = 0.92F + 0.08F * Mth.sin((vu.depuis + partial) * 0.1F);
        RenderSystem.enableBlend();
        g.setColor(1F, 1F, 1F, k * bat);
        g.blit(VOILE, 0, 0, w, h, 0F, 0F, 256, 256, 256, 256);
        g.setColor(1F, 1F, 1F, 1F);
        // Trop transparent, le texte serait dessiné opaque par Minecraft.
        int alpha = (int) (k * 255);
        if (alpha < 8 || vu.leve >= 0) return;
        int secondes = Mth.positiveCeilDiv(vu.reste, 20);
        texte(g, Component.literal("TU ES DANS LE COMA").withStyle(ChatFormatting.BOLD), w / 2F, h * 0.14F, w, 3F, 0xFFFFFF | alpha << 24);
        texte(g, Component.literal("Tu te relèves dans"), w / 2F, h * 0.74F, w, 1.25F, 0xF2B8B8 | alpha << 24);
        texte(g, Component.literal(String.format("%d:%02d", secondes / 60, secondes % 60)).withStyle(ChatFormatting.BOLD), w / 2F, h * 0.79F, w, 3.5F,
                0xFFFFFF | alpha << 24);
    }

    /** Texte centré, réduit s'il ne tient pas dans la largeur. */
    private static void texte(GuiGraphics g, Component texte, float x, float y, int w, float taille, int couleur) {
        var font = Minecraft.getInstance().font;
        int large = font.width(texte);
        float s = Math.min(taille, w * 0.9F / large);
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(s, s, 1F);
        g.pose().translate(-large / 2F, 0, 0);
        g.drawString(font, texte, 0, 0, couleur, true);
        g.pose().popPose();
    }
}
