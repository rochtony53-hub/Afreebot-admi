// AfreeBot Admin : compteur partage des jetons (Cloudflare Workers + D1).
//
// Variable (secret) KEYS : "nom:cle:owner,nom2:cle2,nom3:cle3"
//   - chaque admin a sa propre cle ; le role « owner » voit tout, les autres ne voient que leurs jetons.
// Liaison D1 : DB.
//
// Routes (en-tete X-Admin-Key obligatoire) :
//   GET  /api/me                       -> { name, role }
//   POST /api/token                    -> enregistre un jeton cree (idempotent sur id)
//   GET  /api/summary?tz=180           -> totaux par admin / par jour
//   GET  /api/tokens?limit=200&admin=  -> liste detaillee (plus recent d'abord)

const MAX_LIMIT = 500;

function json(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store' },
  });
}

export function parseKeys(raw) {
  const out = [];
  for (const part of String(raw || '').split(',')) {
    const p = part.trim().split(':').map((x) => x.trim());
    if (p.length >= 2 && p[0] && p[1]) out.push({ name: p[0], key: p[1], role: p[2] === 'owner' ? 'owner' : 'admin' });
  }
  return out;
}

function sameText(a, b) {
  if (a.length !== b.length) return false;
  let d = 0;
  for (let i = 0; i < a.length; i++) d |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return d === 0;
}

export function authenticate(request, env) {
  const key = request.headers.get('x-admin-key') || '';
  if (!key) return null;
  let found = null;
  for (const k of parseKeys(env.KEYS)) if (sameText(k.key, key)) found = k;
  return found;
}

function intIn(v, lo, hi) {
  const n = Number(v);
  return Number.isInteger(n) && n >= lo && n <= hi ? n : null;
}

async function saveToken(request, env, who) {
  let b;
  try { b = await request.json(); } catch (e) { return json({ error: 'json' }, 400); }
  const id = String(b.id || '').toLowerCase();
  const device = String(b.device || '').toUpperCase();
  if (!/^[0-9a-f]{8,32}$/.test(id)) return json({ error: 'id' }, 400);
  if (!/^[0-9A-F]{4}-[0-9A-F]{4}$/.test(device)) return json({ error: 'device' }, 400);
  const until = intIn(b.until, 18262, 18262 + 65535);
  const units = intIn(b.units ?? 144, 1, 144);
  const days = intIn(b.days ?? 0, 0, 100000);
  if (until === null || units === null || days === null) return json({ error: 'valeurs' }, 400);
  const note = String(b.note || '').slice(0, 120);
  const now = Date.now();
  let created = Number(b.created);
  if (!Number.isFinite(created) || created <= 0 || created > now + 86400000) created = now;
  const fp = /^[0-9A-F]{4}-[0-9A-F]{4}$/.test(String(b.fp || '').toUpperCase()) ? String(b.fp).toUpperCase() : '';
  let r;
  try {
    r = await env.DB.prepare(
      'INSERT OR IGNORE INTO tokens (id, admin, device, until_day, units, days, note, created_at, fp) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)'
    ).bind(id, who.name, device, until, units, days, note, created, fp).run();
  } catch (e) {
    // base sans la colonne fp (ancien schema) : on enregistre quand meme, sans empreinte
    r = await env.DB.prepare(
      'INSERT OR IGNORE INTO tokens (id, admin, device, until_day, units, days, note, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)'
    ).bind(id, who.name, device, until, units, days, note, created).run();
  }
  return json({ ok: true, name: who.name, role: who.role, added: !!(r.meta && r.meta.changes) });
}

function scope(who, wanted) {
  // proprietaire : tout (ou l'admin demande) ; autre : seulement soi-meme
  if (who.role === 'owner') return wanted ? wanted : null;
  return who.name;
}

async function summary(url, env, who) {
  const tz = intIn(url.searchParams.get('tz') || 0, -840, 840) ?? 0;
  const only = scope(who, url.searchParams.get('admin'));
  const off = tz * 60;                                   // secondes
  const where = only ? 'WHERE admin = ?1' : '';
  const bind = (st) => (only ? st.bind(only) : st);
  const todayExpr = `strftime('%Y-%m-%d', created_at/1000 + ${off}, 'unixepoch')`;
  const nowDay = new Date(Date.now() + tz * 60000).toISOString().slice(0, 10);
  const monthPrefix = nowDay.slice(0, 7);

  const perAdmin = await bind(env.DB.prepare(
    `SELECT admin,
            COUNT(*) AS total,
            COALESCE(SUM(days),0) AS days,
            SUM(CASE WHEN ${todayExpr} = '${nowDay}' THEN 1 ELSE 0 END) AS today,
            SUM(CASE WHEN substr(${todayExpr},1,7) = '${monthPrefix}' THEN 1 ELSE 0 END) AS month,
            SUM(CASE WHEN substr(${todayExpr},1,7) = '${monthPrefix}' THEN days ELSE 0 END) AS month_days,
            MAX(created_at) AS last_at
       FROM tokens ${where} GROUP BY admin ORDER BY total DESC`)).all();

  const byDay = await bind(env.DB.prepare(
    `SELECT ${todayExpr} AS day, admin, COUNT(*) AS n, COALESCE(SUM(days),0) AS days
       FROM tokens ${where} GROUP BY day, admin ORDER BY day DESC LIMIT 120`)).all();

  const tot = (perAdmin.results || []).reduce((a, r) => {
    a.total += r.total; a.days += r.days; a.today += r.today; a.month += r.month; a.month_days += r.month_days; return a;
  }, { total: 0, days: 0, today: 0, month: 0, month_days: 0 });
  const names = who.role === 'owner' ? parseKeys(env.KEYS).map((k) => k.name) : [who.name];
  // empreinte de la cle de signature du principal (dernier jeton du principal) : les autres admins s'y comparent
  let refFp = '';
  try {
    const owners = parseKeys(env.KEYS).filter((k) => k.role === 'owner').map((k) => k.name);
    if (owners.length) {
      const q = `SELECT fp FROM tokens WHERE fp != '' AND admin IN (${owners.map(() => '?').join(',')}) ORDER BY created_at DESC LIMIT 1`;
      const x = await env.DB.prepare(q).bind(...owners).all();
      if (x.results && x.results.length) refFp = x.results[0].fp;
    }
  } catch (e) { refFp = ''; }
  return json({ role: who.role, name: who.name, day: nowDay, names, ref_fp: refFp, totals: tot, admins: perAdmin.results || [], byDay: byDay.results || [] });
}

async function list(url, env, who) {
  const limit = intIn(url.searchParams.get('limit') || 200, 1, MAX_LIMIT) ?? 200;
  const only = scope(who, url.searchParams.get('admin'));
  const build = (withFp) =>
    `SELECT t.id, t.admin, t.device, t.until_day, t.units, t.days, t.note, t.created_at${withFp ? ', t.fp' : ''},
            (SELECT COUNT(*) FROM tokens x WHERE x.device = t.device) AS device_count
       FROM tokens t ${only ? 'WHERE t.admin = ?1' : ''} ORDER BY t.created_at DESC LIMIT ${limit}`;
  let r;
  try {
    const st = env.DB.prepare(build(true));
    r = await (only ? st.bind(only) : st).all();
  } catch (e) {
    const st = env.DB.prepare(build(false));        // ancien schema sans colonne fp
    r = await (only ? st.bind(only) : st).all();
  }
  return json({ role: who.role, tokens: r.results || [] });
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (url.pathname === '/' ) return new Response('AfreeBot Admin cloud : OK', { status: 200 });
    if (!url.pathname.startsWith('/api/')) return json({ error: 'introuvable' }, 404);
    const who = authenticate(request, env);
    if (!who) return json({ error: 'cle invalide' }, 401);
    try {
      if (url.pathname === '/api/me' && request.method === 'GET') return json({ name: who.name, role: who.role });
      if (url.pathname === '/api/token' && request.method === 'POST') return await saveToken(request, env, who);
      if (url.pathname === '/api/summary' && request.method === 'GET') return await summary(url, env, who);
      if (url.pathname === '/api/tokens' && request.method === 'GET') return await list(url, env, who);
      return json({ error: 'methode' }, 405);
    } catch (e) {
      return json({ error: 'serveur', detail: String(e && e.message || e) }, 500);
    }
  },
};
