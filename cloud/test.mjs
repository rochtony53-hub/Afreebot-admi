// Test du Worker avec une base SQLite locale (node >= 22) qui imite l'API D1.
import { DatabaseSync } from 'node:sqlite';
import { readFileSync } from 'node:fs';
import worker from './worker.js';

const db = new DatabaseSync(':memory:');
db.exec(readFileSync(new URL('./schema.sql', import.meta.url), 'utf8'));
const DB = {
  prepare(sql) {
    let args = [];
    const st = {
      bind(...a) { args = a; return st; },
      async run() { const r = db.prepare(sql).run(...args); return { meta: { changes: Number(r.changes) } }; },
      async all() { return { results: db.prepare(sql).all(...args).map((x) => ({ ...x })) }; },
    };
    return st;
  },
};
const env = { DB, KEYS: 'tonia:KEYOWNER:owner, rabe:KEYRABE ,rasoa:KEYRASOA' };

let total = 0, fails = 0;
const check = (n, ok) => { total++; if (!ok) { fails++; console.log('ECHEC:', n); } };
const call = async (method, path, key, body) => {
  const r = await worker.fetch(new Request('https://x.test' + path, {
    method, headers: { ...(key ? { 'x-admin-key': key } : {}), 'content-type': 'application/json' },
    body: body ? JSON.stringify(body) : undefined,
  }), env);
  return { status: r.status, body: await r.json().catch(() => null) };
};

const day = Math.floor(Date.now() / 86400000);
const tok = (id, dev, days = 30, extra = {}) => ({ id, device: dev, until: day + days, units: 144, days, note: 'n', ...extra });

let r = await call('GET', '/api/me', null);
check('sans cle : 401', r.status === 401);
r = await call('GET', '/api/me', 'mauvaise');
check('mauvaise cle : 401', r.status === 401);
r = await call('GET', '/api/me', 'KEYOWNER');
check('owner', r.status === 200 && r.body.name === 'tonia' && r.body.role === 'owner');
r = await call('GET', '/api/me', 'KEYRABE');
check('admin (espaces ignores)', r.status === 200 && r.body.name === 'rabe' && r.body.role === 'admin');

r = await call('POST', '/api/token', 'KEYRABE', tok('aabbccdd11223344', 'A1B2-C3D4', 30));
check('enregistrement', r.status === 200 && r.body.added === true && r.body.name === 'rabe');
r = await call('POST', '/api/token', 'KEYRABE', tok('aabbccdd11223344', 'A1B2-C3D4', 30));
check('idempotent (meme id)', r.status === 200 && r.body.added === false);
await call('POST', '/api/token', 'KEYRABE', tok('0000000000000002', 'A1B2-C3D4', 7));
await call('POST', '/api/token', 'KEYRASOA', tok('0000000000000003', 'FFFF-0000', 90, { units: 138 }));
await call('POST', '/api/token', 'KEYOWNER', tok('0000000000000004', '1234-ABCD', 4));

for (const [n, body] of [
  ['id invalide', tok('zz', 'A1B2-C3D4')],
  ['device invalide', tok('0000000000000009', 'nimporte')],
  ['units invalide', tok('0000000000000009', 'A1B2-C3D4', 5, { units: 145 })],
  ['until invalide', { ...tok('0000000000000009', 'A1B2-C3D4'), until: 5 }],
]) { r = await call('POST', '/api/token', 'KEYRABE', body); check('refus : ' + n, r.status === 400); }
r = await call('POST', '/api/token', 'KEYRABE', tok('00000000000000aa', 'a1b2-c3d4', 3, { created: Date.now() + 10 * 86400000 }));
check('device en minuscules accepte, date future ramenee a maintenant', r.status === 200 && r.body.added === true);

r = await call('GET', '/api/summary?tz=180', 'KEYOWNER');
const by = Object.fromEntries(r.body.admins.map((a) => [a.admin, a]));
check('owner voit les 3 admins', Object.keys(by).length === 3 && by.rabe && by.rasoa && by.tonia);
check('rabe : 3 jetons, 40 jours', by.rabe.total === 3 && by.rabe.days === 30 + 7 + 3);
check('rasoa : 1 jeton, 90 jours', by.rasoa.total === 1 && by.rasoa.days === 90);
check('totaux', r.body.totals.total === 5 && r.body.totals.days === 40 + 90 + 4);
check("aujourd'hui", r.body.totals.today === 5 && r.body.admins.every((a) => a.today === a.total));
check('par jour', r.body.byDay.length === 3 && r.body.byDay[0].day === r.body.day);

check('owner : noms de tous les admins configures', JSON.stringify(r.body.names) === JSON.stringify(['tonia', 'rabe', 'rasoa']));
r = await call('GET', '/api/summary?tz=180', 'KEYRABE');
check('admin : seulement son nom', JSON.stringify(r.body.names) === JSON.stringify(['rabe']));
check('admin : voit seulement le sien', r.body.admins.length === 1 && r.body.admins[0].admin === 'rabe' && r.body.totals.total === 3);
r = await call('GET', '/api/summary?tz=180&admin=rasoa', 'KEYRABE');
check("admin ne peut pas demander un autre", r.body.admins.length === 1 && r.body.admins[0].admin === 'rabe');
r = await call('GET', '/api/summary?tz=180&admin=rasoa', 'KEYOWNER');
check('owner filtre un admin', r.body.admins.length === 1 && r.body.admins[0].admin === 'rasoa');

r = await call('GET', '/api/tokens?limit=50', 'KEYOWNER');
check('liste owner : 5', r.body.tokens.length === 5);
const a1 = r.body.tokens.find((t) => t.id === 'aabbccdd11223344');
check('liste : champs', a1 && a1.admin === 'rabe' && a1.device === 'A1B2-C3D4' && a1.days === 30 && a1.units === 144);
check('liste : device utilise 3 fois', a1.device_count === 3);
const h = r.body.tokens.find((t) => t.id === '0000000000000003');
check('liste : heure limite conservee', h.units === 138);
r = await call('GET', '/api/tokens', 'KEYRASOA');
check('liste admin : seulement ses jetons', r.body.tokens.length === 1 && r.body.tokens[0].admin === 'rasoa');
r = await call('GET', '/api/tokens?limit=2', 'KEYOWNER');
check('limite', r.body.tokens.length === 2);
r = await call('DELETE', '/api/tokens', 'KEYOWNER');
check('methode refusee', r.status === 405);
r = await call('GET', '/autre', 'KEYOWNER');
check('introuvable', r.status === 404);

// ---- empreinte de la cle de signature (fp) ----
r = await call('GET', '/api/summary?tz=180', 'KEYRABE');
check('pas de reference tant que le principal n\'a pas envoye d\'empreinte', r.body.ref_fp === '');
await call('POST', '/api/token', 'KEYOWNER', tok('00000000000000b1', '1234-ABCD', 4, { fp: 'bc74-f6a0' }));
await call('POST', '/api/token', 'KEYRABE', tok('00000000000000b2', 'A1B2-C3D4', 4, { fp: '1111-2222' }));
await call('POST', '/api/token', 'KEYRABE', tok('00000000000000b3', 'A1B2-C3D4', 4, { fp: 'pas valide' }));
r = await call('GET', '/api/summary?tz=180', 'KEYRABE');
check('reference = empreinte du principal', r.body.ref_fp === 'BC74-F6A0');
r = await call('GET', '/api/tokens?limit=50', 'KEYOWNER');
const fb2 = r.body.tokens.find((t) => t.id === '00000000000000b2');
const fb3 = r.body.tokens.find((t) => t.id === '00000000000000b3');
check('empreinte enregistree', fb2 && fb2.fp === '1111-2222');
check('empreinte invalide ignoree', fb3 && fb3.fp === '');

// ---- produits (AfreeBot / TurboBot), heures, reinitialisation ----
const mk = (schemaFilter) => {
  const d = new DatabaseSync(':memory:');
  let sql = readFileSync(new URL('./schema.sql', import.meta.url), 'utf8');
  if (schemaFilter) sql = sql.split('\n').filter(schemaFilter).join('\n').replace(/,([ \t]*(?:--[^\n]*)?\n\);)/, '$1');
  d.exec(sql);
  const e = { KEYS: env.KEYS, DB: { prepare(q) { let args = [];
    const st = { bind(...a) { args = a; return st; },
      async run() { const x = d.prepare(q).run(...args); return { meta: { changes: Number(x.changes) } }; },
      async all() { return { results: d.prepare(q).all(...args).map((x) => ({ ...x })) }; } };
    return st; } } };
  const cl = async (method, path, key, body) => {
    const x = await worker.fetch(new Request('https://x.test' + path, { method, headers: { 'x-admin-key': key, 'content-type': 'application/json' }, body: body ? JSON.stringify(body) : undefined }), e);
    return { status: x.status, body: await x.json().catch(() => null) };
  };
  return { cl, d };
};
{
  const { cl } = mk(null);
  r = await cl('POST', '/api/token', 'KEYRABE', tok('00000000000000d1', 'A1B2-C3D4', 30));
  check('produit par defaut : afree', r.status === 200 && r.body.added === true);
  r = await cl('POST', '/api/token', 'KEYRABE', tok('00000000000000d2', 'A1B2-C3D4', 0, { product: 'turbo', hours: 2, units: 40 }));
  check('turbo, 0 jour 2 heures', r.status === 200 && r.body.added === true);
  await cl('POST', '/api/token', 'KEYRASOA', tok('00000000000000d3', 'FFFF-0000', 0, { product: 'turbo', hours: 4, units: 60 }));
  await cl('POST', '/api/token', 'KEYRASOA', tok('00000000000000d4', 'FFFF-0000', 7, { product: 'turbo' }));
  await cl('POST', '/api/token', 'KEYOWNER', tok('00000000000000d5', '1234-ABCD', 90, { product: 'afree' }));
  r = await cl('POST', '/api/token', 'KEYRABE', tok('00000000000000d6', 'A1B2-C3D4', 1, { product: 'autre' }));
  check('produit inconnu refuse', r.status === 400);
  r = await cl('POST', '/api/token', 'KEYRABE', tok('00000000000000d7', 'A1B2-C3D4', 1, { hours: -1 }));
  check('heures negatives refusees', r.status === 400);

  r = await cl('GET', '/api/summary?tz=180', 'KEYOWNER');
  const by2 = Object.fromEntries(r.body.admins.map((a) => [a.admin, a]));
  check('total : 5 jetons, 37 jours... ', r.body.totals.total === 5 && r.body.totals.days === 30 + 0 + 0 + 7 + 90);
  check('total : 6 heures vendues', r.body.totals.hours === 6);
  check('rasoa : 2 jetons, 7 j + 4 h', by2.rasoa.total === 2 && by2.rasoa.days === 7 && by2.rasoa.hours === 4);
  check('par produit : afree 2 / turbo 3', r.body.products.afree.total === 2 && r.body.products.turbo.total === 3);
  check('par produit : turbo 7 j + 6 h', r.body.products.turbo.days === 7 && r.body.products.turbo.hours === 6);
  check('byProduct par admin', r.body.byProduct.some((x) => x.admin === 'rasoa' && x.product === 'turbo' && x.total === 2 && x.hours === 4));
  r = await cl('GET', '/api/tokens?limit=50', 'KEYOWNER');
  const d2 = r.body.tokens.find((t) => t.id === '00000000000000d2');
  check('liste : produit et heures', d2.product === 'turbo' && d2.hours === 2 && d2.days === 0 && d2.units === 40);

  r = await cl('POST', '/api/reset', 'KEYRABE', { confirm: 'RESET' });
  check('reinitialisation refusee a un admin ordinaire', r.status === 403);
  r = await cl('POST', '/api/reset', 'KEYRASOA', { confirm: 'RESET' });
  check('reinitialisation refusee a rasoa', r.status === 403);
  r = await cl('GET', '/api/summary?tz=180', 'KEYOWNER');
  check('rien n\'a ete supprime par les refus', r.body.totals.total === 5);
  r = await cl('POST', '/api/reset', 'KEYOWNER');
  check('reinitialisation sans confirmation refusee', r.status === 400);
  r = await cl('POST', '/api/reset', 'KEYOWNER', { confirm: 'oui' });
  check('mauvaise confirmation refusee', r.status === 400);
  r = await cl('GET', '/api/summary?tz=180', 'KEYOWNER');
  check('toujours 5 jetons', r.body.totals.total === 5);
  r = await cl('POST', '/api/reset', 'KEYOWNER', { confirm: 'RESET' });
  check('principal : remise a 0 (5 supprimes)', r.status === 200 && r.body.ok === true && r.body.deleted === 5);
  r = await cl('GET', '/api/summary?tz=180', 'KEYOWNER');
  check('compteurs a 0 pour tous', r.body.totals.total === 0 && r.body.totals.days === 0 && r.body.admins.length === 0 && r.body.products.turbo.total === 0);
  r = await cl('GET', '/api/summary?tz=180', 'KEYRABE');
  check('rabe aussi a 0', r.body.totals.total === 0);
  r = await cl('POST', '/api/token', 'KEYRABE', tok('00000000000000e1', 'A1B2-C3D4', 3));
  check('on peut recommencer apres la remise a 0', r.status === 200 && r.body.added === true);
}
{
  // base avec fp mais SANS product/hours (migration a moitie faite) : AfreeBot simple OK, TurboBot/heures en attente (500)
  const { cl } = mk((l) => !l.includes('product ') && !l.includes('hours '));
  r = await cl('POST', '/api/token', 'KEYRABE', tok('00000000000000f1', 'A1B2-C3D4', 5, { fp: 'BC74-F6A0' }));
  check('schema sans product : afree simple accepte', r.status === 200 && r.body.added === true);
  r = await cl('POST', '/api/token', 'KEYRABE', tok('00000000000000f2', 'A1B2-C3D4', 0, { product: 'turbo', hours: 2, units: 40 }));
  check('schema sans product : turbo refuse en 500 (reste en file d\'attente)', r.status === 500 && r.body.error === 'schema');
  r = await cl('POST', '/api/token', 'KEYRABE', tok('00000000000000f3', 'A1B2-C3D4', 0, { hours: 3, units: 50 }));
  check('schema sans hours : jeton a heures refuse en 500', r.status === 500);
  r = await cl('GET', '/api/summary?tz=180', 'KEYOWNER');
  check('schema sans product : resume OK (tout afree)', r.status === 200 && r.body.totals.total === 1 && r.body.products.afree.total === 1 && r.body.totals.hours === 0);
  r = await cl('GET', '/api/tokens', 'KEYOWNER');
  check('schema sans product : liste OK', r.status === 200 && r.body.tokens.length === 1);
}

// ---- ancien schema (sans colonne fp) : tout continue de marcher ----
const dbOld = new DatabaseSync(':memory:');
dbOld.exec(readFileSync(new URL('./schema.sql', import.meta.url), 'utf8').split('\n').filter((l) => !l.includes('fp ') && !l.includes('product ') && !l.includes('hours ')).join('\n').replace("created_at INTEGER NOT NULL,", "created_at INTEGER NOT NULL"));
const envOld = { KEYS: env.KEYS, DB: {
  prepare(sql) {
    let args = [];
    const st = { bind(...a) { args = a; return st; },
      async run() { const x = dbOld.prepare(sql).run(...args); return { meta: { changes: Number(x.changes) } }; },
      async all() { return { results: dbOld.prepare(sql).all(...args).map((x) => ({ ...x })) }; } };
    return st;
  } } };
const callOld = async (method, path, key, body) => {
  const x = await worker.fetch(new Request('https://x.test' + path, { method, headers: { 'x-admin-key': key, 'content-type': 'application/json' }, body: body ? JSON.stringify(body) : undefined }), envOld);
  return { status: x.status, body: await x.json().catch(() => null) };
};
r = await callOld('POST', '/api/token', 'KEYRABE', tok('00000000000000c1', 'A1B2-C3D4', 5, { fp: 'BC74-F6A0' }));
check('ancien schema : enregistrement quand meme', r.status === 200 && r.body.added === true);
r = await callOld('GET', '/api/tokens', 'KEYOWNER');
check('ancien schema : liste', r.status === 200 && r.body.tokens.length === 1);
r = await callOld('GET', '/api/summary?tz=180', 'KEYOWNER');
check('ancien schema : resume', r.status === 200 && r.body.totals.total === 1 && r.body.ref_fp === '');

console.log(`Cloud : ${total} verifications, ${fails} echec(s)`);
process.exit(fails ? 1 : 0);
