package mg.afreebot.admin;

import java.security.*;
import java.security.spec.*;
import java.util.Arrays;
import java.util.Random;

/** Tests JVM du format de jeton : lancer avec tests/run-tests.sh */
public class LicenseCodecTest {
    static int total = 0, fails = 0;
    static void check(String name, boolean ok) {
        total++;
        if (!ok) { fails++; System.out.println("ECHEC: " + name); }
    }

    static KeyPair newPair() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
        g.initialize(new ECGenParameterSpec("secp256r1"));
        return g.generateKeyPair();
    }

    public static void main(String[] a) throws Exception {
        KeyPair kp = newPair();
        KeyPair other = newPair();
        byte[] id = {1, 2, 3, 4, 5, 6, 7, 8};
        byte[] any = {0, 0, 0, 0};

        // --- aller-retour ---
        String tok = LicenseCodec.create(kp.getPrivate(), id, 30, any);
        LicenseCodec.Result r = LicenseCodec.verify(kp.getPublic(), tok);
        check("aller-retour OK", r.code == LicenseCodec.OK);
        check("duree 30", r.token != null && r.token.days == 30);
        check("id conserve", r.token != null && Arrays.equals(r.token.id, id));
        check("idHex", r.token != null && r.token.idHex().equals("0102030405060708"));
        check("non lie a un appareil", r.token != null && !r.token.isDeviceBound());
        check("longueur du texte (127 car. + 15 tirets)", tok.length() == 127 + 15);

        // --- bornes de duree ---
        for (int d : new int[]{1, 4, 7, 30, 365, 3650, 255, 256, 257}) {
            LicenseCodec.Result x = LicenseCodec.verify(kp.getPublic(), LicenseCodec.create(kp.getPrivate(), id, d, any));
            check("duree " + d, x.code == LicenseCodec.OK && x.token.days == d);
        }
        for (int bad : new int[]{0, -1, 3651, 70000}) {
            boolean thrown = false;
            try { LicenseCodec.create(kp.getPrivate(), id, bad, any); } catch (IllegalArgumentException e) { thrown = true; }
            check("duree refusee " + bad, thrown);
        }

        // --- lie a un appareil ---
        byte[] dev = LicenseCodec.deviceTag("android-id-abc");
        String bound = LicenseCodec.create(kp.getPrivate(), id, 4, dev);
        LicenseCodec.Result b = LicenseCodec.verify(kp.getPublic(), bound);
        check("jeton lie : OK", b.code == LicenseCodec.OK && b.token.isDeviceBound());
        check("jeton lie : etiquette", Arrays.equals(b.token.device, dev));

        // --- saisie humaine ---
        check("minuscules", LicenseCodec.verify(kp.getPublic(), tok.toLowerCase()).code == LicenseCodec.OK);
        check("sans tirets", LicenseCodec.verify(kp.getPublic(), tok.replace("-", "")).code == LicenseCodec.OK);
        check("espaces + retours", LicenseCodec.verify(kp.getPublic(), "  " + tok.replace("-", " \n") + "\n").code == LicenseCodec.OK);
        check("espace insecable", LicenseCodec.verify(kp.getPublic(), tok.replace("-", "\u00A0")).code == LicenseCodec.OK);

        // --- falsification ---
        check("mauvaise cle publique", LicenseCodec.verify(other.getPublic(), tok).code == LicenseCodec.BAD_SIGNATURE);
        // changer la duree (octets 9-10) en gardant la signature => refuse
        byte[] raw = LicenseCodec.unbase32(tok);
        raw[10] = (byte) (raw[10] + 1);
        check("duree modifiee", LicenseCodec.verify(kp.getPublic(), LicenseCodec.base32(raw)).code == LicenseCodec.BAD_SIGNATURE);
        raw = LicenseCodec.unbase32(tok);
        raw[1] ^= 0x01;
        check("id modifie", LicenseCodec.verify(kp.getPublic(), LicenseCodec.base32(raw)).code == LicenseCodec.BAD_SIGNATURE);
        raw = LicenseCodec.unbase32(tok);
        raw[11] ^= 0x7F;
        check("appareil modifie", LicenseCodec.verify(kp.getPublic(), LicenseCodec.base32(raw)).code == LicenseCodec.BAD_SIGNATURE);
        // chaque bit de la signature
        raw = LicenseCodec.unbase32(tok);
        int rejected = 0, tested = 0;
        for (int i = 15; i < raw.length; i++) for (int bit = 0; bit < 8; bit += 3) {
            byte[] c = raw.clone();
            c[i] ^= (byte) (1 << bit);
            tested++;
            if (LicenseCodec.verify(kp.getPublic(), LicenseCodec.base32(c)).code != LicenseCodec.OK) rejected++;
        }
        check("signature alteree : toujours refusee (" + tested + " essais)", rejected == tested);

        // --- format invalide ---
        check("vide", LicenseCodec.verify(kp.getPublic(), "").code == LicenseCodec.BAD_FORMAT);
        check("null", LicenseCodec.verify(kp.getPublic(), null).code == LicenseCodec.BAD_FORMAT);
        check("n'importe quoi", LicenseCodec.verify(kp.getPublic(), "bonjour tout le monde").code == LicenseCodec.BAD_FORMAT);
        check("tronque", LicenseCodec.verify(kp.getPublic(), tok.substring(0, 60)).code == LicenseCodec.BAD_FORMAT);
        check("trop long", LicenseCodec.verify(kp.getPublic(), tok + "AAAA").code == LicenseCodec.BAD_FORMAT);
        check("caractere invalide (0/1/8/9)", LicenseCodec.verify(kp.getPublic(), tok.replace('A', '0')).code == LicenseCodec.BAD_FORMAT);
        raw = LicenseCodec.unbase32(tok);
        raw[0] = 9;
        check("version inconnue", LicenseCodec.verify(kp.getPublic(), LicenseCodec.base32(raw)).code == LicenseCodec.BAD_FORMAT);
        raw[0] = 0;
        check("version 0 inconnue", LicenseCodec.verify(kp.getPublic(), LicenseCodec.base32(raw)).code == LicenseCodec.BAD_FORMAT);
        raw = LicenseCodec.unbase32(tok);
        raw[0] = 6;
        check("version 6 inconnue", LicenseCodec.verify(kp.getPublic(), LicenseCodec.base32(raw)).code == LicenseCodec.BAD_FORMAT);

        // --- generation 2 (jetons actuels) et generation 1 (anciens, refuses a l'activation) ---
        raw = LicenseCodec.unbase32(tok);
        check("generation 2 : octet de version 3 (duree)", raw[0] == 3);
        check("duree apres activation (format 3) : marque ancien depuis 1.9.19", LicenseCodec.verify(kp.getPublic(), tok).token != null
                && LicenseCodec.verify(kp.getPublic(), tok).token.legacy);
        check("date limite (format 4) : jeton actuel", !LicenseCodec.verify(kp.getPublic(),
                LicenseCodec.createUntil(kp.getPrivate(), id, java.time.LocalDate.of(2026, 12, 30).toEpochDay(), any)).token.legacy);
        String oldTok = LicenseCodec.createLegacy(kp.getPrivate(), id, 30, any);
        LicenseCodec.Result ro = LicenseCodec.verify(kp.getPublic(), oldTok);
        check("ancien jeton : authentique et lisible", ro.code == LicenseCodec.OK && ro.token != null);
        check("ancien jeton : marque ancien", ro.token != null && ro.token.legacy && ro.token.days == 30);
        check("ancien jeton : octet de version 1", LicenseCodec.unbase32(oldTok)[0] == 1);
        String oldUntil = LicenseCodec.createLegacyUntil(kp.getPrivate(), id, java.time.LocalDate.of(2026, 12, 30).toEpochDay(), any);
        LicenseCodec.Result rou = LicenseCodec.verify(kp.getPublic(), oldUntil);
        check("ancien jeton a date : marque ancien", rou.code == LicenseCodec.OK && rou.token.legacy && rou.token.absolute);
        check("generationOf : duree (format 3) = ancien", LicenseCodec.generationOf(tok) == 1);
        check("generationOf : jeton actuel a date = 2",
                LicenseCodec.generationOf(LicenseCodec.createUntil(kp.getPrivate(), id, java.time.LocalDate.of(2026, 12, 30).toEpochDay(), any)) == 2);
        check("generationOf : ancien = 1", LicenseCodec.generationOf(oldTok) == 1 && LicenseCodec.generationOf(oldUntil) == 1);
        check("generationOf : illisible = 0", LicenseCodec.generationOf("bonjour") == 0 && LicenseCodec.generationOf(null) == 0
                && LicenseCodec.generationOf("") == 0);
        // on ne peut pas transformer un ancien jeton en jeton actuel (la version est signee)
        raw = LicenseCodec.unbase32(oldTok);
        raw[0] = 3;
        check("ancien -> actuel : refuse (signature)", LicenseCodec.verify(kp.getPublic(), LicenseCodec.base32(raw)).code == LicenseCodec.BAD_SIGNATURE);
        raw = LicenseCodec.unbase32(oldUntil);
        raw[0] = 4;
        check("ancien a date -> actuel : refuse (signature)", LicenseCodec.verify(kp.getPublic(), LicenseCodec.base32(raw)).code == LicenseCodec.BAD_SIGNATURE);


        // --- jetons a date limite (version 2) ---
        long until = java.time.LocalDate.of(2026, 12, 30).toEpochDay();
        String tu = LicenseCodec.createUntil(kp.getPrivate(), id, until, any);
        LicenseCodec.Result ru = LicenseCodec.verify(kp.getPublic(), tu);
        check("date limite : OK", ru.code == LicenseCodec.OK && ru.token.absolute);
        check("date limite : jour conserve", ru.token != null && ru.token.untilEpochDay == until);
        check("date limite : 30/12/2026", ru.token != null && java.time.LocalDate.ofEpochDay(ru.token.untilEpochDay).toString().equals("2026-12-30"));
        check("date limite : pas de duree", ru.token != null && ru.token.days == 0);
        check("duree : pas absolu", LicenseCodec.verify(kp.getPublic(), tok).token != null && !LicenseCodec.verify(kp.getPublic(), tok).token.absolute);
        check("date limite : longueur identique", tu.length() == tok.length());
        check("date limite : mauvaise cle", LicenseCodec.verify(other.getPublic(), tu).code == LicenseCodec.BAD_SIGNATURE);
        byte[] ru2 = LicenseCodec.unbase32(tu);
        ru2[10] = (byte) (ru2[10] + 1);
        check("date limite : date modifiee refusee", LicenseCodec.verify(kp.getPublic(), LicenseCodec.base32(ru2)).code == LicenseCodec.BAD_SIGNATURE);
        // un jeton a duree ne peut pas etre transforme en jeton a date (changer la version)
        ru2 = LicenseCodec.unbase32(tok);
        ru2[0] = 4;
        check("duree -> date : refuse", LicenseCodec.verify(kp.getPublic(), LicenseCodec.base32(ru2)).code == LicenseCodec.BAD_SIGNATURE);
        ru2 = LicenseCodec.unbase32(tu);
        ru2[0] = 3;
        check("date -> duree : refuse", LicenseCodec.verify(kp.getPublic(), LicenseCodec.base32(ru2)).code == LicenseCodec.BAD_SIGNATURE);
        for (java.time.LocalDate d : new java.time.LocalDate[]{java.time.LocalDate.of(2020, 1, 1), java.time.LocalDate.of(2026, 2, 28), java.time.LocalDate.of(2028, 2, 29), java.time.LocalDate.of(2099, 12, 31)}) {
            LicenseCodec.Result x = LicenseCodec.verify(kp.getPublic(), LicenseCodec.createUntil(kp.getPrivate(), id, d.toEpochDay(), any));
            check("date " + d, x.code == LicenseCodec.OK && x.token.untilEpochDay == d.toEpochDay());
        }
        for (long bad : new long[]{java.time.LocalDate.of(2019, 12, 31).toEpochDay(), LicenseCodec.DATE_BASE_EPOCH_DAY + 65536}) {
            boolean thrown = false;
            try { LicenseCodec.createUntil(kp.getPrivate(), id, bad, any); } catch (IllegalArgumentException e) { thrown = true; }
            check("date hors limites refusee", thrown);
        }
        check("jour 0 = 1er janvier 2020", java.time.LocalDate.ofEpochDay(LicenseCodec.DATE_BASE_EPOCH_DAY).toString().equals("2020-01-01"));
        LicenseCodec.Result rb = LicenseCodec.verify(kp.getPublic(), LicenseCodec.createUntil(kp.getPrivate(), id, until, dev));
        check("date limite liee a un appareil", rb.code == LicenseCodec.OK && rb.token.isDeviceBound() && Arrays.equals(rb.token.device, dev));

        // --- jeton PUBLIC (essai) : appareil 0000, date limite, tout telephone ---
        byte[] none4 = new byte[4];
        long dp = java.time.LocalDate.of(2026, 12, 20).toEpochDay();
        LicenseCodec.Result pb4 = LicenseCodec.verify(kp.getPublic(), LicenseCodec.createUntil(kp.getPrivate(), id, dp, none4));
        check("public v4 : valide, non lie", pb4.code == LicenseCodec.OK && !pb4.token.isDeviceBound() && pb4.token.absolute && !pb4.token.legacy);
        check("public v4 : date conservee, fin de journee", pb4.token.untilEpochDay == dp && pb4.token.untilUnits == 144);
        LicenseCodec.Result pb5 = LicenseCodec.verify(kp.getPublic(), LicenseCodec.createUntilAt(kp.getPrivate(), id, dp, 120, none4));
        check("public v5 : valide, non lie, 20h", pb5.code == LicenseCodec.OK && !pb5.token.isDeviceBound() && pb5.token.untilUnits == 120);
        check("public : autre cle refusee", LicenseCodec.verify(other.getPublic(), LicenseCodec.createUntil(kp.getPrivate(), id, dp, none4)).code == LicenseCodec.BAD_SIGNATURE);
        check("public != lie (jetons differents)", !LicenseCodec.createUntil(kp.getPrivate(), id, dp, none4).equals(LicenseCodec.createUntil(kp.getPrivate(), id, dp, dev)));
        byte[] pbRaw = LicenseCodec.unbase32(LicenseCodec.createUntil(kp.getPrivate(), id, dp, none4));
        pbRaw[11] = 1;                                                // on « colle » un appareil sur un jeton public : la signature casse
        check("public : lui ajouter un appareil casse la signature", LicenseCodec.verify(kp.getPublic(), LicenseCodec.base32(pbRaw)).code == LicenseCodec.BAD_SIGNATURE);

        // --- format 5 : date + HEURE limite ---
        long d5 = java.time.LocalDate.of(2026, 12, 30).toEpochDay();
        LicenseCodec.Result r5 = LicenseCodec.verify(kp.getPublic(), LicenseCodec.createUntilAt(kp.getPrivate(), id, d5, 138, dev));  // 23h00
        check("format 5 : valide", r5.code == LicenseCodec.OK && r5.token != null);
        check("format 5 : pas ancien", r5.token != null && !r5.token.legacy && r5.token.absolute);
        check("format 5 : jour + heure conserves", r5.token != null && r5.token.untilEpochDay == d5 && r5.token.untilUnits == 138);
        check("format 5 : appareil conserve", r5.token != null && Arrays.equals(r5.token.device, dev));
        check("format 5 : identifiant sur 7 octets", r5.token != null && Arrays.equals(Arrays.copyOf(r5.token.id, 7), Arrays.copyOf(id, 7)) && r5.token.id[7] == 0);
        check("format 5 : generation 2", LicenseCodec.generationOf(LicenseCodec.createUntilAt(kp.getPrivate(), id, d5, 138, dev)) == 2);
        check("format 5 : autre cle refusee", LicenseCodec.verify(other.getPublic(), LicenseCodec.createUntilAt(kp.getPrivate(), id, d5, 138, dev)).code == LicenseCodec.BAD_SIGNATURE);
        check("format 4 : fin de journee par defaut (144)", LicenseCodec.verify(kp.getPublic(), LicenseCodec.createUntil(kp.getPrivate(), id, d5, dev)).token.untilUnits == 144);
        boolean badUnits = true;
        for (int u : new int[]{0, 145, 255, -1}) {
            try { LicenseCodec.createUntilAt(kp.getPrivate(), id, d5, u, dev); badUnits = false; } catch (IllegalArgumentException e) { }
        }
        check("format 5 : heure hors limites refusee a la creation", badUnits);
        // falsification : changer l'heure dans le jeton invalide la signature
        byte[] raw5 = LicenseCodec.unbase32(LicenseCodec.createUntilAt(kp.getPrivate(), id, d5, 138, dev));
        raw5[8] = (byte) 144;
        check("format 5 : heure modifiee = signature invalide", LicenseCodec.verify(kp.getPublic(), LicenseCodec.group(LicenseCodec.base32(raw5))).code == LicenseCodec.BAD_SIGNATURE);

        // --- Base32 : vecteurs RFC 4648 ---
        check("b32 'f'", LicenseCodec.base32("f".getBytes()).equals("MY"));
        check("b32 'fo'", LicenseCodec.base32("fo".getBytes()).equals("MZXQ"));
        check("b32 'foobar'", LicenseCodec.base32("foobar".getBytes()).equals("MZXW6YTBOI"));
        check("unb32 'foobar'", new String(LicenseCodec.unbase32("MZXW6YTBOI")).equals("foobar"));
        Random rnd = new Random(42);
        boolean allRound = true;
        for (int i = 0; i < 300; i++) {
            byte[] x = new byte[1 + rnd.nextInt(100)];
            rnd.nextBytes(x);
            allRound &= Arrays.equals(x, LicenseCodec.unbase32(LicenseCodec.base32(x)));
        }
        check("base32 aller-retour aleatoire (300)", allRound);

        // --- DER <-> brute, y compris r/s courts ou a bit de poids fort ---
        boolean derOk = true;
        for (int i = 0; i < 400; i++) {
            Signature s = Signature.getInstance("SHA256withECDSA");
            s.initSign(kp.getPrivate());
            byte[] msg = new byte[16];
            rnd.nextBytes(msg);
            s.update(msg);
            byte[] der = s.sign();
            byte[] rw = LicenseCodec.derToRaw(der);
            byte[] back = LicenseCodec.rawToDer(rw);
            Signature v = Signature.getInstance("SHA256withECDSA");
            v.initVerify(kp.getPublic());
            v.update(msg);
            derOk &= rw.length == 64 && v.verify(back);
        }
        check("DER <-> brute (400 signatures)", derOk);

        // --- 200 jetons aleatoires, tous valides, ids distincts ---
        java.util.HashSet<String> ids = new java.util.HashSet<>();
        boolean all = true;
        for (int i = 0; i < 200; i++) {
            byte[] rid = new byte[8];
            rnd.nextBytes(rid);
            int days = 1 + rnd.nextInt(3650);
            LicenseCodec.Result x = LicenseCodec.verify(kp.getPublic(), LicenseCodec.create(kp.getPrivate(), rid, days, any));
            all &= x.code == LicenseCodec.OK && x.token.days == days && Arrays.equals(x.token.id, rid);
            ids.add(x.token.idHex());
        }
        check("200 jetons aleatoires valides", all && ids.size() == 200);

        // --- cle publique : encodage X.509 -> relecture (comme le fichier d'assets) ---
        String pubB64 = java.util.Base64.getEncoder().encodeToString(kp.getPublic().getEncoded());
        PublicKey reread = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(java.util.Base64.getDecoder().decode(pubB64)));
        check("cle publique relue", LicenseCodec.verify(reread, tok).code == LicenseCodec.OK);
        String privB64 = java.util.Base64.getEncoder().encodeToString(kp.getPrivate().getEncoded());
        PrivateKey reprv = KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(java.util.Base64.getDecoder().decode(privB64)));
        check("cle privee relue (signature valide)", LicenseCodec.verify(kp.getPublic(), LicenseCodec.create(reprv, id, 9, any)).code == LicenseCodec.OK);

        // --- code appareil ---
        byte[] t1 = LicenseCodec.deviceTag("abc");
        check("etiquette stable", Arrays.equals(t1, LicenseCodec.deviceTag("abc")));
        check("etiquette differente", !Arrays.equals(t1, LicenseCodec.deviceTag("abd")));
        String code = LicenseCodec.deviceCode(t1);
        check("format code appareil", code.matches("[0-9A-F]{4}-[0-9A-F]{4}"));
        check("code -> octets", Arrays.equals(t1, LicenseCodec.parseDeviceCode(code)));
        check("code minuscules/espaces", Arrays.equals(t1, LicenseCodec.parseDeviceCode(" " + code.toLowerCase().replace("-", " ") + " ")));
        check("code invalide (G)", LicenseCodec.parseDeviceCode("GGGG-GGGG") == null);
        check("code trop court", LicenseCodec.parseDeviceCode("A1B2") == null);
        check("code null", LicenseCodec.parseDeviceCode(null) == null);
        boolean nz = true;
        for (int i = 0; i < 500; i++) {
            byte[] t = LicenseCodec.deviceTag("seed" + i);
            nz &= !(t[0] == 0 && t[1] == 0 && t[2] == 0 && t[3] == 0);
        }
        check("etiquette jamais nulle", nz);

        System.out.println("LicenseCodec : " + total + " verifications, " + fails + " echec(s)");
        System.exit(fails == 0 ? 0 : 1);
    }
}
