package fr.pandoramc.mob.client;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.WeakHashMap;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import fr.pandoramc.articulation.client.Genou;
import fr.pandoramc.coma.Coma;
import fr.pandoramc.mob.RatMutant;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ComputeFovModifierEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Le joueur englouti par une marée de rats ({@link fr.pandoramc.mob.Maree}). Pour tout le monde : il plie sous le poids
 * et bat des bras. Pour lui : la vue tremble, et il se dégage avec les mêmes touches que face au Fossoyeur.
 */
public final class MareeClient {
    private static final class Etat {
        /** De 0 (libre) à 1 (recouvert). */
        float k, kO, effort;
        boolean tenu;
    }

    private static final Map<Player, Etat> ETATS = new WeakHashMap<>();

    private MareeClient() {}

    private static @Nullable Etat etat(@Nullable Entity e) {
        return e instanceof Player p ? ETATS.get(p) : null;
    }

    /** Suis-je sous les rats ? */
    static boolean tenu() {
        Etat e = etat(Minecraft.getInstance().player);
        return e != null && e.tenu;
    }

    static float effort() {
        Etat e = etat(Minecraft.getInstance().player);
        return e == null ? 0F : e.effort;
    }

    private static float force(Etat e, float partial) {
        float k = Mth.lerp(partial, e.kO, e.k);
        return k * k * (3F - 2F * k);
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            ETATS.clear();
            return;
        }
        if (mc.isPaused()) return;
        Map<Player, Float> pris = new HashMap<>();
        for (Entity e : mc.level.entitiesForRendering())
            if (e instanceof RatMutant r && r.isAlive() && r.proie() >= 0 && mc.level.getEntity(r.proie()) instanceof Player p && !Coma.actif(p))
                pris.merge(p, r.effort(), Math::max);
        pris.forEach((p, effort) -> {
            Etat e = ETATS.computeIfAbsent(p, q -> new Etat());
            if (!e.tenu && p == mc.player) TraineClient.commencer(mc);
            e.tenu = true;
            e.effort = effort;
        });
        for (Iterator<Map.Entry<Player, Etat>> it = ETATS.entrySet().iterator(); it.hasNext();) {
            var entree = it.next();
            Etat e = entree.getValue();
            e.tenu = pris.containsKey(entree.getKey());
            e.kO = e.k;
            e.k = Mth.approach(e.k, e.tenu ? 1F : 0F, 0.125F);
            if (!e.tenu && e.kO <= 0F || entree.getKey().isRemoved()) it.remove();
        }
    }

    /** Il vacille et s'affaisse ; faux si ce joueur n'est pas englouti. */
    public static boolean placer(Player player, PoseStack stack, float yBodyRot, float partial) {
        Etat e = ETATS.get(player);
        if (e == null) return false;
        float k = force(e, partial), t = player.tickCount + partial;
        stack.translate(0F, -0.13F * k, 0F);
        stack.mulPose(Axis.YP.rotationDegrees(180F - yBodyRot + 9F * k * Mth.sin(t * 0.23F)));
        stack.mulPose(Axis.XP.rotationDegrees(k * (-4F + 5F * Mth.sin(t * 0.31F))));
        stack.mulPose(Axis.ZP.rotationDegrees(k * 6F * Mth.sin(t * 0.19F + 1F)));
        return true;
    }

    /** Appelé à la fin de HumanoidModel.setupAnim. */
    public static void pose(HumanoidModel<?> m, LivingEntity entity) {
        Etat e = etat(entity);
        if (e == null) return;
        float partial = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true), k = force(e, partial), t = entity.tickCount + partial;
        // Les bras battent au-dessus du tas.
        vers(m.rightArm, k, -2.5F + 0.45F * Mth.sin(t * 0.47F), 0F, -0.25F + 0.3F * Mth.sin(t * 0.36F));
        vers(m.leftArm, k, -2.5F + 0.45F * Mth.sin(t * 0.43F + 2F), 0F, 0.25F + 0.3F * Mth.sin(t * 0.39F + 1F));
        vers(m.head, k, -0.35F + 0.15F * Mth.sin(t * 0.33F), 0.4F * Mth.sin(t * 0.21F), 0F);
        m.hat.copyFrom(m.head);
        vers(m.rightLeg, k, -0.6F, 0F, 0.06F);
        vers(m.leftLeg, k, -0.5F, 0F, -0.06F);
        Genou.plier(m.rightLeg, 1.15F * k);
        Genou.plier(m.leftLeg, 1.0F * k);
    }

    private static void vers(ModelPart part, float k, float x, float y, float z) {
        part.xRot = Mth.lerp(k, part.xRot, x);
        part.yRot = Mth.lerp(k, part.yRot, y);
        part.zRot = Mth.lerp(k, part.zRot, z);
    }

    @SubscribeEvent
    public static void onCamera(ViewportEvent.ComputeCameraAngles event) {
        LocalPlayer p = Minecraft.getInstance().player;
        Etat e = event.getCamera().getEntity() != p || event.getCamera().isDetached() ? null : etat(p);
        if (e == null) return;
        float partial = (float) event.getPartialTick(), t = p.tickCount + partial, k = force(e, partial);
        event.setYaw(event.getYaw() + 1.6F * k * Mth.sin(t * 0.61F));
        event.setPitch(Mth.clamp(event.getPitch() + 1.4F * k * Mth.sin(t * 0.83F), -90F, 90F));
        event.setRoll(event.getRoll() + 4F * k * Mth.sin(t * 0.37F));
    }

    /** Cloué sur place, sa vitesse est nulle : sans ceci, l'image zoomerait. */
    @SubscribeEvent
    public static void onFov(ComputeFovModifierEvent event) {
        if (etat(event.getPlayer()) != null) event.setNewFovModifier(1F);
    }

    /** Bords rouge sombre qui battent tant qu'il est dessous. */
    static void voile(GuiGraphics g) {
        Etat e = etat(Minecraft.getInstance().player);
        if (e == null || !Minecraft.getInstance().options.getCameraType().isFirstPerson()) return;
        float t = Minecraft.getInstance().player.tickCount + Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true);
        int w = g.guiWidth(), h = g.guiHeight(), bord = h / 4;
        int c = (int) (e.k * (120F + 35F * Mth.sin(t * 0.3F))) << 24 | 0x2A0505, rien = 0x002A0505;
        g.fillGradient(0, 0, w, bord, c, rien);
        g.fillGradient(0, h - bord, w, h, rien, c);
        // Les côtés : le même dégradé, tourné d'un quart de tour.
        for (int cote = 0; cote < 2; cote++) {
            g.pose().pushPose();
            g.pose().translate(cote == 0 ? 0 : w, cote == 0 ? h : 0, 0);
            g.pose().mulPose(Axis.ZP.rotationDegrees(cote == 0 ? -90 : 90));
            g.fillGradient(0, 0, h, bord, c, rien);
            g.pose().popPose();
        }
    }
}
