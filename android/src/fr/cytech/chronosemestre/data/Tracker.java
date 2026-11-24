package fr.cytech.chronosemestre.data;

import java.io.IOException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Chrono (même logique que engine.Tracker) : état écrit dans state/<device>.json, session ajoutée à l'arrêt. */
public final class Tracker {
    public interface Clock { long monoMs(); }

    private final Store store;
    private final Clock clock;
    public volatile boolean running;
    public volatile String semester, subject, part;
    public volatile long startWallMs;
    private LocalDateTime startDt;
    private long monoStart;

    public Tracker(Store store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    public Store store() { return store; }

    /** Si l'app a été tuée pendant un chrono : enregistre jusqu'au dernier checkpoint (cf. Tracker._recover). */
    public int recover() {
        Map<String, Object> st = store.readMyState();
        if (st == null || !Boolean.TRUE.equals(st.get("running"))) return 0;
        try {
            LocalDateTime start = Session.parseDate(String.valueOf(st.get("start_iso")));
            Object el = st.get("elapsed");
            int sec = el instanceof Number ? ((Number) el).intValue() : 0;
            if (sec > 0) {
                String sem = String.valueOf(st.get("semester"));
                String sub = String.valueOf(st.get("subject"));
                Tree t = store.loadTree();
                String cat = t == null ? "Unknown" : t.categoryOf(sem, sub);
                String prt = String.valueOf(st.get("part"));
                LocalDateTime end = start.plusSeconds(sec);
                if (end.toLocalDate().isAfter(start.toLocalDate())) { // a franchi minuit : coupe comme rollover()
                    LocalDateTime cut = start.toLocalDate().atTime(23, 59, 59);
                    int d1 = (int) Math.max(0, Math.min(sec, Duration.between(start, cut).getSeconds()));
                    if (d1 > 0) store.appendSession(start, cut, d1, sem, cat, sub, prt, "work", "recovered");
                    LocalDateTime mid = end.toLocalDate().atStartOfDay();
                    int d2 = (int) Math.max(0, Duration.between(mid, end).getSeconds());
                    if (d2 > 0) store.appendSession(mid, end, d2, sem, cat, sub, prt, "work", "recovered");
                } else {
                    store.appendSession(start, end, sec, sem, cat, sub, prt, "work", "recovered");
                }
            }
            Map<String, Object> off = new LinkedHashMap<>();
            off.put("running", Boolean.FALSE);
            store.writeState(off);
            return sec;
        } catch (Exception e) { return 0; }
    }

    public synchronized void start(String sem, String sub, String prt) {
        if (running) return;
        semester = sem; subject = sub; part = prt;
        running = true;
        monoStart = clock.monoMs();
        startWallMs = System.currentTimeMillis();
        startDt = LocalDateTime.now().withNano(0);
        checkpoint();
    }

    public int elapsed() { return running ? (int) ((clock.monoMs() - monoStart) / 1000) : 0; }

    /** Retourne la session enregistrée (ou null). */
    public synchronized Session stop() {
        if (!running) return null;
        rollover();
        int dur = elapsed();
        running = false;
        Session s = null;
        try {
            if (dur > 0) {
                Tree t = store.loadTree();
                String cat = t == null ? "Unknown" : t.categoryOf(semester, subject);
                s = store.appendSession(startDt, LocalDateTime.now().withNano(0), dur, semester, cat, subject, part, "work", "");
            }
        } catch (IOException e) { /* remonté par l'état ci-dessous */ }
        publish();
        startDt = null;
        return s;
    }

    public synchronized void checkpoint() {
        if (!running) return;
        rollover();
        publish();
    }

    /** Si le jour a changé : enregistre jusqu'à 23:59:59 et repart de 00:00:00 (cf. engine.Tracker.tick). */
    synchronized void rollover() {
        if (!running || startDt == null) return;
        LocalDateTime now = LocalDateTime.now();
        if (!now.toLocalDate().isAfter(startDt.toLocalDate())) return;
        LocalDateTime cut = startDt.toLocalDate().atTime(23, 59, 59);
        int total = elapsed();
        int d1 = (int) Math.max(0, Math.min(total, Duration.between(startDt, cut).getSeconds()));
        try {
            if (d1 > 0) {
                Tree t = store.loadTree();
                String cat = t == null ? "Unknown" : t.categoryOf(semester, subject);
                store.appendSession(startDt, cut, d1, semester, cat, subject, part, "work", "");
            }
        } catch (IOException e) { /* on repart quand même */ }
        LocalDateTime mid = now.toLocalDate().atStartOfDay();
        long sinceMid = Math.max(0, Duration.between(mid, now).toMillis());
        startDt = mid;
        monoStart = clock.monoMs() - sinceMid;
        startWallMs = mid.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    private void publish() {
        Map<String, Object> st = new LinkedHashMap<>();
        st.put("running", running);
        st.put("semester", semester);
        st.put("subject", subject);
        st.put("part", part);
        long todaySub = 0, todayTot = 0;
        try {
            Tree t = store.loadTree();
            st.put("category", t == null || subject == null ? "" : t.categoryOf(semester, subject));
            List<Session> all = store.loadSessions();
            LocalDate d = LocalDate.now();
            int run = elapsed();
            todaySub = Stats.day(all, d, semester, subject, part) + run;
            todayTot = Stats.day(all, d, semester, null, null) + run;
        } catch (RuntimeException e) { st.put("category", ""); }
        st.put("today_subject", todaySub);
        st.put("today_total", todayTot);
        st.put("checkpoint_iso", Session.fmt(LocalDateTime.now()));
        if (running && startDt != null) {
            st.put("start_iso", Session.fmt(startDt));
            st.put("elapsed", elapsed());
        }
        try { store.writeState(st); } catch (IOException e) { /* réessai au prochain checkpoint */ }
    }

    /** Temps du jour pour (sem, sub, prt), chrono en cours compris. */
    public synchronized long today(String sem, String sub, String prt) {
        long t = Stats.day(store.loadSessions(), LocalDate.now(), sem, sub, prt);
        if (running && sem != null && sem.equals(semester) && (sub == null || sub.equals(subject))
                && (prt == null || prt.equals(part))) t += elapsed();
        return Math.max(0, t);
    }

    /** Enlève des minutes au total du jour (ligne kind=adjust, cf. engine.Tracker.subtract). Retourne les secondes retirées. */
    public synchronized int subtract(String sem, String sub, String prt, int minutes) throws IOException {
        if (sub == null || prt == null || minutes <= 0) return 0;
        boolean was = running && sub.equals(subject) && prt.equals(part) && sem.equals(semester);
        if (was) stop();
        int r = (int) Math.min(minutes * 60L, today(sem, sub, prt));
        if (r > 0) {
            LocalDateTime now = LocalDateTime.now().withNano(0);
            Tree t = store.loadTree();
            store.appendSession(now, now, -r, sem, t == null ? "Unknown" : t.categoryOf(sem, sub), sub, prt, "adjust", "manual_subtract");
        }
        if (was) start(sem, sub, prt);
        return r;
    }

    /** Ajoute du travail non traqué (kind=manual, cf. engine.Tracker.add) : aujourd'hui finit maintenant, sinon à 23:59:59. */
    public synchronized int addManual(String sem, String sub, String prt, int minutes, int daysAgo) throws IOException {
        if (sub == null || prt == null || minutes <= 0) return 0;
        LocalDate day = LocalDate.now().minusDays(daysAgo);
        LocalDateTime mid = day.atStartOfDay();
        LocalDateTime end = daysAgo == 0 ? LocalDateTime.now().withNano(0) : mid.plusHours(23).plusMinutes(59).plusSeconds(59);
        int sec = (int) Math.min(minutes * 60L, Duration.between(mid, end).getSeconds());
        if (sec <= 0) return 0;
        Tree t = store.loadTree();
        store.appendSession(end.minusSeconds(sec), end, sec, sem, t == null ? "Unknown" : t.categoryOf(sem, sub), sub, prt, "manual", "manual_add");
        return sec;
    }
}
