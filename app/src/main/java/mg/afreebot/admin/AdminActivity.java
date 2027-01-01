package mg.afreebot.admin;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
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

/**
 * AfreeBot Admin : fabrique les jetons de licence d'AfreeBot (rien d'autre).
 *
 * Depuis la version 2.1 : un jeton est TOUJOURS une date limite absolue ET lie au code appareil du client
 * (code obligatoire). Il ne s'active que sur ce telephone ; reinstaller l'application ne redonne aucun jour ;
 * apres la date, il est refuse. AfreeBot 1.9.19 et plus n'accepte que ces jetons.
 */
public class AdminActivity extends Activity {

    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final int HISTORY_MAX = 300;
    private static final int[] PRESETS = {4, 7, 30, 90};          // jours
    private static final int[] PRESET_HOURS = {2, 4, 12};          // essais : « 0 jour 2 heures »…
    /** Premiere version de TurboBot qui a une licence (jetons dates + heures). */
    private static final String MIN_TURBO = "1.6.0";
    private static final String[] PRODUCT_NAME = {"AfreeBot", "TurboBot"};
    private static final String[] PRODUCT_KEY = {"afree", "turbo"};
    /** Valeur « code appareil » d'un jeton public dans l'historique local. */
    private static final String PUBLIC_DEV = "PUBLIC";
    private static final int[] PRODUCT_COLOR = {R.color.cyan, R.color.orange};
    private static final long DAY_MS = 86400000L;
    /** Premiere version d'AfreeBot qui n'accepte QUE les jetons de generation 2. */
    private static final String MIN_BOT = "1.9.19";
    /** Premiere version d'AfreeBot qui comprend l'HEURE limite d'un jeton. */
    private static final String MIN_BOT_HOUR = "1.9.22";
    /** Premiere version d'AfreeBot qui accepte les jetons PUBLICS (sans code appareil, 31 jours au plus). */
    private static final String MIN_BOT_PUBLIC = "1.10.17";

    private static final Typeface GX = Typeface.create("sans-serif-condensed", Typeface.NORMAL);
    private static final Typeface GX_BOLD = Typeface.create("sans-serif-condensed", Typeface.BOLD);

    private AdminKeys keys;
    private SharedPreferences histPrefs;
    private CloudSync cloud;

    // ---- Accueil / statistiques ----
    private TextView tvStatTotal;
    private TextView tvStatMonth;
    private TextView tvStatToday;
    private TextView pillText;

    // ---- Nouveau jeton ----
    private EditText etDays;
    private EditText etHours;
    private final TextView[] hourPresetChips = new TextView[PRESET_HOURS.length];
    private int product;                                          // 0 = AfreeBot, 1 = TurboBot
    private final LinearLayout[] productTiles = new LinearLayout[2];
    private LinearLayout hourLimitBox;
    private Button btnGenerate;
    private EditText etNote;
    private EditText etDevice;
    private final TextView[] chips = new TextView[PRESETS.length];
    private final TextView[] modeChips = new TextView[2];
    private LinearLayout durationBox;
    private LinearLayout dateBox;
    private TextView tvUntil;
    private TextView tvEndPreview;
    private boolean untilMode;
    private long untilEpochDay;
    private int endUnits = LicenseCodec.UNITS_PER_DAY;     // heure limite du dernier jour (10 min ; 144 = fin de journee)
    private TextView tvHour;
    private final TextView[] hourChips = new TextView[4];

    // ---- Resultat ----
    private LinearLayout resultCard;
    private TextView tvToken;
    private TextView tvSummary;
    private String lastToken = "";
    private int lastDays;
    private int lastHours;
    private int lastProduct;
    private long lastUntil;       // > 0 : jeton a date limite
    private int lastUnits = LicenseCodec.UNITS_PER_DAY;
    private boolean lastBound;
    private boolean lastPublic;

    // ---- Jeton public (essai pour tout telephone, AfreeBot 1.10.17+ et TurboBot) ----
    private boolean publicMode;
    private int prodBeforePublic;
    private boolean untilModeBefore;
    private long untilBefore;
    private final TextView[] typeChips = new TextView[2];
    private View prodLabelV, prodRowV, modeLabelV, modeRowV, devLabelV, devHintV;
    private LinearLayout quickRow, pubQuickRow;
    private TextView pubInfo;

    // ---- Historique / verification / cle ----
    private LinearLayout historyBox;
    private EditText etSearch;
    private EditText etVerify;
    private LinearLayout keyBody;
    private TextView keyToggle;

    // =====================================================================
    //  Cycle de vie
    // =====================================================================

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        keys = new AdminKeys(this);
        histPrefs = getSharedPreferences("afreebot_admin_history", MODE_PRIVATE);
        cloud = new CloudSync(this);
        try {
            keys.ensure();
        } catch (Exception e) {
            toast("Impossible de créer la clé : " + e.getMessage());
        }
        setContentView(buildUi());
        selectPreset(30);
        setUntil(endOfMonthEpochDay(0));
        setMode(false);
        setUnits(LicenseCodec.UNITS_PER_DAY);
        setProduct(histPrefs.getInt("product", 0) == 1 ? 1 : 0);
        styleTypeChips();
        refreshHistory();
        refreshStats();
        refreshCloud();
        pillText.setText("CLÉ PRÊTE · EMPREINTE " + keys.fingerprint());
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

    /** « 30/12/2026 » ou « 30/12/2026 à 23:00 » selon l'heure limite (144 = fin de journee). */
    private static String fmtEnd(long epochDay, int units) {
        if (units >= LicenseCodec.UNITS_PER_DAY) return fmtDay(epochDay);
        return fmtDay(epochDay) + " à " + fmtUnits(units);
    }

    private static String fmtUnits(int units) {
        int min = units * 10;
        return String.format(Locale.FRANCE, "%02d:%02d", (min / 60) % 24, min % 60);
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
    //  Briques graphiques (meme style qu'AfreeBot : coins coupes, neon, majuscules espacees)
    // =====================================================================

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private int c(int res) {
        return getColor(res);
    }

    private int alpha(int color, int a) {
        return (color & 0x00FFFFFF) | (a << 24);
    }

    private TextView text(String s, int sp, int colorRes, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(c(colorRes));
        t.setTypeface(bold ? GX_BOLD : GX);
        t.setLetterSpacing(bold ? 0.05f : 0.03f);
        return t;
    }

    private GradientDrawable rounded(int fill, int radiusDp, int strokeColor, int strokeDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0) g.setStroke(dp(strokeDp), strokeColor);
        return g;
    }

    /** Forme gamer a coins coupes (haut-gauche / bas-droit). */
    private Drawable cut(int fill, int strokeColor, int strokeDp, int cutDp) {
        return new GxViews.CutDrawable(fill, fill, strokeColor, dp(strokeDp), dp(cutDp));
    }

    private Drawable cutGradient(int from, int to, int cutDp) {
        return new GxViews.CutDrawable(from, to, 0, 0f, dp(cutDp));
    }

    private Drawable ripple(Drawable content) {
        Drawable mask = new GxViews.CutDrawable(0xFFFFFFFF, 0xFFFFFFFF, 0, 0f, dp(10));
        return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), content, mask);
    }

    /** Lueur coloree sous une vue (Android 9+ pour la couleur, ombre simple avant). */
    private void glow(View v, int color) {
        v.setElevation(dp(6));
        if (Build.VERSION.SDK_INT >= 28) {
            v.setOutlineSpotShadowColor(color);
            v.setOutlineAmbientShadowColor(color);
        }
    }

    private LinearLayout.LayoutParams lp(int w, int h, int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(dp(l), dp(t), dp(r), dp(b));
        return p;
    }

    private LinearLayout card() {
        LinearLayout k = new LinearLayout(this);
        k.setOrientation(LinearLayout.VERTICAL);
        k.setBackground(cut(c(R.color.card), c(R.color.border), 1, 16));
        k.setPadding(dp(16), dp(16), dp(16), dp(16));
        k.setLayoutParams(lp(MATCH, WRAP, 0, 0, 0, 14));
        return k;
    }

    private View sectionTitle(String s, int accentRes) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, 0, 0, dp(8));
        View bar = new View(this);
        bar.setBackground(rounded(c(accentRes), 2, 0, 0));
        row.addView(bar, lp(dp(4), dp(18), 0, 0, 10, 0));
        TextView st = text(s, 15, R.color.text, true);
        st.setAllCaps(true);
        st.setLetterSpacing(0.14f);
        row.addView(st);
        return row;
    }

    private TextView label(String s) {
        TextView t = text(s, 12, R.color.muted, false);
        t.setPadding(dp(2), dp(12), 0, dp(4));
        return t;
    }

    private TextView hint(String s) {
        TextView t = text(s, 11, R.color.muted, false);
        t.setPadding(dp(2), dp(8), 0, 0);
        return t;
    }

    private LinearLayout statTile(int accentRes, String caption, TextView[] ref) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER);
        t.setBackground(cut(c(R.color.field), c(R.color.border), 1, 8));
        t.setPadding(dp(6), dp(12), dp(6), dp(10));
        TextView v = text("0", 24, accentRes, true);
        v.setGravity(Gravity.CENTER);
        v.setShadowLayer(dp(6), 0, 0, c(accentRes));
        TextView cap = text(caption, 11, R.color.muted, false);
        cap.setGravity(Gravity.CENTER);
        t.addView(v, new LinearLayout.LayoutParams(MATCH, WRAP));
        t.addView(cap, new LinearLayout.LayoutParams(MATCH, WRAP));
        ref[0] = v;
        return t;
    }

    private Button baseButton(String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(true);
        b.setTypeface(GX_BOLD);
        b.setLetterSpacing(0.08f);
        b.setTextSize(14);
        b.setStateListAnimator(null);
        b.setPadding(dp(16), dp(12), dp(16), dp(12));
        b.setOnClickListener(l);
        b.setLayoutParams(lp(MATCH, WRAP, 0, 8, 0, 4));
        return b;
    }

    /** Bouton plein, degrade neon, texte sombre. */
    private Button primaryButton(String label, int fromRes, int toRes, View.OnClickListener l) {
        Button b = baseButton(label, l);
        b.setTextColor(c(R.color.ink));
        b.setBackground(ripple(cutGradient(c(fromRes), c(toRes), 10)));
        glow(b, c(fromRes));
        return b;
    }

    /** Bouton a contour neon, fond translucide. */
    private Button outlineButton(String label, int accentRes, View.OnClickListener l) {
        Button b = baseButton(label, l);
        int a = c(accentRes);
        b.setTextColor(a);
        b.setBackground(ripple(cut(alpha(a, 0x14), alpha(a, 0x99), 1, 10)));
        return b;
    }

    /** Bouton discret (action secondaire). */
    private Button ghostButton(String label, View.OnClickListener l) {
        Button b = baseButton(label, l);
        b.setTextColor(c(R.color.muted));
        b.setBackground(ripple(cut(0x00000000, c(R.color.border), 1, 10)));
        return b;
    }

    private EditText field(String hint, boolean numeric, boolean multiline) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(c(R.color.muted));
        e.setTextColor(c(R.color.text));
        e.setTextSize(multiline ? 12 : 15);
        e.setTypeface(multiline ? Typeface.MONOSPACE : GX);
        if (multiline) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            e.setMinLines(3);
            e.setGravity(Gravity.TOP | Gravity.START);
        } else {
            e.setSingleLine(true);
            e.setInputType(numeric ? InputType.TYPE_CLASS_NUMBER : InputType.TYPE_CLASS_TEXT);
        }
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_focused}, cut(c(R.color.field), c(R.color.cyan), 2, 8));
        bg.addState(new int[]{}, cut(c(R.color.field), c(R.color.border), 1, 8));
        e.setBackground(bg);
        e.setPadding(dp(14), dp(11), dp(14), dp(11));
        return e;
    }

    /** Pastille / bouton a bascule (segment ou raccourci). */
    private TextView chip(String label, int sp) {
        TextView t = text(label, sp, R.color.text, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(4), dp(11), dp(4), dp(11));
        t.setClickable(true);
        styleChip(t, false, R.color.cyan);
        return t;
    }

    private void styleChip(TextView t, boolean on, int accentRes) {
        int a = c(accentRes);
        t.setBackground(on ? cutGradient(a, a, 8) : cut(c(R.color.field), c(R.color.border), 1, 8));
        t.setTextColor(on ? c(R.color.ink) : c(R.color.text));
    }

    /** Petite etiquette coloree (type du jeton, appareil, generation). */
    private TextView tag(String label, int accentRes) {
        TextView t = text(label, 10, accentRes, true);
        t.setAllCaps(true);
        t.setLetterSpacing(0.1f);
        t.setPadding(dp(8), dp(3), dp(8), dp(3));
        t.setBackground(cut(alpha(c(accentRes), 0x1A), alpha(c(accentRes), 0x99), 1, 5));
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

    // ---- Navigation (barre du bas) : ACCUEIL · HISTORIQUE · VÉRIFIER · RÉGLAGES ----

    private static final String[] TAB_NAMES = {"Accueil", "Historique", "Vérifier", "Réglages"};
    private static final int[] TAB_COLORS = {R.color.cyan, R.color.violet, R.color.amber, R.color.pink};
    private final LinearLayout[] pages = new LinearLayout[4];
    private final TextView[] navLabels = new TextView[4];
    private final View[] navBars = new View[4];
    private ScrollView mainScroll;
    private TextView keyWarn;
    private String cloudRefFp = "";

    private View buildUi() {
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackgroundColor(c(R.color.bg));

        mainScroll = new ScrollView(this);
        mainScroll.setBackgroundColor(c(R.color.bg));
        mainScroll.setFillViewport(true);
        mainScroll.setVerticalScrollBarEnabled(false);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(20), dp(16), dp(20));
        mainScroll.addView(root, new ViewGroup.LayoutParams(MATCH, WRAP));
        for (int i = 0; i < pages.length; i++) {
            pages[i] = new LinearLayout(this);
            pages[i].setOrientation(LinearLayout.VERTICAL);
            root.addView(pages[i], new LinearLayout.LayoutParams(MATCH, WRAP));
        }

        // ACCUEIL : en-tete, chiffres, creation d'un jeton, puis les panneaux des jetons vendus (un par admin)
        pages[0].addView(buildHeader());
        pages[0].addView(buildStats());
        pages[0].addView(buildKeyWarn());
        pages[0].addView(buildNewTokenCard());
        pages[0].addView(buildResultCard());
        pages[0].addView(buildCloudCard());
        // HISTORIQUE
        pages[1].addView(buildHistoryCard());
        // VERIFIER
        pages[2].addView(buildVerifyCard());
        // REGLAGES : cloud, cle de signature, regles
        pages[3].addView(buildCloudSettingsCard());
        pages[3].addView(buildPublishCard());
        pages[3].addView(buildSelfUpdateCard());
        pages[3].addView(buildKeyCard());
        pages[3].addView(buildRulesCard());
        TextView foot = text("Un jeton signé ne peut être fabriqué que par ce téléphone.", 11, R.color.muted, false);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(dp(8), dp(6), dp(8), dp(8));
        pages[3].addView(foot, new LinearLayout.LayoutParams(MATCH, WRAP));

        outer.addView(mainScroll, new LinearLayout.LayoutParams(MATCH, 0, 1f));
        View line = new View(this);
        line.setBackgroundColor(c(R.color.border));
        outer.addView(line, new LinearLayout.LayoutParams(MATCH, dp(1)));
        outer.addView(buildNav(), new LinearLayout.LayoutParams(MATCH, WRAP));
        showTab(0);
        return outer;
    }

    private View buildNav() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackgroundColor(c(R.color.card));
        for (int i = 0; i < TAB_NAMES.length; i++) {
            final int idx = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER_HORIZONTAL);
            item.setBackground(ripple(rounded(0x00000000, 0, 0, 0)));
            item.setClickable(true);
            View ind = new View(this);
            navBars[i] = ind;
            item.addView(ind, new LinearLayout.LayoutParams(dp(36), dp(3)));
            TextView t = text(TAB_NAMES[i], 11, R.color.muted, true);
            t.setAllCaps(true);
            t.setLetterSpacing(0.1f);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, dp(12), 0, dp(14));
            navLabels[i] = t;
            item.addView(t, new LinearLayout.LayoutParams(WRAP, WRAP));
            item.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showTab(idx); }
            });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, WRAP, 1f);
            bar.addView(item, p);
        }
        return bar;
    }

    private void showTab(int idx) {
        for (int i = 0; i < pages.length; i++) {
            boolean on = i == idx;
            pages[i].setVisibility(on ? View.VISIBLE : View.GONE);
            navLabels[i].setTextColor(c(on ? TAB_COLORS[i] : R.color.muted));
            navBars[i].setBackground(rounded(on ? c(TAB_COLORS[i]) : 0x00000000, 2, 0, 0));
        }
        if (mainScroll != null) mainScroll.scrollTo(0, 0);
    }

    // ---- Alerte : cle de ce telephone differente de celle du principal ----

    private View buildKeyWarn() {
        keyWarn = text("", 12, R.color.red, true);
        keyWarn.setBackground(cut(alpha(c(R.color.red), 0x1A), alpha(c(R.color.red), 0xCC), 1, 10));
        keyWarn.setPadding(dp(12), dp(10), dp(12), dp(10));
        keyWarn.setVisibility(View.GONE);
        keyWarn.setLayoutParams(lp(MATCH, WRAP, 0, 0, 0, 14));
        return keyWarn;
    }

    private boolean keyMismatch() {
        return !cloudRefFp.isEmpty() && !cloudRefFp.equalsIgnoreCase(keys.fingerprint());
    }

    private String keyMismatchText() {
        return "Clé de ce téléphone : " + keys.fingerprint() + ". Clé du principal : " + cloudRefFp + ".\n"
                + "Elles sont DIFFÉRENTES : AfreeBot et TurboBot REFUSERONT les jetons créés ici. Demandez au principal sa sauvegarde "
                + "de clé, puis RÉGLAGES → Clé de signature → Restaurer une sauvegarde.";
    }

    private void updateKeyWarn() {
        if (keyWarn == null) return;
        if (keyMismatch()) {
            keyWarn.setText("⚠ " + keyMismatchText());
            keyWarn.setVisibility(View.VISIBLE);
        } else {
            keyWarn.setVisibility(View.GONE);
        }
    }

    /** Nom affiche d'un admin (le serveur garde le nom technique). */
    private static String alias(String name) {
        if (name == null) return "";
        String n = name.trim().toLowerCase(Locale.ROOT);
        if (n.equals("rabe")) return "Hotafa";
        if (n.equals("rasoa")) return "Tsy Kivy R";
        return name;
    }

    private View miniStat(String value, String label, int accentRes) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER);
        t.setBackground(cut(alpha(c(accentRes), 0x1F), alpha(c(accentRes), 0x80), 1, 8));
        t.setPadding(dp(4), dp(8), dp(4), dp(6));
        TextView v = text(value, 19, accentRes, true);
        v.setGravity(Gravity.CENTER);
        TextView l = text(label, 9, R.color.muted, false);
        l.setAllCaps(true);
        l.setLetterSpacing(0.08f);
        l.setGravity(Gravity.CENTER);
        t.addView(v, new LinearLayout.LayoutParams(MATCH, WRAP));
        t.addView(l, new LinearLayout.LayoutParams(MATCH, WRAP));
        return t;
    }

    private String versionName() {
        try {
            String v = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            return v == null ? "" : "v" + v;
        } catch (Throwable t) {
            return "";
        }
    }

    private View buildHeader() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(0, 0, 0, dp(10));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClipChildren(false);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.app_logo);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo.setContentDescription("Logo AfreeBot Admin");
        row.addView(logo, new LinearLayout.LayoutParams(dp(72), dp(72)));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView title = text("ADMIN", 30, R.color.text, true);
        title.setLetterSpacing(0.16f);
        title.setShadowLayer(dp(12), 0, 0, c(R.color.cyan));
        TextView sub = text("AFREEBOT · TURBOBOT · JETONS " + versionName().toUpperCase(Locale.ROOT), 11, R.color.cyan, true);
        sub.setLetterSpacing(0.12f);
        sub.setPadding(0, dp(2), 0, 0);
        col.addView(title);
        col.addView(sub);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, WRAP, 1f);
        clp.leftMargin = dp(12);
        row.addView(col, clp);
        wrap.addView(row);

        LinearLayout pills = new LinearLayout(this);
        pills.setOrientation(LinearLayout.HORIZONTAL);
        pills.setGravity(Gravity.CENTER_VERTICAL);
        pillText = text("", 11, R.color.green, true);
        pillText.setLetterSpacing(0.1f);
        pillText.setPadding(dp(10), dp(5), dp(10), dp(5));
        pillText.setBackground(cut(alpha(c(R.color.green), 0x1A), alpha(c(R.color.green), 0x99), 1, 6));
        pills.addView(pillText);
        TextView gen = text("AFREE ≥ " + MIN_BOT + " · TURBO ≥ " + MIN_TURBO, 11, R.color.violet, true);
        gen.setLetterSpacing(0.1f);
        gen.setPadding(dp(10), dp(5), dp(10), dp(5));
        gen.setBackground(cut(alpha(c(R.color.violet), 0x1A), alpha(c(R.color.violet), 0x99), 1, 6));
        pills.addView(gen, lp(WRAP, WRAP, 8, 0, 0, 0));
        wrap.addView(pills, lp(MATCH, WRAP, 0, 12, 0, 0));
        return wrap;
    }

    private View buildStats() {
        LinearLayout tiles = new LinearLayout(this);
        tiles.setOrientation(LinearLayout.HORIZONTAL);
        TextView[] ref = new TextView[1];
        LinearLayout t1 = statTile(R.color.pink, "jetons créés", ref);
        tvStatTotal = ref[0];
        LinearLayout t2 = statTile(R.color.cyan, "ce mois-ci", ref);
        tvStatMonth = ref[0];
        LinearLayout t3 = statTile(R.color.violet, "aujourd'hui", ref);
        tvStatToday = ref[0];
        tiles.addView(t1, lp(0, WRAP, 0, 0, 8, 0));
        tiles.addView(t2, lp(0, WRAP, 0, 0, 8, 0));
        tiles.addView(t3, lp(0, WRAP, 0, 0, 0, 0));
        ((LinearLayout.LayoutParams) t1.getLayoutParams()).weight = 1f;
        ((LinearLayout.LayoutParams) t2.getLayoutParams()).weight = 1f;
        ((LinearLayout.LayoutParams) t3.getLayoutParams()).weight = 1f;
        tiles.setLayoutParams(lp(MATCH, WRAP, 0, 4, 0, 14));
        return tiles;
    }

    private View buildNewTokenCard() {
        LinearLayout k = card();
        k.addView(sectionTitle("Nouveau jeton", R.color.cyan));

        k.addView(label("Type de jeton"));
        LinearLayout typeRow = new LinearLayout(this);
        typeRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] typeNames = {"Personnel · 1 téléphone", "Public · essai"};
        for (int i = 0; i < 2; i++) {
            final boolean pub = i == 1;
            TextView chip = chip(typeNames[i], 13);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { setPublic(pub); }
            });
            LinearLayout.LayoutParams p = lp(0, WRAP, i == 0 ? 0 : 4, 0, i == 0 ? 4 : 0, 0);
            p.weight = 1f;
            typeRow.addView(chip, p);
            typeChips[i] = chip;
        }
        k.addView(typeRow, new LinearLayout.LayoutParams(MATCH, WRAP));
        pubInfo = text("JETON PUBLIC : il marche sur n'importe quel téléphone, sans code appareil, jusqu'à la date choisie (30 jours au maximum). "
                + "Choisissez le produit : AfreeBot " + MIN_BOT_PUBLIC + "+ ou TurboBot " + MIN_TURBO + "+. Pour les essais clients ; pour une vente, utilisez un jeton personnel.",
                12, R.color.amber, false);
        pubInfo.setPadding(dp(2), dp(8), dp(2), 0);
        pubInfo.setVisibility(View.GONE);
        k.addView(pubInfo);

        prodLabelV = label("Produit");
        k.addView(prodLabelV);
        LinearLayout prodRow = new LinearLayout(this);
        prodRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] prodSub = {"AFree · likes, commentaires", "TurboAbonnes · PR.SOCIAL"};
        for (int i = 0; i < 2; i++) {
            final int pi = i;
            LinearLayout tile = new LinearLayout(this);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER);
            tile.setPadding(dp(8), dp(14), dp(8), dp(12));
            tile.setClickable(true);
            TextView a = text(PRODUCT_NAME[i].toUpperCase(Locale.ROOT), 17, R.color.text, true);
            a.setLetterSpacing(0.1f);
            a.setGravity(Gravity.CENTER);
            TextView b = text(prodSub[i], 10, R.color.muted, false);
            b.setGravity(Gravity.CENTER);
            tile.addView(a, new LinearLayout.LayoutParams(MATCH, WRAP));
            tile.addView(b, new LinearLayout.LayoutParams(MATCH, WRAP));
            tile.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { setProduct(pi); }
            });
            LinearLayout.LayoutParams p = lp(0, WRAP, i == 0 ? 0 : 4, 0, i == 0 ? 4 : 0, 0);
            p.weight = 1f;
            prodRow.addView(tile, p);
            productTiles[i] = tile;
        }
        k.addView(prodRow, new LinearLayout.LayoutParams(MATCH, WRAP));
        prodRowV = prodRow;

        modeLabelV = label("Durée de la licence");
        k.addView(modeLabelV);
        LinearLayout modeRow = new LinearLayout(this);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] modeNames = {"Jours + heures", "Date limite"};
        for (int i = 0; i < 2; i++) {
            final boolean until = i == 1;
            TextView chip = chip(modeNames[i], 13);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { setMode(until); }
            });
            LinearLayout.LayoutParams p = lp(0, WRAP, i == 0 ? 0 : 4, 0, i == 0 ? 4 : 0, 0);
            p.weight = 1f;
            modeRow.addView(chip, p);
            modeChips[i] = chip;
        }
        k.addView(modeRow, new LinearLayout.LayoutParams(MATCH, WRAP));
        modeRowV = modeRow;

        // ---- mode 1 : duree a partir de l'activation ----
        durationBox = new LinearLayout(this);
        durationBox.setOrientation(LinearLayout.VERTICAL);
        durationBox.addView(label("Durée à partir de MAINTENANT"));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < PRESETS.length; i++) {
            final int d = PRESETS[i];
            TextView chip = chip(d + " J", 14);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { selectPreset(d); }
            });
            LinearLayout.LayoutParams p = lp(0, WRAP, i == 0 ? 0 : 3, 0, i == PRESETS.length - 1 ? 0 : 3, 0);
            p.weight = 1f;
            row.addView(chip, p);
            chips[i] = chip;
        }
        durationBox.addView(row, new LinearLayout.LayoutParams(MATCH, WRAP));
        LinearLayout hrowp = new LinearLayout(this);
        hrowp.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < PRESET_HOURS.length; i++) {
            final int h = PRESET_HOURS[i];
            TextView chip = chip("Essai " + h + " H", 13);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { selectHours(h); }
            });
            LinearLayout.LayoutParams p = lp(0, WRAP, i == 0 ? 0 : 3, 0, i == PRESET_HOURS.length - 1 ? 0 : 3, 0);
            p.weight = 1f;
            hrowp.addView(chip, p);
            hourPresetChips[i] = chip;
        }
        durationBox.addView(hrowp, lp(MATCH, WRAP, 0, 6, 0, 0));
        LinearLayout dh = new LinearLayout(this);
        dh.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout colD = new LinearLayout(this);
        colD.setOrientation(LinearLayout.VERTICAL);
        colD.addView(label("Jours (0 = aucun)"));
        etDays = field("ex. 30", true, false);
        colD.addView(etDays);
        LinearLayout colH = new LinearLayout(this);
        colH.setOrientation(LinearLayout.VERTICAL);
        colH.addView(label("Heures (0 à 23)"));
        etHours = field("ex. 2", true, false);
        colH.addView(etHours);
        LinearLayout.LayoutParams pd = lp(0, WRAP, 0, 0, 5, 0);
        pd.weight = 1f;
        LinearLayout.LayoutParams ph = lp(0, WRAP, 5, 0, 0, 0);
        ph.weight = 1f;
        dh.addView(colD, pd);
        dh.addView(colH, ph);
        durationBox.addView(dh, new LinearLayout.LayoutParams(MATCH, WRAP));
        TextWatcher tw = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c2) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c2) { }
            @Override public void afterTextChanged(Editable e) { highlightChips(); }
        };
        etDays.addTextChangedListener(tw);
        etHours.addTextChangedListener(tw);
        tvEndPreview = hint("");
        durationBox.addView(tvEndPreview);
        durationBox.addView(hint("« 0 jour 2 heures » = essai de 2 h ; « 0 jour 4 heures » = essai de 4 h ; « 30 jours » = 30 jours. "
                + "Les heures se comptent à partir de MAINTENANT (création du jeton) : créez-le quand le client est prêt. "
                + "Des jours entiers sans heures vont jusqu'à la fin du dernier jour (minuit). La date et l'heure de fin sont écrites dans le jeton."));
        k.addView(durationBox);

        // ---- mode 2 : valable jusqu'a une date (meme pour les clients deja actifs ou neufs) ----
        dateBox = new LinearLayout(this);
        dateBox.setOrientation(LinearLayout.VERTICAL);
        dateBox.addView(label("Dernier jour valable (inclus)"));
        tvUntil = text("", 16, R.color.cyan, true);
        tvUntil.setGravity(Gravity.CENTER);
        tvUntil.setBackground(cut(c(R.color.field), c(R.color.cyan), 1, 8));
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
            TextView chip = chip(qn[i], 12);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { setUntil(day); }
            });
            LinearLayout.LayoutParams p = lp(0, WRAP, i == 0 ? 0 : 3, 0, i == 2 ? 0 : 3, 0);
            p.weight = 1f;
            quick.addView(chip, p);
        }
        dateBox.addView(quick, lp(MATCH, WRAP, 0, 8, 0, 0));
        quickRow = quick;
        pubQuickRow = new LinearLayout(this);
        pubQuickRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] pn = {"Demain", "+3 j", "+7 j", "+15 j", "+30 j"};
        final int[] po = {1, 3, 7, 15, 30};
        for (int i = 0; i < 5; i++) {
            final int off = po[i];
            TextView chip = chip(pn[i], 12);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    setUntil(TokenPlan.localEpochDay(System.currentTimeMillis(), TimeZone.getDefault()) + off);
                }
            });
            LinearLayout.LayoutParams p = lp(0, WRAP, i == 0 ? 0 : 3, 0, i == 4 ? 0 : 3, 0);
            p.weight = 1f;
            pubQuickRow.addView(chip, p);
        }
        pubQuickRow.setVisibility(View.GONE);
        dateBox.addView(pubQuickRow, lp(MATCH, WRAP, 0, 8, 0, 0));
        dateBox.addView(hint("Le jeton cesse de marcher après cette date, même si le client réinstalle l'application."));
        k.addView(dateBox);

        // ---- heure limite du dernier jour ----
        hourLimitBox = new LinearLayout(this);
        hourLimitBox.setOrientation(LinearLayout.VERTICAL);
        hourLimitBox.addView(label("Heure limite (dernier jour)"));
        tvHour = text("", 16, R.color.amber, true);
        tvHour.setGravity(Gravity.CENTER);
        tvHour.setBackground(cut(c(R.color.field), c(R.color.amber), 1, 8));
        tvHour.setPadding(dp(12), dp(14), dp(12), dp(14));
        tvHour.setClickable(true);
        tvHour.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { pickHour(); }
        });
        hourLimitBox.addView(tvHour, new LinearLayout.LayoutParams(MATCH, WRAP));
        LinearLayout hrow = new LinearLayout(this);
        hrow.setOrientation(LinearLayout.HORIZONTAL);
        String[] hn = {"Fin de journée", "23h", "20h", "18h"};
        final int[] hu = {LicenseCodec.UNITS_PER_DAY, 138, 120, 108};
        for (int i = 0; i < 4; i++) {
            final int u = hu[i];
            TextView chip = chip(hn[i], 12);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { setUnits(u); }
            });
            LinearLayout.LayoutParams p = lp(0, WRAP, i == 0 ? 0 : 3, 0, i == 3 ? 0 : 3, 0);
            p.weight = 1f;
            hrow.addView(chip, p);
            hourChips[i] = chip;
        }
        hourLimitBox.addView(hrow, lp(MATCH, WRAP, 0, 8, 0, 0));
        hourLimitBox.addView(hint("Sans heure : le jeton marche jusqu'à minuit (AfreeBot " + MIN_BOT + "+, TurboBot " + MIN_TURBO + "+). "
                + "Avec une heure : il s'arrête à cette heure précise ce jour-là (heure du téléphone du client, vérifiée en ligne) ; "
                + "il faut AfreeBot " + MIN_BOT_HOUR + "+ ou TurboBot " + MIN_TURBO + "+."));
        k.addView(hourLimitBox);

        k.addView(label("Note sur le client (facultatif)"));
        etNote = field("ex. Rakoto — Mahajanga", false, false);
        k.addView(etNote);

        devLabelV = label("Code appareil du client (OBLIGATOIRE)");
        k.addView(devLabelV);
        etDevice = field("ex. A1B2-C3D4 (affiché dans AfreeBot > Licence)", false, false);
        etDevice.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c2) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c2) { }
            @Override public void afterTextChanged(Editable e) {
                // un code « TB-… » vient de TurboBot : le produit se règle tout seul
                String t = e.toString().replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
                if (t.startsWith("TB") && product != 1) setProduct(1);
            }
        });
        k.addView(etDevice);
        devHintV = hint("Le jeton ne s'active que sur ce téléphone et dans ce produit : un autre téléphone, ou l'autre application, le refuse. "
                + "Code TurboBot : « TB-A1B2-C3D4 ».");
        k.addView(devHintV);

        btnGenerate = primaryButton("Générer le jeton", R.color.cyan, R.color.green, new View.OnClickListener() {
            @Override public void onClick(View v) { onGenerate(); }
        });
        k.addView(btnGenerate);
        k.addView(hint("Jeton personnel : AfreeBot " + MIN_BOT + "+ et TurboBot " + MIN_TURBO + "+. Jeton public : AfreeBot " + MIN_BOT_PUBLIC + "+ ou TurboBot " + MIN_TURBO
                + "+, 30 jours au plus, non compté dans les jetons vendus. Les anciens jetons (durée après activation) ne sont plus acceptés."));
        return k;
    }

    private void setMode(boolean until) {
        untilMode = until;
        durationBox.setVisibility(until ? View.GONE : View.VISIBLE);
        dateBox.setVisibility(until ? View.VISIBLE : View.GONE);
        for (int i = 0; i < 2; i++) styleChip(modeChips[i], (i == 1) == until, R.color.cyan);
        highlightChips();
    }

    /** Bascule « jeton personnel » / « jeton public (essai) » : le public n'a ni code appareil ni choix de produit. */
    private void setPublic(boolean pub) {
        if (pub == publicMode) { styleTypeChips(); return; }
        if (pub) {
            prodBeforePublic = product;
            untilModeBefore = untilMode;
            untilBefore = untilEpochDay;
        }
        publicMode = pub;
        int vp = pub ? View.GONE : View.VISIBLE;
        // le choix du produit (AfreeBot / TurboBot) reste visible : le jeton public existe pour les deux
        if (modeLabelV != null) modeLabelV.setVisibility(vp);
        if (modeRowV != null) modeRowV.setVisibility(vp);
        if (devLabelV != null) devLabelV.setVisibility(vp);
        if (etDevice != null) etDevice.setVisibility(vp);
        if (devHintV != null) devHintV.setVisibility(vp);
        if (quickRow != null) quickRow.setVisibility(vp);
        if (pubQuickRow != null) pubQuickRow.setVisibility(pub ? View.VISIBLE : View.GONE);
        if (pubInfo != null) pubInfo.setVisibility(pub ? View.VISIBLE : View.GONE);
        if (pub) {
            setMode(true);
            setUntil(TokenPlan.localEpochDay(System.currentTimeMillis(), TimeZone.getDefault()) + 7);
        } else {
            setMode(untilModeBefore);
            setUntil(untilBefore);
        }
        styleTypeChips();
        updateGenerateLabel();
    }

    private void styleTypeChips() {
        styleChip(typeChips[0], !publicMode, R.color.cyan);
        styleChip(typeChips[1], publicMode, R.color.amber);
    }

    private void updateGenerateLabel() {
        if (btnGenerate == null) return;
        btnGenerate.setText(publicMode ? "Générer le jeton PUBLIC " + PRODUCT_NAME[product] : "Générer le jeton " + PRODUCT_NAME[product]);
    }

    private void setUnits(int units) {
        endUnits = units;
        if (tvHour != null) {
            tvHour.setText(units >= LicenseCodec.UNITS_PER_DAY ? "Fin de journée (minuit)" : "Jusqu'à " + fmtUnits(units));
            int[] hu = {LicenseCodec.UNITS_PER_DAY, 138, 120, 108};
            for (int i = 0; i < 4; i++) styleChip(hourChips[i], hu[i] == units, R.color.amber);
        }
        highlightChips();
    }

    private void pickHour() {
        int min = endUnits >= LicenseCodec.UNITS_PER_DAY ? 23 * 60 : endUnits * 10;
        new TimePickerDialog(this, (view, h, m) -> {
            int u = (h * 60 + m) / 10;                 // arrondi a la tranche de 10 min inferieure
            if (u < 1) u = 1;
            setUnits(u);
        }, min / 60, min % 60, true).show();
    }

    private void setUntil(long epochDay) {
        untilEpochDay = epochDay;
        tvUntil.setText("Jusqu'au " + fmtDay(epochDay) + " (inclus)");
        highlightChips();
    }

    private void pickDate() {
        int[] d = ymd(untilEpochDay);
        new DatePickerDialog(this, (view, y, m, day) -> setUntil(utcEpochDay(y, m, day)), d[0], d[1], d[2]).show();
    }

    private void selectPreset(int days) {
        etDays.setText(String.valueOf(days));
        etHours.setText("");
        etDays.setSelection(etDays.getText().length());
        highlightChips();
    }

    private void selectHours(int hours) {
        etDays.setText("0");
        etHours.setText(String.valueOf(hours));
        highlightChips();
    }

    private void setProduct(int p) {
        product = p == 1 ? 1 : 0;
        for (int i = 0; i < 2; i++) {
            LinearLayout t = productTiles[i];
            if (t == null) continue;
            int col = c(PRODUCT_COLOR[i]);
            TextView a = (TextView) t.getChildAt(0);
            TextView b = (TextView) t.getChildAt(1);
            if (i == product) {
                t.setBackground(ripple(cut(alpha(col, 0x38), col, 2, 12)));
                a.setTextColor(0xFFFFFFFF);
                a.setShadowLayer(dp(8), 0, 0, col);
                b.setTextColor(col);
                glow(t, col);
            } else {
                t.setBackground(ripple(cut(c(R.color.field), c(R.color.border), 1, 12)));
                a.setTextColor(c(R.color.muted));
                a.setShadowLayer(0, 0, 0, 0);
                b.setTextColor(c(R.color.muted));
                t.setElevation(0f);
            }
        }
        updateGenerateLabel();
        if (etDevice != null) {
            etDevice.setHint(product == 1 ? "ex. TB-A1B2-C3D4 (affiché dans TurboBot > Licence)"
                    : "ex. A1B2-C3D4 (affiché dans AfreeBot > Licence)");
        }
        if (!publicMode) {
            try { histPrefs.edit().putInt("product", product).apply(); } catch (Throwable ignored) { }
        }
    }

    /** « 30 j », « 0 j 2 h », « 1 j 6 h ». */
    private static String durText(int days, int hours) {
        return TokenPlan.durText(days, hours);
    }

    /** Version courte pour une tuile : « 30 », « 4h », « 7j+4h ». */
    private static String shortJH(int days, int hours) {
        if (hours <= 0) return String.valueOf(days);
        if (days <= 0) return hours + "h";
        return days + "j+" + hours + "h";
    }

    private int intField(EditText e) {
        String t = e == null ? "" : e.getText().toString().trim();
        if (t.isEmpty()) return 0;
        try {
            return Integer.parseInt(t);
        } catch (NumberFormatException x) {
            return -1;
        }
    }

    /** Fin du jeton d'apres les champs (calcul dans TokenPlan, teste sur JVM). */
    private TokenPlan plan() {
        return TokenPlan.compute(untilMode, untilEpochDay, endUnits, intField(etDays), intField(etHours),
                System.currentTimeMillis(), TimeZone.getDefault());
    }

    private void highlightChips() {
        if (etDays == null || etHours == null) return;
        int d = intField(etDays);
        int h = intField(etHours);
        for (int i = 0; i < PRESETS.length; i++) styleChip(chips[i], d == PRESETS[i] && h == 0, R.color.cyan);
        for (int i = 0; i < PRESET_HOURS.length; i++) styleChip(hourPresetChips[i], d == 0 && h == PRESET_HOURS[i], R.color.cyan);
        // « jours + heures » : l'heure de fin est calculee ; le choix d'une heure limite n'a de sens que sans heures
        if (hourLimitBox != null) hourLimitBox.setVisibility(!untilMode && h > 0 ? View.GONE : View.VISIBLE);
        if (tvEndPreview != null) {
            TokenPlan p = plan();
            if (p.err != null) {
                tvEndPreview.setText("→ " + p.err);
            } else {
                tvEndPreview.setText("→ " + durText(p.days, p.hours) + " · valable jusqu'au " + fmtEnd(p.until, p.units)
                        + (p.units >= LicenseCodec.UNITS_PER_DAY ? " (inclus)" : ""));
            }
        }
    }

    // ---- Resultat ----

    private View buildResultCard() {
        resultCard = card();
        resultCard.addView(sectionTitle("Jeton prêt", R.color.green));
        tvSummary = text("", 13, R.color.muted, false);
        resultCard.addView(tvSummary);
        tvToken = text("", 14, R.color.text, false);
        tvToken.setTypeface(Typeface.MONOSPACE);
        tvToken.setTextIsSelectable(true);
        tvToken.setBackground(cut(c(R.color.field), c(R.color.green), 1, 10));
        tvToken.setPadding(dp(14), dp(14), dp(14), dp(14));
        resultCard.addView(tvToken, lp(MATCH, WRAP, 0, 10, 0, 0));
        resultCard.addView(outlineButton("Copier le jeton", R.color.green, new View.OnClickListener() {
            @Override public void onClick(View v) {
                copy("Jeton " + PRODUCT_NAME[lastProduct], lastToken);
                toast("Jeton copié");
            }
        }));
        resultCard.addView(primaryButton("Envoyer (WhatsApp, SMS…)", R.color.green, R.color.cyan, new View.OnClickListener() {
            @Override public void onClick(View v) { share(shareText(lastToken, lastProduct, lastDays, lastHours, lastUntil, lastUnits, lastPublic)); }
        }));
        resultCard.setVisibility(View.GONE);
        return resultCard;
    }

    private String shareText(String token, int prod, int days, int hours, long until, int units, boolean pub) {
        boolean hour = units < LicenseCodec.UNITS_PER_DAY;
        if (pub) {
            String e = hour ? fmtEnd(until, units) : fmtDay(until) + " inclus";
            String pn = PRODUCT_NAME[prod == 1 ? 1 : 0];
            String pv = prod == 1 ? MIN_TURBO : MIN_BOT_PUBLIC;
            return "Votre jeton d'essai " + pn + " (valable jusqu'au " + e + ") :\n\n" + token + "\n\n"
                    + "1. Mettez " + pn + " à jour (version " + pv + " ou plus récente)\n"
                    + "2. Ouvrez " + pn + ", dans « Licence » collez le jeton\n"
                    + "3. Touchez « Activer le jeton » (Internet nécessaire)\n\n"
                    + "Ce jeton d'essai marche sur tout téléphone et ne marche plus du tout après le " + fmtEnd(until, units)
                    + ", même si vous réinstallez l'application.";
        }
        String name = PRODUCT_NAME[prod == 1 ? 1 : 0];
        String minV = prod == 1 ? MIN_TURBO : (hour ? MIN_BOT_HOUR : MIN_BOT);
        String end = hour ? fmtEnd(until, units) : fmtDay(until) + " inclus";
        String dur = days > 0 || hours > 0 ? " (" + durText(days, hours) + ")" : "";
        return "Votre jeton " + name + dur + " (valable jusqu'au " + end + ") :\n\n" + token + "\n\n"
                + "1. Mettez " + name + " à jour (version " + minV + " ou plus récente)\n"
                + "2. Ouvrez " + name + ", dans « Licence » collez le jeton\n"
                + "3. Touchez « Activer le jeton » (Internet nécessaire)\n\n"
                + "Ce jeton est personnel : il ne fonctionne que dans " + name + ", sur votre téléphone (code appareil) "
                + "et plus du tout après le " + fmtEnd(until, units) + ", même si vous réinstallez l'application.";
    }

    private void onGenerate() {
        // 0) la cle de ce telephone doit etre celle du principal, sinon AfreeBot refusera le jeton
        if (keyMismatch()) {
            new AlertDialog.Builder(this)
                    .setTitle("Clé différente de celle du principal")
                    .setMessage(keyMismatchText())
                    .setPositiveButton("OK", null)
                    .show();
            return;
        }
        if (publicMode) {
            onGeneratePublic();
            return;
        }
        // 1) date de fin (toujours une date absolue) : jours + heures, ou date limite
        final TokenPlan pl = plan();
        if (pl.err != null) {
            toast(pl.err);
            return;
        }
        final long until = pl.until;
        final int units = pl.units;
        final int days = pl.days;
        final int hours = pl.hours;
        // 2) code appareil obligatoire (« TB-… » = TurboBot)
        String dev = etDevice.getText().toString().trim();
        if (dev.isEmpty()) {
            toast("Code appareil obligatoire (" + PRODUCT_NAME[product] + " > Licence > Code appareil)");
            return;
        }
        boolean fromTurbo = false;
        String compact = dev.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
        if (compact.startsWith("TB")) {
            fromTurbo = true;
            compact = compact.substring(2);
        }
        byte[] tag = LicenseCodec.parseDeviceCode(compact);
        if (tag == null) {
            toast("Code appareil invalide (ex. A1B2-C3D4, ou TB-A1B2-C3D4 pour TurboBot)");
            return;
        }
        if (fromTurbo && product != 1) {                              // code TurboBot mais produit AfreeBot choisi : on ne devine pas
            setProduct(1);
            toast("Ce code vient de TurboBot (TB-…) : produit TurboBot sélectionné. Vérifiez puis touchez Générer.");
            return;
        }
        if (!fromTurbo && product == 1) {
            toast("TurboBot : le code appareil commence par TB- (ex. TB-A1B2-C3D4). Copiez-le depuis TurboBot > Licence.");
            return;
        }
        final int prod = product;
        String devCode = LicenseCodec.deviceCode(tag);
        try {
            byte[] id = new byte[8];
            new SecureRandom().nextBytes(id);
            // fin de journee : format 4 (lu par toutes les versions >= 1.9.19) ; avec heure : format 5 (>= 1.9.22)
            String token = units >= LicenseCodec.UNITS_PER_DAY
                    ? LicenseCodec.createUntil(keys.privateKey(), id, until, tag)
                    : LicenseCodec.createUntilAt(keys.privateKey(), id, until, units, tag);
            // controle immediat : le jeton doit etre accepte par notre cle publique, au format actuel, lie a l'appareil
            LicenseCodec.Result chk = LicenseCodec.verify(keys.publicKey(), token);
            boolean good = chk.code == LicenseCodec.OK && !chk.token.legacy && chk.token.absolute
                    && chk.token.untilEpochDay == until && chk.token.untilUnits == units && chk.token.isDeviceBound();
            if (!good) {
                toast("Erreur interne : jeton non valide, réessayez");
                return;
            }
            lastToken = token;
            lastDays = days;
            lastHours = hours;
            lastProduct = prod;
            lastUntil = until;
            lastUnits = units;
            lastBound = true;
            lastPublic = false;
            String note = etNote.getText().toString().trim();
            addHistory(token, days, hours, until, units, note, devCode, prod);
            tvSummary.setText(PRODUCT_NAME[prod] + " · " + durText(days, hours) + " · valable jusqu'au " + fmtEnd(until, units)
                    + (units >= LicenseCodec.UNITS_PER_DAY ? " inclus" : "")
                    + "\nréservé à l'appareil " + (prod == 1 ? "TB-" : "") + devCode + " · se réinstaller ne change rien"
                    + (prod == 1 ? "\nTurboBot " + MIN_TURBO + " ou plus requis."
                    : (units < LicenseCodec.UNITS_PER_DAY ? "\nAfreeBot " + MIN_BOT_HOUR + " ou plus requis (heure limite)." : "")));
            try {
                JSONObject rec = new JSONObject();
                rec.put("id", chk.token.idHex());
                rec.put("device", devCode);
                rec.put("until", until);
                rec.put("units", units);
                rec.put("days", days);
                rec.put("hours", hours);
                rec.put("product", PRODUCT_KEY[prod]);
                rec.put("note", note);
                rec.put("created", System.currentTimeMillis());
                rec.put("fp", keys.fingerprint());
                cloud.enqueue(rec);
            } catch (Exception ignored) { }
            syncCloud();
            tvToken.setText(token);
            resultCard.setVisibility(View.VISIBLE);
            copy("Jeton " + PRODUCT_NAME[prod], token);
            toast("Jeton " + PRODUCT_NAME[prod] + " créé et copié");
            refreshHistory();
            refreshStats();
        } catch (Exception e) {
            toast("Échec : " + e.getMessage());
        }
    }

    /** Jeton PUBLIC : date limite (30 j max), aucun code appareil, jamais envoye au cloud. */
    private void onGeneratePublic() {
        final TokenPlan pl = TokenPlan.computePublic(untilEpochDay, endUnits, System.currentTimeMillis(), TimeZone.getDefault());
        if (pl.err != null) {
            toast(pl.err);
            return;
        }
        final String note = etNote.getText().toString().trim();
        new AlertDialog.Builder(this)
                .setTitle("Créer un jeton PUBLIC ?")
                .setMessage("Ce jeton marche sur N'IMPORTE QUEL téléphone, sans code appareil, jusqu'au " + fmtEnd(pl.until, pl.units)
                        + (pl.units >= LicenseCodec.UNITS_PER_DAY ? " inclus" : "") + ".\n\n"
                        + "• Quiconque le reçoit peut l'utiliser et le transmettre.\n"
                        + "• " + PRODUCT_NAME[product] + " " + (product == 1 ? MIN_TURBO : MIN_BOT_PUBLIC) + "+ seulement.\n"
                        + "• Il n'est pas compté dans les jetons vendus.\n\n"
                        + "Pour un client qui paie, créez plutôt un jeton personnel.")
                .setPositiveButton("Créer", (d, w) -> doGeneratePublic(pl, note))
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void doGeneratePublic(TokenPlan pl, String note) {
        try {
            byte[] id = new byte[8];
            new SecureRandom().nextBytes(id);
            byte[] none = new byte[4];                                   // 0000 = tout appareil
            String token = pl.units >= LicenseCodec.UNITS_PER_DAY
                    ? LicenseCodec.createUntil(keys.privateKey(), id, pl.until, none)
                    : LicenseCodec.createUntilAt(keys.privateKey(), id, pl.until, pl.units, none);
            LicenseCodec.Result chk = LicenseCodec.verify(keys.publicKey(), token);
            boolean good = chk.code == LicenseCodec.OK && !chk.token.legacy && chk.token.absolute
                    && chk.token.untilEpochDay == pl.until && chk.token.untilUnits == pl.units && !chk.token.isDeviceBound();
            if (!good) {
                toast("Erreur interne : jeton non valide, réessayez");
                return;
            }
            lastToken = token;
            lastDays = pl.days;
            lastHours = pl.hours;
            lastProduct = product;
            lastUntil = pl.until;
            lastUnits = pl.units;
            lastBound = false;
            lastPublic = true;
            addHistory(token, pl.days, pl.hours, pl.until, pl.units, note, PUBLIC_DEV, product);
            tvSummary.setText(PRODUCT_NAME[product] + " · jeton PUBLIC · valable jusqu'au " + fmtEnd(pl.until, pl.units)
                    + (pl.units >= LicenseCodec.UNITS_PER_DAY ? " inclus" : "")
                    + "\nmarche sur tout téléphone (pas de code appareil) · " + PRODUCT_NAME[product] + " " + (product == 1 ? MIN_TURBO : MIN_BOT_PUBLIC) + " ou plus requis"
                    + "\nnon compté dans les jetons vendus");
            tvToken.setText(token);
            resultCard.setVisibility(View.VISIBLE);
            copy("Jeton public " + PRODUCT_NAME[product], token);
            toast("Jeton public créé et copié");
            refreshHistory();
            refreshStats();
        } catch (Exception e) {
            toast("Échec : " + e.getMessage());
        }
    }


    // ---- Mises a jour en ligne : publier (v2.6.0) ----

    private SecretStore secrets;
    private int pubProduct = 0;
    private java.util.List<UpdatePublisher.Rel> pubReleases = new java.util.ArrayList<>();
    private UpdatePublisher.Rel pubSelected;
    private TextView pubStatus, pubProductTxt, pubSelTxt, pubTokenTxt;
    private EditText etGhToken, etPubNotes;
    private boolean pubBusy;

    private SecretStore secrets() {
        if (secrets == null) secrets = new SecretStore(this);
        return secrets;
    }

    private String pubProductId() { return UpdatePublisher.PRODUCTS[pubProduct][0]; }
    private String pubRepo() { return UpdatePublisher.PRODUCTS[pubProduct][1]; }
    private String pubFile() { return UpdatePublisher.manifestFile(pubProductId()); }

    private void pubSay(final String msg, final int colorRes) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                if (pubStatus == null) return;
                pubStatus.setText(msg);
                pubStatus.setTextColor(c(colorRes));
            }
        });
    }

    private void pubTokenLabel() {
        if (pubTokenTxt != null) {
            pubTokenTxt.setText(secrets().has("gh_token") ? "● Jeton GitHub enregistré (chiffré sur ce téléphone)" : "○ Aucun jeton GitHub enregistré");
            pubTokenTxt.setTextColor(c(secrets().has("gh_token") ? R.color.green : R.color.amber));
        }
    }

    private View buildPublishCard() {
        LinearLayout k = card();
        k.addView(sectionTitle("Publier une mise à jour", R.color.green));
        k.addView(hint("1) Poussez la nouvelle version dans GitHub (le build crée une release). 2) Choisissez le produit et la version ici. "
                + "3) Touchez PUBLIER : les applications proposeront la mise à jour à leurs utilisateurs."));

        k.addView(label("Jeton GitHub (droit « Contents : Read and write » sur les dépôts)"));
        etGhToken = field("github_pat_…", false, false);
        etGhToken.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        k.addView(etGhToken);
        pubTokenTxt = text("", 12, R.color.muted, false);
        pubTokenTxt.setPadding(dp(2), dp(6), 0, 0);
        k.addView(pubTokenTxt);
        k.addView(outlineButton("Enregistrer le jeton", R.color.green, new View.OnClickListener() {
            @Override public void onClick(View v) {
                String t = etGhToken.getText().toString().trim();
                if (t.isEmpty()) { toast("Collez d'abord le jeton"); return; }
                if (secrets().put("gh_token", t)) {
                    etGhToken.setText("");
                    toast("Jeton enregistré");
                } else {
                    toast("Impossible de le protéger sur ce téléphone : non enregistré");
                }
                pubTokenLabel();
            }
        }));
        k.addView(ghostButton("Effacer le jeton", new View.OnClickListener() {
            @Override public void onClick(View v) { secrets().put("gh_token", ""); pubTokenLabel(); toast("Jeton effacé"); }
        }));
        pubTokenLabel();

        k.addView(label("Produit"));
        pubProductTxt = text(UpdatePublisher.PRODUCTS[pubProduct][2], 14, R.color.text, true);
        k.addView(pubProductTxt);
        k.addView(outlineButton("Choisir le produit", R.color.green, new View.OnClickListener() {
            @Override public void onClick(View v) { chooseProduct(); }
        }));
        k.addView(primaryButton("Charger les versions", R.color.green, R.color.cyan, new View.OnClickListener() {
            @Override public void onClick(View v) { loadReleases(); }
        }));
        pubSelTxt = text("Aucune version choisie.", 13, R.color.muted, false);
        pubSelTxt.setPadding(dp(2), dp(8), 0, 0);
        k.addView(pubSelTxt);

        k.addView(label("Nouveautés (affichées à l'utilisateur, 1500 caractères max)"));
        etPubNotes = field("Ex. : correction du j'aime, nouvelle vitesse…", false, true);
        k.addView(etPubNotes);

        k.addView(primaryButton("Publier la mise à jour", R.color.green, R.color.cyan, new View.OnClickListener() {
            @Override public void onClick(View v) { confirmPublish(); }
        }));
        k.addView(ghostButton("Retirer la mise à jour publiée", new View.OnClickListener() {
            @Override public void onClick(View v) { confirmUnpublish(); }
        }));
        pubStatus = text("", 12, R.color.muted, false);
        pubStatus.setPadding(dp(2), dp(8), 0, 0);
        k.addView(pubStatus);
        return k;
    }

    private void chooseProduct() {
        final String[] names = new String[UpdatePublisher.PRODUCTS.length];
        for (int i = 0; i < names.length; i++) names[i] = UpdatePublisher.PRODUCTS[i][2];
        new AlertDialog.Builder(this)
                .setTitle("Produit")
                .setSingleChoiceItems(names, pubProduct, new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int which) {
                        pubProduct = which;
                        pubProductTxt.setText(names[which]);
                        pubSelected = null;
                        pubReleases.clear();
                        pubSelTxt.setText("Aucune version choisie.");
                        pubSelTxt.setTextColor(c(R.color.muted));
                        d.dismiss();
                    }
                }).show();
    }

    private static String mb(long b) { return String.format(Locale.US, "%.1f Mo", b / 1048576.0); }

    private void loadReleases() {
        final String token = secrets().get("gh_token");
        if (token.isEmpty()) { toast("Enregistrez d'abord le jeton GitHub"); return; }
        if (pubBusy) return;
        pubBusy = true;
        pubSay("Lecture des versions sur GitHub…", R.color.muted);
        final String product = pubProductId(), repo = pubRepo(), file = pubFile();
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    GitHubApi api = new GitHubApi(token);
                    java.util.List<GitHubApi.Release> rels = api.listReleases(repo, UpdatePublisher.releaseAsset(product));
                    final java.util.List<UpdatePublisher.Rel> found = new java.util.ArrayList<>();
                    for (GitHubApi.Release r : rels) {
                        if (found.size() >= 6) break;
                        try {
                            UpdatePublisher.Rel x = UpdatePublisher.parseRelease(api.fetchAsset(r.releaseJsonUrl), r.tag, product);
                            if (x != null) found.add(x);
                        } catch (GitHubApi.Failure ignored) { }
                    }
                    String cur = "aucune";
                    int curCode = 0;
                    GitHubApi.Remote rem = api.getUpdateFile(repo, file);
                    if (rem != null) {
                        UpdateLogic.Manifest m = UpdateLogic.parse(rem.content);
                        if (m != null) { cur = m.versionName + " (code " + m.versionCode + ")"; curCode = m.versionCode; }
                        else cur = "illisible";
                    }
                    final String fcur = cur;
                    final int fcode = curCode;
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            pubBusy = false;
                            if (isFinishing()) return;
                            pubReleases = found;
                            pubPickRelease(fcur, fcode);
                        }
                    });
                } catch (GitHubApi.Failure f) {
                    pubBusy = false;
                    pubSay("✗ " + f.getMessage(), R.color.red);
                } catch (Throwable t) {
                    pubBusy = false;
                    pubSay("✗ Erreur : " + t.getClass().getSimpleName(), R.color.red);
                }
            }
        }, "publish-load").start();
    }

    private void pubPickRelease(String current, final int currentCode) {
        pubSay("Publié actuellement : " + current, R.color.muted);
        if (pubReleases.isEmpty()) {
            pubSelected = null;
            pubSelTxt.setText("Aucune release avec " + UpdatePublisher.releaseAsset(pubProductId()) + " pour ce produit (poussez une version d'abord).");
            pubSelTxt.setTextColor(c(R.color.amber));
            return;
        }
        final String[] items = new String[pubReleases.size()];
        for (int i = 0; i < items.length; i++) {
            UpdatePublisher.Rel r = pubReleases.get(i);
            items[i] = r.tag + " · code " + r.versionCode + " · " + mb(r.size) + (r.versionCode == currentCode ? "  ✓ publiée" : "");
        }
        new AlertDialog.Builder(this)
                .setTitle("Version à publier")
                .setItems(items, new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int which) {
                        pubSelected = pubReleases.get(which);
                        pubSelTxt.setText("Choisie : " + pubSelected.versionName + " (code " + pubSelected.versionCode + ", " + mb(pubSelected.size) + ")\n" + pubSelected.file);
                        pubSelTxt.setTextColor(c(R.color.text));
                    }
                }).show();
    }

    private void confirmPublish() {
        if (pubSelected == null) { toast("Choisissez d'abord une version (Charger les versions)"); return; }
        if (pubBusy) return;
        final UpdatePublisher.Rel rel = pubSelected;
        final String notes = etPubNotes.getText().toString();
        new AlertDialog.Builder(this)
                .setTitle("Publier ?")
                .setMessage(UpdatePublisher.PRODUCTS[pubProduct][2] + "\nVersion " + rel.versionName + " (code " + rel.versionCode + ")\n\n"
                        + "Tous les utilisateurs de ce produit se verront proposer cette mise à jour.")
                .setPositiveButton("Publier", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) { doPublish(rel, notes); }
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void doPublish(final UpdatePublisher.Rel rel, final String notes) {
        final String token = secrets().get("gh_token");
        if (token.isEmpty()) { toast("Jeton GitHub absent"); return; }
        pubBusy = true;
        pubSay("Signature et publication…", R.color.muted);
        final String product = pubProductId(), repo = pubRepo(), file = pubFile();
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
                    f.setTimeZone(TimeZone.getTimeZone("UTC"));
                    UpdateLogic.Manifest m = UpdatePublisher.build(keys.privateKey(), product, rel, notes, f.format(new Date()));
                    String json = UpdatePublisher.toJson(m);
                    GitHubApi api = new GitHubApi(token);
                    GitHubApi.Remote rem = api.getUpdateFile(repo, file);
                    api.putUpdateFile(repo, file, json, "Publier la mise à jour " + rel.versionName + " (" + product + ")", rem == null ? "" : rem.sha);
                    // controle : relire et verifier la signature avec la cle publique de ce telephone
                    GitHubApi.Remote back = api.getUpdateFile(repo, file);
                    UpdateLogic.Manifest chk = back == null ? null : UpdateLogic.parse(back.content);
                    boolean good = chk != null && chk.versionCode == rel.versionCode && UpdateLogic.verify(keys.publicKey(), chk);
                    pubSay(good ? "✓ Publié : " + rel.versionName + " (" + product + "). Les applications le verront d'ici quelques minutes."
                            : "⚠ Écrit, mais la relecture ne correspond pas : vérifiez update.json sur GitHub.", good ? R.color.green : R.color.amber);
                } catch (GitHubApi.Failure e) {
                    pubSay("✗ " + e.getMessage(), R.color.red);
                } catch (Throwable t) {
                    pubSay("✗ Erreur : " + t.getClass().getSimpleName(), R.color.red);
                } finally {
                    pubBusy = false;
                }
            }
        }, "publish").start();
    }

    private void confirmUnpublish() {
        if (pubBusy) return;
        new AlertDialog.Builder(this)
                .setTitle("Retirer la mise à jour ?")
                .setMessage("Supprime " + pubFile() + " du dépôt " + pubRepo() + " : plus aucune mise à jour ne sera proposée (les versions déjà installées ne changent pas).")
                .setPositiveButton("Retirer", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) { doUnpublish(); }
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void doUnpublish() {
        final String token = secrets().get("gh_token");
        if (token.isEmpty()) { toast("Jeton GitHub absent"); return; }
        pubBusy = true;
        pubSay("Retrait…", R.color.muted);
        final String repo = pubRepo(), file = pubFile();
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    GitHubApi api = new GitHubApi(token);
                    GitHubApi.Remote rem = api.getUpdateFile(repo, file);
                    if (rem == null) { pubSay("Rien à retirer : aucune mise à jour publiée.", R.color.muted); return; }
                    api.deleteUpdateFile(repo, file, "Retirer la mise à jour", rem.sha);
                    pubSay("✓ Mise à jour retirée.", R.color.green);
                } catch (GitHubApi.Failure e) {
                    pubSay("✗ " + e.getMessage(), R.color.red);
                } catch (Throwable t) {
                    pubSay("✗ Erreur : " + t.getClass().getSimpleName(), R.color.red);
                } finally {
                    pubBusy = false;
                }
            }
        }, "unpublish").start();
    }

    // ---- Mise a jour de l'application Admin elle-meme ----

    private TextView tvSelfUpd;
    private Button btnSelfCheck, btnSelfInstall;
    private final Runnable selfUpdChanged = new Runnable() {
        @Override public void run() { try { updateSelfCard(); } catch (Throwable ignored) { } }
    };

    private View buildSelfUpdateCard() {
        LinearLayout k = card();
        k.addView(sectionTitle("Mise à jour de l'Admin", R.color.cyan));
        tvSelfUpd = text("", 13, R.color.text, false);
        k.addView(tvSelfUpd);
        btnSelfInstall = primaryButton("Télécharger et installer", R.color.cyan, R.color.blue, new View.OnClickListener() {
            @Override public void onClick(View v) { UpdateManager.downloadAndInstall(AdminActivity.this, selfUpdChanged); }
        });
        k.addView(btnSelfInstall);
        btnSelfCheck = outlineButton("Vérifier les mises à jour", R.color.cyan, new View.OnClickListener() {
            @Override public void onClick(View v) { UpdateManager.check(AdminActivity.this, true, selfUpdChanged); }
        });
        k.addView(btnSelfCheck);
        updateSelfCard();
        return k;
    }

    private void updateSelfCard() {
        if (tvSelfUpd == null) return;
        UpdateLogic.Manifest m = UpdateManager.manifest;
        String s;
        switch (UpdateManager.phase) {
            case UpdateManager.CHECKING: s = "Vérification en cours…"; break;
            case UpdateManager.UPTODATE: s = "Version à jour (" + versionName() + ")."; break;
            case UpdateManager.AVAILABLE: s = m == null ? versionName() : "Nouvelle version : " + m.versionName + (m.notes.isEmpty() ? "" : "\n" + m.notes); break;
            case UpdateManager.DOWNLOADING: s = "Téléchargement… " + UpdateManager.percent + " %"; break;
            case UpdateManager.INSTALLING: s = "Installation : confirmez si Android le demande."; break;
            case UpdateManager.ERROR:
                switch (UpdateManager.error) {
                    case UpdateManager.E_NET: s = "Pas de connexion ou serveur injoignable."; break;
                    case UpdateManager.E_BAD: s = "Mise à jour refusée : fichier non signé ou invalide."; break;
                    case UpdateManager.E_HASH: s = "Fichier téléchargé incorrect : annulé."; break;
                    case UpdateManager.E_PERM: s = "Autorisez « Installer des applis inconnues » pour l'Admin, puis revenez et retouchez le bouton."; break;
                    case UpdateManager.E_INSTALL: s = "Installation impossible : " + UpdateManager.detail; break;
                    default: s = "Téléchargement impossible. Réessayez."; break;
                }
                break;
            default: s = "Version installée : " + versionName();
        }
        tvSelfUpd.setText(s);
        int ph = UpdateManager.phase;
        boolean can = m != null && (ph == UpdateManager.AVAILABLE || ph == UpdateManager.INSTALLING
                || (ph == UpdateManager.ERROR && UpdateManager.error != UpdateManager.E_BAD && UpdateManager.error != UpdateManager.E_NOKEY));
        btnSelfInstall.setVisibility(can ? View.VISIBLE : View.GONE);
        btnSelfCheck.setEnabled(ph != UpdateManager.CHECKING && ph != UpdateManager.DOWNLOADING);
        btnSelfInstall.setEnabled(ph != UpdateManager.DOWNLOADING);
    }

    @Override
    protected void onResume() {
        super.onResume();
        try { UpdateManager.check(this, false, selfUpdChanged); } catch (Throwable ignored) { }
    }

    // ---- Equipe : compteur cloud ----

    private LinearLayout cloudBody;
    private LinearLayout cloudCfgBox;
    private TextView cloudStatus;
    private EditText etCloudUrl;
    private EditText etCloudKey;
    private boolean cloudBusy;
    private final java.util.HashSet<String> cloudOpen = new java.util.HashSet<>();   // admins dont la liste est ouverte

    /** ACCUEIL : etat de la connexion + panneaux des jetons vendus (le principal voit chaque admin). */
    private View buildCloudCard() {
        LinearLayout k = card();
        k.addView(sectionTitle("Jetons vendus", R.color.pink));
        cloudStatus = text("", 12, R.color.muted, false);
        k.addView(cloudStatus);
        cloudBody = new LinearLayout(this);
        cloudBody.setOrientation(LinearLayout.VERTICAL);
        k.addView(cloudBody, lp(MATCH, WRAP, 0, 8, 0, 0));
        k.addView(outlineButton("Actualiser", R.color.pink, new View.OnClickListener() {
            @Override public void onClick(View v) { syncCloud(); }
        }));
        return k;
    }

    /** REGLAGES : adresse du serveur et cle de cet admin. */
    private View buildCloudSettingsCard() {
        LinearLayout k = card();
        k.addView(sectionTitle("Compteur cloud", R.color.pink));
        cloudCfgBox = new LinearLayout(this);
        cloudCfgBox.setOrientation(LinearLayout.VERTICAL);
        cloudCfgBox.addView(label("Adresse du serveur (Worker Cloudflare)"));
        etCloudUrl = field("https://afreebot-admin-cloud.xxxx.workers.dev", false, false);
        etCloudUrl.setText(cloud.url());
        cloudCfgBox.addView(etCloudUrl);
        cloudCfgBox.addView(label("Clé de cet admin"));
        etCloudKey = field("clé secrète donnée par le principal", false, false);
        etCloudKey.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        etCloudKey.setText(cloud.key());
        cloudCfgBox.addView(etCloudKey);
        cloudCfgBox.addView(primaryButton("Enregistrer et tester", R.color.pink, R.color.violet, new View.OnClickListener() {
            @Override public void onClick(View v) { onCloudSave(); }
        }));
        cloudCfgBox.addView(ghostButton("Déconnecter ce téléphone", new View.OnClickListener() {
            @Override public void onClick(View v) {
                cloud.clear();
                etCloudUrl.setText("");
                etCloudKey.setText("");
                cloudRefFp = "";
                updateKeyWarn();
                refreshCloud();
                toast("Déconnecté");
            }
        }));
        cloudCfgBox.addView(hint("Chaque jeton créé (AfreeBot ou TurboBot) est enregistré sur le serveur : identifiant, produit, code appareil, "
                + "date/heure limite, jours, heures, note et empreinte de la clé. Le jeton lui-même n'est jamais envoyé. Sans réseau, l'envoi est mis en attente puis repris."));
        k.addView(cloudCfgBox);
        return k;
    }

    private void onCloudSave() {
        String u = etCloudUrl.getText().toString().trim();
        String key = etCloudKey.getText().toString().trim();
        if (!u.startsWith("https://") || key.isEmpty()) {
            toast("Adresse https:// et clé obligatoires");
            return;
        }
        cloud.saveConfig(u, key);
        cloudStatus.setText("Test de connexion…");
        toast("Test de connexion…");
        new Thread(new Runnable() {
            @Override public void run() {
                final CloudSync.Reply r = cloud.request("GET", "/api/me", null);
                String name = "";
                String role = "";
                if (r.ok()) {
                    try {
                        JSONObject o = new JSONObject(r.body);
                        name = o.optString("name", "");
                        role = o.optString("role", "");
                        cloud.saveIdentity(name, role);
                    } catch (Exception ignored) { }
                }
                final String fn = name;
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (isFinishing()) return;
                        if (r.ok() && !fn.isEmpty()) {
                            toast("Connecté : " + alias(fn));
                            syncCloud();
                            showTab(0);
                        } else if (r.status == 401) {
                            cloudStatus.setText("● Clé refusée par le serveur");
                            cloudStatus.setTextColor(c(R.color.red));
                            toast("Clé refusée par le serveur");
                        } else {
                            cloudStatus.setText("● Serveur injoignable (vérifiez l'adresse et le réseau)");
                            cloudStatus.setTextColor(c(R.color.red));
                            toast("Serveur injoignable");
                        }
                    }
                });
            }
        }, "afreebot-cloud-test").start();
    }

    /** Envoie la file en attente puis recharge les chiffres (en arriere-plan). */
    private void syncCloud() {
        if (!cloud.configured() || cloudBusy) {
            refreshCloud();
            return;
        }
        cloudBusy = true;
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    cloud.flush();
                } catch (Throwable ignored) { }
                loadCloud();
            }
        }, "afreebot-cloud-sync").start();
    }

    private void refreshCloud() {
        if (!cloud.configured()) {
            cloudStatus.setText("● Non configuré : onglet RÉGLAGES → Compteur cloud");
            cloudStatus.setTextColor(c(R.color.amber));
            cloudBody.removeAllViews();
            return;
        }
        if (cloudBusy) return;
        cloudBusy = true;
        new Thread(new Runnable() {
            @Override public void run() {
                try { cloud.flush(); } catch (Throwable ignored) { }
                loadCloud();
            }
        }, "afreebot-cloud-load").start();
    }

    /** Thread de fond : lit le resume et la liste, puis affiche. cloudBusy est remis a faux ici. */
    private void loadCloud() {
        int tz = TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60000;
        final CloudSync.Reply sum = cloud.request("GET", "/api/summary?tz=" + tz, null);
        final CloudSync.Reply lst = sum.ok() ? cloud.request("GET", "/api/tokens?limit=400", null) : sum;
        final int pend = cloud.pending();
        runOnUiThread(new Runnable() {
            @Override public void run() {
                cloudBusy = false;
                if (isFinishing()) return;
                renderCloud(sum, lst, pend);
            }
        });
    }

    private String shortDay(String ymd) {          // 2026-12-08 -> 08/12
        return ymd != null && ymd.length() >= 10 ? ymd.substring(8, 10) + "/" + ymd.substring(5, 7) : "";
    }

    private void renderCloud(CloudSync.Reply sum, CloudSync.Reply lst, int pend) {
        cloudBody.removeAllViews();
        String queued = pend > 0 ? " · " + pend + " en attente d'envoi" : "";
        if (sum.status == 401) {
            cloudStatus.setText("● Clé refusée par le serveur" + queued);
            cloudStatus.setTextColor(c(R.color.red));
            return;
        }
        if (!sum.ok() || !lst.ok()) {
            cloudStatus.setText("● Hors ligne ou serveur injoignable" + queued);
            cloudStatus.setTextColor(c(R.color.amber));
            return;
        }
        try {
            JSONObject s = new JSONObject(sum.body);
            boolean owner = "owner".equals(s.optString("role"));
            cloud.saveIdentity(s.optString("name", cloud.name()), owner ? "owner" : "admin");
            cloudStatus.setTextColor(c(pend > 0 ? R.color.amber : R.color.green));
            // empreinte de la cle du principal : un autre admin doit avoir LA MEME cle de signature
            cloudRefFp = owner ? "" : s.optString("ref_fp", "");
            updateKeyWarn();
            if (!owner) {
                // admin ordinaire : AUCUN tableau, seulement l'etat de la connexion (le principal seul voit les ventes)
                cloudStatus.setText("● Connecté : " + alias(s.optString("name")) + " · vos jetons sont enregistrés" + queued);
                return;
            }
            cloudStatus.setText("● Connecté : " + alias(s.optString("name")) + " (principal : voit tous les admins)" + queued);

            JSONObject t = s.getJSONObject("totals");
            String prodLine = "";
            JSONObject pt = s.optJSONObject("products");
            if (pt != null) {
                for (int pi = 0; pi < 2; pi++) {
                    JSONObject x = pt.optJSONObject(PRODUCT_KEY[pi]);
                    prodLine += (pi > 0 ? "  ·  " : "") + PRODUCT_NAME[pi] + " " + (x == null ? 0 : x.optInt("total"));
                }
                prodLine += "\n";
            }
            final int totalAll = t.optInt("total");
            TextView tot = text("TOTAL  " + totalAll + " jetons · " + soldText(t.optInt("days"), t.optInt("hours")) + " vendus\n"
                    + prodLine
                    + "Aujourd'hui  " + t.optInt("today") + " · Ce mois  " + t.optInt("month") + " ("
                    + soldText(t.optInt("month_days"), t.optInt("month_hours")) + ")",
                    14, R.color.text, true);
            tot.setBackground(cut(alpha(c(R.color.pink), 0x14), c(R.color.pink), 2, 12));
            tot.setPadding(dp(14), dp(12), dp(14), dp(12));
            cloudBody.addView(tot, lp(MATCH, WRAP, 0, 0, 0, 10));

            // statistiques par admin
            java.util.HashMap<String, JSONObject> stat = new java.util.HashMap<>();
            java.util.ArrayList<String> order = new java.util.ArrayList<>();
            JSONArray nm = s.optJSONArray("names");
            if (nm != null) for (int i = 0; i < nm.length(); i++) order.add(nm.getString(i));
            JSONArray ad = s.getJSONArray("admins");
            for (int i = 0; i < ad.length(); i++) {
                JSONObject a = ad.getJSONObject(i);
                stat.put(a.optString("admin"), a);
                if (!order.contains(a.optString("admin"))) order.add(a.optString("admin"));
            }
            // nombre de jetons par admin et par produit
            java.util.HashMap<String, int[]> prodByAdmin = new java.util.HashMap<>();
            JSONArray bp = s.optJSONArray("byProduct");
            if (bp != null) {
                for (int i = 0; i < bp.length(); i++) {
                    JSONObject x = bp.getJSONObject(i);
                    int[] arr = prodByAdmin.get(x.optString("admin"));
                    if (arr == null) { arr = new int[2]; prodByAdmin.put(x.optString("admin"), arr); }
                    arr["turbo".equals(x.optString("product")) ? 1 : 0] += x.optInt("total");
                }
            }
            // jetons par admin (et ceux signes avec une AUTRE cle : le bot les refuserait)
            java.util.HashMap<String, java.util.ArrayList<JSONObject>> byAdmin = new java.util.HashMap<>();
            java.util.HashMap<String, Integer> badCount = new java.util.HashMap<>();
            final String ownFp = keys.fingerprint();
            JSONArray tk = new JSONObject(lst.body).getJSONArray("tokens");
            for (int i = 0; i < tk.length(); i++) {
                JSONObject r = tk.getJSONObject(i);
                String n = r.optString("admin");
                String rfp = r.optString("fp", "");
                if (!rfp.isEmpty() && !rfp.equalsIgnoreCase(ownFp)) {
                    Integer old = badCount.get(n);
                    badCount.put(n, old == null ? 1 : old + 1);
                }
                java.util.ArrayList<JSONObject> l = byAdmin.get(n);
                if (l == null) { l = new java.util.ArrayList<>(); byAdmin.put(n, l); }
                l.add(r);
                if (!order.contains(n)) order.add(n);
            }
            int[] accents = {R.color.cyan, R.color.violet, R.color.amber, R.color.green, R.color.pink};
            SimpleDateFormat f = new SimpleDateFormat("dd/MM HH:mm", Locale.FRANCE);
            for (int ai = 0; ai < order.size(); ai++) {
                String name = order.get(ai);
                int accent = accents[ai % accents.length];
                JSONObject a = stat.get(name);
                int total = a == null ? 0 : a.optInt("total");
                // un panneau (colore) par admin
                final String adminKey = name;
                int bad = badCount.containsKey(name) ? badCount.get(name) : 0;
                final boolean open0 = cloudOpen.contains(name);
                LinearLayout box = new LinearLayout(this);
                box.setOrientation(LinearLayout.VERTICAL);
                box.setBackground(cut(alpha(c(accent), 0x14), alpha(c(accent), 0xCC), 2, 14));
                box.setPadding(dp(14), dp(12), dp(14), dp(12));
                LinearLayout top = new LinearLayout(this);
                top.setOrientation(LinearLayout.HORIZONTAL);
                top.setGravity(Gravity.CENTER_VERTICAL);
                View bar = new View(this);
                bar.setBackground(rounded(c(accent), 3, 0, 0));
                top.addView(bar, lp(dp(5), dp(24), 0, 0, 10, 0));
                final TextView head = text(alias(name).toUpperCase(Locale.ROOT), 18, accent, true);
                head.setLetterSpacing(0.1f);
                head.setShadowLayer(dp(5), 0, 0, c(accent));
                top.addView(head, new LinearLayout.LayoutParams(0, WRAP, 1f));
                final TextView arrow = text(total > 0 ? (open0 ? "▾" : "▸") : "", 18, accent, true);
                top.addView(arrow);
                box.addView(top);
                LinearLayout tiles = new LinearLayout(this);
                tiles.setOrientation(LinearLayout.HORIZONTAL);
                int aDays = a == null ? 0 : a.optInt("days");
                int aHours = a == null ? 0 : a.optInt("hours");
                String[] tv = {String.valueOf(total), shortJH(aDays, aHours),
                        a == null ? "0" : String.valueOf(a.optInt("today")), a == null ? "0" : String.valueOf(a.optInt("month"))};
                String[] tl = {"jetons", aHours > 0 ? "durée vendue" : "jours vendus", "aujourd'hui", "ce mois"};
                for (int ti = 0; ti < 4; ti++) {
                    LinearLayout.LayoutParams tp = lp(0, WRAP, ti == 0 ? 0 : 3, 0, ti == 3 ? 0 : 3, 0);
                    tp.weight = 1f;
                    tiles.addView(miniStat(tv[ti], tl[ti], accent), tp);
                }
                box.addView(tiles, lp(MATCH, WRAP, 0, 10, 0, 6));
                int[] pn = prodByAdmin.get(name);
                if (pn != null && total > 0) {
                    LinearLayout prow = new LinearLayout(this);
                    prow.setOrientation(LinearLayout.HORIZONTAL);
                    for (int pi = 0; pi < 2; pi++) {
                        if (pn[pi] > 0) prow.addView(tag(PRODUCT_NAME[pi] + " × " + pn[pi], PRODUCT_COLOR[pi]), lp(WRAP, WRAP, 0, 0, 6, 0));
                    }
                    box.addView(prow, lp(MATCH, WRAP, 0, 0, 0, 6));
                }
                if (total == 0) box.addView(text("Aucun jeton pour l'instant.", 12, R.color.muted, false));
                if (bad > 0) {
                    TextView w = text("⚠ " + bad + " jeton" + (bad > 1 ? "s" : "") + " signé" + (bad > 1 ? "s" : "")
                            + " avec une AUTRE clé : le bot " + (bad > 1 ? "les" : "le") + " refusera.", 12, R.color.red, true);
                    w.setPadding(0, dp(2), 0, dp(6));
                    box.addView(w);
                }
                java.util.ArrayList<JSONObject> l = byAdmin.get(name);
                if (l != null) {
                    // la liste des jetons de cet admin est masquee par defaut : on touche le nom pour l'ouvrir
                    final LinearLayout list = new LinearLayout(this);
                    list.setOrientation(LinearLayout.VERTICAL);
                    list.setVisibility(open0 ? View.VISIBLE : View.GONE);
                    box.addView(list);
                    box.setClickable(true);
                    box.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            boolean open = list.getVisibility() != View.VISIBLE;
                            list.setVisibility(open ? View.VISIBLE : View.GONE);
                            arrow.setText(open ? "▾" : "▸");
                            if (open) cloudOpen.add(adminKey); else cloudOpen.remove(adminKey);
                        }
                    });
                    int shown = 0;
                    for (JSONObject r : l) {
                        if (shown++ >= 20) break;
                        int dc = r.optInt("device_count", 1);
                        int rp = "turbo".equals(r.optString("product", "afree")) ? 1 : 0;
                        String line = f.format(new Date(r.optLong("created_at"))) + " · " + PRODUCT_NAME[rp] + " · "
                                + (rp == 1 ? "TB-" : "") + r.optString("device")
                                + (dc > 1 ? " (×" + dc + ")" : "") + "\n" + durText(r.optInt("days"), r.optInt("hours")) + " → "
                                + fmtEnd(r.optLong("until_day"), r.optInt("units", LicenseCodec.UNITS_PER_DAY))
                                + (r.optString("note").isEmpty() ? "" : " · " + r.optString("note"));
                        String rfp = r.optString("fp", "");
                        boolean wrongKey = !rfp.isEmpty() && !rfp.equalsIgnoreCase(ownFp);
                        if (wrongKey) line += "\n⚠ clé différente (" + rfp + ") : refusé par le bot";
                        TextView row = text(line, 12, wrongKey ? R.color.red : R.color.text, false);
                        row.setBackground(cut(c(R.color.card), c(wrongKey ? R.color.red : R.color.border), 1, 6));
                        row.setPadding(dp(10), dp(6), dp(10), dp(6));
                        row.setTextIsSelectable(true);
                        list.addView(row, lp(MATCH, WRAP, 0, 0, 0, 5));
                    }
                    if (l.size() > 20) list.addView(text("… et " + (l.size() - 20) + " autres", 11, R.color.muted, false));
                }
                cloudBody.addView(box, lp(MATCH, WRAP, 0, 0, 0, 10));
            }

            // par jour
            JSONArray bd = s.getJSONArray("byDay");
            if (bd.length() > 0) {
                cloudBody.addView(label("Par jour (création)"));
                java.util.LinkedHashMap<String, StringBuilder> names = new java.util.LinkedHashMap<>();
                java.util.HashMap<String, int[]> sums = new java.util.HashMap<>();
                for (int i = 0; i < bd.length(); i++) {
                    JSONObject r = bd.getJSONObject(i);
                    String d = r.optString("day");
                    StringBuilder sb = names.get(d);
                    if (sb == null) { sb = new StringBuilder(); names.put(d, sb); sums.put(d, new int[3]); }
                    if (sb.length() > 0) sb.append(", ");
                    sb.append(alias(r.optString("admin"))).append(' ').append(r.optInt("n"));
                    sums.get(d)[0] += r.optInt("n");
                    sums.get(d)[1] += r.optInt("days");
                    sums.get(d)[2] += r.optInt("hours");
                }
                int shown = 0;
                for (java.util.Map.Entry<String, StringBuilder> e : names.entrySet()) {
                    if (shown++ >= 10) break;
                    int[] v = sums.get(e.getKey());
                    TextView row = text(shortDay(e.getKey()) + "  ·  " + v[0] + " jetons · " + (v[2] > 0 ? v[1] + " j + " + v[2] + " h" : v[1] + " j") + "  (" + e.getValue() + ")",
                            12, R.color.muted, false);
                    row.setPadding(dp(4), dp(2), dp(4), dp(2));
                    cloudBody.addView(row);
                }
            }
            // PRINCIPAL SEUL : remise a zero de tous les compteurs (le serveur refuse aussi les autres admins)
            cloudBody.addView(outlineButton("Réinitialiser (remettre à 0)", R.color.red, new View.OnClickListener() {
                @Override public void onClick(View v) { confirmReset(totalAll); }
            }));
            cloudBody.addView(hint("Réservé au principal : efface les jetons vendus de TOUS les admins (vous, " + alias("rabe") + ", "
                    + alias("rasoa") + "). Les jetons déjà envoyés aux clients restent valides."));
        } catch (Exception e) {
            cloudStatus.setText("● Réponse du serveur illisible");
            cloudStatus.setTextColor(c(R.color.red));
        }
    }

    /** Remise a 0 de tous les compteurs cloud : double confirmation (taper RESET) ; le serveur verifie que c'est le principal. */
    private void confirmReset(int n) {
        if (!cloud.isOwner()) {
            toast("Réservé au principal");
            return;
        }
        final EditText e = field("Tapez RESET pour confirmer", false, false);
        new AlertDialog.Builder(this)
                .setTitle("Remettre tous les compteurs à 0 ?")
                .setMessage("Supprime les " + n + " jetons vendus enregistrés sur le serveur, pour TOUS les admins "
                        + "(vous, " + alias("rabe") + ", " + alias("rasoa") + "). Action DÉFINITIVE.\n\n"
                        + "Les jetons déjà envoyés aux clients restent valides : seuls les compteurs sont effacés.\n\n"
                        + "Tapez RESET pour confirmer.")
                .setView(e)
                .setPositiveButton("Remettre à 0", (d, w) -> {
                    if (!"RESET".equalsIgnoreCase(e.getText().toString().trim())) {
                        toast("Non confirmé : tapez RESET");
                        return;
                    }
                    toast("Réinitialisation…");
                    new Thread(new Runnable() {
                        @Override public void run() {
                            final CloudSync.Reply r = cloud.request("POST", "/api/reset", "{\"confirm\":\"RESET\"}");
                            runOnUiThread(new Runnable() {
                                @Override public void run() {
                                    if (isFinishing()) return;
                                    if (r.ok()) {
                                        int del = 0;
                                        try { del = new JSONObject(r.body).optInt("deleted"); } catch (Exception ignored) { }
                                        toast("Compteurs remis à 0 (" + del + " supprimés)");
                                        syncCloud();
                                    } else if (r.status == 403) {
                                        toast("Refusé : réservé au principal");
                                    } else {
                                        toast("Échec (réseau ou serveur) : réessayez");
                                    }
                                }
                            });
                        }
                    }, "afreebot-cloud-reset").start();
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    /** « 12 jours », « 7 j + 4 h ». */
    private static String soldText(int days, int hours) {
        return hours > 0 ? days + " j + " + hours + " h" : days + " jours";
    }

    // ---- Statistiques ----

    private void refreshStats() {
        long total = histPrefs.getLong("count_total", 0L);
        long month = 0L;
        long today = 0L;
        try {
            JSONArray a = new JSONArray(histPrefs.getString("items", "[]"));
            long sold = countSold(a);
            if (total < sold) total = sold;                  // historique d'avant le compteur
            Calendar cal = Calendar.getInstance();
            cal.set(Calendar.HOUR_OF_DAY, 0);
            cal.set(Calendar.MINUTE, 0);
            cal.set(Calendar.SECOND, 0);
            cal.set(Calendar.MILLISECOND, 0);
            long startDay = cal.getTimeInMillis();
            cal.set(Calendar.DAY_OF_MONTH, 1);
            long startMonth = cal.getTimeInMillis();
            for (int i = 0; i < a.length(); i++) {
                if (a.getJSONObject(i).optBoolean("pub", false)) continue;
                long ts = a.getJSONObject(i).optLong("ts", 0L);
                if (ts >= startMonth) month++;
                if (ts >= startDay) today++;
            }
        } catch (Exception ignored) { }
        tvStatTotal.setText(String.valueOf(total));
        tvStatMonth.setText(String.valueOf(month));
        tvStatToday.setText(String.valueOf(today));
    }

    // ---- Historique ----

    private View buildHistoryCard() {
        LinearLayout k = card();
        final LinearLayout hb = new LinearLayout(this);
        hb.setOrientation(LinearLayout.VERTICAL);
        final TextView toggle = text("MASQUER", 12, R.color.violet, true);
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setClickable(true);
        View sec = sectionTitle("Historique", R.color.violet);
        sec.setPadding(0, 0, 0, 0);
        head.addView(sec, new LinearLayout.LayoutParams(0, WRAP, 1f));
        head.addView(toggle);
        head.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean open = hb.getVisibility() != View.VISIBLE;
                hb.setVisibility(open ? View.VISIBLE : View.GONE);
                toggle.setText(open ? "MASQUER" : "AFFICHER");
            }
        });
        k.addView(head);
        k.addView(hb);
        hb.addView(text("Touchez un jeton pour le copier, l'envoyer ou le supprimer de la liste.", 12, R.color.muted, false));
        etSearch = field("Rechercher (note, appareil, jeton)", false, false);
        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c2) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c2) { }
            @Override public void afterTextChanged(Editable e) { refreshHistory(); }
        });
        hb.addView(etSearch, lp(MATCH, WRAP, 0, 10, 0, 0));
        historyBox = new LinearLayout(this);
        historyBox.setOrientation(LinearLayout.VERTICAL);
        hb.addView(historyBox, lp(MATCH, WRAP, 0, 10, 0, 0));
        hb.addView(outlineButton("Copier tout l'historique (texte)", R.color.violet, new View.OnClickListener() {
            @Override public void onClick(View v) {
                copy("Historique AfreeBot Admin", exportHistory());
                toast("Historique copié");
            }
        }));
        hb.addView(ghostButton("Effacer l'historique", new View.OnClickListener() {
            @Override public void onClick(View v) {
                new AlertDialog.Builder(AdminActivity.this)
                        .setTitle("Effacer l'historique ?")
                        .setMessage("Les jetons déjà envoyés restent valides ; seule la liste de cet écran est effacée "
                                + "(le compteur « jetons créés » est conservé).")
                        .setPositiveButton("Effacer", (d, w) -> {
                            histPrefs.edit().remove("items").apply();
                            refreshHistory();
                            refreshStats();
                        })
                        .setNegativeButton("Annuler", null)
                        .show();
            }
        }));
        return k;
    }

    private void addHistory(String token, int days, int hours, long until, int units, String note, String dev, int prod) {
        try {
            JSONArray old = new JSONArray(histPrefs.getString("items", "[]"));
            JSONArray out = new JSONArray();
            JSONObject o = new JSONObject();
            o.put("t", token);
            o.put("d", days);
            o.put("hr", hours);
            o.put("p", prod);
            o.put("u", until);
            o.put("h", units);
            o.put("n", note);
            o.put("v", dev);
            if (PUBLIC_DEV.equals(dev)) o.put("pub", true);
            o.put("ts", System.currentTimeMillis());
            out.put(o);
            for (int i = 0; i < old.length() && out.length() < HISTORY_MAX; i++) out.put(old.get(i));
            if (PUBLIC_DEV.equals(dev)) {                                  // essai public : pas compte dans « vendus »
                histPrefs.edit().putString("items", out.toString()).apply();
                return;
            }
            long total = Math.max(histPrefs.getLong("count_total", 0L), countSold(old)) + 1;
            histPrefs.edit().putString("items", out.toString()).putLong("count_total", total).apply();
        } catch (Exception ignored) { }
    }

    /** Jetons personnels de l'historique (les essais publics ne sont pas des ventes). */
    private static long countSold(JSONArray a) {
        long n = 0;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && !o.optBoolean("pub", false)) n++;
        }
        return n;
    }

    private void removeHistory(String token) {
        try {
            JSONArray old = new JSONArray(histPrefs.getString("items", "[]"));
            JSONArray out = new JSONArray();
            for (int i = 0; i < old.length(); i++) {
                JSONObject o = old.getJSONObject(i);
                if (!token.equals(o.optString("t", ""))) out.put(o);
            }
            histPrefs.edit().putString("items", out.toString()).apply();
        } catch (Exception ignored) { }
    }

    private String exportHistory() {
        StringBuilder sb = new StringBuilder("Admin AfreeBot / TurboBot - historique des jetons\n");
        try {
            JSONArray a = new JSONArray(histPrefs.getString("items", "[]"));
            SimpleDateFormat f = new SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.FRANCE);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                long until = o.optLong("u", 0L);
                sb.append('\n').append(f.format(new Date(o.getLong("ts")))).append(" | ")
                        .append(PRODUCT_NAME[o.optInt("p", 0) == 1 ? 1 : 0]).append(" | ")
                        .append(durText(o.optInt("d", 0), o.optInt("hr", 0))).append(" | ")
                        .append(until > 0 ? "jusqu'au " + fmtEnd(until, o.optInt("h", LicenseCodec.UNITS_PER_DAY)) : "")
                        .append(" | ").append(o.optString("n", "")).append(" | ").append(o.optString("v", ""))
                        .append(" | ").append(o.getString("t"));
            }
        } catch (Exception ignored) { }
        return sb.toString();
    }

    private void refreshHistory() {
        historyBox.removeAllViews();
        try {
            JSONArray a = new JSONArray(histPrefs.getString("items", "[]"));
            String q = etSearch == null ? "" : etSearch.getText().toString().trim().toLowerCase(Locale.ROOT);
            if (a.length() == 0) {
                historyBox.addView(text("Aucun jeton pour l'instant.", 13, R.color.muted, false));
                return;
            }
            SimpleDateFormat f = new SimpleDateFormat("dd/MM HH:mm", Locale.FRANCE);
            int shown = 0;
            for (int i = 0; i < a.length(); i++) {
                final JSONObject o = a.getJSONObject(i);
                final String token = o.getString("t");
                final int days = o.getInt("d");
                final int hours = o.optInt("hr", 0);
                final int prod = o.optInt("p", 0) == 1 ? 1 : 0;
                final long until = o.optLong("u", 0L);
                final int units = o.optInt("h", LicenseCodec.UNITS_PER_DAY);
                final String note = o.optString("n", "");
                final String dev = o.optString("v", "");
                if (!q.isEmpty() && !(note + " " + dev + " " + token + " " + PRODUCT_NAME[prod]).toLowerCase(Locale.ROOT).contains(q)) continue;
                shown++;

                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setBackground(ripple(cut(c(R.color.field), c(R.color.border), 1, 8)));
                row.setPadding(dp(12), dp(10), dp(12), dp(10));
                row.setClickable(true);

                LinearLayout tags = new LinearLayout(this);
                tags.setOrientation(LinearLayout.HORIZONTAL);
                tags.setGravity(Gravity.CENTER_VERTICAL);
                tags.addView(tag(PRODUCT_NAME[prod], PRODUCT_COLOR[prod]));
                tags.addView(tag(until > 0 ? durText(days, hours) + " → " + fmtEnd(until, units) : days + " j", until > 0 ? R.color.amber : R.color.cyan),
                        lp(WRAP, WRAP, 6, 0, 0, 0));
                if (PUBLIC_DEV.equals(dev)) tags.addView(tag("public · tout téléphone", R.color.amber), lp(WRAP, WRAP, 6, 0, 0, 0));
                else tags.addView(dev.isEmpty() ? tag("public · refusé", R.color.red) : tag("lié " + (prod == 1 ? "TB-" : "") + dev, R.color.pink),
                        lp(WRAP, WRAP, 6, 0, 0, 0));
                if (LicenseCodec.generationOf(token) != 2) {
                    tags.addView(tag("ancien format · refusé", R.color.red), lp(WRAP, WRAP, 6, 0, 0, 0));
                }
                row.addView(tags);
                if (!note.isEmpty()) {
                    TextView tn = text(note, 14, R.color.text, true);
                    tn.setPadding(0, dp(6), 0, 0);
                    row.addView(tn);
                }
                TextView meta = text(f.format(new Date(o.getLong("ts"))) + " · " + token.substring(0, 17) + "…",
                        11, R.color.muted, false);
                meta.setPadding(0, dp(4), 0, 0);
                row.addView(meta);

                row.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { historyActions(token, prod, days, hours, until, units, note, dev); }
                });
                historyBox.addView(row, lp(MATCH, WRAP, 0, 0, 0, 8));
            }
            if (shown == 0) historyBox.addView(text("Aucun résultat.", 13, R.color.muted, false));
        } catch (Exception e) {
            historyBox.addView(text("Historique illisible.", 13, R.color.red, false));
        }
    }

    private void historyActions(final String token, final int prod, final int days, final int hours, final long until, final int units, final String note, final String dev) {
        String title = PRODUCT_NAME[prod] + " · " + (until > 0 ? "jusqu'au " + fmtEnd(until, units) : days + " jours") + (note.isEmpty() ? "" : " · " + note);
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setItems(new String[]{"Copier le jeton", "Envoyer…", "Supprimer de l'historique"},
                        (d, which) -> {
                            if (which == 0) {
                                copy("Jeton " + PRODUCT_NAME[prod], token);
                                toast("Jeton copié");
                            } else if (which == 1) {
                                share(shareText(token, prod, days, hours, until, units, PUBLIC_DEV.equals(dev)));
                            } else {
                                removeHistory(token);
                                refreshHistory();
                                refreshStats();
                            }
                        })
                .setNegativeButton("Fermer", null)
                .show();
    }

    // ---- Verification ----

    private View buildVerifyCard() {
        LinearLayout k = card();
        k.addView(sectionTitle("Vérifier un jeton", R.color.amber));
        k.addView(text("Utile au support : contrôle qu'un jeton est authentique, sa génération et sa durée.", 12, R.color.muted, false));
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
                boolean ok = !r.token.legacy && r.token.absolute && r.token.isDeviceBound();
                boolean pubTok = !r.token.legacy && r.token.absolute && !r.token.isDeviceBound();
                msg = "Jeton AUTHENTIQUE (signé par votre clé).\n\n" + (r.token.absolute
                        ? "Valable jusqu'au " + fmtEnd(r.token.untilEpochDay, r.token.untilUnits)
                        + (r.token.untilUnits >= LicenseCodec.UNITS_PER_DAY ? " inclus" : " (heure limite)")
                        : "Durée : " + r.token.days + " jours après activation") + "\n"
                        + "Appareil : " + (r.token.isDeviceBound()
                        ? "lié au code " + LicenseCodec.deviceCode(r.token.device) : "AUCUN (jeton public, tout téléphone)") + "\n"
                        + "Statut : " + (ok
                        ? "ACCEPTÉ par AfreeBot " + MIN_BOT + "+ et TurboBot " + MIN_TURBO + "+ (si le code appareil correspond)."
                        : pubTok ? "PUBLIC : accepté par AfreeBot " + MIN_BOT_PUBLIC + "+ et TurboBot " + MIN_TURBO + "+ (tout téléphone, si la fin est à 31 jours au plus) ; les versions d'AfreeBot plus anciennes le refusent."
                        : "REFUSÉ (ancien format). Créez un nouveau jeton.") + "\n"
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

    // ---- Regles de la licence ----

    private View buildRulesCard() {
        LinearLayout k = card();
        k.addView(sectionTitle("Règles de la licence", R.color.blue));
        String[] rules = {
                "Un jeton = une date limite + le code appareil d'un seul téléphone. Il ne s'active que sur ce téléphone.",
                "Après la date, le jeton est refusé, même si le client réinstalle l'application ou efface ses données.",
                "Réinstaller ne redonne aucun jour : la date de fin est écrite dans le jeton, pas dans le téléphone.",
                "Renouvellement : créez un nouveau jeton (même code appareil, date plus lointaine). Ressaisir un ancien jeton ne rallonge rien.",
                "Jeton public (essai) : sans code appareil, tout téléphone, 30 jours au plus, AfreeBot " + MIN_BOT_PUBLIC + "+ ou TurboBot " + MIN_TURBO + "+. Non compté dans les jetons vendus.",
                "L'ancienne « durée après activation » n'existe plus : AfreeBot " + MIN_BOT + " et plus refuse ce format.",
                "Une licence déjà activée sur un téléphone continue jusqu'à sa date de fin.",
                "Si le client change de téléphone (ou le réinitialise), son code appareil change : créez un nouveau jeton.",
                "Deux produits, un seul admin : un jeton AfreeBot ne marche pas dans TurboBot et inversement (le code appareil TurboBot commence par TB-).",
                "Essais : « 0 jour 2 heures » ou « 0 jour 4 heures » comptent 0 jour dans le compteur ; les heures se comptent à partir de la création du jeton."
        };
        for (String r : rules) {
            TextView t = text("•  " + r, 12, R.color.muted, false);
            t.setPadding(0, dp(4), 0, dp(2));
            k.addView(t);
        }
        return k;
    }

    // ---- Cle de signature ----

    private View buildKeyCard() {
        LinearLayout k = card();
        keyToggle = text("", 15, R.color.text, true);
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setClickable(true);
        View sec = sectionTitle("Clé de signature", R.color.pink);
        sec.setPadding(0, 0, 0, 0);
        head.addView(sec, new LinearLayout.LayoutParams(0, WRAP, 1f));
        keyToggle.setTextColor(c(R.color.pink));
        keyToggle.setText("AFFICHER");
        keyToggle.setTextSize(12);
        head.addView(keyToggle);
        k.addView(head);

        keyBody = new LinearLayout(this);
        keyBody.setOrientation(LinearLayout.VERTICAL);
        keyBody.setVisibility(View.GONE);
        keyBody.addView(hint("La clé PUBLIQUE se copie une seule fois dans AfreeBot et dans TurboBot (la même). La clé PRIVÉE ne doit jamais être partagée."));
        TextView pub = text(keys.publicB64(), 10, R.color.text, false);
        pub.setTypeface(Typeface.MONOSPACE);
        pub.setTextIsSelectable(true);
        pub.setBackground(cut(c(R.color.field), c(R.color.border), 1, 8));
        pub.setPadding(dp(10), dp(8), dp(10), dp(8));
        keyBody.addView(pub, lp(MATCH, WRAP, 0, 8, 0, 0));

        keyBody.addView(outlineButton("Copier la commande Termux (installer la clé dans AfreeBot)", R.color.cyan, new View.OnClickListener() {
            @Override public void onClick(View v) {
                copy("Commande Termux", termuxCommand("Afree-bot"));
                toast("Commande copiée : collez-la dans Termux");
            }
        }));
        keyBody.addView(outlineButton("Copier la commande Termux (installer la clé dans TurboBot)", R.color.orange, new View.OnClickListener() {
            @Override public void onClick(View v) {
                copy("Commande Termux", termuxCommand("Turbobot"));
                toast("Commande copiée : collez-la dans Termux");
            }
        }));
        keyBody.addView(outlineButton("Copier la clé publique seule", R.color.cyan, new View.OnClickListener() {
            @Override public void onClick(View v) {
                copy("Clé publique", keys.publicB64());
                toast("Clé publique copiée");
            }
        }));
        keyBody.addView(outlineButton("Sauvegarder la clé privée", R.color.amber, new View.OnClickListener() {
            @Override public void onClick(View v) { onBackup(); }
        }));
        keyBody.addView(outlineButton("Restaurer une sauvegarde", R.color.red, new View.OnClickListener() {
            @Override public void onClick(View v) { onRestore(); }
        }));
        k.addView(keyBody);

        head.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean open = keyBody.getVisibility() != View.VISIBLE;
                keyBody.setVisibility(open ? View.VISIBLE : View.GONE);
                keyToggle.setText(open ? "MASQUER" : "AFFICHER");
            }
        });
        return k;
    }

    private String termuxCommand(String dir) {
        return "cd ~/" + dir + " && printf '%s\\n' '" + keys.publicB64()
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
                        pillText.setText("CLÉ RESTAURÉE · EMPREINTE " + keys.fingerprint());
                        updateKeyWarn();
                        toast("Clé restaurée. Rouvrez l'application pour actualiser l'écran.");
                    } else {
                        toast(err);
                    }
                })
                .setNegativeButton("Annuler", null)
                .show();
    }
}
