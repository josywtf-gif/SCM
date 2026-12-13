package com.scm.schcut;

import android.content.*;
import android.os.*;
import java.util.Map;
import org.json.*;

/** Separate weekly history; never cleared by the per-discharge cycle reset. */
final class BatteryWeekHistory {
    private final Context context;
    private final BatteryWeek week;
    private long wall=-1,elapsed=-1;
    private int level=-1;
    private boolean screenOn,plugged;
    BatteryWeekHistory(Context context){
        this.context=context;
        week=load(context);
    }
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("battery_week_history",Context.MODE_PRIVATE);}
    private static BatteryWeek load(Context c){
        BatteryWeek result=new BatteryWeek();
        try{
            JSONArray rows=new JSONArray(prefs(c).getString("hours","[]"));
            for(int n=0;n<rows.length();n++){
                JSONArray row=rows.getJSONArray(n);
                BatteryWeek.Bucket b=result.at(row.getLong(0));
                b.on=Math.max(0,row.getLong(1));b.off=Math.max(0,row.getLong(2));
                b.used=Math.max(0,row.getDouble(3));b.charged=Math.max(0,row.getDouble(4));
                // Older five-column rows keep their totals; do not invent discharge time.
                b.discharge=Math.max(0,Math.min(b.on+b.off,row.optLong(5,0)));
                b.rateUsed=Math.max(0,Math.min(b.used,row.optDouble(6,0)));
            }
        }catch(JSONException ignored){}
        result.prune(System.currentTimeMillis());return result;
    }
    static BatteryWeek.Summary summary(Context c){return load(c).summary(System.currentTimeMillis());}
    private void save(){
        JSONArray rows=new JSONArray();
        try{
            for(Map.Entry<Long,BatteryWeek.Bucket> entry:week.buckets().entrySet()){
                BatteryWeek.Bucket b=entry.getValue();
                rows.put(new JSONArray().put(entry.getKey()).put(b.on).put(b.off).put(b.used).put(b.charged).put(b.discharge).put(b.rateUsed));
            }
            prefs(context).edit().putString("hours",rows.toString()).apply();
        }catch(JSONException ignored){}
    }
    boolean capture(Intent battery,Boolean powerOverride,Boolean screenOverride,boolean force){
        Intent i=battery!=null?battery:context.registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if(i==null)return false;
        int nextLevel=MonitorOptions.batteryPercent(i.getIntExtra(BatteryManager.EXTRA_LEVEL,-1),i.getIntExtra(BatteryManager.EXTRA_SCALE,-1));
        if(nextLevel<0||nextLevel>100)return false;
        PowerManager pm=context.getSystemService(PowerManager.class);
        boolean nextOn=screenOverride!=null?screenOverride:pm!=null&&pm.isInteractive();
        boolean nextPlugged=powerOverride!=null?powerOverride:i.getIntExtra(BatteryManager.EXTRA_PLUGGED,0)!=0;
        long now=System.currentTimeMillis(),mono=SystemClock.elapsedRealtime();
        if(!force&&elapsed>=0&&mono-elapsed<60000&&level==nextLevel&&screenOn==nextOn&&plugged==nextPlugged)return false;
        if(elapsed>=0&&mono>=elapsed&&now>=wall&&Math.abs((now-wall)-(mono-elapsed))<120000)
            week.interval(wall,now,screenOn,plugged,level,nextLevel);
        week.prune(now);
        wall=now;elapsed=mono;level=nextLevel;screenOn=nextOn;plugged=nextPlugged;
        save();return true;
    }
}
