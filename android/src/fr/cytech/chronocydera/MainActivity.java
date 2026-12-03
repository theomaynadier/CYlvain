package fr.cytech.chronocydera;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import fr.cytech.chronocydera.data.Session;
import fr.cytech.chronocydera.data.Store;
import fr.cytech.chronocydera.data.Tracker;
import fr.cytech.chronocydera.data.Tree;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static fr.cytech.chronocydera.Adw.*;

/**
 * Fenêtre principale = MainWindow de app.py, en disposition « téléphone » de libadwaita :
 * même en-tête (semestre, mode discret, menu), les trois onglets Chrono / Stats / Journal passent
 * dans une barre en bas (Adw.ViewSwitcherBar), le panneau chrono s'empile au-dessus de la liste.
 */
public class MainActivity extends Activity implements StealthView.Host, JournalPage.Host, ClassementPage.Host {
    static final String HIDDEN = "••:••:••";
    /** Murmures du cosmos : une phrase par jour de la semaine (lundi = 0), presque invisible sous le chrono. */
    static final String[] MURMURES = {"Chaque minute est une étoile.", "La lumière récompense la constance.",
            "Le cosmos voit tes révisions.", "Même les galaxies ont commencé par un TD.",
            "Un chapitre après l'autre, comme les planètes.", "Que la paix soit sur tes partiels.",
            "Le Grand Monarque révise aussi le dimanche."};
    private final Handler h = new Handler(Looper.getMainLooper());

    // données
    private Tree tree;
    private List<Session> sessions = new ArrayList<>();
    private List<String> others = new ArrayList<>();
    private long lastPrint = Long.MIN_VALUE;
    private String sem, sub, part;
    private boolean hidden;
    private int recoveredSec;

    // vues
    private FrameLayout root, pages, toastLayer;
    private LinearLayout normal, header, switcher;
    private View statusView;
    private DropDown semDrop;
    private ScrollView chronoPage;
    private StatsPage stats;
    private JournalPage journal;
    private ClassementPage classement;
    private android.widget.ImageView emblem;
    private StealthView stealth;
    private String page = "chrono";
    private final Map<String, LinearLayout> tabs = new LinkedHashMap<>();
    private TextView catLbl, subjLbl, timeLbl, stateLbl, otherLbl, recoveredLbl;
    private FrameLayout playBtn;
    private TextView[] sumVal = new TextView[3], sumTitle = new TextView[3];
    private LinearLayout listBox;
    private final Map<String, TextView> chips = new LinkedHashMap<>();
    private final Map<String, Group> catGroups = new LinkedHashMap<>();

    private final Runnable tick = new Runnable() {
        int n;
        @Override public void run() {
            if (++n % 12 == 0) {                        // ~3 s : fichiers modifiés par un autre appareil ?
                reload(false);
                if (classement != null && tree != null) classement.maybePush();
            }
            if (tree != null) {
                if (!LocalDate.now().equals(day)) { day = LocalDate.now(); reload(true); }
                update();
            }
            h.postDelayed(this, 250);
        }
    };
    private LocalDate day = LocalDate.now();

    // ---------- cycle de vie ----------
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Adw.init(this);
        Window w = getWindow();
        w.setStatusBarColor(BG);
        w.setNavigationBarColor(BG);
        root = new FrameLayout(this);
        root.setBackground(halo());
        normal = vbox(this);
        root.addView(normal, new FrameLayout.LayoutParams(-1, -1));
        buildHeader();
        pages = new FrameLayout(this);
        pages.setFocusableInTouchMode(true);
        normal.addView(pages, new LinearLayout.LayoutParams(-1, 0, 1));
        buildSwitcher();
        toastLayer = new FrameLayout(this);
        root.addView(toastLayer, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        sem = App.get().prefs().getString("sem", null);
        sub = emptyToNull(App.get().prefs().getString("sub", null));
        part = emptyToNull(App.get().prefs().getString("part", null));
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
    }

    /** Fond nuit + halo doré en haut à droite + voile violet en bas à gauche (comme le CSS PC). */
    private android.graphics.drawable.Drawable halo() {
        android.graphics.drawable.GradientDrawable gold = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x26F0CD6E, 0x00F0CD6E});
        gold.setGradientType(android.graphics.drawable.GradientDrawable.RADIAL_GRADIENT);
        gold.setGradientCenter(0.82f, -0.04f);
        gold.setGradientRadius(dpf(320));
        android.graphics.drawable.GradientDrawable violet = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x1F7F6BD6, 0x007F6BD6});
        violet.setGradientType(android.graphics.drawable.GradientDrawable.RADIAL_GRADIENT);
        violet.setGradientCenter(0.05f, 1.05f);
        violet.setGradientRadius(dpf(300));
        return new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{
                new android.graphics.drawable.ColorDrawable(BG), gold, violet});
    }

    private static String emptyToNull(String s) { return s == null || s.isEmpty() ? null : s; }

    @Override protected void onResume() {
        super.onResume();
        reload(true);
        if (App.get().prefs().getBoolean("stealth", false) && tree != null) showStealth();
        h.removeCallbacks(tick);
        h.post(tick);
    }

    @Override protected void onPause() {
        super.onPause();
        h.removeCallbacks(tick);
    }

    // ---------- en-tête ----------
    private void buildHeader() {
        header = hbox(this);
        header.setPadding(dp(6), dp(6), dp(6), dp(6));
        semDrop = new DropDown(this, new ArrayList<>(), 0, true, i -> {
            if (tree != null && i < tree.semesters.size()) setSemester(tree.semesters.get(i).id);
        });
        android.widget.ImageView hlogo = new android.widget.ImageView(this);
        hlogo.setImageResource(R.drawable.cylvain_emblem);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(dp(30), dp(30));
        hl.rightMargin = dp(6);
        header.addView(hlogo, hl);
        header.addView(semDrop.view, lp(-2, dp(36)));
        TextView title = label(this, "CYlvain", 19, FG, 400);
        title.setTypeface(garamond());
        title.setGravity(Gravity.CENTER);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(iconButton(this, "terminal", 0, FG, 40, true, v -> showStealth()));
        View menuBtn = iconButton(this, "menu", 0, FG, 40, true, null);
        menuBtn.setOnClickListener(v -> openMenu(menuBtn));
        header.addView(menuBtn);
        normal.addView(header, lp(-1, dp(52)));
    }

    private void openMenu(View anchor) {
        boolean showLogo = App.get().prefs().getBoolean("show_emblem", true);
        Adw.menu(anchor, new String[]{"Masquer / afficher les temps (Espace)", showLogo ? "Cacher le grand logo" : "Afficher le grand logo",
                "Modifier les matières…", "Recharger les données", "Ouvrir le dossier des données", "Raccourcis et aide", "Quitter (Ctrl+Q)"}, i -> {
            switch (i) {
                case 0: toggleHidden(); break;
                case 1:
                    App.get().prefs().edit().putBoolean("show_emblem", !showLogo).apply();
                    if (emblem != null) emblem.setVisibility(showLogo ? View.GONE : View.VISIBLE);
                    break;
                case 2: editSubjects(); break;
                case 3: lastPrint = Long.MIN_VALUE; reload(true); break;
                case 4: dataFolder(); break;
                case 5: help(); break;
                case 6: quit(); break;
            }
        });
    }

    // ---------- barre d'onglets (Adw.ViewSwitcherBar) ----------
    private void buildSwitcher() {
        switcher = hbox(this);
        switcher.setPadding(dp(6), dp(6), dp(6), dp(6));
        View top = new View(this);
        top.setBackgroundColor(0xFF1F1F1F);
        normal.addView(top, lp(-1, Math.max(1, dp(1))));
        String[][] t = {{"chrono", "Chrono", "alarm"}, {"stats", "Stats", "view-reveal"}, {"journal", "Journal", "view-list"},
                {"classement", "Classement", "star"}};
        for (String[] x : t) {
            LinearLayout b = vbox(this);
            b.setGravity(Gravity.CENTER);
            b.addView(icon(this, x[2], FG, 18));
            b.addView(label(this, x[1], 13, FG, 700), lp(-2, -2, dp(5)));
            b.setOnClickListener(v -> showPage(x[0]));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(56), 1);
            p.leftMargin = p.rightMargin = dp(3);
            switcher.addView(b, p);
            tabs.put(x[0], b);
        }
        normal.addView(switcher, lp(-1, -2));
    }

    private void showPage(String name) {
        page = name;
        for (Map.Entry<String, LinearLayout> e : tabs.entrySet())
            e.getValue().setBackground(ripple(e.getKey().equals(name) ? BTN : 0, 8));
        if (chronoPage == null) return;
        chronoPage.setVisibility(name.equals("chrono") ? View.VISIBLE : View.GONE);
        stats.setVisibility(name.equals("stats") ? View.VISIBLE : View.GONE);
        journal.setVisibility(name.equals("journal") ? View.VISIBLE : View.GONE);
        classement.setVisibility(name.equals("classement") ? View.VISIBLE : View.GONE);
        pages.requestFocus();          // la recherche du Journal ne prend pas le focus toute seule (Espace reste un raccourci)
        onPage();
    }

    private void onPage() {
        if (tree == null) return;
        if (page.equals("stats")) stats.refresh(tree, sessions, sem);
        else if (page.equals("journal")) journal.refresh(tree, sessions);
        else if (page.equals("classement")) classement.onShown();
    }

    // ---------- chargement ----------
    private boolean hasAccess() { return Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager(); }

    private void reload(boolean force) {
        if (!hasAccess()) { status("folder", "Accès aux fichiers requis",
                "CYlvain lit et écrit le dossier synchronisé (" + App.DEFAULT_DIR + "). Android demande pour cela l'autorisation « Accès à tous les fichiers ».",
                "Ouvrir les réglages", v -> {
                    Intent i = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + getPackageName()));
                    try { startActivity(i); } catch (RuntimeException e) { startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)); }
                }); return; }
        Tracker tr;
        try { tr = App.get().tracker(); }
        catch (RuntimeException e) { status("folder", "Dossier inaccessible", String.valueOf(e.getMessage()), "Changer de dossier", v -> askFolder()); return; }
        recoveredSec = App.get().recovered;
        Store st = tr.store();
        long fp = st.fingerprint();
        if (!force && fp == lastPrint) return;
        boolean first = lastPrint == Long.MIN_VALUE || tree == null;
        lastPrint = fp;
        if (!st.hasSubjects()) {
            status("folder", "En attente de la synchronisation", "subjects.json n'existe pas encore dans " + st.root
                    + ". Laisse Syncthing finir sa première synchro avec le PC.\n\nSans PC, tu peux créer la liste par défaut.",
                    "Créer la liste par défaut", v -> {
                        try { st.createDefaultSubjects(); lastPrint = Long.MIN_VALUE; reload(true); }
                        catch (Exception e) { toast("Échec : " + e.getMessage(), null); }
                    });
            return;
        }
        Tree t = st.loadTree();
        if (t == null) { status("edit-find", "Liste de matières illisible", "subjects.json est invalide ou en cours de synchronisation.", "Réessayer", v -> { lastPrint = Long.MIN_VALUE; reload(true); }); return; }
        boolean treeChanged = tree == null || !String.valueOf(t.toJson()).equals(String.valueOf(tree.toJson()));
        tree = t;
        sessions = st.loadSessions();
        others = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();
        for (Map.Entry<String, Map<String, Object>> e : st.otherStates().entrySet()) {
            Map<String, Object> s = e.getValue();
            if (!Boolean.TRUE.equals(s.get("running"))) continue;
            try {
                LocalDateTime ck = Session.parseDate(String.valueOf(s.get("checkpoint_iso")));
                if (Math.abs(java.time.Duration.between(ck, now).getSeconds()) < 120) others.add(e.getKey());
            } catch (RuntimeException ignored) { }
        }
        normalize();
        if (chronoPage == null) buildPages();
        if (first || treeChanged) rebuild();
        onPage();
        update();
    }

    private void status(String icon, String title, String body, String button, View.OnClickListener l) {
        pages.removeAllViews();
        chronoPage = null;
        tree = null;
        LinearLayout s = statusPage(this, icon, title, body);
        if (button != null) s.addView(pill(this, button, ACCENT, FG, l), lp(-2, -2, dp(28)));
        statusView = s;
        pages.addView(s, new FrameLayout.LayoutParams(-1, -1));
        switcher.setVisibility(View.GONE);
        semDrop.view.setVisibility(View.INVISIBLE);
    }

    /** Semestre / matière / partie valides (Store.current_semester_id + config « last »). */
    private void normalize() {
        Tracker tr = App.get().tracker();
        if (tr.running) { sem = tr.semester; sub = tr.subject; part = tr.part; return; }
        List<String> ids = new ArrayList<>();
        for (Tree.Semester s : tree.semesters) ids.add(s.id);
        if (sem == null || !ids.contains(sem)) sem = ids.isEmpty() ? "S1" : ids.get(ids.size() - 1);
        if (sub != null && !inSemester(sub)) sub = part = null;
        if (part != null && !tree.parts.contains(part)) part = null;
    }

    private boolean inSemester(String s) {
        for (Tree.Category c : cats()) if (c.subjects.contains(s)) return true;
        return false;
    }

    private List<Tree.Category> cats() {
        Tree.Semester s = tree == null ? null : tree.semester(sem);
        return s == null ? new ArrayList<>() : s.categories;
    }

    private void save() {
        App.get().prefs().edit().putString("sem", sem).putString("sub", sub == null ? "" : sub).putString("part", part == null ? "" : part).apply();
    }

    // ---------- pages ----------
    private void buildPages() {
        pages.removeAllViews();
        switcher.setVisibility(View.VISIBLE);
        semDrop.view.setVisibility(View.VISIBLE);
        chronoPage = new ScrollView(this);
        LinearLayout col = vbox(this);
        col.setPadding(dp(16), dp(8), dp(16), dp(24));
        chronoPage.addView(col);
        col.addView(buildTimerPanel(), lp(-1, -2));
        listBox = vbox(this);
        col.addView(listBox, lp(-1, -2, dp(28)));
        pages.addView(chronoPage, new FrameLayout.LayoutParams(-1, -1));
        stats = new StatsPage(this);
        pages.addView(stats, new FrameLayout.LayoutParams(-1, -1));
        journal = new JournalPage(this, this);
        pages.addView(journal, new FrameLayout.LayoutParams(-1, -1));
        classement = new ClassementPage(this, this);
        pages.addView(classement, new FrameLayout.LayoutParams(-1, -1));
        showPage(page);
        stats.setHidden(hidden);
        journal.setHidden(hidden);
        classement.setHidden(hidden);
    }

    private View buildTimerPanel() {
        LinearLayout box = vbox(this);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        emblem = new android.widget.ImageView(this);
        emblem.setImageResource(R.drawable.cylvain_emblem);
        emblem.setVisibility(App.get().prefs().getBoolean("show_emblem", true) ? View.VISIBLE : View.GONE);
        box.addView(emblem, new LinearLayout.LayoutParams(dp(132), dp(110)));
        catLbl = label(this, "", 12, DIM, 700);
        catLbl.setLetterSpacing(0.05f);
        subjLbl = label(this, "", 28, FG, 400);
        subjLbl.setTypeface(garamond());
        subjLbl.setGravity(Gravity.CENTER);
        timeLbl = label(this, "00:00:00", 72, FG, 400);
        timeLbl.setTypeface(garamond());
        timeLbl.setFontFeatureSettings("lnum, tnum");
        timeLbl.setSingleLine(true);
        stateLbl = label(this, "", 18, FG, 400);
        otherLbl = label(this, "", 13, DIM, 400);
        otherLbl.setVisibility(View.GONE);
        box.addView(catLbl, lp(-2, -2, dp(12)));
        box.addView(subjLbl, lp(-2, -2, dp(10)));
        box.addView(timeLbl, lp(-2, -2, dp(10)));
        box.addView(stateLbl, lp(-2, -2, dp(10)));
        box.addView(otherLbl, lp(-2, -2, dp(8)));
        LinearLayout btns = hbox(this);
        btns.setGravity(Gravity.CENTER);
        FrameLayout subB = iconButton(this, "minus", BTN, FG, 48, true, v -> askSubtract());
        playBtn = iconButton(this, "play", ACCENT, FG, 72, true, v -> toggle());
        FrameLayout addB = iconButton(this, "plus", BTN, FG, 48, true, v -> askAdd());
        btns.addView(subB);
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(dp(72), dp(72));
        pp.leftMargin = pp.rightMargin = dp(12);
        btns.addView(playBtn, pp);
        btns.addView(addB);
        box.addView(btns, lp(-2, -2, dp(18)));
        LinearLayout summary = boxedList(this);
        String[] titles = {"Total matière", "Total catégorie", "Total du jour"};
        for (int i = 0; i < 3; i++) {
            Row r = new Row(this, titles[i], null);
            sumTitle[i] = r.title;
            sumVal[i] = label(this, "", 15, FG, 700);
            sumVal[i].setFontFeatureSettings("tnum");
            r.add(sumVal[i]);
            addRow(summary, r.view);
        }
        box.addView(summary, lp(-1, -2, dp(28)));
        recoveredLbl = label(this, "", 13, DIM, 400);
        recoveredLbl.setGravity(Gravity.CENTER);
        box.addView(recoveredLbl, lp(-2, -2, dp(10)));
        TextView murmure = label(this, "✦ " + MURMURES[LocalDate.now().getDayOfWeek().getValue() - 1], 13, 0x47F3EAD6, 400);
        murmure.setTypeface(android.graphics.Typeface.create(garamond(), android.graphics.Typeface.ITALIC));
        murmure.setGravity(Gravity.CENTER);
        box.addView(murmure, lp(-2, -2, dp(18)));
        return box;
    }

    /** Liste des matières (rebuild de app.py) : un PreferencesGroup par catégorie, une ligne par matière avec CM / TD / Annale. */
    private void rebuild() {
        List<String> labels = new ArrayList<>();
        for (Tree.Semester s : tree.semesters) labels.add(s.label == null ? s.id : s.label);
        int si = 0;
        for (int i = 0; i < tree.semesters.size(); i++) if (tree.semesters.get(i).id.equals(sem)) si = i;
        semDrop.set(labels, si);
        listBox.removeAllViews();
        chips.clear();
        catGroups.clear();
        for (Tree.Category c : cats()) {
            Group g = new Group(this, c.name, "");
            catGroups.put(c.name, g);
            for (String s : c.subjects) {
                // comme l'ActionRow PC : nom puis CM / TD / Annale sur une ligne ; écran étroit : puces en dessous
                boolean wide = getResources().getConfiguration().screenWidthDp >= 380;
                LinearLayout row = wide ? hbox(this) : vbox(this);
                row.setPadding(dp(14), dp(wide ? 6 : 12), dp(6), dp(wide ? 6 : 8));
                row.setMinimumHeight(dp(52));
                TextView name = label(this, s, 15, FG, 400);
                name.setSingleLine(true);
                name.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(name, wide ? new LinearLayout.LayoutParams(0, -2, 1) : lp(-2, -2));
                LinearLayout cr = hbox(this);
                for (String p : tree.parts) {
                    TextView b = label(this, "", 14, FG, 700);
                    b.setFontFeatureSettings("tnum");
                    b.setGravity(Gravity.CENTER);
                    b.setSingleLine(true);
                    b.setPadding(dp(wide ? 7 : 4), dp(9), dp(wide ? 7 : 4), dp(9));
                    b.setOnClickListener(v -> onChip(s, p));
                    LinearLayout.LayoutParams lp = wide ? new LinearLayout.LayoutParams(-2, -2) : new LinearLayout.LayoutParams(0, -2, 1);
                    lp.leftMargin = dp(wide ? 2 : 0);
                    lp.rightMargin = dp(wide ? 0 : 6);
                    cr.addView(b, lp);
                    chips.put(s + "\u0000" + p, b);
                }
                row.addView(cr, wide ? lp(-2, -2) : lp(-1, -2, dp(6)));
                addRow(g.list, row);
            }
            listBox.addView(g.view, lp(-1, -2, listBox.getChildCount() == 0 ? 0 : dp(24)));
        }
        update();
    }

    private void onChip(String s, String p) {
        if (s.equals(sub) && p.equals(part)) toggle();
        else select(s, p, true);
    }

    // ---------- temps (engine.Tracker) ----------
    @Override public long today(String subject, String prt) {
        LocalDate d = LocalDate.now();
        long t = 0;
        for (Session s : sessions) {
            if (!s.day().equals(d) || !s.subject.equals(subject)) continue;
            if (prt != null ? !s.part.equals(prt) : !tree.parts.contains(s.part)) continue;
            t += s.duration;
        }
        Tracker tr = App.get().tracker();
        if (tr.running && subject.equals(tr.subject) && (prt == null || prt.equals(tr.part))) t += tr.elapsed();
        return Math.max(0, t);
    }

    @Override public long todayCategory(String name) {
        for (Tree.Category c : cats()) if (c.name.equals(name)) {
            long t = 0;
            for (String s : c.subjects) t += today(s, null);
            return t;
        }
        return 0;
    }

    @Override public long todayTotal() {
        long t = 0;
        for (Tree.Category c : cats()) t += todayCategory(c.name);
        return t;
    }

    @Override public long current() { return sub != null && part != null ? today(sub, part) : 0; }

    static String hms(long sec) {
        sec = Math.max(0, sec);
        return String.format(Locale.ROOT, "%02d:%02d:%02d", sec / 3600, sec % 3600 / 60, sec % 60);
    }

    /** engine.fmt_short */
    static String fmtShort(long sec) {
        sec = Math.max(0, sec);
        long hh = sec / 3600, m = sec % 3600 / 60;
        return hh > 0 ? hh + "h" + (m < 10 ? "0" : "") + m : m + " min";
    }

    private String time(long s) { return hidden ? HIDDEN : hms(s); }

    // ---------- mise à jour ----------
    private void update() {
        if (tree == null || chronoPage == null) return;
        boolean running = App.get().tracker().running;
        otherLbl.setVisibility(others.isEmpty() ? View.GONE : View.VISIBLE);
        if (!others.isEmpty()) otherLbl.setText("Chrono en cours sur " + TextUtils.join(", ", others));
        for (Map.Entry<String, TextView> e : chips.entrySet()) {
            String[] k = e.getKey().split("\u0000");
            TextView b = e.getValue();
            b.setText(k[1] + "  " + (hidden ? HIDDEN.substring(0, 5) : hms(today(k[0], k[1])).substring(0, 5)));
            boolean active = k[0].equals(sub) && k[1].equals(part);
            int bg = active && running ? ACCENT : active ? ACCENT_BG : 0;
            Object tag = b.getTag();
            if (tag == null || (int) tag != bg) {
                b.setTag(bg);
                b.setBackground(ripple(bg, 6));
                b.setTextColor(active && running ? 0xFF1A1305 : active ? ACCENT_FG : FG);   // texte sombre sur l'or, comme sur PC
            }
        }
        for (Map.Entry<String, Group> e : catGroups.entrySet())
            e.getValue().setDescription(hidden ? null : "Aujourd'hui : " + fmtShort(todayCategory(e.getKey())));
        if (sub != null && part != null) {
            String cat = tree.categoryOf(sem, sub);
            catLbl.setText(cat.toUpperCase(Locale.FRENCH));
            catLbl.setVisibility(View.VISIBLE);
            subjLbl.setText(sub + " · " + part);
            sumVal[0].setText(time(today(sub, null)));
            sumTitle[1].setText("Total " + cat);
            sumVal[1].setText(time(todayCategory(cat)));
        } else {
            catLbl.setText("");
            catLbl.setVisibility(View.GONE);
            subjLbl.setText("Choisis une matière");
            sumVal[0].setText("—");
            sumTitle[1].setText("Total catégorie");
            sumVal[1].setText("—");
        }
        sumVal[2].setText(time(todayTotal()));
        sumTitle[2].setText(todayTotal() >= 7 * 3600 ? "Total du jour ✦" : "Total du jour");
        long cur = current();
        timeLbl.setText(time(cur));
        timeLbl.setTextColor(running ? ACCENT_FG : FG);
        boolean onze = running && !hidden && cur % 3600 / 60 == 11 && cur % 60 == 11;      // xx:11:11
        if (onze) timeLbl.setShadowLayer(dpf(16), 0, 0, 0xE6FFFFFF);
        else if (running) timeLbl.setShadowLayer(dpf(12), 0, 0, 0x73F0CD6E);
        else timeLbl.setShadowLayer(0, 0, 0, 0);
        stateLbl.setText(running ? "● En cours" : "○ En pause");
        stateLbl.setTextColor(running ? SUCCESS : FG);
        ((android.widget.ImageView) playBtn.getChildAt(0)).setImageDrawable(new Sym(running ? "pause" : "play", FG));
        boolean ok = sub != null && part != null;
        playBtn.setEnabled(ok);
        playBtn.setAlpha(ok ? 1f : 0.5f);
        recoveredLbl.setVisibility(recoveredSec >= 60 ? View.VISIBLE : View.GONE);
        recoveredLbl.setText(fmtShort(recoveredSec) + " récupérées d'une session interrompue. Rien ne se perd dans le cosmos.");
        if (stealth != null && stealth.getVisibility() == View.VISIBLE) { /* le terminal se redessine seul */ }
    }

    // ---------- actions (engine.Tracker) ----------
    @Override public void toggle() {
        Tracker tr = App.get().tracker();
        if (tr.running) pause();
        else start();
    }

    private void start() {
        Tracker tr = App.get().tracker();
        if (tr.running || sub == null || part == null) return;
        tr.start(sem, sub, part);
        TimerService.startChrono(this);
        update();
    }

    @Override public void pause() {
        if (!App.get().tracker().running) return;
        TimerService.pauseChrono(this);
        reload(true);
    }

    @Override public void select(String s, String p, boolean autostart) {
        boolean was = App.get().tracker().running;
        if (!(s.equals(sub) && p.equals(part))) {
            pause();
            sub = s;
            part = p;
            save();
        }
        if (autostart || was) start();
        update();
    }

    @Override public void setSemester(String id) {
        if (id.equals(sem)) return;
        pause();
        sem = id;
        sub = part = null;
        save();
        rebuild();
        onPage();
    }

    private void toggleHidden() {
        hidden = !hidden;
        if (stats != null) { stats.setHidden(hidden); journal.setHidden(hidden); classement.setHidden(hidden); }
        update();
    }

    // ---------- dialogues ----------
    private void askSubtract() {
        if (sub == null || part == null) return;
        Spin spin = new Spin(this, 1, 600, 1, 5);
        new Alert(this, "Enlever des minutes", "Retirer du temps à " + sub + " " + part + " (aujourd'hui).")
                .extra(spin.view).response("cancel", "Annuler", 0).response("ok", "Enlever", 2)
                .show(id -> { if (id.equals("ok")) subtract(spin.get()); });
    }

    @Override public void subtract(int minutes) {
        try {
            int n = App.get().tracker().subtract(sem, sub, part, minutes);
            reload(true);
            if (stealth == null || stealth.getVisibility() != View.VISIBLE) toast(n / 60 + " min retirées", null);
        } catch (Exception e) { toast("Échec : " + e.getMessage(), null); }
    }

    private void askAdd() {
        if (sub == null || part == null) { toast("Choisis d'abord une matière", null); return; }
        LinearLayout box = hbox(this);
        box.setGravity(Gravity.CENTER);
        Spin hours = new Spin(this, 0, 12, 1, 0), mins = new Spin(this, 0, 59, 5, 30);
        box.addView(hours.view, new LinearLayout.LayoutParams(0, -2, 1));
        TextView hl = label(this, "h", 15, FG, 400);
        hl.setPadding(dp(6), 0, dp(8), 0);
        box.addView(hl);
        box.addView(mins.view, new LinearLayout.LayoutParams(0, -2, 1));
        TextView ml = label(this, "min", 15, FG, 400);
        ml.setPadding(dp(6), 0, 0, 0);
        box.addView(ml);
        LinearLayout col = vbox(this);
        col.addView(box, lp(-1, -2));
        DropDown dayDd = new DropDown(this, Arrays.asList("Aujourd'hui", "Hier", "Avant-hier"), 0, true, i -> { });
        col.addView(dayDd.view, lp(-1, dp(40), dp(12)));
        new Alert(this, "Ajouter du travail non traqué", "Temps fait sans chrono pour " + sub + " " + part + ".")
                .extra(col).response("cancel", "Annuler", 0).response("ok", "Ajouter", 1)
                .show(id -> { if (id.equals("ok")) addMinutes(hours.get() * 60 + mins.get(), dayDd.selected); });
    }

    @Override public void add(int minutes) { addMinutes(minutes, 0); }

    private void addMinutes(int minutes, int daysAgo) {
        try {
            int n = App.get().tracker().addManual(sem, sub, part, minutes, daysAgo);
            reload(true);
            if (n > 0 && (stealth == null || stealth.getVisibility() != View.VISIBLE)) toast(fmtShort(n) + " ajoutées", null);
        } catch (Exception e) { toast("Échec : " + e.getMessage(), null); }
    }

    private void help() {
        new Alert(this, "Raccourcis",
                "Toucher une matière CM / TD / Annale : la choisir et lancer le chrono\n"
                        + "▶ : start / pause\n− : enlever des minutes\n+ : ajouter du travail non traqué (aujourd'hui, hier, avant-hier)\n"
                        + "Icône terminal : mode discret (faux terminal) ⇄ normal\nMenu : masquer / afficher les temps\n\n"
                        + "Avec un clavier : Entrée start / pause, Espace masquer, $ ou − enlever, + ajouter, F12 mode discret, ² ou Ctrl+Q quitter, Ctrl+R recharger.\n\n"
                        + "Quitter l'app pendant un chrono le laisse tourner en arrière-plan (notification).\n\n"
                        + "✦ La lumière veille sur tes révisions.")
                .response("ok", "OK", 0).show(id -> { });
    }

    private void dataFolder() {
        new Alert(this, "Dossier des données", App.get().dir())
                .response("change", "Changer…", 0).response("ok", "OK", 1)
                .show(id -> { if (id.equals("change")) askFolder(); });
    }

    private void askFolder() {
        EditText e = new EditText(this);
        e.setText(App.get().dir());
        e.setTextColor(FG);
        e.setTypeface(font(400, false));
        new Alert(this, "Dossier des données", null).extra(e).response("cancel", "Annuler", 0).response("ok", "OK", 1).show(id -> {
            if (!id.equals("ok")) return;
            if (App.get().tracker().running) { toast("Arrête le chrono d'abord", null); return; }
            String v = e.getText().toString().trim();
            App.get().prefs().edit().putString("dir", v.isEmpty() ? App.DEFAULT_DIR : v).apply();
            chronoPage = null;
            tree = null;
            lastPrint = Long.MIN_VALUE;
            reload(true);
        });
    }

    /** « Modifier les matières… » : sur PC ça ouvre subjects.json ; ici on écrit les mêmes opérations (subjects-ops). */
    private void editSubjects() {
        if (tree == null) return;
        LinearLayout col = vbox(this);
        List<String> catNames = new ArrayList<>();
        for (Tree.Category c : cats()) catNames.add(c.name);
        LinearLayout list = boxedList(this);
        for (Tree.Category c : cats()) for (String s : c.subjects) {
            Row r = new Row(this, s, c.name);
            r.add(iconButton(this, "trash", 0, FG, 36, true, v -> {
                Map<String, Object> op = new LinkedHashMap<>();
                op.put("op", "remove_subject");
                op.put("semester", sem);
                op.put("subject", s);
                writeOp(op);
                r.view.setVisibility(View.GONE);
            }));
            addRow(list, r.view);
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(list);
        col.addView(sv, new LinearLayout.LayoutParams(-1, Math.min(dp(260), getResources().getDisplayMetrics().heightPixels / 3)));
        DropDown catDd = new DropDown(this, catNames.isEmpty() ? Arrays.asList("Info") : catNames, 0, true, i -> { });
        col.addView(catDd.view, lp(-1, dp(40), dp(14)));
        EditText name = new EditText(this);
        name.setHint("Nouvelle matière");
        name.setHintTextColor(DIM);
        name.setTextColor(FG);
        name.setSingleLine(true);
        name.setTypeface(font(400, false));
        col.addView(name, lp(-1, -2, dp(6)));
        EditText newCat = new EditText(this);
        newCat.setHint("ou nouvelle catégorie");
        newCat.setHintTextColor(DIM);
        newCat.setTextColor(FG);
        newCat.setSingleLine(true);
        newCat.setTypeface(font(400, false));
        col.addView(newCat, lp(-1, -2));
        new Alert(this, "Modifier les matières", "Semestre " + sem + ". Les changements se synchronisent avec le PC.")
                .extra(col).response("close", "Fermer", 0).response("add", "Ajouter", 1).show(id -> {
                    String nc = newCat.getText().toString().trim(), n = name.getText().toString().trim();
                    if (id.equals("add")) {
                        String category = nc.isEmpty() ? catDd.items.get(catDd.selected) : nc;
                        if (!nc.isEmpty()) {
                            Map<String, Object> op = new LinkedHashMap<>();
                            op.put("op", "add_category");
                            op.put("semester", sem);
                            op.put("category", nc);
                            writeOp(op);
                        }
                        if (!n.isEmpty()) {
                            Map<String, Object> op = new LinkedHashMap<>();
                            op.put("op", "add_subject");
                            op.put("semester", sem);
                            op.put("category", category);
                            op.put("subject", n);
                            writeOp(op);
                        }
                    }
                    lastPrint = Long.MIN_VALUE;
                    reload(true);
                });
    }

    private void writeOp(Map<String, Object> op) {
        try { App.get().store().appendOp(op); }
        catch (Exception e) { toast("Échec : " + e.getMessage(), null); }
    }

    // ---------- Journal ----------
    @Override public void deleteSession(Session s, Runnable hideRow) {
        try { App.get().store().delete(s); }
        catch (Exception e) { toast("Échec : " + e.getMessage(), null); return; }
        hideRow.run();
        sessions.remove(s);
        lastPrint = App.get().store().fingerprint();
        update();
        toast("Session supprimée : " + s.subject + " " + s.part, () -> {
            try { App.get().store().restore(s); } catch (Exception ignored) { }
            reload(true);
        });
    }

    // ---------- Toast (Adw.Toast) ----------
    private void toast(String msg, Runnable undo) {
        toastLayer.removeAllViews();
        LinearLayout t = hbox(this);
        t.setBackground(round(TOAST, 999));
        t.setPadding(dp(20), dp(6), dp(6), dp(6));
        t.setElevation(dpf(6));
        t.setMinimumHeight(dp(48));
        TextView m = label(this, msg, 15, FG, 400);
        m.setMaxLines(2);
        t.addView(m, new LinearLayout.LayoutParams(0, -2, 1));
        if (undo != null) {
            TextView b = button(this, "Annuler", 0x00000000, FG, v -> { toastLayer.removeAllViews(); undo.run(); });
            b.setBackground(ripple(0x1AFFFFFF, 999));
            LinearLayout.LayoutParams p = lp(-2, -2);
            p.leftMargin = dp(8);
            t.addView(b, p);
        } else t.setPadding(dp(20), dp(6), dp(20), dp(6));
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        p.bottomMargin = dp(switcher.getVisibility() == View.VISIBLE && stealth == null || stealth != null && stealth.getVisibility() != View.VISIBLE ? 88 : 60);
        p.leftMargin = p.rightMargin = dp(16);
        toastLayer.addView(t, p);
        t.setAlpha(0);
        t.animate().alpha(1).setDuration(150).start();
        h.postDelayed(() -> { if (t.getParent() != null) t.animate().alpha(0).setDuration(150).withEndAction(() -> toastLayer.removeView(t)).start(); },
                undo != null ? 6000 : 3000);
    }

    // ---------- mode discret ----------
    private void showStealth() {
        if (tree == null) return;
        App.get().prefs().edit().putBoolean("stealth", true).apply();
        if (stealth == null) {
            stealth = new StealthView(this, this);
            root.addView(stealth, 1, new FrameLayout.LayoutParams(-1, -1));
        }
        normal.setVisibility(View.GONE);
        stealth.setVisibility(View.VISIBLE);
        getWindow().setStatusBarColor(0xFF2D2D2D);
        getWindow().setNavigationBarColor(Color.BLACK);
        stealth.resetScreen();
        h.postDelayed(() -> { if (stealth.getVisibility() == View.VISIBLE) stealth.showKeyboard(); }, 350);
        TimerService.refresh(this);
    }

    @Override public void switchToNormal() {
        App.get().prefs().edit().putBoolean("stealth", false).apply();
        if (stealth != null) {
            stealth.setVisibility(View.GONE);
            getSystemService(android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(stealth.getWindowToken(), 0);
        }
        normal.setVisibility(View.VISIBLE);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        TimerService.refresh(this);
        reload(true);
    }

    // ---------- Classement (ClassementPage.Host) ----------
    /** Sessions enregistrées + le chrono en cours (pour que le temps compte avant la pause). */
    @Override public List<Session> sessionsForPush() {
        List<Session> out = new ArrayList<>(sessions);
        Tracker tr = App.get().tracker();
        if (tr.running && tr.subject != null) {
            Session s = new Session();
            s.id = "live";
            s.start = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(tr.startWallMs), java.time.ZoneId.systemDefault()).withNano(0);
            s.duration = tr.elapsed();
            s.end = s.start.plusSeconds(s.duration);
            s.subject = tr.subject;
            s.part = tr.part == null ? "" : tr.part;
            s.kind = "work";
            out.add(s);
        }
        return out;
    }

    @Override public long dataPrint() { return App.get().store().fingerprint(); }

    @Override public void toast(String msg) { toast(msg, null); }

    @Override public Tree tree() { return tree; }
    @Override public String sem() { return sem; }
    @Override public String sub() { return sub; }
    @Override public String part() { return part; }
    @Override public boolean running() { return App.get().tracker().running; }

    /** quit_clean : sauvegarde (pause) et quitte. */
    @Override public void quit() {
        pause();
        App.get().prefs().edit().putBoolean("stealth", false).apply();
        finishAndRemoveTask();
    }

    // ---------- clavier (mêmes touches que _on_key) ----------
    /** En mode discret, toutes les touches vont au terminal (avant la vue qui a le focus). */
    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (stealth != null && stealth.getVisibility() == View.VISIBLE && e.getKeyCode() != KeyEvent.KEYCODE_VOLUME_UP
                && e.getKeyCode() != KeyEvent.KEYCODE_VOLUME_DOWN) {
            if (e.getAction() == KeyEvent.ACTION_DOWN) stealth.onKey(e.getKeyCode(), e);
            return true;
        }
        // raccourcis avant les vues (sinon Espace / Entrée « cliquent » la vue qui a le focus)
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getKeyCode() != KeyEvent.KEYCODE_BACK && shortcut(e.getKeyCode(), e)) return true;
        return super.dispatchKeyEvent(e);
    }

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_BACK) {
            if (!page.equals("chrono")) { showPage("chrono"); return true; }
            moveTaskToBack(true);          // le chrono continue, la fenêtre se cache
            return true;
        }
        return super.onKeyDown(code, e);
    }

    private boolean shortcut(int code, KeyEvent e) {
        if (tree == null) return false;
        if (e.isCtrlPressed()) {
            if (code == KeyEvent.KEYCODE_Q) { quit(); return true; }
            if (code == KeyEvent.KEYCODE_R) { lastPrint = Long.MIN_VALUE; reload(true); return true; }
            return false;
        }
        if (getCurrentFocus() instanceof EditText) return false;
        char ch = (char) e.getUnicodeChar();
        if (code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER) toggle();
        else if (code == KeyEvent.KEYCODE_SPACE) toggleHidden();
        else if (ch == '$' || ch == '-' || code == KeyEvent.KEYCODE_NUMPAD_SUBTRACT) askSubtract();
        else if (ch == '+' || code == KeyEvent.KEYCODE_NUMPAD_ADD) askAdd();
        else if (code == KeyEvent.KEYCODE_F12) showStealth();
        else if (ch == '²') quit();
        else return false;
        return true;
    }
}
