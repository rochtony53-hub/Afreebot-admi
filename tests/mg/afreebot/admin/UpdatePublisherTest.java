package mg.afreebot.admin;

import java.io.FileWriter;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;

/** Tests JVM de UpdatePublisher (construction + signature du update.json). */
public class UpdatePublisherTest {
    static int ok, ko;
    static void check(String n, boolean c) { if (c) ok++; else { ko++; System.out.println("ECHEC : " + n); } }

    static String rel(String product, int vc, String vn, String file, String sha, long size) {
        return "{\"product\":\"" + product + "\",\"repo\":\"x\",\"versionCode\":" + vc + ",\"versionName\":\"" + vn
                + "\",\"file\":\"" + file + "\",\"sha256\":\"" + sha + "\",\"size\":" + size + "}";
    }

    public static void main(String[] args) throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
        g.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair k = g.generateKeyPair();
        String sha = UpdateLogic.sha256Hex("apk".getBytes());

        UpdatePublisher.Rel r = UpdatePublisher.parseRelease(rel("afreebot", 57, "1.12.0", "AfreeBot-1.12.0.apk", sha, 1444642), "v1.12.0", "afreebot");
        check("release lue", r != null && r.versionCode == 57 && r.file.equals("AfreeBot-1.12.0.apk"));
        check("mauvais produit", UpdatePublisher.parseRelease(rel("turbobot", 57, "1.12.0", "a.apk", sha, 10), "v1", "afreebot") == null);
        check("fichier avec chemin", UpdatePublisher.parseRelease(rel("afreebot", 57, "1", "../a.apk", sha, 10), "v1", "afreebot") == null);
        check("fichier avec espace", UpdatePublisher.parseRelease(rel("afreebot", 57, "1", "a b.apk", sha, 10), "v1", "afreebot") == null);
        check("tag avec slash", UpdatePublisher.parseRelease(rel("afreebot", 57, "1", "a.apk", sha, 10), "v1/x", "afreebot") == null);
        check("sha invalide", UpdatePublisher.parseRelease(rel("afreebot", 57, "1", "a.apk", "zz", 10), "v1", "afreebot") == null);
        check("taille 0", UpdatePublisher.parseRelease(rel("afreebot", 57, "1", "a.apk", sha, 0), "v1", "afreebot") == null);
        check("json casse", UpdatePublisher.parseRelease("{oops", "v1", "afreebot") == null);

        String notes = "Nouveau : mise à jour \"en ligne\"\nLigne 2";
        UpdateLogic.Manifest m = UpdatePublisher.build(k.getPrivate(), "afreebot", r, notes, "2027-01-02");
        check("url construite", m.url.equals("https://github.com/rochtony53-hub/Afree-bot/releases/download/v1.12.0/AfreeBot-1.12.0.apk"));
        check("signature directe", UpdateLogic.verify(k.getPublic(), m));
        String json = UpdatePublisher.toJson(m);
        UpdateLogic.Manifest back = UpdateLogic.parse(json);
        check("json relu", back != null && back.notes.equals(notes) && back.versionCode == 57 && back.size == 1444642);
        check("json relu signature valide", back != null && UpdateLogic.verify(k.getPublic(), back));
        check("controle produit", UpdateLogic.check(back, "afreebot", 56, "Afree-bot") == UpdateLogic.OK);
        check("pas pour turbobot", UpdateLogic.check(back, "turbobot", 1, "Turbobot") == UpdateLogic.WRONG_PRODUCT);
        // accents et caracteres speciaux dans les notes
        UpdateLogic.Manifest m2 = UpdatePublisher.build(k.getPrivate(), "afreebot", r, "é à ç ❤ \t tab \\ back", "2027-01-02");
        UpdateLogic.Manifest b2 = UpdateLogic.parse(UpdatePublisher.toJson(m2));
        check("notes speciales", b2 != null && b2.notes.equals("é à ç ❤ \t tab \\ back") && UpdateLogic.verify(k.getPublic(), b2));
        // notes trop longues tronquees AVANT signature
        UpdateLogic.Manifest m3 = UpdatePublisher.build(k.getPrivate(), "afreebot", r, new String(new char[5000]).replace('\0', 'n'), "2027-01-02");
        UpdateLogic.Manifest b3 = UpdateLogic.parse(UpdatePublisher.toJson(m3));
        check("notes tronquees signees", b3 != null && b3.notes.length() == UpdateLogic.MAX_NOTES && UpdateLogic.verify(k.getPublic(), b3));
        // produits
        for (String[] p : UpdatePublisher.PRODUCTS) {
            UpdatePublisher.Rel rr = UpdatePublisher.parseRelease(rel(p[0], 3, "0.3.0", "X-0.3.0.exe", sha, 99), "v0.3.0", p[0]);
            UpdateLogic.Manifest mm = UpdatePublisher.build(k.getPrivate(), p[0], rr, "", "2027-01-02");
            check("produit " + p[0], UpdateLogic.verify(k.getPublic(), mm) && UpdateLogic.urlOk(mm.url, p[1]));
        }
        check("fichier manifeste win10/win7", UpdatePublisher.manifestFile("turbopr-pc").equals("update.json")
                && UpdatePublisher.manifestFile("turbopr-pc-win7").equals("update-win7.json") && UpdatePublisher.manifestFile("afreebot").equals("update.json"));
        check("fichier release win10/win7", UpdatePublisher.releaseAsset("turbopr-pc").equals("release.json")
                && UpdatePublisher.releaseAsset("turbopr-pc-win7").equals("release-win7.json"));
        check("win7 et win10 meme depot", UpdatePublisher.repoOf("turbopr-pc").equals(UpdatePublisher.repoOf("turbopr-pc-win7")));
        UpdatePublisher.Rel pc = UpdatePublisher.parseRelease(rel("turbopr-pc-win7", 6000, "0.6.0", "TurboPR-PC-Win7-Setup-0.6.0.exe", sha, 70000000), "v0.6.0", "turbopr-pc-win7");
        check("release win7 lue", pc != null);
        check("release win7 refusee pour win10", UpdatePublisher.parseRelease(rel("turbopr-pc-win7", 6000, "0.6.0", "a.exe", sha, 10), "v0.6.0", "turbopr-pc") == null);
        boolean threw = false;
        try { UpdatePublisher.build(k.getPrivate(), "inconnu", r, "", ""); } catch (Exception e) { threw = true; }
        check("produit inconnu refuse", threw);
        check("b64 = java.util.Base64", UpdatePublisher.b64encode(new byte[]{1, 2, 3, 4, 5}).equals(Base64.getEncoder().encodeToString(new byte[]{1, 2, 3, 4, 5}))
                && UpdatePublisher.b64encode(new byte[64]).equals(Base64.getEncoder().encodeToString(new byte[64])));

        // fichiers pour le test croise (verifie ensuite par le code AfreeBot)
        if (args.length > 0) {
            try (FileWriter w = new FileWriter(args[0] + "/update.json")) { w.write(json); }
            UpdateLogic.Manifest pcm = UpdatePublisher.build(k.getPrivate(), "turbopr-pc-win7", pc, "Nouveaut\u00e9s PC", "2027-01-02");
            try (FileWriter w = new FileWriter(args[0] + "/update-pc.json")) { w.write(UpdatePublisher.toJson(pcm)); }
            try (FileWriter w = new FileWriter(args[0] + "/pub.b64")) { w.write(Base64.getEncoder().encodeToString(k.getPublic().getEncoded())); }
        }
        System.out.println("UpdatePublisher : " + ok + " OK / " + ko + " echec(s)");
        if (ko > 0) System.exit(1);
    }
}
