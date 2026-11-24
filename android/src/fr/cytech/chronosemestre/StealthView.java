package fr.cytech.chronosemestre;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import fr.cytech.chronosemestre.data.Tree;

import java.util.ArrayList;
import java.util.List;

import static fr.cytech.chronosemestre.Adw.*;

/**
 * Mode discret (stealth.py) : un faux terminal, mêmes écrans, mêmes textes et mêmes touches.
 * Sur téléphone, le clavier virtuel envoie chiffres / Entrée / Espace, et une rangée de touches
 * (façon Termux) donne Échap, Suppr, $, +, ², F12.
 */
final class StealthView extends LinearLayout {
    static final String HELP = "=== Aide ===\n\nMenus :\n  - Chiffres : choisir une option\n  - 0 / Échap : retour / quitter\n"
            + "  - ² : quitter proprement\n  - Espace : cacher / afficher les temps\n  - F12 : basculer vers l'interface normale\n\n"
            + "Dans le chrono :\n  - Entrée : start / pause (chaque pause = 1 ligne enregistrée)\n  - Espace : affiche / cache temps\n"
            + "  - Échap : retour sous-menu CM/TD/Annale\n  - Suppr : retour catégories\n  - $ : enlever X minutes (ligne 'adjust')\n"
            + "  - + : ajouter X minutes de travail non traqué\n  - ² : sauvegarde + quit\n\nEntrée pour revenir";

    interface Host {
        Tree tree();
        String sem();
        String sub();
        String part();
        boolean running();
        long today(String sub, String part);
        long todayCategory(String cat);
        long todayTotal();
        long current();
        void setSemester(String id);
        void select(String sub, String part, boolean autostart);
        void toggle();
        void pause();
        void add(int minutes);
        void subtract(int minutes);
        void switchToNormal();
        void quit();
    }

    private final Host h;
    private final TextView term;
    private final Handler loop = new Handler(Looper.getMainLooper());
    String screen = "sem";
    private int cat;
    private String subj;
    private boolean showTimes, cursorOn = true;
    private String promptBuf = "", promptKind = "sub";

    StealthView(Context c, Host host) {
        super(c);
        h = host;
        setOrientation(VERTICAL);
        setBackgroundColor(0xFF1E1E1E);
        TextView title = new TextView(c);
        int uid = Process.myUid() % 100000 - 10000;
        title.setText("u0_a" + Math.max(0, uid) + "@localhost: ~/Documents");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(14);
        title.setTypeface(font(700, false));
        title.setGravity(Gravity.CENTER);
        title.setBackgroundColor(0xFF2D2D2D);
        addView(title, new LayoutParams(-1, dp(44)));
        term = new TextView(c) {
            @Override public boolean onCheckIsTextEditor() { return true; }
            @Override public InputConnection onCreateInputConnection(EditorInfo out) {
                out.inputType = InputType.TYPE_NULL;
                out.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN;
                return new BaseInputConnection(this, false) {
                    @Override public boolean commitText(CharSequence t, int pos) {
                        for (int i = 0; i < t.length(); i++) key("", t.charAt(i));
                        return true;
                    }
                    @Override public boolean deleteSurroundingText(int a, int b) { key("BackSpace", (char) 0); return true; }
                };
            }
        };
        term.setTypeface(font(400, true));
        term.setTextColor(0xFFFFFFFF);
        term.setTextSize(13.5f);
        term.setPadding(dp(6), dp(4), dp(6), dp(4));
        term.setGravity(Gravity.TOP | Gravity.START);
        term.setFocusable(true);
        term.setFocusableInTouchMode(true);
        term.setOnClickListener(v -> showKeyboard());
        addView(term, new LayoutParams(-1, 0, 1));

        // rangée de touches supplémentaires (Termux)
        HorizontalScrollView hs = new HorizontalScrollView(c);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout keys = new LinearLayout(c);
        keys.setBackgroundColor(0xFF000000);
        String[][] k = {{"ESC", "Escape"}, {"SUPPR", "Delete"}, {"⌫", "BackSpace"}, {"␣", " "}, {"$", "$"}, {"+", "+"},
                {"²", "twosuperior"}, {"↵", "Return"}, {"F12", "F12"}, {"⌨", "kbd"}};
        for (String[] kk : k) {
            TextView b = new TextView(c);
            b.setText(kk[0]);
            b.setTextColor(0xFFFFFFFF);
            b.setTypeface(font(400, true));
            b.setTextSize(14);
            b.setGravity(Gravity.CENTER);
            b.setBackground(ripple(0, 0));
            b.setOnClickListener(v -> {
                String n = kk[1];
                if (n.equals("kbd")) showKeyboard();
                else if (n.length() == 1) key("", n.charAt(0));
                else key(n, (char) 0);
            });
            keys.addView(b, new LayoutParams(dp(56), dp(44)));
        }
        hs.addView(keys);
        addView(hs, new LayoutParams(-1, dp(44)));
        loop.postDelayed(tick, 250);
        loop.postDelayed(blink, 530);
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (isShown() && (screen.equals("chrono") || ((screen.equals("cats") || screen.equals("subj") || screen.equals("part")) && showTimes))) render();
            loop.postDelayed(this, 250);
        }
    };
    private final Runnable blink = new Runnable() {
        @Override public void run() {
            cursorOn = !cursorOn;
            if (isShown() && !screen.equals("chrono")) render();
            loop.postDelayed(this, 530);
        }
    };

    void showKeyboard() {
        term.requestFocus();
        InputMethodManager imm = getContext().getSystemService(InputMethodManager.class);
        imm.showSoftInput(term, 0);
    }

    /** À l'ouverture : si un chrono tourne, on retombe directement dessus. */
    void resetScreen() {
        if (h.running() && h.sub() != null) {
            List<Tree.Category> cs = cats();
            for (int i = 0; i < cs.size(); i++) if (cs.get(i).subjects.contains(h.sub())) cat = i;
            screen = "chrono";
        } else if (!screen.equals("chrono")) screen = "sem";
        render();
    }

    private List<Tree.Category> cats() {
        Tree t = h.tree();
        Tree.Semester s = t == null ? null : t.semester(h.sem());
        return s == null ? new ArrayList<>() : s.categories;
    }

    private List<String> parts() { return h.tree() == null ? new ArrayList<>() : h.tree().parts; }

    private void go(String s) {
        screen = s;
        showTimes = false;
        render();
    }

    private String cursor() { return cursorOn ? "█" : " "; }

    static String lineWithTime(String label, long sec) {
        String t = MainActivity.hms(sec);
        if (label.length() >= 28) return label + " " + t;
        StringBuilder b = new StringBuilder(label).append(' ');
        for (int i = label.length(); i < 28; i++) b.append('.');
        return b.append(' ').append(t).toString();
    }

    void render() {
        List<String> L = new ArrayList<>();
        boolean show = showTimes;
        List<Tree.Category> cs = cats();
        switch (screen) {
            case "sem": {
                L.add("=== Choix Semestre ===");
                Tree t = h.tree();
                if (t != null) for (int i = 0; i < t.semesters.size(); i++) {
                    Tree.Semester s = t.semesters.get(i);
                    L.add((i + 1) + ". " + (s.label == null ? s.id : s.label));
                }
                L.add("0. Quitter");
                L.add("Choix : " + cursor());
                break;
            }
            case "cats": {
                L.add("=== Catégories ===");
                for (int i = 0; i < cs.size(); i++) {
                    String lab = (i + 1) + ". " + cs.get(i).name;
                    L.add(show ? lineWithTime(lab, h.todayCategory(cs.get(i).name)) : lab);
                }
                int n = cs.size();
                L.add((n + 1) + ". Aide");
                L.add(show ? lineWithTime((n + 2) + ". Total général", h.todayTotal()) : (n + 2) + ". Total général");
                L.add("9. Changer semestre");
                L.add("0. Quitter");
                L.add("Choix : " + cursor());
                break;
            }
            case "subj": {
                Tree.Category c = cs.get(Math.min(cat, cs.size() - 1));
                L.add("=== " + c.name + " ===");
                for (int i = 0; i < c.subjects.size(); i++) {
                    String lab = (i + 1) + ". " + c.subjects.get(i);
                    L.add(show ? lineWithTime(lab, h.today(c.subjects.get(i), null)) : lab);
                }
                if (show) {
                    L.add(lineWithTime("*. Total " + c.name, h.todayCategory(c.name)));
                    L.add(lineWithTime("*. Total général", h.todayTotal()));
                }
                L.add("0. Retour");
                L.add("Choix : " + cursor());
                break;
            }
            case "part": {
                Tree.Category c = cs.get(Math.min(cat, cs.size() - 1));
                L.add("=== " + subj + "/" + c.name + " ===");
                List<String> ps = parts();
                for (int i = 0; i < ps.size(); i++) {
                    String lab = (i + 1) + ". " + ps.get(i);
                    L.add(show ? lineWithTime(lab, h.today(subj, ps.get(i))) : lab);
                }
                int n = ps.size();
                String[] ex = {"Total matière", "Total catégorie", "Total général"};
                long[] ev = {h.today(subj, null), h.todayCategory(c.name), h.todayTotal()};
                for (int j = 0; j < 3; j++) L.add(show ? lineWithTime((n + 1 + j) + ". " + ex[j], ev[j]) : (n + 1 + j) + ". " + ex[j]);
                L.add("0. Retour");
                L.add("Choix : " + cursor());
                break;
            }
            case "chrono":
                L.add("");
                L.add(h.running() ? "▸" : "▪");
                L.add(show ? h.sub() + " " + h.part() + " " + MainActivity.hms(h.current()) : "");
                break;
            case "prompt":
                L.add("");
                L.add(h.running() ? "▸" : "▪");
                L.add("");
                L.add((promptKind.equals("add") ? "Ajouter" : "Enlever") + " combien de minutes ? " + promptBuf + cursor());
                break;
            case "help":
                L.add(HELP);
                break;
        }
        term.setText(String.join("\n", L));
    }

    /** Touches matérielles (clavier Bluetooth / émulateur). */
    boolean onKey(int code, KeyEvent e) {
        String name;
        switch (code) {
            case KeyEvent.KEYCODE_ENTER: case KeyEvent.KEYCODE_NUMPAD_ENTER: name = "Return"; break;
            case KeyEvent.KEYCODE_ESCAPE: case KeyEvent.KEYCODE_BACK: name = "Escape"; break;
            case KeyEvent.KEYCODE_DEL: name = "BackSpace"; break;
            case KeyEvent.KEYCODE_FORWARD_DEL: name = "Delete"; break;
            case KeyEvent.KEYCODE_F12: name = "F12"; break;
            default: name = "";
        }
        if (e.isCtrlPressed() && code == KeyEvent.KEYCODE_Q) name = "twosuperior";
        char ch = (char) e.getUnicodeChar();
        if (name.isEmpty() && ch == 0) return false;
        key(name, ch);
        return true;
    }

    void key(String name, char ch) {
        if (ch == '²') name = "twosuperior";
        if (ch == '\n') name = "Return";
        if (name.equals("F12")) { h.switchToNormal(); return; }
        if (name.equals("twosuperior")) { h.quit(); return; }
        switch (screen) {
            case "sem": keySem(name, ch); break;
            case "cats": keyCats(name, ch); break;
            case "subj": keySubj(name, ch); break;
            case "part": keyPart(name, ch); break;
            case "chrono": keyChrono(name, ch); break;
            case "prompt": keyPrompt(name, ch); break;
            case "help": if (name.equals("Return") || name.equals("Escape")) screen = "cats"; break;
        }
        cursorOn = true;
        render();
    }

    private static int digit(char ch) { return ch >= '0' && ch <= '9' ? ch - '0' : -1; }

    private void keySem(String name, char ch) {
        Tree t = h.tree();
        int n = t == null ? 0 : t.semesters.size(), d = digit(ch);
        if (d == 0 || name.equals("Escape")) h.quit();
        else if (d >= 1 && d <= n) { h.setSemester(t.semesters.get(d - 1).id); go("cats"); }
    }

    private void keyCats(String name, char ch) {
        int n = cats().size(), d = digit(ch);
        if (ch == ' ') showTimes = !showTimes;
        else if (d == 9) go("sem");
        else if (d == 0 || name.equals("Escape")) h.quit();
        else if (d >= 1 && d <= n) { cat = d - 1; go("subj"); }
        else if (d == n + 1) go("help");
        else if (d == n + 2) showTimes = true;
    }

    private void keySubj(String name, char ch) {
        List<String> subs = cats().get(cat).subjects;
        int d = digit(ch);
        if (ch == ' ') showTimes = !showTimes;
        else if (d == 9) go("sem");
        else if (d == 0 || name.equals("Escape")) go("cats");
        else if (d >= 1 && d <= subs.size()) { subj = subs.get(d - 1); go("part"); }
    }

    private void keyPart(String name, char ch) {
        List<String> ps = parts();
        int d = digit(ch);
        if (ch == ' ' || (d > ps.size() && d <= ps.size() + 3)) showTimes = !showTimes;
        else if (d == 9) go("sem");
        else if (d == 0 || name.equals("Escape")) go("subj");
        else if (d >= 1 && d <= ps.size()) { h.select(subj, ps.get(d - 1), false); go("chrono"); }
    }

    private void keyChrono(String name, char ch) {
        if (name.equals("Return")) h.toggle();
        else if (ch == ' ') showTimes = !showTimes;
        else if (name.equals("BackSpace") || name.equals("Delete")) { h.pause(); go("cats"); }
        else if (name.equals("Escape")) { h.pause(); subj = h.sub(); go("part"); }
        else if (ch == '$' || ch == '+') { promptBuf = ""; promptKind = ch == '+' ? "add" : "sub"; screen = "prompt"; }
    }

    private void keyPrompt(String name, char ch) {
        if (name.equals("Return")) {
            try {
                int n = Integer.parseInt(promptBuf.isEmpty() ? "0" : promptBuf);
                if (promptKind.equals("add")) h.add(n); else h.subtract(n);
            } catch (NumberFormatException ignored) { }
            screen = "chrono";
        } else if (name.equals("Escape")) screen = "chrono";
        else if (name.equals("BackSpace")) { if (!promptBuf.isEmpty()) promptBuf = promptBuf.substring(0, promptBuf.length() - 1); }
        else if (digit(ch) >= 0) promptBuf += ch;
    }
}
