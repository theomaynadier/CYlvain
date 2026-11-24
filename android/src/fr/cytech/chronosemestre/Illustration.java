package fr.cytech.chronosemestre;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** Icône simple pour les écrans vides : 0 = dossier verrouillé, 1 = synchronisation, 2 = avertissement. */
public class Illustration extends View {
    private final int kind;
    private final float d;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    public Illustration(Context c, int kind) {
        super(c);
        this.kind = kind;
        d = c.getResources().getDisplayMetrics().density;
    }

    @Override protected void onMeasure(int w, int h) { setMeasuredDimension((int) (140 * d), (int) (140 * d)); }

    @Override protected void onDraw(Canvas c) {
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF1A1D24);
        c.drawCircle(cx, cy, 68 * d, p);
        p.setColor(0xFF242033);
        c.drawCircle(cx, cy, 50 * d, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(4 * d);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(0xFF8B7CF6);
        if (kind == 0) {
            r.set(cx - 22 * d, cy - 14 * d, cx + 22 * d, cy + 20 * d);
            c.drawRoundRect(r, 6 * d, 6 * d, p);
            r.set(cx - 9 * d, cy - 30 * d, cx + 9 * d, cy - 6 * d);
            c.drawArc(r, 180, 180, false, p);
            c.drawLine(cx - 9 * d, cy - 18 * d, cx - 9 * d, cy - 14 * d, p);
            c.drawLine(cx + 9 * d, cy - 18 * d, cx + 9 * d, cy - 14 * d, p);
            p.setStyle(Paint.Style.FILL);
            c.drawCircle(cx, cy + 3 * d, 3.5f * d, p);
        } else if (kind == 1) {
            r.set(cx - 24 * d, cy - 24 * d, cx + 24 * d, cy + 24 * d);
            c.drawArc(r, 200, 120, false, p);
            c.drawArc(r, 20, 120, false, p);
            p.setStyle(Paint.Style.FILL);
            c.drawCircle(cx + 22 * d, cy - 10 * d, 5 * d, p);
            c.drawCircle(cx - 22 * d, cy + 10 * d, 5 * d, p);
        } else {
            c.drawLine(cx, cy - 20 * d, cx, cy + 4 * d, p);
            p.setStyle(Paint.Style.FILL);
            c.drawCircle(cx, cy + 18 * d, 3.5f * d, p);
        }
    }
}
