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

**Nourriture** (`"type": "food"`) :

```json
"food": {
  "nutrition": 6, "saturation": 0.8, "expiryDays": 3,
  "alwaysEdible": false, "fast": false, "drink": false,
  "effects": [ { "effect": "minecraft:speed", "level": 2, "duration": 30, "chance": 100 } ]
}
```

`nutrition` en demi-cuisses (0 à 20), `expiryDays` = péremption en jours de jeu (20 min chacun, 0 = jamais, 3 par défaut), `duration` en secondes, `chance` en %.

**Armes et outils** (`sword`, `pickaxe`, `axe`, `shovel`, `hoe`) :

```json
"tool": {
  "durability": 250, "damage": 6, "attackSpeed": 1.6,
  "miningSpeed": 6, "miningLevel": "iron", "enchantability": 14
}
```

`damage` et `attackSpeed` sont les valeurs affichées en jeu (pour une épée, `damage` est un entier). `miningLevel` : `wood`, `stone`, `iron`, `diamond` ou `netherite`.

**Loot** : `"loot": "nourriture"` range l'item (ou le bloc) dans une catégorie de `content/loot.json`. Pas encore utilisé en jeu : ça servira aux tables de loot (coffres, zombies…).

## Items en 3D

Un item peut avoir un modèle Blockbench à la place de l'image : `mon_item.bbmodel` à côté de `mon_item.json` (la texture doit être enregistrée dans le fichier, ce que fait Blockbench par défaut). Le build le convertit pour Minecraft : les formes libres (« mesh ») sont ignorées, les rotations arrondies à 22,5° près, et un modèle de plus de 3 blocs est réduit. Le cadrage est automatique : l'item est recentré et agrandi pour remplir sa case d'inventaire, avec une taille adaptée en main. Pour garder l'affichage réglé dans Blockbench à la place (armes par exemple), ajoute `"keepDisplay": true` dans le .json.

## Blocs : `content/blocks/`

Un bloc = `mon_bloc.json` + `mon_bloc.bbmodel` (modèle Blockbench). Il se pose tourné vers le joueur (la face « north » du modèle regarde le joueur) et se ramasse en le cassant.

| Champ | Valeurs |
|---|---|
| `name`, `description`, `tab`, `loot` | Comme pour les items |
| `hardness` | Solidité, 0 à 50 (1,5 par défaut, comme la pierre) |
| `sound` | `wood`, `stone`, `metal`, `wool` ou `glass` |
| `light` | Lumière émise, 0 à 15 |
| `collision` | `false` : on peut le traverser |

Les collisions suivent la forme du modèle, limitée à un bloc (un casier de 2,5 blocs de haut ne bloque que sur 1 bloc).

À la compilation, `./gradlew build` vérifie ces fichiers (message d'erreur en français si quelque chose cloche) et les range dans le mod.
