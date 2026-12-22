package fr.pandoramc.blessures.client;

import fr.pandoramc.blessures.Blessures;
import fr.pandoramc.blessures.Impact;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.EntityHitResult;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Quand on frappe un joueur, dit au serveur l'endroit exact sous le viseur : notre écran connaît sa vraie position,
 * le sens de son corps et le balancement de ses bras et de ses jambes à cet instant.
 */
public final class ImpactClient {
    private ImpactClient() {}

    @SubscribeEvent
    public static void onClick(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        if (!event.isAttack() || mc.player == null || !(mc.hitResult instanceof EntityHitResult vise)
                || !(vise.getEntity() instanceof AbstractClientPlayer cible)) return;
        float partiel = mc.getTimer().getGameTimeDeltaPartialTick(true);
        Impact.Pose pose = Blessures.pose(cible, Mth.rotLerp(partiel, cible.yBodyRotO, cible.yBodyRot),
                Mth.rotLerp(partiel, cible.yHeadRotO, cible.yHeadRot), cible.getViewXRot(partiel),
                cible.getSkin().model() == PlayerSkin.Model.SLIM, cible.walkAnimation.position(partiel), cible.walkAnimation.speed(partiel));
        Impact.Point point = Impact.chercher(pose, mc.player.getEyePosition(partiel).subtract(cible.getPosition(partiel)).toVector3f(),
                mc.player.getViewVector(partiel).toVector3f());
        if (point != null) PacketDistributor.sendToServer(new Blessures.VisePayload(cible.getId(), point));
    }
}
