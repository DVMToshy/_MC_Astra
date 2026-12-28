package fr.pandoramc.carte;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

import fr.pandoramc.PandoraMC;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.flat.FlatLayerInfo;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import net.minecraft.world.level.storage.PrimaryLevelData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.event.level.LevelEvent;

/**
 * La carte du comté de Harlan (12 000 × 12 000 blocs), proposée comme type de monde. Elle est trop lourde pour le .jar du
 * mod, qui est retéléchargé à chaque version : elle a sa propre page de téléchargement sur GitHub, et chaque joueur ne la
 * télécharge qu'une fois. Pour en publier une nouvelle : changer NOM, TAILLE et SHA256.
 */
public final class Carte {
    private static final String NOM = "harlan-1";
    private static final String ADRESSE = "https://github.com/DVMToshy/_MC_Astra/releases/download/carte-" + NOM + "/" + NOM + ".carte";
    private static final long TAILLE = 415157500L;
    private static final String SHA256 = "14ef4f3faa638b09bdecf316ee4b0ccfe155f8ea39cfe638a79d5ef55f77d5b9";
    /** Place prise par un monde une fois la carte installée. */
    private static final long TAILLE_MONDE = 2_500_000_000L;
    private static final double BORDURE = 12_000;
    private static final BlockPos DEPART = new BlockPos(0, 70, 0);

    /** Le type de monde (data/pandoramc/worldgen/world_preset/harlan.json). */
    public static final ResourceKey<WorldPreset> TYPE = ResourceKey.create(Registries.WORLD_PRESET, ResourceLocation.fromNamespaceAndPath(PandoraMC.MODID, "harlan"));

    private Carte() {}

    /** Ce qui se passe pendant l'installation, pour l'écran d'attente. */
    public interface Suivi extends BooleanSupplier {
        /** Avancement de 0 à 1 ; {@code fait} et {@code total} en octets pendant le téléchargement, 0 sinon. */
        void avance(Etape etape, float part, long fait, long total);

        /** Vrai quand le joueur a annulé. */
        @Override
        boolean getAsBoolean();
    }

    public enum Etape { TELECHARGEMENT, VERIFICATION, INSTALLATION }

    /** Il n'y a pas assez de place sur le disque ; {@code manque} en octets. */
    public static final class PlaceInsuffisante extends IOException {
        public final long manque;

        PlaceInsuffisante(long manque) {
            super("Il manque " + manque + " octets sur le disque");
            this.manque = manque;
        }
    }

    private static Path dossier() {
        return FMLPaths.GAMEDIR.get().resolve("cartes");
    }

    private static Path fichier() {
        return dossier().resolve(NOM + ".carte");
    }

    /** Vrai si le sol de ce monde est celui prévu autour de la carte : c'est ce qui la reconnaît, même pour un monde recréé. */
    public static boolean estHarlan(ChunkGenerator generateur) {
        if (!(generateur instanceof FlatLevelSource plat)) return false;
        List<FlatLayerInfo> couches = plat.settings().getLayersInfo();
        Block[] blocs = { Blocks.BEDROCK, Blocks.DEEPSLATE, Blocks.DIRT, Blocks.GRASS_BLOCK };
        int[] hauteurs = { 1, 120, 12, 1 };
        if (couches.size() != blocs.length) return false;
        for (int i = 0; i < blocs.length; i++) {
            if (!couches.get(i).getBlockState().is(blocs[i]) || couches.get(i).getHeight() != hauteurs[i]) return false;
        }
        return true;
    }

    /**
     * Télécharge la carte si besoin, puis l'installe dans le dossier d'un nouveau monde. À appeler hors du fil du jeu.
     * {@code pack} : le joueur a le pack de textures pour lequel la carte a été construite ; sinon, les blocs qui n'ont
     * la bonne allure qu'avec lui (l'or y est de la brique, la laine du bitume…) sont remplacés.
     */
    public static void installer(Path monde, boolean pack, Suivi suivi) throws IOException, InterruptedException {
        Files.createDirectories(dossier());
        Path enCours = dossier().resolve("en-cours");
        effacer(enCours);   // reste d'une installation interrompue
        long reste = Files.exists(fichier()) ? 0 : TAILLE - taille(partiel());
        long manque = reste + TAILLE_MONDE - Files.getFileStore(dossier()).getUsableSpace();
        if (manque > 0) throw new PlaceInsuffisante(manque);
        telecharger(suivi);
        try {
            Files.createDirectories(enCours);
            extraire(enCours, pack ? Map.of() : sansPack(), suivi);
            Files.createDirectories(monde);
            Path region = monde.resolve("region");
            if (Files.exists(region)) throw new IOException("Ce monde existe déjà : " + monde);
            Files.move(enCours, region);
        } finally {
            effacer(enCours);
        }
    }

    // --- Téléchargement ------------------------------------------------------------------------

    private static Path partiel() {
        return dossier().resolve(NOM + ".carte.partiel");
    }

    private static long taille(Path p) throws IOException {
        return Files.exists(p) ? Files.size(p) : 0;
    }

    /** Reprend là où un téléchargement précédent s'est arrêté. */
    private static void telecharger(Suivi suivi) throws IOException {
        if (taille(fichier()) == TAILLE) return;
        Path partiel = partiel();
        long fait = taille(partiel);
        if (fait > TAILLE) {
            Files.delete(partiel);
            fait = 0;
        }
        if (fait < TAILLE) {
            HttpURLConnection c = (HttpURLConnection) URI.create(ADRESSE).toURL().openConnection();
            c.setConnectTimeout(15_000);
            c.setReadTimeout(30_000);
            c.setRequestProperty("User-Agent", "PandoraMC");
            if (fait > 0) c.setRequestProperty("Range", "bytes=" + fait + "-");
            try {
                int code = c.getResponseCode();
                if (code != 200 && code != 206) throw new IOException("Réponse " + code + " de " + ADRESSE);
                if (code == 200) fait = 0;   // le serveur renvoie tout depuis le début
                try (InputStream in = c.getInputStream();
                        OutputStream out = Files.newOutputStream(partiel, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                                fait > 0 ? StandardOpenOption.APPEND : StandardOpenOption.TRUNCATE_EXISTING)) {
                    byte[] b = new byte[1 << 16];
                    for (int lu; (lu = in.read(b)) > 0; ) {
                        if (suivi.getAsBoolean()) throw new CancellationException();
                        out.write(b, 0, lu);
                        fait += lu;
                        suivi.avance(Etape.TELECHARGEMENT, (float) fait / TAILLE, fait, TAILLE);
                    }
                }
            } finally {
                c.disconnect();
            }
            if (fait < TAILLE) throw new IOException("Téléchargement coupé à " + fait + " octets sur " + TAILLE);
        }
        if (!SHA256.equals(empreinte(partiel, suivi))) {
            Files.delete(partiel);
            throw new IOException("Le fichier téléchargé est abîmé");
        }
        Files.move(partiel, fichier(), StandardCopyOption.REPLACE_EXISTING);
        oublierAnciennes();
    }

    private static String empreinte(Path p, Suivi suivi) throws IOException {
        MessageDigest sha;
        try {
            sha = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        try (InputStream in = new DigestInputStream(Files.newInputStream(p), sha)) {
            byte[] b = new byte[1 << 16];
            long fait = 0;
            for (int lu; (lu = in.read(b)) > 0; ) {
                if (suivi.getAsBoolean()) throw new CancellationException();
                fait += lu;
                suivi.avance(Etape.VERIFICATION, (float) fait / TAILLE, 0, 0);
            }
        }
        return HexFormat.of().formatHex(sha.digest());
    }

    /** Une nouvelle carte remplace les précédentes, qui ne servent plus à rien. */
    private static void oublierAnciennes() throws IOException {
        try (Stream<Path> s = Files.list(dossier())) {
            for (Path p : s.toList()) {
                String nom = p.getFileName().toString();
                if ((nom.endsWith(".carte") || nom.endsWith(".partiel")) && !p.equals(fichier())) Files.delete(p);
            }
        }
    }

    // --- Installation --------------------------------------------------------------------------

    /** Bloc du pack → bloc qui lui ressemble avec les textures de Minecraft. */
    private static Map<String, String> sansPack() throws IOException {
        Map<String, String> m = new HashMap<>();
        try (InputStream in = Carte.class.getResourceAsStream("/data/pandoramc/carte/sans_pack.json")) {
            GsonHelper.parse(new InputStreamReader(in, StandardCharsets.UTF_8)).asMap().forEach((bloc, par) -> m.put(bloc, par.getAsString()));
        }
        return m;
    }

    private static void extraire(Path vers, Map<String, String> remplace, Suivi suivi) throws IOException, InterruptedException {
        // une région demande environ 60 Mo de mémoire : on n'en fait pas trop à la fois
        int fils = Math.clamp(Runtime.getRuntime().availableProcessors() - 1, 1, 4);
        ExecutorService equipe = Executors.newFixedThreadPool(fils, r -> {
            Thread t = new Thread(r, "PandoraMC carte");
            t.setDaemon(true);
            return t;
        });
        try (Paquet paquet = new Paquet(fichier(), remplace)) {
            List<Future<?>> travaux = new ArrayList<>();
            for (Paquet.Region r : paquet.regions) {
                travaux.add(equipe.submit(() -> {
                    paquet.ecrire(r, vers);
                    return null;
                }));
            }
            try {
                for (int i = 0; i < travaux.size(); i++) {
                    if (suivi.getAsBoolean()) throw new CancellationException();
                    travaux.get(i).get();
                    suivi.avance(Etape.INSTALLATION, (i + 1F) / travaux.size(), 0, 0);
                }
            } catch (ExecutionException e) {
                throw new IOException("Installation de la carte impossible", e.getCause());
            } finally {
                // rien ne doit plus écrire dans le dossier quand on en sort
                travaux.forEach(t -> t.cancel(false));
                equipe.shutdown();
                equipe.awaitTermination(1, TimeUnit.MINUTES);
            }
        }
    }

    private static void effacer(Path dossier) throws IOException {
        if (!Files.isDirectory(dossier)) return;
        try (Stream<Path> s = Files.list(dossier)) {
            for (Path p : s.toList()) Files.delete(p);
        }
        Files.delete(dossier);
    }

    // --- Le monde ------------------------------------------------------------------------------

    /** Règle le point de départ et la bordure d'un monde tout neuf. */
    @EventBusSubscriber(modid = PandoraMC.MODID)
    static final class NouveauMonde {
        private NouveauMonde() {}

        @SubscribeEvent
        static void depart(LevelEvent.CreateSpawnPosition event) {
            if (!(event.getLevel() instanceof ServerLevel monde) || monde.dimension() != Level.OVERWORLD) return;
            if (!estHarlan(monde.getChunkSource().getGenerator())) return;
            event.getSettings().setSpawn(DEPART, 0);
            GameRules regles = monde.getGameRules();
            regles.getRule(GameRules.RULE_SPAWN_RADIUS).set(0, monde.getServer());   // sinon on peut arriver sur un toit
            regles.getRule(GameRules.RULE_DO_VINES_SPREAD).set(false, monde.getServer());
            if (event.getSettings() instanceof PrimaryLevelData donnees) {
                WorldBorder bordure = new WorldBorder();
                bordure.setSize(BORDURE);
                donnees.setWorldBorder(bordure.createSettings());
            }
            event.setCanceled(true);
        }
    }
}
