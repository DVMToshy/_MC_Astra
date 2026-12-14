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

À la compilation, `./gradlew build` vérifie ces fichiers (message d'erreur en français si quelque chose cloche) et les range dans le mod.
