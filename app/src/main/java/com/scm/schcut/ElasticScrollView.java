package com.scm.schcut;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ScrollView;

/** Native drag with a continuous inertial-to-spring transition at the content edge. */
final class ElasticScrollView extends ScrollView {
    private final ElasticMotion motion;
    ElasticScrollView(Context c){this(c,true);}
    ElasticScrollView(Context c,boolean fill){
        super(c);
        motion=new ElasticMotion(this,offset->{View child=getChildAt(0);if(child!=null)child.setTranslationY(offset);},
            pixels->{int before=getScrollY();scrollBy(0,pixels);return getScrollY()-before;});
        setOverScrollMode(OVER_SCROLL_NEVER);setFillViewport(fill);
    }
    boolean isMoving(){return motion!=null&&motion.isMoving();}
    @Override public boolean canScrollVertically(int direction){
        View child=getChildAt(0);
        if(child==null||getHeight()<=0)return false;
        // Match ScrollView.scrollTo's actual bounds. The generic scrollbar
        // range/extent can differ when padding is not clipped.
        int range=Math.max(0,child.getHeight()-(getHeight()-getPaddingTop()-getPaddingBottom()));
        return direction<0?getScrollY()>0:direction>0&&getScrollY()<range;
    }
    @Override public boolean dispatchTouchEvent(MotionEvent event){
        if(getChildAt(0)==null)return super.dispatchTouchEvent(event);
        boolean handled=motion.dispatch(event,super::dispatchTouchEvent);
        return event.getActionMasked()==MotionEvent.ACTION_DOWN||handled;
    }
    @Override public void fling(int velocityY){
        if(motion==null){super.fling(velocityY);return;}
        motion.fling(velocityY);
    }
    @Override protected void onDetachedFromWindow(){if(motion!=null)motion.reset();super.onDetachedFromWindow();}
}
