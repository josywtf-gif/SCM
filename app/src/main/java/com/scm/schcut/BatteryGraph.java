package com.scm.schcut;
import android.content.Context;
import android.graphics.*;
import android.view.MotionEvent;
import android.view.View;
import org.json.*;

final class BatteryGraph extends View {
    private final JSONArray points;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int accent,muted;
    private final float density;
    private int selected=-1;
    private java.util.function.Consumer<String> selectionListener;
    BatteryGraph(Context c,JSONArray points,int accent,int muted){
        super(c);this.points=points;this.accent=accent;this.muted=muted;density=c.getResources().getDisplayMetrics().density;
        setContentDescription("График заряда. Полоса снизу: зелёный — экран включён, серый — выключен, пунктир — нет точных данных.");
        setClickable(true);setFocusable(true);
    }
    void setSelectionListener(java.util.function.Consumer<String> listener){selectionListener=listener;}
    private float left(){return 38*density;}
    private float right(){return getWidth()-8*density;}
    private long start(){JSONArray a=points.optJSONArray(0);return a==null?0:a.optLong(0);}
    private long span(){JSONArray b=points.optJSONArray(points.length()-1);return b==null?1:Math.max(1,b.optLong(0)-start());}
    private float x(JSONArray a){return left()+(right()-left())*(a.optLong(0)-start())/(float)span();}
    private float y(JSONArray a,float top,float bottom){return bottom-(bottom-top)*Math.max(0,Math.min(100,a.optInt(1)))/100f;}
    // Old two-field records and mixed/downsampled intervals are deliberately unknown.
    private int interval(JSONArray a,JSONArray b){
        if(a==null||b==null||a.length()<4||b.length()<4)return -1;
        return BatteryUsage.screenInterval(b.optLong(0)-a.optLong(0),
            b.optLong(2)-a.optLong(2),b.optLong(3)-a.optLong(3));
    }
    private String duration(long millis){
        long minutes=Math.max(0,millis)/60000;
        return minutes>=60?minutes/60+" ч "+minutes%60+" мин":minutes+" мин";
    }
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);
        float left=left(),right=right(),top=10*density,bottom=getHeight()-40*density;
        if(right<=left||bottom<=top)return;
        p.setTextSize(10*density);p.setColor(muted);p.setStrokeWidth(density);p.setStyle(Paint.Style.FILL);
        for(int level=0;level<=100;level+=25){
            float y=bottom-(bottom-top)*level/100f;
            p.setColor(muted);p.setAlpha(220);c.drawText(level+"%",0,y+3*density,p);
            p.setAlpha(45);c.drawLine(left,y,right,y,p);p.setAlpha(255);
        }
        if(points.length()==0){
            p.setColor(muted);c.drawText("Ожидание данных",left,top+18*density,p);return;
        }
        JSONArray first=points.optJSONArray(0),last=points.optJSONArray(points.length()-1);
        if(first==null||last==null)return;
        Path line=new Path();float x=left,y=bottom;boolean started=false;
        for(int n=0;n<points.length();n++){
            JSONArray entry=points.optJSONArray(n);if(entry==null)continue;
            x=x(entry);y=y(entry,top,bottom);
            if(!started){line.moveTo(x,y);started=true;}else line.lineTo(x,y);
        }
        if(!started)return;
        Path area=new Path(line);area.lineTo(x,bottom);area.lineTo(left,bottom);area.close();
        p.setColor(accent);p.setAlpha(28);c.drawPath(area,p);p.setAlpha(255);p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2.2f*density);p.setStrokeJoin(Paint.Join.ROUND);p.setStrokeCap(Paint.Cap.ROUND);c.drawPath(line,p);
        p.setStyle(Paint.Style.FILL);c.drawCircle(x,y,3*density,p);
        float stripTop=bottom+8*density,stripBottom=stripTop+6*density;
        for(int n=1;n<points.length();n++){
            JSONArray a=points.optJSONArray(n-1),b=points.optJSONArray(n);if(a==null||b==null)continue;
            float from=x(a),to=x(b);if(to<=from)continue;
            int state=interval(a,b);
            p.setColor(state==1?accent:muted);p.setAlpha(state==1?255:state==0?170:85);
            if(state>=0)c.drawRect(from,stripTop,to,stripBottom,p);
            else for(float dash=from;dash<to;dash+=5*density)c.drawRect(dash,stripTop,Math.min(to,dash+2*density),stripBottom,p);
        }
        p.setColor(muted);p.setAlpha(255);p.setTextSize(10*density);c.drawText("0",left,bottom+30*density,p);
        String label=duration(last.optLong(0)-first.optLong(0));
        c.drawText(label,right-p.measureText(label),bottom+30*density,p);
        JSONArray chosen=points.optJSONArray(selected);
        if(chosen!=null){
            float sx=x(chosen),sy=y(chosen,top,bottom);
            p.setColor(accent);p.setAlpha(160);p.setStrokeWidth(density);
            c.drawLine(sx,top,sx,stripBottom,p);p.setAlpha(255);c.drawCircle(sx,sy,4*density,p);
        }
    }
    private void select(float touchX){
        if(points.length()==0)return;
        float best=Float.MAX_VALUE;int nearest=-1;
        for(int n=0;n<points.length();n++){
            JSONArray a=points.optJSONArray(n);if(a==null)continue;
            float distance=Math.abs(x(a)-touchX);
            if(distance<=best){best=distance;nearest=n;}
        }
        selected=nearest;
        JSONArray a=points.optJSONArray(selected);if(a==null)return;
        int state=interval(points.optJSONArray(selected-1),a);
        String label=duration(a.optLong(0)-start())+" • "+a.optInt(1)+"% • "+
            (state==1?"до замера: экран включён":state==0?"до замера: экран выключен":"режим не определён");
        if(selectionListener!=null)selectionListener.accept(label);
        setContentDescription(label);invalidate();
    }
    @Override public boolean onTouchEvent(MotionEvent event){
        if(event.getActionMasked()==MotionEvent.ACTION_UP){
            select(event.getX());performClick();return true;
        }
        return super.onTouchEvent(event);
    }
    @Override public boolean performClick(){
        if(selected<0)select(right());
        super.performClick();return true;
    }
}
