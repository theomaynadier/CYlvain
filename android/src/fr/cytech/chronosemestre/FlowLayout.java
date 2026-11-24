package fr.cytech.chronosemestre;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/** Pastilles qui passent à la ligne. */
public class FlowLayout extends ViewGroup {
    private final int gap;

    public FlowLayout(Context c) {
        super(c);
        gap = (int) (8 * c.getResources().getDisplayMetrics().density);
    }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int maxW = MeasureSpec.getSize(wSpec) - getPaddingLeft() - getPaddingRight();
        int x = 0, y = 0, rowH = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (v.getVisibility() == GONE) continue;
            v.measure(MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST), MeasureSpec.UNSPECIFIED);
            int cw = v.getMeasuredWidth(), ch = v.getMeasuredHeight();
            if (x > 0 && x + cw > maxW) { x = 0; y += rowH + gap; rowH = 0; }
            x += cw + gap;
            rowH = Math.max(rowH, ch);
        }
        setMeasuredDimension(MeasureSpec.getSize(wSpec), y + rowH + getPaddingTop() + getPaddingBottom());
    }

    @Override protected void onLayout(boolean ch, int l, int t, int r, int b) {
        int maxW = r - l - getPaddingLeft() - getPaddingRight();
        int x = 0, y = 0, rowH = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (v.getVisibility() == GONE) continue;
            int cw = v.getMeasuredWidth(), chh = v.getMeasuredHeight();
            if (x > 0 && x + cw > maxW) { x = 0; y += rowH + gap; rowH = 0; }
            v.layout(getPaddingLeft() + x, getPaddingTop() + y, getPaddingLeft() + x + cw, getPaddingTop() + y + chh);
            x += cw + gap;
            rowH = Math.max(rowH, chh);
        }
    }
}
