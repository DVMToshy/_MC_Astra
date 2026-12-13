# Contenu PandoraMC

Ce dossier contient les objets du serveur. Le plus simple est de les gérer avec la **plateforme** (`plateforme/index.html`), mais on peut aussi éditer les fichiers à la main.

Un objet = deux fichiers dans `content/items/` avec le même nom :

- `mon_objet.png` : l'image (carrée, 16×16 ou 32×32 conseillé, 512 px maximum)
- `mon_objet.json` :

```json
{
  "name": "Fragment de Pandora",
  "description": "Première ligne\nDeuxième ligne",
  "rarity": "rare",
  "stack": 16
}
```

| Champ | Obligatoire | Valeurs |
|---|---|---|
| `name` | oui | Nom affiché en jeu |
| `description` | non | Texte gris sous le nom (`\n` = nouvelle ligne) |
| `rarity` | non | `common` (blanc), `uncommon` (jaune), `rare` (cyan), `epic` (violet) |
| `stack` | non | Taille de pile, de 1 à 99 (64 par défaut) |
| `handheld` | non | `true` pour un objet tenu comme une arme ou un outil |

Le nom du fichier devient l'identifiant de l'objet en jeu (`pandoramc:mon_objet`, utilisable avec `/give`). **Ne le renomme pas** après publication : l'objet disparaîtrait des inventaires.

À la compilation, `./gradlew build` vérifie ces fichiers (message d'erreur en français si quelque chose cloche) et les range dans le mod. Les objets apparaissent dans l'onglet créatif **PandoraMC**.
