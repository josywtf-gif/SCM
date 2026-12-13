package com.scm.schcut;

import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.OverScroller;

/** One frame loop for inertial scrolling and the spring at its boundary. */
final class ElasticMotion {
    interface Dispatch { boolean send(MotionEvent event); }
    interface Offset { void set(float value); }
    interface Scroll { int move(int pixels); }
    private final View host;
    private final Offset output;
    private final Scroll scroll;
    private final OverScroller scroller;
    private final int slop,minFling;
    private final float density,limit;
    private float startX,startY,lastY,pull,offset,dragVelocity;
    private long dragTime,frameTime,springStart;
    private boolean dragging,tracking,flinging,springing;
    private int lastPosition,direction;
    private float springOffset,springVelocity,damping;
    private final Runnable frame=this::step;

    ElasticMotion(View host,Offset output,Scroll scroll){
        this.host=host;this.output=output;this.scroll=scroll;
        ViewConfiguration config=ViewConfiguration.get(host.getContext());
        slop=config.getScaledTouchSlop();minFling=config.getScaledMinimumFlingVelocity();
        density=host.getResources().getDisplayMetrics().density;limit=76*density;
        scroller=new OverScroller(host.getContext());
    }
    private void set(float value){offset=value;output.set(value);}
    boolean isMoving(){return tracking||dragging||flinging||springing;}
    void reset(){
        host.removeCallbacks(frame);scroller.forceFinished(true);
        flinging=springing=dragging=tracking=false;pull=dragVelocity=0;set(0);
    }
    private void next(){host.removeCallbacks(frame);host.postOnAnimation(frame);}
    void fling(int velocityY){
        host.removeCallbacks(frame);scroller.forceFinished(true);
        dragging=tracking=flinging=springing=false;pull=dragVelocity=0;
        if(Math.abs((long)velocityY)<minFling){
            spring(0,0);if(springing)next();return;
        }
        direction=velocityY>0?1:-1;lastPosition=0;frameTime=SystemClock.uptimeMillis();
        if(!host.canScrollVertically(direction)){
            spring(-velocityY,0);if(springing)next();return;
        }
        // Unbounded virtual travel lets us know the exact unconsumed distance in the
        // frame that hits the real content edge, rather than starting a later animation.
        scroller.fling(0,0,0,velocityY,0,0,-100000000,100000000);
        flinging=true;next();
    }
    private void spring(float velocityPx,float elapsed){
        springOffset=offset;
        springVelocity=ElasticPhysics.softVelocity(velocityPx/density)*density;
        damping=ElasticPhysics.damping(springOffset/density,springVelocity/density);
        // A release moving towards zero should not bounce through the opposite edge.
        if(springOffset*springVelocity<0&&Math.abs(springVelocity)>damping*Math.abs(springOffset))
            springVelocity=-damping*springOffset;
        springStart=SystemClock.uptimeMillis()-(long)(Math.max(0,elapsed)*1000);
        springing=Math.abs(springOffset)>.1f||Math.abs(springVelocity)>minFling;
        if(springing)drawSpring(SystemClock.uptimeMillis());else set(0);
    }
    private void drawSpring(long now){
        float seconds=Math.max(0,now-springStart)/1000f;
        float value=ElasticPhysics.position(springOffset,springVelocity,damping,seconds);
        float speed=ElasticPhysics.velocity(springOffset,springVelocity,damping,seconds);
        if((seconds>.12f&&Math.abs(value)<.22f*density&&Math.abs(speed)<4*density)||seconds>=.85f){
            set(0);springing=false;
        }else set(value);
    }
    private void step(){
        long now=SystemClock.uptimeMillis();
        if(flinging){
            float frameSeconds=Math.max(0,Math.min(.032f,(now-frameTime)/1000f));frameTime=now;
            if(scroller.computeScrollOffset()){
                int position=scroller.getCurrY(),requested=position-lastPosition;lastPosition=position;
                int moved=requested==0?0:scroll.move(requested);
                boolean edge=!host.canScrollVertically(direction);
                if(edge){
                    float velocity=scroller.getCurrVelocity();
                    float remainder=requested==0?0:Math.min(1f,Math.abs((float)requested-moved)/Math.abs((float)requested));
                    scroller.forceFinished(true);flinging=false;
                    spring(-direction*velocity,frameSeconds*remainder);
                }else if(scroller.isFinished())flinging=false;
            }else flinging=false;
        }else if(springing)drawSpring(now);
        if(flinging||springing)next();
    }
    private void settle(boolean withVelocity){
        float velocity=withVelocity&&SystemClock.uptimeMillis()-dragTime<80?dragVelocity:0;
        dragging=tracking=false;pull=dragVelocity=0;
        spring(velocity,0);if(springing)next();
    }
    boolean dispatch(MotionEvent event,Dispatch parent){
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){
            reset();startX=event.getX();startY=lastY=event.getY();tracking=true;
            dragTime=event.getEventTime();return parent.send(event);
        }
        if(action==MotionEvent.ACTION_POINTER_DOWN||action==MotionEvent.ACTION_POINTER_UP){
            if(dragging){settle(false);return true;}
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
                long dt=event.getEventTime()-dragTime;
                if(dt>0)dragVelocity=(translated-offset)*1000f/dt;
                dragTime=event.getEventTime();set(translated);return true;
            }
            dragTime=event.getEventTime();
        }
        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
            boolean consumed=dragging;
            if(consumed){settle(action==MotionEvent.ACTION_UP);return true;}
            tracking=false;dragVelocity=0;
        }
        return parent.send(event);
    }
}
