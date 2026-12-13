# PandoraMC

Mod principal du futur serveur Minecraft roleplay **PandoraMC**.

- Minecraft **1.21.1**
- NeoForge **21.1.268**
- Java **21**

Pour l'instant c'est un squelette vide : le mod se charge, écrit un message dans les logs et crée un fichier de configuration. Les fonctionnalités RP viendront ensuite.

## Tester le mod en jeu (le plus simple)

1. Installe **Java 21** (par exemple [Temurin 21](https://adoptium.net/temurin/releases/?version=21)).
2. Télécharge ce dépôt (bouton vert **Code** > **Download ZIP**, ou `git clone`).
3. Ouvre un terminal dans le dossier du projet et lance :
   - Windows : `gradlew.bat runClient`
   - Mac / Linux : `./gradlew runClient`
4. Le premier lancement télécharge Minecraft et NeoForge : compte 5 à 10 minutes.
5. Minecraft s'ouvre. Va dans **Mods** : tu dois voir **PandoraMC 0.1.0**.

Pour lancer un serveur de test : `gradlew.bat runServer` (la première fois, ouvre `run/eula.txt` et mets `eula=true`).

## Créer le fichier .jar

`gradlew.bat build` (ou `./gradlew build`). Le fichier se trouve dans `build/libs/pandoramc-0.1.0.jar`. C'est ce fichier qu'on met dans le dossier `mods/` d'un serveur NeoForge 1.21.1 et des joueurs.

## Avec un éditeur

Le plus confortable est **IntelliJ IDEA Community** : *File > Open*, choisis le dossier du projet, attends la fin de l'import Gradle, puis lance la configuration **Client** en haut à droite.

## Organisation du code

- `src/main/java/fr/pandoramc/PandoraMC.java` : classe principale (client + serveur)
- `src/main/java/fr/pandoramc/PandoraMCClient.java` : code uniquement côté client
- `src/main/java/fr/pandoramc/Config.java` : réglages (`config/pandoramc-common.toml`)
- `src/main/resources/assets/pandoramc/lang/` : traductions
- `gradle.properties` : versions et infos du mod
