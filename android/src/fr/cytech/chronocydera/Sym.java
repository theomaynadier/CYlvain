package fr.cytech.chronocydera;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/** Icônes « symbolic » d'Adwaita redessinées sur une grille 16×16 (alarm, view-reveal, view-list, utilities-terminal…). */
final class Sym extends Drawable {
    private final String name;
    private final Paint s = new Paint(Paint.ANTI_ALIAS_FLAG), f = new Paint(Paint.ANTI_ALIAS_FLAG);

    Sym(String name, int color) {
        this.name = name;
        s.setStyle(Paint.Style.STROKE);
        s.setStrokeWidth(1.5f);
        s.setStrokeCap(Paint.Cap.ROUND);
        s.setStrokeJoin(Paint.Join.ROUND);
        s.setColor(color);
        f.setStyle(Paint.Style.FILL);
        f.setColor(color);
    }

    @Override public void draw(Canvas c) {
        Rect b = getBounds();
        c.save();
        c.translate(b.left, b.top);
        c.scale(b.width() / 16f, b.height() / 16f);
        Path p = new Path();
        switch (name) {
            case "alarm":
                c.drawCircle(8, 8.5f, 5.75f, s);
                p.moveTo(8, 5.5f); p.lineTo(8, 8.5f); p.lineTo(10, 10);
                c.drawPath(p, s);
                c.drawLine(1.5f, 3.5f, 3.5f, 1.5f, s);
                c.drawLine(14.5f, 3.5f, 12.5f, 1.5f, s);
                break;
            case "view-reveal":
                p.moveTo(0.8f, 8); p.cubicTo(3, 3.5f, 13, 3.5f, 15.2f, 8); p.cubicTo(13, 12.5f, 3, 12.5f, 0.8f, 8);
                c.drawPath(p, s);
                c.drawCircle(8, 8, 2.2f, f);
                break;
            case "view-conceal":
                p.moveTo(0.8f, 8); p.cubicTo(3, 3.5f, 13, 3.5f, 15.2f, 8); p.cubicTo(13, 12.5f, 3, 12.5f, 0.8f, 8);
                c.drawPath(p, s);
                c.drawCircle(8, 8, 2.2f, f);
                c.drawLine(2, 14, 14, 2, s);
                break;
            case "view-list":
                for (int i = 0; i < 3; i++) {
                    float y = 3 + i * 5;
                    c.drawRect(1, y - 1, 3, y + 1, f);
                    c.drawLine(5.5f, y, 15, y, s);
                }
                break;
            case "terminal":
                c.drawRoundRect(new RectF(0.75f, 1.75f, 15.25f, 14.25f), 2, 2, s);
                p.moveTo(4, 6); p.lineTo(6.5f, 8); p.lineTo(4, 10);
                c.drawPath(p, s);
                c.drawLine(8, 10.5f, 12, 10.5f, s);
                break;
            case "menu":
                for (int i = 0; i < 3; i++) c.drawLine(2, 3.5f + i * 4.5f, 14, 3.5f + i * 4.5f, s);
                break;
            case "play":
                p.moveTo(4, 2); p.lineTo(14, 8); p.lineTo(4, 14); p.close();
                c.drawPath(p, f);
                break;
            case "pause":
                c.drawRoundRect(new RectF(3, 2, 6.5f, 14), 1, 1, f);
                c.drawRoundRect(new RectF(9.5f, 2, 13, 14), 1, 1, f);
                break;
            case "plus":
                c.drawLine(8, 2.5f, 8, 13.5f, s);
                c.drawLine(2.5f, 8, 13.5f, 8, s);
                break;
            case "minus":
                c.drawLine(2.5f, 8, 13.5f, 8, s);
                break;
            case "trash":
                c.drawLine(1.5f, 3.5f, 14.5f, 3.5f, s);
                c.drawRect(5.5f, 1, 10.5f, 3.5f, s);
                p.moveTo(3, 3.5f); p.lineTo(4, 15); p.lineTo(12, 15); p.lineTo(13, 3.5f);
                c.drawPath(p, s);
                c.drawLine(6.5f, 6.5f, 6.5f, 12, s);
                c.drawLine(9.5f, 6.5f, 9.5f, 12, s);
                break;
            case "prev":
                p.moveTo(10.5f, 2.5f); p.lineTo(5, 8); p.lineTo(10.5f, 13.5f);
                c.drawPath(p, s);
                break;
            case "next":
                p.moveTo(5.5f, 2.5f); p.lineTo(11, 8); p.lineTo(5.5f, 13.5f);
                c.drawPath(p, s);
                break;
            case "pan-down":
                p.moveTo(3, 6); p.lineTo(8, 11); p.lineTo(13, 6);
                c.drawPath(p, s);
                break;
            case "star":
                p.moveTo(8.00f, 1.40f); p.lineTo(9.76f, 5.97f); p.lineTo(14.66f, 6.24f); p.lineTo(10.85f, 9.33f); p.lineTo(12.11f, 14.06f); p.lineTo(8.00f, 11.40f); p.lineTo(3.89f, 14.06f); p.lineTo(5.15f, 9.33f); p.lineTo(1.34f, 6.24f); p.lineTo(6.24f, 5.97f); p.close();
                c.drawPath(p, f);
                break;
            case "check":
                p.moveTo(2.5f, 8.5f); p.lineTo(6, 12); p.lineTo(13.5f, 4);
                c.drawPath(p, s);
                break;
            case "search":
                c.drawCircle(6.5f, 6.5f, 4.75f, s);
                c.drawLine(10, 10, 14.5f, 14.5f, s);
                break;
            case "edit-find":
                c.drawCircle(6.5f, 6.5f, 4.75f, s);
                c.drawLine(10, 10, 14.5f, 14.5f, s);
                break;
            case "folder":
                p.moveTo(1, 3); p.lineTo(6, 3); p.lineTo(7.5f, 4.5f); p.lineTo(15, 4.5f); p.lineTo(15, 13.5f); p.lineTo(1, 13.5f); p.close();
                c.drawPath(p, s);
                break;
            default:
                c.drawCircle(8, 8, 6, s);
        }
        c.restore();
    }

    @Override public int getIntrinsicWidth() { return Adw.dp(16); }
    @Override public int getIntrinsicHeight() { return Adw.dp(16); }
    @Override public void setAlpha(int a) { s.setAlpha(a); f.setAlpha(a); }
    @Override public void setColorFilter(ColorFilter cf) { s.setColorFilter(cf); f.setColorFilter(cf); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
