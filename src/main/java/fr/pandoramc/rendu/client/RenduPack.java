package fr.pandoramc.rendu.client;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import fr.pandoramc.PandoraMC;
import net.irisshaders.iris.Iris;
import net.irisshaders.iris.api.v0.IrisApi;
import net.irisshaders.iris.config.IrisConfig;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;

/** Le rendu réaliste : rangé dans PandoraMC (dossier rendu_realiste), copié dans shaderpacks/PandoraMC où Iris le lit. */
public final class RenduPack {
    public static final String[] QUALITES = {"Léger", "Moyen", "Beau"};
    private static final String NOM = "PandoraMC";
    /** Mêmes valeurs que les profils de shaders.properties. */
    private static final List<String> OPTIONS = List.of(
            "shadowMapResolution=1024\nshadowDistance=64.0\nVOLUME_PAS=8\nNUAGES=false\n",
            "shadowMapResolution=2048\nshadowDistance=112.0\nVOLUME_PAS=12\nNUAGES=true\n",
            "shadowMapResolution=4096\nshadowDistance=128.0\nVOLUME_PAS=24\nNUAGES=true\n");

    private static boolean aRelire;

    private RenduPack() {}

    public static boolean disponible() {
        return ModList.get().isLoaded("iris");
    }

    /**
     * Au démarrage. Iris lit ses fichiers avant que les mods ne se chargent : si le rendu vient d'être posé ou mis à jour,
     * {@link #relire} le lui fait relire dès l'écran titre.
     */
    public static void installer() {
        // Sans Iris, ne rien poser : la première fois avec Iris doit rester la première, pour allumer le rendu d'office.
        if (!disponible()) return;
        Path pack = dossier();
        boolean premiere = !Files.isDirectory(pack);
        try {
            Path source = ModList.get().getModFileById(PandoraMC.MODID).getFile().findResource("rendu_realiste");
            Set<Path> gardes = new HashSet<>();
            try (Stream<Path> tout = Files.walk(source)) {
                for (Path p : tout.toList()) {
                    Path vers = pack.resolve(source.relativize(p).toString());
                    gardes.add(vers);
                    if (Files.isDirectory(p)) {
                        Files.createDirectories(vers);
                        continue;
                    }
                    byte[] neuf = Files.readAllBytes(p);
                    if (Files.exists(vers) && Arrays.equals(neuf, Files.readAllBytes(vers))) continue;
                    Files.write(vers, neuf);
                    aRelire = true;
                }
            }
            // fichiers d'une ancienne version
            try (Stream<Path> vieux = Files.walk(pack)) {
                for (Path p : vieux.sorted(Comparator.reverseOrder()).toList()) if (!gardes.contains(p)) Files.delete(p);
            }
            if (premiere) choisir();
        } catch (IOException | RuntimeException e) {
            PandoraMC.LOGGER.warn("PandoraMC : rendu réaliste non installé", e);
        }
    }

    /** Première fois : notre rendu est allumé d'office, sauf si le joueur en utilisait déjà un autre. */
    private static void choisir() throws IOException {
        IrisConfig config = Iris.getIrisConfig();
        if (config == null || config.getShaderPackName().isPresent()) return;
        config.setShaderPackName(NOM);
        config.setShadersEnabled(true);
        config.save();
    }

    static void relire() {
        if (!aRelire) return;
        aRelire = false;
        if (!disponible() || !actif()) return;
        try {
            Iris.reload();
        } catch (IOException e) {
            PandoraMC.LOGGER.warn("PandoraMC : rendu réaliste non relu", e);
        }
    }

    private static Path dossier() {
        return FMLPaths.GAMEDIR.get().resolve("shaderpacks").resolve(NOM);
    }

    private static Path options() {
        return dossier().resolveSibling(NOM + ".txt");
    }

    public static boolean actif() {
        return IrisApi.getInstance().getConfig().areShadersEnabled() && NOM.equals(Iris.getIrisConfig().getShaderPackName().orElse(""));
    }

    public static void activer(boolean oui) {
        if (oui) Iris.getIrisConfig().setShaderPackName(NOM);
        IrisApi.getInstance().getConfig().setShadersEnabledAndApply(oui);
    }

    public static int qualite() {
        try {
            int i = Files.exists(options()) ? OPTIONS.indexOf(lire()) : 1;
            return i < 0 ? 1 : i;
        } catch (IOException e) {
            return 1;
        }
    }

    /** Iris réécrit ce fichier à sa façon (date, ordre des lignes) : on ne garde que la taille des ombres pour reconnaître la qualité. */
    private static String lire() throws IOException {
        String texte = Files.readString(options());
        return OPTIONS.stream().filter(o -> texte.contains(o.substring(0, o.indexOf('\n')))).findFirst().orElse(OPTIONS.get(1));
    }

    public static void qualite(int q) {
        try {
            Files.writeString(options(), OPTIONS.get(q));
            Iris.reload();
        } catch (IOException e) {
            PandoraMC.LOGGER.warn("PandoraMC : qualité du rendu non changée", e);
        }
    }
}
