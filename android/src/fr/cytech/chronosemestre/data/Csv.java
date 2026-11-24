package fr.cytech.chronosemestre.data;

import java.util.ArrayList;
import java.util.List;

/** CSV RFC 4180 (guillemets, virgules, retours à la ligne dans les champs), comme le module csv de Python. */
public final class Csv {
    private Csv() {}

    /**
     * Découpe le texte en enregistrements. Un enregistrement final dont un champ entre guillemets
     * n'est pas refermé (fichier tronqué en cours de transfert) est abandonné.
     */
    public static List<String[]> parse(String text) {
        List<String[]> out = new ArrayList<>();
        if (text.startsWith("﻿")) text = text.substring(1);
        List<String> row = new ArrayList<>();
        StringBuilder f = new StringBuilder();
        boolean inQ = false, fieldStarted = false;
        int n = text.length();
        for (int i = 0; i < n; i++) {
            char c = text.charAt(i);
            if (inQ) {
                if (c == '"') {
                    if (i + 1 < n && text.charAt(i + 1) == '"') { f.append('"'); i++; }
                    else inQ = false;
                } else f.append(c);
                continue;
            }
            if (c == '"' && f.length() == 0 && !fieldStarted) { inQ = true; fieldStarted = true; }
            else if (c == ',') { row.add(f.toString()); f.setLength(0); fieldStarted = false; }
            else if (c == '\r' || c == '\n') {
                if (c == '\r' && i + 1 < n && text.charAt(i + 1) == '\n') i++;
                if (row.isEmpty() && f.length() == 0 && !fieldStarted) continue; // ligne vide
                row.add(f.toString());
                out.add(row.toArray(new String[0]));
                row = new ArrayList<>();
                f.setLength(0);
                fieldStarted = false;
            } else { f.append(c); fieldStarted = true; }
        }
        if (!inQ && (!row.isEmpty() || f.length() > 0 || fieldStarted)) {
            row.add(f.toString());
            out.add(row.toArray(new String[0]));
        }
        return out;
    }

    /** Une ligne CSV terminée par \r\n (lineterminator par défaut de csv.writer), QUOTE_MINIMAL. */
    public static String format(String... fields) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < fields.length; i++) {
            if (i > 0) b.append(',');
            String s = fields[i] == null ? "" : fields[i];
            if (s.indexOf(',') >= 0 || s.indexOf('"') >= 0 || s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0) {
                b.append('"').append(s.replace("\"", "\"\"")).append('"');
            } else b.append(s);
        }
        return b.append("\r\n").toString();
    }
}
