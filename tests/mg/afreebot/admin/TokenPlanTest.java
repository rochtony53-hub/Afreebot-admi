package mg.afreebot.admin;

import java.util.Calendar;
import java.util.TimeZone;

/** Tests JVM du calcul de fin de jeton : « 0 jour 2 heures », jours + heures, date limite. */
public class TokenPlanTest {
    static int total, fails;

    static void check(String name, boolean ok) {
        total++;
        if (!ok) { fails++; System.out.println("ECHEC: " + name); }
    }

    static long at(TimeZone tz, int y, int mo, int d, int h, int mi, int s) {
        Calendar c = Calendar.getInstance(tz);
        c.clear();
        c.set(y, mo - 1, d, h, mi, s);
        return c.getTimeInMillis();
    }

    public static void main(String[] a) {
        TimeZone tz = TimeZone.getTimeZone("Indian/Antananarivo");       // UTC+3
        long now = at(tz, 2026, 12, 10, 5, 25, 0);
        long today = TokenPlan.localEpochDay(now, tz);
        final int D = LicenseCodec.UNITS_PER_DAY;

        // ---- essais : « 0 jour 2 heures », « 0 jour 4 heures » ----
        TokenPlan p = TokenPlan.compute(false, 0, D, 0, 2, now, tz);
        check("0 j 2 h : pas d'erreur", p.err == null);
        check("0 j 2 h : jours = 0, heures = 2", p.days == 0 && p.hours == 2);
        check("0 j 2 h : meme jour", p.until == today);
        check("0 j 2 h : fin 07:30 (arrondi au-dessus)", p.units == 45);
        check("0 j 2 h : jamais moins que 2 h", TokenPlan.endMs(p.until, p.units, tz) >= now + 2 * 3600000L);
        check("0 j 2 h : moins de 2 h 10", TokenPlan.endMs(p.until, p.units, tz) < now + 2 * 3600000L + 600000L);
        p = TokenPlan.compute(false, 0, D, 0, 4, now, tz);
        check("0 j 4 h : fin 09:30", p.err == null && p.days == 0 && p.hours == 4 && p.until == today && p.units == 57);

        // ---- secondes : arrondi toujours au-dessus ----
        long now30 = at(tz, 2026, 12, 10, 5, 25, 30);
        p = TokenPlan.compute(false, 0, D, 0, 2, now30, tz);
        check("secondes : fin 07:30", p.until == today && p.units == 45);
        check("secondes : >= 2 h", TokenPlan.endMs(p.until, p.units, tz) >= now30 + 2 * 3600000L);

        // ---- pile sur une tranche de 10 min ----
        long now10 = at(tz, 2026, 12, 10, 5, 30, 0);
        p = TokenPlan.compute(false, 0, D, 0, 2, now10, tz);
        check("pile 07:30 : units 45 (pas de tranche en trop)", p.until == today && p.units == 45);

        // ---- jours + heures ----
        p = TokenPlan.compute(false, 0, D, 1, 6, now, tz);
        check("1 j 6 h : lendemain 11:30", p.err == null && p.until == today + 1 && p.units == 69 && p.days == 1 && p.hours == 6);
        p = TokenPlan.compute(false, 0, D, 0, 20, now, tz);
        check("0 j 20 h : passe minuit -> lendemain 01:30", p.until == today + 1 && p.units == 9 && p.days == 0 && p.hours == 20);
        long late = at(tz, 2026, 12, 10, 22, 50, 0);
        p = TokenPlan.compute(false, 0, D, 0, 1, late, tz);
        check("22:50 + 1 h = 23:50 meme jour", p.until == today && p.units == 143);
        p = TokenPlan.compute(false, 0, D, 0, 2, late, tz);
        check("22:50 + 2 h = 00:50 lendemain", p.until == today + 1 && p.units == 5);
        long eight = at(tz, 2026, 12, 10, 20, 0, 0);
        p = TokenPlan.compute(false, 0, D, 0, 4, eight, tz);
        check("20:00 + 4 h = minuit pile -> fin du jour (144)", p.err == null && p.until == today && p.units == D);

        // ---- jours entiers (comme avant) ----
        p = TokenPlan.compute(false, 0, D, 30, 0, now, tz);
        check("30 j : date + 30, fin de journee", p.err == null && p.until == today + 30 && p.units == D && p.days == 30 && p.hours == 0);
        p = TokenPlan.compute(false, 0, 138, 7, 0, now, tz);
        check("7 j jusqu'a 23h", p.until == today + 7 && p.units == 138 && p.days == 7 && p.hours == 0);

        // ---- 0 jour sans heures ----
        p = TokenPlan.compute(false, 0, D, 0, 0, now, tz);
        check("0 j 0 h sans heure limite : refuse", p.err != null);
        p = TokenPlan.compute(false, 0, 138, 0, 0, now, tz);
        check("0 jour jusqu'a 23h : compte 0 jour + heures restantes", p.err == null && p.until == today && p.units == 138 && p.days == 0 && p.hours == 18);
        p = TokenPlan.compute(false, 0, 30, 0, 0, now, tz);
        check("0 jour jusqu'a 05:00 (deja passe) : refuse", p.err != null && p.err.contains("passée"));

        // ---- erreurs de saisie ----
        check("heures 24 : refuse", TokenPlan.compute(false, 0, D, 0, 24, now, tz).err != null);
        check("jours illisibles : refuse", TokenPlan.compute(false, 0, D, -1, 0, now, tz).err != null);
        check("heures illisibles : refuse", TokenPlan.compute(false, 0, D, 1, -1, now, tz).err != null);
        check("trop de jours : refuse", TokenPlan.compute(false, 0, D, LicenseCodec.MAX_DAYS + 1, 0, now, tz).err != null);

        // ---- date limite ----
        p = TokenPlan.compute(true, today + 12, D, 0, 0, now, tz);
        check("date limite +12 : 12 jours", p.err == null && p.until == today + 12 && p.days == 12 && p.hours == 0);
        p = TokenPlan.compute(true, today, D, 0, 0, now, tz);
        check("date limite aujourd'hui (fin de journee) : 0 jour + heures", p.err == null && p.days == 0 && p.hours == 19);
        p = TokenPlan.compute(true, today, 138, 0, 0, now, tz);
        check("date limite aujourd'hui 23h : 0 jour 18 h", p.err == null && p.days == 0 && p.hours == 18 && p.units == 138);
        p = TokenPlan.compute(true, today - 1, D, 0, 0, now, tz);
        check("date limite hier : refuse", p.err != null);
        p = TokenPlan.compute(true, today + 1, 138, 0, 0, now, tz);
        check("date limite demain 23h : 1 jour", p.err == null && p.days == 1 && p.hours == 0);

        // ---- le resultat se code dans un vrai jeton (jour + tranche) ----
        p = TokenPlan.compute(false, 0, D, 0, 2, now, tz);
        check("jour du jeton dans les limites du format", p.until - LicenseCodec.DATE_BASE_EPOCH_DAY >= 0
                && p.until - LicenseCodec.DATE_BASE_EPOCH_DAY <= LicenseCodec.MAX_DATE_OFFSET && p.units >= 1 && p.units <= D);

        // ---- autre fuseau (UTC) : meme logique ----
        TimeZone utc = TimeZone.getTimeZone("UTC");
        long nowU = at(utc, 2026, 12, 10, 23, 5, 0);
        p = TokenPlan.compute(false, 0, D, 0, 2, nowU, utc);
        check("UTC 23:05 + 2 h = 01:05 lendemain -> arrondi 01:10", p.until == TokenPlan.localEpochDay(nowU, utc) + 1 && p.units == 7);
        check("UTC : fin >= 2 h", TokenPlan.endMs(p.until, p.units, utc) >= nowU + 2 * 3600000L);

        // ---- jeton public : date limite, 30 jours au plus ----
        p = TokenPlan.computePublic(today + 7, D, now, tz);
        check("public +7 j accepte", p.err == null && p.until == today + 7 && p.days == 7);
        p = TokenPlan.computePublic(today + 30, D, now, tz);
        check("public +30 j (fin de journee) accepte", p.err == null && p.until == today + 30);
        check("public +30 j : fin < 31 j apres maintenant", TokenPlan.endMs(p.until, p.units, tz) - now <= 31L * 86400000L);
        p = TokenPlan.computePublic(today + 31, D, now, tz);
        check("public +31 j refuse", p.err != null);
        p = TokenPlan.computePublic(today - 1, D, now, tz);
        check("public hier refuse", p.err != null);
        p = TokenPlan.computePublic(today, D, now, tz);
        check("public aujourd'hui accepte (0 jour + heures)", p.err == null && p.days == 0 && p.hours == 19);
        p = TokenPlan.computePublic(today + 3, 120, now, tz);
        check("public +3 j jusqu'a 20h accepte", p.err == null && p.units == 120);
        long justAfterMidnight = at(tz, 2026, 12, 10, 0, 5, 0);
        long t0 = TokenPlan.localEpochDay(justAfterMidnight, tz);
        p = TokenPlan.computePublic(t0 + 30, D, justAfterMidnight, tz);
        check("public +30 j a 00:05 : jamais accepte au-dela de 31 j", p.err != null
                || TokenPlan.endMs(p.until, p.units, tz) - justAfterMidnight <= 31L * 86400000L);
        for (int hh = 0; hh < 24; hh++) {
            long n2 = at(tz, 2026, 12, 10, hh, 30, 0);
            long t2 = TokenPlan.localEpochDay(n2, tz);
            TokenPlan q = TokenPlan.computePublic(t2 + 30, D, n2, tz);
            check("public +30 j a " + hh + "h30 : fin <= 31 j", q.err != null
                    || TokenPlan.endMs(q.until, q.units, tz) - n2 <= 31L * 86400000L);
        }

        // ---- affichage ----
        check("durText 0 j 2 h", TokenPlan.durText(0, 2).equals("0 j 2 h"));
        check("durText 30 j", TokenPlan.durText(30, 0).equals("30 j"));

        System.out.println("TokenPlan : " + total + " verifications, " + fails + " echec(s)");
        if (fails > 0) System.exit(1);
    }
}
