package fr.pandoramc.installer;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.Reader;
import java.io.Writer;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Properties;
import java.util.TimeZone;

/**
 * Logique d'installation, utilisée par la fenêtre et par le mode ligne de commande.
 *
 * Étapes :
 *  1. vérifier que le launcher Minecraft a déjà été lancé une fois ;
 *  2. télécharger et lancer l'installeur officiel de NeoForge (sans fenêtre) ;
 *  3. créer le dossier de jeu séparé .minecraft/pandoramc et y copier les mods ;
 *  4. installer la mise à jour automatique (agent Java lancé avant le jeu) ;
 *  5. ajouter (ou mettre à jour) le profil "PandoraMC" dans le launcher.
 */
public final class InstallerCore {

    /** Reçoit les messages de progression. */
    public interface Log {
        void info(String message);

        /**
         * Avancement global de l'installation.
         * @param percent de 0 à 100
         * @param stage   texte court affiché sous la barre
         */
        default void progress(int percent, String stage) {
        }
    }

    public static final String PROFILE_KEY = "pandoramc";
    public static final String PROFILE_NAME = "PandoraMC";
    public static final String GAME_DIR_NAME = "pandoramc";
    /** Version "PandoraMC" du launcher : NeoForge + la mise à jour automatique. */
    public static final String VERSION_ID = "pandoramc";
    /** Emplacement de l'agent de mise à jour, relatif au dossier libraries. */
    public static final String UPDATER_PATH = "fr/pandoramc/updater/pandoramc-updater.jar";
    /** Mémoire allouée au jeu par défaut. */
    public static final String JAVA_ARGS = "-Xmx4G -XX:+UseG1GC";

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private final Properties props = new Properties();

    public InstallerCore() throws IOException {
        try (InputStream in = InstallerCore.class.getResourceAsStream("/installer.properties")) {
            if (in == null) throw new IOException("installer.properties introuvable dans l'installeur");
            props.load(in);
        }
    }

    public String modVersion() { return props.getProperty("mod_version"); }
    public String minecraftVersion() { return props.getProperty("minecraft_version"); }
    public String neoVersion() { return props.getProperty("neo_version"); }
    /** Nom de la version NeoForge telle qu'elle apparaît dans .minecraft/versions. */
    public String neoVersionId() { return "neoforge-" + neoVersion(); }

    /** Dossier .minecraft par défaut selon le système. */
    public static File defaultMinecraftDir() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ENGLISH);
        String home = System.getProperty("user.home", ".");
        if (os.contains("win") && System.getenv("APPDATA") != null) {
            return new File(System.getenv("APPDATA"), ".minecraft");
        } else if (os.contains("mac")) {
            return new File(home, "Library/Application Support/minecraft");
        }
        return new File(home, ".minecraft");
    }

    public void install(File mcDir, boolean skipNeoForge, Log log) throws Exception {
        log.progress(0, "Vérification du dossier Minecraft...");
        log.info("Dossier Minecraft : " + mcDir.getAbsolutePath());
        File profiles = new File(mcDir, "launcher_profiles.json");
        if (!profiles.isFile()) {
            throw new IOException("Fichier launcher_profiles.json introuvable dans ce dossier.\n"
                    + "Lance le launcher Minecraft officiel une fois (et connecte-toi), puis relance l'installeur.");
        }

        if (skipNeoForge) {
            log.info("Installation de NeoForge ignorée (--skip-neoforge).");
        } else if (new File(mcDir, "versions/" + neoVersionId() + "/" + neoVersionId() + ".json").isFile()) {
            log.info("NeoForge " + neoVersion() + " est déjà installé.");
        } else {
            installNeoForge(mcDir, log);
        }

        log.progress(85, "Copie du mod PandoraMC...");
        File gameDir = new File(mcDir, GAME_DIR_NAME);
        File modsDir = new File(gameDir, "mods");
        if (!modsDir.isDirectory() && !modsDir.mkdirs()) {
            throw new IOException("Impossible de créer " + modsDir);
        }
        installMods(modsDir, log);

        log.progress(86, "Téléchargement des armes et du rendu...");
        for (String id : props.getProperty("extra_mods", "").split(",")) {
            if (!id.trim().isEmpty()) installExtra(modsDir, id.trim(), log);
        }

        log.progress(90, "Installation de la mise à jour automatique...");
        String versionId = installUpdater(mcDir, modsDir, log);

        log.progress(95, "Création du profil PandoraMC...");
        writeProfile(profiles, gameDir, versionId, log);
        log.progress(100, "Installation terminée !");
        log.info("");
        log.info("Installation terminée !");
        log.info("Ouvre le launcher Minecraft, choisis le profil \"" + PROFILE_NAME + "\" et clique sur Jouer.");
    }

    private void installNeoForge(File mcDir, Log log) throws Exception {
        String v = neoVersion();
        String url = "https://maven.neoforged.net/releases/net/neoforged/neoforge/" + v
                + "/neoforge-" + v + "-installer.jar";
        File tmp = File.createTempFile("neoforge-installer-", ".jar");
        tmp.deleteOnExit();
        log.info("Téléchargement de NeoForge " + v + "...");
        // Le téléchargement occupe la barre de 5 % à 30 %.
        try {
            downloadNeoForge(url, tmp, log);
        } catch (IOException e) {
            throw new IOException("Impossible de télécharger NeoForge. Vérifie ta connexion internet.\n(" + e.getMessage() + ")", e);
        }

        log.info("Installation de NeoForge (peut prendre quelques minutes)...");
        log.progress(30, "Installation de NeoForge...");
        String java = new File(System.getProperty("java.home"), "bin/java").getAbsolutePath();
        ProcessBuilder pb = new ProcessBuilder(java, "-jar", tmp.getAbsolutePath(),
                "--install-client", mcDir.getAbsolutePath());
        pb.redirectErrorStream(true);
        pb.directory(tmp.getParentFile());
        Process p = pb.start();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            int lines = 0;
            while ((line = r.readLine()) != null) {
                log.info("  [NeoForge] " + line);
                // On ne connaît pas le nombre total d'étapes de NeoForge : la barre avance
                // de 30 % vers 84 % en ralentissant, puis saute à la suite quand c'est fini.
                lines++;
                int pct = 30 + (int) (54 * (1 - Math.exp(-lines / 120.0)));
                log.progress(pct, "Installation de NeoForge...");
            }
        }
        int code = p.waitFor();
        if (code != 0) {
            throw new IOException("L'installeur NeoForge a échoué (code " + code + "). Regarde les lignes [NeoForge] ci-dessus.");
        }
        log.info("NeoForge installé.");
    }

    private static void downloadNeoForge(String url, File tmp, Log log) throws IOException {
        download(url, tmp, (done, total) -> {
            if (total > 0) {
                int pct = (int) (done * 100 / total);
                log.progress(5 + pct / 4, "Téléchargement de NeoForge... " + pct + " % ("
                        + (done / 1024 / 1024) + " / " + (total / 1024 / 1024) + " Mo)");
            } else {
                log.progress(15, "Téléchargement de NeoForge... " + (done / 1024 / 1024) + " Mo");
            }
        });
    }

    private void installMods(File modsDir, Log log) throws IOException {
        // PandoraEdit (mode éditeur) est maintenant rangé dans le .jar de PandoraMC : on retire l'ancienne copie à part.
        File[] edit = modsDir.listFiles((dir, file) -> file.toLowerCase(Locale.ENGLISH).startsWith("pandoraedit") && file.endsWith(".jar"));
        if (edit != null) {
            for (File f : edit) Files.delete(f.toPath());
        }
        installMod(modsDir, "pandoramc", log);
    }

    /** Mod externe (TaCZ et ses addons), téléchargé à l'installation (trop gros pour être rangé dans l'installeur). */
    private void installExtra(File modsDir, String id, Log log) throws Exception {
        String file = props.getProperty(id + "_file");
        String sha1 = props.getProperty(id + "_sha1");
        String prefix = props.getProperty(id + "_prefix", id + "-");
        File target = new File(modsDir, file);
        if (target.isFile() && sha1.equals(sha1(target))) {
            log.info(id + " est déjà installé.");
            return;
        }
        File tmp = new File(modsDir, file + ".part");
        log.info("Téléchargement de " + id + "...");
        try {
            download(props.getProperty(id + "_url"), tmp, (done, total) -> {
                String mo = (done / 1024 / 1024) + (total > 0 ? " / " + (total / 1024 / 1024) : "") + " Mo";
                log.progress(86, "Téléchargement des mods en plus (" + id + ")... " + mo);
            });
            if (!sha1.equals(sha1(tmp))) {
                throw new IOException("fichier abîmé, relance l'installeur");
            }
        } catch (IOException e) {
            Files.deleteIfExists(tmp.toPath());
            throw new IOException("Impossible de télécharger " + id + ". Vérifie ta connexion internet.\n(" + e.getMessage() + ")", e);
        }
        // Retire les autres versions de ce mod.
        File[] old = modsDir.listFiles((dir, name) -> name.toLowerCase(Locale.ENGLISH).startsWith(prefix) && name.endsWith(".jar"));
        if (old != null) {
            for (File f : old) Files.delete(f.toPath());
        }
        Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        log.info("Mod copié : " + target.getAbsolutePath());
    }

    private static String sha1(File f) throws Exception {
        java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-1");
        try (InputStream in = Files.newInputStream(f.toPath())) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private void installMod(File modsDir, String name, Log log) throws IOException {
        // Retire les anciennes versions de ce mod.
        File[] old = modsDir.listFiles((dir, file) -> file.toLowerCase(Locale.ENGLISH).startsWith(name) && file.endsWith(".jar"));
        if (old != null) {
            for (File f : old) {
                Files.delete(f.toPath());
            }
        }
        try (InputStream in = InstallerCore.class.getResourceAsStream("/mods/" + name + ".jar")) {
            if (in == null) throw new IOException("Le mod " + name + " n'est pas inclus dans cet installeur");
            File target = new File(modsDir, name + "-" + modVersion() + ".jar");
            Files.copy(in, target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            log.info("Mod copié : " + target.getAbsolutePath());
        }
    }

    /**
     * Copie l'agent de mise à jour dans .minecraft/libraries et crée la version "pandoramc" :
     * une copie de la version NeoForge avec en plus l'argument -javaagent. Chaque argument du
     * fichier de version est passé tel quel à Java, donc un chemin avec des espaces ne pose pas
     * de problème (contrairement aux "arguments JVM" du profil).
     *
     * @return l'identifiant de version à utiliser dans le profil
     */
    private String installUpdater(File mcDir, File modsDir, Log log) throws IOException {
        File neoJson = new File(mcDir, "versions/" + neoVersionId() + "/" + neoVersionId() + ".json");
        if (!neoJson.isFile()) {
            log.info("NeoForge introuvable : mise à jour automatique non installée.");
            return neoVersionId();
        }

        File agent = new File(mcDir, "libraries/" + UPDATER_PATH);
        if (!agent.getParentFile().isDirectory() && !agent.getParentFile().mkdirs()) {
            throw new IOException("Impossible de créer " + agent.getParentFile());
        }
        try (InputStream in = InstallerCore.class.getResourceAsStream("/updater/pandoramc-updater.jar")) {
            if (in == null) throw new IOException("La mise à jour automatique n'est pas incluse dans cet installeur");
            Files.copy(in, agent.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        Properties cfg = new Properties();
        cfg.setProperty("modsDir", modsDir.getAbsolutePath());
        cfg.setProperty("repo", props.getProperty("repo", "DVMToshy/_MC_Astra"));
        try (Writer w = new java.io.OutputStreamWriter(new FileOutputStream(new File(agent.getParentFile(), "updater.properties")), StandardCharsets.UTF_8)) {
            cfg.store(w, "PandoraMC : mise a jour automatique du mod");
        }

        JsonObject version;
        try (Reader r = new InputStreamReader(Files.newInputStream(neoJson.toPath()), StandardCharsets.UTF_8)) {
            version = JsonParser.parseReader(r).getAsJsonObject();
        }
        version.addProperty("id", VERSION_ID);
        JsonObject arguments = version.getAsJsonObject("arguments");
        if (arguments == null) {
            arguments = new JsonObject();
            version.add("arguments", arguments);
        }
        com.google.gson.JsonArray jvm = arguments.getAsJsonArray("jvm");
        if (jvm == null) {
            jvm = new com.google.gson.JsonArray();
            arguments.add("jvm", jvm);
        }
        jvm.add("-javaagent:${library_directory}/" + UPDATER_PATH);

        File dir = new File(mcDir, "versions/" + VERSION_ID);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Impossible de créer " + dir);
        try (Writer w = new java.io.OutputStreamWriter(Files.newOutputStream(new File(dir, VERSION_ID + ".json").toPath()), StandardCharsets.UTF_8)) {
            GSON.toJson(version, w);
        }
        log.info("Mise à jour automatique installée : le mod se mettra à jour à chaque lancement du jeu.");
        return VERSION_ID;
    }

    private void writeProfile(File profilesFile, File gameDir, String versionId, Log log) throws IOException {
        // Sauvegarde au cas où.
        Files.copy(profilesFile.toPath(), new File(profilesFile.getParentFile(), "launcher_profiles.json.pandoramc-backup").toPath(),
                StandardCopyOption.REPLACE_EXISTING);

        JsonObject root;
        try (Reader r = new InputStreamReader(Files.newInputStream(profilesFile.toPath()), StandardCharsets.UTF_8)) {
            root = JsonParser.parseReader(r).getAsJsonObject();
        }
        JsonObject profiles = root.getAsJsonObject("profiles");
        if (profiles == null) {
            profiles = new JsonObject();
            root.add("profiles", profiles);
        }
        JsonObject profile = profiles.getAsJsonObject(PROFILE_KEY);
        String now = isoNow();
        if (profile == null) {
            profile = new JsonObject();
            profile.addProperty("created", now);
            profile.addProperty("javaArgs", JAVA_ARGS);
            profiles.add(PROFILE_KEY, profile);
        }
        profile.addProperty("name", PROFILE_NAME);
        profile.addProperty("type", "custom");
        profile.addProperty("icon", "Enchanting_Table");
        profile.addProperty("lastVersionId", versionId);
        profile.addProperty("gameDir", gameDir.getAbsolutePath());
        // Le launcher sélectionne le profil utilisé le plus récemment.
        profile.addProperty("lastUsed", now);

        try (Writer w = new java.io.OutputStreamWriter(Files.newOutputStream(profilesFile.toPath()), StandardCharsets.UTF_8)) {
            GSON.toJson(root, w);
        }
        log.info("Profil \"" + PROFILE_NAME + "\" ajouté au launcher (dossier de jeu : " + gameDir.getAbsolutePath() + ").");
    }

    private static String isoNow() {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date());
    }

    private interface DownloadProgress {
        void update(long done, long total);
    }

    private static void download(String url, File target, DownloadProgress progress) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestProperty("User-Agent", "PandoraMC-Installer");
        c.setConnectTimeout(15000);
        c.setReadTimeout(60000);
        c.setInstanceFollowRedirects(true);
        int code = c.getResponseCode();
        if (code != 200) {
            throw new IOException("Téléchargement impossible (" + code + ") : " + url);
        }
        try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(target)) {
            long total = c.getContentLengthLong();
            long done = 0;
            long lastReport = 0;
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                done += n;
                if (done - lastReport > 64 * 1024) {
                    progress.update(done, total);
                    lastReport = done;
                }
            }
            progress.update(done, total);
        }
    }
}
