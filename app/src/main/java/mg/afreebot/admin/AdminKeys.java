package mg.afreebot.admin;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Locale;

/**
 * Paire de cles ECDSA P-256 de l'administrateur.
 *
 * La cle PRIVEE signe les jetons : elle reste sur ce telephone (jamais envoyee ailleurs) et peut
 * etre sauvegardee a la main. La cle PUBLIQUE est copiee une fois dans l'application AfreeBot,
 * qui s'en sert uniquement pour verifier les jetons.
 */
final class AdminKeys {

    private static final String FILE = "afreebot_admin_keys";
    private static final String PREFIX = "AFB1";

    private final SharedPreferences sp;

    AdminKeys(Context c) {
        sp = c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    /** Cree la paire au premier lancement. */
    synchronized void ensure() throws Exception {
        if (sp.getString("pub", "").isEmpty() || sp.getString("priv", "").isEmpty()) {
            KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
            g.initialize(new ECGenParameterSpec("secp256r1"));
            KeyPair kp = g.generateKeyPair();
            sp.edit()
                    .putString("pub", Base64.encodeToString(kp.getPublic().getEncoded(), Base64.NO_WRAP))
                    .putString("priv", Base64.encodeToString(kp.getPrivate().getEncoded(), Base64.NO_WRAP))
                    .apply();
        }
    }

    String publicB64() { return sp.getString("pub", ""); }

    PublicKey publicKey() throws Exception {
        byte[] der = Base64.decode(publicB64(), Base64.DEFAULT);
        return KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(der));
    }

    PrivateKey privateKey() throws Exception {
        byte[] der = Base64.decode(sp.getString("priv", ""), Base64.DEFAULT);
        return KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(der));
    }

    /** Empreinte courte de la cle publique (pour comparer avec ce qui est dans AfreeBot). */
    String fingerprint() {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(Base64.decode(publicB64(), Base64.DEFAULT));
            String x = LicenseCodec.hex(Arrays.copyOf(h, 4)).toUpperCase(Locale.ROOT);
            return x.substring(0, 4) + "-" + x.substring(4, 8);
        } catch (Exception e) {
            return "?";
        }
    }

    /** Texte de sauvegarde "AFB1:<publique>:<privee>" : a garder en lieu sur, a ne jamais partager. */
    String exportBackup() {
        return PREFIX + ":" + publicB64() + ":" + sp.getString("priv", "");
    }

    /**
     * Restaure une sauvegarde. Verifie que les deux cles vont ensemble (signature de test) avant
     * d'ecraser quoi que ce soit. Retourne null si OK, sinon le message d'erreur.
     */
    synchronized String importBackup(String text) {
        try {
            String[] p = text.trim().split(":");
            if (p.length != 3 || !PREFIX.equals(p[0])) return "Format de sauvegarde invalide.";
            PublicKey pub = KeyFactory.getInstance("EC").generatePublic(
                    new X509EncodedKeySpec(Base64.decode(p[1], Base64.DEFAULT)));
            PrivateKey prv = KeyFactory.getInstance("EC").generatePrivate(
                    new PKCS8EncodedKeySpec(Base64.decode(p[2], Base64.DEFAULT)));
            byte[] id = {9, 9, 9, 9, 9, 9, 9, 9};
            String tok = LicenseCodec.create(prv, id, 1, new byte[4]);
            if (LicenseCodec.verify(pub, tok).code != LicenseCodec.OK) {
                return "Les deux clés ne correspondent pas.";
            }
            sp.edit().putString("pub", p[1]).putString("priv", p[2]).apply();
            return null;
        } catch (Exception e) {
            return "Sauvegarde illisible.";
        }
    }
}
