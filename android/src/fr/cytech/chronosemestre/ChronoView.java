package fr.cytech.chronosemestre;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.View;

/** Anneau de progression + temps en gros + sujet : tout est dessiné ici. */
public class ChronoView extends View {
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG), arc = new Paint(Paint.ANTI_ALIAS_FLAG),
            glow = new Paint(Paint.ANTI_ALIAS_FLAG), big = new Paint(Paint.ANTI_ALIAS_FLAG),
            mid = new Paint(Paint.ANTI_ALIAS_FLAG), small = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private float progress;
    private String time = "00:00:00", subject = "", goal = "";
    private boolean running;
    private final float d;

    public ChronoView(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        for (Paint p : new Paint[]{track, arc, glow}) { p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND); }
        track.setColor(0xFF232733);
        track.setStrokeWidth(14 * d);
        arc.setStrokeWidth(14 * d);
        glow.setStrokeWidth(26 * d);
        big.setColor(0xFFF2F3F7);
        big.setTextAlign(Paint.Align.CENTER);
        big.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        big.setFontFeatureSettings("tnum");
        big.setTextSize(46 * d);
        mid.setColor(0xFFC5C9D3);
        mid.setTextAlign(Paint.Align.CENTER);
        mid.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        mid.setTextSize(16 * d);
        small.setColor(0xFF8A90A0);
        small.setTextAlign(Paint.Align.CENTER);
        small.setFontFeatureSettings("tnum");
        small.setTextSize(13 * d);
        setContentDescription("Chronomètre");
    }

    public void set(String time, String subject, String goal, float progress, boolean running) {
        if (time.equals(this.time) && subject.equals(this.subject) && goal.equals(this.goal)
                && progress == this.progress && running == this.running) return;
        this.time = time; this.subject = subject; this.goal = goal; this.progress = progress; this.running = running;
        invalidate();
    }

    @Override protected void onMeasure(int w, int h) {
        int s = Math.min(MeasureSpec.getSize(w), (int) (300 * d));
        setMeasuredDimension(s, s);
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), cx = w / 2, cy = getHeight() / 2f, r = w / 2 - 22 * d;
        box.set(cx - r, cy - r, cx + r, cy + r);
        c.drawArc(box, 0, 360, false, track);
        float p = Math.max(0, Math.min(1, progress));
        int col = progress >= 1 ? 0xFF5EE1A8 : 0xFF8B7CF6;
        arc.setColor(col);
        if (p > 0) {
            if (running) { glow.setColor((col & 0xFFFFFF) | 0x33000000); c.drawArc(box, -90, 360 * p, false, glow); }
            c.drawArc(box, -90, 360 * p, false, arc);
        }
        c.drawText(time, cx, cy + 10 * d, big);
        float maxW = r * 1.5f;
        String sub = TextUtils.ellipsize(subject, new android.text.TextPaint(mid), maxW, TextUtils.TruncateAt.END).toString();
        c.drawText(sub, cx, cy + 40 * d, mid);
        c.drawText(goal, cx, cy + 64 * d, small);
    }
}
