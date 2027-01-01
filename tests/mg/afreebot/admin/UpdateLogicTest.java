package mg.afreebot.admin;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;

/** Tests JVM de UpdateLogic (aucune dependance Android). */
public class UpdateLogicTest {
    static int ok, ko;
    static void check(String name, boolean cond) {
        if (cond) ok++; else { ko++; System.out.println("ECHEC : " + name); }
    }

    static KeyPair kp() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
        g.initialize(new ECGenParameterSpec("secp256r1"));
        return g.generateKeyPair();
    }

    static String json(String product, int vc, String vn, String url, String sha, long size, String notes, String sig) {
        return "{\"v\":1,\"product\":\"" + product + "\",\"versionCode\":" + vc + ",\"versionName\":\"" + vn
                + "\",\"url\":\"" + url + "\",\"sha256\":\"" + sha + "\",\"size\":" + size
                + ",\"notes\":\"" + notes + "\",\"published\":\"2027-01-02\",\"sig\":\"" + sig + "\"}";
    }

    static String sign(KeyPair k, UpdateLogic.Manifest m) throws Exception {
        Signature s = Signature.getInstance("SHA256withECDSA");
        s.initSign(k.getPrivate());
        s.update(UpdateLogic.canonical(m).getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(LicenseCodec.derToRaw(s.sign()));
    }

    public static void main(String[] a) throws Exception {
        KeyPair k = kp(), other = kp();
        String url = "https://github.com/rochtony53-hub/Afree-bot/releases/download/v1.12.0/AfreeBot-1.12.0.apk";
        String sha = UpdateLogic.sha256Hex("abc".getBytes(StandardCharsets.UTF_8));
        check("sha256 abc", sha.equals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"));

        UpdateLogic.Manifest m = UpdateLogic.parse(json("afreebot", 57, "1.12.0", url, sha, 1444642, "Nouveautes\\nLigne 2 \\u00e9", "AAAA"));
        check("parse ok", m != null && m.versionCode == 57 && m.size == 1444642 && m.notes.equals("Nouveautes\nLigne 2 \u00e9"));
        String sig = sign(k, m);
        m.sig = sig;
        check("signature valide", UpdateLogic.verify(k.getPublic(), m));
        check("mauvaise cle", !UpdateLogic.verify(other.getPublic(), m));
        UpdateLogic.Manifest t = UpdateLogic.parse(json("afreebot", 57, "1.12.0", url, sha, 1444642, "Nouveautes\\nLigne 2 \\u00e9", sig));
        check("round-trip signe", t != null && UpdateLogic.verify(k.getPublic(), t));
        // alteration de chaque champ
        String[] bad = {
            json("turbobot", 57, "1.12.0", url, sha, 1444642, "Nouveautes\\nLigne 2 \\u00e9", sig),
            json("afreebot", 58, "1.12.0", url, sha, 1444642, "Nouveautes\\nLigne 2 \\u00e9", sig),
            json("afreebot", 57, "1.12.1", url, sha, 1444642, "Nouveautes\\nLigne 2 \\u00e9", sig),
            json("afreebot", 57, "1.12.0", url + "x", sha, 1444642, "Nouveautes\\nLigne 2 \\u00e9", sig),
            json("afreebot", 57, "1.12.0", url, sha.replace('a', 'b'), 1444642, "Nouveautes\\nLigne 2 \\u00e9", sig),
            json("afreebot", 57, "1.12.0", url, sha, 1444643, "Nouveautes\\nLigne 2 \\u00e9", sig),
            json("afreebot", 57, "1.12.0", url, sha, 1444642, "Autre texte", sig),
        };
        for (int i = 0; i < bad.length; i++) {
            UpdateLogic.Manifest b = UpdateLogic.parse(bad[i]);
            check("champ altere " + i, b != null && !UpdateLogic.verify(k.getPublic(), b));
        }
        // signature mal formee
        UpdateLogic.Manifest c = UpdateLogic.parse(json("afreebot", 57, "1.12.0", url, sha, 1444642, "x", "!!!"));
        check("sig non base64", c != null && !UpdateLogic.verify(k.getPublic(), c));
        c.sig = Base64.getEncoder().encodeToString(new byte[63]);
        check("sig 63 octets", !UpdateLogic.verify(k.getPublic(), c));
        check("verify null", !UpdateLogic.verify(null, m) && !UpdateLogic.verify(k.getPublic(), null));

        // check()
        String repo = "Afree-bot";
        check("check OK", UpdateLogic.check(m, "afreebot", 56, repo) == UpdateLogic.OK);
        check("meme version", UpdateLogic.check(m, "afreebot", 57, repo) == UpdateLogic.NOT_NEWER);
        check("version plus recente installee", UpdateLogic.check(m, "afreebot", 60, repo) == UpdateLogic.NOT_NEWER);
        check("autre produit", UpdateLogic.check(m, "turbobot", 1, repo) == UpdateLogic.WRONG_PRODUCT);
        check("null", UpdateLogic.check(null, "afreebot", 1, repo) == UpdateLogic.BAD_FIELDS);

        // URL
        check("url autre depot", !UpdateLogic.urlOk("https://github.com/rochtony53-hub/Turbobot/releases/download/v1/a.apk", repo));
        check("url autre proprietaire", !UpdateLogic.urlOk("https://github.com/evil/Afree-bot/releases/download/v1/a.apk", repo));
        check("url http", !UpdateLogic.urlOk("http://github.com/rochtony53-hub/Afree-bot/releases/download/v1/a.apk", repo));
        check("url point-point", !UpdateLogic.urlOk(UpdateLogic.urlPrefix(repo) + "v1/../../x.apk", repo));
        check("url requete", !UpdateLogic.urlOk(UpdateLogic.urlPrefix(repo) + "v1/a.apk?x=1", repo));
        check("url espace", !UpdateLogic.urlOk(UpdateLogic.urlPrefix(repo) + "v1/a b.apk", repo));
        check("url vide apres prefixe", !UpdateLogic.urlOk(UpdateLogic.urlPrefix(repo), repo));
        check("url prefixe pirate", !UpdateLogic.urlOk("https://github.com/rochtony53-hub/Afree-bot.evil/releases/download/v1/a.apk", repo));
        check("url ok", UpdateLogic.urlOk(url, repo));
        UpdateLogic.Manifest badUrl = UpdateLogic.parse(json("afreebot", 57, "1.12.0", "https://evil.example/a.apk", sha, 10, "x", "AAAA"));
        check("check mauvaise url", UpdateLogic.check(badUrl, "afreebot", 1, repo) == UpdateLogic.BAD_URL);

        // fichier
        check("fichier ok", UpdateLogic.fileMatches(m, 1444642, sha.toUpperCase()));
        check("fichier taille", !UpdateLogic.fileMatches(m, 1444641, sha));
        check("fichier hash", !UpdateLogic.fileMatches(m, 1444642, UpdateLogic.sha256Hex(new byte[]{1})));

        // parse : refus
        check("parse null", UpdateLogic.parse(null) == null);
        check("parse vide", UpdateLogic.parse("") == null);
        check("parse tableau", UpdateLogic.parse("[1]") == null);
        check("parse tronque", UpdateLogic.parse("{\"product\":\"x\"") == null);
        check("parse apres", UpdateLogic.parse(json("afreebot", 57, "1.12.0", url, sha, 1, "x", "AAAA") + "x") == null);
        check("parse sha court", UpdateLogic.parse(json("afreebot", 57, "1.12.0", url, "abcd", 1, "x", "AAAA")) == null);
        check("parse version 0", UpdateLogic.parse(json("afreebot", 0, "1.12.0", url, sha, 1, "x", "AAAA")) == null);
        check("parse taille 0", UpdateLogic.parse(json("afreebot", 5, "1.12.0", url, sha, 0, "x", "AAAA")) == null);
        check("parse taille enorme", UpdateLogic.parse(json("afreebot", 5, "1.12.0", url, sha, 900000000L, "x", "AAAA")) == null);
        check("parse trop long", UpdateLogic.parse(json("afreebot", 5, "1.12.0", url, sha, 1, new String(new char[9000]).replace('\0', 'x'), "AAAA")) == null);
        check("parse sans sig", UpdateLogic.parse("{\"product\":\"a\",\"versionCode\":2,\"versionName\":\"1\",\"url\":\"u\",\"sha256\":\"" + sha + "\",\"size\":5}") == null);
        check("parse versionCode texte", UpdateLogic.parse("{\"product\":\"a\",\"versionCode\":\"2\",\"versionName\":\"1\",\"url\":\"u\",\"sha256\":\"" + sha + "\",\"size\":5,\"sig\":\"AAAA\"}") == null);
        check("parse notes longues tronquees", UpdateLogic.parse(json("afreebot", 5, "1.12.0", url, sha, 1, new String(new char[3000]).replace('\0', 'y'), "AAAA")).notes.length() == UpdateLogic.MAX_NOTES);

        // frequence
        long h6 = 6L * 3600000L;
        check("jamais verifie", UpdateLogic.dueForCheck(0, 1000, h6, false));
        check("trop tot", !UpdateLogic.dueForCheck(1000, 2000, h6, false));
        check("assez tard", UpdateLogic.dueForCheck(1000, 1000 + h6, h6, false));
        check("force", UpdateLogic.dueForCheck(1000, 2000, h6, true));
        check("horloge reculee", UpdateLogic.dueForCheck(5000, 1000, h6, false));

        // base64
        check("b64 sans bourrage", java.util.Arrays.equals(UpdateLogic.b64decode("YWJj"), "abc".getBytes()));
        check("b64 bourrage", java.util.Arrays.equals(UpdateLogic.b64decode("YWI="), "ab".getBytes()));
        check("b64 sans = ", java.util.Arrays.equals(UpdateLogic.b64decode("YWI"), "ab".getBytes()));
        check("b64 invalide", UpdateLogic.b64decode("YW*j") == null && UpdateLogic.b64decode("A") == null);

        System.out.println("UpdateLogic : " + ok + " OK / " + ko + " echec(s)");
        if (ko > 0) System.exit(1);
    }
}
