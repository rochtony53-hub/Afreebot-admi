# AfreeBot Admin

Application Android **réservée à l'administrateur** : elle fabrique les **jetons de licence** d'AfreeBot.
Elle ne fait rien d'autre. (Dépôt `Afreebot-admi`, à garder **privé**.)

## Mise en route (une seule fois)

1. Poussez ce dépôt sur GitHub, puis `bash setup-signing.sh` dans Termux (clé de signature de l'APK + secrets).
2. Installez l'APK (artefact `afreebot-admin-debug`). Au premier lancement, l'application crée une **paire de clés**
   ECDSA P-256 qui reste sur ce téléphone.
3. **Clé de signature → Copier la commande Termux**, puis collez-la dans Termux : elle installe la clé **publique**
   dans le dépôt AfreeBot (`app/src/main/assets/license_pubkey.txt`) et pousse. AfreeBot est reconstruit avec la clé.
4. **Clé de signature → Sauvegarder la clé privée** : rangez le texte copié en lieu sûr (Messages enregistrés,
   gestionnaire de mots de passe). Sans lui, un téléphone perdu = nouvelle clé = AfreeBot à reconstruire.

## Fabriquer un jeton

1. Choisissez le **type** :
   - **Durée après activation** : 4 j / 7 j / 30 j / 90 j ou n'importe quel nombre de jours (1 à 3650) ;
   - **Date limite** : le jeton cesse de marcher après un jour choisi (inclus), pour tous les téléphones, nouveaux ou
     déjà activés. Idéal pour un jeton partagé à plusieurs. Raccourcis : fin du mois, fin du mois +1, fin d'année.
2. (Facultatif) une note sur le client, et son **code appareil** (affiché dans AfreeBot, écran Licence) pour lier le jeton
   à son téléphone.
3. **GÉNÉRER LE JETON** : il est copié automatiquement. **ENVOYER** ouvre WhatsApp/SMS avec un message prêt à l'emploi.

Règles (appliquées par AfreeBot) :
- jeton à **durée** : les jours **commencent à l'activation** (jamais utilisé = n'expire pas), usage unique par téléphone,
  cumul des jours si une licence court encore ;
- jeton à **date limite** : valable jusqu'à la date, quelle que soit l'activation ; le ressaisir ne rallonge rien ;
- un jeton lié à un appareil est refusé sur un autre téléphone.

Les jetons à date limite exigent AfreeBot **1.6.0 ou plus** (les versions plus anciennes affichent « jeton illisible »).

**Vérifier un jeton** (support) : contrôle qu'il est authentique, sa durée et s'il est lié à un appareil.

## Sécurité

- Un jeton est signé avec la clé privée ; AfreeBot ne contient que la clé publique : il vérifie, il ne peut pas fabriquer.
- Ne partagez jamais la sauvegarde `AFB1:…` ni cet APK.
- Les jetons déjà envoyés restent valides si vous effacez l'historique.

## Tests

`bash tests/run-tests.sh` (format, signature, falsification, saisie humaine). Lancé aussi par GitHub Actions.
