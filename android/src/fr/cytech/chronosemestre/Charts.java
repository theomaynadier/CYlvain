package fr.cytech.chronosemestre;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Les graphiques Cairo de stats.py (VBars, HBars, Heatmap), même dessin ; le tooltip s'ouvre au toucher. */
final class Charts {
    static final String[] MONTHS = {"janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août",
            "septembre", "octobre", "novembre", "décembre"};
    static final String[] DAYS = {"lun", "mar", "mer", "jeu", "ven", "sam", "dim"};

    /** stats.fmt */
    static String fmt(double sec, boolean shortForm) {
        String sign = sec < 0 ? "-" : "";
        long m = Math.round(Math.abs(sec) / 60);
        long h = m / 60;
        m %= 60;
        if (shortForm && h == 0) return sign + m + "min";
        return sign + h + "h" + (m < 10 ? "0" : "") + m;
    }

    static final class Seg {
        final double v; final int color;
        Seg(double v, int color) { this.v = v; this.color = color; }
    }

    static final class Bar {
        final String label, tip; final List<Seg> parts;
        Bar(String label, List<Seg> parts, String tip) { this.label = label; this.parts = parts; this.tip = tip; }
    }

    static List<Seg> one(double v, int color) {
        List<Seg> l = new ArrayList<>();
        l.add(new Seg(v, color));
        return l;
    }

    /** Base : texte, zones de tooltip. */
    abstract static class Area extends View {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final List<float[]> hitBoxes = new ArrayList<>();
        final List<String> hitTexts = new ArrayList<>();
        String tip;
        float tipX, tipY;
        final float d;

        Area(Context c, int heightDp) {
            super(c);
            d = getResources().getDisplayMetrics().density;
            setMinimumHeight(Adw.dp(heightDp));
            p.setTypeface(Adw.font(400, false));
        }

        void text(Canvas c, String s, float x, float y, float sizePt, char align, float alpha) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFFFFFF | ((int) (alpha * 255) << 24));
            p.setTextSize(sizePt * d * 1.15f);
            float w = p.measureText(s);
            if (align == 'c') x -= w / 2;
            else if (align == 'r') x -= w;
            c.drawText(s, x, y, p);
        }

        void hit(float x0, float y0, float x1, float y1, String t) {
            hitBoxes.add(new float[]{x0, y0, x1, y1});
            hitTexts.add(t);
        }

        @Override protected void onDraw(Canvas c) {
            hitBoxes.clear();
            hitTexts.clear();
            draw(c, getWidth(), getHeight());
            if (tip != null) {   // tooltip GTK : bulle sombre arrondie
                p.setTextSize(13 * d);
                float w = p.measureText(tip) + 20 * d, h = 30 * d;
                float x = Math.max(4 * d, Math.min(getWidth() - w - 4 * d, tipX - w / 2));
                float y = Math.max(2 * d, tipY - h - 16 * d);
                p.setColor(0xF0101010);
                c.drawRoundRect(new RectF(x, y, x + w, y + h), 6 * d, 6 * d, p);
                p.setColor(0xFFFFFFFF);
                c.drawText(tip, x + 10 * d, y + 20 * d, p);
            }
        }

        abstract void draw(Canvas c, float w, float h);

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (e.getAction() == MotionEvent.ACTION_DOWN || e.getAction() == MotionEvent.ACTION_MOVE) {
                String t = null;
                for (int i = 0; i < hitBoxes.size(); i++) {
                    float[] b = hitBoxes.get(i);
                    if (b[0] <= e.getX() && e.getX() <= b[2] && b[1] <= e.getY() && e.getY() <= b[3]) t = hitTexts.get(i);
                }
                tip = t;
                tipX = e.getX();
                tipY = e.getY();
                invalidate();
                return true;
            }
            if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) {
                postDelayed(() -> { tip = null; invalidate(); }, 1800);
                return true;
            }
            return false;
        }
    }

    static final class VBars extends Area {
        List<Bar> bars = new ArrayList<>();
        int labelEvery = 1;
        boolean valueLabels;

        VBars(Context c, int h) { super(c, h); }

        @Override void draw(Canvas c, float w, float h) {
            int n = bars.size();
            if (n == 0) return;
            float left = 34 * d, bottom = 18 * d, top = 14 * d, ch = h - bottom - top;
            double[] pos = new double[n];
            double mx = 60;
            for (int i = 0; i < n; i++) {
                for (Seg s : bars.get(i).parts) if (s.v > 0) pos[i] += s.v;
                mx = Math.max(mx, pos[i]);
            }
            int step = 86400;
            for (int x : new int[]{900, 1800, 3600, 7200, 10800, 21600, 43200, 86400}) if (mx / x <= 4) { step = x; break; }
            double topVal = ((int) (mx / step) + 1) * (double) step;
            for (int i = 0; i <= (int) (topVal / step); i++) {
                double v = i * (double) step;
                float y = (float) (top + ch - ch * v / topVal);
                p.setColor(0x1FFFFFFF);
                p.setStrokeWidth(Math.max(1, d / 2));
                c.drawLine(left, y, w, y, p);
                text(c, fmt(v, true).replace("h00", "h"), left - 4 * d, y + 3 * d, 8, 'r', 0.7f);
            }
            float slot = (w - left) / n;
            float bw = Math.max(2 * d, Math.min(slot * 0.7f, 36 * d));
            for (int i = 0; i < n; i++) {
                Bar b = bars.get(i);
                float x = left + slot * i + (slot - bw) / 2, y = top + ch;
                for (Seg s : b.parts) {
                    if (s.v <= 0) continue;
                    float hh = (float) (ch * s.v / topVal);
                    p.setColor(s.color);
                    c.drawRect(x, y - hh, x + bw, y, p);
                    y -= hh;
                }
                if (valueLabels && pos[i] > 0 && bw > 22 * d * 0.7f) text(c, fmt(pos[i], true), x + bw / 2, y - 3 * d, 7, 'c', 0.7f);
                if (i % labelEvery == 0) text(c, b.label, x + bw / 2, h - 5 * d, 8, 'c', 0.7f);
                hit(left + slot * i, 0, left + slot * (i + 1), h, b.tip);
            }
        }
    }

    static final class HRow {
        final String label, tip; final List<Seg> parts;
        HRow(String label, List<Seg> parts, String tip) { this.label = label; this.parts = parts; this.tip = tip; }
    }

    static final class HBars extends Area {
        static final int ROW = 26;
        List<HRow> rows = new ArrayList<>();

        HBars(Context c) { super(c, 40); }

        void setRows(List<HRow> r) {
            rows = r;
            setMinimumHeight(Adw.dp(Math.max(40, ROW * r.size() + 4)));
            requestLayout();
            invalidate();
        }

        @Override protected void onMeasure(int wm, int hm) {
            setMeasuredDimension(MeasureSpec.getSize(wm), Adw.dp(Math.max(40, ROW * rows.size() + 4)));
        }

        @Override void draw(Canvas c, float w, float h) {
            if (rows.isEmpty()) return;
            p.setTextSize(11 * d * 1.15f);
            float lw = 0;
            double mx = 0;
            for (HRow r : rows) {
                lw = Math.max(lw, p.measureText(r.label));
                double t = 0;
                for (Seg s : r.parts) t += s.v;
                mx = Math.max(mx, t);
            }
            if (mx <= 0) mx = 1;
            lw = Math.min(110 * d, lw + 12 * d);
            float avail = w - lw - 52 * d, row = ROW * d;
            for (int i = 0; i < rows.size(); i++) {
                HRow r = rows.get(i);
                float y = i * row + 4 * d;
                text(c, r.label, lw - 8 * d, y + 14 * d, 11, 'r', 0.9f);
                float x = lw;
                double tot = 0;
                for (Seg s : r.parts) {
                    if (s.v <= 0) continue;
                    float bw = (float) (avail * s.v / mx);
                    p.setColor(s.color);
                    c.drawRect(x, y + 2 * d, x + bw, y + row - 6 * d, p);
                    x += bw;
                    tot += s.v;
                }
                text(c, fmt(tot, true), x + 6 * d, y + 15 * d, 10, 'l', 0.7f);
                hit(0, y, w, y + row, r.tip);
            }
        }
    }

    static final class Heatmap extends Area {
        LocalDate month = LocalDate.now().withDayOfMonth(1);
        Map<LocalDate, Long> tot = new HashMap<>();

        Heatmap(Context c) { super(c, 230); }

        @Override void draw(Canvas c, float w, float h) {
            LocalDate first = month;
            int ndays = first.lengthOfMonth(), wd = first.getDayOfWeek().getValue() - 1;
            int rows = (wd + ndays + 6) / 7;
            float top = 18 * d, cw = (w - 4 * d) / 7, chh = (h - top) / rows;
            float size = Math.min(cw, chh) - 4 * d, ox = (w - 7 * cw) / 2;
            long mx = 1;
            for (Map.Entry<LocalDate, Long> e : tot.entrySet())
                if (e.getKey().getMonth() == first.getMonth() && e.getKey().getYear() == first.getYear()) mx = Math.max(mx, e.getValue());
            LocalDate today = LocalDate.now();
            for (int i = 0; i < 7; i++) text(c, DAYS[i], ox + cw * i + cw / 2, 12 * d, 8, 'c', 0.7f);
            for (int k = 0; k < ndays; k++) {
                LocalDate dd = first.plusDays(k);
                int idx = wd + k;
                float x = ox + cw * (idx % 7) + (cw - size) / 2, y = top + chh * (idx / 7) + (chh - size) / 2;
                long v = tot.getOrDefault(dd, 0L);
                p.setStyle(Paint.Style.FILL);
                p.setColor(0x12FFFFFF);
                c.drawRect(x, y, x + size, y + size, p);
                if (v > 0) {
                    int a = (int) (255 * (0.2 + 0.8 * Math.min(1, v / (double) mx)));
                    p.setColor((a << 24) | (Adw.BLUE & 0xFFFFFF));
                    c.drawRect(x, y, x + size, y + size, p);
                }
                if (dd.equals(today)) {
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(2 * d);
                    p.setColor(Adw.ORANGE);
                    c.drawRect(x + d, y + d, x + size - d, y + size - d, p);
                    p.setStyle(Paint.Style.FILL);
                }
                text(c, String.valueOf(dd.getDayOfMonth()), x + 4 * d, y + 12 * d, 8, 'l', 0.85f);
                hit(x, y, x + size, y + size, dd.getDayOfMonth() + " " + MONTHS[dd.getMonthValue() - 1] + " : " + (v != 0 ? fmt(v, false) : "0h00"));
            }
        }
    }
}
