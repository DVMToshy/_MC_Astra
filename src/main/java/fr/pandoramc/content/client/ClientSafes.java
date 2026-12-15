package fr.pandoramc.content.client;

import java.util.List;

import fr.pandoramc.content.SafeAdmin;

/** Dernière liste des coffres-forts reçue du serveur (menu staff F6). */
public final class ClientSafes {
    /** null : pas encore reçue. */
    public static List<SafeAdmin.Entry> safes;

    private ClientSafes() {}

    public static void set(List<SafeAdmin.Entry> list) {
        safes = List.copyOf(list);
    }
}
