package fr.cytech.chronocydera;

import org.json.JSONObject;

import java.io.OutputStream;
import java.net.CookieHandler;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.HttpCookie;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Preuve d'accès à la boîte CY, comme Cydera et chrono_cydera/messagerie.py : chaîne SSO
 * (mail.etu.cyu.fr → IdP Shibboleth → CAS) avec l'identifiant ENT jusqu'au cookie ZM_AUTH_TOKEN, puis
 * GetInfoRequest (SOAP JSON) → identifiant interne Zimbra. Le mot de passe ne sert qu'à cette connexion.
 */
final class Messagerie {
    static final String HOST = "mail.etu.cyu.fr";
    private static final String UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36";

    static final class Identite { String id = "", email = "", prenom = "", nom = ""; }

    private static final class Page { URL url; String body; }

    private static final class Form {
        String action = "";
        boolean get, password;
        final List<String[]> fields = new ArrayList<>();
        final List<String[]> submits = new ArrayList<>();
    }

    private static final Pattern FORM = Pattern.compile("<form\\b([^>]*)>(.*?)</form", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern TAG = Pattern.compile("<(input|button)\\b([^>]*)>", Pattern.CASE_INSENSITIVE);
    private static final Pattern ATTR = Pattern.compile("([a-zA-Z_:][-a-zA-Z0-9_:.]*)\\s*(?:=\\s*(\"([^\"]*)\"|'([^']*)'|([^\\s>]+)))?");

    private static String attr(String tag, String name) {
        Matcher m = ATTR.matcher(tag);
        while (m.find()) {
            if (!m.group(1).equalsIgnoreCase(name)) continue;
            String v = m.group(3) != null ? m.group(3) : m.group(4) != null ? m.group(4) : m.group(5);
            return v == null ? "" : unescape(v);
        }
        return null;
    }

    private static String unescape(String s) {
        StringBuilder b = new StringBuilder();
        Matcher m = Pattern.compile("&(#x[0-9a-fA-F]+|#[0-9]+|amp|lt|gt|quot|apos);").matcher(s);
        int last = 0;
        while (m.find()) {
            b.append(s, last, m.start());
            String e = m.group(1);
            if (e.startsWith("#x")) b.appendCodePoint(Integer.parseInt(e.substring(2), 16));
            else if (e.startsWith("#")) b.appendCodePoint(Integer.parseInt(e.substring(1)));
            else b.append(e.equals("amp") ? "&" : e.equals("lt") ? "<" : e.equals("gt") ? ">" : e.equals("quot") ? "\"" : "'");
            last = m.end();
        }
        return b.append(s.substring(last)).toString();
    }

    private static Form pick(String html) {
        List<Form> forms = new ArrayList<>();
        Matcher fm = FORM.matcher(html);
        while (fm.find()) {
            Form f = new Form();
            String a = attr(fm.group(1), "action"), meth = attr(fm.group(1), "method");
            f.action = a == null ? "" : a;
            f.get = meth != null && meth.equalsIgnoreCase("get");
            Matcher tm = TAG.matcher(fm.group(2));
            while (tm.find()) {
                String t = tm.group(2), name = attr(t, "name"), val = attr(t, "value");
                if (val == null) val = "";
                if (tm.group(1).equalsIgnoreCase("button")) {
                    String ty = attr(t, "type");
                    if (name != null && (ty == null || ty.equalsIgnoreCase("submit"))) f.submits.add(new String[]{name, val});
                    continue;
                }
                String ty = attr(t, "type");
                ty = ty == null ? "text" : ty.toLowerCase();
                if (ty.equals("password")) f.password = true;
                if (name == null) continue;
                if (ty.equals("submit")) { f.submits.add(new String[]{name, val}); continue; }
                if (ty.equals("button") || ty.equals("image") || ty.equals("reset")) continue;
                if ((ty.equals("checkbox") || ty.equals("radio")) && attr(t, "checked") == null) continue;
                f.fields.add(new String[]{name, val});
            }
            // bouton « accepter » du consentement de l'IdP (_eventId_proceed), jamais un « Reject »
            boolean has = false;
            for (String[] x : f.fields) has |= x[0].equals("_eventId_proceed");
            if (!has) {
                String[] b = null;
                for (String[] s : f.submits) if (s[0].equals("_eventId_proceed")) { b = s; break; }
                if (b == null) for (String[] s : f.submits) if (!s[0].contains("Reject")) { b = s; break; }
                if (b != null) f.fields.add(b);
            }
            forms.add(f);
        }
        for (Form f : forms) if (f.password) return f;
        for (Form f : forms) if (!f.fields.isEmpty()) return f;
        return null;
    }

    private static Page open(URL u, String post) throws Exception {
        HttpURLConnection c = (HttpURLConnection) u.openConnection();
        c.setInstanceFollowRedirects(true);
        c.setConnectTimeout(25000);
        c.setReadTimeout(25000);
        c.setRequestProperty("User-Agent", UA);
        if (post != null) {
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            try (OutputStream o = c.getOutputStream()) { o.write(post.getBytes(StandardCharsets.UTF_8)); }
        }
        int code = c.getResponseCode();
        Page p = new Page();
        p.body = Classement.read(code >= 400 ? c.getErrorStream() : c.getInputStream());
        p.url = c.getURL();
        c.disconnect();
        return p;
    }

    private static String cookie(CookieManager cm, String name) {
        for (HttpCookie k : cm.getCookieStore().getCookies())
            if (k.getName().equals(name) && !k.getValue().isEmpty()) return k.getValue();
        return null;
    }

    static synchronized Identite identite(String user, String pass) throws Exception {
        CookieManager cm = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        CookieHandler prev = CookieHandler.getDefault();
        CookieHandler.setDefault(cm);
        try {
            Page page;
            try {
                page = open(new URL("https://" + HOST + "/"), null);
                boolean posted = false;
                for (int i = 0; i < 10 && cookie(cm, "ZM_AUTH_TOKEN") == null; i++) {
                    Form f = pick(page.body);
                    if (f == null) throw new Classement.Erreur("étape de connexion inattendue (" + page.url.getHost() + ", pas de formulaire)");
                    if (f.password) {
                        if (posted) throw new Classement.Erreur("identifiant ou mot de passe ENT refusé");
                        posted = true;
                        for (String[] x : f.fields) {
                            if (x[0].equals("username") || x[0].equals("j_username")) x[1] = user;
                            else if (x[0].equals("password") || x[0].equals("j_password")) x[1] = pass;
                        }
                    }
                    StringBuilder data = new StringBuilder();
                    for (String[] x : f.fields) {
                        if (data.length() > 0) data.append('&');
                        data.append(URLEncoder.encode(x[0], "UTF-8")).append('=').append(URLEncoder.encode(x[1], "UTF-8"));
                    }
                    URL action = f.action.isEmpty() ? page.url : new URL(page.url, f.action);
                    page = f.get ? open(new URL(action + (action.toString().contains("?") ? "&" : "?") + data), null)
                            : open(action, data.toString());
                }
            } catch (Classement.Erreur e) {
                throw e;
            } catch (Exception e) {      // réseau ou page inattendue : message court, jamais le mot de passe
                throw new Classement.Erreur("messagerie injoignable : " + e.getClass().getSimpleName());
            }
            String tok = cookie(cm, "ZM_AUTH_TOKEN");
            if (tok == null) throw new Classement.Erreur("trop d'étapes de connexion");
            JSONObject body = new JSONObject()
                    .put("Header", new JSONObject().put("context", new JSONObject().put("_jsns", "urn:zimbra").put("authToken", tok)))
                    .put("Body", new JSONObject().put("GetInfoRequest", new JSONObject().put("_jsns", "urn:zimbraAccount").put("sections", "attrs")));
            HttpURLConnection c = (HttpURLConnection) new URL("https://" + HOST + "/service/soap/GetInfoRequest").openConnection();
            c.setConnectTimeout(25000);
            c.setReadTimeout(25000);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            try (OutputStream o = c.getOutputStream()) { o.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
            JSONObject r = new JSONObject(Classement.read(c.getInputStream()));
            JSONObject info = r.optJSONObject("Body") == null ? null : r.getJSONObject("Body").optJSONObject("GetInfoResponse");
            if (info == null || info.optString("id").isEmpty()) throw new Classement.Erreur("profil de la messagerie illisible");
            JSONObject attrs = info.optJSONObject("attrs") == null ? new JSONObject() : info.getJSONObject("attrs").optJSONObject("_attrs");
            if (attrs == null) attrs = new JSONObject();
            Identite me = new Identite();
            me.id = info.getString("id");
            me.email = info.optString("name").toLowerCase();
            String gn = attrs.optString("givenName").trim(), sn = attrs.optString("sn").trim();
            if (!gn.isEmpty() && !sn.isEmpty()) { me.prenom = gn; me.nom = sn; }
            else {
                String[] n = splitNom(attrs.optString("displayName", attrs.optString("cn")).trim());
                if (n != null) { me.prenom = n[0]; me.nom = n[1]; }
            }
            return me;
        } finally {
            CookieHandler.setDefault(prev);
        }
    }

    /** « Théo MAYNADIER » → Théo / Maynadier : les mots en capitales forment le nom. */
    static String[] splitNom(String full) {
        String[] w = full.split("\\s+");
        List<String> up = new ArrayList<>(), rest = new ArrayList<>();
        for (String x : w) {
            if (x.isEmpty()) continue;
            boolean letters = x.chars().anyMatch(Character::isLetter);
            (letters && x.toUpperCase().equals(x) ? up : rest).add(x);
        }
        String p, n;
        if (!up.isEmpty() && !rest.isEmpty()) { p = String.join(" ", rest); n = String.join(" ", up); }
        else if (w.length >= 2) { p = String.join(" ", java.util.Arrays.copyOf(w, w.length - 1)); n = w[w.length - 1]; }
        else return null;
        return new String[]{capWords(p), capWords(n)};
    }

    private static String capWords(String s) {
        StringBuilder b = new StringBuilder();
        for (String m : s.split(" ")) {
            if (b.length() > 0) b.append(' ');
            StringBuilder mb = new StringBuilder();
            for (String w : m.split("-", -1)) {
                if (mb.length() > 0) mb.append('-');
                if (!w.isEmpty()) mb.append(w.substring(0, 1).toUpperCase()).append(w.substring(1).toLowerCase());
            }
            b.append(mb);
        }
        return b.toString();
    }

    static String preuve(String zimbraId) throws Exception {
        byte[] d = MessageDigest.getInstance("SHA-256").digest(("cydera-v1:" + zimbraId).getBytes(StandardCharsets.UTF_8));
        StringBuilder b = new StringBuilder();
        for (byte x : d) b.append(String.format("%02x", x));
        return b.toString();
    }
}
