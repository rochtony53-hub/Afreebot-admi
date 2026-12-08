package mg.afreebot.admin;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Compteur partage des jetons (serveur Cloudflare Workers + D1, voir le dossier cloud/).
 *
 * - Chaque jeton cree est envoye au serveur : identifiant, code appareil, date/heure limite, jours, note.
 *   Le jeton lui-meme n'est JAMAIS envoye : le serveur ne peut pas fabriquer de jeton.
 * - Si le reseau est coupe, les envois restent dans une file (memorisee dans le telephone) et repartent plus tard.
 * - Chaque admin a sa propre cle ; le role « owner » voit les jetons de tous les admins, les autres seulement les leurs.
 * Tous les appels reseau se font hors du thread principal.
 */
final class CloudSync {

    static final class Reply {
        final int status;      // 0 = pas de reseau
        final String body;
        Reply(int status, String body) { this.status = status; this.body = body; }
        boolean ok() { return status >= 200 && status < 300; }
    }

    private static final String FILE = "afreebot_admin_cloud";
    private static final int QUEUE_MAX = 500;
    private static final Object LOCK = new Object();

    private final SharedPreferences sp;

    CloudSync(Context c) {
        sp = c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    // ---------------- reglages ----------------

    String url() { return sp.getString("url", ""); }
    String key() { return sp.getString("key", ""); }
    String name() { return sp.getString("name", ""); }
    boolean isOwner() { return "owner".equals(sp.getString("role", "")); }
    boolean configured() { return !url().isEmpty() && !key().isEmpty(); }

    void saveConfig(String url, String key) {
        String u = url.trim();
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        sp.edit().putString("url", u).putString("key", key.trim()).remove("name").remove("role").apply();
    }

    void saveIdentity(String name, String role) {
        sp.edit().putString("name", name).putString("role", role).apply();
    }

    void clear() {
        sp.edit().clear().apply();
    }

    // ---------------- file d'attente ----------------

    int pending() {
        synchronized (LOCK) {
            try { return new JSONArray(sp.getString("queue", "[]")).length(); } catch (Throwable t) { return 0; }
        }
    }

    void enqueue(JSONObject rec) {
        synchronized (LOCK) {
            try {
                JSONArray q = new JSONArray(sp.getString("queue", "[]"));
                q.put(rec);
                JSONArray out = new JSONArray();
                for (int i = Math.max(0, q.length() - QUEUE_MAX); i < q.length(); i++) out.put(q.get(i));
                sp.edit().putString("queue", out.toString()).apply();
            } catch (Throwable ignored) { }
        }
    }

    /** Envoie la file ; retourne le nombre restant. A appeler hors du thread principal. */
    int flush() {
        if (!configured()) return pending();
        while (true) {
            JSONObject first;
            synchronized (LOCK) {
                try {
                    JSONArray q = new JSONArray(sp.getString("queue", "[]"));
                    if (q.length() == 0) return 0;
                    first = q.getJSONObject(0);
                } catch (Throwable t) {
                    sp.edit().putString("queue", "[]").apply();
                    return 0;
                }
            }
            Reply r = request("POST", "/api/token", first.toString());
            boolean drop = r.ok() || r.status == 400;      // 400 = enregistrement invalide : inutile de reessayer
            if (!drop) return pending();                    // reseau coupe, cle refusee (401), serveur en panne : on garde
            synchronized (LOCK) {
                try {
                    JSONArray q = new JSONArray(sp.getString("queue", "[]"));
                    JSONArray out = new JSONArray();
                    for (int i = 1; i < q.length(); i++) out.put(q.get(i));
                    sp.edit().putString("queue", out.toString()).apply();
                } catch (Throwable ignored) { }
            }
        }
    }

    // ---------------- reseau ----------------

    Reply request(String method, String path, String body) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url() + path).openConnection();
            c.setRequestMethod(method);
            c.setConnectTimeout(8000);
            c.setReadTimeout(12000);
            c.setUseCaches(false);
            c.setRequestProperty("X-Admin-Key", key());
            c.setRequestProperty("Accept", "application/json");
            if (body != null) {
                byte[] data = body.getBytes(StandardCharsets.UTF_8);
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                c.setFixedLengthStreamingMode(data.length);
                try (OutputStream o = c.getOutputStream()) { o.write(data); }
            }
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            return new Reply(code, in == null ? "" : readAll(in));
        } catch (Throwable e) {
            return new Reply(0, "");
        } finally {
            if (c != null) {
                try { c.disconnect(); } catch (Throwable ignored) { }
            }
        }
    }

    private static String readAll(InputStream in) throws Exception {
        try (InputStream i = in) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = i.read(buf)) > 0 && bo.size() < 2_000_000) bo.write(buf, 0, n);
            return new String(bo.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
