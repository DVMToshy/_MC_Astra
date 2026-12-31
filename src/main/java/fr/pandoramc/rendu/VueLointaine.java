package fr.pandoramc.rendu;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.fml.loading.FMLPaths;

/**
 * Voir loin sans ralentir : Distant Horizons dessine en simplifié ce qui dépasse la distance d'affichage du jeu.
 * Ici, ses réglages de départ. Ils sont posés une seule fois, et avant le chargement des mods (d'où le plugin de mixins, lancé très tôt) :
 * ensuite chacun règle ce qu'il veut (Ambiance › Mon écran, ou le menu de Distant Horizons).
 */
public final class VueLointaine implements IMixinConfigPlugin {
    /**
     * Le lointain vient seulement des morceaux du monde qui existent déjà (la carte de Harlan est complète) :
     * rien n'est fabriqué exprès, c'est ce qui coûterait cher au serveur. Pas de mise à jour automatique : Iris et notre rendu
     * sont vérifiés avec cette version-là. Ses avertissements, en anglais dans la discussion, restent dans le journal.
     */
    private static final String COMMUN = """
            _version = 6

            [client.advanced.autoUpdater]
            enableAutoUpdater = false

            [common.worldGenerator]
            generatorPlan = "CHUNKS_ONLY"
            chunkGeneratorMode = "PRE_EXISTING_ONLY"

            [common.logging.warning]
            showLowMemoryWarningOnStartup = false
            showGarbageCollectorWarning = false
            showPoolInsufficientMemoryWarning = false
            showHighVanillaRenderDistanceWarning = false
            showSlowWorldGenSettingWarnings = false
            """;
    private static final String JOUEUR = """

            [client.advanced.graphics.quality]
            lodChunkRenderDistanceRadius = 128
            """;
    /** Débits en Ko/s, distances en chunks. */
    private static final String SERVEUR = """

            [server]
            maxGenerationRequestDistance = 256
            maxSyncOnLoadRequestDistance = 256
            realTimeUpdateDistanceRadiusInChunks = 128
            playerBandwidthLimit = 300
            globalBandwidthLimit = 3000
            """;

    public static boolean disponible() {
        return ModList.get().isLoaded("distanthorizons");
    }

    @Override
    public void onLoad(String mixinPackage) {
        Path fichier = FMLPaths.CONFIGDIR.get().resolve("DistantHorizons.toml");
        if (Files.exists(fichier)) return;
        // Peu de fils, qui se reposent une partie du temps. Pas un seul chez un joueur : il attend souvent que l'image se dessine.
        boolean serveur = FMLEnvironment.dist.isDedicatedServer();
        int coeursDispo = Runtime.getRuntime().availableProcessors();
        int fils = Math.min(coeursDispo, serveur ? 2 : Math.max(2, coeursDispo / 4));
        String coeurs = "\n[common.multiThreading]\nnumberOfThreads = " + fils + "\nthreadRunTimeRatio = " + (serveur ? 0.5 : 0.75) + "\n";
        try {
            Files.createDirectories(fichier.getParent());
            Files.writeString(fichier, COMMUN + coeurs + JOUEUR + SERVEUR);
        } catch (IOException e) {
            System.err.println("PandoraMC : réglages de la vue au loin non posés (" + e + ")");
        }
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return true;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
