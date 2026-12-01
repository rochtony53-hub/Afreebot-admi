#!/data/data/com.termux/files/usr/bin/bash
# Cree la cle de signature d AfreeBot Admin et l enregistre dans les secrets GitHub.
# A lancer UNE SEULE FOIS, depuis le dossier du projet, dans Termux.
set -euo pipefail
cd "$(dirname "$0")"

REPO="rochtony53-hub/Afreebot-admi"

command -v gh >/dev/null || { echo "gh introuvable : pkg install gh"; exit 1; }
command -v keytool >/dev/null || pkg install -y openjdk-21

WHO=$(gh api user --jq .login 2>/dev/null || true)
if [ "$WHO" != "rochtony53-hub" ]; then
  echo "Le compte gh actif est \"$WHO\". Lancez : gh auth switch -u rochtony53-hub"
  exit 1
fi

if [ -f app/afreebot-admin.keystore ]; then
  echo "app/afreebot-admin.keystore existe déjà : je ne l écrase pas."
  echo "Supprimez-le d abord si vous voulez vraiment en créer un nouveau."
  exit 1
fi

PASS=$(head -c 24 /dev/urandom | base64 | tr -d '=+/\n')
[ "${#PASS}" -ge 16 ] || { echo "Génération du mot de passe échouée"; exit 1; }

keytool -genkeypair -storetype PKCS12 -keystore app/afreebot-admin.keystore \
  -alias afreebotadmin -keyalg RSA -keysize 2048 -validity 10000 \
  -storepass "$PASS" -keypass "$PASS" \
  -dname "CN=AfreeBot Admin, O=AfreeBot, C=MG"

SIZE=$(stat -c%s app/afreebot-admin.keystore)
[ "$SIZE" -gt 1000 ] || { echo "Keystore invalide ($SIZE octets)"; exit 1; }

base64 -w0 app/afreebot-admin.keystore | gh secret set AFREEBOT_ADMIN_KEYSTORE_BASE64 --repo "$REPO"
printf "%s" "$PASS" | gh secret set AFREEBOT_ADMIN_KS_PASS --repo "$REPO"

# Sauvegarde (indispensable : sans elle, impossible de mettre l APK à jour)
DEST="$HOME/storage/shared/Download"
if [ -d "$DEST" ]; then
  cp app/afreebot-admin.keystore "$DEST/afreebot-admin.keystore"
  printf "alias: afreebotadmin\nmot de passe: %s\n" "$PASS" > "$DEST/afreebot-admin-keystore-motdepasse.txt"
  echo "Sauvegarde copiée dans Download/ (afreebot-admin.keystore + mot de passe)."
  echo "Mettez ces 2 fichiers en lieu sûr (Drive, Telegram Messages enregistrés), puis supprimez-les de Download."
else
  echo "Dossier Download introuvable : lancez termux-setup-storage puis copiez app/afreebot-admin.keystore à la main."
  echo "Mot de passe (à noter) : $PASS"
fi
echo "Terminé : secrets AFREEBOT_ADMIN_KEYSTORE_BASE64 et AFREEBOT_ADMIN_KS_PASS enregistrés dans $REPO."
