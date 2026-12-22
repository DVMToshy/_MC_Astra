package fr.pandoramc.assise.client;

import java.util.HashMap;
import java.util.Map;

import com.mojang.math.Axis;

import fr.pandoramc.assise.Assise;
import fr.pandoramc.assise.Assises;
import net.minecraft.client.renderer.entity.NoopRenderer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;
import net.neoforged.neoforge.common.NeoForge;

/** Dessin d'un joueur assis (corps dans l'axe de la chaise) ou allongé (couché dans l'axe du lit). */
public final class AssiseClient {
    /** Des pieds aux yeux d'un joueur debout, en blocs. */
    private static final double YEUX = 1.55;
    /** Rotations d'origine, remises après le dessin (un joueur peut en contenir un autre : inventaire). */
    private static final Map<Player, float[]> AVANT = new HashMap<>();

    private AssiseClient() {}

    public static void register(IEventBus modBus) {
        modBus.addListener((EntityRenderersEvent.RegisterRenderers event) -> event.registerEntityRenderer(Assises.ASSISE.get(), NoopRenderer::new));
        NeoForge.EVENT_BUS.register(AssiseClient.class);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void avant(RenderPlayerEvent.Pre event) {
        Player p = event.getEntity();
        if (!(p.getVehicle() instanceof Assise assise)) return;
        AVANT.put(p, new float[] {p.yBodyRot, p.yBodyRotO, p.yHeadRot, p.yHeadRotO, p.getXRot(), p.xRotO});
        event.getPoseStack().pushPose();
        float yaw = assise.avant();
        if (!assise.allonge()) {
            p.yBodyRot = p.yBodyRotO = yaw;
            return;
        }
        // Le modèle couché part des pieds : on le recule pour que la tête soit sur l'oreiller. Le visage regarde le ciel.
        Vec3 pieds = Vec3.directionFromRotation(0, yaw).scale(-YEUX);
        event.getPoseStack().translate(pieds.x, 0, pieds.z);
        // Sans lit du jeu sous lui, un joueur couché est toujours dessiné tête à l'ouest : on tourne le tout.
        event.getPoseStack().mulPose(Axis.YP.rotationDegrees(90 - yaw));
        p.yBodyRot = p.yBodyRotO = p.yHeadRot = p.yHeadRotO = 0;
        p.setXRot(0);
        p.xRotO = 0;
    }

    @SubscribeEvent
    static void apres(RenderPlayerEvent.Post event) {
        Player p = event.getEntity();
        float[] r = AVANT.remove(p);
        if (r == null) return;
        event.getPoseStack().popPose();
        p.yBodyRot = r[0];
        p.yBodyRotO = r[1];
        p.yHeadRot = r[2];
        p.yHeadRotO = r[3];
        p.setXRot(r[4]);
        p.xRotO = r[5];
    }
}
