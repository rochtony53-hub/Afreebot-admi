package mg.afreebot.admin;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;

/**
 * Mise a jour en ligne : verification, telechargement et installation (Android).
 * Tout se passe depuis l'ecran (jamais dans le service d'accessibilite) ; chaque etape est protegee
 * par try/catch : une erreur affiche un message, elle ne fait jamais planter l'application.
 * Les messages ne sont pas ici : l'ecran traduit les codes (phase / erreur).
 */
final class UpdateManager {
    static final String PRODUCT = "admin-android";
    static final String REPO = "Afreebot-admi";
    static final String URL_MANIFEST = "https://raw.githubusercontent.com/" + UpdateLogic.OWNER + "/" + REPO + "/main/update.json";
    static final String ACTION_RESULT = "mg.afreebot.admin.UPDATE_RESULT";
    static final long EVERY_MS = 6L * 3600L * 1000L;

    // phases
    static final int IDLE = 0, CHECKING = 1, UPTODATE = 2, AVAILABLE = 3, DOWNLOADING = 4, INSTALLING = 5, ERROR = 6;
    // erreurs
    static final int E_NONE = 0, E_NET = 1, E_BAD = 2, E_NOKEY = 3, E_DL = 4, E_HASH = 5, E_PERM = 6, E_INSTALL = 7;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Object LOCK = new Object();

    static volatile int phase = IDLE;
    static volatile int error = E_NONE;
    static volatile String detail = "";
    static volatile int percent = 0;
    static volatile UpdateLogic.Manifest manifest;
    private static volatile boolean busy;
    private static volatile long phaseAt;

    private UpdateManager() {}

    // ------------------------------------------------------------------ preferences

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences("update_state", Context.MODE_PRIVATE);
    }

    static int currentCode(Context c) {
        try {
            android.content.pm.PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? (int) pi.getLongVersionCode() : pi.versionCode;
        } catch (Throwable t) {
            return Integer.MAX_VALUE;   // en cas de doute : ne rien proposer
        }
    }

    static int dismissedCode(Context c) { return sp(c).getInt("dismissed", 0); }
    static void dismiss(Context c, int code) { sp(c).edit().putInt("dismissed", code).apply(); }

    // ------------------------------------------------------------------ cle publique

    /** L'Admin verifie ses propres mises a jour avec SA cle publique (la meme qui signe update.json). */
    private static PublicKey publicKey(Context c) {
        try {
            AdminKeys k = new AdminKeys(c);
            return k.publicB64().isEmpty() ? null : k.publicKey();
        } catch (Throwable t) {
            return null;
        }
    }

    // ------------------------------------------------------------------ verification

    /** Interroge le depot (au plus toutes les 6 h sauf force). Ne bloque jamais l'appelant. */
    static void check(final Context ctx, final boolean force, final Runnable onDone) {
        final Context c = ctx.getApplicationContext();
        if (busy) return;
        if (phase == DOWNLOADING || phase == INSTALLING) return;
        if (!UpdateLogic.dueForCheck(sp(c).getLong("last_check", 0), System.currentTimeMillis(), EVERY_MS, force)) return;
        busy = true;
        set(CHECKING, E_NONE, "", 0);
        notifyUi(onDone);
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    String body = fetch(URL_MANIFEST + "?t=" + (System.currentTimeMillis() / 60000L));
                    sp(c).edit().putLong("last_check", System.currentTimeMillis()).apply();
                    if (body == null) {                       // 404 : rien n'est publie
                        manifest = null;
                        set(UPTODATE, E_NONE, "", 0);
                        return;
                    }
                    UpdateLogic.Manifest m = UpdateLogic.parse(body);
                    PublicKey pub = publicKey(c);
                    if (pub == null) { set(ERROR, E_NOKEY, "", 0); return; }
                    if (m == null || !UpdateLogic.verify(pub, m)) { set(ERROR, E_BAD, "", 0); return; }
                    int chk = UpdateLogic.check(m, PRODUCT, currentCode(c), REPO);
                    if (chk == UpdateLogic.NOT_NEWER || chk == UpdateLogic.WRONG_PRODUCT) {
                        manifest = null;
                        set(UPTODATE, E_NONE, "", 0);
                    } else if (chk != UpdateLogic.OK) {
                        set(ERROR, E_BAD, "", 0);
                    } else {
                        manifest = m;
                        set(AVAILABLE, E_NONE, "", 0);
                    }
                } catch (Throwable t) {
                    set(ERROR, E_NET, "", 0);
                } finally {
                    busy = false;
                    notifyUi(onDone);
                }
            }
        }, "update-check").start();
    }

    /** Corps de la reponse, ou null si 404. Leve une exception en cas d'erreur reseau. */
    private static String fetch(String url) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        try {
            h.setConnectTimeout(10000);
            h.setReadTimeout(15000);
            h.setUseCaches(false);
            h.setRequestProperty("Cache-Control", "no-cache");
            int code = h.getResponseCode();
            if (code == 404) return null;
            if (code != 200) throw new java.io.IOException("HTTP " + code);
            try (InputStream in = h.getInputStream()) {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[2048];
                int n;
                while ((n = in.read(buf)) > 0) {
                    bo.write(buf, 0, n);
                    if (bo.size() > UpdateLogic.MAX_JSON) throw new java.io.IOException("trop long");
                }
                return new String(bo.toByteArray(), StandardCharsets.UTF_8);
            }
        } finally {
            h.disconnect();
        }
    }

    // ------------------------------------------------------------------ telechargement + installation

    /** Telecharge, verifie puis lance l'installation. Appeler depuis l'ecran (bouton). */
    static void downloadAndInstall(final Context ctx, final Runnable onChange) {
        final Context c = ctx.getApplicationContext();
        final UpdateLogic.Manifest m = manifest;
        if (m == null || busy || phase == DOWNLOADING) return;
        if (phase == INSTALLING && System.currentTimeMillis() - phaseAt < 120000L) return;
        // Android demande d'autoriser "installer des applis inconnues" pour cette appli (une seule fois).
        if (Build.VERSION.SDK_INT >= 26 && !c.getPackageManager().canRequestPackageInstalls()) {
            try {
                Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + c.getPackageName()));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                c.startActivity(i);
            } catch (Throwable ignored) { }
            set(ERROR, E_PERM, "", 0);
            notifyUi(onChange);
            return;
        }
        busy = true;
        set(DOWNLOADING, E_NONE, "", 0);
        notifyUi(onChange);
        new Thread(new Runnable() {
            @Override public void run() {
                File f = null;
                try {
                    File dir = new File(c.getCacheDir(), "update");
                    if (!dir.isDirectory() && !dir.mkdirs()) throw new java.io.IOException("dossier");
                    File[] old = dir.listFiles();
                    if (old != null) for (File o : old) o.delete();
                    f = new File(dir, "update.apk");
                    String sha = download(m, f, onChange);
                    if (sha == null) { set(ERROR, E_DL, "", 0); return; }
                    if (!UpdateLogic.fileMatches(m, f.length(), sha)) {
                        f.delete();
                        set(ERROR, E_HASH, "", 0);
                        return;
                    }
                    set(INSTALLING, E_NONE, "", 100);
                    notifyUi(onChange);
                    install(c, f, m);
                } catch (Throwable t) {
                    if (f != null) f.delete();
                    set(ERROR, E_DL, String.valueOf(t.getMessage()), 0);
                } finally {
                    busy = false;
                    notifyUi(onChange);
                }
            }
        }, "update-download").start();
    }

    /** Retourne le SHA-256 du fichier telecharge, ou null en cas d'echec. */
    private static String download(UpdateLogic.Manifest m, File out, Runnable onChange) throws Exception {
        String url = m.url;
        HttpURLConnection h = null;
        for (int hop = 0; hop < 6; hop++) {
            if (!url.startsWith("https://")) return null;
            String host = new URL(url).getHost();
            if (!(host.equals("github.com") || host.endsWith(".github.com") || host.endsWith(".githubusercontent.com"))) return null;
            h = (HttpURLConnection) new URL(url).openConnection();
            h.setInstanceFollowRedirects(false);
            h.setConnectTimeout(15000);
            h.setReadTimeout(30000);
            int code = h.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = h.getHeaderField("Location");
                h.disconnect();
                h = null;
                if (loc == null) return null;
                url = new URL(new URL(url), loc).toString();
                continue;
            }
            if (code != 200) { h.disconnect(); return null; }
            break;
        }
        if (h == null) return null;
        try (InputStream in = h.getInputStream(); OutputStream os = new FileOutputStream(out)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[32768];
            long total = 0;
            int n, lastPct = -1;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > m.size) return null;           // plus gros que annonce : on arrete
                md.update(buf, 0, n);
                os.write(buf, 0, n);
                int pct = (int) (total * 100 / m.size);
                if (pct != lastPct) {
                    lastPct = pct;
                    percent = pct;
                    notifyUi(onChange);
                }
            }
            os.flush();
            return UpdateLogic.hex(md.digest());
        } finally {
            h.disconnect();
        }
    }

    private static void install(Context c, File apk, UpdateLogic.Manifest m) throws Exception {
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        p.setAppPackageName(c.getPackageName());
        p.setSize(apk.length());
        if (Build.VERSION.SDK_INT >= 31) {
            try { p.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED); } catch (Throwable ignored) { }
        }
        int id = pi.createSession(p);
        PackageInstaller.Session s = pi.openSession(id);
        try {
            try (InputStream in = new FileInputStream(apk); OutputStream os = s.openWrite("update.apk", 0, apk.length())) {
                byte[] buf = new byte[32768];
                int n;
                while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                s.fsync(os);
            }
            Intent i = new Intent(c, UpdateReceiver.class).setAction(ACTION_RESULT).setPackage(c.getPackageName());
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            PendingIntent pe = PendingIntent.getBroadcast(c, id, i, flags);
            s.commit(pe.getIntentSender());
        } catch (Throwable t) {
            try { s.abandon(); } catch (Throwable ignored) { }
            throw t;
        } finally {
            try { s.close(); } catch (Throwable ignored) { }
        }
    }

    /** Appele par UpdateReceiver avec le resultat du systeme. */
    static void onInstallResult(Context c, int status, String message) {
        if (status == PackageInstaller.STATUS_SUCCESS) {
            set(UPTODATE, E_NONE, "", 0);
        } else if (status == PackageInstaller.STATUS_FAILURE_ABORTED) {
            set(AVAILABLE, E_NONE, "", 0);                 // l'utilisateur a refuse : on peut recommencer
        } else {
            set(ERROR, E_INSTALL, message == null ? "" : message, 0);
        }
    }

    // ------------------------------------------------------------------ etat

    private static void set(int ph, int err, String det, int pct) {
        synchronized (LOCK) {
            phase = ph;
            phaseAt = System.currentTimeMillis();
            error = err;
            detail = det == null ? "" : det;
            percent = pct;
        }
    }

    private static void notifyUi(final Runnable r) {
        if (r != null) MAIN.post(r);
    }

    static boolean busy() { return busy; }
}
