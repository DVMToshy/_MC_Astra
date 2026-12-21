package fr.pandoramc.armes;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.HexFormat;

import fr.pandoramc.PandoraMC;

import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.fml.loading.FMLPaths;

/**
 * Armes modernes : le mod TaCZ (Timeless and Classics Zero) est installé à côté de PandoraMC.
 *
 * L'installeur le copie déjà. Pour les joueurs installés avant, PandoraMC le télécharge
 * lui-même dans le dossier mods s'il manque : il sera actif au prochain lancement du jeu.
 * Même fichier que dans installer.properties (à changer aux deux endroits).
 */
public final class Tacz {
    public static final String MODID = "tacz";
    public static final String FILE = "tacz-neoforge-1.21.1-1.2.0-hotfix2.jar";
    public static final String URL = "https://cdn.modrinth.com/data/SzzJttH8/versions/ynVt8gti/" + FILE;
    public static final String SHA1 = "8237c346cb4c4f5ef34e489d11fca1c4deae0753";

    /** true une fois TaCZ téléchargé pendant cette partie : il faut relancer le jeu. */
    public static volatile boolean justInstalled;

    private Tacz() {
    }

    public static void ensureInstalled() {
        // Pas en développement (runClient/runServer) : seulement dans le vrai jeu.
        if (!FMLEnvironment.production || ModList.get().isLoaded(MODID)) return;
        Thread t = new Thread(Tacz::download, "PandoraMC-TaCZ");
        t.setDaemon(true);
        t.start();
    }

    private static void download() {
        File mods = FMLPaths.MODSDIR.get().toFile();
        File target = new File(mods, FILE);
        if (target.isFile()) return; // déjà téléchargé, actif au prochain lancement
        File tmp = new File(mods, FILE + ".part");
        try {
            PandoraMC.LOGGER.info("TaCZ absent : téléchargement de {}...", FILE);
            HttpURLConnection c = (HttpURLConnection) URI.create(URL).toURL().openConnection();
            c.setRequestProperty("User-Agent", "PandoraMC");
            c.setConnectTimeout(15000);
            c.setReadTimeout(60000);
            if (c.getResponseCode() != 200) throw new IOException("réponse " + c.getResponseCode());
            MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
            try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    sha1.update(buf, 0, n);
                }
            }
            if (!HexFormat.of().formatHex(sha1.digest()).equals(SHA1)) {
                throw new IOException("fichier abîmé (empreinte différente)");
            }
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            justInstalled = true;
            PandoraMC.LOGGER.info("TaCZ installé : relance le jeu pour avoir les armes.");
        } catch (Exception e) {
            tmp.delete();
            PandoraMC.LOGGER.warn("Téléchargement de TaCZ impossible ({}).", e.toString());
        }
    }
}
