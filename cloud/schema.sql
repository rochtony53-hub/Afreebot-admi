-- Base D1 « afreebot-admin » : un enregistrement par jeton cree (le jeton lui-meme n'est JAMAIS stocke,
-- seulement son identifiant, le code appareil et les dates : le serveur ne peut donc pas fabriquer de jeton).
CREATE TABLE IF NOT EXISTS tokens (
  id         TEXT PRIMARY KEY,               -- identifiant du jeton (hex)
  admin      TEXT NOT NULL,                  -- nom de l'admin qui l'a cree
  device     TEXT NOT NULL,                  -- code appareil du client, ex. A1B2-C3D4
  until_day  INTEGER NOT NULL,               -- dernier jour valable (jours depuis 1970-01-01)
  units      INTEGER NOT NULL DEFAULT 144,   -- heure limite en tranches de 10 min (144 = fin de journee)
  days       INTEGER NOT NULL DEFAULT 0,     -- nombre de jours vendus (de la creation a la date limite)
  note       TEXT NOT NULL DEFAULT '',
  created_at INTEGER NOT NULL,               -- ms epoch
  fp         TEXT NOT NULL DEFAULT '',       -- empreinte de la cle de signature de l'admin (ex. BC74-F6A0)
  product    TEXT NOT NULL DEFAULT 'afree',  -- 'afree' (AfreeBot) ou 'turbo' (TurboBot)
  hours      INTEGER NOT NULL DEFAULT 0      -- heures vendues en plus des jours (ex. essai « 0 jour 2 heures »)
);
CREATE INDEX IF NOT EXISTS idx_tokens_admin   ON tokens(admin, created_at);
CREATE INDEX IF NOT EXISTS idx_tokens_created ON tokens(created_at);
CREATE INDEX IF NOT EXISTS idx_tokens_device  ON tokens(device);

-- Base DEJA creee avant la version 2.3 ? Executez une seule fois :
-- ALTER TABLE tokens ADD COLUMN fp TEXT NOT NULL DEFAULT '';
-- Base DEJA creee avant la version 2.4 (produits + heures) ? Executez une seule fois, UNE ligne a la fois :
-- ALTER TABLE tokens ADD COLUMN product TEXT NOT NULL DEFAULT 'afree';
-- ALTER TABLE tokens ADD COLUMN hours INTEGER NOT NULL DEFAULT 0;
