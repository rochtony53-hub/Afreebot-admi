package mg.afreebot.admin;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/** Application Admin : fabrique les jetons de licence d'AfreeBot (rien d'autre). */
public class AdminActivity extends Activity {

    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final int HISTORY_MAX = 40;
    private static final int[] PRESETS = {4, 7, 30, 90};

    private AdminKeys keys;
    private SharedPreferences histPrefs;

    private TextView pillText;
    private EditText etDays;
    private EditText etNote;
    private EditText etDevice;
    private EditText etVerify;
    private final TextView[] chips = new TextView[PRESETS.length];
    private final TextView[] modeChips = new TextView[2];
    private LinearLayout durationBox;
    private LinearLayout dateBox;
    private TextView tvUntil;
    private boolean untilMode;
    private long untilEpochDay;
    private static final long DAY_MS = 86400000L;

    private LinearLayout resultCard;
    private TextView tvToken;
    private TextView tvSummary;
    private String lastToken = "";
    private int lastDays;
    private long lastUntil;       // > 0 : jeton a date limite
    private boolean lastBound;

    private LinearLayout historyBox;

    // =====================================================================
    //  Cycle de vie
    // =====================================================================

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        keys = new AdminKeys(this);
        histPrefs = getSharedPreferences("afreebot_admin_history", MODE_PRIVATE);
        try {
            keys.ensure();
        } catch (Exception e) {
            toast("Impossible de créer la clé : " + e.getMessage());
        }
        setContentView(buildUi());
        selectPreset(30);
        setUntil(endOfMonthEpochDay(0));
        setMode(false);
        refreshHistory();
        pillText.setText("Clé prête · empreinte " + keys.fingerprint());
    }

    // =====================================================================
    //  Dates (jours depuis le 1er janvier 1970, comme le jeton)
    // =====================================================================

    private static long utcEpochDay(int year, int month0, int day) {
        Calendar u = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        u.clear();
        u.set(year, month0, day, 0, 0, 0);
        return Math.floorDiv(u.getTimeInMillis(), DAY_MS);
    }

    private static int[] ymd(long epochDay) {
        Calendar u = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        u.setTimeInMillis(epochDay * DAY_MS);
        return new int[]{u.get(Calendar.YEAR), u.get(Calendar.MONTH), u.get(Calendar.DAY_OF_MONTH)};
    }

    private static String fmtDay(long epochDay) {
        int[] d = ymd(epochDay);
        return String.format(Locale.FRANCE, "%02d/%02d/%04d", d[2], d[1] + 1, d[0]);
    }

    private static long todayEpochDay() {
        Calendar c = Calendar.getInstance();            // date locale du telephone
        return utcEpochDay(c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH));
    }

    private static long endOfMonthEpochDay(int monthsAhead) {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.DAY_OF_MONTH, 1);
        c.add(Calendar.MONTH, monthsAhead);
        c.set(Calendar.DAY_OF_MONTH, c.getActualMaximum(Calendar.DAY_OF_MONTH));
        return utcEpochDay(c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH));
    }

    private static long endOfYearEpochDay() {
        return utcEpochDay(Calendar.getInstance().get(Calendar.YEAR), Calendar.DECEMBER, 31);
    }

    // =====================================================================
    //  Outils de dessin
    // =====================================================================

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private int c(int res) {
        return getColor(res);
    }

    private GradientDrawable rounded(int color, int radiusDp, int strokeColor, int strokeDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0) g.setStroke(dp(strokeDp), strokeColor);
        return g;
    }

    private TextView text(String s, int sp, int colorRes, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(c(colorRes));
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        return t;
    }

    private LinearLayout.LayoutParams lp(int w, int h, int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(dp(l), dp(t), dp(r), dp(b));
        return p;
    }

    private LinearLayout card() {
        LinearLayout k = new LinearLayout(this);
        k.setOrientation(LinearLayout.VERTICAL);
        k.setBackground(rounded(c(R.color.card), 18, c(R.color.border), 1));
        k.setPadding(dp(16), dp(16), dp(16), dp(16));
        k.setLayoutParams(lp(MATCH, WRAP, 16, 0, 16, 12));
        return k;
    }

    private TextView sectionTitle(String s, int colorRes) {
        TextView t = text(s, 16, colorRes, true);
        t.setPadding(0, 0, 0, dp(8));
        return t;
    }

    private TextView primaryButton(String label, int fromRes, int toRes, View.OnClickListener l) {
        TextView b = text(label, 15, R.color.ink, true);
        b.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{c(fromRes), c(toRes)});
        g.setCornerRadius(dp(14));
        b.setBackground(g);
        b.setPadding(dp(16), dp(14), dp(16), dp(14));
        b.setClickable(true);
        b.setOnClickListener(l);
        b.setLayoutParams(lp(MATCH, WRAP, 0, 12, 0, 0));
        return b;
    }

    private TextView outlineButton(String label, int accentRes, View.OnClickListener l) {
        TextView b = text(label, 14, accentRes, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(rounded(c(R.color.field), 14, c(accentRes), 1));
        b.setPadding(dp(14), dp(12), dp(14), dp(12));
        b.setClickable(true);
        b.setOnClickListener(l);
        b.setLayoutParams(lp(MATCH, WRAP, 0, 10, 0, 0));
        return b;
    }

    private EditText field(String hint, boolean numeric, boolean multiline) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(c(R.color.muted));
        e.setTextColor(c(R.color.text));
        e.setTextSize(multiline ? 12 : 15);
        if (multiline) {
            e.setTypeface(Typeface.MONOSPACE);
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            e.setMinLines(3);
            e.setGravity(Gravity.TOP | Gravity.START);
        } else {
            e.setSingleLine(true);
            e.setInputType(numeric ? InputType.TYPE_CLASS_NUMBER : InputType.TYPE_CLASS_TEXT);
        }
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_focused}, rounded(c(R.color.field), 12, c(R.color.cyan), 2));
        bg.addState(new int[]{}, rounded(c(R.color.field), 12, c(R.color.border), 1));
        e.setBackground(bg);
        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        return e;
    }

    private TextView label(String s) {
        TextView t = text(s, 12, R.color.muted, false);
        t.setPadding(dp(2), dp(12), 0, dp(4));
        return t;
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private void copy(String label, String value) {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText(label, value));
        } catch (Throwable ignored) { }
    }

    private void share(String message) {
        try {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_TEXT, message);
            startActivity(Intent.createChooser(send, "Envoyer le jeton"));
        } catch (Throwable t) {
            toast("Partage impossible");
        }
    }

    // =====================================================================
    //  Interface
    // =====================================================================

    private View buildUi() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(c(R.color.bg));
        sv.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        sv.addView(root, new ViewGroup.LayoutParams(MATCH, WRAP));

        root.addView(buildHeader());
        root.addView(buildNewTokenCard());
        root.addView(buildResultCard());
        root.addView(buildHistoryCard());
        root.addView(buildVerifyCard());
        root.addView(buildKeyCard());

        TextView foot = text("Un jeton signé ne peut être fabriqué que par ce téléphone.", 11, R.color.muted, false);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(dp(16), dp(6), dp(16), dp(28));
        root.addView(foot, new LinearLayout.LayoutParams(MATCH, WRAP));
        return sv;
    }

    private View buildHeader() {
        LinearLayout h = new LinearLayout(this);
        h.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF1A1450, 0xFF0E1D4A, c(R.color.card)});
        float r = dp(30);
        g.setCornerRadii(new float[]{0, 0, 0, 0, r, r, r, r});
        g.setStroke(dp(1), c(R.color.border));
        h.setBackground(g);
        h.setPadding(dp(20), dp(16), dp(20), dp(22));
        h.setLayoutParams(lp(MATCH, WRAP, 0, 0, 0, 16));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.robot_logo);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        top.addView(logo, new LinearLayout.LayoutParams(dp(64), dp(64)));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.addView(text("AfreeBot Admin", 24, R.color.text, true));
        titles.addView(text("Jetons de licence", 13, R.color.cyan, false));
        top.addView(titles, lp(WRAP, WRAP, 14, 0, 0, 0));
        h.addView(top);

        LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setBackground(rounded(c(R.color.field), 20, c(R.color.border), 1));
        pill.setPadding(dp(12), dp(6), dp(14), dp(6));
        pill.addView(text("\u25CF", 14, R.color.green, false));
        pillText = text("", 13, R.color.text, true);
        pill.addView(pillText, lp(WRAP, WRAP, 6, 0, 0, 0));
        h.addView(pill, lp(WRAP, WRAP, 0, 16, 0, 0));
        return h;
    }

    private View buildNewTokenCard() {
        LinearLayout k = card();
        k.addView(sectionTitle("Nouveau jeton", R.color.cyan));

        k.addView(label("Type de jeton"));
        LinearLayout modeRow = new LinearLayout(this);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] modeNames = {"Durée après activation", "Date limite"};
        for (int i = 0; i < 2; i++) {
            final boolean until = i == 1;
            TextView chip = text(modeNames[i], 13, R.color.text, true);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(4), dp(10), dp(4), dp(10));
            chip.setClickable(true);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { setMode(until); }
            });
            LinearLayout.LayoutParams p = lp(0, WRAP, i == 0 ? 0 : 3, 0, i == 0 ? 3 : 0, 0);
            p.weight = 1f;
            modeRow.addView(chip, p);
            modeChips[i] = chip;
        }
        k.addView(modeRow, new LinearLayout.LayoutParams(MATCH, WRAP));

        // ---- mode 1 : duree a partir de l'activation ----
        durationBox = new LinearLayout(this);
        durationBox.setOrientation(LinearLayout.VERTICAL);
        durationBox.addView(label("Durée après activation (jours)"));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < PRESETS.length; i++) {
            final int d = PRESETS[i];
            TextView chip = text(d + " j", 14, R.color.text, true);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(4), dp(10), dp(4), dp(10));
            chip.setClickable(true);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { selectPreset(d); }
            });
            LinearLayout.LayoutParams p = lp(0, WRAP, i == 0 ? 0 : 3, 0, i == PRESETS.length - 1 ? 0 : 3, 0);
            p.weight = 1f;
            row.addView(chip, p);
            chips[i] = chip;
        }
        durationBox.addView(row, new LinearLayout.LayoutParams(MATCH, WRAP));
        etDays = field("ou saisissez un nombre de jours", true, false);
        durationBox.addView(etDays, lp(MATCH, WRAP, 0, 10, 0, 0));
        etDays.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c2) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c2) { }
            @Override public void afterTextChanged(android.text.Editable e) { highlightChips(); }
        });
        durationBox.addView(text("Les jours comptent à partir de l'activation. Un jeton jamais utilisé n'expire pas. "
                + "Usage unique par téléphone.", 11, R.color.muted, false), lp(MATCH, WRAP, 0, 8, 0, 0));
        k.addView(durationBox);

        // ---- mode 2 : valable jusqu'a une date (meme pour les clients deja actifs ou neufs) ----
        dateBox = new LinearLayout(this);
        dateBox.setOrientation(LinearLayout.VERTICAL);
        dateBox.addView(label("Dernier jour valable (inclus)"));
        tvUntil = text("", 16, R.color.cyan, true);
        tvUntil.setGravity(Gravity.CENTER);
        tvUntil.setBackground(rounded(c(R.color.field), 12, c(R.color.cyan), 1));
        tvUntil.setPadding(dp(12), dp(14), dp(12), dp(14));
        tvUntil.setClickable(true);
        tvUntil.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { pickDate(); }
        });
        dateBox.addView(tvUntil, new LinearLayout.LayoutParams(MATCH, WRAP));
        LinearLayout quick = new LinearLayout(this);
        quick.setOrientation(LinearLayout.HORIZONTAL);
        String[] qn = {"Fin du mois", "Fin du mois +1", "Fin d'année"};
        final long[] qd = {endOfMonthEpochDay(0), endOfMonthEpochDay(1), endOfYearEpochDay()};
        for (int i = 0; i < 3; i++) {
            final long day = qd[i];
            TextView chip = text(qn[i], 12, R.color.text, true);
            chip.setGravity(Gravity.CENTER);
            chip.setBackground(rounded(c(R.color.field), 12, c(R.color.border), 1));
            chip.setPadding(dp(4), dp(10), dp(4), dp(10));
            chip.setClickable(true);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { setUntil(day); }
            });
            LinearLayout.LayoutParams p = lp(0, WRAP, i == 0 ? 0 : 3, 0, i == 2 ? 0 : 3, 0);
            p.weight = 1f;
            quick.addView(chip, p);
        }
        dateBox.addView(quick, lp(MATCH, WRAP, 0, 8, 0, 0));
        dateBox.addView(text("Le jeton cesse de marcher après cette date, pour TOUS les téléphones (nouveaux ou déjà "
                + "activés). Idéal à partager à plusieurs : la date compte, pas le jour d'activation.", 11, R.color.muted, false),
                lp(MATCH, WRAP, 0, 8, 0, 0));
        k.addView(dateBox);

        k.addView(label("Note sur le client (facultatif)"));
        etNote = field("ex. Rakoto — Mahajanga", false, false);
        k.addView(etNote);

        k.addView(label("Code appareil du client (facultatif)"));
        etDevice = field("ex. A1B2-C3D4 : le jeton ne marchera que sur ce téléphone", false, false);
        k.addView(etDevice);

        k.addView(primaryButton("GÉNÉRER LE JETON", R.color.cyan, R.color.green, new View.OnClickListener() {
            @Override public void onClick(View v) { onGenerate(); }
        }));
        return k;
    }

    private void setMode(boolean until) {
        untilMode = until;
        durationBox.setVisibility(until ? View.GONE : View.VISIBLE);
        dateBox.setVisibility(until ? View.VISIBLE : View.GONE);
        for (int i = 0; i < 2; i++) {
            boolean on = (i == 1) == until;
            modeChips[i].setBackground(rounded(on ? c(R.color.cyan) : c(R.color.field), 12,
                    on ? c(R.color.cyan) : c(R.color.border), 1));
            modeChips[i].setTextColor(on ? c(R.color.ink) : c(R.color.text));
        }
    }

    private void setUntil(long epochDay) {
        untilEpochDay = epochDay;
        tvUntil.setText("Jusqu'au " + fmtDay(epochDay) + " (inclus)");
    }

    private void pickDate() {
        int[] d = ymd(untilEpochDay);
        new DatePickerDialog(this, (view, y, m, day) -> setUntil(utcEpochDay(y, m, day)), d[0], d[1], d[2]).show();
    }

    private void selectPreset(int days) {
        etDays.setText(String.valueOf(days));
        etDays.setSelection(etDays.getText().length());
        highlightChips();
    }

    private void highlightChips() {
        int cur = parseDays();
        for (int i = 0; i < PRESETS.length; i++) {
            boolean on = cur == PRESETS[i];
            chips[i].setBackground(rounded(on ? c(R.color.cyan) : c(R.color.field), 12,
                    on ? c(R.color.cyan) : c(R.color.border), 1));
            chips[i].setTextColor(on ? c(R.color.ink) : c(R.color.text));
        }
    }

    private int parseDays() {
        try {
            return Integer.parseInt(etDays.getText().toString().trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private View buildResultCard() {
        resultCard = card();
        resultCard.addView(sectionTitle("Jeton prêt", R.color.green));
        tvSummary = text("", 13, R.color.muted, false);
        resultCard.addView(tvSummary);
        tvToken = text("", 13, R.color.text, false);
        tvToken.setTypeface(Typeface.MONOSPACE);
        tvToken.setTextIsSelectable(true);
        tvToken.setBackground(rounded(c(R.color.field), 12, c(R.color.green), 1));
        tvToken.setPadding(dp(12), dp(12), dp(12), dp(12));
        resultCard.addView(tvToken, lp(MATCH, WRAP, 0, 10, 0, 0));
        resultCard.addView(outlineButton("Copier le jeton", R.color.green, new View.OnClickListener() {
            @Override public void onClick(View v) {
                copy("Jeton AfreeBot", lastToken);
                toast("Jeton copié");
            }
        }));
        resultCard.addView(primaryButton("ENVOYER (WhatsApp, SMS…)", R.color.green, R.color.cyan, new View.OnClickListener() {
            @Override public void onClick(View v) { share(shareText(lastToken, lastDays, lastUntil, lastBound)); }
        }));
        resultCard.setVisibility(View.GONE);
        return resultCard;
    }

    private String shareText(String token, int days, long until, boolean bound) {
        String what = until > 0 ? "valable jusqu'au " + fmtDay(until) + " inclus" : days + " jours";
        return "Votre jeton AfreeBot (" + what + ") :\n\n" + token + "\n\n"
                + "1. Ouvrez AfreeBot\n"
                + "2. Dans « Licence », collez le jeton\n"
                + "3. Touchez « Activer le jeton »\n\n"
                + (until > 0
                ? "Ce jeton ne fonctionne plus après le " + fmtDay(until) + "."
                : "Les " + days + " jours commencent à l'activation. Ce jeton ne peut servir qu'une seule fois")
                + (bound ? (until > 0 ? " Il est réservé à votre téléphone." : ", uniquement sur votre téléphone.")
                : (until > 0 ? "" : "."));
    }

    private void onGenerate() {
        int days = 0;
        if (!untilMode) {
            days = parseDays();
            if (days < 1 || days > LicenseCodec.MAX_DAYS) {
                toast("Durée : entre 1 et " + LicenseCodec.MAX_DAYS + " jours");
                return;
            }
        } else {
            long off = untilEpochDay - LicenseCodec.DATE_BASE_EPOCH_DAY;
            if (untilEpochDay < todayEpochDay()) {
                toast("La date limite doit être aujourd'hui ou plus tard");
                return;
            }
            if (off < 0 || off > LicenseCodec.MAX_DATE_OFFSET) {
                toast("Date hors limites");
                return;
            }
        }
        byte[] tag = new byte[4];
        String devCode = "";
        String dev = etDevice.getText().toString().trim();
        if (!dev.isEmpty()) {
            byte[] parsed = LicenseCodec.parseDeviceCode(dev);
            if (parsed == null) {
                toast("Code appareil invalide (ex. A1B2-C3D4)");
                return;
            }
            tag = parsed;
            devCode = LicenseCodec.deviceCode(parsed);
        }
        try {
            byte[] id = new byte[8];
            new SecureRandom().nextBytes(id);
            long until = untilMode ? untilEpochDay : 0L;
            String token = untilMode
                    ? LicenseCodec.createUntil(keys.privateKey(), id, until, tag)
                    : LicenseCodec.create(keys.privateKey(), id, days, tag);
            // controle immediat : le jeton doit etre accepte par notre propre cle publique
            LicenseCodec.Result chk = LicenseCodec.verify(keys.publicKey(), token);
            boolean good = chk.code == LicenseCodec.OK
                    && (untilMode ? chk.token.absolute && chk.token.untilEpochDay == until
                    : !chk.token.absolute && chk.token.days == days);
            if (!good) {
                toast("Erreur interne : jeton non valide, réessayez");
                return;
            }
            lastToken = token;
            lastDays = days;
            lastUntil = until;
            lastBound = !devCode.isEmpty();
            addHistory(token, days, until, etNote.getText().toString().trim(), devCode);
            tvSummary.setText((until > 0 ? "Valable jusqu'au " + fmtDay(until) + " inclus"
                    : days + " jours après activation")
                    + " · " + (lastBound ? "lié à l'appareil " + devCode : "utilisable sur n'importe quel appareil")
                    + (until > 0 ? " · partageable" : " · usage unique"));
            tvToken.setText(token);
            resultCard.setVisibility(View.VISIBLE);
            copy("Jeton AfreeBot", token);
            toast("Jeton créé et copié");
            refreshHistory();
        } catch (Exception e) {
            toast("Échec : " + e.getMessage());
        }
    }

    // ---- Historique ----

    private View buildHistoryCard() {
        LinearLayout k = card();
        k.addView(sectionTitle("Historique", R.color.violet));
        TextView hint = text("Touchez un jeton pour le copier, maintenez pour l'envoyer.", 12, R.color.muted, false);
        k.addView(hint);
        historyBox = new LinearLayout(this);
        historyBox.setOrientation(LinearLayout.VERTICAL);
        k.addView(historyBox, lp(MATCH, WRAP, 0, 8, 0, 0));
        k.addView(outlineButton("Effacer l'historique", R.color.red, new View.OnClickListener() {
            @Override public void onClick(View v) {
                new AlertDialog.Builder(AdminActivity.this)
                        .setTitle("Effacer l'historique ?")
                        .setMessage("Les jetons déjà envoyés restent valides ; seule la liste de cet écran est effacée.")
                        .setPositiveButton("Effacer", (d, w) -> {
                            histPrefs.edit().remove("items").apply();
                            refreshHistory();
                        })
                        .setNegativeButton("Annuler", null)
                        .show();
            }
        }));
        return k;
    }

    private void addHistory(String token, int days, long until, String note, String dev) {
        try {
            JSONArray old = new JSONArray(histPrefs.getString("items", "[]"));
            JSONArray out = new JSONArray();
            JSONObject o = new JSONObject();
            o.put("t", token);
            o.put("d", days);
            o.put("u", until);
            o.put("n", note);
            o.put("v", dev);
            o.put("ts", System.currentTimeMillis());
            out.put(o);
            for (int i = 0; i < old.length() && out.length() < HISTORY_MAX; i++) out.put(old.get(i));
            histPrefs.edit().putString("items", out.toString()).apply();
        } catch (Exception ignored) { }
    }

    private void refreshHistory() {
        historyBox.removeAllViews();
        try {
            JSONArray a = new JSONArray(histPrefs.getString("items", "[]"));
            if (a.length() == 0) {
                historyBox.addView(text("Aucun jeton pour l'instant.", 13, R.color.muted, false));
                return;
            }
            SimpleDateFormat f = new SimpleDateFormat("dd/MM HH:mm", Locale.FRANCE);
            for (int i = 0; i < a.length(); i++) {
                final JSONObject o = a.getJSONObject(i);
                final String token = o.getString("t");
                final int days = o.getInt("d");
                final long until = o.optLong("u", 0L);
                String note = o.optString("n", "");
                String dev = o.optString("v", "");
                String line1 = (until > 0 ? "jusqu'au " + fmtDay(until) : days + " j") + (note.isEmpty() ? "" : " · " + note) + (dev.isEmpty() ? "" : " · lié " + dev);
                TextView row = text(line1 + "\n" + f.format(new Date(o.getLong("ts"))) + " · " + token.substring(0, 17) + "…",
                        13, R.color.text, false);
                row.setBackground(rounded(c(R.color.field), 12, c(R.color.border), 1));
                row.setPadding(dp(12), dp(10), dp(12), dp(10));
                row.setClickable(true);
                row.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        copy("Jeton AfreeBot", token);
                        toast("Jeton copié");
                    }
                });
                row.setOnLongClickListener(new View.OnLongClickListener() {
                    @Override public boolean onLongClick(View v) {
                        share(shareText(token, days, until, !o.optString("v", "").isEmpty()));
                        return true;
                    }
                });
                historyBox.addView(row, lp(MATCH, WRAP, 0, 0, 0, 8));
            }
        } catch (Exception e) {
            historyBox.addView(text("Historique illisible.", 13, R.color.red, false));
        }
    }

    // ---- Verification ----

    private View buildVerifyCard() {
        LinearLayout k = card();
        k.addView(sectionTitle("Vérifier un jeton", R.color.amber));
        k.addView(text("Utile au support : contrôle qu'un jeton est authentique et sa durée.", 12, R.color.muted, false));
        etVerify = field("Collez un jeton ici", false, true);
        k.addView(etVerify, lp(MATCH, WRAP, 0, 8, 0, 0));
        k.addView(outlineButton("Vérifier", R.color.amber, new View.OnClickListener() {
            @Override public void onClick(View v) { onVerify(); }
        }));
        return k;
    }

    private void onVerify() {
        String t = etVerify.getText().toString().trim();
        if (t.isEmpty()) {
            toast("Collez d'abord un jeton");
            return;
        }
        String msg;
        try {
            LicenseCodec.Result r = LicenseCodec.verify(keys.publicKey(), t);
            if (r.code == LicenseCodec.OK) {
                msg = "Jeton AUTHENTIQUE (signé par votre clé).\n\n" + (r.token.absolute
                        ? "Valable jusqu'au " + fmtDay(r.token.untilEpochDay) + " inclus (quelle que soit la date d'activation)"
                        : "Durée : " + r.token.days + " jours après activation") + "\n"
                        + "Appareil : " + (r.token.isDeviceBound()
                        ? "lié au code " + LicenseCodec.deviceCode(r.token.device) : "tout appareil") + "\n"
                        + "Identifiant : " + r.token.idHex() + "\n\n"
                        + "Cette application ne peut pas savoir si le jeton a déjà été utilisé : "
                        + "c'est le téléphone du client qui s'en souvient.";
            } else if (r.code == LicenseCodec.BAD_SIGNATURE) {
                msg = "Signature INVALIDE : ce jeton n'a pas été créé avec votre clé.";
            } else {
                msg = "Jeton illisible (format incorrect ou incomplet).";
            }
        } catch (Exception e) {
            msg = "Vérification impossible : " + e.getMessage();
        }
        new AlertDialog.Builder(this).setTitle("Résultat").setMessage(msg).setPositiveButton("OK", null).show();
    }

    // ---- Cle de signature ----

    private View buildKeyCard() {
        LinearLayout k = card();
        k.addView(sectionTitle("Clé de signature", R.color.pink));
        k.addView(text("La clé PUBLIQUE se copie une seule fois dans AfreeBot. La clé PRIVÉE ne doit jamais être partagée.",
                12, R.color.muted, false));
        TextView pub = text(keys.publicB64(), 10, R.color.text, false);
        pub.setTypeface(Typeface.MONOSPACE);
        pub.setTextIsSelectable(true);
        pub.setBackground(rounded(c(R.color.field), 12, c(R.color.border), 1));
        pub.setPadding(dp(10), dp(8), dp(10), dp(8));
        k.addView(pub, lp(MATCH, WRAP, 0, 8, 0, 0));

        k.addView(outlineButton("Copier la commande Termux (installer la clé dans AfreeBot)", R.color.cyan, new View.OnClickListener() {
            @Override public void onClick(View v) {
                copy("Commande Termux", termuxCommand());
                toast("Commande copiée : collez-la dans Termux");
            }
        }));
        k.addView(outlineButton("Copier la clé publique seule", R.color.cyan, new View.OnClickListener() {
            @Override public void onClick(View v) {
                copy("Clé publique", keys.publicB64());
                toast("Clé publique copiée");
            }
        }));
        k.addView(outlineButton("Sauvegarder la clé privée", R.color.amber, new View.OnClickListener() {
            @Override public void onClick(View v) { onBackup(); }
        }));
        k.addView(outlineButton("Restaurer une sauvegarde", R.color.red, new View.OnClickListener() {
            @Override public void onClick(View v) { onRestore(); }
        }));
        return k;
    }

    private String termuxCommand() {
        return "cd ~/Afree-bot && printf '%s\\n' '" + keys.publicB64()
                + "' > app/src/main/assets/license_pubkey.txt && git add -A"
                + " && git commit -m \"Licence : cle publique\" && git push";
    }

    private void onBackup() {
        new AlertDialog.Builder(this)
                .setTitle("Sauvegarder la clé privée")
                .setMessage("Le texte copié permet de signer des jetons. Collez-le dans un endroit PRIVÉ "
                        + "(Messages enregistrés, gestionnaire de mots de passe…), jamais dans un groupe.\n\n"
                        + "Si vous perdez ce téléphone sans sauvegarde, il faudra créer une nouvelle clé "
                        + "et reconstruire AfreeBot.")
                .setPositiveButton("Copier la sauvegarde", (d, w) -> {
                    copy("Sauvegarde clé AfreeBot", keys.exportBackup());
                    toast("Sauvegarde copiée : rangez-la en lieu sûr");
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void onRestore() {
        final EditText e = field("Collez la sauvegarde (AFB1:…)", false, true);
        new AlertDialog.Builder(this)
                .setTitle("Restaurer une sauvegarde")
                .setMessage("Remplace la clé actuelle. Les jetons déjà créés avec l'ancienne clé ne seront plus acceptés "
                        + "par un AfreeBot construit avec la nouvelle.")
                .setView(e)
                .setPositiveButton("Restaurer", (d, w) -> {
                    String err = keys.importBackup(e.getText().toString());
                    if (err == null) {
                        pillText.setText("Clé restaurée · empreinte " + keys.fingerprint());
                        toast("Clé restaurée. Rouvrez l'application pour actualiser l'écran.");
                    } else {
                        toast(err);
                    }
                })
                .setNegativeButton("Annuler", null)
                .show();
    }
}
