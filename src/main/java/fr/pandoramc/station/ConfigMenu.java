package fr.pandoramc.station;

/** Menu qui affiche les recettes d'une station ou d'un PNJ (reçues du serveur à l'ouverture). */
public interface ConfigMenu {
    StationConfig config();

    /** Côté client : remplace les recettes par celles envoyées par le serveur. */
    void receiveConfig(StationConfig config);
}
