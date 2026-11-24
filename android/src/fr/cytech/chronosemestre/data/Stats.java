package fr.cytech.chronosemestre.data;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;

/** Calculs équivalents à Store.totals_for_day / stats.py : toutes les durées (work, manual, adjust négatif) s'additionnent. */
public final class Stats {
    private Stats() {}

    public static LocalDate monday(LocalDate d) { return d.with(DayOfWeek.MONDAY); }

    /** sem == null : tous les semestres ; subject/part == null : tous. Bornes de jours incluses, par jour de début. */
    public static long sum(List<Session> sessions, LocalDate from, LocalDate to, String sem, String subject, String part) {
        long t = 0;
        for (Session s : sessions) {
            LocalDate d = s.day();
            if (d.isBefore(from) || d.isAfter(to)) continue;
            if (sem != null && !sem.equals(s.semester)) continue;
            if (subject != null && !subject.equals(s.subject)) continue;
            if (part != null && !part.equals(s.part)) continue;
            t += s.duration;
        }
        return t;
    }

    public static long day(List<Session> sessions, LocalDate d, String sem, String subject, String part) {
        return sum(sessions, d, d, sem, subject, part);
    }

    public static long week(List<Session> sessions, LocalDate d, String sem) {
        LocalDate m = monday(d);
        return sum(sessions, m, m.plusDays(6), sem, null, null);
    }
}
