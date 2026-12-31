package fr.pandoramc.rendu.client;

import com.seibel.distanthorizons.core.config.Config;

/** Jusqu'où ce joueur voit (Ambiance › Mon écran). N'appeler que si {@link fr.pandoramc.rendu.VueLointaine#disponible}. */
public final class VueClient {
    public static final String[] CHOIX = {"Éteinte", "1 km", "2 km", "4 km"};
    /** En chunks de 16 blocs. */
    private static final int[] CHUNKS = {0, 64, 128, 256};

    private VueClient() {}

    /** -1 si le joueur a réglé autre chose dans le menu de Distant Horizons. */
    public static int choix() {
        if (!Config.Client.quickEnableRendering.get()) return 0;
        int c = Config.Client.Advanced.Graphics.Quality.lodChunkRenderDistanceRadius.get();
        for (int i = 1; i < CHUNKS.length; i++) if (CHUNKS[i] == c) return i;
        return -1;
    }

    public static void choix(int n) {
        if (n > 0) Config.Client.Advanced.Graphics.Quality.lodChunkRenderDistanceRadius.set(CHUNKS[n]);
        Config.Client.quickEnableRendering.set(n > 0);
    }
}
