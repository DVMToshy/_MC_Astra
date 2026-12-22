package fr.pandoramc.tente.client;

import fr.pandoramc.content.GiantPartBlock;
import fr.pandoramc.tente.TenteBlockEntity;
import fr.pandoramc.tente.Tentes;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Clics dans les tentes. Les meubles installés ne sont pas des blocs : on cherche nous-mêmes celui que le joueur vise.
 * Maj + clic droit (sur la toile, sur un meuble, ou main vide à l'intérieur) : écran d'aménagement.
 */
public final class TenteClient {
    private TenteClient() {}

    @SubscribeEvent
    static void clic(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        if (!event.isUseItem() || event.getHand() != InteractionHand.MAIN_HAND || mc.player == null || mc.level == null
                || mc.screen != null || mc.player.isSpectator() || mc.player.isPassenger()) return;
        boolean maj = mc.player.isShiftKeyDown();
        Vec3 oeil = mc.player.getEyePosition();
        double portee = mc.player.blockInteractionRange();
        HitResult vise = mc.hitResult;
        // Un joueur ou un animal devant le meuble passe d'abord.
        if (vise != null && vise.getType() == HitResult.Type.ENTITY) return;
        BlockPos toile = null;
        if (vise instanceof BlockHitResult bloc && vise.getType() == HitResult.Type.BLOCK) {
            portee = Math.min(portee, vise.getLocation().distanceTo(oeil) + 0.05);
            BlockState etat = mc.level.getBlockState(bloc.getBlockPos());
            toile = etat.getBlock() instanceof GiantPartBlock ? GiantPartBlock.main(etat, bloc.getBlockPos()) : bloc.getBlockPos();
            // Tente posée avant l'aménagement : elle n'a pas encore de contenu, le demander le crée.
            mc.level.getBlockEntity(toile);
        }
        Vec3 bout = oeil.add(mc.player.getViewVector(1F).scale(portee));

        TenteBlockEntity choisie = null;
        int emplacement = -1;
        double mieux = Double.MAX_VALUE;
        for (int cx = -1; cx <= 1; cx++) {
            for (int cz = -1; cz <= 1; cz++) {
                LevelChunk chunk = mc.level.getChunkSource().getChunkNow((mc.player.getBlockX() >> 4) + cx, (mc.player.getBlockZ() >> 4) + cz);
                if (chunk == null) continue;
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (!(be instanceof TenteBlockEntity tente) || mc.player.distanceToSqr(Vec3.atCenterOf(be.getBlockPos())) > 60) continue;
                    if (maj && (be.getBlockPos().equals(toile) || mc.player.getMainHandItem().isEmpty() && dedans(tente, oeil))) {
                        ouvrir(event, tente, -1);
                        return;
                    }
                    for (int i = 0; i < tente.emplacements().size(); i++) {
                        if (tente.objet(i).isEmpty() || !maj && !Tentes.utilisable(tente.objet(i))) continue;
                        AABB zone = tente.zone(i);
                        double d = zone.contains(oeil) ? 0 : zone.clip(oeil, bout).map(p -> p.distanceToSqr(oeil)).orElse(Double.MAX_VALUE);
                        if (d < mieux) {
                            mieux = d;
                            choisie = tente;
                            emplacement = i;
                        }
                    }
                }
            }
        }
        if (choisie == null) return;
        if (maj) {
            ouvrir(event, choisie, emplacement);
            return;
        }
        event.setCanceled(true);
        event.setSwingHand(true);
        PacketDistributor.sendToServer(new Tentes.Utiliser(choisie.getBlockPos(), emplacement));
    }

    private static void ouvrir(InputEvent.InteractionKeyMappingTriggered event, TenteBlockEntity tente, int emplacement) {
        event.setCanceled(true);
        event.setSwingHand(false);
        Minecraft.getInstance().setScreen(new TenteScreen(tente.getBlockPos(), Math.max(0, emplacement)));
    }

    /** Le joueur est sous la toile (l'intérieur fait environ 4 blocs sur 3). */
    private static boolean dedans(TenteBlockEntity tente, Vec3 oeil) {
        return new AABB(tente.monde(-22, 0, -14), tente.monde(38, 40, 38)).contains(oeil);
    }
}
