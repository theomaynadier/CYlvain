package fr.cytech.chronosemestre;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class MainActivity extends Activity {
    private static final int GREEN = 0xFF2E7D32, RED = 0xFFC62828;
    private final Handler h = new Handler(Looper.getMainLooper());
    private LinearLayout root;
    private ScrollView scroll;

    // données
    private Tree tree;
    private List<Session> sessions = new ArrayList<>();
    private Map<String, Map<String, Object>> others = new java.util.LinkedHashMap<>();
    private long lastPrint = Long.MIN_VALUE;

    // vue principale
    private TextView banner, timer, todayLine, totalsLine;
    private Spinner spSem, spSub, spPart;
    private Button toggle;
    private LinearLayout totalsBox, historyBox;
    private boolean building;
    private List<String> subItems = new ArrayList<>(); // sujets (sans catégorie), alignés sur spSub
    private String mode = "";

    private final Runnable second = new Runnable() {
        @Override public void run() {
            updateLive();
            h.postDelayed(this, 1000);
        }
    };
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            reloadIfChanged(false);
            h.postDelayed(this, 15_000);
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        scroll = new ScrollView(this);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = dp(16);
        root.setPadding(p, p, p, p);
        scroll.addView(root);
        setContentView(scroll);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        reloadIfChanged(true);
        h.postDelayed(second, 1000);
        h.postDelayed(poll, 15_000);
    }

    @Override protected void onPause() {
        super.onPause();
        h.removeCallbacks(second);
        h.removeCallbacks(poll);
    }

    @Override public boolean onCreateOptionsMenu(Menu m) {
        m.add(0, 1, 0, "Dossier de données…");
        m.add(0, 2, 0, "Ajouter une matière…");
        return true;
    }

    @Override public boolean onOptionsItemSelected(MenuItem it) {
        if (it.getItemId() == 1) { askFolder(); return true; }
        if (it.getItemId() == 2) { addSubjectDialog(); return true; }
        return super.onOptionsItemSelected(it);
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private TextView text(String s, int sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        if (bold) t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        return t;
    }

    private Button button(String s, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setOnClickListener(l);
        return b;
    }

    // ---------- gating ----------
    private boolean hasAccess() {
        return Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager();
    }

    private void reloadIfChanged(boolean force) {
        if (!hasAccess()) { showPermission(); return; }
        App app = App.get();
        Tracker tr;
        try { tr = app.tracker(); } catch (RuntimeException e) { showMessage("Dossier inaccessible : " + e.getMessage()); return; }
        Store st = tr.store();
        long fp = st.fingerprint();
        if (!force && fp == lastPrint && !mode.isEmpty()) return;
        lastPrint = fp;
        if (!st.hasSubjects()) { showNoSubjects(st); return; }
        tree = st.loadTree();
        sessions = st.loadSessions();
        others = st.otherStates();
        if (!mode.equals("main")) buildMain();
        refreshMain();
    }

    private void showMessage(String msg) {
        mode = "msg";
        root.removeAllViews();
        root.addView(text(msg, 16, false));
    }

    private void showPermission() {
        if (mode.equals("perm")) return;
        mode = "perm";
        root.removeAllViews();
        root.addView(text("Accès aux fichiers requis", 22, true));
        TextView t = text("\nChrono Semestre lit et écrit le dossier synchronisé par Syncthing-Fork ("
                + App.DEFAULT_DIR + "). Android impose pour cela l'autorisation « Accès à tous les fichiers ».\n", 16, false);
        root.addView(t);
        root.addView(button("Ouvrir les réglages", v -> {
            Intent i = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + getPackageName()));
            try { startActivity(i); } catch (RuntimeException e) { startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)); }
        }));
    }

    private void showNoSubjects(Store st) {
        mode = "nosubjects";
        root.removeAllViews();
        root.addView(text("En attente de la synchronisation", 22, true));
        root.addView(text("\nsubjects.json n'existe pas encore dans " + st.root + ".\nLaisse Syncthing terminer sa première synchro avec le PC (l'écran se met à jour tout seul).\n\n"
                + "Si tu n'as pas de PC, tu peux créer la liste de matières par défaut maintenant. Attention : si le PC en a une autre, cela créerait deux versions.\n", 16, false));
        root.addView(button("Créer quand même", v -> {
            try { st.createDefaultSubjects(); lastPrint = Long.MIN_VALUE; reloadIfChanged(true); }
            catch (Exception e) { Toast.makeText(this, "Échec : " + e.getMessage(), Toast.LENGTH_LONG).show(); }
        }));
    }

    // ---------- vue principale ----------
    private void buildMain() {
        mode = "main";
        root.removeAllViews();
        banner = text("", 15, true);
        banner.setTextColor(Color.BLACK);
        banner.setBackgroundColor(0xFFFFB74D);
        banner.setPadding(dp(12), dp(10), dp(12), dp(10));
        banner.setVisibility(View.GONE);
        root.addView(banner);

        spSem = new Spinner(this);
        spSub = new Spinner(this);
        spPart = new Spinner(this);
        root.addView(spSem);
        root.addView(spSub);
        root.addView(spPart);
        AdapterView.OnItemSelectedListener l = new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (building) return;
                if (p == spSem) { fillSubjects(); }
                saveLast();
                updateLive();
            }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        };
        spSem.setOnItemSelectedListener(l);
        spSub.setOnItemSelectedListener(l);
        spPart.setOnItemSelectedListener(l);

        timer = text("00:00:00", 48, true);
        timer.setGravity(Gravity.CENTER);
        timer.setPadding(0, dp(16), 0, 0);
        root.addView(timer);
        todayLine = text("", 14, false);
        todayLine.setGravity(Gravity.CENTER);
        root.addView(todayLine);

        toggle = new Button(this);
        toggle.setTextSize(28);
        toggle.setTextColor(Color.WHITE);
        toggle.setOnClickListener(v -> onToggle());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(110));
        lp.topMargin = dp(8);
        root.addView(toggle, lp);

        totalsLine = text("", 18, true);
        totalsLine.setPadding(0, dp(20), 0, dp(4));
        root.addView(totalsLine);
        totalsBox = new LinearLayout(this);
        totalsBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(totalsBox);

        TextView hist = text("Historique du jour", 18, true);
        hist.setPadding(0, dp(20), 0, dp(4));
        root.addView(hist);
        historyBox = new LinearLayout(this);
        historyBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(historyBox);
        root.addView(button("Ajouter une matière", v -> addSubjectDialog()));
    }

    private String selSem() { Object o = spSem.getSelectedItem(); return o == null ? null : o.toString(); }
    private String selPart() { Object o = spPart.getSelectedItem(); return o == null ? null : o.toString(); }
    private String selSub() {
        int i = spSub.getSelectedItemPosition();
        return i >= 0 && i < subItems.size() ? subItems.get(i) : null;
    }

    private void setItems(Spinner sp, List<String> items, String keep) {
        ArrayAdapter<String> cur = sp.getAdapter() instanceof ArrayAdapter ? (ArrayAdapter<String>) sp.getAdapter() : null;
        boolean same = cur != null && cur.getCount() == items.size();
        for (int i = 0; same && i < items.size(); i++) same = items.get(i).equals(cur.getItem(i));
        if (!same) {
            ArrayAdapter<String> a = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, items);
            a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            sp.setAdapter(a);
        }
        if (keep != null) { int i = items.indexOf(keep); if (i >= 0) sp.setSelection(i); }
    }

    private void fillSubjects() {
        Tree.Semester sem = tree.semester(selSem());
        List<String> labels = new ArrayList<>();
        List<String> subs = new ArrayList<>();
        if (sem != null) for (Tree.Category c : sem.categories) for (String s : c.subjects) {
            labels.add(c.name + " · " + s);
            subs.add(s);
        }
        String keep = selSub();
        subItems = subs;
        setItems(spSub, labels, null);
        int i = subs.indexOf(keep);
        if (i >= 0) spSub.setSelection(i);
    }

    private void refreshMain() {
        Tracker tr = App.get().tracker();
        building = true;
        try {
            List<String> sems = new ArrayList<>();
            for (Tree.Semester s : tree.semesters) sems.add(s.id);
            String keepSem = tr.running ? tr.semester : selSem();
            if (keepSem == null) keepSem = App.get().prefs().getString("sem", sems.isEmpty() ? null : sems.get(sems.size() - 1));
            setItems(spSem, sems, keepSem);
            String keepSub = tr.running ? tr.subject : (selSub() != null ? selSub() : App.get().prefs().getString("sub", null));
            subItems = new ArrayList<>();
            fillSubjects();
            if (keepSub != null) { int i = subItems.indexOf(keepSub); if (i >= 0) spSub.setSelection(i); }
            String keepPart = tr.running ? tr.part : (selPart() != null ? selPart() : App.get().prefs().getString("part", null));
            setItems(spPart, tree.parts, keepPart);
        } finally { building = false; }
        updateLive();
        buildHistory();
    }

    private void saveLast() {
        if (selSem() == null) return;
        App.get().prefs().edit().putString("sem", selSem()).putString("sub", selSub() == null ? "" : selSub())
                .putString("part", selPart() == null ? "" : selPart()).apply();
    }

    private void onToggle() {
        Tracker tr = App.get().tracker();
        if (tr.running) {
            TimerService.pauseChrono(this);
            lastPrint = Long.MIN_VALUE;
            reloadIfChanged(true);
            return;
        }
        if (selSem() == null || selSub() == null || selPart() == null) return;
        tr.start(selSem(), selSub(), selPart());
        TimerService.startChrono(this);
        updateLive();
    }

    private static String hms(long s) {
        s = Math.max(0, s);
        return String.format("%02d:%02d:%02d", s / 3600, s % 3600 / 60, s % 60);
    }

    /** Même format que stats.fmt : 1h05 ; moins d'une heure : « 12 min ». */
    private static String hm(long s) {
        long m = Math.round(Math.abs(s) / 60.0);
        String sign = s < 0 ? "-" : "";
        return m < 60 ? sign + m + " min" : sign + (m / 60) + "h" + String.format("%02d", m % 60);
    }

    private void updateLive() {
        if (!mode.equals("main")) return;
        Tracker tr = App.get().tracker();
        int run = tr.elapsed();
        boolean r = tr.running;
        spSem.setEnabled(!r); spSub.setEnabled(!r); spPart.setEnabled(!r);
        toggle.setText(r ? "Pause" : "Start");
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(16));
        g.setColor(r ? RED : GREEN);
        toggle.setBackground(g);
        timer.setText(hms(run));

        String sem = selSem(), sub = selSub(), part = selPart();
        LocalDate today = LocalDate.now();
        if (sem != null && sub != null && part != null) {
            long t = Stats.day(sessions, today, sem, sub, part) + (r && sub.equals(tr.subject) && part.equals(tr.part) && sem.equals(tr.semester) ? run : 0);
            todayLine.setText("Aujourd'hui sur " + sub + " " + part + " : " + hm(t));
        } else todayLine.setText("");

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
        banner.setVisibility(msg == null ? View.GONE : View.VISIBLE);
        if (msg != null) banner.setText(msg);

        // totaux
        String ss = tr.running ? tr.semester : sem;
        long inRun = r && ss != null && ss.equals(sem) ? run : 0;
        long day = Stats.day(sessions, today, sem, null, null) + inRun;
        long week = Stats.week(sessions, today, sem) + inRun;
        totalsLine.setText("Jour " + hm(day) + "   ·   Semaine " + hm(week));
        totalsBox.removeAllViews();
        Tree.Semester ts = tree.semester(sem);
        if (ts != null) for (Tree.Category c : ts.categories) for (String s : c.subjects) {
            long t = Stats.day(sessions, today, sem, s, null) + (inRun > 0 && s.equals(tr.subject) ? run : 0);
            if (t == 0) continue;
            LinearLayout row = new LinearLayout(this);
            TextView a = text(s + "  (" + c.name + ")", 15, false);
            TextView b = text(hm(t), 15, true);
            row.addView(a, new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(b);
            totalsBox.addView(row);
        }
    }

    private void buildHistory() {
        historyBox.removeAllViews();
        LocalDate today = LocalDate.now();
        List<Session> day = new ArrayList<>();
        for (Session s : sessions) if (s.day().equals(today)) day.add(s);
        java.util.Collections.reverse(day);
        if (day.isEmpty()) historyBox.addView(text("Rien aujourd'hui.", 14, false));
        for (Session s : day) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            String kind = s.kind.equals("work") ? "" : " [" + s.kind + "]";
            String t = String.format("%02d:%02d  %s %s  %s%s", s.start.getHour(), s.start.getMinute(), s.subject, s.part, hm(s.duration), kind);
            row.addView(text(t, 15, false), new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(button("Suppr.", v -> new AlertDialog.Builder(this)
                    .setMessage("Supprimer cette session ?\n" + t)
                    .setNegativeButton("Non", null)
                    .setPositiveButton("Supprimer", (d, w) -> {
                        try { App.get().store().delete(s); lastPrint = Long.MIN_VALUE; reloadIfChanged(true); }
                        catch (Exception e) { Toast.makeText(this, "Échec : " + e.getMessage(), Toast.LENGTH_LONG).show(); }
                    }).show()));
            historyBox.addView(row);
        }
    }

    // ---------- dialogues ----------
    private void addSubjectDialog() {
        if (tree == null || !mode.equals("main")) return;
        final Tree.Semester sem = tree.semester(selSem());
        if (sem == null) return;
        final List<String> cats = new ArrayList<>();
        for (Tree.Category c : sem.categories) cats.add(c.name);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        final Spinner sp = new Spinner(this);
        sp.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, cats));
        final EditText name = new EditText(this);
        name.setHint("Nom de la matière");
        name.setSingleLine(true);
        box.addView(text("Semestre " + sem.id + " — catégorie", 14, false));
        box.addView(sp);
        box.addView(name);
        new AlertDialog.Builder(this).setTitle("Ajouter une matière").setView(box)
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Ajouter", (d, w) -> {
                    String n = name.getText().toString().trim();
                    Object c = sp.getSelectedItem();
                    if (n.isEmpty() || c == null) return;
                    Map<String, Object> op = new java.util.LinkedHashMap<>();
                    op.put("op", "add_subject");
                    op.put("semester", sem.id);
                    op.put("category", c.toString());
                    op.put("subject", n);
                    try { App.get().store().appendOp(op); lastPrint = Long.MIN_VALUE; reloadIfChanged(true); }
                    catch (Exception e) { Toast.makeText(this, "Échec : " + e.getMessage(), Toast.LENGTH_LONG).show(); }
                }).show();
    }

    private void askFolder() {
        final EditText e = new EditText(this);
        e.setText(App.get().dir());
        new AlertDialog.Builder(this).setTitle("Dossier de données").setView(e)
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
