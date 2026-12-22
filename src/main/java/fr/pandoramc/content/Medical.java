package fr.pandoramc.content;

import com.google.gson.JsonObject;

/**
 * Type « Médical » choisi dans Systèmes › Items : cœurs rendus et délai de l'objet. Le soin lui-même est fait par
 * {@link fr.pandoramc.blessures.Soins}, réglé dans Systèmes › Médical.
 */
public final class Medical {
    private Medical() {}

    /** Cœurs rendus (2 par défaut). */
    public static double heal(JsonObject m) {
        JsonObject md = m.has("medical") ? m.getAsJsonObject("medical") : new JsonObject();
        return md.has("heal") ? md.get("heal").getAsDouble() : 2D;
    }

    /** Délai avant de pouvoir en reprendre un, en secondes (1 par défaut). */
    public static double seconds(JsonObject m) {
        JsonObject md = m.has("medical") ? m.getAsJsonObject("medical") : new JsonObject();
        return md.has("seconds") ? md.get("seconds").getAsDouble() : 1D;
    }

    public static String format(double value) {
        return value == Math.rint(value) ? String.valueOf((long) value) : String.valueOf(value).replace('.', ',');
    }
}
