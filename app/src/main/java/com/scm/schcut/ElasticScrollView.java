package com.scm.schcut;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ScrollView;

/** Elastic boundary motion for both direct pulls and native inertial flings. */
final class ElasticScrollView extends ScrollView {
    private final ElasticMotion motion;
    private int stillFrames;
    ElasticScrollView(Context c){this(c,true);}
    ElasticScrollView(Context c,boolean fill){
        super(c);
        motion=new ElasticMotion(this,offset->{View child=getChildAt(0);if(child!=null)child.setTranslationY(offset);});
        setOverScrollMode(OVER_SCROLL_NEVER);
        setFillViewport(fill);
    }
    @Override public boolean dispatchTouchEvent(MotionEvent event){
        if(getChildAt(0)==null)return super.dispatchTouchEvent(event);
        boolean handled=motion.dispatch(event,super::dispatchTouchEvent);
        return event.getActionMasked()==MotionEvent.ACTION_DOWN||handled;
    }
    @Override public void fling(int velocityY){
        motion.startFling(velocityY);stillFrames=0;
        super.fling(velocityY);
        motion.checkEdge();
    }
    @Override public void computeScroll(){
        int before=getScrollY();
        super.computeScroll();
        if(motion==null)return;
        motion.checkEdge();
        if(getScrollY()==before){if(++stillFrames>=4)motion.stopFling();}
        else stillFrames=0;
    }
    @Override protected void onDetachedFromWindow(){motion.reset();super.onDetachedFromWindow();}
}
