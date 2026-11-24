package fr.cytech.chronosemestre;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import fr.cytech.chronosemestre.data.Session;
import fr.cytech.chronosemestre.data.Stats;
import fr.cytech.chronosemestre.data.Store;
import fr.cytech.chronosemestre.data.Tracker;
import fr.cytech.chronosemestre.data.Tree;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class MainActivity extends Activity {
    static final int BG = 0xFF0F1115, CARD = 0xFF1A1D24, CHIP = 0xFF262A34, ACCENT = 0xFF8B7CF6, CORAL = 0xFFF2686B,
            TXT = 0xFFF2F3F7, TXT2 = 0xFF9AA0AE, ORANGE = 0xFFFFB454, DARK = 0xFF14161B;
    private final Handler h = new Handler(Looper.getMainLooper());
    private FrameLayout root;
    private LinearLayout content;
    private ScrollView scroll;
    private LinearLayout snack;
    private TextView snackText, snackAction;
    private Runnable snackHide, snackUndo;

    // données
    private Tree tree;
    private List<Session> sessions = new ArrayList<>();
    private Map<String, Map<String, Object>> others = new LinkedHashMap<>();
    private long lastPrint = Long.MIN_VALUE;
    private String mode = "";
    private String selSem, selSub, selPart;

    // vue principale
    private TextView semChip, banner, totalDay, totalWeek;
    private ChronoView ring;
    private FrameLayout fab;
    private ImageView fabIcon;
    private GradientDrawable fabBg;
    private boolean fabRunning;
    private LinearLayout pickerBox, barsBox, historyBox, bannerBox;
    private View pickerGroup;

    private final Runnable second = new Runnable() {
        @Override public void run() { updateLive(); h.postDelayed(this, 1000); }
    };
    private final Runnable poll = new Runnable() {
        @Override public void run() { reloadIfChanged(false); h.postDelayed(this, 15_000); }
    };

    // ---------- helpers de dessin ----------
    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    private GradientDrawable shape(int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private RippleDrawable ripple(int color, int radiusDp) {
        return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), shape(color, radiusDp), shape(0xFFFFFFFF, radiusDp));
    }

    private TextView text(String s, int sp, int color, boolean medium) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(Typeface.create(medium ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        t.setFontFeatureSettings("tnum");
        return t;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(shape(CARD, 20));
        c.setPadding(dp(20), dp(18), dp(20), dp(18));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(16);
        c.setLayoutParams(lp);
        return c;
    }

    private LinearLayout.LayoutParams lp(int w, int h2, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h2);
        p.topMargin = dp(top);
        return p;
    }

    private TextView primaryButton(String s, View.OnClickListener l) {
        TextView b = text(s, 16, 0xFF14102B, true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(28), dp(14), dp(28), dp(14));
        b.setBackground(ripple(ACCENT, 28));
        b.setOnClickListener(l);
        return b;
    }

    private void haptic(View v) {
        v.performHapticFeedback(Build.VERSION.SDK_INT >= 30 ? HapticFeedbackConstants.CONFIRM : HapticFeedbackConstants.VIRTUAL_KEY);
    }

    // ---------- cycle de vie ----------
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content, new ViewGroup.LayoutParams(-1, -2));
        root.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        buildSnack();
        setContentView(root);
        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        else root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        root.setOnApplyWindowInsetsListener((v, in) -> {
            int side = dp(20), l, t, r, bt;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets i = in.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
                l = i.left; t = i.top; r = i.right; bt = i.bottom;
            } else { l = in.getSystemWindowInsetLeft(); t = in.getSystemWindowInsetTop(); r = in.getSystemWindowInsetRight(); bt = in.getSystemWindowInsetBottom(); }
            content.setPadding(side + l, t + dp(12), side + r, bt + dp(40));
            FrameLayout.LayoutParams sp = (FrameLayout.LayoutParams) snack.getLayoutParams();
            sp.bottomMargin = bt + dp(16);
            snack.setLayoutParams(sp);
            return in;
        });
        root.requestApplyInsets();
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        reloadIfChanged(true);
        root.requestApplyInsets();
        h.postDelayed(second, 1000);
        h.postDelayed(poll, 15_000);
    }

    @Override protected void onPause() {
        super.onPause();
        h.removeCallbacks(second);
        h.removeCallbacks(poll);
    }

    // ---------- snackbar maison ----------
    private void buildSnack() {
        snack = new LinearLayout(this);
        snack.setOrientation(LinearLayout.HORIZONTAL);
        snack.setGravity(Gravity.CENTER_VERTICAL);
        snack.setBackground(shape(0xFF2C303B, 16));
        snack.setPadding(dp(18), dp(4), dp(6), dp(4));
        snack.setElevation(dp(8));
        snackText = text("", 14, TXT, false);
        snack.addView(snackText, new LinearLayout.LayoutParams(0, -2, 1));
        snackAction = text("ANNULER", 13, ACCENT, true);
        snackAction.setPadding(dp(14), dp(12), dp(14), dp(12));
        snackAction.setBackground(ripple(0x00000000, 12));
        snackAction.setOnClickListener(v -> { Runnable u = snackUndo; hideSnack(); if (u != null) u.run(); });
        snack.addView(snackAction);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        p.leftMargin = dp(16); p.rightMargin = dp(16); p.bottomMargin = dp(16);
        snack.setLayoutParams(p);
        snack.setVisibility(View.GONE);
        root.addView(snack);
    }

    private void showSnack(String msg, Runnable undo) {
        snackText.setText(msg);
        snackUndo = undo;
        snackAction.setVisibility(undo == null ? View.GONE : View.VISIBLE);
        if (undo == null) snack.setPadding(dp(18), dp(14), dp(18), dp(14)); else snack.setPadding(dp(18), dp(4), dp(6), dp(4));
        if (snackHide != null) h.removeCallbacks(snackHide);
        snack.setVisibility(View.VISIBLE);
        snack.setAlpha(0);
        snack.setTranslationY(dp(24));
        snack.animate().alpha(1).translationY(0).setDuration(200).start();
        snackHide = this::hideSnack;
        h.postDelayed(snackHide, undo == null ? 2500 : 6000);
    }

    private void hideSnack() {
        if (snackHide != null) h.removeCallbacks(snackHide);
        snack.animate().alpha(0).translationY(dp(24)).setDuration(160)
                .withEndAction(() -> snack.setVisibility(View.GONE)).start();
    }

    // ---------- accès / chargement ----------
    private boolean hasAccess() {
        return Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager();
    }

    private void reloadIfChanged(boolean force) {
        if (!hasAccess()) { showPermission(); return; }
        App app = App.get();
        Tracker tr;
        try { tr = app.tracker(); }
        catch (RuntimeException e) { showEmpty(2, "Dossier inaccessible", String.valueOf(e.getMessage()), "Changer de dossier", v -> askFolder()); return; }
        Store st = tr.store();
        long fp = st.fingerprint();
        if (!force && fp == lastPrint && !mode.isEmpty()) return;
        lastPrint = fp;
        if (!st.hasSubjects()) { showNoSubjects(st); return; }
        Tree t = st.loadTree();
        if (t == null) { showEmpty(2, "Liste de matières illisible", "subjects.json est invalide ou en cours de synchronisation.", "Réessayer", v -> { lastPrint = Long.MIN_VALUE; reloadIfChanged(true); }); return; }
        tree = t;
        sessions = st.loadSessions();
        others = st.otherStates();
        if (!mode.equals("main")) buildMain();
        refreshMain();
    }

    private void showEmpty(int kind, String title, String body, String button, View.OnClickListener l) {
        mode = "empty:" + title;
        content.removeAllViews();
        content.setMinimumHeight(getResources().getDisplayMetrics().heightPixels);
        content.setGravity(Gravity.CENTER);
        content.addView(new Illustration(this, kind), new LinearLayout.LayoutParams(-2, -2));
        TextView t = text(title, 22, TXT, true);
        t.setGravity(Gravity.CENTER);
        content.addView(t, lp(-2, -2, 24));
        TextView b = text(body, 15, TXT2, false);
        b.setGravity(Gravity.CENTER);
        b.setLineSpacing(0, 1.2f);
        content.addView(b, lp(-2, -2, 10));
        if (button != null) content.addView(primaryButton(button, l), lp(-2, -2, 28));
    }

    private void showPermission() {
        if (mode.equals("perm")) return;
        showEmpty(0, "Accès aux fichiers requis",
                "Chrono Semestre lit et écrit le dossier synchronisé par Syncthing (" + App.DEFAULT_DIR
                        + "). Android demande pour cela l'autorisation « Accès à tous les fichiers ».",
                "Ouvrir les réglages", v -> {
                    Intent i = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + getPackageName()));
                    try { startActivity(i); } catch (RuntimeException e) { startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)); }
                });
        mode = "perm";
    }

    private void showNoSubjects(Store st) {
        showEmpty(1, "En attente de la synchronisation",
                "subjects.json n'existe pas encore dans " + st.root + ". Laisse Syncthing finir sa première synchro avec le PC : l'écran se met à jour tout seul.\n\n"
                        + "Sans PC, tu peux créer la liste par défaut. Attention : si le PC en a une autre, il y aurait deux versions.",
                "Créer la liste par défaut", v -> {
                    try { st.createDefaultSubjects(); lastPrint = Long.MIN_VALUE; reloadIfChanged(true); }
                    catch (Exception e) { Toast.makeText(this, "Échec : " + e.getMessage(), Toast.LENGTH_LONG).show(); }
                });
        mode = "nosubjects";
    }

    // ---------- vue principale ----------
    private void buildMain() {
        mode = "main";
        content.removeAllViews();
        content.setMinimumHeight(0);
        content.setGravity(Gravity.TOP);

        // en-tête
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.addView(text("CHRONO SEMESTRE", 11, TXT2, true));
        String date = LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH));
        titles.addView(text(Character.toUpperCase(date.charAt(0)) + date.substring(1), 20, TXT, true));
        head.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
        semChip = text("—", 14, TXT, true);
        semChip.setPadding(dp(16), dp(9), dp(16), dp(9));
        semChip.setBackground(ripple(CHIP, 20));
        semChip.setOnClickListener(v -> chooseSemester());
        head.addView(semChip);
        ImageView more = new ImageView(this);
        more.setImageResource(R.drawable.ic_more);
        more.setPadding(dp(10), dp(10), dp(10), dp(10));
        more.setBackground(ripple(0x00000000, 24));
        more.setContentDescription("Menu");
        more.setOnClickListener(v -> {
            PopupMenu pm = new PopupMenu(this, v);
            pm.getMenu().add(0, 1, 0, "Ajouter une matière…");
            pm.getMenu().add(0, 2, 1, "Objectif quotidien…");
            pm.getMenu().add(0, 3, 2, "Dossier de données…");
            pm.setOnMenuItemClickListener(it -> {
                if (it.getItemId() == 1) addSubjectDialog();
                else if (it.getItemId() == 2) goalDialog();
                else askFolder();
                return true;
            });
            pm.show();
        });
        head.addView(more, new LinearLayout.LayoutParams(dp(44), dp(44)));
        content.addView(head, new LinearLayout.LayoutParams(-1, -2));

        // bandeau autre appareil
        bannerBox = new LinearLayout(this);
        bannerBox.setOrientation(LinearLayout.HORIZONTAL);
        bannerBox.setGravity(Gravity.CENTER_VERTICAL);
        bannerBox.setBackground(shape(ORANGE, 20));
        bannerBox.setPadding(dp(18), dp(14), dp(18), dp(14));
        bannerBox.setVisibility(View.GONE);
        View dot = new View(this);
        dot.setBackground(shape(0xFF5A3A00, 6));
        bannerBox.addView(dot, new LinearLayout.LayoutParams(dp(10), dp(10)));
        banner = text("", 14, 0xFF2A1A00, true);
        banner.setPadding(dp(12), 0, 0, 0);
        bannerBox.addView(banner, new LinearLayout.LayoutParams(0, -2, 1));
        content.addView(bannerBox, lp(-1, -2, 16));

        // anneau
        ring = new ChronoView(this);
        ring.setOnLongClickListener(v -> { goalDialog(); return true; });
        content.addView(ring, lp(-2, -2, 12));
        ((LinearLayout.LayoutParams) ring.getLayoutParams()).gravity = Gravity.CENTER_HORIZONTAL;

        // FAB
        fab = new FrameLayout(this);
        fabBg = new GradientDrawable();
        fabBg.setShape(GradientDrawable.OVAL);
        fabBg.setColor(ACCENT);
        fab.setBackground(new RippleDrawable(ColorStateList.valueOf(0x44FFFFFF), fabBg, shape(0xFFFFFFFF, 60)));
        fab.setElevation(dp(8));
        fab.setClickable(true);
        fab.setContentDescription("Démarrer ou mettre en pause");
        fabIcon = new ImageView(this);
        fabIcon.setImageResource(R.drawable.ic_play);
        fab.addView(fabIcon, new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER));
        fab.setOnClickListener(v -> onToggle());
        LinearLayout.LayoutParams fl = lp(dp(76), dp(76), 18);
        fl.gravity = Gravity.CENTER_HORIZONTAL;
        content.addView(fab, fl);
        fabRunning = false;

        // sélection
        LinearLayout pc = card();
        pickerGroup = pc;
        pc.addView(text("Matière", 17, TXT, true));
        pickerBox = new LinearLayout(this);
        pickerBox.setOrientation(LinearLayout.VERTICAL);
        pc.addView(pickerBox, lp(-1, -2, 4));
        content.addView(pc);

        // aujourd'hui
        LinearLayout tc = card();
        tc.addView(text("Aujourd'hui", 17, TXT, true));
        LinearLayout tot = new LinearLayout(this);
        LinearLayout a = new LinearLayout(this); a.setOrientation(LinearLayout.VERTICAL);
        a.addView(text("JOUR", 11, TXT2, true));
        totalDay = text("0:00", 28, TXT, true);
        a.addView(totalDay);
        LinearLayout b = new LinearLayout(this); b.setOrientation(LinearLayout.VERTICAL);
        b.addView(text("SEMAINE", 11, TXT2, true));
        totalWeek = text("0:00", 28, TXT, true);
        b.addView(totalWeek);
        tot.addView(a, new LinearLayout.LayoutParams(0, -2, 1));
        tot.addView(b, new LinearLayout.LayoutParams(0, -2, 1));
        tc.addView(tot, lp(-1, -2, 12));
        barsBox = new LinearLayout(this);
        barsBox.setOrientation(LinearLayout.VERTICAL);
        tc.addView(barsBox, lp(-1, -2, 8));
        content.addView(tc);

        // historique
        LinearLayout hc = card();
        hc.addView(text("Historique du jour", 17, TXT, true));
        historyBox = new LinearLayout(this);
        historyBox.setOrientation(LinearLayout.VERTICAL);
        hc.addView(historyBox, lp(-1, -2, 6));
        content.addView(hc);
    }

    private List<String> semIds() {
        List<String> l = new ArrayList<>();
        if (tree != null) for (Tree.Semester s : tree.semesters) l.add(s.id);
        return l;
    }

    private List<String> subjectsOf(String sem) {
        List<String> l = new ArrayList<>();
        Tree.Semester s = tree == null ? null : tree.semester(sem);
        if (s != null) for (Tree.Category c : s.categories) l.addAll(c.subjects);
        return l;
    }

    /** Valide / restaure la sélection (chrono en cours > sélection courante > préférences). */
    private void normalizeSelection() {
        Tracker tr = App.get().tracker();
        if (tr.running && tr.semester != null) { selSem = tr.semester; selSub = tr.subject; selPart = tr.part; return; }
        List<String> sems = semIds();
        if (selSem == null || !sems.contains(selSem)) selSem = App.get().prefs().getString("sem", null);
        if (selSem == null || !sems.contains(selSem)) selSem = sems.isEmpty() ? null : sems.get(sems.size() - 1);
        List<String> subs = subjectsOf(selSem);
        if (selSub == null || !subs.contains(selSub)) selSub = App.get().prefs().getString("sub", null);
        if (selSub == null || !subs.contains(selSub)) selSub = subs.isEmpty() ? null : subs.get(0);
        if (selPart == null || !tree.parts.contains(selPart)) selPart = App.get().prefs().getString("part", null);
        if (selPart == null || !tree.parts.contains(selPart)) selPart = tree.parts.isEmpty() ? null : tree.parts.get(0);
    }

    private void refreshMain() {
        normalizeSelection();
        buildPicker();
        updateLive();
        buildHistory();
    }

    private void saveLast() {
        if (selSem == null) return;
        App.get().prefs().edit().putString("sem", selSem).putString("sub", selSub == null ? "" : selSub)
                .putString("part", selPart == null ? "" : selPart).apply();
    }

    private boolean locked() { return App.get().tracker().running; }

    private TextView chip(String s, boolean on, View.OnClickListener l) {
        TextView c = text(s, 14, on ? 0xFF14102B : TXT, true);
        c.setPadding(dp(16), dp(10), dp(16), dp(10));
        c.setBackground(ripple(on ? ACCENT : CHIP, 20));
        c.setOnClickListener(l);
        return c;
    }

    private void buildPicker() {
        pickerBox.removeAllViews();
        Tree.Semester sem = tree.semester(selSem);
        if (sem == null || sem.categories.isEmpty()) {
            TextView t = text("Aucune matière dans ce semestre. Ajoute-en une depuis le menu.", 14, TXT2, false);
            pickerBox.addView(t, lp(-1, -2, 8));
        } else for (Tree.Category c : sem.categories) {
            if (c.subjects.isEmpty()) continue;
            pickerBox.addView(text(c.name.toUpperCase(Locale.FRENCH), 11, TXT2, true), lp(-2, -2, 14));
            FlowLayout f = new FlowLayout(this);
            for (String s : c.subjects) {
                f.addView(chip(s, s.equals(selSub), v -> {
                    if (locked()) { showSnack("Mets le chrono en pause pour changer de matière.", null); return; }
                    selSub = s; saveLast(); buildPicker(); updateLive();
                }));
            }
            pickerBox.addView(f, lp(-1, -2, 8));
        }
        // CM / TD / Annale
        LinearLayout seg = new LinearLayout(this);
        seg.setBackground(shape(0xFF11131A, 16));
        seg.setPadding(dp(4), dp(4), dp(4), dp(4));
        for (String p : tree.parts) {
            TextView t = text(p, 14, p.equals(selPart) ? 0xFF14102B : TXT2, true);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, dp(10), 0, dp(10));
            t.setBackground(p.equals(selPart) ? ripple(ACCENT, 13) : ripple(0x00000000, 13));
            t.setOnClickListener(v -> {
                if (locked()) { showSnack("Mets le chrono en pause pour changer de partie.", null); return; }
                selPart = p; saveLast(); buildPicker(); updateLive();
            });
            seg.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        }
        pickerBox.addView(seg, lp(-1, -2, 18));
        pickerBox.setAlpha(locked() ? 0.45f : 1f);
        semChip.setText(selSem == null ? "Aucun semestre" : selSem);
    }

    private void chooseSemester() {
        if (locked()) { showSnack("Mets le chrono en pause pour changer de semestre.", null); return; }
        final List<String> sems = semIds();
        if (sems.isEmpty()) { showSnack("Aucun semestre dans subjects.json.", null); return; }
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle("Semestre")
                .setItems(sems.toArray(new String[0]), (d, i) -> {
                    selSem = sems.get(i);
                    selSub = null;
                    saveLast();
                    refreshMain();
                }).show();
    }

    private void goalDialog() {
        final int[] mins = {60, 120, 180, 240, 300, 360, 480};
        String[] labels = new String[mins.length];
        int cur = goalMin(), sel = -1;
        for (int i = 0; i < mins.length; i++) { labels[i] = mins[i] / 60 + " h par jour"; if (mins[i] == cur) sel = i; }
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle("Objectif quotidien")
                .setSingleChoiceItems(labels, sel, (d, i) -> {
                    App.get().prefs().edit().putInt("goal_min", mins[i]).apply();
                    d.dismiss();
                    updateLive();
                }).show();
    }

    private int goalMin() { return Math.max(1, App.get().prefs().getInt("goal_min", 240)); }

    private void onToggle() {
        haptic(fab);
        fab.animate().scaleX(0.86f).scaleY(0.86f).setDuration(90).withEndAction(
                () -> fab.animate().scaleX(1).scaleY(1).setDuration(220).setInterpolator(new OvershootInterpolator(3f)).start()).start();
        Tracker tr = App.get().tracker();
        if (tr.running) {
            TimerService.pauseChrono(this);
            lastPrint = Long.MIN_VALUE;
            reloadIfChanged(true);
            return;
        }
        if (selSem == null || selSub == null || selPart == null) {
            showSnack(selSem == null ? "Aucun semestre disponible." : "Choisis d'abord une matière.", null);
            if (pickerGroup != null) pickerGroup.animate().translationX(dp(10)).setDuration(60).withEndAction(
                    () -> pickerGroup.animate().translationX(0).setDuration(300).setInterpolator(new OvershootInterpolator(6f)).start()).start();
            return;
        }
        tr.start(selSem, selSub, selPart);
        TimerService.startChrono(this);
        buildPicker();
        updateLive();
    }

    private static String hms(long s) {
        s = Math.max(0, s);
        return String.format(Locale.FRENCH, "%02d:%02d:%02d", s / 3600, s % 3600 / 60, s % 60);
    }

    /** h:mm */
    private static String hm(long s) {
        long m = Math.round(Math.abs(s) / 60.0);
        return (s < 0 ? "-" : "") + m / 60 + ":" + String.format(Locale.FRENCH, "%02d", m % 60);
    }

    private void setFab(boolean running) {
        if (running == fabRunning) return;
        fabRunning = running;
        fabIcon.setImageResource(running ? R.drawable.ic_pause : R.drawable.ic_play);
        ValueAnimator va = ValueAnimator.ofObject(new ArgbEvaluator(), running ? ACCENT : CORAL, running ? CORAL : ACCENT);
        va.setDuration(260);
        va.addUpdateListener(a -> fabBg.setColor((Integer) a.getAnimatedValue()));
        va.start();
    }

    private void updateLive() {
        if (!mode.equals("main") || tree == null) return;
        Tracker tr = App.get().tracker();
        int run = tr.elapsed();
        boolean r = tr.running;
        setFab(r);
        pickerBox.setAlpha(r ? 0.45f : 1f);

        LocalDate today = LocalDate.now();
        long inRun = r ? run : 0;
        long day = Stats.day(sessions, today, null, null, null) + inRun;
        long week = Stats.week(sessions, today, null) + inRun;
        int goal = goalMin() * 60;
        float prog = day / (float) goal;
        String sub = r ? tr.subject + " · " + tr.part : (selSub == null ? "Aucune matière" : selSub + " · " + (selPart == null ? "" : selPart));
        ring.set(hms(run), sub, hm(day) + " / " + hm(goal) + " · " + Math.round(Math.min(prog, 9.99f) * 100) + " %", prog, r);
        totalDay.setText(hm(day));
        totalWeek.setText(hm(week));

        // bandeau autre appareil
        String msg = null;
        for (Map.Entry<String, Map<String, Object>> e : others.entrySet()) {
            Map<String, Object> s = e.getValue();
            if (!Boolean.TRUE.equals(s.get("running"))) continue;
            try {
                LocalDateTime ck = Session.parseDate(String.valueOf(s.get("checkpoint_iso")));
                if (Duration.between(ck, LocalDateTime.now()).abs().getSeconds() < 120) {
                    msg = "Chrono en cours sur " + e.getKey() + " : " + s.get("subject") + " " + s.get("part");
                    break;
                }
            } catch (RuntimeException x) { /* ignoré */ }
        }
        bannerBox.setVisibility(msg == null ? View.GONE : View.VISIBLE);
        if (msg != null) banner.setText(msg);

        // barres par matière
        barsBox.removeAllViews();
        Map<String, Long> per = new LinkedHashMap<>();
        for (Session x : sessions) if (x.day().equals(today) && x.subject != null && !x.subject.isEmpty())
            per.merge(x.subject, (long) x.duration, Long::sum);
        if (r && tr.subject != null) per.merge(tr.subject, (long) run, Long::sum);
        List<String> names = new ArrayList<>();
        List<Long> vals = new ArrayList<>();
        long max = 0;
        for (Map.Entry<String, Long> e : per.entrySet()) {
            if (e.getValue() <= 0) continue;
            names.add(e.getKey()); vals.add(e.getValue()); max = Math.max(max, e.getValue());
        }
        if (names.isEmpty()) barsBox.addView(text("Rien d'enregistré pour le moment.", 14, TXT2, false), lp(-2, -2, 6));
        for (int i = 0; i < names.size(); i++) {
            LinearLayout row = new LinearLayout(this);
            row.addView(text(names.get(i), 14, TXT, false), new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(text(hm(vals.get(i)), 14, TXT2, true));
            barsBox.addView(row, lp(-1, -2, 12));
            LinearLayout bar = new LinearLayout(this);
            bar.setBackground(shape(0xFF262A34, 4));
            bar.setWeightSum(max);
            View fill = new View(this);
            fill.setBackground(shape(ACCENT, 4));
            bar.addView(fill, new LinearLayout.LayoutParams(0, -1, vals.get(i)));
            barsBox.addView(bar, lp(-1, dp(8), 6));
        }
    }

    private void buildHistory() {
        historyBox.removeAllViews();
        LocalDate today = LocalDate.now();
        List<Session> day = new ArrayList<>();
        for (Session s : sessions) if (s.day().equals(today)) day.add(s);
        java.util.Collections.reverse(day);
        if (day.isEmpty()) { historyBox.addView(text("Rien aujourd'hui.", 14, TXT2, false), lp(-2, -2, 6)); return; }
        for (Session s : day) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(4), dp(12), dp(4), dp(12));
            row.setBackground(ripple(0x00000000, 12));
            boolean adj = "adjust".equals(s.kind), man = "manual".equals(s.kind);
            TextView time = text(String.format(Locale.FRENCH, "%02d:%02d", s.start.getHour(), s.start.getMinute()), 14, TXT2, true);
            row.addView(time, new LinearLayout.LayoutParams(dp(56), -2));
            String label = adj ? "\u00B1 Ajustement" : s.subject + " " + s.part + (man ? " \u00B7 ajout manuel" : "");
            LinearLayout mid = new LinearLayout(this);
            mid.setOrientation(LinearLayout.VERTICAL);
            if (adj) label = "\u00B1 Ajustement \u00B7 " + s.subject + " " + s.part;
            mid.addView(text(label, 15, adj ? TXT2 : TXT, false));
            String note = s.note == null ? "" : s.note.trim();
            if (!note.isEmpty() && !adj && !man && !note.equals("recovered") && !note.equals("auto")) {
                TextView n = text(note, 12, TXT2, false);
                n.setMaxLines(2);
                mid.addView(n);
            }
            row.addView(mid, new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(text(hm(s.duration), 15, adj ? TXT2 : TXT, true));
            row.setOnLongClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                try {
                    App.get().store().delete(s);
                    lastPrint = Long.MIN_VALUE; reloadIfChanged(true);
                    showSnack("Session supprimée", () -> {
                        try { App.get().store().mark(s, "restore"); lastPrint = Long.MIN_VALUE; reloadIfChanged(true); }
                        catch (Exception e) { Toast.makeText(this, "Échec : " + e.getMessage(), Toast.LENGTH_LONG).show(); }
                    });
                } catch (Exception e) { Toast.makeText(this, "Échec : " + e.getMessage(), Toast.LENGTH_LONG).show(); }
                return true;
            });
            historyBox.addView(row);
        }
        historyBox.addView(text("Appui long sur une ligne pour la supprimer.", 12, TXT2, false), lp(-2, -2, 6));
    }

    // ---------- dialogues ----------
    private void addSubjectDialog() {
        if (tree == null || !mode.equals("main")) return;
        final Tree.Semester sem = tree.semester(selSem);
        if (sem == null || sem.categories.isEmpty()) { showSnack("Aucune catégorie dans ce semestre.", null); return; }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24), dp(8), dp(24), 0);
        final EditText name = new EditText(this);
        name.setHint("Nom de la matière");
        name.setSingleLine(true);
        box.addView(name);
        box.addView(text("Catégorie (" + sem.id + ")", 13, TXT2, false), lp(-2, -2, 12));
        final RadioGroup rg = new RadioGroup(this);
        final List<String> cats = new ArrayList<>();
        for (Tree.Category c : sem.categories) {
            RadioButton rb = new RadioButton(this);
            rb.setId(View.generateViewId());
            rb.setText(c.name);
            rb.setTextColor(TXT);
            rg.addView(rb);
            cats.add(c.name);
            if (cats.size() == 1) rb.setChecked(true);
        }
        box.addView(rg);
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle("Ajouter une matière").setView(box)
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Ajouter", (d, w) -> {
                    String n = name.getText().toString().trim();
                    int idx = rg.indexOfChild(rg.findViewById(rg.getCheckedRadioButtonId()));
                    if (n.isEmpty() || idx < 0) return;
                    Map<String, Object> op = new LinkedHashMap<>();
                    op.put("op", "add_subject");
                    op.put("semester", sem.id);
                    op.put("category", cats.get(idx));
                    op.put("subject", n);
                    try { App.get().store().appendOp(op); lastPrint = Long.MIN_VALUE; reloadIfChanged(true); }
                    catch (Exception e) { Toast.makeText(this, "Échec : " + e.getMessage(), Toast.LENGTH_LONG).show(); }
                }).show();
    }

    private void askFolder() {
        final EditText e = new EditText(this);
        e.setText(App.get().dir());
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle("Dossier de données").setView(e)
                .setNegativeButton("Annuler", null)
                .setPositiveButton("OK", (d, w) -> {
                    if (App.get().tracker().running) { Toast.makeText(this, "Arrête le chrono d'abord", Toast.LENGTH_LONG).show(); return; }
                    String v = e.getText().toString().trim();
                    if (v.isEmpty()) v = App.DEFAULT_DIR;
                    App.get().prefs().edit().putString("dir", v).apply();
                    mode = "";
                    lastPrint = Long.MIN_VALUE;
                    reloadIfChanged(true);
                }).show();
    }
}
