package fr.pandoramc.sync;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import fr.pandoramc.Config;
import fr.pandoramc.PandoraMC;
import fr.pandoramc.station.MerchantNpc;
import fr.pandoramc.station.RecipeHost;
import fr.pandoramc.station.StationConfig;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Synchronise les stations et PNJ marchands avec la plateforme, en passant par GitHub :
 * chaque station/PNJ est un fichier game-data/&lt;id&gt;.json sur une branche dédiée.
 * <ul>
 *   <li>Création ou modification en jeu → le fichier est envoyé (quelques secondes après).</li>
 *   <li>Modification sur la plateforme → le jeu la voit au prochain passage et l'applique.</li>
 *   <li>Station cassée / PNJ retiré → le fichier est supprimé.</li>
 * </ul>
 * Le réseau tourne sur un fil séparé, une requête à la fois ; les changements du monde
 * se font toujours sur le fil du serveur.
 */
public final class GameDataSync {
    /** Délai entre la dernière modification en jeu et l'envoi (évite un envoi par clic). */
    private static final long UPLOAD_DELAY_MS = 3000;

    private static MinecraftServer server;
    private static GitHubStore store;
    private static ExecutorService network;
    private static boolean failing = false;

    // Fil du serveur uniquement.
    private static final Map<String, RecipeHost> LOADED = new HashMap<>();
    private static final Map<String, Long> DIRTY = new HashMap<>();
    private static final Set<String> TO_CHECK = new HashSet<>();
    private static Map<String, String> remote = null; // dernière liste connue : fichier → sha
    private static long nextPoll = 0;

    // Fil réseau uniquement : sha connu de chaque fichier (lu ou écrit).
    private static final Map<String, String> KNOWN = new HashMap<>();

    private GameDataSync() {}

    private static String file(String id) {
        return id + ".json";
    }

    // ------------------------------------------------------------------------------------
    //  Cycle de vie du serveur
    // ------------------------------------------------------------------------------------

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        server = event.getServer();
        LOADED.clear();
        DIRTY.clear();
        TO_CHECK.clear();
        remote = null;
        failing = false;
        String token = Config.SYNC_TOKEN.get().strip();
        if (token.isEmpty()) {
            PandoraMC.LOGGER.info("PandoraMC : synchronisation plateforme désactivée (pas de jeton GitHub dans la config)");
            store = null;
            return;
        }
        store = new GitHubStore(token, Config.SYNC_REPO.get().strip(), Config.SYNC_BRANCH.get().strip());
        network = Executors.newSingleThreadExecutor(r -> {
            Thread thread = new Thread(r, "PandoraMC-Sync");
            thread.setDaemon(true);
            return thread;
        });
        KNOWN.clear();
        GitHubStore created = store;
        network.execute(() -> {
            try {
                created.ensureBranch();
                PandoraMC.LOGGER.info("PandoraMC : synchronisation plateforme active (branche {})", created.branch());
            } catch (Exception e) {
                report("préparation de la branche", e);
            }
        });
        nextPoll = 0;
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        if (store != null) {
            // Envoie tout ce qui reste avant de fermer.
            for (String id : new HashSet<>(DIRTY.keySet())) upload(id);
            DIRTY.clear();
            network.shutdown();
            try {
                network.awaitTermination(15, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        store = null;
        server = null;
        LOADED.clear();
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (store == null) return;
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<String, Long>> it = DIRTY.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Long> entry = it.next();
            if (now - entry.getValue() >= UPLOAD_DELAY_MS) {
                it.remove();
                upload(entry.getKey());
            }
        }
        if (now >= nextPoll) {
            nextPoll = now + Config.SYNC_SECONDS.get() * 1000L;
            poll();
        }
    }

    // Les PNJ sont des entités : on les suit quand ils entrent ou sortent du monde chargé.
    @SubscribeEvent
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof MerchantNpc npc) register(npc);
    }

    @SubscribeEvent
    public static void onEntityLeave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof MerchantNpc npc) unregister(npc);
    }

    // ------------------------------------------------------------------------------------
    //  Appelé par les stations et PNJ (fil du serveur)
    // ------------------------------------------------------------------------------------

    /** Une station ou un PNJ vient d'être chargé dans le monde. */
    public static void register(RecipeHost host) {
        if (server == null) return;
        String id = host.sync().ensureId(host.syncType());
        RecipeHost other = LOADED.get(id);
        if (other != null && other != host) {
            // Copie d'une station existante (Ctrl + clic molette) : elle reçoit sa propre identité.
            host.sync().regenerate(host.syncType());
            id = host.sync().id;
            markSaved(host);
        }
        LOADED.put(id, host);
        if (store == null) return;
        if (remote == null) TO_CHECK.add(id);
        else check(host);
    }

    public static void unregister(RecipeHost host) {
        String id = host.sync().id;
        if (!id.isEmpty() && LOADED.get(id) == host) LOADED.remove(id);
    }

    /** Modifiée en jeu : à envoyer à la plateforme. */
    public static void changed(RecipeHost host) {
        if (server == null) return;
        String id = host.sync().ensureId(host.syncType());
        LOADED.putIfAbsent(id, host);
        if (store != null) DIRTY.put(id, System.currentTimeMillis());
    }

    /** Détruite en jeu : retirée de la plateforme. */
    public static void deleted(RecipeHost host) {
        String id = host.sync().id;
        if (id.isEmpty()) return;
        LOADED.remove(id);
        DIRTY.remove(id);
        if (store == null) return;
        if (remote != null) remote.remove(file(id));
        String name = file(id);
        GitHubStore store = GameDataSync.store;
        network.execute(() -> {
            try {
                String sha = KNOWN.get(name);
                if (sha == null) {
                    GitHubStore.File current = store.get(name);
                    if (current == null) return;
                    sha = current.sha();
                }
                store.delete(name, sha, "Jeu : suppression de " + id);
                KNOWN.remove(name);
            } catch (Exception e) {
                report("suppression de " + id, e);
            }
        });
    }

    // ------------------------------------------------------------------------------------
    //  Envoi et réception
    // ------------------------------------------------------------------------------------

    /** Compare une station chargée avec la plateforme : envoie, ou applique les changements. */
    private static void check(RecipeHost host) {
        String name = file(host.sync().id);
        String sha = remote.get(name);
        if (sha == null) {
            DIRTY.put(host.sync().id, 0L); // pas encore sur la plateforme : on l'envoie
        } else if (!sha.equals(host.sync().sha) && !DIRTY.containsKey(host.sync().id)) {
            download(host.sync().id);
        }
    }

    private static void upload(String id) {
        RecipeHost host = LOADED.get(id);
        if (host == null || server == null) return;
        String text = StationJson.write(host, server.registryAccess());
        String name = file(id);
        String label = host.config().name;
        GitHubStore store = GameDataSync.store;
        network.execute(() -> {
            try {
                String sha = KNOWN.get(name);
                String newSha;
                try {
                    newSha = store.put(name, text, sha, "Jeu : " + label);
                } catch (GitHubStore.GitHubException e) {
                    if (e.status != 409 && e.status != 422) throw e;
                    // Le fichier a changé entre-temps : la version du jeu l'emporte.
                    GitHubStore.File current = store.get(name);
                    newSha = store.put(name, text, current != null ? current.sha() : null, "Jeu : " + label);
                }
                KNOWN.put(name, newSha);
                String saved = newSha;
                onServer(() -> {
                    if (remote != null) remote.put(name, saved);
                    RecipeHost h = LOADED.get(id);
                    if (h != null) {
                        h.sync().sha = saved;
                        markSaved(h);
                    }
                });
                ok();
            } catch (Exception e) {
                report("envoi de " + id, e);
            }
        });
    }

    private static void download(String id) {
        String name = file(id);
        GitHubStore store = GameDataSync.store;
        network.execute(() -> {
            try {
                GitHubStore.File file = store.get(name);
                if (file == null) return;
                KNOWN.put(name, file.sha());
                onServer(() -> apply(id, file));
                ok();
            } catch (Exception e) {
                report("lecture de " + id, e);
            }
        });
    }

    private static void apply(String id, GitHubStore.File file) {
        RecipeHost host = LOADED.get(id);
        if (host == null || server == null || DIRTY.containsKey(id) || file.sha().equals(host.sync().sha)) return;
        try {
            StationConfig parsed = StationJson.read(file.text(), host.config().name, server.registryAccess());
            host.applyRemote(parsed);
            host.sync().sha = file.sha();
            markSaved(host);
            PandoraMC.LOGGER.info("PandoraMC : « {} » mis à jour depuis la plateforme", host.config().name);
        } catch (Exception e) {
            PandoraMC.LOGGER.warn("PandoraMC : fichier {} illisible, ignoré : {}", id, e.getMessage());
            host.sync().sha = file.sha(); // ne pas réessayer en boucle
        }
    }

    /** Regarde quels fichiers ont changé sur la plateforme. */
    private static void poll() {
        GitHubStore store = GameDataSync.store;
        network.execute(() -> {
            try {
                Map<String, String> listing = store.list();
                onServer(() -> {
                    if (GameDataSync.store == null) return;
                    remote = new HashMap<>(listing);
                    TO_CHECK.clear();
                    for (RecipeHost host : LOADED.values()) check(host);
                });
                ok();
            } catch (Exception e) {
                report("lecture de la plateforme", e);
            }
        });
    }

    // ------------------------------------------------------------------------------------

    /** Demande au monde de sauvegarder la station/PNJ (sans la renvoyer à la plateforme). */
    private static void markSaved(RecipeHost host) {
        if (host instanceof BlockEntity blockEntity) blockEntity.setChanged();
    }

    private static void onServer(Runnable task) {
        MinecraftServer current = server;
        if (current != null) current.execute(task);
    }

    private static void ok() {
        if (failing) {
            failing = false;
            PandoraMC.LOGGER.info("PandoraMC : synchronisation plateforme rétablie");
        }
    }

    private static void report(String what, Exception e) {
        if (!failing) {
            failing = true;
            PandoraMC.LOGGER.warn("PandoraMC : synchronisation plateforme en échec ({}) : {}", what, e.getMessage());
        }
    }
}
