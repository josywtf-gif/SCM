package com.scm.schcut;

import android.animation.ValueAnimator;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.LinearInterpolator;
import android.view.animation.OvershootInterpolator;

/** Shared, visual-only elastic motion. Native scrolling and fling physics stay in charge. */
final class ElasticMotion {
    interface Dispatch { boolean send(MotionEvent event); }
    interface Offset { void set(float value); }
    private final View host;
    private final Offset output;
    private final int slop;
    private final float density,limit;
    private float startX,startY,lastY,pull,offset;
    private boolean dragging,tracking,flinging;
    private long flingStart;
    private float flingSpeed;
    private int direction;
    private ValueAnimator animation;

    ElasticMotion(View host,Offset output){
        this.host=host;this.output=output;
        slop=ViewConfiguration.get(host.getContext()).getScaledTouchSlop();
        density=host.getResources().getDisplayMetrics().density;
        limit=76*density;
    }
    private void set(float value){offset=value;output.set(value);}
    private void cancelAnimation(){
        if(animation!=null){animation.cancel();animation=null;}
    }
    void reset(){cancelAnimation();set(0);dragging=tracking=flinging=false;pull=0;}
    void stopFling(){flinging=false;}
    private void settle(){
        cancelAnimation();
        if(Math.abs(offset)>.1f){
            animation=ValueAnimator.ofFloat(offset,0f);
            animation.setDuration(380);
            animation.setInterpolator(new OvershootInterpolator(.85f));
            animation.addUpdateListener(a->set((float)a.getAnimatedValue()));
            animation.start();
        }else set(0);
        dragging=tracking=false;pull=0;
    }
    void startFling(int velocityY){
        stopFling();
        if(Math.abs((long)velocityY)<350*density||dragging)return;
        direction=velocityY>0?1:-1;
        flingSpeed=Math.abs((float)velocityY)/density;
        flingStart=SystemClock.uptimeMillis();flinging=true;
    }
    void checkEdge(){
        if(!flinging)return;
        long age=SystemClock.uptimeMillis()-flingStart;
        if(age>2600){stopFling();return;}
        if(host.canScrollVertically(direction))return;
        stopFling();
        // Approximate remaining speed, bounded so a hard swipe never shifts the layout too far.
        float speed=(float)(flingSpeed*Math.exp(-age/700d));
        if(speed<180)return;
        float peak=-direction*density*ElasticPhysics.peakDp(speed);
        cancelAnimation();
        final float initial=offset;
        animation=ValueAnimator.ofFloat(0f,1f);
        animation.setDuration(440);
        animation.setInterpolator(new LinearInterpolator());
        animation.addUpdateListener(a->{
            float t=(float)a.getAnimatedValue();
            set(ElasticPhysics.position(initial,peak,t));
        });
        animation.start();
    }
    boolean dispatch(MotionEvent event,Dispatch parent){
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){
            reset();startX=event.getX();startY=lastY=event.getY();tracking=true;
            return parent.send(event);
        }
        if(action==MotionEvent.ACTION_POINTER_DOWN||action==MotionEvent.ACTION_POINTER_UP){
            if(dragging){settle();return true;}
            tracking=false;return parent.send(event);
        }
        if(action==MotionEvent.ACTION_MOVE&&tracking){
            float y=event.getY(),delta=y-lastY;lastY=y;
            boolean edge=(delta>0&&!host.canScrollVertically(-1))||(delta<0&&!host.canScrollVertically(1));
            if(!dragging&&edge&&Math.abs(y-startY)>slop&&Math.abs(y-startY)>Math.abs(event.getX()-startX)){
                MotionEvent cancel=MotionEvent.obtain(event);cancel.setAction(MotionEvent.ACTION_CANCEL);
                parent.send(cancel);cancel.recycle();dragging=true;pull=0;
            }
            if(dragging){
                pull=Math.max(-limit*3,Math.min(limit*3,pull+delta));
                float translated=(float)(Math.signum(pull)*limit*(1-Math.exp(-Math.abs(pull)/(limit*1.6f))));
                if((translated>0&&host.canScrollVertically(-1))||(translated<0&&host.canScrollVertically(1)))translated=0;
                set(translated);return true;
            }
        }
        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
            boolean consumed=dragging;
            settle();if(consumed)return true;
        }
        return parent.send(event);
    }
}
