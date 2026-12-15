package fr.pandoramc.loot;

/** Fouille en cours vue par le client (aucune classe client ici : le serveur dédié la charge aussi). */
public final class SearchState {
    /** Durée totale en ticks, 0 = pas de fouille. */
    public static volatile int total = 0;
    /** Début (ms) de la fouille. */
    public static volatile long startedAt = 0;
    /** Dernier résultat : 0 = annulée, -1 = finie, avec l'heure (ms) pour un court message. */
    public static volatile int lastEnd = 1;
    public static volatile long endedAt = 0;

    private SearchState() {}

    static void set(int ticks) {
        long now = System.currentTimeMillis();
        if (ticks > 0) {
            total = ticks;
            startedAt = now;
        } else {
            total = 0;
            lastEnd = ticks;
            endedAt = now;
        }
    }
}
