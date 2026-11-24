import fr.cytech.chronosemestre.data.*;
import java.io.File;
import java.nio.file.Files;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

public class DataTest {
    static int fails = 0;
    static void eq(Object exp, Object got, String what) {
        if (!Objects.equals(exp, got)) { fails++; System.out.println("ECHEC " + what + " : attendu " + exp + ", obtenu " + got); }
        else System.out.println("ok  " + what);
    }

    public static void main(String[] a) throws Exception {
        File data = new File(a[0]);
        Store st = new Store(data, "phone-test0001");
        // CSV RFC4180
        List<String[]> r = Csv.parse("a,\"b,\"\"c\"\"\nd\",e\r\n\r\nx,,z");
        eq(2, r.size(), "csv : 2 enregistrements");
        eq("b,\"c\"\nd", r.get(0)[1], "csv : guillemets/virgule/saut de ligne");
        eq(3, r.get(1).length, "csv : champ vide");
        eq(0, Csv.parse("a,\"ouvert").size(), "csv : enregistrement tronqué abandonné");
        eq("x,\"y,\"\"z\"\r\n", Csv.format("x", "y,\"z"), "csv : format");
        // dates
        eq("2026-11-24T18:12:00", Session.fmt(Session.parseDate("2026-11-24T18:12:00.123456")), "date fraction");
        eq("2026-11-24T18:12:00", Session.fmt(Session.parseDate("2026-11-24 18:12:00")), "date espace");
        eq("2026-11-24T18:12:00", Session.fmt(java.time.LocalDateTime.of(2026, 11, 24, 18, 12, 0)), "format avec secondes");
        eq("2026-11-24T18:00:00", Session.fmt(java.time.LocalDateTime.of(2026, 11, 24, 18, 0)), "format secondes nulles");
        eq(true, Session.parseDate("2026-11-24T18:12:00+00:00") != null, "date avec offset");
        // sessions
        List<Session> all = st.loadSessions();
        eq(8, all.size(), "sessions visibles (dedup, delete/restore, malformées, conflit/tmp ignorés)");
        LocalDate d = LocalDate.of(2026, 11, 24);
        eq(2700L, Stats.day(all, d, "S2", "Java", "TD"), "Java TD jour (adjust négatif)");
        eq(900L, Stats.day(all, d, "S2", "SE", "CM"), "SE CM jour (delete)");
        eq(300L, Stats.day(all, d, "S2", "SE", "TD"), "SE TD jour (delete puis restore)");
        eq(1800L, Stats.day(all, d, "S2", "AOO", "CM"), "AOO CM jour (dédupliqué)");
        eq(5700L, Stats.day(all, d, "S2", null, null), "total jour");
        eq(9300L, Stats.week(all, d, "S2"), "total semaine (lundi)");
        eq(LocalDate.of(2026, 11, 23), Stats.monday(d), "lundi");
        boolean note = false;
        for (Session s : all) if (s.note.equals("avec, virgule et \"guillemets\"\nsur deux lignes")) note = true;
        eq(true, note, "note multi-ligne relue");
        // arbre
        Tree t = st.loadTree();
        List<String> info = t.semester("S2").category("Info").subjects;
        eq(false, info.contains("Prolog"), "remove_subject");
        eq(1, Collections.frequency(info, "Rust"), "add_subject idempotent");
        eq("S3 test", t.semester("S3").label, "add_semester");
        eq(true, t.semester("S3").category("Info").subjects.contains("Go"), "add_subject S3");
        eq("Info", t.categoryOf("S2", "Rust"), "categoryOf");
        // état
        eq(true, Boolean.TRUE.equals(st.otherStates().get("pc-test").get("running")), "state des autres appareils");
        // écriture + tracker (fake clock) dans un dossier temporaire
        File tmp = Files.createTempDirectory("chrono").toFile();
        Store w = new Store(tmp, "phone-w");
        w.ensureDirs();
        eq(false, w.hasSubjects(), "subjects.json absent");
        w.createDefaultSubjects();
        eq("ThéorieLang", w.loadTree().semester("S2").category("Math").subjects.get(0), "DEFAULT_SUBJECTS relu (UTF-8)");
        final long[] now = {0};
        Tracker tr = new Tracker(w, () -> now[0]);
        tr.start("S2", "Java", "TD");
        now[0] = 125_000;
        eq(125, tr.elapsed(), "elapsed");
        eq(true, Boolean.TRUE.equals(w.readMyState().get("running")), "state running écrit");
        Session s = tr.stop();
        eq(125, s.duration, "stop -> session");
        eq("Info", s.category, "catégorie dérivée");
        eq(1, w.loadSessions().size(), "1 session relue");
        // crash : démarre, checkpoint à 60 s, « tue » l'app, recover
        now[0] = 0;
        Tracker t2 = new Tracker(w, () -> now[0]);
        t2.start("S2", "SE", "CM");
        now[0] = 60_000;
        t2.checkpoint();
        Tracker t3 = new Tracker(w, () -> now[0]);
        eq(60, t3.recover(), "recover jusqu'au dernier checkpoint");
        eq(0, t3.recover(), "recover idempotent");
        List<Session> ls = w.loadSessions();
        eq(2, ls.size(), "session recovered ajoutée");
        w.delete(ls.get(0));
        eq(1, w.loadSessions().size(), "delete via ligne kind=delete");
        w.appendOp(new LinkedHashMap<String, Object>() {{ put("op", "add_subject"); put("semester", "S2"); put("category", "Info"); put("subject", "Zig, \"x\""); }});
        eq(true, w.loadTree().semester("S2").category("Info").subjects.contains("Zig, \"x\""), "appendOp relu");
        // minuit : recover d'un chrono dont le dernier checkpoint est après minuit
        File t4d = Files.createTempDirectory("chrono").toFile();
        Store m = new Store(t4d, "phone-m");
        m.ensureDirs();
        m.createDefaultSubjects();
        m.writeState(new LinkedHashMap<String, Object>() {{ put("running", true); put("semester", "S2"); put("subject", "SE");
            put("part", "CM"); put("start_iso", "2026-11-23T23:50:00"); put("elapsed", 1200L); }});
        eq(1200, new Tracker(m, () -> 0).recover(), "recover à cheval sur minuit");
        List<Session> ms = m.loadSessions();
        eq(2, ms.size(), "recover coupé en 2 sessions");
        eq("2026-11-23T23:59:59", Session.fmt(ms.get(0).end), "fin 1re partie 23:59:59");
        eq(599, ms.get(0).duration, "durée 1re partie");
        eq("2026-11-24T00:00:00", Session.fmt(ms.get(1).start), "2e partie dès 00:00:00");
        eq(600, ms.get(1).duration, "durée 2e partie");
        // minuit en direct : chrono démarré hier 23:50 (horloge simulée), checkpoint maintenant
        File t5d = Files.createTempDirectory("chrono").toFile();
        Store l = new Store(t5d, "phone-l");
        l.ensureDirs();
        l.createDefaultSubjects();
        final long[] c = {0};
        Tracker lt = new Tracker(l, () -> c[0]);
        lt.start("S2", "SE", "CM");
        java.lang.reflect.Field f = Tracker.class.getDeclaredField("startDt");
        f.setAccessible(true);
        LocalDateTime yday = LocalDate.now().minusDays(1).atTime(23, 50, 0);
        f.set(lt, yday);
        c[0] = java.time.Duration.between(yday, LocalDateTime.now()).toMillis();
        lt.checkpoint();
        List<Session> ls2 = l.loadSessions();
        eq(1, ls2.size(), "rollover : 1re partie écrite");
        eq(LocalDate.now().minusDays(1).atTime(23, 59, 59), ls2.get(0).end, "rollover : fin 23:59:59");
        eq(599, ls2.get(0).duration, "rollover : durée 599 s");
        eq(true, lt.running, "rollover : chrono continue");
        int sinceMid = (int) java.time.Duration.between(LocalDate.now().atStartOfDay(), LocalDateTime.now()).getSeconds();
        eq(true, Math.abs(lt.elapsed() - sinceMid) <= 1, "rollover : repart de 00:00");
        // ajouts / retraits manuels, restore
        File t6d = Files.createTempDirectory("chrono").toFile();
        Store a6 = new Store(t6d, "phone-a");
        a6.ensureDirs();
        a6.createDefaultSubjects();
        final long[] c6 = {0};
        Tracker at = new Tracker(a6, () -> c6[0]);
        eq(1800, at.addManual("S2", "Java", "TD", 30, 0), "ajout manuel aujourd'hui");
        eq(600, at.addManual("S2", "Java", "TD", 10, 1), "ajout manuel hier");
        eq(1800L, at.today("S2", "Java", "TD"), "hier pas compté aujourd'hui");
        Session hier = null;
        for (Session x : a6.loadSessions()) if (x.day().equals(LocalDate.now().minusDays(1))) hier = x;
        eq(LocalDate.now().minusDays(1).atTime(23, 59, 59), hier.end, "ajout hier finit à 23:59:59");
        eq("manual", hier.kind, "kind manual");
        eq(300, at.subtract("S2", "Java", "TD", 5), "retrait 5 min");
        eq(1500, at.subtract("S2", "Java", "TD", 600), "retrait plafonné au total du jour");
        eq(0L, at.today("S2", "Java", "TD"), "total jour à 0");
        at.start("S2", "SE", "CM");
        c6[0] = 600_000;
        eq(240, at.subtract("S2", "SE", "CM", 4), "retrait pendant un chrono");
        eq(true, at.running, "chrono relancé après retrait");
        eq(360L, at.today("S2", "SE", "CM"), "chrono compté net");
        at.stop();
        Session del = a6.loadSessions().get(0);
        int n6 = a6.loadSessions().size();
        a6.delete(del);
        eq(n6 - 1, a6.loadSessions().size(), "delete");
        a6.restore(del);
        eq(n6, a6.loadSessions().size(), "restore annule le delete");
        System.out.println("DIR " + tmp);
        System.exit(fails == 0 ? 0 : 1);
    }
}
