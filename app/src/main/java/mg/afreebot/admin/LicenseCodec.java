package mg.afreebot.admin;

import java.security.GeneralSecurityException;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.util.Arrays;
import java.util.Locale;

/**
 * Format des jetons de licence AfreeBot (Java pur, sans Android : testable sur une JVM).
 *
 * Contenu binaire d'un jeton (79 octets) :
 *   [0]      version : GENERATION 2 (jetons actuels) : 3 = duree apres activation ; 4 = valable jusqu'a une date (incluse).
 *            GENERATION 1 (anciens jetons) : 1 = duree ; 2 = date limite.
 *            5 = date limite + HEURE limite (AfreeBot >= 1.9.22) : valable jusqu'a jour + N x 10 min (voir ci-dessous).
 *            Depuis AfreeBot 1.9.19 seuls les formats 4 et 5 (date limite + appareil) sont acceptes a l'activation :
 *            les formats 1, 2 et 3 sont refuses (voir LicenseLogic.activate).
 *   [1..8]   identifiant unique du jeton (8 octets aleatoires) ; format 5 : [1..7] = identifiant (7 octets),
 *            [8] = heure limite en tranches de 10 min depuis minuit (1..144 ; 144 = fin de journee, comme le format 4)
 *   [9..10]  version 1 : duree en jours (1..3650) ; version 2 : jour limite = 1er janv. 2020 + N jours
 *   [11..14] etiquette d'appareil (0 = utilisable sur n'importe quel appareil)
 *   [15..78] signature ECDSA P-256 / SHA-256 (r||s, 2 x 32 octets) des 15 premiers octets
 *
 * Le jeton est ecrit en Base32 (A-Z, 2-7), groupe par 8 caracteres separes par des tirets.
 * La cle PRIVEE ne sort jamais de l'application Admin ; l'application cliente ne contient
 * que la cle PUBLIQUE : elle peut verifier un jeton mais jamais en fabriquer un.
 */
final class LicenseCodec {

    static final int VERSION = 3;              // generation 2 : duree apres activation
    static final int VERSION_UNTIL = 4;        // generation 2 : date limite absolue
    static final int VERSION_UNTIL_AT = 5;     // generation 2 : date limite + heure limite (tranches de 10 min)
    /** Une journee = 144 tranches de 10 minutes ; 144 = fin de journee (minuit). */
    static final int UNITS_PER_DAY = 144;
    static final long UNIT_MS = 600000L;
    static final int LEGACY_VERSION = 1;       // generation 1 : duree (anciens jetons : refuses par AfreeBot >= 1.9.18)
    static final int LEGACY_VERSION_UNTIL = 2; // generation 1 : date limite
    /** Jour 0 des dates limites : 1er janvier 2020 (en jours depuis le 1er janvier 1970). */
    static final long DATE_BASE_EPOCH_DAY = 18262L;
    static final int MAX_DATE_OFFSET = 65535;
    static final int HEADER_LEN = 15;
    static final int SIG_LEN = 64;
    static final int TOKEN_LEN = HEADER_LEN + SIG_LEN;
    static final int MAX_DAYS = 3650;

    // Resultats de verification
    static final int OK = 0;
    static final int BAD_FORMAT = 1;
    static final int BAD_SIGNATURE = 2;

    private static final String B32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";

    private LicenseCodec() {}

    /** Contenu d'un jeton verifie. */
    static final class Token {
        final byte[] id;      // 8 octets
        final int days;       // duree apres activation (0 pour un jeton a date limite)
        final byte[] device;  // 4 octets, tout a zero = n'importe quel appareil
        final boolean absolute;       // vrai : valable jusqu'a une date, quelle que soit l'activation
        final long untilEpochDay;     // dernier jour valable (inclus), en jours depuis 1970-01-01
        final boolean legacy;         // vrai : jeton de generation 1 (ancien), refuse par AfreeBot >= 1.9.18
        final int untilUnits;         // heure limite du dernier jour en tranches de 10 min (144 = fin de journee)

        Token(byte[] id, int days, byte[] device) {
            this(id, days, device, false);
        }

        Token(byte[] id, int days, byte[] device, boolean legacy) {
            this.id = id;
            this.days = days;
            this.device = device;
            this.absolute = false;
            this.untilEpochDay = 0L;
            this.legacy = legacy;
            this.untilUnits = UNITS_PER_DAY;
        }

        private Token(byte[] id, long untilEpochDay, int units, byte[] device, boolean legacy) {
            this.id = id;
            this.days = 0;
            this.device = device;
            this.absolute = true;
            this.untilEpochDay = untilEpochDay;
            this.legacy = legacy;
            this.untilUnits = units;
        }

        static Token until(byte[] id, long untilEpochDay, byte[] device) {
            return new Token(id, untilEpochDay, UNITS_PER_DAY, device, false);
        }

        static Token until(byte[] id, long untilEpochDay, byte[] device, boolean legacy) {
            return new Token(id, untilEpochDay, UNITS_PER_DAY, device, legacy);
        }

        /** Date limite + heure limite (units : 1..144 tranches de 10 min depuis minuit, 144 = fin de journee). */
        static Token untilAt(byte[] id, long untilEpochDay, int units, byte[] device) {
            return new Token(id, untilEpochDay, units, device, false);
        }

        String idHex() { return hex(id); }

        boolean isDeviceBound() {
            for (byte b : device) if (b != 0) return true;
            return false;
        }
    }

    /** Resultat de {@link #verify}. */
    static final class Result {
        final int code;
        final Token token;   // non nul seulement si code == OK
        Result(int code, Token token) { this.code = code; this.token = token; }
    }

    // ------------------------------------------------------------------
    //  Creation (cote Admin)
    // ------------------------------------------------------------------

    /** Cree et signe un jeton. id : 8 octets ; device : 4 octets (zeros = tout appareil). */
    static String create(PrivateKey priv, byte[] id, int days, byte[] device)
            throws GeneralSecurityException {
        return createDuration(priv, VERSION, id, days, device);
    }

    /** Jeton de generation 1 (ancien format) : uniquement pour les tests et le controle des anciens jetons. */
    static String createLegacy(PrivateKey priv, byte[] id, int days, byte[] device)
            throws GeneralSecurityException {
        return createDuration(priv, LEGACY_VERSION, id, days, device);
    }

    private static String createDuration(PrivateKey priv, int version, byte[] id, int days, byte[] device)
            throws GeneralSecurityException {
        if (id == null || id.length != 8) throw new IllegalArgumentException("id : 8 octets");
        if (device == null || device.length != 4) throw new IllegalArgumentException("device : 4 octets");
        if (days < 1 || days > MAX_DAYS) throw new IllegalArgumentException("duree hors limites");
        byte[] head = new byte[HEADER_LEN];
        head[0] = (byte) version;
        System.arraycopy(id, 0, head, 1, 8);
        head[9] = (byte) (days >> 8);
        head[10] = (byte) days;
        System.arraycopy(device, 0, head, 11, 4);

        return signAndEncode(priv, head);
    }

    /**
     * Jeton valable jusqu'a un jour donne (inclus), quelle que soit la date d'activation.
     * untilEpochDay : jours depuis le 1er janvier 1970 (ex. LocalDate.toEpochDay()).
     */
    static String createUntil(PrivateKey priv, byte[] id, long untilEpochDay, byte[] device)
            throws GeneralSecurityException {
        return createUntilVersion(priv, VERSION_UNTIL, id, untilEpochDay, device);
    }

    /**
     * Jeton valable jusqu'a un jour ET une heure donnes (format 5). units : tranches de 10 min depuis minuit
     * (1..144). Les 7 premiers octets de id seuls sont utilises. Pour 144 (fin de journee), preferer
     * {@link #createUntil} : le format 4 est lu aussi par les versions d'AfreeBot anterieures a 1.9.22.
     */
    static String createUntilAt(PrivateKey priv, byte[] id, long untilEpochDay, int units, byte[] device)
            throws GeneralSecurityException {
        if (id == null || id.length != 8) throw new IllegalArgumentException("id : 8 octets");
        if (device == null || device.length != 4) throw new IllegalArgumentException("device : 4 octets");
        if (units < 1 || units > UNITS_PER_DAY) throw new IllegalArgumentException("heure hors limites");
        long off = untilEpochDay - DATE_BASE_EPOCH_DAY;
        if (off < 0 || off > MAX_DATE_OFFSET) throw new IllegalArgumentException("date hors limites");
        byte[] head = new byte[HEADER_LEN];
        head[0] = (byte) VERSION_UNTIL_AT;
        System.arraycopy(id, 0, head, 1, 7);
        head[8] = (byte) units;
        head[9] = (byte) (off >> 8);
        head[10] = (byte) off;
        System.arraycopy(device, 0, head, 11, 4);
        return signAndEncode(priv, head);
    }

    /** Jeton a date limite de generation 1 (ancien format) : tests uniquement. */
    static String createLegacyUntil(PrivateKey priv, byte[] id, long untilEpochDay, byte[] device)
            throws GeneralSecurityException {
        return createUntilVersion(priv, LEGACY_VERSION_UNTIL, id, untilEpochDay, device);
    }

    private static String createUntilVersion(PrivateKey priv, int version, byte[] id, long untilEpochDay, byte[] device)
            throws GeneralSecurityException {
        if (id == null || id.length != 8) throw new IllegalArgumentException("id : 8 octets");
        if (device == null || device.length != 4) throw new IllegalArgumentException("device : 4 octets");
        long off = untilEpochDay - DATE_BASE_EPOCH_DAY;
        if (off < 0 || off > MAX_DATE_OFFSET) throw new IllegalArgumentException("date hors limites");
        byte[] head = new byte[HEADER_LEN];
        head[0] = (byte) version;
        System.arraycopy(id, 0, head, 1, 8);
        head[9] = (byte) (off >> 8);
        head[10] = (byte) off;
        System.arraycopy(device, 0, head, 11, 4);
        return signAndEncode(priv, head);
    }

    private static String signAndEncode(PrivateKey priv, byte[] head) throws GeneralSecurityException {
        Signature s = Signature.getInstance("SHA256withECDSA");
        s.initSign(priv);
        s.update(head);
        byte[] raw = derToRaw(s.sign());
        byte[] all = new byte[TOKEN_LEN];
        System.arraycopy(head, 0, all, 0, HEADER_LEN);
        System.arraycopy(raw, 0, all, HEADER_LEN, SIG_LEN);
        return group(base32(all));
    }

    // ------------------------------------------------------------------
    //  Verification (cote client, et outil de controle cote Admin)
    // ------------------------------------------------------------------

    static Result verify(PublicKey pub, String text) {
        byte[] all = unbase32(text);
        if (all == null || all.length != TOKEN_LEN || !knownVersion(all[0])) {
            return new Result(BAD_FORMAT, null);
        }
        byte[] head = Arrays.copyOfRange(all, 0, HEADER_LEN);
        byte[] raw = Arrays.copyOfRange(all, HEADER_LEN, TOKEN_LEN);
        boolean ok;
        try {
            Signature s = Signature.getInstance("SHA256withECDSA");
            s.initVerify(pub);
            s.update(head);
            ok = s.verify(rawToDer(raw));
        } catch (GeneralSecurityException | RuntimeException e) {
            ok = false;
        }
        if (!ok) return new Result(BAD_SIGNATURE, null);
        int field = ((head[9] & 0xFF) << 8) | (head[10] & 0xFF);
        byte[] id = Arrays.copyOfRange(head, 1, 9);
        byte[] dev = Arrays.copyOfRange(head, 11, 15);
        if (head[0] == VERSION_UNTIL_AT) {
            int units = head[8] & 0xFF;
            if (units < 1 || units > UNITS_PER_DAY) return new Result(BAD_FORMAT, null);
            id[7] = 0;                                      // l'octet 8 est l'heure limite, pas l'identifiant
            return new Result(OK, Token.untilAt(id, DATE_BASE_EPOCH_DAY + field, units, dev));
        }
        boolean legacy = head[0] != VERSION_UNTIL;          // seuls les formats 4 et 5 sont acceptes
        if (head[0] == VERSION_UNTIL || head[0] == LEGACY_VERSION_UNTIL) {
            return new Result(OK, Token.until(id, DATE_BASE_EPOCH_DAY + field, dev, legacy));
        }
        if (field < 1 || field > MAX_DAYS) return new Result(BAD_FORMAT, null);
        return new Result(OK, new Token(id, field, dev, legacy));
    }

    private static boolean knownVersion(int v) {
        return v == VERSION || v == VERSION_UNTIL || v == VERSION_UNTIL_AT || v == LEGACY_VERSION || v == LEGACY_VERSION_UNTIL;
    }

    /**
     * Generation d'un jeton lu SANS verifier la signature (affichage de l'historique) :
     * 2 = jeton actuel (format 4 ou 5), 1 = ancien format (refuse par AfreeBot >= 1.9.19), 0 = illisible.
     */
    static int generationOf(String text) {
        byte[] all = unbase32(text);
        if (all == null || all.length != TOKEN_LEN) return 0;
        int v = all[0];
        if (v == VERSION_UNTIL || v == VERSION_UNTIL_AT) return 2;
        if (v == VERSION || v == LEGACY_VERSION || v == LEGACY_VERSION_UNTIL) return 1;
        return 0;
    }

    // ------------------------------------------------------------------
    //  Base32 (RFC 4648, sans remplissage)
    // ------------------------------------------------------------------

    static String base32(byte[] data) {
        StringBuilder sb = new StringBuilder((data.length * 8 + 4) / 5);
        int buffer = 0;
        int bits = 0;
        for (byte b : data) {
            buffer = (buffer << 8) | (b & 0xFF);
            bits += 8;
            while (bits >= 5) {
                sb.append(B32.charAt((buffer >> (bits - 5)) & 31));
                bits -= 5;
            }
            buffer &= (1 << bits) - 1;
        }
        if (bits > 0) sb.append(B32.charAt((buffer << (5 - bits)) & 31));
        return sb.toString();
    }

    /**
     * Decode un texte saisi par un humain : majuscules/minuscules, espaces, tirets et retours
     * a la ligne sont ignores. Retourne null si un caractere est invalide.
     */
    static byte[] unbase32(String text) {
        if (text == null) return null;
        StringBuilder clean = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '-' || Character.isWhitespace(c) || c == '\u00A0' || c == '\u200B') continue;
            clean.append(Character.toUpperCase(c));
        }
        int n = clean.length();
        if (n == 0) return null;
        byte[] out = new byte[n * 5 / 8];
        int buffer = 0;
        int bits = 0;
        int idx = 0;
        for (int i = 0; i < n; i++) {
            int v = B32.indexOf(clean.charAt(i));
            if (v < 0) return null;
            buffer = (buffer << 5) | v;
            bits += 5;
            if (bits >= 8) {
                if (idx < out.length) out[idx++] = (byte) ((buffer >> (bits - 8)) & 0xFF);
                bits -= 8;
                buffer &= (1 << bits) - 1;
            }
        }
        return idx == out.length ? out : null;
    }

    /** Groupes de 8 caracteres separes par des tirets (lisible et facile a copier). */
    static String group(String s) {
        StringBuilder sb = new StringBuilder(s.length() + s.length() / 8);
        for (int i = 0; i < s.length(); i++) {
            if (i > 0 && i % 8 == 0) sb.append('-');
            sb.append(s.charAt(i));
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------
    //  Signature ECDSA : DER <-> brute (r||s sur 32 octets chacun)
    // ------------------------------------------------------------------

    static byte[] derToRaw(byte[] der) throws GeneralSecurityException {
        try {
            int p = 0;
            if ((der[p++] & 0xFF) != 0x30) throw new GeneralSecurityException("DER");
            int seqLen = der[p++] & 0xFF;
            if (seqLen == 0x81) p++;                       // longueur sur 2 octets
            if ((der[p++] & 0xFF) != 0x02) throw new GeneralSecurityException("DER r");
            int rl = der[p++] & 0xFF;
            byte[] r = Arrays.copyOfRange(der, p, p + rl);
            p += rl;
            if ((der[p++] & 0xFF) != 0x02) throw new GeneralSecurityException("DER s");
            int sl = der[p++] & 0xFF;
            byte[] s = Arrays.copyOfRange(der, p, p + sl);
            byte[] out = new byte[SIG_LEN];
            copyTo32(r, out, 0);
            copyTo32(s, out, 32);
            return out;
        } catch (ArrayIndexOutOfBoundsException e) {
            throw new GeneralSecurityException("DER tronque");
        }
    }

    private static void copyTo32(byte[] src, byte[] dst, int off) throws GeneralSecurityException {
        int start = 0;
        while (start < src.length - 1 && src[start] == 0) start++;   // octets de tete nuls
        int len = src.length - start;
        if (len > 32) throw new GeneralSecurityException("entier trop long");
        System.arraycopy(src, start, dst, off + 32 - len, len);
    }

    static byte[] rawToDer(byte[] raw) {
        byte[] r = derInt(Arrays.copyOfRange(raw, 0, 32));
        byte[] s = derInt(Arrays.copyOfRange(raw, 32, 64));
        int total = 2 + r.length + 2 + s.length;
        byte[] der = new byte[2 + total];
        int p = 0;
        der[p++] = 0x30;
        der[p++] = (byte) total;
        der[p++] = 0x02;
        der[p++] = (byte) r.length;
        System.arraycopy(r, 0, der, p, r.length);
        p += r.length;
        der[p++] = 0x02;
        der[p++] = (byte) s.length;
        System.arraycopy(s, 0, der, p, s.length);
        return der;
    }

    private static byte[] derInt(byte[] v32) {
        int start = 0;
        while (start < v32.length - 1 && v32[start] == 0) start++;
        int len = v32.length - start;
        boolean pad = (v32[start] & 0x80) != 0;
        byte[] out = new byte[len + (pad ? 1 : 0)];
        System.arraycopy(v32, start, out, pad ? 1 : 0, len);
        return out;
    }

    // ------------------------------------------------------------------
    //  Code appareil (affiche au client, saisi par l'admin pour lier un jeton)
    // ------------------------------------------------------------------

    /** Etiquette de 4 octets derivee d'un identifiant d'appareil (jamais tout a zero). */
    static byte[] deviceTag(String seed) {
        byte[] out = new byte[4];
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] h = md.digest(("afreebot-device:" + seed).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            System.arraycopy(h, 0, out, 0, 4);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
        if (out[0] == 0 && out[1] == 0 && out[2] == 0 && out[3] == 0) out[3] = 1;
        return out;
    }

    /** "A1B2-C3D4" */
    static String deviceCode(byte[] tag) {
        String h = hex(tag).toUpperCase(Locale.ROOT);
        return h.substring(0, 4) + "-" + h.substring(4, 8);
    }

    /** Lit "A1B2-C3D4" (tirets/espaces/casse libres). null si invalide. */
    static byte[] parseDeviceCode(String text) {
        if (text == null) return null;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '-' || Character.isWhitespace(c)) continue;
            sb.append(Character.toUpperCase(c));
        }
        if (sb.length() != 8) return null;
        byte[] out = new byte[4];
        for (int i = 0; i < 4; i++) {
            int hi = Character.digit(sb.charAt(2 * i), 16);
            int lo = Character.digit(sb.charAt(2 * i + 1), 16);
            if (hi < 0 || lo < 0) return null;
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }

    // ------------------------------------------------------------------
    //  Outils
    // ------------------------------------------------------------------

    static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(String.format(Locale.ROOT, "%02x", x & 0xFF));
        return sb.toString();
    }
}
