# Compteur partagé des jetons (Cloudflare Workers + D1)

Permet au **principal** de voir tous les jetons créés par les autres admins (nombre, jours vendus, code appareil,
date/heure limite), par admin et par jour. Gratuit (offre gratuite Cloudflare), sans VPS.

Le serveur ne stocke **jamais le jeton** : seulement son identifiant, le code appareil, la date/heure limite, les jours
et la note. Il ne peut donc pas fabriquer de jeton. La clé de signature reste dans l'application Admin.

## Installation (depuis le tableau de bord Cloudflare, sans outil en ligne de commande)

1. **Base de données** : Storage & Databases → D1 → *Create database* → nom `afreebot-admin`.
   Ouvrez son onglet **Console**, collez le contenu de `schema.sql` et exécutez.
2. **Worker** : Workers & Pages → *Create* → *Hello World* → nom `afreebot-admin-cloud` → *Deploy*,
   puis *Edit code*, remplacez tout par le contenu de `worker.js` et *Deploy*.
3. **Liaison D1** : Worker → Settings → Bindings → *Add* → *D1 database* → variable **`DB`** → base `afreebot-admin`.
4. **Clés des admins** : Worker → Settings → Variables and Secrets → *Add* → type **Secret** → nom **`KEYS`**, valeur :

   ```
   tonia:CLE_DE_TONIA:owner,rabe:CLE_DE_RABE,rasoa:CLE_DE_RASOA
   ```
   - `nom:clé[:owner]` séparés par des virgules ; **owner** = principal (voit tout), les autres ne voient que leurs jetons.
   - Fabriquez chaque clé avec `openssl rand -hex 16` (Termux : `pkg install openssl`). Une clé par admin, jamais partagée.
5. Notez l'adresse du Worker : `https://afreebot-admin-cloud.<votre-compte>.workers.dev`.
6. Test : `curl -H "X-Admin-Key: CLE_DE_TONIA" https://afreebot-admin-cloud.<compte>.workers.dev/api/me`
   doit répondre `{"name":"tonia","role":"owner"}`.
7. Dans chaque application Admin (2.2 et plus) : carte **Équipe · compteur cloud** → *Réglages du cloud* →
   adresse + clé de cet admin → *Enregistrer et tester*.

Les autres admins doivent avoir **la même clé de signature** que le principal (carte « Clé » de l'Admin : sauvegarde /
restauration), sinon leurs jetons ne seront pas acceptés par AfreeBot.

## Changer / retirer un admin
Modifiez le secret `KEYS` (retirer une clé coupe l'accès immédiatement). Les jetons déjà enregistrés restent.

## Test local du Worker (facultatif, Node 22 ou plus)
```
node cloud/test.mjs
```
