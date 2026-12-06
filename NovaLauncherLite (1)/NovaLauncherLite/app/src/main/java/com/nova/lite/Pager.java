package com.nova.lite;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;

/** Простой постраничный просмотр экранов рабочего стола с «примагничиванием». */
final class Pager extends HorizontalScrollView {
    interface Listener { void onScroll(float pos, int count); }

    private final LinearLayout strip;
    private Listener listener;
    private int pageW, startX;

    Pager(Context c) {
        super(c);
        setHorizontalScrollBarEnabled(false);
        setOverScrollMode(OVER_SCROLL_NEVER);
        strip = new LinearLayout(c);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        addView(strip, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    void setListener(Listener l) { listener = l; }
    void setPageWidth(int w) { pageW = w; }
    int width0() { return getWidth() > 0 ? getWidth() : pageW; }
    void clearPages() { strip.removeAllViews(); }
    void addPage(View v, int w) { strip.addView(v, new LinearLayout.LayoutParams(w, ViewGroup.LayoutParams.MATCH_PARENT)); }
    int count() { return strip.getChildCount(); }
    View pageAt(int i) { return i >= 0 && i < strip.getChildCount() ? strip.getChildAt(i) : null; }

    int currentPage() {
        int w = width0();
        if (w <= 0 || count() == 0) return 0;
        return Math.max(0, Math.min(count() - 1, Math.round(getScrollX() / (float) w)));
    }

    void goTo(int p, boolean smooth) {
        p = Math.max(0, Math.min(Math.max(0, count() - 1), p));
        int x = p * width0();
        if (smooth) smoothScrollTo(x, 0); else scrollTo(x, 0);
    }

    @Override protected void onScrollChanged(int l, int t, int ol, int ot) {
        super.onScrollChanged(l, t, ol, ot);
        int w = width0();
        if (listener != null && w > 0) listener.onScroll(l / (float) w, count());
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent ev) {
        if ((ev.getAction() & MotionEvent.ACTION_MASK) == MotionEvent.ACTION_DOWN) startX = getScrollX();
        return super.onInterceptTouchEvent(ev);
    }

    @Override public boolean onTouchEvent(MotionEvent ev) {
        boolean r = super.onTouchEvent(ev);
        int a = ev.getAction() & MotionEvent.ACTION_MASK;
        if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            int w = width0();
            if (w > 0) {
                int p = Math.round(startX / (float) w);
                int d = getScrollX() - startX;
                if (d > w * 0.12f) p++; else if (d < -w * 0.12f) p--;
                goTo(p, true);
            }
        }
        return r;
    }
}
