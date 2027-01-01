package mg.afreebot.admin;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.PrivateKey;
import java.security.Signature;
import java.util.Map;

/**
 * Cote ADMIN de la mise a jour en ligne (logique pure, testable sur JVM) :
 * construit le update.json a partir du release.json d'une release GitHub, puis le SIGNE.
 */
final class UpdatePublisher {
    private UpdatePublisher() {}

    /** Produits gerables : identifiant, depot, libelle. */
    static final String[][] PRODUCTS = {
            {"afreebot", "Afree-bot", "AfreeBot (Android)"},
            {"turbobot", "Turbobot", "TurboBot (Android)"},
            {"turbopr-pc", "TurboPR-PC", "TurboPR PC (Windows 10/11)"},
            {"turbopr-pc-win7", "TurboPR-PC", "TurboPR PC Win7 (Windows 7/8)"},
            {"admin-android", "Afreebot-admi", "Admin (Android)"},
            {"admin-pc", "Afreebot-admin-pc", "Admin PC (Windows)"},
    };

    /** Fichier manifeste a la racine du depot (un depot peut servir deux produits : Windows 10/11 et Windows 7). */
    static String manifestFile(String product) {
        return "turbopr-pc-win7".equals(product) ? "update-win7.json" : "update.json";
    }

    /** Fichier joint a la release par le workflow pour ce produit. */
    static String releaseAsset(String product) {
        return "turbopr-pc-win7".equals(product) ? "release-win7.json" : "release.json";
    }

    static String repoOf(String product) {
        for (String[] p : PRODUCTS) if (p[0].equals(product)) return p[1];
        return null;
    }

    /** Resume lisible d'une release a partir de release.json. */
    static final class Rel {
        String tag = "";
        String file = "";
        String sha256 = "";
        int versionCode;
        String versionName = "";
        long size;
    }

    /** Lit release.json (fichier ajoute a la release par le workflow) ; null si invalide. */
    static Rel parseRelease(String json, String tag, String product) {
        Map<String, Object> m = UpdateLogic.flat(json);
        if (m == null) return null;
        Object pr = m.get("product"), vc = m.get("versionCode"), vn = m.get("versionName"), f = m.get("file"), sh = m.get("sha256"), sz = m.get("size");
        if (!(pr instanceof String) || !product.equals(pr)) return null;
        if (!(vc instanceof Double) || !(sz instanceof Double)) return null;
        if (!(vn instanceof String) || !(f instanceof String) || !(sh instanceof String)) return null;
        Rel r = new Rel();
        r.tag = tag;
        r.versionCode = (int) Math.floor((Double) vc);
        r.size = (long) Math.floor((Double) sz);
        r.versionName = (String) vn;
        r.file = (String) f;
        r.sha256 = ((String) sh).toLowerCase(java.util.Locale.ROOT);
        if (r.versionCode < 1 || r.size < 1 || r.size > UpdateLogic.MAX_SIZE) return null;
        if (r.versionName.isEmpty() || r.versionName.length() > 30) return null;
        if (!UpdateLogic.isHex64(r.sha256)) return null;
        if (!fileNameOk(r.file) || !tagOk(tag)) return null;
        return r;
    }

    static boolean fileNameOk(String f) {
        if (f == null || f.isEmpty() || f.length() > 120) return false;
        for (int i = 0; i < f.length(); i++) {
            char c = f.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '.' || c == '_' || c == '-';
            if (!ok) return false;
        }
        return !f.contains("..");
    }

    static boolean tagOk(String t) {
        return fileNameOk(t);
    }

    static String urlOf(String repo, Rel r) {
        return UpdateLogic.urlPrefix(repo) + r.tag + "/" + r.file;
    }

    /** Construit le manifeste signe, pret a etre ecrit dans update.json. */
    static UpdateLogic.Manifest build(PrivateKey priv, String product, Rel r, String notes, String publishedDay) throws GeneralSecurityException {
        String repo = repoOf(product);
        if (repo == null) throw new GeneralSecurityException("produit inconnu");
        UpdateLogic.Manifest m = new UpdateLogic.Manifest();
        m.product = product;
        m.versionCode = r.versionCode;
        m.versionName = r.versionName;
        m.url = urlOf(repo, r);
        m.sha256 = r.sha256;
        m.size = r.size;
        String n = notes == null ? "" : notes.trim();
        if (n.length() > UpdateLogic.MAX_NOTES) n = n.substring(0, UpdateLogic.MAX_NOTES);
        m.notes = n;
        m.published = publishedDay == null ? "" : publishedDay;
        if (!UpdateLogic.urlOk(m.url, repo)) throw new GeneralSecurityException("adresse invalide");
        m.sig = sign(priv, m);
        return m;
    }

    static String sign(PrivateKey priv, UpdateLogic.Manifest m) throws GeneralSecurityException {
        Signature s = Signature.getInstance("SHA256withECDSA");
        s.initSign(priv);
        s.update(UpdateLogic.canonical(m).getBytes(StandardCharsets.UTF_8));
        return b64encode(LicenseCodec.derToRaw(s.sign()));
    }

    static String toJson(UpdateLogic.Manifest m) {
        return "{\n"
                + "  \"v\": 1,\n"
                + "  \"product\": " + q(m.product) + ",\n"
                + "  \"versionCode\": " + m.versionCode + ",\n"
                + "  \"versionName\": " + q(m.versionName) + ",\n"
                + "  \"url\": " + q(m.url) + ",\n"
                + "  \"sha256\": " + q(m.sha256) + ",\n"
                + "  \"size\": " + m.size + ",\n"
                + "  \"notes\": " + q(m.notes) + ",\n"
                + "  \"published\": " + q(m.published) + ",\n"
                + "  \"sig\": " + q(m.sig) + "\n"
                + "}\n";
    }

    static String q(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': b.append("\\\""); break;
                case '\\': b.append("\\\\"); break;
                case '\n': b.append("\\n"); break;
                case '\r': b.append("\\r"); break;
                case '\t': b.append("\\t"); break;
                default:
                    if (c < ' ' || c > '~') b.append(String.format("\\u%04x", (int) c));
                    else b.append(c);
            }
        }
        return b.append('"').toString();
    }

    static String b64encode(byte[] d) {
        final String a = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        StringBuilder o = new StringBuilder();
        for (int i = 0; i < d.length; i += 3) {
            int b0 = d[i] & 0xFF, b1 = i + 1 < d.length ? d[i + 1] & 0xFF : 0, b2 = i + 2 < d.length ? d[i + 2] & 0xFF : 0;
            o.append(a.charAt(b0 >> 2)).append(a.charAt(((b0 & 3) << 4) | (b1 >> 4)));
            o.append(i + 1 < d.length ? a.charAt(((b1 & 15) << 2) | (b2 >> 6)) : '=');
            o.append(i + 2 < d.length ? a.charAt(b2 & 63) : '=');
        }
        return o.toString();
    }
}
