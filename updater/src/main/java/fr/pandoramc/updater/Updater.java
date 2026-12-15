package fr.pandoramc.updater;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.Reader;
import java.lang.instrument.Instrumentation;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Met à jour le mod PandoraMC à chaque lancement du jeu.
 *
 * Le launcher démarre Java avec -javaagent:.../pandoramc-updater.jar : la méthode premain
 * s'exécute avant que NeoForge ne lise le dossier mods, donc le nouveau .jar est pris en
 * compte tout de suite, sans redémarrage.
 *
 * En cas de problème (pas d'internet, GitHub indisponible...), le jeu démarre normalement
 * avec la version déjà installée.
 */
public final class Updater {

    private static final String DEFAULT_REPO = "DVMToshy/_MC_Astra";
    private static final Pattern MOD_JAR = Pattern.compile("pandoramc-(\\d+(?:\\.\\d+)*)\\.jar", Pattern.CASE_INSENSITIVE);
    private static final Pattern TAG = Pattern.compile("\"tag_name\"\\s*:\\s*\"v?([0-9][0-9.]*)\"");
    private static final Pattern ASSET_URL = Pattern.compile("\"browser_download_url\"\\s*:\\s*\"([^\"]+)\"");

    private Updater() {
    }

    public static void premain(String args, Instrumentation inst) {
        run(args);
    }

    /** Permet aussi de lancer la vérification à la main : java -jar pandoramc-updater.jar [dossier mods]. */
    public static void main(String[] args) {
        run(args.length > 0 ? args[0] : null);
    }

    private static void run(String args) {
        try {
            Properties config = loadConfig();
            String modsPath = args != null && !args.trim().isEmpty() ? args.trim() : config.getProperty("modsDir");
            if (modsPath == null) {
                log("dossier mods inconnu (updater.properties manquant), rien à faire.");
                return;
            }
            update(new File(modsPath), config.getProperty("repo", DEFAULT_REPO));
        } catch (Throwable t) {
            log("mise à jour impossible, le jeu démarre avec la version actuelle (" + t + ")");
        }
    }

    /** updater.properties est écrit par l'installeur à côté de ce .jar. */
    private static Properties loadConfig() throws Exception {
        Properties p = new Properties();
        File self = new File(Updater.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        File file = new File(self.getParentFile(), "updater.properties");
        if (file.isFile()) {
            try (Reader r = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)) {
                p.load(r);
            }
        }
        return p;
    }

    /** Les mods tenus à jour. PandoraEdit (mode éditeur) est rangé dans le .jar de PandoraMC. */
    static final String[] MODS = {"pandoramc"};

    static void update(File modsDir, String repo) throws IOException {
        if (!modsDir.isDirectory() && !modsDir.mkdirs()) {
            throw new IOException("dossier introuvable : " + modsDir);
        }
        String json = httpGet("https://api.github.com/repos/" + repo + "/releases/latest");
        Matcher tag = TAG.matcher(json);
        if (!tag.find()) throw new IOException("version de la dernière Release introuvable");
        String latest = tag.group(1);
        // Ancienne copie à part de PandoraEdit : elle ferait doublon avec celle rangée dans PandoraMC.
        File[] edit = modsDir.listFiles((dir, name) -> jarPattern("pandoraedit").matcher(name).matches());
        if (edit != null) {
            for (File f : edit) Files.deleteIfExists(f.toPath());
        }
        for (String mod : MODS) {
            try {
                updateMod(modsDir, mod, latest, json);
            } catch (IOException e) {
                if (mod.equals("pandoramc")) throw e;
                log(mod + " : mise à jour impossible (" + e.getMessage() + ")");
            }
        }
    }

    private static Pattern jarPattern(String mod) {
        return Pattern.compile(Pattern.quote(mod) + "-(\\d+(?:\\.\\d+)*)\\.jar", Pattern.CASE_INSENSITIVE);
    }

    private static void updateMod(File modsDir, String mod, String latest, String json) throws IOException {
        Pattern jar = jarPattern(mod);
        String installed = installedVersion(modsDir, jar);
        if (installed != null && compare(installed, latest) >= 0) {
            log(mod + " " + installed + " est à jour.");
            return;
        }
        String wanted = mod + "-" + latest + ".jar";
        String url = null;
        Matcher m = ASSET_URL.matcher(json);
        while (m.find()) {
            if (m.group(1).endsWith("/" + wanted)) url = m.group(1);
        }
        if (url == null) throw new IOException(wanted + " absent de la Release v" + latest);

        log(mod + " : mise à jour " + (installed == null ? "(aucune version installée)" : installed) + " -> " + latest + "...");
        // Fichier temporaire en .part : NeoForge l'ignore si le téléchargement est interrompu.
        File tmp = new File(modsDir, wanted + ".part");
        download(url, tmp);
        if (!isJar(tmp)) {
            Files.deleteIfExists(tmp.toPath());
            throw new IOException("fichier téléchargé invalide");
        }
        File[] old = modsDir.listFiles((dir, name) -> jar.matcher(name).matches());
        if (old != null) {
            for (File f : old) Files.deleteIfExists(f.toPath());
        }
        Files.move(tmp.toPath(), new File(modsDir, wanted).toPath(), StandardCopyOption.REPLACE_EXISTING);
        log(mod + " " + latest + " installé.");
    }

    /** Plus haute version parmi les fichiers pandoramc-X.Y.Z.jar du dossier mods. */
    static String installedVersion(File modsDir) {
        return installedVersion(modsDir, MOD_JAR);
    }

    static String installedVersion(File modsDir, Pattern jar) {
        String best = null;
        String[] names = modsDir.list();
        if (names == null) return null;
        for (String n : names) {
            Matcher m = jar.matcher(n);
            if (m.matches() && (best == null || compare(m.group(1), best) > 0)) best = m.group(1);
        }
        return best;
    }

    static int compare(String a, String b) {
        String[] x = a.split("\\."), y = b.split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length ? Integer.parseInt(x[i]) : 0;
            int q = i < y.length ? Integer.parseInt(y[i]) : 0;
            if (p != q) return p < q ? -1 : 1;
        }
        return 0;
    }

    private static HttpURLConnection open(String url, int readTimeout) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestProperty("User-Agent", "PandoraMC-Updater");
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setConnectTimeout(5000);
        c.setReadTimeout(readTimeout);
        c.setInstanceFollowRedirects(true);
        return c;
    }

    private static String httpGet(String url) throws IOException {
        HttpURLConnection c = open(url, 10000);
        int code = c.getResponseCode();
        if (code != 200) throw new IOException("GitHub a répondu " + code);
        try (InputStream in = c.getInputStream()) {
            return new String(readAll(in), StandardCharsets.UTF_8);
        }
    }

    private static void download(String url, File target) throws IOException {
        // GitHub redirige vers un autre domaine (objects.githubusercontent.com) : on suit à la main
        // au cas où HttpURLConnection refuserait la redirection.
        for (int i = 0; i < 5; i++) {
            HttpURLConnection c = open(url, 30000);
            c.setRequestProperty("Accept", "application/octet-stream");
            int code = c.getResponseCode();
            if (code >= 300 && code < 400 && c.getHeaderField("Location") != null) {
                url = new URL(new URL(url), c.getHeaderField("Location")).toString();
                continue;
            }
            if (code != 200) throw new IOException("téléchargement refusé (" + code + ")");
            try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(target)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            return;
        }
        throw new IOException("trop de redirections");
    }

    private static boolean isJar(File f) throws IOException {
        if (f.length() < 100) return false;
        try (InputStream in = new FileInputStream(f)) {
            return in.read() == 'P' && in.read() == 'K';
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return out.toByteArray();
    }

    private static void log(String message) {
        System.out.println("[PandoraMC] " + message);
    }
}
