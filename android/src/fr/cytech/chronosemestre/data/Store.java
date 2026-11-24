package fr.cytech.chronosemestre.data;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Accès au dossier de données partagé (Syncthing) en java.io ; un fichier = un seul écrivain (SYNC.md). */
public final class Store {
    public final File root;
    public final String device;

    public Store(File root, String device) {
        this.root = root;
        this.device = device;
    }

    public File sessionsDir() { return new File(root, "sessions"); }
    public File stateDir() { return new File(root, "state"); }
    public File opsDir() { return new File(root, "subjects-ops"); }
    public File subjectsFile() { return new File(root, "subjects.json"); }
    public File mySessions() { return new File(sessionsDir(), device + ".csv"); }
    public File myState() { return new File(stateDir(), device + ".json"); }
    public File myOps() { return new File(opsDir(), device + ".jsonl"); }

    public void ensureDirs() {
        sessionsDir().mkdirs();
        stateDir().mkdirs();
        opsDir().mkdirs();
    }

    static boolean ignored(String name) {
        return name.contains(".sync-conflict") || name.endsWith(".tmp") || name.startsWith(".");
    }

    static String read(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    private List<File> files(File dir, String ext) {
        File[] fs = dir.listFiles();
        List<File> out = new ArrayList<>();
        if (fs == null) return out;
        for (File f : fs) if (f.isFile() && f.getName().endsWith(ext) && !ignored(f.getName())) out.add(f);
        Collections.sort(out);
        return out;
    }

    // ---------- matières ----------
    public boolean hasSubjects() { return subjectsFile().isFile(); }

    public void createDefaultSubjects() throws IOException {
        atomicWrite(subjectsFile(), Json.write(Tree.defaults().toJson(), 2));
    }

    /** null si subjects.json est absent. Illisible : arbre par défaut (comme store.py). */
    public Tree loadTree() {
        if (!hasSubjects()) return null;
        Tree base;
        try { base = Tree.fromJson(Json.parse(read(subjectsFile()))); }
        catch (Exception e) { base = Tree.defaults(); }
        return Tree.effective(base, loadOps());
    }

    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> loadOps() {
        List<Map<String, Object>> ops = new ArrayList<>();
        for (File f : files(opsDir(), ".jsonl")) {
            String text;
            try { text = read(f); } catch (IOException e) { continue; }
            String stem = f.getName().substring(0, f.getName().length() - 6);
            for (String line : text.split("\n")) {
                line = line.trim();
                if (line.isEmpty()) continue;
                try {
                    Object o = Json.parse(line);
                    if (!(o instanceof Map)) continue;
                    Map<String, Object> m = (Map<String, Object>) o;
                    if (m.get("device") == null) m.put("device", stem);
                    ops.add(m);
                } catch (RuntimeException e) { /* ligne tronquée ignorée */ }
            }
        }
        return ops;
    }

    public void appendOp(Map<String, Object> fields) throws IOException {
        Map<String, Object> op = new LinkedHashMap<>();
        op.put("ts", LocalDateTime.now(ZoneOffset.UTC).withNano(0)
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")) + "+00:00");
        op.put("device", device);
        op.putAll(fields);
        append(myOps(), Json.write(op, 0) + "\n");
    }

    // ---------- sessions ----------
    /** Lit tous les CSV, ignore les lignes malformées, dédoublonne par id, applique delete/restore. */
    public List<Session> loadSessions() {
        List<Session> raw = new ArrayList<>();
        for (File f : files(sessionsDir(), ".csv")) {
            try { raw.addAll(parseCsv(read(f), f.getName().substring(0, f.getName().length() - 4))); }
            catch (IOException e) { /* fichier en cours de synchro */ }
        }
        return merge(raw);
    }

    public static List<Session> parseCsv(String text, String deviceDefault) {
        List<Session> out = new ArrayList<>();
        List<String[]> recs = Csv.parse(text);
        if (recs.isEmpty()) return out;
        String[] header = recs.get(0);
        int from = 1;
        if (!Arrays.asList(header).contains("id")) { header = Session.HEADER; from = 0; }
        for (int i = from; i < recs.size(); i++) {
            try {
                Session s = Session.fromRow(header, recs.get(i));
                if (s.device.isEmpty()) s.device = deviceDefault;
                out.add(s);
            } catch (RuntimeException e) { /* ligne ignorée */ }
        }
        return out;
    }

    /** Même logique que Store.load_all : lignes delete/restore (note = id visé) annulent, jamais d'effacement. */
    public static List<Session> merge(List<Session> raw) {
        Set<String> seen = new HashSet<>();
        List<Session> out = new ArrayList<>();
        for (Session s : raw) if (seen.add(s.id)) out.add(s);
        Map<String, Integer> balance = new HashMap<>();
        for (Session s : out) {
            if (s.kind.equals("delete") || s.kind.equals("restore")) {
                balance.merge(s.note, s.kind.equals("delete") ? 1 : -1, Integer::sum);
            }
        }
        List<Session> res = new ArrayList<>();
        for (Session s : out) {
            if (s.kind.equals("delete") || s.kind.equals("restore")) continue;
            if (balance.getOrDefault(s.id, 0) > 0) continue;
            res.add(s);
        }
        Collections.sort(res, (a, b) -> a.start.compareTo(b.start));
        return res;
    }

    public static String newId() { return UUID.randomUUID().toString().replace("-", "").substring(0, 12); }

    private void appendRow(String[] row) throws IOException {
        File f = mySessions();
        String text = f.exists() && f.length() > 0 ? "" : Csv.format(Session.HEADER);
        append(f, text + Csv.format(row));
    }

    public Session appendSession(LocalDateTime start, LocalDateTime end, int duration, String sem,
                                 String category, String subject, String part, String kind, String note) throws IOException {
        Session s = new Session();
        s.id = newId();
        s.start = start.withNano(0);
        s.end = end.withNano(0);
        s.duration = duration;
        s.semester = sem;
        s.category = category;
        s.subject = subject;
        s.part = part;
        s.kind = kind;
        s.note = note;
        s.device = device;
        appendRow(s.toRow());
        return s;
    }

    /** Équivalent de Store._mark : ligne kind=delete|restore dont la note est l'id visé. */
    public void mark(Session target, String kind) throws IOException {
        LocalDateTime now = LocalDateTime.now().withNano(0);
        appendRow(new String[]{newId(), Session.fmt(now), Session.fmt(now), "0", target.semester,
                target.category, target.subject, target.part, kind, target.id, device});
    }

    public void delete(Session s) throws IOException { mark(s, "delete"); }

    /** Annule une suppression (Store.restore côté PC). */
    public void restore(Session s) throws IOException { mark(s, "restore"); }

    // ---------- état en cours ----------
    public void writeState(Map<String, Object> st) throws IOException {
        atomicWrite(myState(), Json.write(st, 0));
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> readState(File f) {
        try {
            Object o = Json.parse(read(f));
            return o instanceof Map ? (Map<String, Object>) o : null;
        } catch (Exception e) { return null; }
    }

    public Map<String, Object> readMyState() { return readState(myState()); }

    /** État des autres appareils : nom -> contenu. */
    public Map<String, Map<String, Object>> otherStates() {
        Map<String, Map<String, Object>> out = new LinkedHashMap<>();
        for (File f : files(stateDir(), ".json")) {
            String dev = f.getName().substring(0, f.getName().length() - 5);
            if (dev.equals(device)) continue;
            Map<String, Object> m = readState(f);
            if (m != null) out.put(dev, m);
        }
        return out;
    }

    // ---------- E/S ----------
    private static void append(File f, String text) throws IOException {
        f.getParentFile().mkdirs();
        try (FileOutputStream o = new FileOutputStream(f, true)) {
            o.write(text.getBytes(StandardCharsets.UTF_8));
            o.flush();
            o.getFD().sync();
        }
    }

    static void atomicWrite(File f, String text) throws IOException {
        f.getParentFile().mkdirs();
        File tmp = new File(f.getParentFile(), f.getName() + ".tmp");
        try (FileOutputStream o = new FileOutputStream(tmp)) {
            o.write(text.getBytes(StandardCharsets.UTF_8));
            o.flush();
            o.getFD().sync();
        }
        Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    /** Empreinte (mtime + taille) de tout ce qui est lu, pour détecter les changements. */
    public long fingerprint() {
        long h = 17;
        List<File> all = new ArrayList<>();
        all.add(subjectsFile());
        all.addAll(files(sessionsDir(), ".csv"));
        all.addAll(files(stateDir(), ".json"));
        all.addAll(files(opsDir(), ".jsonl"));
        for (File f : all) h = h * 31 + f.getName().hashCode() + 7 * f.lastModified() + 13 * f.length();
        return h;
    }
}
