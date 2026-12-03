package fr.cytech.chronocydera;

import android.content.Context;
import android.content.res.ColorStateList;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import fr.cytech.chronocydera.data.Session;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static fr.cytech.chronocydera.Adw.*;

/** Onglet Classement = classement_view.py : connexion par la messagerie CY, classement, réglages, envoi auto. */
final class ClassementPage extends FrameLayout {
    static final long PUSH_EVERY_MS = 15 * 60_000, PUSH_MIN_GAP_MS = 60_000;

    interface Host { List<Session> sessionsForPush(); long dataPrint(); void toast(String msg); }

    private final Host host;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private final View hiddenPage;
    private final ScrollView login, board;
    private final EditText userE, passE;
    private final TextView loginBtn, loginErr, rangeLbl, accTitle, accSub;
    private final LinearLayout list;
    private final TextView[] periodBtns = new TextView[Classement.PERIODES.length];
    private final List<Switch> switches = new ArrayList<>();
    private final DropDown nomDd;
    private final EditText pseudoE, depuisE;
    private final LinearLayout pseudoRow;
    private String period = "week";
    private LocalDate anchor = LocalDate.now();
    private boolean hidden, loading, pushing, filling;
    private long lastPush, pushedPrint = Long.MIN_VALUE;

    ClassementPage(Context c, Host host) {
        super(c);
        this.host = host;
        hiddenPage = statusPage(c, "view-conceal", "Classement masqué — Espace pour afficher", null);
        addView(hiddenPage, new LayoutParams(-1, -1));

        // ---------- connexion ----------
        login = new ScrollView(c);
        LinearLayout lc = vbox(c);
        lc.setGravity(Gravity.CENTER_HORIZONTAL);
        lc.setPadding(dp(24), dp(24), dp(24), dp(24));
        login.addView(lc);
        ImageView logo = new ImageView(c);
        logo.setImageResource(R.drawable.cylvain_emblem);
        lc.addView(logo, new LinearLayout.LayoutParams(dp(120), dp(120)));
        TextView t = label(c, "Classement Cydera", 24, FG, 800);
        lc.addView(t, lp(-2, -2, dp(18)));
        TextView d = label(c, "Tes amis sur Cydera verront ton temps de révision. Connecte-toi avec ton identifiant ENT, "
                + "comme dans Cydera : le mot de passe sert juste à prouver que la boîte CY est à toi, il n'est pas gardé.", 15, FG, 400);
        d.setGravity(Gravity.CENTER);
        d.setLineSpacing(0, 1.25f);
        lc.addView(d, lp(-2, -2, dp(12)));
        LinearLayout fields = boxedList(c);
        userE = entry(c, "Identifiant ENT", false);
        passE = entry(c, "Mot de passe ENT", true);
        passE.setImeOptions(EditorInfo.IME_ACTION_DONE);
        passE.setOnEditorActionListener((v, a, e) -> { doLogin(); return true; });
        addRow(fields, userE);
        addRow(fields, passE);
        lc.addView(fields, lp(-1, -2, dp(20)));
        loginBtn = pill(c, "Se connecter", ACCENT, 0xFF1A1305, v -> doLogin());
        lc.addView(loginBtn, lp(-2, -2, dp(18)));
        loginErr = label(c, "", 13, ERROR, 400);
        loginErr.setGravity(Gravity.CENTER);
        loginErr.setVisibility(GONE);
        lc.addView(loginErr, lp(-2, -2, dp(12)));
        addView(login, new LayoutParams(-1, -1));

        // ---------- classement ----------
        board = new ScrollView(c);
        LinearLayout col = vbox(c);
        col.setPadding(dp(12), dp(12), dp(12), dp(24));
        board.addView(col);
        LinearLayout row1 = hbox(c);
        LinearLayout seg = hbox(c);
        seg.setBackground(round(BTN, 6));
        seg.setClipToOutline(true);
        for (int i = 0; i < Classement.PERIODES.length; i++) {
            final String key = Classement.PERIODES[i][0];
            TextView b = label(c, Classement.PERIODES[i][1], 13, FG, 700);
            b.setGravity(Gravity.CENTER);
            b.setSingleLine(true);
            b.setOnClickListener(v -> { period = key; anchor = LocalDate.now(); refresh(); });
            periodBtns[i] = b;
            if (i > 0) { View s = new View(c); s.setBackgroundColor(BG); seg.addView(s, lp(dp(1), -1)); }
            seg.addView(b, new LinearLayout.LayoutParams(0, dp(36), 1));
        }
        row1.addView(seg, new LinearLayout.LayoutParams(0, dp(36), 1));
        LinearLayout nav = hbox(c);
        nav.setBackground(round(BTN, 6));
        nav.setClipToOutline(true);
        nav.addView(iconButton(c, "prev", 0, FG, 36, false, v -> { anchor = Classement.decale(period, anchor, -1); refresh(); }));
        nav.addView(iconButton(c, "next", 0, FG, 36, false, v -> { anchor = Classement.decale(period, anchor, 1); refresh(); }));
        LinearLayout.LayoutParams np = lp(-2, dp(36));
        np.leftMargin = dp(8);
        row1.addView(nav, np);
        col.addView(row1, lp(-1, -2));
        rangeLbl = label(c, "", 15, DIM, 400);
        col.addView(rangeLbl, lp(-1, -2, dp(12)));
        list = boxedList(c);
        col.addView(list, lp(-1, -2, dp(10)));

        Group g = new Group(c, "Ce que voient les autres", "Tout ce qui est désactivé n'est jamais envoyé.");
        String[][] sw = {{"participe", "Participer au classement", "Désactivé : le serveur efface tes données"},
                {"profil_public", "Profil visible", null}, {"total", "Temps total", null}, {"matieres", "Temps par matière", null},
                {"horaires", "Heures de travail", "Répartition sur la journée"}, {"serie", "Série de jours", null},
                {"compter_manuel", "Compter les ajouts manuels", "Minutes ajoutées ou retirées à la main"}};
        for (String[] x : sw) {
            Row r = new Row(c, x[1], x[2]);
            Switch s = new Switch(c);
            s.setTag(x[0]);
            int[][] st = {{android.R.attr.state_checked}, {}};
            s.setThumbTintList(new ColorStateList(st, new int[]{0xFFFFFFFF, 0xFFDDDDDD}));
            s.setTrackTintList(new ColorStateList(st, new int[]{ACCENT, BTN_ON}));
            s.setOnCheckedChangeListener((v, on) -> onSetting());
            switches.add(s);
            r.add(s);
            addRow(g.list, r.view);
        }
        Row nr = new Row(c, "Nom affiché", null);
        List<String> noms = new ArrayList<>();
        for (String[] n : Classement.NOMS) noms.add(n[1]);
        nomDd = new DropDown(c, noms, 1, true, i -> onSetting());
        nr.add(nomDd.view);
        addRow(g.list, nr.view);
        pseudoE = entry(c, "Pseudo", false);
        pseudoE.setOnFocusChangeListener((v, f) -> { if (!f) onSetting(); });
        pseudoE.setOnEditorActionListener((v, a, e) -> { onSetting(); closeKeyboard(v); return true; });
        pseudoRow = hbox(c);
        pseudoRow.addView(pseudoE, new LinearLayout.LayoutParams(-1, -2));
        addRow(g.list, pseudoRow);
        depuisE = entry(c, "Compter à partir du (AAAA-MM-JJ)", false);
        depuisE.setOnFocusChangeListener((v, f) -> { if (!f) onSetting(); });
        depuisE.setOnEditorActionListener((v, a, e) -> { onSetting(); closeKeyboard(v); return true; });
        addRow(g.list, depuisE);
        col.addView(g.view, lp(-1, -2, dp(24)));

        Group acc = new Group(c, "Compte", null);
        Row ar = new Row(c, "", "");
        accTitle = ar.title;
        accSub = ar.subtitle;
        addRow(acc.list, ar.view);
        LinearLayout btns = hbox(c);
        btns.setPadding(dp(14), dp(8), dp(14), dp(12));
        btns.addView(button(c, "Envoyer maintenant", BTN, FG, v -> push(true)));
        View sp = new View(c);
        btns.addView(sp, new LinearLayout.LayoutParams(0, 1, 1));
        btns.addView(button(c, "Se déconnecter", 0xFF5A2A26, FG, v -> { Classement.logout(); show(); }));
        addRow(acc.list, btns);
        col.addView(acc.view, lp(-1, -2, dp(24)));
        addView(board, new LayoutParams(-1, -1));
        fill();
        show();
    }

    private static EditText entry(Context c, String hint, boolean password) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setHintTextColor(DIM);
        e.setTextColor(FG);
        e.setSingleLine(true);
        e.setBackground(null);
        e.setPadding(dp(14), dp(14), dp(14), dp(14));
        e.setInputType(password ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        e.setTypeface(font(400, false));       // après setInputType : un champ mot de passe repasse sinon en police mono
        return e;
    }

    private static void closeKeyboard(TextView v) {
        v.clearFocus();
        v.getContext().getSystemService(android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(v.getWindowToken(), 0);
    }

    private interface Work<T> { T run() throws Exception; }
    private interface Done<T> { void on(T r, String err); }

    private <T> void async(Work<T> w, Done<T> d) {
        bg.execute(() -> {
            T r = null;
            String err = null;
            try { r = w.run(); } catch (Exception e) { err = e instanceof Classement.Erreur ? e.getMessage() : "erreur : " + e.getClass().getSimpleName(); }
            final T fr = r;
            final String fe = err;
            h.post(() -> d.on(fr, fe));
        });
    }

    // ---------- connexion ----------
    private void doLogin() {
        String u = userE.getText().toString().trim(), p = passE.getText().toString();
        if (u.isEmpty() || p.isEmpty()) return;
        passE.setText("");                 // le mot de passe ne reste pas dans l'interface
        closeKeyboard(passE);
        loginBtn.setEnabled(false);
        loginBtn.setText("Connexion à la messagerie…");
        loginErr.setVisibility(GONE);
        async(() -> { Classement.inscrire(u, p); return true; }, (r, err) -> {
            loginBtn.setEnabled(true);
            loginBtn.setText("Se connecter");
            if (err != null) { loginErr.setText(err); loginErr.setVisibility(VISIBLE); return; }
            fill();
            show();
            push(true);
        });
    }

    // ---------- réglages ----------
    private void fill() {
        filling = true;
        for (Switch s : switches) s.setChecked(Classement.bool((String) s.getTag()));
        String mode = Classement.p().getString("nom_affiche", "initiale");
        int i = 1;
        for (int k = 0; k < Classement.NOMS.length; k++) if (Classement.NOMS[k][0].equals(mode)) i = k;
        nomDd.set(nomDd.items, i);
        pseudoE.setText(Classement.p().getString("pseudo", ""));
        pseudoRow.setVisibility(mode.equals("pseudo") ? VISIBLE : GONE);
        depuisE.setText(Classement.p().getString("depuis", ""));
        filling = false;
        accountLine();
    }

    private void onSetting() {
        if (filling) return;
        android.content.SharedPreferences.Editor e = Classement.p().edit();
        for (Switch s : switches) e.putBoolean((String) s.getTag(), s.isChecked());
        String mode = Classement.NOMS[nomDd.selected][0];
        e.putString("nom_affiche", mode);
        String ps = pseudoE.getText().toString().trim();
        e.putString("pseudo", ps.length() > 40 ? ps.substring(0, 40) : ps);
        String dep = depuisE.getText().toString().trim();
        try { if (!dep.isEmpty()) LocalDate.parse(dep); e.putString("depuis", dep); }
        catch (RuntimeException x) { host.toast("Date invalide : écris-la AAAA-MM-JJ"); }
        e.apply();
        pseudoRow.setVisibility(mode.equals("pseudo") ? VISIBLE : GONE);
        push(true);
    }

    private void accountLine() {
        if (!Classement.connected()) return;
        accTitle.setText(Classement.p().getString("email", ""));
        String last = lastPush == 0 ? "jamais" : java.time.Instant.ofEpochMilli(lastPush).atZone(java.time.ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("HH:mm"));
        accSub.setText("Dernier envoi : " + last + " · nom : " + Classement.nomAffiche());
        accSub.setVisibility(VISIBLE);
    }

    // ---------- classement ----------
    void refresh() {
        for (int i = 0; i < periodBtns.length; i++)
            periodBtns[i].setBackground(ripple(Classement.PERIODES[i][0].equals(period) ? BTN_ON : 0, 0));
        if (!Classement.connected() || loading) return;
        loading = true;
        String per = period;
        LocalDate a = anchor;
        async(() -> Classement.top(per, a), (r, err) -> {
            loading = false;
            list.removeAllViews();
            if (err != null) { rangeLbl.setText(err); return; }
            rangeLbl.setText("Du " + r.optString("from") + " au " + r.optString("to"));
            JSONArray es = r.optJSONArray("entries");
            if (es == null || es.length() == 0) {
                addRow(list, new Row(getContext(), "Le cosmos est encore silencieux sur cette période", null).view);
                return;
            }
            String me = Classement.myId();
            for (int i = 0; i < es.length(); i++) {
                JSONObject e = es.optJSONObject(i);
                if (e == null) continue;
                boolean mine = e.optString("id").equals(me);
                Row row = new Row(getContext(), (i + 1) + ".  " + e.optString("name", "?") + (e.optBoolean("verified") ? "  ✓" : ""),
                        mine ? (i == 0 ? "toi ✦" : "toi") : null);
                if (mine) row.title.setTextColor(ACCENT_FG);
                TextView v = label(getContext(), MainActivity.fmtShort(e.optLong("secs")), 15, mine ? ACCENT_FG : FG, 700);
                row.add(v);
                addRow(list, row.view);
            }
        });
    }

    // ---------- envoi ----------
    /** Appelé toutes les ~3 s : envoie après un changement (1 min d'écart minimum) ou toutes les 15 min. */
    void maybePush() {
        if (!Classement.connected() || pushing) return;
        long gap = System.currentTimeMillis() - lastPush, fp = host.dataPrint();
        if ((fp != pushedPrint && gap > PUSH_MIN_GAP_MS) || gap > PUSH_EVERY_MS) push(false);
    }

    void push(boolean force) {
        if (!Classement.connected() || (pushing && !force)) return;
        pushing = true;
        List<Session> ss = new ArrayList<>(host.sessionsForPush());
        long fp = host.dataPrint();
        async(() -> { Classement.push(ss); return true; }, (r, err) -> {
            pushing = false;
            lastPush = System.currentTimeMillis();    // même en cas d'échec : pas de rafale de requêtes
            if (err != null) {
                if (err.contains("non connecté")) { Classement.logout(); show(); }
                if (force) host.toast("Classement : " + err);
                return;
            }
            pushedPrint = fp;
            accountLine();
            if (getVisibility() == VISIBLE && board.getVisibility() == VISIBLE) refresh();
        });
    }

    // ---------- affichage ----------
    private void show() {
        boolean on = Classement.connected();
        hiddenPage.setVisibility(hidden ? VISIBLE : GONE);
        login.setVisibility(!hidden && !on ? VISIBLE : GONE);
        board.setVisibility(!hidden && on ? VISIBLE : GONE);
        if (on && !hidden) { accountLine(); refresh(); }
    }

    void onShown() { show(); }

    void setHidden(boolean v) { hidden = v; show(); }
}
