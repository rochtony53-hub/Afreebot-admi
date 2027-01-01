package mg.afreebot.admin;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Garde un secret (jeton GitHub) chiffre par une cle du Keystore Android (AES-GCM) :
 * la cle ne quitte jamais le telephone et le texte stocke est illisible sans elle.
 * En cas d'echec du Keystore, rien n'est enregistre en clair.
 */
final class SecretStore {
    private static final String ALIAS = "afreebot_admin_secret_v1";
    private final SharedPreferences sp;

    SecretStore(Context c) {
        sp = c.getApplicationContext().getSharedPreferences("afreebot_admin_secrets", Context.MODE_PRIVATE);
    }

    private SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(ALIAS)) {
            return (SecretKey) ks.getKey(ALIAS, null);
        }
        KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return g.generateKey();
    }

    /** true si enregistre. */
    boolean put(String name, String value) {
        try {
            if (value == null || value.isEmpty()) {
                sp.edit().remove(name).apply();
                return true;
            }
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key());
            byte[] iv = c.getIV();
            byte[] ct = c.doFinal(value.getBytes(StandardCharsets.UTF_8));
            sp.edit().putString(name, Base64.encodeToString(iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP)).apply();
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** "" si absent ou illisible. */
    String get(String name) {
        try {
            String v = sp.getString(name, "");
            if (v.isEmpty()) return "";
            String[] p = v.split(":");
            if (p.length != 2) return "";
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Base64.decode(p[0], Base64.NO_WRAP)));
            return new String(c.doFinal(Base64.decode(p[1], Base64.NO_WRAP)), StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return "";
        }
    }

    boolean has(String name) { return !sp.getString(name, "").isEmpty(); }
}
