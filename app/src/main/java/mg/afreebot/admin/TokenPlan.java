package mg.afreebot.admin;

import java.util.Calendar;
import java.util.TimeZone;

/**
 * Calcul (Java pur, testable) de la fin d'un jeton et de la duree « vendue » a compter :
 *  - jours + heures a partir de MAINTENANT (« 0 jour 2 heures » = essai de 2 h) ;
 *  - ou date limite (+ heure limite facultative).
 * Le resultat est toujours une date absolue (jour) + une heure limite en tranches de 10 min (144 = fin de journee).
 */
final class TokenPlan {

    long until;                                   // dernier jour valable (jours depuis 1970, comme le jeton)
    int units = LicenseCodec.UNITS_PER_DAY;       // heure limite de ce jour (tranches de 10 min)
    int days;                                     // jours vendus (0 pour un essai de quelques heures)
    int hours;                                    // heures vendues en plus des jours
    String err;                                   // non null = refus (message pour l'administrateur)

    private TokenPlan() { }

    static long utcEpochDay(int year, int month0, int day) {
        Calendar u = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        u.clear();
        u.set(year, month0, day, 0, 0, 0);
        return Math.floorDiv(u.getTimeInMillis(), 86400000L);
    }

    /** Date locale (a l'heure du telephone) de l'instant nowMs, en jours depuis 1970. */
    static long localEpochDay(long nowMs, TimeZone tz) {
        Calendar c = Calendar.getInstance(tz);
        c.setTimeInMillis(nowMs);
        return utcEpochDay(c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH));
    }

    /** Fin du jeton en ms : minuit local du jour + units x 10 min. */
    static long endMs(long epochDay, int units, TimeZone tz) {
        Calendar u = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        u.setTimeInMillis(epochDay * 86400000L);
        Calendar c = Calendar.getInstance(tz);
        c.clear();
        c.set(u.get(Calendar.YEAR), u.get(Calendar.MONTH), u.get(Calendar.DAY_OF_MONTH), 0, 0, 0);
        c.add(Calendar.MINUTE, units * 10);
        return c.getTimeInMillis();
    }

    /** Heures restantes (arrondies au-dessus, au moins 1) jusqu'a la fin d'un jeton a heure limite. */
    private static int hoursLeft(long epochDay, int units, long nowMs, TimeZone tz) {
        long left = endMs(epochDay, units, tz) - nowMs;
        return (int) Math.max(1L, (left + 3599999L) / 3600000L);
    }

    /**
     * @param daysIn  jours saisis (0 si vide, -1 si illisible)
     * @param hoursIn heures saisies (0 si vide, -1 si illisible)
     */
    static TokenPlan compute(boolean untilMode, long untilEpochDay, int endUnits, int daysIn, int hoursIn, long nowMs, TimeZone tz) {
        TokenPlan p = new TokenPlan();
        long today = localEpochDay(nowMs, tz);
        if (untilMode) {
            p.until = untilEpochDay;
            if (p.until < today) { p.err = "La date limite doit être aujourd'hui ou plus tard"; return p; }
            p.units = endUnits;
            p.days = (int) Math.max(0L, Math.min(Integer.MAX_VALUE, p.until - today));
            if (p.until == today) p.hours = hoursLeft(p.until, p.units, nowMs, tz);       // aujourd'hui : « 0 jour N heures »
        } else {
            int d = daysIn;
            int h = hoursIn;
            if (d < 0 || h < 0) { p.err = "Jours et heures : des nombres entiers"; return p; }
            if (d > LicenseCodec.MAX_DAYS) { p.err = "Jours : au plus " + LicenseCodec.MAX_DAYS; return p; }
            if (h > 23) { p.err = "Heures : de 0 à 23 (au-delà, utilisez les jours)"; return p; }
            if (d == 0 && h == 0) {
                if (endUnits >= LicenseCodec.UNITS_PER_DAY) { p.err = "Indiquez une durée : au moins 1 heure ou 1 jour"; return p; }
                p.until = today;                                                          // 0 jour, jusqu'a l'heure limite d'aujourd'hui
                p.units = endUnits;
                p.hours = hoursLeft(p.until, p.units, nowMs, tz);
            } else if (h == 0) {
                p.until = today + d;                                                      // jours entiers (+ heure limite facultative)
                p.units = endUnits;
                p.days = d;
            } else {
                Calendar c = Calendar.getInstance(tz);                                    // « d jours h heures » a partir de maintenant
                c.setTimeInMillis(nowMs);
                c.add(Calendar.DAY_OF_YEAR, d);
                c.add(Calendar.HOUR_OF_DAY, h);
                int mins = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
                        + (c.get(Calendar.SECOND) > 0 || c.get(Calendar.MILLISECOND) > 0 ? 1 : 0);
                int u = (mins + 9) / 10;                                                  // arrondi AU-DESSUS : jamais moins que demande
                p.until = utcEpochDay(c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH));
                if (u <= 0) { p.until -= 1; u = LicenseCodec.UNITS_PER_DAY; }             // pile minuit = fin du jour precedent
                p.units = Math.min(u, LicenseCodec.UNITS_PER_DAY);
                p.days = d;
                p.hours = h;
            }
        }
        long off = p.until - LicenseCodec.DATE_BASE_EPOCH_DAY;
        if (off < 0 || off > LicenseCodec.MAX_DATE_OFFSET) { p.err = "Date hors limites"; return p; }
        if (p.units < LicenseCodec.UNITS_PER_DAY && endMs(p.until, p.units, tz) <= nowMs + 60000L) {
            p.err = "L'heure limite (" + fmtUnits(p.units) + ") est déjà passée";
        }
        return p;
    }

    /** Jeton public (essai, tout telephone) : au plus 30 jours. TurboBot refuse un jeton public valable plus de 31 jours. */
    static final int PUBLIC_MAX_DAYS = 30;
    /** Marge de 10 min sous les 31 jours de TurboBot (horloge du client, arrondis). */
    static final long PUBLIC_MAX_MS = 31L * 86400000L - 10L * 60000L;

    /** Fin d'un jeton public : une date limite (+ heure limite), au plus {@link #PUBLIC_MAX_DAYS} jours a partir d'aujourd'hui. */
    static TokenPlan computePublic(long untilEpochDay, int endUnits, long nowMs, TimeZone tz) {
        TokenPlan p = compute(true, untilEpochDay, endUnits, 0, 0, nowMs, tz);
        if (p.err != null) return p;
        long today = localEpochDay(nowMs, tz);
        if (p.until > today + PUBLIC_MAX_DAYS || endMs(p.until, p.units, tz) - nowMs > PUBLIC_MAX_MS) {
            p.err = "Jeton public : " + PUBLIC_MAX_DAYS + " jours au maximum à partir d'aujourd'hui";
        }
        return p;
    }

    static String fmtUnits(int units) {
        int min = units * 10;
        return String.format(java.util.Locale.FRANCE, "%02d:%02d", (min / 60) % 24, min % 60);
    }

    /** « 30 j », « 0 j 2 h », « 1 j 6 h ». */
    static String durText(int days, int hours) {
        return days + " j" + (hours > 0 ? " " + hours + " h" : "");
    }
}
