package fr.pandoramc.document.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import fr.pandoramc.document.Documents;

/** Côté client : le dernier état des documents envoyé par le serveur (appli Document et onglet Documents de Gestion). */
public final class DocumentClient {
    public static JsonObject state;
    public static String msg = "";
    public static long msgAt;
    /** Document à sélectionner (créé à l'instant), 0 = aucun. */
    public static int select;

    private DocumentClient() {}

    public static void install() {
        Documents.onState = p -> {
            try {
                state = JsonParser.parseString(p.json()).getAsJsonObject();
            } catch (Exception e) {
                return;
            }
            if (state.has("sel")) select = state.get("sel").getAsInt();
            if (!p.msg().isEmpty()) {
                msg = p.msg();
                msgAt = System.currentTimeMillis();
            }
        };
        Documents.openDoc = DocumentScreen::open;
    }

    public static void clear() {
        state = null;
        msg = "";
        msgAt = 0;
        select = 0;
    }
}
