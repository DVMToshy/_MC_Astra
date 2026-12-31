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
 * Mods installés à côté de PandoraMC : les armes (TaCZ, Timeless and Classics Zero, et ses addons) le rendu réaliste (Sodium et Iris) et la vue au loin (Distant Horizons).
 *
 * L'installeur les copie déjà. Pour les joueurs installés avant, PandoraMC les télécharge
 * lui-même dans le dossier mods s'ils manquent : ils seront actifs au prochain lancement du jeu.
 * Mêmes fichiers que dans installer.properties (à changer aux deux endroits).
 */
public final class Tacz {
    /** Un mod externe : son identifiant, son fichier, son adresse et son empreinte SHA-1. */
    public record Extra(String modId, String file, String url, String sha1) {
    }

    public static final Extra[] MODS = {
            // TaCZ : les armes.
            new Extra("tacz", "tacz-neoforge-1.21.1-1.2.0-hotfix2.jar",
                    "https://cdn.modrinth.com/data/SzzJttH8/versions/ynVt8gti/tacz-neoforge-1.21.1-1.2.0-hotfix2.jar",
                    "8237c346cb4c4f5ef34e489d11fca1c4deae0753"),
            // TaCZ Magazines : les munitions passent par des chargeurs à remplir.
            new Extra("taczmagazines", "taczmagazines-neoforge-1.21.1-0.2.9-hotfix-Beta.jar",
                    "https://mediafilez.forgecdn.net/files/9484/635/taczmagazines-neoforge-1.21.1-0.2.9-hotfix-Beta.jar",
                    "a5425db4eccb51efb11bf8bf077364aef201f42e"),
            // Sodium puis Iris (qui a besoin de Sodium) : le rendu réaliste, voir rendu/client/RenduPack.
            new Extra("sodium", "sodium-neoforge-0.8.13+mc1.21.1.jar",
                    "https://cdn.modrinth.com/data/AANobbMI/versions/uMOpc5uV/sodium-neoforge-0.8.13%2Bmc1.21.1.jar",
                    "1757289be21ed18db5b0d90703fa3db1b2de5693"),
            new Extra("iris", "iris-neoforge-1.8.14-beta.1+mc1.21.1.jar",
                    "https://cdn.modrinth.com/data/YL57xq9U/versions/KduFYu4t/iris-neoforge-1.8.14-beta.1%2Bmc1.21.1.jar",
                    "1bd129cf7bce65d6b1c0543045f0620c98a0f885"),
            // Distant Horizons : le paysage au loin, dessiné en simplifié (voir rendu/VueLointaine). Aussi sur le serveur, qui l'envoie aux joueurs.
            new Extra("distanthorizons", "DistantHorizons-3.5.0-1.21.1-fabric-neoforge.jar",
                    "https://cdn.modrinth.com/data/uCdwusMi/versions/tEprc6zx/DistantHorizons-3.5.0-1.21.1-fabric-neoforge.jar",
                    "796018fcae060183766e11ae803f8064c722b9e3"),
    };

    /** true une fois un mod téléchargé pendant cette partie : il faut relancer le jeu. */
    public static volatile boolean justInstalled;

    private Tacz() {
    }

    /** TaCZ est-il chargé dans cette partie ? Sinon, ne jamais toucher à {@link TaczGuns}. */
    public static boolean loaded() {
        return ModList.get().isLoaded("tacz");
    }

    public static void ensureInstalled() {
        // Pas en développement (runClient/runServer) : seulement dans le vrai jeu.
        if (!FMLEnvironment.production) return;
        java.util.List<Extra> missing = new java.util.ArrayList<>();
        for (Extra m : MODS) {
            // Le rendu ne sert qu'à l'écran des joueurs, pas à un serveur.
            if (FMLEnvironment.dist.isDedicatedServer() && (m.modId().equals("sodium") || m.modId().equals("iris"))) continue;
            if (!ModList.get().isLoaded(m.modId())) missing.add(m);
        }
        if (missing.isEmpty()) return;
        Thread t = new Thread(() -> {
            for (Extra m : missing) {
                // Iris sans Sodium empêcherait le jeu de démarrer.
                if (!download(m) && m.modId().equals("sodium")) return;
            }
        }, "PandoraMC-TaCZ");
        t.setDaemon(true);
        t.start();
    }

    /** true si le fichier est là. */
    private static boolean download(Extra m) {
        File mods = FMLPaths.MODSDIR.get().toFile();
        File target = new File(mods, m.file());
        if (target.isFile()) return true; // déjà téléchargé, actif au prochain lancement
        File tmp = new File(mods, m.file() + ".part");
        try {
            PandoraMC.LOGGER.info("{} absent : téléchargement de {}...", m.modId(), m.file());
            HttpURLConnection c = (HttpURLConnection) URI.create(m.url()).toURL().openConnection();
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
            if (!HexFormat.of().formatHex(sha1.digest()).equals(m.sha1())) {
                throw new IOException("fichier abîmé (empreinte différente)");
            }
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            justInstalled = true;
            PandoraMC.LOGGER.info("{} installé : relance le jeu pour l'avoir.", m.modId());
            return true;
        } catch (Exception e) {
            tmp.delete();
            PandoraMC.LOGGER.warn("Téléchargement de {} impossible ({}).", m.modId(), e.toString());
            return false;
        }
    }
}
