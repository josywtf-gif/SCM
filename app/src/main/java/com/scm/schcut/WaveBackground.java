package com.scm.schcut;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;

/** Three slow, soft ribbons. No bitmap, thread, or per-frame shader allocation. */
final class WaveBackground extends Drawable {
    private final boolean dark;
    private final float density;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path=new Path();
    private final Shader[] ribbons=new Shader[3];
    private Shader base;
    private boolean running;
    private long elapsed, started;
    WaveBackground(boolean dark,float density){this.dark=dark;this.density=density;}
    void setRunning(boolean value){
        if(running!=value){
            long now=SystemClock.uptimeMillis();
            if(running)elapsed+=now-started;else started=now;
            running=value;
        }
        invalidateSelf();
    }
    @Override protected void onBoundsChange(Rect b){
        float w=Math.max(1,b.width()),h=Math.max(1,b.height());
        base=new LinearGradient(0,0,w,h,dark?new int[]{0xFF100B19,0xFF1C1429,0xFF100B1A}:new int[]{0xFFFDF9FC,0xFFF3EDF9,0xFFF9F1F6},null,Shader.TileMode.CLAMP);
        for(int i=0;i<3;i++){
            int tint=dark?(i==1?0x486D50CE:0x50B44B9C):(i==1?0x388D7BDD:0x40F0A4CC);
            int edge=dark?(i==1?0x648B6CE8:0x76DD6CC3):(i==1?0x659B87DB:0x6EEAA2CD);
            ribbons[i]=new LinearGradient(0,0,w,h,new int[]{tint,edge,tint},new float[]{0,.52f,1},Shader.TileMode.CLAMP);
        }
    }
    @Override public void draw(Canvas canvas){
        Rect b=getBounds();float w=b.width(),h=b.height();
        if(w<=0||h<=0||base==null)return;
        canvas.save();canvas.translate(b.left,b.top);canvas.clipRect(0,0,w,h);
        paint.setStyle(Paint.Style.FILL);paint.setShader(base);canvas.drawRect(0,0,w,h,paint);
        double t=(elapsed+(running?SystemClock.uptimeMillis()-started:0))/1000.0;
        for(int i=0;i<3;i++){
            double phase=t*.17+i*2.094;
            float y=h*(.21f+i*.31f+(float)Math.sin(phase)*.13f);
            float a=h*(.11f+.05f*(float)Math.sin(phase+.8));
            float width=h*(.065f+i*.013f);
            path.reset();path.moveTo(-.12f*w,y+a);
            path.cubicTo(w*.22f,y-a,w*.58f,y+a*.7f,w*1.12f,y-a*1.55f);
            path.lineTo(w*1.12f,y-a*1.55f+width);
            path.cubicTo(w*.58f,y+a*.7f+width,w*.22f,y-a+width,-.12f*w,y+a+width);
            path.close();paint.setShader(ribbons[i]);paint.setStyle(Paint.Style.FILL);canvas.drawPath(path,paint);
            path.reset();path.moveTo(-.12f*w,y+a);
            path.cubicTo(w*.22f,y-a,w*.58f,y+a*.7f,w*1.12f,y-a*1.55f);
            paint.setShader(null);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(5*density);
            paint.setColor(dark?0x15EAA5EE:0x18BA89D6);canvas.drawPath(path,paint);
            paint.setStrokeWidth(.8f*density);paint.setColor(dark?0x4EEAA5EE:0x58BA89D6);canvas.drawPath(path,paint);
        }
        paint.setStyle(Paint.Style.FILL);paint.setShader(null);canvas.restore();
        if(running) scheduleSelf(frame,SystemClock.uptimeMillis()+33);
    }
    private final Runnable frame=()->{if(running)invalidateSelf();};
    @Override public void setAlpha(int a){}
    @Override public void setColorFilter(ColorFilter f){}
    @Override public int getOpacity(){return PixelFormat.OPAQUE;}
}
