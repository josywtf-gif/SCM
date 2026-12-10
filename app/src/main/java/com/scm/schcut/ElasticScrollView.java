package com.scm.schcut;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.OvershootInterpolator;
import android.widget.ScrollView;

/** Elastic boundary motion, also when the content fits the viewport. */
final class ElasticScrollView extends ScrollView {
    private final int slop;
    private final float limit;
    private float startX, startY, lastY, pull;
    private boolean dragging, tracking;
    ElasticScrollView(Context c) {
        super(c);
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        limit = 76 * getResources().getDisplayMetrics().density;
        setOverScrollMode(OVER_SCROLL_NEVER);
        setFillViewport(true);
    }
    private void settle() {
        View content = getChildAt(0);
        if (content != null) content.animate().translationY(0).setDuration(380)
            .setInterpolator(new OvershootInterpolator(0.85f)).start();
        dragging = tracking = false; pull = 0;
    }
    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        View content = getChildAt(0);
        if (content == null) return super.dispatchTouchEvent(e);
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            content.animate().cancel(); content.setTranslationY(0);
            startX = e.getX(); startY = lastY = e.getY(); pull = 0;
            dragging = false; tracking = true;
            super.dispatchTouchEvent(e);
            return true;
        }
        if (action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_POINTER_UP) {
            if (dragging) { settle(); return true; }
            tracking = false;
            return super.dispatchTouchEvent(e);
        }
        if (action == MotionEvent.ACTION_MOVE && tracking) {
            float y = e.getY(), delta = y - lastY; lastY = y;
            boolean edge = (delta > 0 && !canScrollVertically(-1)) || (delta < 0 && !canScrollVertically(1));
            if (!dragging && edge && Math.abs(y-startY) > slop && Math.abs(y-startY) > Math.abs(e.getX()-startX)) {
                MotionEvent cancel = MotionEvent.obtain(e); cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel); cancel.recycle();
                dragging = true; pull = 0;
            }
            if (dragging) {
                pull = Math.max(-limit*3, Math.min(limit*3, pull+delta));
                float translated = (float)(Math.signum(pull)*limit*(1-Math.exp(-Math.abs(pull)/(limit*1.6f))));
                if ((translated > 0 && canScrollVertically(-1)) || (translated < 0 && canScrollVertically(1))) translated=0;
                content.setTranslationY(translated);
                return true;
            }
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            boolean consumed = dragging;
            settle();
            if (consumed) return true;
        }
        return super.dispatchTouchEvent(e);
    }
}
