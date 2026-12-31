# Contenu PandoraMC

Ce dossier contient les items du serveur. Le plus simple est de les gérer avec la **plateforme** (`plateforme/index.html`), mais on peut aussi éditer les fichiers à la main.

## Dossiers : `content/tabs.json`

Chaque dossier devient un onglet de l'inventaire créatif, dans cet ordre :

```json
[
  { "id": "divers", "name": "Divers" },
  { "id": "armes", "name": "Armes", "type": "sword" }
]
```

`type` (facultatif) : la plateforme l'impose à tous les items du dossier.

## Items : `content/items/`

Un item = deux fichiers avec le même nom : `mon_item.png` (image carrée, 16×16 ou 32×32 conseillé, 512 px max) et `mon_item.json`.

Le nom du fichier devient l'identifiant en jeu (`pandoramc:mon_item`, utilisable avec `/give`). **Ne le renomme pas** après publication : l'item disparaîtrait des inventaires.

| Champ | Valeurs |
|---|---|
| `name` | Nom affiché (obligatoire) |
| `description` | Texte gris sous le nom (`\n` = nouvelle ligne) |
| `tab` | Id du dossier (par défaut : le premier) |
| `type` | `simple`, `food`, `sword`, `pickaxe`, `axe`, `shovel`, `hoe` |
| `stack` | Taille de pile, 1 à 99 (pas pour les armes et outils) |
| `fireproof` | `true` : résiste à la lave et au feu |
| `handheld` | `true` : tenu comme un outil (items simples) |
| `equipement` | Case d'équipement de l'inventaire (items simples) : `cagoule`, `collier`, `gilet`, `sac` ou `montre`. L'item ne s'empile plus. |
| `places` | Avec `"equipement": "sac"` : places en plus dans l'inventaire, 2 à 8 (0 : porté dans le dos sans rangement). Le sac garde son contenu quand on le retire |
| `lumiere` | Lumière portable (items simples), allumée ou éteinte au clic droit : `force` (1 à 15), `rayon` (blocs autour du porteur), `faisceau` (portée de la lampe vers ce qu'on regarde, 0 = aucun), `flamme` (s'éteint sous l'eau), `tete` (se porte sur la tête), `son` (`bouton`, `flamme`, `fusee`, `baton`, `bocal`), `duree` (minutes d'éclairage, 0 = sans fin), `recharge` (item qui la remplit), `jetable` (disparaît une fois épuisée), `definitif` (ne s'éteint plus une fois allumée), `manivelle` (se recharge avec Maj + clic droit). Il faut aussi le modèle allumé `mon_item_allume.bbmodel` ; une lampe éclaire vers le nord de son modèle. |

**Nourriture** (`"type": "food"`) :

```json
"food": {
  "nutrition": 6, "saturation": 0.8, "expiryDays": 3,
  "alwaysEdible": false, "fast": false, "drink": false, "thirst": 0,
  "effects": [ { "effect": "minecraft:speed", "level": 2, "duration": 30, "chance": 100 } ]
}
```

`nutrition` en demi-cuisses (0 à 20), `expiryDays` = péremption en jours de jeu (20 min chacun, 0 = jamais, 3 par défaut), `thirst` = soif rendue en demi-gouttes (0 à 20, 4 par défaut pour une boisson, 0 sinon), `duration` en secondes, `chance` en %.

**Armes et outils** (`sword`, `pickaxe`, `axe`, `shovel`, `hoe`) :

```json
"tool": {
  "durability": 250, "damage": 6, "attackSpeed": 1.6,
  "miningSpeed": 6, "miningLevel": "iron", "enchantability": 14
}
```

`damage` et `attackSpeed` sont les valeurs affichées en jeu (pour une épée, `damage` est un entier). `miningLevel` : `wood`, `stone`, `iron`, `diamond` ou `netherite`.

**Loot** : `"loot": "<id>"` range l'item (ou le bloc) dans une catégorie de `content/loot.json`. De base il n'y a aucune catégorie : elles se créeront dans le système Loot en jeu.

## Items en 3D

Un item peut avoir un modèle Blockbench à la place de l'image : `mon_item.bbmodel` à côté de `mon_item.json` (la texture doit être enregistrée dans le fichier, ce que fait Blockbench par défaut). Le build le convertit pour Minecraft : les formes libres (« mesh ») sont ignorées, les rotations arrondies à 22,5° près, et un modèle de plus de 3 blocs est réduit. Le cadrage est automatique : l'item est recentré et agrandi pour remplir sa case d'inventaire, avec une taille adaptée en main. Pour garder l'affichage réglé dans Blockbench à la place (armes par exemple), ajoute `"keepDisplay": true` dans le .json. Pour du verre à travers lequel on voit (texture à moitié transparente), ajoute `"translucide": true`.

## Blocs : `content/blocks/`

Un bloc = `mon_bloc.json` + `mon_bloc.bbmodel` (modèle Blockbench). Il se pose tourné vers le joueur (la face « north » du modèle regarde le joueur) et se ramasse en le cassant.

| Champ | Valeurs |
|---|---|
| `name`, `description`, `tab`, `loot` | Comme pour les items |
| `hardness` | Solidité, 0 à 50 (1,5 par défaut, comme la pierre) |
| `sound` | `wood`, `stone`, `metal`, `wool`, `glass`, `grass` ou `fungus` |
| `light` | Lumière émise, 0 à 15 |
| `siege` | Meuble où on s'installe : `{ "x": 8, "y": 6.4, "z": 7 }` = dessus de l'assise, en pixels du modèle. `places` : autres places (`[[x, y, z], ...]`, un joueur par place ; un 4e nombre tourne le joueur en quarts de tour, 2 = vers l'arrière). Lit : `"allonge": true` (point = haut de la tête) et `"tete": "arriere"` si la tête est contre le mur, `"gauche"` ou `"droite"` (vu de face) pour un lit en travers |
| `bascule` | Lampe ou poêle : l'identifiant du bloc que le clic droit met à la place (allumé / éteint). Le bloc allumé a aussi `"allume": true` : il n'est pas dans le créatif et redonne le bloc éteint |
| `pose` | `true` : petit objet qui descend jusqu'au plateau du meuble posé dessous (lampe sur une table de chevet) |
| `collision` | `false` : on peut le traverser |
| `surfaces` | Champignon ou plante posable au sol, au mur et au plafond : `sol` (le modèle pousse depuis le bas) ou `plafond` (il pend du haut ; au mur, le jeu prend `mon_bloc_mur.bbmodel` s'il existe). Se récupère au clic droit avec le mini-jeu de cueillette ; cassé à la main, il ne donne rien. Demande aussi `mon_bloc_racines.bbmodel` : ce qui reste dans le sol et d'où la plante repousse |
| `toxique` | Avec `surfaces` : `true` = empoisonne les joueurs proches (rayon et force dans F6 › Systèmes › Flore, plante par plante) |
| `contour` | Avec `surfaces` : `false` = aucun cadre quand on vise la plante, et seul son milieu se vise (buissons) |
| `particules` | Avec `surfaces` : `{ "mouvement": "monte", "couleur": "#8BEBFF", "nombre": 14, "taille": 0.35, "zone": [x1, y1, z1, x2, y2, z2] }`. Mouvements : `monte`, `tombe`, `flotte`, `jet`, `goutte` |
| `cadre` | `true` : cadre photo, posé sur un bloc (16 directions) ou accroché au mur ; photo, cadre et taille tirés au hasard à la pose (voir « Photos et cadres »). `mon_bloc_mur.bbmodel` = l'objet dans l'inventaire |
| `digicode` | `true` : digicode posé sur un mur, relié à une porte en fer ou à une `porte` ; le bon code l'ouvre 5 secondes. Demande aussi `mon_bloc_ouvert.bbmodel` et `mon_bloc_refus.bbmodel` (écran et voyants) |
| `porte` | `true` : porte blindée de deux blocs avec son digicode intégré dehors (un digicode au mur peut aussi l'ouvrir) ; dedans, elle s'ouvre sans code, sauf avec `"interieur": "ferme"` (cellule). `mon_bloc.bbmodel` a la charnière à gauche, `mon_bloc_droite.bbmodel` à droite (battant entre z = 13 et 16, dehors au sud) |
| `drapeau` | `true` : drapeau de faction, sur un mât (sol) ou sous une barre (mur). Il prend le blason de la faction de celui qui le pose. Cinq tailles, à changer une fois posé (Maj + clic droit, main vide). Demande aussi `mon_bloc_milieu.bbmodel` (un bloc de mât, répété selon la taille), `mon_bloc_haut.bbmodel` (haut du mât), `mon_bloc_anneau.bbmodel` (attache de la toile) et `mon_bloc_mur.bbmodel` (la barre) ; la toile est dessinée par le jeu |
| `indice` | Avec `cadre` : autre support pour le code d'un coffre énigme : `postit`, `note`, `ardoise` ou `graffiti`. Image et taille au hasard à la pose. |
| `cadre_vide` | Avec `cadre` : le style du cadre (`recup`, `metal`...) = cadre vide, sans tirage. On y met une photo prise avec l'appareil instantané (`polaroid`) ; vide, clic droit change sa forme et accroupi sa taille. |
| `catalogue` | `true` : catalogue de troc (articles présentés par un joueur, lus par tous une fois posé) |
| `plateau` | Jeu à deux joueurs : `echecs` ou `dames`. Le modèle n'est que le plateau (cases de 1 à 15 px, dessus à 1 px) ; les pièces sont dessinées par le jeu. `mon_bloc_objet.bbmodel` = l'item avec ses pièces |
| `casino` | Table de casino : `roulette`, `blackjack`, `poker`, `baccarat`, `craps` ou `grande_roue`. Cases, places et caméra viennent de `src/main/resources/fr/pandoramc/casino/<jeu>.json` ; cartes, jetons, bille et roue sont dessinés par le jeu |
| `catalogue_immobilier` | `true` : catalogue immobilier (biens et photos réglés par les agents et dans F6 › Systèmes › Immobilier) |
| `ouvert` | Bloc qui s'ouvre (coffre-fort…) : l'identifiant de sa version ouverte, ex. `"coffre_fort_ouvert"` |
| `composants` | Machine à composants : `{ "arret": id, "marche": id }` = les deux blocs (à l'arrêt, en marche) qui se remplacent |
| `armurier` | Établi d'armes : `{ "x": 8, "y": 15.5, "z": 6 }` = où l'arme en cours de montage est posée sur le modèle, en pixels |
| `code` | Avec `ouvert` : `true` = un pavé numérique demande un code à 4 chiffres pour l'ouvrir (choisi par celui qui le pose) |
| `enigme` | Avec `ouvert` : `true` = coffre énigme. Son code est tiré par le jeu et écrit sur un indice (`cadre` : photo, post-it, note, ardoise, graffiti) : accroupi + clic droit sur le coffre, puis clic droit sur l'indice (staff ou créatif). Un clic sur un 2e indice coupe le code en deux. Son loot, sa réapparition et le changement de code se règlent dans F6 › Systèmes › Loot |

**Bloc qui s'ouvre** : les deux modèles (fermé et ouvert) rangent les cubes de la porte dans un groupe (dossier Blockbench) nommé `porte`, dont l'origine est sur la charnière. Dans le modèle ouvert, ces cubes sont tournés autour de Y depuis cette origine (22,5° ou 45°). En jeu, un clic droit fait pivoter la porte et change de version ; cassé, le bloc ouvert redonne le bloc fermé.

Les collisions et le contour suivent les cubes du modèle, y compris ce qui dépasse sur les côtés (jusqu'à un bloc) et jusqu'à un bloc au-dessus.

Un cube avec « Light Emission » (Blockbench) reste éclairé dans le noir.

## Photos et cadres : `content/photos/` et `content/cadres/`

À chaque pose, le cadre photo tire au hasard une photo, un cadre et une taille.

- **Ajouter une photo** : un PNG dans `content/photos/paysage/` (76 x 60 pixels), `portrait/` (60 x 76) ou `carre/` (60 x 60), nommé en minuscules sans espace ni accent. Les pixels transparents laissent voir le fond du cadre (coin brûlé, bord mangé).
- **Ajouter un cadre** : `<style>_<paysage|portrait|carre>_<mur|pose>.bbmodel`, avec 2 textures : le cadre, puis une photo d'exemple que le jeu remplace. `_mur` est appuyé contre z = 16, `_pose` est debout et penché en arrière.
- **Ajouter un post-it, une note, une ardoise ou un graffiti** : un PNG dans `content/photos/postit/` (64 x 64), `note/` (64 x 80), `ardoise/` (96 x 64) ou `graffiti/` (128 x 96), avec un espace vide au milieu pour le code. Leurs modèles sont `content/cadres/indice_*.bbmodel`.

À la compilation, `./gradlew build` vérifie ces fichiers (message d'erreur en français si quelque chose cloche) et les range dans le mod.

## Tenues : `content/outfits/`

Une tenue = `ma_tenue.bbmodel` (modèle Blockbench, cubes et formes libres « mesh » acceptés, textures intégrées) + `ma_tenue.json` :

```json
{ "name": "Costard marron", "tab": "tenues", "pieces": { "chest": "Veste de costard", "legs": "Pantalon de costard" } }
```

Modélise la tenue autour d'un Steve (un groupe nommé `steve…`, ignoré : il sert de repère). Chaque morceau est accroché automatiquement à la partie du corps la plus proche (tête, torse, bras, jambes) et suit ses mouvements. La tenue est découpée en pièces, une par emplacement d'armure :

| Pièce | Item | Contient |
|---|---|---|
| `head` | `ma_tenue_tete` | ce qui est sur la tête |
| `chest` | `ma_tenue_haut` | torse et bras (une robe reste au torse) |
| `legs` | `ma_tenue_bas` | les jambes |
| `feet` | `ma_tenue_chaussures` | ce qui reste près du sol (chaussures) |

`pieces` (facultatif) donne un nom à chaque pièce, sinon : « Nom (haut) », « Nom (bas) »… `origin` (facultatif, `[x, y, z]`) : le point au sol entre les pieds du Steve, si le modèle n'a pas de Steve. Les éléments cachés dans Blockbench sont ignorés.

`piece` (facultatif, `head`, `chest`, `legs` ou `feet`) : toute la tenue dans un seul emplacement ; l'item s'appelle alors `ma_tenue`. `equipement` (facultatif, `gilet`, `collier`, `cagoule`, `sac` ou `montre`) : accessoire (gilet pare-balles, sac à dos, gants, médaille…) rangé dans cette case d'équipement et dessiné par-dessus les vêtements ; il s'écarte tout seul selon l'épaisseur du vêtement porté dessous. Un sac prend aussi `places` (2 à 8, places ajoutées à l'inventaire ; 0 pour un objet sans rangement). `reserve` (facultatif, pour un sac, un collier ou un gilet) : 1 ou 2 emplacements en plus où ne va qu'une sorte d'items, `"reserve": { "type": "soins", "places": 2 }` (types : `soins`, `munitions`, `chargeurs`). Un groupe nommé `os_head`, `os_body`, `os_right_arm`, `os_left_arm`, `os_right_leg` ou `os_left_leg` impose la partie du corps de ses éléments. `"normales": "modele"` (facultatif, conseillé pour les chaussures) : l'éclairage suit le sens des faces du modèle, sinon le dessus d'une chaussure sort trop sombre.

`armure` (facultatif) : points d'armure de la pièce, comme ceux de Minecraft (20 au total est le maximum utile). Sans cette ligne, un vêtement protège très peu (0,5 pour un haut ou un bas, 0,25 pour la tête ou les chaussures) et un accessoire pas du tout. Repères pour un haut ou un gilet : 0,75 à 1,5 épais, 2 à 3 rembourré, 3 à 5 armure, 5 à 8 gilet pare-balles. Pour une tenue en plusieurs pièces : `"armure": { "chest": 1.5, "legs": 1 }`. `matiere` (facultatif) : `tissu` (sans cette ligne), `cuir` (bon contre les lames, morsures et griffures), `rembourre` (bon contre les coups et les morsures), `blindage`, `pareballes` ou `casque`. Avec les points d'armure, elle donne le pourcentage arrêté de chaque type de dégâts. `protection` (facultatif) impose certains pourcentages : `"protection": { "morsure": 70, "chute": 12 }` (types : `balle`, `tranchant`, `contondant`, `morsure`, `griffure`, `chute`). Tout se change aussi en jeu dans F6 › Systèmes › Vêtements. `pare_balles` (facultatif, 0 à 90) : part des dégâts d'une balle arrêtée, en %, seulement là où la pièce couvre (gilet et haut : torse, casque et cagoule : tête, bas et chaussures : jambes).

Sous un vêtement, la 2e couche du skin est cachée pour ne pas passer à travers.
