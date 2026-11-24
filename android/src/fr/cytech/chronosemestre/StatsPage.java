package fr.cytech.chronosemestre;

import android.content.Context;
import android.text.SpannableStringBuilder;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import fr.cytech.chronosemestre.data.Session;
import fr.cytech.chronosemestre.data.Stats;
import fr.cytech.chronosemestre.data.Tree;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static fr.cytech.chronosemestre.Adw.*;
import static fr.cytech.chronosemestre.Charts.DAYS;
import static fr.cytech.chronosemestre.Charts.MONTHS;
import static fr.cytech.chronosemestre.Charts.fmt;

/** Onglet « Stats » (stats.py) : mêmes filtres, KPI, graphiques et textes. */
final class StatsPage extends FrameLayout {
    static final String[] PERIODS = {"Aujourd'hui", "Semaine", "Mois", "Semestre", "Tout"};
    private final LinearLayout hiddenPage;
    private final ScrollView content;
    private final DropDown semDd;
    private final TextView[] toggles = new TextView[5];
    private final View prev, next;
    private final TextView rangeLbl, dailyTitle, heatTitle;
    private final TextView[][] kpis = new TextView[4][];
    private final Charts.VBars daily, hours;
    private final Charts.Heatmap heat;
    private final Charts.HBars cats, subs;
    private List<Session> sessions = new ArrayList<>();
    private List<String> semIds = new ArrayList<>();
    private int period = 1, offset = 0;
    private boolean semSet;

    StatsPage(Context c) {
        super(c);
        hiddenPage = statusPage(c, "view-conceal", "Stats masquées — Espace pour afficher", null);
        addView(hiddenPage, new LayoutParams(-1, -1));
        content = new ScrollView(c);
        addView(content, new LayoutParams(-1, -1));
        LinearLayout col = vbox(c);
        col.setPadding(dp(12), dp(12), dp(12), dp(18));
        content.addView(col);

        // filtres
        semDd = new DropDown(c, new ArrayList<>(), 0, true, i -> { semSet = true; redraw(); });
        LinearLayout row1 = hbox(c);
        row1.addView(semDd.view, lp(-2, dp(36)));
        row1.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1));
        LinearLayout nav = hbox(c);
        nav.setBackground(round(BTN, 6));
        nav.setClipToOutline(true);
        prev = iconButton(c, "prev", 0, FG, 36, false, v -> nav(-1));
        next = iconButton(c, "next", 0, FG, 36, false, v -> nav(1));
        nav.addView(prev);
        View sepv = new View(c);
        sepv.setBackgroundColor(BG);
        nav.addView(sepv, lp(dp(1), dp(36)));
        nav.addView(next);
        row1.addView(nav);
        col.addView(row1, lp(-1, -2));

        LinearLayout seg = hbox(c);
        seg.setBackground(round(BTN, 6));
        seg.setClipToOutline(true);
        for (int i = 0; i < 5; i++) {
            final int k = i;
            TextView t = label(c, PERIODS[i], 13, FG, 700);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine(true);
            t.setOnClickListener(v -> { period = k; offset = 0; redraw(); });
            toggles[i] = t;
            if (i > 0) {
                View s = new View(c);
                s.setBackgroundColor(BG);
                seg.addView(s, lp(dp(1), -1));
            }
            seg.addView(t, new LinearLayout.LayoutParams(0, dp(36), PERIODS[i].length() + 4));
        }
        col.addView(seg, lp(-1, dp(36), dp(10)));
        rangeLbl = label(c, "", 15, DIM, 400);
        col.addView(rangeLbl, lp(-1, -2, dp(14)));

        // KPI : grille 2×2 (4 en ligne sur PC)
        String[][] titles = {{"total", "Total"}, {"avg", "Moyenne / jour actif"}, {"streak", "Série en cours"}, {"best", "Meilleur jour"}};
        LinearLayout kr = null;
        for (int i = 0; i < 4; i++) {
            if (i % 2 == 0) {
                kr = hbox(c);
                kr.setGravity(Gravity.TOP);
                col.addView(kr, lp(-1, -2, dp(i == 0 ? 14 : 10)));
            }
            LinearLayout card = vbox(c);
            card.setBackground(round(CARD, 12));
            card.setPadding(dp(12), dp(10), dp(12), dp(10));
            TextView v = label(c, "", 22, FG, 800);
            TextView s = label(c, titles[i][1], 12, DIM, 400);
            TextView sub = label(c, " ", 12, DIM, 400);
            card.addView(v);
            card.addView(s, lp(-2, -2, dp(6)));
            card.addView(sub, lp(-2, -2, dp(3)));
            kpis[i] = new TextView[]{v, sub};
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1);
            if (i % 2 == 1) p.leftMargin = dp(10);
            kr.addView(card, p);
        }

        dailyTitle = heading(c, "");
        daily = new Charts.VBars(c, 180);
        hours = new Charts.VBars(c, 150);
        heat = new Charts.Heatmap(c);
        heatTitle = heading(c, "");
        cats = new Charts.HBars(c);
        subs = new Charts.HBars(c);
        col.addView(dailyTitle, lp(-1, -2, dp(18)));
        col.addView(card(daily), lp(-1, -2, dp(10)));
        col.addView(heading(c, "Profil horaire (0–23 h)"), lp(-1, -2, dp(18)));
        col.addView(card(hours), lp(-1, -2, dp(10)));
        col.addView(heatTitle, lp(-1, -2, dp(18)));
        col.addView(card(heat), lp(-1, -2, dp(10)));
        col.addView(heading(c, "Par catégorie"), lp(-1, -2, dp(18)));
        col.addView(card(cats), lp(-1, -2, dp(10)));
        LinearLayout subHead = hbox(c);
        subHead.addView(heading(c, "Par matière"));
        SpannableStringBuilder sb = new SpannableStringBuilder();
        legend(sb, BLUE, "CM");
        legend(sb, ORANGE, "TD");
        legend(sb, PURPLE, "Annale");
        TextView leg = label(c, "", 13, FG, 400);
        leg.setText(sb);
        LinearLayout.LayoutParams lpp = lp(-2, -2);
        lpp.leftMargin = dp(12);
        subHead.addView(leg, lpp);
        col.addView(subHead, lp(-1, -2, dp(18)));
        col.addView(card(subs), lp(-1, -2, dp(10)));
    }

    private static void legend(SpannableStringBuilder sb, int color, String name) {
        int a = sb.length();
        sb.append("■");
        sb.setSpan(new ForegroundColorSpan(color), a, a + 1, 0);
        sb.append(" ").append(name).append("   ");
    }

    private View card(View child) {
        FrameLayout f = new FrameLayout(getContext());
        f.setBackground(round(CARD, 12));
        f.setPadding(dp(8), dp(10), dp(12), dp(10));
        f.addView(child, new LayoutParams(-1, -2));
        return f;
    }

    void setHidden(boolean h) {
        hiddenPage.setVisibility(h ? VISIBLE : GONE);
        content.setVisibility(h ? GONE : VISIBLE);
    }

    void refresh(Tree tree, List<Session> all, String curSem) {
        sessions = all;
        List<String> labels = new ArrayList<>();
        String keep = sel();
        semIds = new ArrayList<>();
        semIds.add(null);
        labels.add("Tous");
        if (tree != null) for (Tree.Semester s : tree.semesters) { semIds.add(s.id); labels.add(s.label == null ? s.id : s.label); }
        String want = semSet && semIds.contains(keep) ? keep : curSem;
        semDd.set(labels, Math.max(0, semIds.indexOf(want)));
        redraw();
    }

    private String sel() { return semDd.selected >= 0 && semDd.selected < semIds.size() ? semIds.get(semDd.selected) : null; }

    private void nav(int dlt) {
        if (offset + dlt <= 0) offset += dlt;
        redraw();
    }

    private static String dm(LocalDate a) { return a.getDayOfMonth() + " " + MONTHS[a.getMonthValue() - 1]; }

    void redraw() {
        for (int i = 0; i < 5; i++) {
            toggles[i].setBackgroundColor(i == period ? BTN_ON : 0);
        }
        LocalDate today = LocalDate.now();
        String sem = sel();
        List<Session> sess = new ArrayList<>();
        for (Session s : sessions) if (sem == null || sem.equals(s.semester)) sess.add(s);
        LocalDate a, b;
        LocalDate minD = today, maxD = today;
        for (Session s : sess) { if (s.day().isBefore(minD)) minD = s.day(); if (s.day().isAfter(maxD)) maxD = s.day(); }
        if (period == 0) { a = today; b = today; }
        else if (period == 1) { a = Stats.monday(today).plusWeeks(offset); b = a.plusDays(6); }
        else if (period == 2) { a = today.withDayOfMonth(1).plusMonths(offset); b = a.withDayOfMonth(a.lengthOfMonth()); }
        else if (!sess.isEmpty()) { a = minD; b = maxD; }
        else { a = today; b = today; }
        boolean navok = period == 1 || period == 2;
        prev.setEnabled(navok);
        prev.setAlpha(navok ? 1 : 0.35f);
        next.setEnabled(navok && offset < 0);
        next.setAlpha(navok && offset < 0 ? 1 : 0.35f);
        rangeLbl.setText(a.equals(b) ? dm(a) + " " + a.getYear() : dm(a) + " → " + dm(b) + " " + b.getYear());

        Map<LocalDate, Long> daytot = new HashMap<>();
        for (Session s : sess) daytot.merge(s.day(), (long) s.duration, Long::sum);
        List<Session> per = new ArrayList<>();
        for (Session s : sess) if (!s.day().isBefore(a) && !s.day().isAfter(b)) per.add(s);
        long total = 0;
        for (Session s : per) total += s.duration;
        int active = 0;
        LocalDate bestD = null;
        long bestV = 0;
        for (Map.Entry<LocalDate, Long> e : new TreeMap<>(daytot).entrySet()) {
            if (e.getKey().isBefore(a) || e.getKey().isAfter(b)) continue;
            if (e.getValue() > 0) active++;
            if (bestD == null || e.getValue() > bestV) { bestD = e.getKey(); bestV = e.getValue(); }
        }
        double avg = active > 0 ? total / (double) active : 0;
        int streak = 0;
        LocalDate dd = daytot.getOrDefault(today, 0L) > 0 ? today : today.minusDays(1);
        while (daytot.getOrDefault(dd, 0L) > 0) { streak++; dd = dd.minusDays(1); }
        kpis[0][0].setText(fmt(total, false));
        kpis[0][1].setText(active + " jour(s) actif(s)");
        kpis[1][0].setText(fmt(avg, false));
        kpis[1][1].setText(" ");
        kpis[2][0].setText(streak + " j");
        kpis[2][1].setText("jours consécutifs");
        if (bestD != null && bestV > 0) { kpis[3][0].setText(fmt(bestV, false)); kpis[3][1].setText(dm(bestD)); }
        else { kpis[3][0].setText("—"); kpis[3][1].setText(" "); }

        daily(a, b, daytot);
        hours(per);
        heat(daytot, a);
        splits(per);
    }

    private void daily(LocalDate a, LocalDate b, Map<LocalDate, Long> daytot) {
        if (period == 0) a = b.minusDays(6);
        List<Charts.Bar> bars = new ArrayList<>();
        long span = ChronoUnit.DAYS.between(a, b) + 1;
        String title;
        if (span > 60) {
            title = "Heures par semaine";
            for (LocalDate w = Stats.monday(a); !w.isAfter(b); w = w.plusDays(7)) {
                long v = 0;
                for (int i = 0; i < 7; i++) v += daytot.getOrDefault(w.plusDays(i), 0L);
                bars.add(new Charts.Bar(String.format("%02d/%02d", w.getDayOfMonth(), w.getMonthValue()), Charts.one(v, BLUE),
                        "Semaine du " + dm(w) + " : " + fmt(v, false)));
            }
            daily.labelEvery = Math.max(1, bars.size() / 6);
        } else {
            title = "Heures par jour";
            for (int i = 0; i < span; i++) {
                LocalDate d = a.plusDays(i);
                long v = daytot.getOrDefault(d, 0L);
                String wd = DAYS[d.getDayOfWeek().getValue() - 1];
                String lab = span > 8 ? String.valueOf(d.getDayOfMonth()) : wd + " " + d.getDayOfMonth();
                bars.add(new Charts.Bar(lab, Charts.one(v, BLUE), wd + " " + dm(d) + " : " + fmt(v, false)));
            }
            daily.labelEvery = span <= 8 ? 1 : span <= 16 ? 2 : 4;   // écran étroit : moins d'étiquettes
        }
        dailyTitle.setText(title);
        daily.valueLabels = bars.size() <= 8;
        daily.bars = bars;
        daily.invalidate();
    }

    private void hours(List<Session> per) {
        double[] bins = new double[24];
        for (Session s : per) {
            if (s.duration <= 0 || !s.end.isAfter(s.start)) continue;
            LocalDateTime cur = s.start;
            while (cur.isBefore(s.end)) {
                LocalDateTime nx = cur.truncatedTo(ChronoUnit.HOURS).plusHours(1);
                LocalDateTime e = nx.isBefore(s.end) ? nx : s.end;
                bins[cur.getHour()] += ChronoUnit.SECONDS.between(cur, e);
                cur = e;
            }
        }
        List<Charts.Bar> bars = new ArrayList<>();
        for (int h = 0; h < 24; h++) bars.add(new Charts.Bar(String.valueOf(h), Charts.one(bins[h], BLUE), h + "h–" + (h + 1) + "h : " + fmt(bins[h], false)));
        hours.bars = bars;
        hours.labelEvery = 3;
        hours.invalidate();
    }

    private void heat(Map<LocalDate, Long> daytot, LocalDate a) {
        LocalDate anchor = period == 2 ? a : period == 1 ? a.plusDays(3) : LocalDate.now();
        heat.month = anchor.withDayOfMonth(1);
        heat.tot = daytot;
        heatTitle.setText("Calendrier — " + MONTHS[anchor.getMonthValue() - 1] + " " + anchor.getYear());
        heat.invalidate();
    }

    private void splits(List<Session> per) {
        Map<String, Long> cat = new HashMap<>();
        Map<String, Map<String, Long>> sub = new LinkedHashMap<>();
        for (Session s : per) {
            cat.merge(s.category == null || s.category.isEmpty() ? "Autres" : s.category, (long) s.duration, Long::sum);
            sub.computeIfAbsent(s.subject, k -> new LinkedHashMap<>()).merge(s.part, (long) s.duration, Long::sum);
        }
        List<Map.Entry<String, Long>> ce = new ArrayList<>(cat.entrySet());
        Collections.sort(ce, (x, y) -> Long.compare(y.getValue(), x.getValue()));
        List<Charts.HRow> rows = new ArrayList<>();
        for (Map.Entry<String, Long> e : ce) {
            if (e.getValue() <= 0) continue;
            int col = e.getKey().equals("Info") ? BLUE : e.getKey().equals("Math") ? GREEN : e.getKey().equals("Autres") ? PURPLE : 0xFF80808C;
            rows.add(new Charts.HRow(e.getKey(), Charts.one(e.getValue(), col), e.getKey() + " : " + fmt(e.getValue(), false)));
        }
        cats.setRows(rows);
        List<Map.Entry<String, Map<String, Long>>> se = new ArrayList<>(sub.entrySet());
        Collections.sort(se, (x, y) -> Long.compare(sum(y.getValue()), sum(x.getValue())));
        rows = new ArrayList<>();
        for (Map.Entry<String, Map<String, Long>> e : se) {
            Map<String, Long> parts = e.getValue();
            long tot = sum(parts);
            if (tot <= 0) continue;
            List<Charts.Seg> segs = new ArrayList<>();
            segs.add(new Charts.Seg(Math.max(0, parts.getOrDefault("CM", 0L)), BLUE));
            segs.add(new Charts.Seg(Math.max(0, parts.getOrDefault("TD", 0L)), ORANGE));
            segs.add(new Charts.Seg(Math.max(0, parts.getOrDefault("Annale", 0L)), PURPLE));
            StringBuilder tip = new StringBuilder(e.getKey() + " : " + fmt(tot, false) + " (");
            boolean first = true;
            for (Map.Entry<String, Long> p : parts.entrySet()) {
                if (!p.getKey().equals("CM") && !p.getKey().equals("TD") && !p.getKey().equals("Annale"))
                    segs.add(new Charts.Seg(Math.max(0, p.getValue()), 0xFF80808C));
                tip.append(first ? "" : ", ").append(p.getKey()).append(" ").append(fmt(p.getValue(), false));
                first = false;
            }
            rows.add(new Charts.HRow(e.getKey(), segs, tip.append(")").toString()));
        }
        subs.setRows(rows);
    }

    private static long sum(Map<String, Long> m) {
        long t = 0;
        for (long v : m.values()) t += v;
        return t;
    }
}
