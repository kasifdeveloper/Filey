package com.filey.manager.ui.view;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ScrollView;

/**
 * Rock-solid Home ScrollView:
 * - Completely locks vertical scroll/overscroll when the Home dashboard fits cleanly on screen
 *   (zero accidental bounce, jiggle, or tap delay).
 * - Gracefully allows native vertical scroll only if a compact screen or large font scale
 *   causes content to genuinely overflow the viewport.
 */
public class HomeScrollView extends ScrollView {
    public HomeScrollView(Context context) {
        super(context);
    }

    public HomeScrollView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public HomeScrollView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    private boolean canScrollVerticallyNow() {
        if (getChildCount() == 0) return false;
        View child = getChildAt(0);
        if (child == null) return false;
        int avail = getHeight() - getPaddingTop() - getPaddingBottom();
        if (avail <= 0) return false;
        int tolerance = Math.round(4f * getResources().getDisplayMetrics().density);
        return child.getHeight() > avail + tolerance;
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (!canScrollVerticallyNow()) return false;
        return super.onInterceptTouchEvent(ev);
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (!canScrollVerticallyNow()) return false;
        return super.onTouchEvent(ev);
    }

    @Override
    public boolean shouldDelayChildPressedState() {
        return canScrollVerticallyNow();
    }
}
