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

## Stations (machines) et PNJ marchands configurables en jeu

Onglet créatif **« PandoraMC : Stations & PNJ »** : la **Station** (machine) et l'**Œuf de PNJ marchand** (échanges).
Tout se règle dans le jeu, sans coder, et sans limite de nombre de recettes.

- **Configurer** (admin/OP) : accroupi + clic droit, main vide, sur la station ou le PNJ.
  - Champ du haut : le nom (affiché au-dessus du PNJ). Enregistré à la fermeture (Échap).
  - PNJ : trois onglets, **Articles** (ses échanges), **Tenue** (habiller le PNJ : tête, haut, bas, chaussures, avec les tenues PandoraMC ou des armures, aperçu du PNJ à gauche) et **Apparence et vie** (skin par pseudo, lien, skins tout prêts, créateur de personnage ou dessin ; immortel, points de vie, délai de retour ; **Immobile** fige le PNJ, qu'on oriente par pas de 15° ou 45°). Aperçu du PNJ fixe, tourné avec un curseur, le tout dans le même style.
  - PNJ, **Vie** : **Immortel** oui/non. S'il est mortel : ses **points de vie** (20 = un joueur) et son délai de **retour** (il réapparaît à sa place avec ses articles, son nom et son skin ; 0 = jamais). Un joueur en créatif, ou `/kill`, le retire pour de bon.
  - PNJ, **Personnage…** : ouvre le créateur de personnage (voir plus bas) pour fabriquer son skin.
  - PNJ, **Dessiner…** (prototype) : on peint directement sur l'image du skin (clic = peindre, clic droit = pipette, Ctrl+Z = annuler, gomme, palette, plus clair / plus foncé), avec un aperçu de face et de dos. **Enregistrer** l'envoie au serveur, qui le garde avec le monde et le met sur le PNJ.
  - PNJ : **Skin** = n'importe quel **pseudo Minecraft** (il prend le skin de ce joueur) ou un **lien vers une image de skin** 64×64 (`https://…png`), puis **OK**. `<` `>` parcourt les 9 skins de base ; **Bras fins / larges** pour les skins de base et les liens. Aperçu à droite.
  - Station : **Durée** de la transformation (−60 / −10 / −1 / +1 / +10 / +60 s, 0 = instantané) et **Mini-jeu** (voir plus bas).
  - À gauche : la liste de **toutes** les recettes (molette pour défiler). Clique une recette pour la modifier, **+** pour en ajouter une. **Supprimer** retire la recette choisie.
  - Une recette = **autant d'items donnés et reçus que tu veux** : une case **+** apparaît toujours après le dernier item. Clic avec un item = le pose (pas consommé), clic droit avec un item = +1, clic main vide = retirer, clic droit main vide = −1, molette sur un item = quantité, Maj + clic sur un item de l'inventaire = l'ajoute aux items donnés.
- **Mini-jeux (QTE) des stations** : une recette avec mini-jeu attend qu'un joueur clique **Fabriquer** et réussisse. Raté (ou menu fermé pendant le jeu) = ingrédients perdus.
  - **Frappe** (forge, métal) : un curseur va et vient, Espace ou clic quand il est dans la zone claire. 3 réussites, 2 ratés max.
  - **Séquence** (assemblage, cuisine) : taper 6 flèches dans l'ordre en 7 s (flèches, ZQSD ou WASD), 2 erreurs max.
  - **Équilibre** (alchimie, distillation) : maintenir Espace (ou le clic) fait monter la jauge ; la garder 3,5 s dans la zone qui bouge, en 12 s.
- **Utiliser** (joueurs) : clic droit.
  - **PNJ** : une boutique façon catalogue. Clic sur un article = il va dans la **liste de courses** (− / + pour les quantités, Maj = ×10). On choisit **Espèces** (argent en poche) ou **Carte bancaire** (argent en banque), puis **Valider l'achat** paie tout d'un coup. Les deux soldes sont affichés en haut.
  - **Argent** (OP) : `/argent donner <montant> [joueurs] [banque|poche]` (en banque par défaut, sur soi-même sans joueur). Aussi `/argent retirer`, `/argent definir` et `/argent voir [joueur]`.
  - **Prix en dollars** : réglé dans le menu admin du PNJ (champ **Prix**, ex. `12` ou `2,50`, 0 = gratuit) ou sur la plateforme. Des items peuvent aussi être demandés en plus. Les joueurs commencent à 0 $.
  - **Station** : pose les items dans les 9 cases de gauche ; après la durée, le résultat apparaît dans les 9 cases de droite (la flèche s'anime pendant la fabrication). Elle tourne même menu fermé.
- Station incassable et PNJ invincible en survie (un joueur en créatif peut les retirer d'un coup). Tout est sauvegardé avec le monde.

### Menu admin (F6) et créateur de personnage

**F6** (staff seulement, modifiable dans Options › Commandes) ouvre un petit menu en haut à gauche, qui s'appelle « Menu administrateur / modérateur / animateur / builder » selon le grade du joueur (`/grade <joueurs> <administrateur|moderateur|animateur|builder|aucun>`, un OP sans grade est administrateur). Il contient **Activer le mode staff**, **Actions personnelles**, **Gestion des joueurs**, **Gestion du serveur**, **Suivi des reports** et **Paramètres** (pas encore actifs, sauf Actions personnelles). **Actions personnelles › Créateur de personnage** : fabrique un personnage en caleçon dans un style réaliste et sobre, **en haute définition** (skin 128×128 : visage de 16×16 pixels, ombres douces, muscles, grain de peau). On choisit peau (14 teintes), forme du visage (5), yeux (11 formes × 12 couleurs), sourcils (9), nez (7), bouche (9) et lèvres (6), détails de peau (rousseur, cicatrice, rides…, 10), cheveux (19 coiffures × 16 couleurs), barbe (10), corps (4) et caleçon (7 modèles × 15 couleurs), bras fins ou larges. Par défaut, il reproduit le personnage de référence (peau beige, cheveux bruns courts, athlétique, boxer anthracite à ceinture blanche). Aperçu de face, de dos et gros plan du visage, bouton **Aléatoire**, **Retoucher** pour finir au pixel près (l'éditeur gère aussi les skins HD).
Les PNJ acceptent les skins HD (128×128) : ceux du créateur, et aussi les liens vers une image HD trouvée sur internet.
Regarde un PNJ avant d'appuyer sur F6 : **Appliquer** lui met le skin (gardé par le serveur avec le monde). Le même créateur s'ouvre depuis le menu d'un PNJ (onglet Apparence et vie › Personnage…). Il servira plus tard à la création de personnage des joueurs à leur première connexion.

### Modifier les stations et PNJ depuis la plateforme

Chaque station et PNJ créé en jeu apparaît sur la plateforme (menu **Stations & PNJ**) et s'y modifie : nom, skin (pseudo ou lien), vie (immortel, points de vie, réapparition), recettes, items (sans limite), quantités, durées, mini-jeux. Le jeu applique les changements en ~15 secondes ; une station cassée ou un PNJ retiré disparaît de la plateforme.

À faire une fois : mettre un jeton GitHub (le même que pour la plateforme, *Contents : Read and write* sur `_MC_Astra`) dans `config/pandoramc-common.toml`, ligne `githubToken` (ou Mods › PandoraMC › Config), puis relancer le monde. Le jeton reste sur ton ordinateur (ou sur le serveur) : ne le partage pas.

Les données sont rangées dans la branche `donnees-jeu`, dossier `game-data/` (un fichier par station/PNJ), sans toucher au code du mod.

## Péremption des aliments

Tout ce qui se mange reçoit une date limite dès qu'il arrive dans l'inventaire d'un joueur (infobulle : « Se périme dans 2 j 5 h »). Passé cette date, il devient de la **Nourriture avariée**.
Par défaut : **3 jours de jeu** (1 jour de jeu = 20 minutes). Réglable pour chaque aliment de la plateforme (champ **Péremption**, 0 = jamais) et, pour les aliments de Minecraft, dans `config/pandoramc-common.toml` (`defaultExpiryDays`).

## Installer PandoraMC (pour jouer)

1. Lance une fois le **launcher Minecraft officiel** et connecte-toi, puis ferme-le.
2. Va sur **https://dvmtoshy.github.io/_MC_Astra/telecharger/** et télécharge l'installateur (toujours la dernière version).
3. Double-clique sur le fichier, puis clique sur **Installer**. L'installeur télécharge NeoForge, copie le mod et crée un profil **PandoraMC** dans le launcher.
4. Ouvre le launcher, choisis le profil **PandoraMC** et clique sur **Jouer**.

Le jeu PandoraMC a son propre dossier (`.minecraft/pandoramc`) : tes mondes et mods habituels ne sont pas touchés.

**Mise à jour automatique** : à chaque lancement du profil PandoraMC, le jeu vérifie la dernière Release sur GitHub et télécharge la nouvelle version du mod s'il y en a une, avant de démarrer. Sans internet, le jeu démarre avec la version déjà installée. Il suffit donc de lancer l'installeur une seule fois (version 0.1.6 ou plus récente).

Il faut Java installé sur l'ordinateur pour ouvrir l'installeur (n'importe quelle version à partir de Java 8, par exemple [Temurin](https://adoptium.net/)). Si le double-clic ne fait rien, ouvre un terminal dans le dossier du fichier et tape `java -jar PandoraMC-Installer-X.Y.Z.jar`.

Tu peux aussi prendre juste `pandoramc-X.Y.Z.jar` dans la Release et le glisser dans le dossier `mods` d'une installation NeoForge 1.21.1 existante.

## La carte du comté de Harlan

Créer un monde en survie donne la carte (12 000 × 12 000 blocs, entourée de forêts et de montagnes) au lieu d'un monde au hasard. Pour un monde habituel : onglet **Monde**, bouton **Type de monde**.

La carte (765 Mo) n'est pas dans le `.jar` : elle est dans la branche `carte-harlan-2` (à ne pas supprimer, tout comme `carte-harlan-1`, l’ancienne), et le jeu la télécharge une seule fois, au premier monde créé, dans `cartes/` à côté du dossier `saves`.

La carte est construite pour un pack de textures (`resourcepacks/harlan`). Il change les blocs de Minecraft : le mod le met donc tout seul sur les mondes de Harlan, en solo comme sur un serveur, et l'enlève sur les autres.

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
- `plateforme/telecharger/` : le site où les joueurs téléchargent l'installateur (en ligne sur GitHub Pages)
- `buildSrc/` : transforme `content/` en textures et modèles Minecraft au moment du build
- `installer/` : l'installeur (fenêtre Java simple)
- `updater/` : la mise à jour automatique (agent Java lancé par le launcher juste avant le jeu)
- `gradle.properties` : versions et infos du mod

## Crédits

- Sons du Fossoyeur : effets sonores créés avec [elevenlabs.io](https://elevenlabs.io) (offre gratuite, usage non commercial).
- Sons du Veilleur (le Sombre) : effets sonores créés avec [elevenlabs.io](https://elevenlabs.io) (offre gratuite, usage non commercial).
- Symboles des blasons de faction : icônes de [game-icons.net](https://game-icons.net) (Lorc, Delapouite et contributeurs), licence [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/), converties en images 64 x 64.
- Textures de la carte de Harlan : « The Last Of Us - Apocalyptic Resourcepack » d'Emiel97 ([planetminecraft.com](https://www.planetminecraft.com/texture-pack/the-last-of-us---apocalyptic-resourcepack-18/)), avec son accord, adaptées à la 1.21.1. Ses tableaux et ses sons ne sont pas repris.
