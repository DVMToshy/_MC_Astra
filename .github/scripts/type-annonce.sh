#!/usr/bin/env bash
# Choisit l'emote d'une annonce Discord d'après le titre de la PR (1er argument).
#   "Correctif interface : …"  -> 🎨 correctif d'interface
#   "Correctif : …"            -> 🐛 correctif de bug
#   "Nouveauté : …"            -> 🆕 nouveauté (force ce choix)
# Sans préfixe, on devine avec les mots du titre ; dans le doute, c'est une nouveauté.
# Affiche : EMOTE|COULEUR
set -euo pipefail
export LC_ALL=C.UTF-8

t="${1,,}"

BUG="🐛|15548997"
INTERFACE="🎨|10181046"
NOUVEAU="🆕|5793266"

MOTS_BUG="correctif|corrig|correction|bug|crash|plant(e|ait|aient)([^[:alpha:]]|$)|(^|[^[:alpha:]])(ne|n['’]).* plus([^[:alpha:]]|$)|: plus (de |d['’])"
MOTS_INTERFACE="interface|menu|écran|bouton|onglet|affichage|texte|bulle|badge|hud|inventaire|débord|chevauch"

if [[ $t =~ ^nouveauté ]]; then
  type="$NOUVEAU"
elif [[ $t =~ ^(correctif|correction)s?\ (de\ l[\'’]|d[\'’])?interface ]]; then
  type="$INTERFACE"
elif [[ $t =~ ^(correctif|correction|fix) ]]; then
  type="$BUG"
elif [[ $t =~ \+\ correctif ]]; then
  type="$NOUVEAU"   # nouveauté qui embarque aussi un correctif
elif [[ $t =~ $MOTS_BUG ]]; then
  if [[ $t =~ $MOTS_INTERFACE ]]; then type="$INTERFACE"; else type="$BUG"; fi
else
  type="$NOUVEAU"
fi

printf '%s\n' "$type"
