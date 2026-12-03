package fr.cytech.chronocydera;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Le style GTK4 / libadwaita sombre (D.A. cosmique : nuit, or et ivoire du logo CYlvain) de l'app PC, refait à la main :
 * mêmes couleurs, police Ubuntu Sans, boxed-list, ActionRow, PreferencesGroup, AlertDialog, Toast, DropDown.
 */
final class Adw {
    // couleurs relevées sur les captures de l'app PC
    static final int BG = 0xFF0B0A12, CARD = 0xFF17151F, SEP = 0xFF2A2416, BTN = 0xFF221F2C, BTN_ON = 0xFF3A3448,
            DIALOG = 0xFF17151F, POPOVER = 0xFF17151F, FG = 0xFFF3EAD6, DIM = 0xFF9A9A9A,
            ACCENT = 0xFFD9A93B, ACCENT_FG = 0xFFF0CD6E, ACCENT_BG = 0xFF3A3220,
            SUCCESS = 0xFFF0CD6E, ERROR = 0xFFFF7B63, TOAST = 0xFF4A4A4A,
            BLUE = 0xFFD9A93B, ORANGE = 0xFF7FB2E5, PURPLE = 0xFFA58BE0, GREEN = 0xFF7FB2E5;  // or, céleste, violet cosmique

    private static final Map<String, Typeface> FONTS = new HashMap<>();
    private static Context app;

    static void init(Context c) { app = c.getApplicationContext(); }

    static float dpf(float v) { return v * app.getResources().getDisplayMetrics().density; }

    static int dp(float v) { return Math.round(dpf(v)); }

    /** Ubuntu Sans (police variable) à la graisse voulue ; mono = Ubuntu Sans Mono. */
    static Typeface font(int weight, boolean mono) {
        String key = (mono ? "m" : "s") + weight;
        Typeface t = FONTS.get(key);
        if (t != null) return t;
        try {
            String name = mono ? "ubuntu_sans_mono" : "ubuntu_sans";
            File f = new File(app.getCacheDir(), name + ".ttf");
            if (!f.isFile()) {
                int id = mono ? R.raw.ubuntu_sans_mono : R.raw.ubuntu_sans;
                try (InputStream in = app.getResources().openRawResource(id); FileOutputStream o = new FileOutputStream(f)) {
                    byte[] b = new byte[65536];
                    for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
                }
            }
            t = new Typeface.Builder(f).setFontVariationSettings("'wght' " + weight).build();
        } catch (Exception e) { t = null; }
        if (t == null) t = Typeface.create(mono ? Typeface.MONOSPACE : Typeface.SANS_SERIF, weight >= 600 ? Typeface.BOLD : Typeface.NORMAL);
        FONTS.put(key, t);
        return t;
    }

    /** EB Garamond (titres et chrono, comme l'app PC). Licence SIL OFL : res/raw/eb_garamond.ttf. */
    static Typeface garamond() {
        Typeface t = FONTS.get("garamond");
        if (t != null) return t;
        try {
            File f = new File(app.getCacheDir(), "eb_garamond.ttf");
            if (!f.isFile()) {
                try (InputStream in = app.getResources().openRawResource(R.raw.eb_garamond); FileOutputStream o = new FileOutputStream(f)) {
                    byte[] b = new byte[65536];
                    for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
                }
            }
            t = Typeface.createFromFile(f);
        } catch (Exception e) { t = Typeface.SERIF; }
        FONTS.put("garamond", t);
        return t;
    }

    static TextView label(Context c, String s, float sp, int color, int weight) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(font(weight, false));
        t.setIncludeFontPadding(false);
        return t;
    }

    static TextView heading(Context c, String s) { return label(c, s, 15, FG, 700); }

    static TextView caption(Context c, String s) { return label(c, s, 13, DIM, 400); }

    static GradientDrawable round(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dpf(radiusDp));
        return g;
    }

    static Drawable ripple(int color, float radiusDp) {
        GradientDrawable mask = round(Color.WHITE, radiusDp);
        return new RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), color == 0 ? null : round(color, radiusDp), mask);
    }

    static LinearLayout.LayoutParams lp(int w, int h) { return new LinearLayout.LayoutParams(w, h); }

    static LinearLayout.LayoutParams lp(int w, int h, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.topMargin = top;
        return p;
    }

    static LinearLayout vbox(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout hbox(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static ImageView icon(Context c, String name, int color, int sizeDp) {
        ImageView v = new ImageView(c);
        v.setImageDrawable(new Sym(name, color));
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return v;
    }

    /** Bouton icône (flat ou avec fond). */
    static FrameLayout iconButton(Context c, String icon, int bg, int fg, int sizeDp, boolean circular, View.OnClickListener l) {
        FrameLayout f = new FrameLayout(c);
        f.setBackground(ripple(bg, circular ? sizeDp / 2f : 6));
        ImageView i = new ImageView(c);
        i.setImageDrawable(new Sym(icon, fg));
        int is = sizeDp >= 64 ? 24 : 16;
        f.addView(i, new FrameLayout.LayoutParams(dp(is), dp(is), Gravity.CENTER));
        f.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        f.setOnClickListener(l);
        f.setClickable(true);
        return f;
    }

    static TextView button(Context c, String text, int bg, int fg, View.OnClickListener l) {
        TextView t = label(c, text, 15, fg, 700);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(16), dp(10), dp(16), dp(10));
        t.setBackground(ripple(bg, 6));
        t.setOnClickListener(l);
        return t;
    }

    static TextView pill(Context c, String text, int bg, int fg, View.OnClickListener l) {
        TextView t = button(c, text, bg, fg, l);
        t.setPadding(dp(28), dp(12), dp(28), dp(12));
        t.setBackground(ripple(bg, 999));
        return t;
    }

    // ---------- boxed-list / ActionRow / PreferencesGroup ----------
    static LinearLayout boxedList(Context c) {
        LinearLayout l = vbox(c);
        l.setBackground(round(CARD, 12));
        l.setClipToOutline(true);
        return l;
    }

    /** Ajoute une ligne à une boxed-list, avec le séparateur. */
    static void addRow(LinearLayout list, View row) {
        if (list.getChildCount() > 0) {
            View sep = new View(list.getContext());
            sep.setBackgroundColor(SEP);
            list.addView(sep, lp(-1, Math.max(1, dp(1))));
        }
        list.addView(row, lp(-1, -2));
    }

    static final class Row {
        final LinearLayout view, suffix;
        final TextView title, subtitle;

        Row(Context c, String title, String subtitle) {
            view = hbox(c);
            view.setMinimumHeight(dp(56));
            view.setPadding(dp(14), dp(8), dp(10), dp(8));
            LinearLayout txt = vbox(c);
            this.title = label(c, title, 15, FG, 400);
            this.title.setEllipsize(TextUtils.TruncateAt.END);
            this.title.setSingleLine(true);
            txt.addView(this.title);
            this.subtitle = label(c, subtitle == null ? "" : subtitle, 12, DIM, 400);
            this.subtitle.setVisibility(subtitle == null ? View.GONE : View.VISIBLE);
            txt.addView(this.subtitle, lp(-2, -2, dp(4)));
            view.addView(txt, new LinearLayout.LayoutParams(0, -2, 1));
            suffix = hbox(c);
            view.addView(suffix, lp(-2, -2));
        }

        Row prefix(View v) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(16), dp(16));
            p.rightMargin = dp(14);
            view.addView(v, 0, p);
            return this;
        }

        Row add(View v) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
            p.leftMargin = dp(6);
            suffix.addView(v, p);
            return this;
        }
    }

    static final class Group {
        final LinearLayout view, list;
        final TextView title, description;

        Group(Context c, String title, String description) {
            view = vbox(c);
            this.title = heading(c, title);
            view.addView(this.title);
            this.description = caption(c, description == null ? "" : description);
            this.description.setVisibility(description == null ? View.GONE : View.VISIBLE);
            view.addView(this.description, lp(-2, -2, dp(6)));
            list = boxedList(c);
            view.addView(list, lp(-1, -2, dp(12)));
        }

        void setDescription(String d) {
            description.setVisibility(d == null ? View.GONE : View.VISIBLE);
            if (d != null) description.setText(d);
        }
    }

    // ---------- StatusPage ----------
    static LinearLayout statusPage(Context c, String icon, String title, String desc) {
        LinearLayout l = vbox(c);
        l.setGravity(Gravity.CENTER);
        l.setPadding(dp(24), dp(24), dp(24), dp(24));
        ImageView i = new ImageView(c);
        i.setImageDrawable(new Sym(icon, 0x88FFFFFF));
        l.addView(i, new LinearLayout.LayoutParams(dp(96), dp(96)));
        TextView t = label(c, title, 24, FG, 800);
        t.setGravity(Gravity.CENTER);
        l.addView(t, lp(-2, -2, dp(28)));
        if (desc != null) {
            TextView d = label(c, desc, 15, FG, 400);
            d.setGravity(Gravity.CENTER);
            d.setLineSpacing(0, 1.25f);
            l.addView(d, lp(-2, -2, dp(12)));
        }
        return l;
    }

    // ---------- AlertDialog ----------
    interface Response { void on(String id); }

    static final class Alert {
        final Dialog d;
        final LinearLayout box, buttons;
        Response cb;

        Alert(Context c, String heading, String body) {
            d = new Dialog(c);
            d.requestWindowFeature(Window.FEATURE_NO_TITLE);
            box = vbox(c);
            box.setBackground(round(DIALOG, 14));
            box.setPadding(dp(24), dp(28), dp(24), dp(24));
            TextView h = label(c, heading, 20, FG, 800);
            h.setGravity(Gravity.CENTER);
            box.addView(h, lp(-1, -2));
            if (body != null) {
                TextView b = label(c, body, 15, FG, 400);
                b.setGravity(Gravity.CENTER);
                b.setLineSpacing(0, 1.2f);
                box.addView(b, lp(-1, -2, dp(12)));
            }
            buttons = hbox(c);
            d.setContentView(box);
            Window w = d.getWindow();
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setDimAmount(0.5f);
        }

        Alert extra(View v) {
            box.addView(v, lp(-1, -2, dp(18)));
            return this;
        }

        /** appearance : 0 = normal, 1 = suggested, 2 = destructive (comme Adw.ResponseAppearance). */
        Alert response(String id, String label, int appearance) {
            int bg = appearance == 1 ? ACCENT : BTN, fg = appearance == 2 ? ERROR : FG;
            TextView b = pill(box.getContext(), label, bg, fg, v -> { d.dismiss(); if (cb != null) cb.on(id); });
            b.setPadding(dp(12), dp(12), dp(12), dp(12));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
            if (buttons.getChildCount() > 0) p.leftMargin = dp(12);
            buttons.addView(b, p);
            return this;
        }

        void show(Response r) {
            cb = r;
            box.addView(buttons, lp(-1, -2, dp(24)));
            d.show();
            d.getWindow().setLayout(Math.min(dp(372), box.getResources().getDisplayMetrics().widthPixels - dp(24)), -2);
        }
    }

    /** Gtk.SpinButton : [ − valeur + ]. */
    static final class Spin {
        final LinearLayout view;
        final EditText edit;
        final int min, max, step;

        Spin(Context c, int min, int max, int step, int value) {
            this.min = min; this.max = max; this.step = step;
            view = hbox(c);
            view.setBackground(round(0x14FFFFFF, 8));
            edit = new EditText(c);
            edit.setInputType(InputType.TYPE_CLASS_NUMBER);
            edit.setText(String.valueOf(value));
            edit.setTextColor(FG);
            edit.setTextSize(16);
            edit.setTypeface(font(400, false));
            edit.setFontFeatureSettings("tnum");
            edit.setGravity(Gravity.CENTER);
            edit.setBackground(null);
            edit.setMinWidth(dp(44));
            edit.setPadding(dp(4), dp(8), dp(4), dp(8));
            edit.setSelectAllOnFocus(true);
            view.addView(edit, new LinearLayout.LayoutParams(0, -2, 1));
            view.addView(iconButton(c, "minus", 0, FG, 40, false, v -> set(get() - step)));
            view.addView(iconButton(c, "plus", 0, FG, 40, false, v -> set(get() + step)));
        }

        int get() {
            try { return Math.max(min, Math.min(max, Integer.parseInt(edit.getText().toString().trim()))); }
            catch (NumberFormatException e) { return min; }
        }

        void set(int v) { edit.setText(String.valueOf(Math.max(min, Math.min(max, v)))); }
    }

    // ---------- DropDown ----------
    interface Pick { void on(int i); }

    static final class DropDown {
        final LinearLayout view;
        final TextView text;
        List<String> items;
        int selected;
        Pick cb;

        DropDown(Context c, List<String> items, int selected, boolean bg, Pick cb) {
            this.items = items;
            this.selected = selected;
            this.cb = cb;
            view = hbox(c);
            view.setPadding(dp(10), 0, dp(8), 0);
            view.setMinimumHeight(dp(36));
            view.setBackground(ripple(bg ? BTN : 0, 6));
            text = label(c, "", 14, FG, 700);
            text.setSingleLine(true);
            text.setEllipsize(TextUtils.TruncateAt.END);
            view.addView(text, new LinearLayout.LayoutParams(-2, -2, 1));
            ImageView chev = icon(c, "pan-down", FG, 14);
            ((LinearLayout.LayoutParams) chev.getLayoutParams()).leftMargin = dp(8);
            view.addView(chev);
            view.setOnClickListener(v -> open());
            set(items, selected);
        }

        void set(List<String> items, int sel) {
            this.items = items;
            this.selected = sel;
            text.setText(sel >= 0 && sel < items.size() ? items.get(sel) : "");
        }

        void open() {
            Context c = view.getContext();
            LinearLayout box = vbox(c);
            box.setPadding(dp(6), dp(6), dp(6), dp(6));
            box.setBackground(round(POPOVER, 12));
            box.setElevation(dpf(8));
            PopupWindow pw = new PopupWindow(c);
            for (int i = 0; i < items.size(); i++) {
                final int k = i;
                LinearLayout r = hbox(c);
                r.setPadding(dp(12), 0, dp(12), 0);
                r.setMinimumHeight(dp(40));
                r.setBackground(ripple(0, 6));
                r.addView(label(c, items.get(i), 15, FG, 400), new LinearLayout.LayoutParams(0, -2, 1));
                ImageView chk = icon(c, "check", FG, 16);
                chk.setVisibility(i == selected ? View.VISIBLE : View.INVISIBLE);
                ((LinearLayout.LayoutParams) chk.getLayoutParams()).leftMargin = dp(16);
                r.addView(chk);
                r.setOnClickListener(v -> { pw.dismiss(); if (k != selected) { set(items, k); cb.on(k); } });
                box.addView(r, lp(-1, -2));
            }
            ScrollView sv = new ScrollView(c);
            sv.addView(box);
            pw.setContentView(sv);
            pw.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            pw.setWidth(Math.max(view.getWidth(), dp(180)));
            pw.setHeight(ViewGroup.LayoutParams.WRAP_CONTENT);
            pw.setFocusable(true);
            pw.setOutsideTouchable(true);
            pw.setElevation(dpf(8));
            pw.showAsDropDown(view, 0, dp(4));
        }
    }

    /** Popover de menu (Gio.Menu). */
    static void menu(View anchor, String[] items, Pick cb) {
        Context c = anchor.getContext();
        LinearLayout box = vbox(c);
        box.setPadding(dp(6), dp(6), dp(6), dp(6));
        box.setBackground(round(POPOVER, 12));
        PopupWindow pw = new PopupWindow(c);
        for (int i = 0; i < items.length; i++) {
            final int k = i;
            TextView t = label(c, items[i], 15, FG, 400);
            t.setPadding(dp(12), dp(12), dp(12), dp(12));
            t.setBackground(ripple(0, 6));
            t.setOnClickListener(v -> { pw.dismiss(); cb.on(k); });
            box.addView(t, lp(-1, -2));
        }
        pw.setContentView(box);
        pw.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        pw.setWidth(Math.min(dp(320), c.getResources().getDisplayMetrics().widthPixels - dp(16)));
        pw.setHeight(ViewGroup.LayoutParams.WRAP_CONTENT);
        pw.setFocusable(true);
        pw.setOutsideTouchable(true);
        pw.setElevation(dpf(8));
        pw.showAsDropDown(anchor, 0, dp(4), Gravity.END);
    }
}
