package com.qc.blesppdebug;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/**
 * 自动换行布局，用于排列任意数量的指令按钮
 */
public class FlowLayout extends ViewGroup {
    private final int hGap;
    private final int vGap;

    public FlowLayout(Context ctx, int hGap, int vGap) {
        super(ctx);
        this.hGap = hGap;
        this.vGap = vGap;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int maxW = width - getPaddingLeft() - getPaddingRight();
        int x = 0, y = 0, lineH = 0;
        int childWSpec = MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST);
        int childHSpec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        for (int i = 0; i < getChildCount(); i++) {
            View c = getChildAt(i);
            if (c.getVisibility() == GONE) continue;
            c.measure(childWSpec, childHSpec);
            int cw = c.getMeasuredWidth(), ch = c.getMeasuredHeight();
            if (x > 0 && x + cw > maxW) {
                x = 0;
                y += lineH + vGap;
                lineH = 0;
            }
            x += cw + hGap;
            lineH = Math.max(lineH, ch);
        }
        int h = y + lineH + getPaddingTop() + getPaddingBottom();
        setMeasuredDimension(width, resolveSize(h, heightMeasureSpec));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int maxW = r - l - getPaddingLeft() - getPaddingRight();
        int x = 0, y = 0, lineH = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View c = getChildAt(i);
            if (c.getVisibility() == GONE) continue;
            int cw = c.getMeasuredWidth(), ch = c.getMeasuredHeight();
            if (x > 0 && x + cw > maxW) {
                x = 0;
                y += lineH + vGap;
                lineH = 0;
            }
            int left = getPaddingLeft() + x;
            int top = getPaddingTop() + y;
            c.layout(left, top, left + cw, top + ch);
            x += cw + hGap;
            lineH = Math.max(lineH, ch);
        }
    }
}
