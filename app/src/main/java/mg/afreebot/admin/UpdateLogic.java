package mg.afreebot.admin;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Mise a jour en ligne (OTA) : logique PURE (sans Android), testable sur JVM.
 *
 * L'administrateur publie un fichier update.json (a la racine du depot GitHub, branche main).
 * Il est SIGNE (ECDSA P-256 / SHA-256, meme cle que les jetons de licence) : l'application
 * ne propose une mise a jour que si la signature est valide, si le produit correspond, si la
 * version est plus recente et si l'adresse de telechargement est celle des "releases" du depot.
 * Apres telechargement, la taille et l'empreinte SHA-256 du fichier sont verifiees avant l'installation.
 */
final class UpdateLogic {
    static final String OWNER = "rochtony53-hub";
    static final String CANON_TAG = "afb-update-v1";
    static final int MAX_JSON = 8000;
    static final int MAX_NOTES = 1500;
    static final long MAX_SIZE = 200L * 1024L * 1024L;

    // Resultats de check()
    static final int OK = 0;
    static final int BAD_FIELDS = 1;
    static final int WRONG_PRODUCT = 2;
    static final int NOT_NEWER = 3;
    static final int BAD_URL = 4;

    private UpdateLogic() {}

    static final class Manifest {
        String product = "";
        int versionCode;
        String versionName = "";
        String url = "";
        String sha256 = "";
        long size;
        String notes = "";
        String published = "";
        String sig = "";
    }

    // ------------------------------------------------------------------ lecture

    /** null si le texte n'est pas un update.json valide (forme seulement, pas la signature). */
    static Manifest parse(String text) {
        if (text == null || text.length() > MAX_JSON) return null;
        try {
            Map<String, Object> m = flatObject(text);
            if (m == null) return null;
            Manifest r = new Manifest();
            r.product = str(m.get("product"));
            r.versionName = str(m.get("versionName"));
            r.url = str(m.get("url"));
            r.sha256 = str(m.get("sha256")).toLowerCase(java.util.Locale.ROOT);
            r.notes = str(m.get("notes"));
            r.published = str(m.get("published"));
            r.sig = str(m.get("sig"));
            Object vc = m.get("versionCode");
            Object sz = m.get("size");
            if (!(vc instanceof Double) || !(sz instanceof Double)) return null;
            double v = (Double) vc, s = (Double) sz;
            if (v < 1 || v > 100000000 || v != Math.floor(v)) return null;
            if (s < 1 || s > MAX_SIZE || s != Math.floor(s)) return null;
            r.versionCode = (int) v;
            r.size = (long) s;
            if (r.product.isEmpty() || r.versionName.isEmpty() || r.url.isEmpty() || r.sig.isEmpty()) return null;
            if (r.versionName.length() > 30 || r.product.length() > 30) return null;
            if (!isHex64(r.sha256)) return null;
            if (r.notes.length() > MAX_NOTES) r.notes = r.notes.substring(0, MAX_NOTES);
            return r;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String str(Object o) { return o instanceof String ? (String) o : ""; }

    static boolean isHex64(String s) {
        if (s == null || s.length() != 64) return false;
        for (int i = 0; i < 64; i++) {
            char c = s.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) return false;
        }
        return true;
    }

    // ------------------------------------------------------------------ signature

    /** Texte exact qui est signe (champs separes par un saut de ligne). */
    static String canonical(Manifest m) {
        return CANON_TAG + "\n" + m.product + "\n" + m.versionCode + "\n" + m.versionName + "\n"
                + m.url + "\n" + m.sha256 + "\n" + m.size + "\n"
                + sha256Hex(m.notes.getBytes(StandardCharsets.UTF_8));
    }

    static boolean verify(PublicKey pub, Manifest m) {
        if (pub == null || m == null) return false;
        try {
            byte[] raw = b64decode(m.sig);
            if (raw == null || raw.length != 64) return false;
            Signature s = Signature.getInstance("SHA256withECDSA");
            s.initVerify(pub);
            s.update(canonical(m).getBytes(StandardCharsets.UTF_8));
            return s.verify(LicenseCodec.rawToDer(raw));
        } catch (GeneralSecurityException | RuntimeException e) {
            return false;
        }
    }

    // ------------------------------------------------------------------ controle

    /** Prefixe obligatoire de l'adresse de telechargement pour un depot. */
    static String urlPrefix(String repo) {
        return "https://github.com/" + OWNER + "/" + repo + "/releases/download/";
    }

    static boolean urlOk(String url, String repo) {
        if (url == null || url.length() > 300 || !url.startsWith(urlPrefix(repo))) return false;
        if (url.length() <= urlPrefix(repo).length()) return false;
        for (int i = 0; i < url.length(); i++) {
            char c = url.charAt(i);
            if (c <= ' ' || c >= 127 || c == '\\' || c == '"' || c == '<' || c == '>') return false;
        }
        return !url.contains("..") && !url.contains("?") && !url.contains("#");
    }

    /** Controles hors signature : produit, version plus recente, adresse. */
    static int check(Manifest m, String product, int currentCode, String repo) {
        if (m == null) return BAD_FIELDS;
        if (!product.equals(m.product)) return WRONG_PRODUCT;
        if (!urlOk(m.url, repo)) return BAD_URL;
        if (m.versionCode <= currentCode) return NOT_NEWER;
        return OK;
    }

    /** Le fichier telecharge correspond-il a ce qui est annonce ? */
    static boolean fileMatches(Manifest m, long length, String sha256Hex) {
        return m != null && length == m.size && sha256Hex != null && sha256Hex.equalsIgnoreCase(m.sha256);
    }

    /** Faut-il interroger le serveur maintenant ? */
    static boolean dueForCheck(long lastCheckMs, long nowMs, long everyMs, boolean force) {
        if (force) return true;
        if (lastCheckMs <= 0) return true;
        if (nowMs < lastCheckMs) return true;       // horloge reculee
        return nowMs - lastCheckMs >= everyMs;
    }

    // ------------------------------------------------------------------ outils

    static String sha256Hex(byte[] data) {
        try {
            return hex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    static String hex(byte[] b) {
        char[] d = "0123456789abcdef".toCharArray();
        char[] o = new char[b.length * 2];
        for (int i = 0; i < b.length; i++) {
            o[i * 2] = d[(b[i] >> 4) & 15];
            o[i * 2 + 1] = d[b[i] & 15];
        }
        return new String(o);
    }

    /** Base64 standard (avec ou sans bourrage) ; null si invalide. */
    static byte[] b64decode(String s) {
        if (s == null) return null;
        String t = s.trim();
        while (t.endsWith("=")) t = t.substring(0, t.length() - 1);
        int n = t.length();
        if (n == 0 || n % 4 == 1) return null;
        byte[] out = new byte[n * 3 / 4];
        int acc = 0, bits = 0, o = 0;
        for (int i = 0; i < n; i++) {
            int c = t.charAt(i), v;
            if (c >= 'A' && c <= 'Z') v = c - 'A';
            else if (c >= 'a' && c <= 'z') v = c - 'a' + 26;
            else if (c >= '0' && c <= '9') v = c - '0' + 52;
            else if (c == '+') v = 62;
            else if (c == '/') v = 63;
            else return null;
            acc = (acc << 6) | v;
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                out[o++] = (byte) ((acc >> bits) & 0xFF);
            }
        }
        return o == out.length ? out : java.util.Arrays.copyOf(out, o);
    }

    // ------------------------------------------------------------------ mini lecteur JSON (objet plat)

    /** Objet JSON plat (chaines, nombres, booleens) ; null si le texte n'est pas exactement un objet. */
    static Map<String, Object> flat(String text) {
        if (text == null || text.length() > MAX_JSON) return null;
        try {
            return flatObject(text);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Map<String, Object> flatObject(String text) {
        Reader r = new Reader(text);
        r.ws();
        r.expect('{');
        Map<String, Object> m = new LinkedHashMap<>();
        r.ws();
        if (r.peek() == '}') { r.i++; }
        else {
            while (true) {
                r.ws();
                String k = r.string();
                r.ws();
                r.expect(':');
                r.ws();
                char c = r.peek();
                Object v;
                if (c == '"') v = r.string();
                else if (c == '-' || (c >= '0' && c <= '9')) v = r.number();
                else if (r.lit("true")) v = Boolean.TRUE;
                else if (r.lit("false")) v = Boolean.FALSE;
                else if (r.lit("null")) v = null;
                else throw new IllegalArgumentException("valeur");
                m.put(k, v);
                r.ws();
                char d = r.next();
                if (d == ',') continue;
                if (d == '}') break;
                throw new IllegalArgumentException("syntaxe");
            }
        }
        r.ws();
        if (r.i != text.length()) return null;
        return m;
    }

    private static final class Reader {
        final String s;
        int i;
        Reader(String s) { this.s = s; }
        void ws() { while (i < s.length() && (s.charAt(i) == ' ' || s.charAt(i) == '\n' || s.charAt(i) == '\r' || s.charAt(i) == '\t')) i++; }
        char peek() { if (i >= s.length()) throw new IllegalArgumentException("fin"); return s.charAt(i); }
        char next() { char c = peek(); i++; return c; }
        void expect(char c) { if (next() != c) throw new IllegalArgumentException("attendu " + c); }
        boolean lit(String w) { if (s.startsWith(w, i)) { i += w.length(); return true; } return false; }
        Double number() {
            int st = i;
            if (peek() == '-') i++;
            while (i < s.length() && "0123456789.eE+-".indexOf(s.charAt(i)) >= 0) i++;
            return Double.valueOf(s.substring(st, i));
        }
        String string() {
            expect('"');
            StringBuilder b = new StringBuilder();
            while (true) {
                char c = next();
                if (c == '"') break;
                if (c == '\\') {
                    char e = next();
                    switch (e) {
                        case 'n': b.append('\n'); break;
                        case 't': b.append('\t'); break;
                        case 'r': b.append('\r'); break;
                        case 'b': b.append('\b'); break;
                        case 'f': b.append('\f'); break;
                        case '/': b.append('/'); break;
                        case '\\': b.append('\\'); break;
                        case '"': b.append('"'); break;
                        case 'u':
                            if (i + 4 > s.length()) throw new IllegalArgumentException("u");
                            b.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                            i += 4;
                            break;
                        default: throw new IllegalArgumentException("echappement");
                    }
                } else {
                    if (c < ' ') throw new IllegalArgumentException("controle");
                    b.append(c);
                }
                if (b.length() > MAX_JSON) throw new IllegalArgumentException("long");
            }
            return b.toString();
        }
    }
}
