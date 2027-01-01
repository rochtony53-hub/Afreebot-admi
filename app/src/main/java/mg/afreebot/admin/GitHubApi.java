package mg.afreebot.admin;

import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Appels GitHub utilises pour publier une mise a jour (listes de releases, lecture / ecriture de update.json).
 * Le jeton n'est utilise que pour api.github.com (HTTPS) ; jamais journalise.
 * Toutes les methodes bloquent : a appeler hors du thread de l'ecran.
 */
final class GitHubApi {
    static final String BRANCH = "main";

    static final class Failure extends Exception {
        final int status;
        Failure(int status, String msg) { super(msg); this.status = status; }
    }

    static final class Release {
        String tag = "";
        boolean prerelease;
        String releaseJsonUrl = "";     // adresse du fichier release.json joint
    }

    static final class Remote {
        String sha = "";
        String content = "";
    }

    private final String token;

    GitHubApi(String token) { this.token = token == null ? "" : token.trim(); }

    private String call(String method, String url, String body) throws Failure {
        HttpURLConnection h = null;
        try {
            h = (HttpURLConnection) new URL(url).openConnection();
            h.setRequestMethod(method);
            h.setConnectTimeout(15000);
            h.setReadTimeout(30000);
            h.setRequestProperty("Accept", "application/vnd.github+json");
            h.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
            h.setRequestProperty("User-Agent", "AfreeBotAdmin");
            if (!token.isEmpty()) h.setRequestProperty("Authorization", "Bearer " + token);
            if (body != null) {
                h.setDoOutput(true);
                h.setRequestProperty("Content-Type", "application/json");
                try (OutputStream os = h.getOutputStream()) { os.write(body.getBytes(StandardCharsets.UTF_8)); }
            }
            int code = h.getResponseCode();
            InputStream in = code >= 400 ? h.getErrorStream() : h.getInputStream();
            String text = "";
            if (in != null) {
                try (InputStream i2 = in) {
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    byte[] buf = new byte[4096];
                    int n;
                    while ((n = i2.read(buf)) > 0) {
                        bo.write(buf, 0, n);
                        if (bo.size() > 2000000) break;
                    }
                    text = new String(bo.toByteArray(), StandardCharsets.UTF_8);
                }
            }
            if (code >= 400) throw new Failure(code, message(code, text));
            return text;
        } catch (Failure f) {
            throw f;
        } catch (Exception e) {
            throw new Failure(0, "Réseau : " + e.getClass().getSimpleName());
        } finally {
            if (h != null) h.disconnect();
        }
    }

    private static String message(int code, String text) {
        String m = "";
        try { m = new JSONObject(text).optString("message", ""); } catch (Exception ignored) { }
        if (code == 401) return "Jeton GitHub refusé (expiré ou faux).";
        if (code == 403) return "Accès refusé : le jeton n'a pas le droit « Contents : Read and write » sur ce dépôt. " + m;
        if (code == 404) return "Introuvable (dépôt non autorisé pour ce jeton ?). " + m;
        if (code == 409 || code == 422) return "Conflit : " + m;
        return "GitHub " + code + " " + m;
    }

    /** Releases recentes du depot (les plus recentes d'abord). */
    List<Release> listReleases(String repo, String assetName) throws Failure {
        String t = call("GET", "https://api.github.com/repos/" + UpdateLogic.OWNER + "/" + repo + "/releases?per_page=12", null);
        List<Release> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(t);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                if (o.optBoolean("draft", false)) continue;
                Release r = new Release();
                r.tag = o.optString("tag_name", "");
                r.prerelease = o.optBoolean("prerelease", false);
                JSONArray as = o.optJSONArray("assets");
                if (as != null) {
                    for (int j = 0; j < as.length(); j++) {
                        JSONObject x = as.getJSONObject(j);
                        if (assetName.equals(x.optString("name"))) r.releaseJsonUrl = x.optString("browser_download_url", "");
                    }
                }
                if (!r.tag.isEmpty() && !r.releaseJsonUrl.isEmpty()) out.add(r);
            }
        } catch (Exception e) {
            throw new Failure(0, "Réponse GitHub illisible.");
        }
        return out;
    }

    /** Contenu d'un fichier joint a une release (release.json) : adresse github.com seulement. */
    String fetchAsset(String url) throws Failure {
        if (!url.startsWith("https://github.com/" + UpdateLogic.OWNER + "/")) throw new Failure(0, "Adresse refusée.");
        // l'adresse redirige vers un autre serveur GitHub : suivi manuel, sans envoyer le jeton
        String cur = url;
        for (int hop = 0; hop < 5; hop++) {
            HttpURLConnection h = null;
            try {
                h = (HttpURLConnection) new URL(cur).openConnection();
                h.setInstanceFollowRedirects(false);
                h.setConnectTimeout(15000);
                h.setReadTimeout(30000);
                h.setRequestProperty("User-Agent", "AfreeBotAdmin");
                int code = h.getResponseCode();
                if (code >= 300 && code < 400) {
                    String loc = h.getHeaderField("Location");
                    if (loc == null) throw new Failure(code, "Redirection sans adresse.");
                    cur = new URL(new URL(cur), loc).toString();
                    String host = new URL(cur).getHost();
                    if (!cur.startsWith("https://") || !(host.equals("github.com") || host.endsWith(".githubusercontent.com") || host.endsWith(".github.com"))) {
                        throw new Failure(0, "Redirection refusée.");
                    }
                    continue;
                }
                if (code != 200) throw new Failure(code, "release.json : HTTP " + code);
                try (InputStream in = h.getInputStream()) {
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    byte[] buf = new byte[2048];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        bo.write(buf, 0, n);
                        if (bo.size() > 20000) throw new Failure(0, "release.json trop long.");
                    }
                    return new String(bo.toByteArray(), StandardCharsets.UTF_8);
                }
            } catch (Failure f) {
                throw f;
            } catch (Exception e) {
                throw new Failure(0, "Réseau : " + e.getClass().getSimpleName());
            } finally {
                if (h != null) h.disconnect();
            }
        }
        throw new Failure(0, "Trop de redirections.");
    }

    /** update.json actuellement publie, ou null s'il n'y en a pas. */
    Remote getUpdateFile(String repo, String file) throws Failure {
        try {
            String t = call("GET", contentsUrl(repo, file) + "?ref=" + BRANCH, null);
            JSONObject o = new JSONObject(t);
            Remote r = new Remote();
            r.sha = o.optString("sha", "");
            r.content = new String(Base64.decode(o.optString("content", "").replace("\n", ""), Base64.DEFAULT), StandardCharsets.UTF_8);
            return r;
        } catch (Failure f) {
            if (f.status == 404 && f.getMessage().startsWith("Introuvable")) {
                // 404 peut aussi vouloir dire "depot interdit" : on distingue en lisant le depot lui-meme
                call("GET", "https://api.github.com/repos/" + UpdateLogic.OWNER + "/" + repo, null);
                return null;
            }
            throw f;
        } catch (Exception e) {
            throw new Failure(0, "Réponse GitHub illisible.");
        }
    }

    void putUpdateFile(String repo, String file, String content, String message, String shaOrEmpty) throws Failure {
        try {
            JSONObject b = new JSONObject();
            b.put("message", message);
            b.put("branch", BRANCH);
            b.put("content", Base64.encodeToString(content.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP));
            if (!shaOrEmpty.isEmpty()) b.put("sha", shaOrEmpty);
            call("PUT", contentsUrl(repo, file), b.toString());
        } catch (org.json.JSONException e) {
            throw new Failure(0, "Requête invalide.");
        }
    }

    void deleteUpdateFile(String repo, String file, String message, String sha) throws Failure {
        try {
            JSONObject b = new JSONObject();
            b.put("message", message);
            b.put("branch", BRANCH);
            b.put("sha", sha);
            call("DELETE", contentsUrl(repo, file), b.toString());
        } catch (org.json.JSONException e) {
            throw new Failure(0, "Requête invalide.");
        }
    }

    private static String contentsUrl(String repo, String file) {
        return "https://api.github.com/repos/" + UpdateLogic.OWNER + "/" + repo + "/contents/" + file;
    }
}
