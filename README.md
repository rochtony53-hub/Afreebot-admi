# AfreeBot Admin

Application Android **réservée à l'administrateur** : elle fabrique les **jetons de licence** d'AfreeBot.
Elle ne fait rien d'autre. (Dépôt `Afreebot-admi`, à garder **privé**.)

## Version 2.6.1 : produit « TurboPR PC Win7 »

- Nouveau produit dans **Publier une mise à jour** : **TurboPR PC Win7 (Windows 7/8)**, à côté de **TurboPR PC (Windows 10/11)** (même dépôt `TurboPR-PC`, deux manifestes : `update.json` et `update-win7.json`, deux fichiers de release : `release.json` et `release-win7.json`).
- Aucun autre changement ; `cloud/` inchangé.

## Version 2.6.0 : PUBLIER les mises à jour en ligne

- RÉGLAGES → **Publier une mise à jour** : jeton GitHub (chiffré par le Keystore Android), choix du produit (AfreeBot, TurboBot, TurboPR PC, Admin, Admin PC), **Charger les versions** (releases GitHub), notes, **PUBLIER**.
- Publier = écrire `update.json` **signé** (votre clé) à la racine du dépôt du produit ; les applications le vérifient avec la clé publique intégrée, puis proposent la mise à jour.
- **Retirer la mise à jour publiée** supprime `update.json`.
- Carte **Mise à jour de l'Admin** : l'Admin se met à jour lui-même (vérifié avec sa propre clé).
- Le workflow crée une release GitHub `v<versionName>` (APK + release.json) ; changer `versionCode`/`versionName` à chaque version.
- Jeton GitHub : « fine-grained », dépôts concernés, droit **Contents : Read and write**. Jamais envoyé ailleurs que api.github.com.
- `cloud/` inchangé.

## Version 2.5.3 : nom affiché « Hotafa »
- Le nom affiché de l'admin technique `rabe` passe de « Jumjoy » à **« Hotafa »** (application seulement ; le serveur garde `rabe`). Rien d'autre ne change : clé de signature, jetons, `cloud/` identiques.

## Version 2.5.2 : jeton PUBLIC aussi pour AfreeBot
- En mode **Public · essai**, le choix **Produit** reste visible : **AfreeBot** (1.10.17 ou plus récent) ou **TurboBot** (1.6.0+). Le jeton public AfreeBot est un jeton sans code appareil, 30 jours au maximum, comme celui de TurboBot.
- Message à envoyer, fenêtre de confirmation, résumé, historique et « Vérifier un jeton » nomment le bon produit. Les versions d'AfreeBot avant 1.10.17 refusent toujours un jeton public.
- Toujours : jeton public non envoyé au cloud, non compté dans « jetons vendus » ; `cloud/worker.js` et D1 inchangés ; jetons personnels inchangés. Non testé sur un vrai téléphone.

## Version 2.5.1 : nouveau logo (bouclier + clé), plus de robot
- **Nouvelle icône** de l'application (écran d'accueil du téléphone) : un **bouclier dégradé bleu-violet avec une clé dorée**, sur fond bleu nuit. Elle remplace le robot. Icône adaptative (Android 8+), ronde, et monochrome (Android 13+ : bouclier + clé en un trait).
- Le **logo de l'en-tête** de l'application utilise le même bouclier (fichier `app_logo.png`, l'ancien `robot_logo.png` est supprimé). Sources : `branding/icon.svg` et `branding/icon-512.png` (l'ancien `robot.svg` est supprimé).
- Logo dessiné pour ce projet (aucune marque existante reproduite).
- Aucun changement des jetons, du serveur (`cloud/worker.js`, D1) ni de la clé de signature. Non testé sur un vrai téléphone.

## Version 2.5.0 : jeton PUBLIC (essai) pour tout téléphone, TurboBot
- Dans « Nouveau jeton », choisissez **Public · essai** : un jeton **sans code appareil**, valable sur **n'importe quel téléphone** jusqu'à une date limite
  (raccourcis Demain, +3 j, +7 j, +15 j, +30 j, sélecteur de date, heure limite facultative). **30 jours au maximum.**
- **TurboBot seulement** (1.6.0+, testé avec la logique de TurboBot 1.8.5). AfreeBot refuse les jetons publics, rien n'a été changé dans AfreeBot.
- Une fenêtre de confirmation rappelle que quiconque reçoit le jeton peut l'utiliser et le transmettre.
- **Pas de changement du serveur** : `cloud/worker.js` et D1 restent tels quels. Un jeton public n'est **pas envoyé au serveur** ni compté dans
  « jetons vendus » ; il reste dans l'historique local (étiquette « public · tout téléphone ») et dans le message à envoyer.
- « Vérifier un jeton » reconnaît un jeton public (accepté par TurboBot, refusé par AfreeBot).
- Un jeton personnel (lié au code appareil) se crée comme avant : choisissez « Personnel · 1 téléphone ».
- Tests : format du jeton public (v4 et v5, appareil 0000), plafond de 30 jours à toute heure de la journée.

## Version 2.4.0 : AfreeBot + TurboBot dans un seul admin, « 0 jour + heures », remise à 0
- **Deux produits, un admin, un serveur** : le choix « Produit » (AfreeBot / TurboBot) se fait en haut de « Nouveau jeton ».
  Le code appareil de TurboBot commence par `TB-` : le produit se règle tout seul quand on le colle. Un jeton AfreeBot ne marche pas
  dans TurboBot (et inversement) : le code appareil de chaque application est calculé différemment.
- **Durée = jours + heures** à partir de maintenant : `0 jour 2 heures`, `0 jour 4 heures` (essais), `30 jours`, `1 jour 6 heures`…
  Les essais comptent 0 jour dans les compteurs (+ les heures). Boutons rapides : 2 H, 4 H, 12 H, 4 J, 7 J, 30 J, 90 J.
- Les compteurs « jetons vendus » séparent AfreeBot / TurboBot et affichent les heures (ex. `7j+4h`).
- **Réinitialiser (remettre à 0)** : bouton rouge, réservé au PRINCIPAL (le serveur refuse les autres admins). Supprime les jetons vendus
  de tous les admins après confirmation (taper RESET). Les jetons déjà donnés aux clients restent valides.
- Réglages > Clé : une 2e commande Termux installe la même clé publique dans TurboBot.
- **Serveur à mettre à jour** (une seule fois) : nouveau `cloud/worker.js` + 2 commandes SQL (voir `cloud/README.md`).

## Version 2.3.0 : accueil + barre de navigation, panneaux colorés, alerte « clé différente »

- **Barre du bas** : ACCUEIL · HISTORIQUE · VÉRIFIER · RÉGLAGES. L'accueil garde la création d'un jeton et, dessous, les **panneaux colorés des jetons vendus** (un par admin ; le principal seul les voit). Historique, vérification, réglages du cloud, clé de signature et règles ont chacun leur onglet.
- Noms affichés : rabe → **Jumjoy**, rasoa → **Tsy Kivy R** (dans l'application seulement ; le serveur garde les noms techniques).
- **Alerte clé différente** : chaque jeton enregistré porte l'empreinte de la clé qui l'a signé. Un admin dont la clé n'est pas celle du principal reçoit une alerte rouge et **ne peut pas créer de jeton** (AfreeBot les refuserait : « Jeton invalide ») ; le principal voit en rouge les jetons signés avec une autre clé. Pour que cela fonctionne, mettez à jour `cloud/worker.js` et exécutez une fois `ALTER TABLE tokens ADD COLUMN fp TEXT NOT NULL DEFAULT '';` dans la console D1 (voir `cloud/schema.sql`).

## Version 2.2.2 : listes masquées par défaut

- La carte « Historique » est **masquée** par défaut (bouton AFFICHER / MASQUER, comme la carte Clé).
- Dans « Équipe · compteur cloud », la liste des jetons de chaque admin est **repliée** : on touche la carte de l'admin (▸ / ▾) pour l'ouvrir. Les totaux restent visibles.

## Version 2.2.1 : tableau des jetons vendus par admin (réservé au principal)

- Le principal voit **une carte par admin** (ex. roch, rakoto, rasoa) : nombre de jetons, jours vendus, aujourd'hui / ce mois, et la liste de leurs jetons (code appareil, jours, date/heure limite, note).
- Les admins ordinaires (rakoto, rasoa…) ne voient **aucun tableau** : seulement l'état de la connexion. Pour afficher aussi les admins qui n'ont encore vendu aucun jeton, redéployez le `cloud/worker.js` de cette version.

## Version 2.2 : heure limite + compteur cloud de l'équipe

- **Heure limite** : choisissez « jusqu'à 23h » (ou une autre heure, par tranche de 10 min) pour le dernier jour. Le jeton s'arrête à cette heure précise. Sans heure : jusqu'à minuit comme avant. Il faut **AfreeBot 1.9.22 ou plus** pour un jeton à heure limite.
- **Compteur cloud** (Cloudflare Workers + D1, dossier `cloud/` avec le mode d'emploi) : chaque jeton créé est enregistré (identifiant, code appareil, jours, date/heure limite, note ; jamais le jeton lui-même). Le principal voit les totaux par admin et par jour et la liste des jetons de tous les admins ; les autres admins ne voient que les leurs. Sans réseau, l'envoi est mis en attente puis repris.
- Nouvelle permission : INTERNET (uniquement vers votre Worker).

## Version 2.1 : jeton unique, lié à l'appareil, à date limite

- **Code appareil obligatoire** : le client le copie dans AfreeBot > Licence (« Code appareil »). Le jeton ne s'active que sur ce téléphone ; un autre téléphone le refuse. Plus de jeton public.
- **Toujours une date de fin absolue** : « Nombre de jours » calcule la date de fin à partir d'AUJOURD'HUI (jour de création) et l'écrit dans le jeton ; « Date limite » la choisit directement. Réinstaller AfreeBot ou effacer ses données ne redonne aucun jour ; après la date le jeton est refusé même sur un téléphone neuf.
- Renouvellement : créer un nouveau jeton (même code appareil, date plus lointaine). Exige **AfreeBot 1.9.19 ou plus**.
- « Vérifier un jeton » indique si le jeton est ACCEPTÉ ou REFUSÉ par le bot (ancien format, sans appareil).

## Version 2.0 : jetons de génération 2 et nouvelle interface

- **Génération 2** : l'Admin crée désormais des jetons de format `3` (durée) et `4` (date limite). **AfreeBot 1.9.18 et plus** n'accepte
  que ces jetons : les jetons distribués avant (format `1`/`2`) sont refusés avec le message « jeton d'une ancienne génération ».
  Une licence déjà activée sur un téléphone continue jusqu'à sa date de fin.
- Conséquence : un jeton de génération 2 n'est pas lisible par une ancienne version d'AfreeBot (« jeton illisible ») : le client doit
  d'abord mettre l'application à jour. Le message d'envoi (WhatsApp / SMS) le rappelle.
- **Vérifier un jeton** indique maintenant la génération (1 = ancien, refusé ; 2 = actuel).
- **Interface** reprise du style AfreeBot : coins coupés, néon, titres espacés ; statistiques (jetons créés, ce mois-ci, aujourd'hui) ;
  historique de 300 jetons avec recherche, étiquettes (durée / date / appareil lié / ancien), actions copier-envoyer-supprimer et export texte ;
  règles de la licence ; clé de signature repliable.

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

Tous les jetons créés par cette version (génération 2) exigent AfreeBot **1.9.18 ou plus** (les versions plus anciennes affichent « jeton illisible »).

**Vérifier un jeton** (support) : contrôle qu'il est authentique, sa durée et s'il est lié à un appareil.

## Sécurité

- Un jeton est signé avec la clé privée ; AfreeBot ne contient que la clé publique : il vérifie, il ne peut pas fabriquer.
- Ne partagez jamais la sauvegarde `AFB1:…` ni cet APK.
- Effacer l'historique ne change rien aux jetons déjà envoyés (ils restent valides tant qu'ils respectent les règles ci-dessus).

## Tests

`bash tests/run-tests.sh` (format, signature, falsification, saisie humaine). Lancé aussi par GitHub Actions.
