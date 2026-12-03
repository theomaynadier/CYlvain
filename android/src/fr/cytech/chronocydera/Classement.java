package fr.cytech.chronocydera;

import android.content.Context;
import android.content.SharedPreferences;

import fr.cytech.chronocydera.data.Session;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Classement Cydera : portage de chrono_cydera/classement.py (lui-même portage de leaderboard.rs / classement.rs).
 * La confidentialité est appliquée à la source : un aspect masqué n'est jamais calculé ni envoyé.
 * Le jeton du compte reste dans les préférences privées de l'appli, jamais affiché ni journalisé.
 */
final class Classement {
    static final String DEFAULT_URL = "https://cydera-classement.cydera-classement.workers.dev";
    static final int MAX_DAY_SECS = 16 * 3600, KEEP_DAYS = 190;
    static final String[][] NOMS = {{"complet", "Prénom Nom"}, {"initiale", "Prénom + initiale"}, {"pseudo", "Pseudo"}};
    static final String[][] PERIODES = {{"day", "Jour"}, {"week", "Semaine"}, {"month", "Mois"}, {"semester", "Semestre"}};
    /** Réglages booléens : clé, défaut (mêmes défauts que Cydera). */
    static final Object[][] BOOLS = {{"participe", true}, {"profil_public", true}, {"total", true}, {"matieres", false},
            {"horaires", false}, {"serie", false}, {"compter_manuel", true}};

    static final class Erreur extends Exception { Erreur(String m) { super(m); } }

    static SharedPreferences p() { return App.get().getSharedPreferences("classement", Context.MODE_PRIVATE); }

    static boolean bool(String k) {
        for (Object[] b : BOOLS) if (b[0].equals(k)) return p().getBoolean(k, (Boolean) b[1]);
        return false;
    }

    static String url() { return p().getString("url", DEFAULT_URL).trim().replaceAll("/+$", ""); }
    static boolean connected() { return !p().getString("token", "").isEmpty() && !p().getString("id", "").isEmpty(); }
    static String myId() { return p().getString("id", ""); }

    /** Premier jour envoyé (réglage « Envoyer à partir du »), null si vide ou invalide. */
    static LocalDate depuis() {
        try { return LocalDate.parse(p().getString("depuis", "").trim()); } catch (RuntimeException e) { return null; }
    }

    // ---------- noms ----------
    static String[] nomDepuisAdresse(String addr) {
        String local = addr.split("@")[0].trim();
        int i = local.indexOf('.');
        if (i < 1) return null;
        String pr = cap(local.substring(0, i)), no = cap(local.substring(i + 1).replace('.', ' '));
        return pr.isEmpty() || no.isEmpty() ? null : new String[]{pr, no};
    }

    private static String cap(String s) {
        StringBuilder b = new StringBuilder();
        for (String w : s.split("-", -1)) {
            if (b.length() > 0) b.append('-');
            if (!w.isEmpty()) b.append(w.substring(0, 1).toUpperCase()).append(w.substring(1).toLowerCase());
        }
        return b.toString();
    }

    static String nomAffiche() {
        String pr = p().getString("prenom", ""), no = p().getString("nom", "");
        if (pr.isEmpty() || no.isEmpty()) {
            String[] n = nomDepuisAdresse(p().getString("email", ""));
            if (n != null) { pr = n[0]; no = n[1]; }
        }
        String mode = p().getString("nom_affiche", "initiale"), pseudo = p().getString("pseudo", "").trim();
        if (mode.equals("complet")) return pr + " " + no;
        if (mode.equals("pseudo") && !pseudo.isEmpty()) return pseudo;
        return pr + " " + (no.isEmpty() ? "" : no.substring(0, 1).toUpperCase() + ".");
    }

    // ---------- charge utile ----------
    private static final class Day { long secs; final Map<String, Long> subjects = new TreeMap<>(); long[] hours; }

    private static List<LocalDateTime[]> splitDays(LocalDateTime a, LocalDateTime b) {
        List<LocalDateTime[]> out = new ArrayList<>();
        while (a.toLocalDate().isBefore(b.toLocalDate())) {
            LocalDateTime mid = a.toLocalDate().plusDays(1).atStartOfDay();
            out.add(new LocalDateTime[]{a, mid});
            a = mid;
        }
        if (b.isAfter(a)) out.add(new LocalDateTime[]{a, b});
        return out;
    }

    static int streak(List<Session> ss, LocalDate day, LocalDate since) {
        Map<LocalDate, Long> per = new TreeMap<>();
        for (Session s : ss) {
            if (s.kind.equals("work")) {
                for (LocalDateTime[] x : splitDays(s.start, s.end))
                    per.merge(x[0].toLocalDate(), x[0].until(x[1], ChronoUnit.SECONDS), Long::sum);
            } else per.merge(s.day(), (long) s.duration, Long::sum);
        }
        LocalDate d = per.getOrDefault(day, 0L) > 0 ? day : day.minusDays(1);
        int n = 0;
        while (per.getOrDefault(d, 0L) > 0 && (since == null || !d.isBefore(since))) { n++; d = d.minusDays(1); }
        return n;
    }

    static JSONObject build(List<Session> ss, LocalDate today) throws Exception {
        JSONObject out = new JSONObject();
        JSONArray arr = new JSONArray();
        out.put("days", arr);
        if (!bool("participe")) return out;
        LocalDate since = depuis(), lo = today.minusDays(KEEP_DAYS);
        if (since != null && since.isAfter(lo)) {
            lo = since;
            List<Session> f = new ArrayList<>();
            for (Session s : ss) if (!s.end.toLocalDate().isBefore(since)) f.add(s);
            ss = f;
        }
        boolean mat = bool("matieres"), hrs = bool("horaires"), man = bool("compter_manuel");
        Map<LocalDate, Day> days = new TreeMap<>();
        for (Session s : ss) {
            if (s.kind.equals("work")) {
                for (LocalDateTime[] x : splitDays(s.start, s.end)) {
                    LocalDate d = x[0].toLocalDate();
                    if (d.isBefore(lo) || d.isAfter(today)) continue;
                    long secs = x[0].until(x[1], ChronoUnit.SECONDS);
                    Day e = days.computeIfAbsent(d, k -> new Day());
                    e.secs += secs;
                    if (mat) e.subjects.merge(s.subject, secs, Long::sum);
                    if (hrs) {
                        if (e.hours == null) e.hours = new long[24];
                        for (LocalDateTime t = x[0]; t.isBefore(x[1]); ) {
                            LocalDateTime nx = t.truncatedTo(ChronoUnit.HOURS).plusHours(1);
                            if (nx.isAfter(x[1])) nx = x[1];
                            e.hours[t.getHour()] += t.until(nx, ChronoUnit.SECONDS);
                            t = nx;
                        }
                    }
                }
            } else if ((s.kind.equals("manual") || s.kind.equals("adjust")) && man) {
                LocalDate d = s.day();
                if (d.isBefore(lo) || d.isAfter(today)) continue;
                Day e = days.computeIfAbsent(d, k -> new Day());
                e.secs += s.duration;
                if (mat) e.subjects.merge(s.subject, (long) s.duration, Long::sum);
            }
        }
        boolean total = bool("total");
        for (Map.Entry<LocalDate, Day> en : days.entrySet()) {
            Day e = en.getValue();
            long secs = total ? Math.max(0, Math.min(MAX_DAY_SECS, e.secs)) : 0;
            JSONObject subj = new JSONObject();
            for (Map.Entry<String, Long> x : e.subjects.entrySet()) if (x.getValue() > 0) subj.put(x.getKey(), x.getValue());
            boolean anyHour = false;
            if (e.hours != null) for (long hh : e.hours) anyHour |= hh > 0;
            if (secs <= 0 && subj.length() == 0 && !anyHour) continue;
            JSONObject o = new JSONObject();
            o.put("day", en.getKey().toString());
            o.put("secs", secs);
            if (subj.length() > 0) o.put("subjects", subj);
            if (e.hours != null) { JSONArray h = new JSONArray(); for (long v : e.hours) h.put(v); o.put("hours", h); }
            arr.put(o);
        }
        if (bool("serie")) out.put("streak", streak(ss, today, since));
        return out;
    }

    static JSONObject pushBody(JSONObject payload) throws Exception {
        JSONObject b = new JSONObject();
        b.put("participe", bool("participe"));
        b.put("display", nomAffiche());
        b.put("public", bool("profil_public"));
        b.put("total", bool("total"));
        b.put("subjects", bool("matieres"));
        b.put("hours", bool("horaires"));
        b.put("streak", bool("serie"));
        b.put("payload", payload);
        return b;
    }

    // ---------- HTTP (bloquant : hors du fil principal) ----------
    static JSONObject req(String method, String path, JSONObject body, String token) throws Erreur {
        String base = url();
        if (!base.startsWith("https://") && !base.startsWith("http://localhost") && !base.startsWith("http://127.0.0.1"))
            throw new Erreur("le serveur du classement doit être en https");
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(base + path).openConnection();
            c.setRequestMethod(method);
            c.setConnectTimeout(15000);
            c.setReadTimeout(15000);
            c.setRequestProperty("content-type", "application/json");
            c.setRequestProperty("user-agent", "chrono-cydera");
            if (token != null) c.setRequestProperty("authorization", "Bearer " + token);
            if (body != null) {
                c.setDoOutput(true);
                try (OutputStream o = c.getOutputStream()) { o.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
            }
            int code = c.getResponseCode();
            String text = read(code >= 400 ? c.getErrorStream() : c.getInputStream());
            if (code >= 400) {
                String msg = null;
                try { msg = new JSONObject(text).optString("error", null); } catch (Exception ignored) { }
                throw new Erreur(msg != null ? msg : "erreur " + code);
            }
            return text.trim().isEmpty() ? new JSONObject() : new JSONObject(text);
        } catch (Erreur e) {
            throw e;
        } catch (java.io.IOException e) {
            throw new Erreur("serveur injoignable : " + e.getClass().getSimpleName());
        } catch (Exception e) {
            throw new Erreur("réponse illisible");
        } finally {
            if (c != null) c.disconnect();
        }
    }

    static String read(InputStream in) throws java.io.IOException {
        if (in == null) return "";
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
        in.close();
        return b.toString("UTF-8");
    }

    /** Comme Cydera : identité lue dans la messagerie CY, preuve, compte (nouveau ou repris). Enregistre le compte. */
    static void inscrire(String user, String pass) throws Exception {
        Messagerie.Identite me = Messagerie.identite(user, pass);
        String email = me.email.isEmpty() ? user.split("@")[0] + "@etu.cyu.fr" : me.email;
        String proof = Messagerie.preuve(me.id);
        JSONObject b = new JSONObject();
        b.put("email", email);
        b.put("prenom", me.prenom);
        b.put("nom", me.nom);
        b.put("proof", proof);
        JSONObject r = req("POST", "/auth/start", b, null);
        if (r.optString("token").isEmpty())
            throw new Erreur("ce serveur demande un code par mail : inscris-toi depuis le PC");
        p().edit().putString("email", email).putString("prenom", me.prenom).putString("nom", me.nom)
                .putString("id", r.getString("id")).putString("token", r.getString("token")).apply();
    }

    static void push(List<Session> ss) throws Exception {
        req("PUT", "/me", pushBody(build(ss, LocalDate.now())), p().getString("token", ""));
    }

    static JSONObject top(String period, LocalDate d) throws Erreur {
        return req("GET", "/top?period=" + period + "&date=" + d, null, null);
    }

    static void logout() {
        p().edit().remove("token").remove("id").remove("email").remove("prenom").remove("nom").apply();
    }

    /** Une période plus tôt / plus tard (un jour de la nouvelle période). */
    static LocalDate decale(String period, LocalDate d, int sens) {
        switch (period) {
            case "day": return d.plusDays(sens);
            case "week": return d.plusWeeks(sens);
            case "month": return d.withDayOfMonth(1).plusMonths(sens);
            default:
                LocalDate lo, nx;
                if (d.getMonthValue() >= 9) { lo = LocalDate.of(d.getYear(), 9, 1); nx = LocalDate.of(d.getYear() + 1, 2, 1); }
                else if (d.getMonthValue() == 1) { lo = LocalDate.of(d.getYear() - 1, 9, 1); nx = LocalDate.of(d.getYear(), 2, 1); }
                else { lo = LocalDate.of(d.getYear(), 2, 1); nx = LocalDate.of(d.getYear(), 9, 1); }
                return sens < 0 ? lo.minusDays(1) : nx;
        }
    }
}
