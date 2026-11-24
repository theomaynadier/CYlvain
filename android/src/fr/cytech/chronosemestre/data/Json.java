package fr.cytech.chronosemestre.data;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Mini parseur/écrivain JSON (Java pur, pour que la couche données soit testable sans Android). */
public final class Json {
    private final String s;
    private int i;

    private Json(String s) { this.s = s; }

    /** Retourne Map / List / String / Long / Double / Boolean / null. Lève IllegalArgumentException. */
    public static Object parse(String text) {
        Json p = new Json(text);
        p.ws();
        Object v = p.value();
        p.ws();
        if (p.i != p.s.length()) throw new IllegalArgumentException("JSON : données en trop");
        return v;
    }

    private void ws() {
        while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
    }

    private IllegalArgumentException err(String m) {
        return new IllegalArgumentException("JSON : " + m + " @" + i);
    }

    private Object value() {
        if (i >= s.length()) throw err("fin inattendue");
        char c = s.charAt(i);
        if (c == '{') {
            i++;
            Map<String, Object> m = new LinkedHashMap<>();
            ws();
            if (peek('}')) { i++; return m; }
            while (true) {
                ws();
                if (i >= s.length() || s.charAt(i) != '"') throw err("clé attendue");
                String k = string();
                ws();
                expect(':');
                ws();
                m.put(k, value());
                ws();
                if (peek(',')) { i++; continue; }
                expect('}');
                return m;
            }
        }
        if (c == '[') {
            i++;
            List<Object> l = new ArrayList<>();
            ws();
            if (peek(']')) { i++; return l; }
            while (true) {
                ws();
                l.add(value());
                ws();
                if (peek(',')) { i++; continue; }
                expect(']');
                return l;
            }
        }
        if (c == '"') return string();
        if (s.startsWith("true", i)) { i += 4; return Boolean.TRUE; }
        if (s.startsWith("false", i)) { i += 5; return Boolean.FALSE; }
        if (s.startsWith("null", i)) { i += 4; return null; }
        int st = i;
        while (i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) i++;
        if (st == i) throw err("valeur inattendue");
        String n = s.substring(st, i);
        try {
            if (n.indexOf('.') < 0 && n.indexOf('e') < 0 && n.indexOf('E') < 0) return Long.parseLong(n);
            return Double.parseDouble(n);
        } catch (NumberFormatException e) { throw err("nombre invalide"); }
    }

    private boolean peek(char c) { return i < s.length() && s.charAt(i) == c; }

    private void expect(char c) {
        if (!peek(c)) throw err("'" + c + "' attendu");
        i++;
    }

    private String string() {
        i++; // "
        StringBuilder b = new StringBuilder();
        while (true) {
            if (i >= s.length()) throw err("chaîne non terminée");
            char c = s.charAt(i++);
            if (c == '"') return b.toString();
            if (c != '\\') { b.append(c); continue; }
            if (i >= s.length()) throw err("échappement tronqué");
            char e = s.charAt(i++);
            switch (e) {
                case 'n': b.append('\n'); break;
                case 't': b.append('\t'); break;
                case 'r': b.append('\r'); break;
                case 'b': b.append('\b'); break;
                case 'f': b.append('\f'); break;
                case 'u':
                    if (i + 4 > s.length()) throw err("\\u tronqué");
                    try { b.append((char) Integer.parseInt(s.substring(i, i + 4), 16)); }
                    catch (NumberFormatException x) { throw err("\\u invalide"); }
                    i += 4;
                    break;
                default: b.append(e);
            }
        }
    }

    // ---------- écriture ----------
    /** indent <= 0 : une seule ligne (séparateurs ", " et ": " comme json.dumps). */
    public static String write(Object v, int indent) {
        StringBuilder b = new StringBuilder();
        w(b, v, indent, 0);
        return b.toString();
    }

    private static void nl(StringBuilder b, int indent, int lvl) {
        b.append('\n');
        for (int k = 0; k < indent * lvl; k++) b.append(' ');
    }

    @SuppressWarnings("unchecked")
    private static void w(StringBuilder b, Object v, int indent, int lvl) {
        if (v == null) b.append("null");
        else if (v instanceof String) str(b, (String) v);
        else if (v instanceof Boolean || v instanceof Long || v instanceof Integer) b.append(v);
        else if (v instanceof Number) b.append(v);
        else if (v instanceof Map) {
            Map<String, Object> m = (Map<String, Object>) v;
            if (m.isEmpty()) { b.append("{}"); return; }
            b.append('{');
            boolean first = true;
            for (Map.Entry<String, Object> e : m.entrySet()) {
                if (!first) b.append(indent > 0 ? "," : ", ");
                first = false;
                if (indent > 0) nl(b, indent, lvl + 1);
                str(b, e.getKey());
                b.append(": ");
                w(b, e.getValue(), indent, lvl + 1);
            }
            if (indent > 0) nl(b, indent, lvl);
            b.append('}');
        } else if (v instanceof List) {
            List<Object> l = (List<Object>) v;
            if (l.isEmpty()) { b.append("[]"); return; }
            b.append('[');
            for (int k = 0; k < l.size(); k++) {
                if (k > 0) b.append(indent > 0 ? "," : ", ");
                if (indent > 0) nl(b, indent, lvl + 1);
                w(b, l.get(k), indent, lvl + 1);
            }
            if (indent > 0) nl(b, indent, lvl);
            b.append(']');
        } else str(b, v.toString());
    }

    private static void str(StringBuilder b, String s) {
        b.append('"');
        for (int k = 0; k < s.length(); k++) {
            char c = s.charAt(k);
            switch (c) {
                case '"': b.append("\\\""); break;
                case '\\': b.append("\\\\"); break;
                case '\n': b.append("\\n"); break;
                case '\r': b.append("\\r"); break;
                case '\t': b.append("\\t"); break;
                default:
                    if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
                    else b.append(c);
            }
        }
        b.append('"');
    }
}
