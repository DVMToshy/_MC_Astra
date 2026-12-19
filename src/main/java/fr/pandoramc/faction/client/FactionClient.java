package fr.pandoramc.faction.client;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import fr.pandoramc.faction.FactionModel;

/**
 * Ce que le client sait des factions : les données complètes pour le menu admin (seulement chez les gestionnaires)
 * et la vue de l'appli Faction d'un terminal. Le serveur reste la seule source : ceci n'est qu'une copie à afficher.
 */
public final class FactionClient {
    /** Données du menu admin (null tant que le serveur n'a rien envoyé, ou si l'accès est refusé). */
    public static FactionModel.State admin;
    /** Joueurs connectés : {uuid, nom}. */
    public static List<String[]> online = new ArrayList<>();
    /** Accès au menu admin refusé par le serveur. */
    public static boolean denied;
    public static String adminMsg = "";
    public static long adminMsgAt;
    public static Runnable adminListener = () -> {};

    /** Vue du terminal (null = en attente). */
    public static JsonObject pc;
    public static String pcMsg = "";
    public static long pcMsgAt;

    private FactionClient() {}

    public static void admin(String json, String msg) {
        if (json.isEmpty()) {
            denied = true;
            admin = null;
        } else {
            denied = false;
            try {
                JsonObject o = JsonParser.parseString(json).getAsJsonObject();
                admin = FactionModel.GSON.fromJson(o.get("state"), FactionModel.State.class);
                List<String[]> list = new ArrayList<>();
                for (JsonElement e : o.getAsJsonArray("online")) {
                    JsonArray a = e.getAsJsonArray();
                    list.add(new String[] {a.get(0).getAsString(), a.get(1).getAsString()});
                }
                online = list;
            } catch (Exception e) {
                admin = null;
            }
        }
        if (!msg.isEmpty()) {
            adminMsg = msg;
            adminMsgAt = System.currentTimeMillis();
        }
        adminListener.run();
    }

    public static void pc(String json, String msg) {
        try {
            pc = JsonParser.parseString(json).getAsJsonObject();
        } catch (Exception e) {
            pc = new JsonObject();
        }
        if (!msg.isEmpty()) {
            pcMsg = msg;
            pcMsgAt = System.currentTimeMillis();
        }
    }

    /** À la déconnexion : on oublie tout. */
    public static void clear() {
        admin = null;
        online = new ArrayList<>();
        denied = false;
        pc = null;
    }
}
