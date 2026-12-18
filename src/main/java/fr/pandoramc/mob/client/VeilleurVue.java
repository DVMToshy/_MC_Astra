package fr.pandoramc.mob.client;

import fr.pandoramc.mob.Veilleur;
import fr.pandoramc.mob.VeilleurPrise;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import org.jetbrains.annotations.Nullable;

/**
 * Morsure mortelle du Veilleur, vue par le joueur attrapé : il passe de force à la première personne,
 * et son regard suit le trajet prévu par l'animation (il voit le monstre le soulever et le mordre).
 * Rien n'est dessiné sur son écran : pas de sang, pas de voile.
 */
public final class VeilleurVue {
    /** Vrai tant que le joueur de cet écran est tenu par un Veilleur. */
    private static boolean held = false;
    /** La vue qu'il avait avant (première ou troisième personne), rendue quand il est lâché. */
    private static @Nullable CameraType before = null;
    /** Là où il regardait quand il a été attrapé : son regard glisse de là vers celui de l'animation. */
    private static float fromYaw, fromPitch;
    /** Lacet visé par l'animation, suivi sans saut de 360° d'une image à l'autre. */
    private static float aimYaw;
    /** Vrai juste après la prise : le lacet visé n'est pas encore connu. */
    private static boolean fresh = false;
    private static final float[] VIEW = new float[3];
    /** Durée du glissement du regard au début, en images d'animation. */
    private static final float BLEND = 9F;

    private VeilleurVue() {}

    private static @Nullable Veilleur holder(@Nullable Player player) {
        if (player == null || !player.isAlive()) return null;
        return player.getVehicle() instanceof Veilleur veilleur && veilleur.executing() ? veilleur : null;
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        Veilleur veilleur = holder(player);
        if (veilleur == null || player == null) {
            if (held) {
                held = false;
                if (before != null) mc.options.setCameraType(before);
                before = null;
            }
            return;
        }
        if (!held) {
            held = true;
            before = mc.options.getCameraType();
            fromYaw = player.getYRot();
            fromPitch = player.getXRot();
            fresh = true;
            // Minecraft affiche « Appuyez sur … pour descendre » : ici ça n'a pas de sens.
            mc.gui.setOverlayMessage(Component.empty(), false);
        }
        if (mc.options.getCameraType() != CameraType.FIRST_PERSON) mc.options.setCameraType(CameraType.FIRST_PERSON);
        // Son corps regarde au même endroit que sa caméra (pour ses mains à l'écran et pour les autres joueurs).
        view(veilleur, 1F, VIEW);
        player.setYRot(VIEW[0]);
        player.setXRot(VIEW[1]);
        player.setYHeadRot(VIEW[0]);
        player.setYBodyRot(VIEW[0]);
    }

    /** La caméra suit le trajet de l'animation, quoi que fasse la souris. */
    @SubscribeEvent
    public static void onCamera(ViewportEvent.ComputeCameraAngles event) {
        if (!held) return;
        Veilleur veilleur = holder(Minecraft.getInstance().player);
        if (veilleur == null) return;
        view(veilleur, (float) event.getPartialTick(), VIEW);
        event.setYaw(VIEW[0]);
        event.setPitch(VIEW[1]);
        event.setRoll(VIEW[2]);
    }

    /** Pas de cœurs de « monture » à l'écran pendant qu'il est tenu. */
    @SubscribeEvent
    public static void onGuiLayer(RenderGuiLayerEvent.Pre event) {
        if (held && event.getName().equals(VanillaGuiLayers.VEHICLE_HEALTH)) event.setCanceled(true);
    }

    /** Regard du joueur tenu à cet instant : lacet, tangage, roulis (en degrés). */
    private static void view(Veilleur veilleur, float partialTick, float[] out) {
        float[] track = VeilleurPrise.CAMERA;
        int last = VeilleurPrise.FRAMES - 1;
        float frame = Mth.clamp(veilleur.execFrame(partialTick), 0F, last);
        int a = (int) frame, b = Math.min(a + 1, last);
        float k = frame - a;
        float yaw = track[a * 3] + Mth.wrapDegrees(track[b * 3] - track[a * 3]) * k;
        float pitch = Mth.lerp(k, track[a * 3 + 1], track[b * 3 + 1]);
        float roll = track[a * 3 + 2] + Mth.wrapDegrees(track[b * 3 + 2] - track[a * 3 + 2]) * k;
        // Le lacet de l'animation est compté à partir de celui du monstre.
        yaw += Mth.rotLerp(partialTick, veilleur.yBodyRotO, veilleur.yBodyRot);
        // Au début, son regard glisse de là où il regardait jusqu'à celui de l'animation.
        float blend = Mth.clamp(frame / BLEND, 0F, 1F);
        blend = blend * blend * (3F - 2F * blend);
        // Le lacet visé reste au plus près du précédent : pas de tour complet quand l'angle passe de 180 à -180,
        // et le sens du glissement est choisi une fois pour toutes (le plus court) au moment de la prise.
        aimYaw = (fresh ? fromYaw : aimYaw) + Mth.wrapDegrees(yaw - (fresh ? fromYaw : aimYaw));
        fresh = false;
        out[0] = Mth.lerp(blend, fromYaw, aimYaw);
        out[1] = Mth.clamp(Mth.lerp(blend, fromPitch, pitch), -90F, 90F);
        out[2] = roll * blend;
    }
}
