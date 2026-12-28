package fr.pandoramc.carte.client;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import fr.pandoramc.PandoraMC;
import fr.pandoramc.carte.PackHarlan;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackSelectionConfig;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddPackFindersEvent;

/** Ajoute le pack de la carte par-dessus tous les autres tant que le joueur est sur un monde de Harlan. */
@EventBusSubscriber(modid = PandoraMC.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
final class PackHarlanClient {
    private static boolean actif;

    private PackHarlanClient() {}

    /** Vrai pendant qu'on est sur un monde de Harlan. */
    static boolean surHarlan() {
        return actif;
    }

    @SubscribeEvent
    static void trouver(AddPackFindersEvent event) {
        if (event.getPackType() != PackType.CLIENT_RESOURCES) return;
        PackHarlan.changer = PackHarlanClient::changer;
        Pack pack = Pack.readMetaAndCreate(
                new PackLocationInfo("mod/" + PandoraMC.MODID + ":harlan", Component.translatable("pandoramc.carte.titre"), PackSource.WORLD, Optional.empty()),
                new PathPackResources.PathResourcesSupplier(ModList.get().getModFileById(PandoraMC.MODID).getFile().findResource("resourcepacks", "harlan")),
                PackType.CLIENT_RESOURCES,
                new PackSelectionConfig(true, Pack.Position.TOP, true));
        event.addRepositorySource(packs -> {
            if (actif && pack != null) packs.accept(pack);
        });
    }

    /**
     * Recharge les textures seulement si ça change : en quittant la carte on garde le pack jusqu'au prochain monde, pour
     * revenir dessus sans attendre.
     */
    private static CompletableFuture<?> changer(boolean voulu) {
        if (actif == voulu) return CompletableFuture.completedFuture(null);
        actif = voulu;
        return Minecraft.getInstance().reloadResourcePacks().copy().orTimeout(2, TimeUnit.MINUTES);
    }
}
