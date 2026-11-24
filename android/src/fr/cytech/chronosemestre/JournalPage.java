package fr.cytech.chronosemestre;

import android.content.Context;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import fr.cytech.chronosemestre.data.Session;
import fr.cytech.chronosemestre.data.Tree;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static fr.cytech.chronosemestre.Adw.*;

/** Onglet Journal (journal.py) : toutes les sessions, groupées par jour, filtres, suppression avec « Annuler ». */
final class JournalPage extends LinearLayout {
    static final String[] DAYS = {"lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche"};
    static final int PAGE_DAYS = 30;

    interface Host {
        void deleteSession(Session s, Runnable hideRow);
    }

    private final Host host;
    private final DropDown semDrop, kindDrop;
    private final EditText search;
    private final TextView countLbl;
    private final LinearLayout content;
    private final ScrollView scroll;
    private final View hiddenPage, emptyPage;
    private List<Session> sessions = new ArrayList<>();
    private List<String> semIds = new ArrayList<>();
    private boolean hidden;
    private int shownDays = PAGE_DAYS, n, ndays;

    JournalPage(Context c, Host host) {
        super(c);
        this.host = host;
        setOrientation(VERTICAL);
        LinearLayout bar = vbox(c);
        bar.setPadding(dp(12), dp(12), dp(12), dp(6));
        LinearLayout r1 = hbox(c);
        semDrop = new DropDown(c, new ArrayList<>(Collections.singletonList("Tous les semestres")), 0, true, i -> reset());
        kindDrop = new DropDown(c, Arrays.asList("Tout", "Chrono", "Ajouts manuels", "Retraits"), 0, true, i -> reset());
        r1.addView(semDrop.view, lp(-2, dp(36)));
        LayoutParams kp = lp(-2, dp(36));
        kp.leftMargin = dp(8);
        r1.addView(kindDrop.view, kp);
        r1.addView(new View(c), new LayoutParams(0, 1, 1));
        countLbl = label(c, "", 14, DIM, 400);
        r1.addView(countLbl);
        bar.addView(r1, lp(-1, -2));
        LinearLayout sbox = hbox(c);
        sbox.setBackground(round(BTN, 6));
        sbox.setPadding(dp(10), 0, dp(10), 0);
        ImageView si = icon(c, "search", DIM, 16);
        sbox.addView(si);
        search = new EditText(c);
        search.setHint("Filtrer par matière…");
        search.setHintTextColor(DIM);
        search.setTextColor(FG);
        search.setTextSize(15);
        search.setTypeface(font(400, false));
        search.setBackground(null);
        search.setSingleLine(true);
        search.setPadding(dp(8), dp(8), dp(4), dp(8));
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int d) {}
            public void onTextChanged(CharSequence s, int a, int b, int d) {}
            public void afterTextChanged(Editable e) { reset(); }
        });
        sbox.addView(search, new LayoutParams(0, -2, 1));
        bar.addView(sbox, lp(-1, dp(40), dp(10)));
        addView(bar, lp(-1, -2));

        FrameLayout stack = new FrameLayout(c);
        scroll = new ScrollView(c);
        content = vbox(c);
        content.setPadding(dp(12), dp(6), dp(12), dp(24));
        scroll.addView(content);
        stack.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        hiddenPage = statusPage(c, "view-conceal", "Journal masqué", "Espace pour afficher");
        emptyPage = statusPage(c, "edit-find", "Aucune session", null);
        stack.addView(hiddenPage, new FrameLayout.LayoutParams(-1, -1));
        stack.addView(emptyPage, new FrameLayout.LayoutParams(-1, -1));
        addView(stack, new LayoutParams(-1, 0, 1));
    }

    static String dayTitle(LocalDate d) {
        LocalDate today = LocalDate.now();
        String base = DAYS[d.getDayOfWeek().getValue() - 1] + " " + d.getDayOfMonth() + " " + Charts.MONTHS[d.getMonthValue() - 1] + " " + d.getYear();
        if (d.equals(today)) return "Aujourd'hui — " + base;
        if (d.equals(today.minusDays(1))) return "Hier — " + base;
        return Character.toUpperCase(base.charAt(0)) + base.substring(1);
    }

    void refresh(Tree tree, List<Session> all) {
        sessions = new ArrayList<>(all);
        List<String> ids = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        ids.add(null);
        labels.add("Tous les semestres");
        if (tree != null) for (Tree.Semester s : tree.semesters) { ids.add(s.id); labels.add(s.label == null ? s.id : s.label); }
        if (!ids.equals(semIds)) {
            String cur = semIds.isEmpty() ? null : semIds.get(semDrop.selected);
            semIds = ids;
            semDrop.set(labels, Math.max(0, ids.indexOf(cur)));
        }
        render();
    }

    void setHidden(boolean h) {
        hidden = h;
        render();
    }

    private void reset() {
        shownDays = PAGE_DAYS;
        render();
    }

    private List<Session> filtered() {
        String sem = semIds.isEmpty() ? null : semIds.get(semDrop.selected);
        String kind = new String[]{null, "work", "manual", "adjust"}[kindDrop.selected];
        String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        List<Session> out = new ArrayList<>();
        for (Session s : sessions) {
            if (sem != null && !sem.equals(s.semester)) continue;
            if (kind != null && !kind.equals(s.kind)) continue;
            if (!q.isEmpty() && !s.subject.toLowerCase(Locale.ROOT).contains(q) && !s.category.toLowerCase(Locale.ROOT).contains(q)) continue;
            out.add(s);
        }
        return out;
    }

    private void show(View which) {
        scroll.setVisibility(which == scroll ? VISIBLE : GONE);
        hiddenPage.setVisibility(which == hiddenPage ? VISIBLE : GONE);
        emptyPage.setVisibility(which == emptyPage ? VISIBLE : GONE);
    }

    void render() {
        content.removeAllViews();
        if (hidden) {
            countLbl.setText("");
            show(hiddenPage);
            return;
        }
        List<Session> f = filtered();
        Collections.sort(f, (a, b) -> b.start.compareTo(a.start));
        Map<LocalDate, List<Session>> byDay = new LinkedHashMap<>();
        for (Session s : f) byDay.computeIfAbsent(s.day(), k -> new ArrayList<>()).add(s);
        n = f.size();
        ndays = byDay.size();
        countLbl.setText(n + " sessions · " + ndays + " jours");
        if (byDay.isEmpty()) { show(emptyPage); return; }
        show(scroll);
        int i = 0;
        for (Map.Entry<LocalDate, List<Session>> e : byDay.entrySet()) {
            if (i++ >= shownDays) {
                TextView more = pill(getContext(), "Afficher " + PAGE_DAYS + " jours de plus", BTN, FG, v -> { shownDays += PAGE_DAYS; render(); });
                LayoutParams p = lp(-2, -2, dp(18));
                p.gravity = Gravity.CENTER_HORIZONTAL;
                content.addView(more, p);
                break;
            }
            long total = 0;
            for (Session s : e.getValue()) total += s.duration;
            Group g = new Group(getContext(), dayTitle(e.getKey()), MainActivity.fmtShort(total) + " · " + e.getValue().size() + " sessions");
            for (Session s : e.getValue()) addRow(g.list, row(s));
            content.addView(g.view, lp(-1, -2, content.getChildCount() == 0 ? dp(6) : dp(18)));
        }
    }

    private View row(Session s) {
        String label, icon;
        switch (s.kind) {
            case "manual": label = "Ajout manuel"; icon = "plus"; break;
            case "adjust": label = "Retrait"; icon = "minus"; break;
            case "work": label = "Chrono"; icon = "alarm"; break;
            default: label = s.kind; icon = "alarm";
        }
        String when = s.kind.equals("adjust") ? hm(s.start) : hm(s.start) + " → " + hm(s.end);
        String sub = when + " · " + s.category + " · " + label;
        if ("recovered".equals(s.note)) sub += " (récupérée après crash)";
        if (s.device != null && !s.device.isEmpty() && !s.device.startsWith("pc-") && !s.device.startsWith("legacy")) sub += " · " + s.device;
        Row r = new Row(getContext(), s.subject + " · " + s.part, sub);
        r.subtitle.setSingleLine(false);
        r.prefix(icon(getContext(), icon, FG, 16));
        int ad = Math.abs(s.duration);
        String sign = s.duration < 0 ? "−" : s.kind.equals("manual") ? "+" : "";
        TextView dur = label(getContext(), sign + (ad >= 60 ? MainActivity.fmtShort(ad) : ad + " s"), 15,
                s.duration < 0 ? ERROR : s.kind.equals("manual") ? SUCCESS : FG, 700);
        dur.setFontFeatureSettings("tnum");
        r.add(dur);
        final View[] holder = new View[1];
        View trash = iconButton(getContext(), "trash", 0, FG, 36, true, v -> host.deleteSession(s, () -> {
            holder[0].setVisibility(GONE);   // pas de re-rendu : la liste ne saute pas
            n--;
            countLbl.setText(n + " sessions · " + ndays + " jours");
        }));
        r.add(trash);
        holder[0] = r.view;
        return r.view;
    }

    private static String hm(java.time.LocalDateTime t) { return String.format(Locale.ROOT, "%02d:%02d", t.getHour(), t.getMinute()); }
}
