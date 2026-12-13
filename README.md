# PandoraMC

Mod principal du futur serveur Minecraft roleplay **PandoraMC**.

- Minecraft **1.21.1**
- NeoForge **21.1.268**
- Java **21**

Le mod charge les items du dossier `content/` (image, nom, description, nourriture, armes, outils…), rangés en dossiers qui deviennent des onglets de l'inventaire créatif. On les gère avec la plateforme de contenu.

## Ajouter des items avec la plateforme

1. Ouvre **https://dvmtoshy.github.io/_MC_Astra/** (la plateforme en ligne, toujours à jour : il suffit d'actualiser la page). Tu peux aussi ouvrir `plateforme/index.html` en local.
2. La première fois, colle un jeton GitHub (la page explique comment le créer en 1 minute).
3. Crée un dossier avec **+ Dossier**, puis glisse des images dessus : chaque image devient un item. Choisis son type (item simple, nourriture, épée, outil) et règle ses options.
4. Clique **Publier dans le jeu**. La plateforme enregistre les items dans `content/`, passe le mod à la version suivante, et GitHub crée une nouvelle Release (mod + installeur) en environ 5 minutes.

Les images doivent aussi arriver chez les joueurs, pas seulement sur le serveur : c'est pour ça qu'elles sont rangées dans le mod lui-même. Après une publication, le jeu des joueurs se met à jour tout seul au lancement suivant (voir plus bas), et le serveur prend le nouveau `pandoramc-X.Y.Z.jar`. Détails du format : [content/README.md](content/README.md).

## Stations : échanges et machines configurables en jeu

La **Station** (onglet créatif « Blocs fonctionnels », ou `/give @s pandoramc:station`) se règle entièrement dans le jeu, sans coder.

- **Configurer** (admin/OP) : accroupi + clic droit, main vide.
  - Champ du haut : le nom affiché aux joueurs (enregistré à la fermeture du menu).
  - Bouton **Échange / Machine** : le mode de la station.
  - `<` `>` : choisir la recette (8 par station). Une recette = jusqu'à 3 entrées → 1 sortie.
  - Emplacements : clic gauche avec un item = le copie (il n'est pas consommé), clic droit avec un item = +1, clic gauche main vide = vider, clic droit main vide = −1, Maj + clic sur un item de l'inventaire = copie dans une entrée libre.
  - **Durée** (machine) : −10 / −1 / +1 / +10 secondes. 0 = instantané.
- **Utiliser** (joueurs) : clic droit.
  - **Échange** : clique une offre ; les items sont pris dans l'inventaire et l'item obtenu est donné tout de suite. Vert = tu as ce qu'il faut.
  - **Machine** : pose les items d'une recette dans les 3 cases ; après la durée, le résultat apparaît à droite. La machine continue de tourner menu fermé.
- La station est incassable en survie (seul un joueur en créatif peut la retirer). Tout est sauvegardé avec le monde, côté serveur.
- Astuce : en créatif, **Ctrl + clic molette** sur une station donne une copie avec ses recettes, à reposer ailleurs.

## Installer PandoraMC (pour jouer)

1. Lance une fois le **launcher Minecraft officiel** et connecte-toi, puis ferme-le.
2. Va dans l'onglet **Releases** du dépôt (à droite sur la page GitHub) et télécharge `PandoraMC-Installer-X.Y.Z.jar`.
3. Double-clique sur le fichier, puis clique sur **Installer**. L'installeur télécharge NeoForge, copie le mod et crée un profil **PandoraMC** dans le launcher.
4. Ouvre le launcher, choisis le profil **PandoraMC** et clique sur **Jouer**.

Le jeu PandoraMC a son propre dossier (`.minecraft/pandoramc`) : tes mondes et mods habituels ne sont pas touchés.

**Mise à jour automatique** : à chaque lancement du profil PandoraMC, le jeu vérifie la dernière Release sur GitHub et télécharge la nouvelle version du mod s'il y en a une, avant de démarrer. Sans internet, le jeu démarre avec la version déjà installée. Il suffit donc de lancer l'installeur une seule fois (version 0.1.6 ou plus récente).

Il faut Java installé sur l'ordinateur pour ouvrir l'installeur (n'importe quelle version à partir de Java 8, par exemple [Temurin](https://adoptium.net/)). Si le double-clic ne fait rien, ouvre un terminal dans le dossier du fichier et tape `java -jar PandoraMC-Installer-X.Y.Z.jar`.

Tu peux aussi prendre juste `pandoramc-X.Y.Z.jar` dans la Release et le glisser dans le dossier `mods` d'une installation NeoForge 1.21.1 existante.

## Publier une nouvelle version

Change `mod_version` dans `gradle.properties` puis fusionne sur `main` : GitHub compile tout et crée automatiquement une Release avec le mod et l'installeur. Chaque build est aussi téléchargeable dans l'onglet **Actions** (section *Artifacts*).

## Tester le mod en développement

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
- `src/main/java/fr/pandoramc/content/` : chargement des items et onglets du dossier `content/`
- `content/` : les dossiers et items (JSON + images), gérés par la plateforme
- `plateforme/index.html` : la plateforme de contenu (page web, sans serveur)
- `buildSrc/` : transforme `content/` en textures et modèles Minecraft au moment du build
- `installer/` : l'installeur (fenêtre Java simple)
- `updater/` : la mise à jour automatique (agent Java lancé par le launcher juste avant le jeu)
- `gradle.properties` : versions et infos du mod
