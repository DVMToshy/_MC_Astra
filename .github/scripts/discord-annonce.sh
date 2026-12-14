#!/usr/bin/env bash
# Publie une annonce (un "embed") dans le salon Discord relié au webhook.
# Utilisé par les workflows "Annonces Discord" et "Build".
#
# Variables attendues :
#   DISCORD_WEBHOOK_URL  secret du dépôt (Settings > Secrets and variables > Actions)
#   TITRE, LIEN, TEXTE   contenu de l'annonce
#   COULEUR              couleur de la barre à gauche (nombre décimal)
#   AUTEUR               (facultatif) pseudo GitHub affiché en bas
set -euo pipefail

if [ -z "${DISCORD_WEBHOOK_URL:-}" ]; then
  echo "::notice::Secret DISCORD_WEBHOOK_URL absent : aucune annonce Discord envoyée."
  exit 0
fi

# Discord limite la description d'un embed : on coupe proprement.
TEXTE="${TEXTE:-}"
if [ "${#TEXTE}" -gt 1800 ]; then
  TEXTE="${TEXTE:0:1800}…"
fi

PAYLOAD=$(jq -n \
  --arg titre "${TITRE:0:250}" \
  --arg lien "${LIEN:-}" \
  --arg texte "$TEXTE" \
  --arg auteur "${AUTEUR:-}" \
  --argjson couleur "${COULEUR:-5793266}" \
  '{
     username: "PandoraMC",
     allowed_mentions: { parse: [] },
     embeds: [ {
       title: $titre,
       url: (if $lien == "" then null else $lien end),
       description: $texte,
       color: $couleur,
       footer: (if $auteur == "" then null else { text: ("par " + $auteur) } end),
       timestamp: (now | todate)
     } ]
   } | del(.. | nulls)')

curl -sS --fail-with-body -H "Content-Type: application/json" -d "$PAYLOAD" "$DISCORD_WEBHOOK_URL"
echo "Annonce Discord envoyée : $TITRE"
