#!/usr/bin/env bash
# Choisit l'emote d'une annonce Discord d'après le titre de la PR (1er argument).
#   "Correctif interface : …"  -> 🎨 correctif d'interface
#   "Correctif : …"            -> 🐛 correctif de bug
#   "Modification : …"         -> 🔧 changement d'un ajout existant (ou "Amélioration : …")
#   "Nouveauté : …"            -> 🆕 nouveauté (force ce choix)
# Sans préfixe, on devine avec les mots du titre ; dans le doute, c'est une nouveauté.
# Affiche : EMOTE|COULEUR
set -euo pipefail
export LC_ALL=C.UTF-8

t="${1,,}"

BUG="🐛|15548997"
INTERFACE="🎨|10181046"
MODIF="🔧|15105570"
NOUVEAU="🆕|5793266"

MOTS_BUG="correctif([^s]|$)|corrig|correction|bug|crash|plant(e|ait|aient)([^[:alpha:]]|$)|(^|[^[:alpha:]])(ne|n['’]).* plus([^[:alpha:]]|$)|: plus (de |d['’])"
MOTS_MODIF="modification|modifié|amélior|refait|refonte|retouché|(^|[^[:alpha:]])plus (grand|gros|petit|large|haut|lisse|fin|fluide|rapide|réaliste|naturel|propre|court|proche|net)"
MOTS_INTERFACE="interface|menu|écran|bouton|onglet|affichage|texte|bulle|badge|hud|inventaire|débord|chevauch"

if [[ $t =~ ^nouveauté ]]; then
  type="$NOUVEAU"
elif [[ $t =~ ^(modification|amélioration) ]]; then
  type="$MODIF"
elif [[ $t =~ ^(correctif|correction)s?\ (de\ l[\'’]|d[\'’])?interface ]]; then
  type="$INTERFACE"
elif [[ $t =~ ^(correctif|correction|fix) ]]; then
  type="$BUG"
elif [[ $t =~ \+\ correctif ]]; then
  type="$NOUVEAU"   # nouveauté qui embarque aussi un correctif
elif [[ $t =~ $MOTS_BUG ]]; then
  if [[ $t =~ $MOTS_INTERFACE ]]; then type="$INTERFACE"; else type="$BUG"; fi
elif [[ $t =~ $MOTS_MODIF ]]; then
  type="$MODIF"
else
  type="$NOUVEAU"
fi

printf '%s\n' "$type"
