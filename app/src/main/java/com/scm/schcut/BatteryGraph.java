package com.scm.schcut;
import android.content.Context;
import android.graphics.*;
import android.view.View;
import org.json.*;

final class BatteryGraph extends View {
    private final JSONArray points;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int accent,muted;
    private final float density;
    BatteryGraph(Context c,JSONArray points,int accent,int muted){
        super(c);this.points=points;this.accent=accent;this.muted=muted;density=c.getResources().getDisplayMetrics().density;
        setContentDescription("График уровня заряда батареи за период разряда");
    }
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);
        float left=38*density,right=getWidth()-8*density,top=10*density,bottom=getHeight()-24*density;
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
        long start=first.optLong(0),end=last.optLong(0),span=Math.max(1,end-start);
        Path line=new Path();float x=left,y=bottom;boolean started=false;
        for(int n=0;n<points.length();n++){
            JSONArray entry=points.optJSONArray(n);if(entry==null)continue;
            x=left+(right-left)*(entry.optLong(0)-start)/(float)span;
            y=bottom-(bottom-top)*Math.max(0,Math.min(100,entry.optInt(1)))/100f;
            if(!started){line.moveTo(x,y);started=true;}else line.lineTo(x,y);
        }
        if(!started)return;
        Path area=new Path(line);area.lineTo(x,bottom);area.lineTo(left,bottom);area.close();
        p.setColor(accent);p.setAlpha(28);c.drawPath(area,p);p.setAlpha(255);p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2.2f*density);p.setStrokeJoin(Paint.Join.ROUND);p.setStrokeCap(Paint.Cap.ROUND);c.drawPath(line,p);
        p.setStyle(Paint.Style.FILL);c.drawCircle(x,y,3*density,p);
        p.setColor(muted);p.setTextSize(10*density);c.drawText("0",left,bottom+17*density,p);
        long minutes=(end-start)/60000;
        String label=minutes>=60?minutes/60+" ч "+minutes%60+" мин":minutes+" мин";
        c.drawText(label,right-p.measureText(label),bottom+17*density,p);
    }
}
