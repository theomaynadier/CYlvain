package fr.cytech.chronosemestre.data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/** Une ligne de sessions/<device>.csv (mêmes colonnes que store.py). */
public final class Session {
    public static final String[] HEADER = {"id", "start_iso", "end_iso", "duration_sec", "semester",
            "top_category", "subject", "part", "kind", "note", "device"};
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    public String id;
    public LocalDateTime start, end;
    public int duration;
    public String semester = "", category = "", subject = "", part = "", kind = "work", note = "", device = "";

    public LocalDate day() { return start.toLocalDate(); }

    public String[] toRow() {
        return new String[]{id, fmt(start), fmt(end), Integer.toString(duration), semester, category,
                subject, part, kind, note, device};
    }

    /** Équivalent de datetime.isoformat(timespec="seconds"). */
    public static String fmt(LocalDateTime t) { return t.withNano(0).format(FMT); }

    /** Accepte avec/sans offset, avec/sans fraction de seconde. Les offsets sont convertis en heure locale. */
    public static LocalDateTime parseDate(String s) {
        s = s.trim();
        if (s.length() > 10 && s.charAt(10) == ' ') s = s.substring(0, 10) + "T" + s.substring(11);
        boolean off = s.endsWith("Z") || s.endsWith("z")
                || (s.length() > 19 && (s.lastIndexOf('+') > 10 || s.lastIndexOf('-') > 10));
        if (off) {
            return OffsetDateTime.parse(s.replace('z', 'Z')).atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime();
        }
        return LocalDateTime.parse(s);
    }

    public static Session fromRow(String[] header, String[] row) {
        if (row.length != header.length) throw new IllegalArgumentException("colonnes");
        java.util.Map<String, String> m = new java.util.HashMap<>();
        for (int i = 0; i < header.length; i++) m.put(header[i], row[i]);
        Session s = new Session();
        s.id = req(m, "id");
        s.start = parseDate(req(m, "start_iso"));
        s.end = parseDate(req(m, "end_iso"));
        s.duration = (int) Double.parseDouble(req(m, "duration_sec").trim());
        s.semester = m.getOrDefault("semester", "");
        s.category = m.getOrDefault("top_category", "");
        s.subject = req(m, "subject");
        s.part = req(m, "part");
        String k = m.get("kind");
        s.kind = k == null || k.isEmpty() ? "work" : k;
        s.note = m.getOrDefault("note", "");
        s.device = m.getOrDefault("device", "");
        return s;
    }

    private static String req(java.util.Map<String, String> m, String k) {
        String v = m.get(k);
        if (v == null || v.isEmpty()) throw new IllegalArgumentException("champ " + k);
        return v;
    }
}
