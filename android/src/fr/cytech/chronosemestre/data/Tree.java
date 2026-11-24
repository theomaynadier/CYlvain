package fr.cytech.chronosemestre.data;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Arbre semestres > catégories > matières (+ parties) ; subjects.json + ops (docs/SYNC.md). */
public final class Tree {
    public static final class Category {
        public String name;
        public List<String> subjects = new ArrayList<>();
        Category(String n) { name = n; }
    }

    public static final class Semester {
        public String id, label;
        public List<Category> categories = new ArrayList<>();
        Semester(String id, String label) { this.id = id; this.label = label; }
        public Category category(String n) {
            for (Category c : categories) if (c.name.equals(n)) return c;
            return null;
        }
    }

    public List<String> parts = new ArrayList<>(Arrays.asList("CM", "TD", "Annale"));
    public List<Semester> semesters = new ArrayList<>();

    public Semester semester(String id) {
        for (Semester s : semesters) if (s.id.equals(id)) return s;
        return null;
    }

    public String categoryOf(String sem, String subject) {
        Semester s = semester(sem);
        if (s != null) for (Category c : s.categories) if (c.subjects.contains(subject)) return c.name;
        return "Unknown";
    }

    public static Tree defaults() {
        Tree t = new Tree();
        Semester s1 = new Semester("S1", "S1");
        add(s1, "Info", "ProgC", "Python", "Archi", "BDD", "Unix", "Algo");
        add(s1, "Math", "Proba", "Math", "DataExplo", "OptiLin");
        add(s1, "Autres", "Com", "Ethique", "Anglais", "Gestion");
        Semester s2 = new Semester("S2", "S2");
        add(s2, "Info", "SE", "AOO", "Prolog", "Java", "ArchiReseaux", "DevWeb");
        add(s2, "Math", "ThéorieLang", "DataMining", "Algo avancé");
        add(s2, "Autres", "GestionS2", "AnglaisS2", "EthiqueS2");
        t.semesters.add(s1);
        t.semesters.add(s2);
        return t;
    }

    private static void add(Semester s, String cat, String... subs) {
        Category c = new Category(cat);
        c.subjects.addAll(Arrays.asList(subs));
        s.categories.add(c);
    }

    @SuppressWarnings("unchecked")
    public static Tree fromJson(Object o) {
        Map<String, Object> m = (Map<String, Object>) o;
        Tree t = new Tree();
        Object p = m.get("parts");
        if (p instanceof List) {
            t.parts = new ArrayList<>();
            for (Object x : (List<Object>) p) t.parts.add(String.valueOf(x));
        }
        if (!t.parts.contains("Annale")) t.parts.add("Annale"); // même migration que store.py (en mémoire)
        Object ss = m.get("semesters");
        if (ss instanceof List) {
            for (Object so : (List<Object>) ss) {
                Map<String, Object> sm = (Map<String, Object>) so;
                String id = String.valueOf(sm.get("id"));
                Semester sem = new Semester(id, sm.get("label") == null ? id : String.valueOf(sm.get("label")));
                Object cs = sm.get("categories");
                if (cs instanceof List) {
                    for (Object co : (List<Object>) cs) {
                        Map<String, Object> cm = (Map<String, Object>) co;
                        Category c = new Category(String.valueOf(cm.get("name")));
                        Object subs = cm.get("subjects");
                        if (subs instanceof List) for (Object x : (List<Object>) subs) c.subjects.add(String.valueOf(x));
                        sem.categories.add(c);
                    }
                }
                t.semesters.add(sem);
            }
        }
        return t;
    }

    public Object toJson() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("parts", new ArrayList<Object>(parts));
        List<Object> ss = new ArrayList<>();
        for (Semester s : semesters) {
            Map<String, Object> sm = new LinkedHashMap<>();
            sm.put("id", s.id);
            sm.put("label", s.label);
            List<Object> cs = new ArrayList<>();
            for (Category c : s.categories) {
                Map<String, Object> cm = new LinkedHashMap<>();
                cm.put("name", c.name);
                cm.put("subjects", new ArrayList<Object>(c.subjects));
                cs.add(cm);
            }
            sm.put("categories", cs);
            ss.add(sm);
        }
        m.put("semesters", ss);
        return m;
    }

    // ---------- ops ----------
    private static long tsKey(Object ts) {
        if (ts == null) return Long.MIN_VALUE;
        String s = ts.toString();
        try { return OffsetDateTime.parse(s).toInstant().toEpochMilli(); } catch (Exception e) { /* suite */ }
        try { return Instant.parse(s).toEpochMilli(); } catch (Exception e) { /* suite */ }
        try { return java.time.LocalDateTime.parse(s).toInstant(java.time.ZoneOffset.UTC).toEpochMilli(); }
        catch (Exception e) { return Long.MIN_VALUE; }
    }

    private static String str(Object o) { return o == null ? null : o.toString(); }

    /** Arbre effectif = base + ops triées par (ts, device), appliquées de façon idempotente. */
    public static Tree effective(Tree base, List<Map<String, Object>> ops) {
        List<Map<String, Object>> sorted = new ArrayList<>(ops);
        Collections.sort(sorted, new Comparator<Map<String, Object>>() {
            public int compare(Map<String, Object> a, Map<String, Object> b) {
                int c = Long.compare(tsKey(a.get("ts")), tsKey(b.get("ts")));
                if (c != 0) return c;
                String da = str(a.get("device")), db = str(b.get("device"));
                return (da == null ? "" : da).compareTo(db == null ? "" : db);
            }
        }); // tri stable : l'ordre d'origine départage les égalités
        Tree t = fromJson(base.toJson());
        for (Map<String, Object> op : sorted) {
            try { t.apply(op); } catch (RuntimeException e) { /* op invalide ignorée */ }
        }
        return t;
    }

    @SuppressWarnings("unchecked")
    void apply(Map<String, Object> op) {
        String kind = str(op.get("op"));
        if (kind == null) return;
        String semId = str(op.get("semester"));
        switch (kind) {
            case "add_semester": {
                if (semId == null || semester(semId) != null) return;
                String label = str(op.get("label"));
                semesters.add(new Semester(semId, label == null ? semId : label));
                break;
            }
            case "add_category": {
                Semester s = semId == null ? null : semester(semId);
                String cat = str(op.get("category"));
                if (s == null || cat == null || s.category(cat) != null) return;
                s.categories.add(new Category(cat));
                break;
            }
            case "add_subject": {
                Semester s = semId == null ? null : semester(semId);
                String cat = str(op.get("category")), sub = str(op.get("subject"));
                if (s == null || cat == null || sub == null) return;
                for (Category c : s.categories) if (c.subjects.contains(sub)) return;
                Category c = s.category(cat);
                if (c == null) { c = new Category(cat); s.categories.add(c); }
                c.subjects.add(sub);
                break;
            }
            case "remove_subject": {
                Semester s = semId == null ? null : semester(semId);
                String sub = str(op.get("subject"));
                if (s == null || sub == null) return;
                for (Category c : s.categories) c.subjects.remove(sub);
                break;
            }
            case "set_parts": {
                Object p = op.get("parts");
                if (!(p instanceof List) || ((List<Object>) p).isEmpty()) return;
                List<String> np = new ArrayList<>();
                for (Object x : (List<Object>) p) np.add(String.valueOf(x));
                parts = np;
                break;
            }
            default:
        }
    }
}
