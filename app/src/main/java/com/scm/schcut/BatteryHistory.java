package com.scm.schcut;

import android.content.*;
import android.os.*;
import java.util.*;
import org.json.*;

final class BatteryHistory {
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("battery_history",Context.MODE_PRIVATE);}
    static synchronized long generation(Context c){return prefs(c).getLong("generation",0);}
    static synchronized void reset(Context c){
        long next=generation(c)+1;
        prefs(c).edit().clear().putLong("generation",next).apply();
    }
    static synchronized void breakInterval(Context c){
        prefs(c).edit().remove("baseline").remove("sampleElapsed").remove("sampleWall").apply();
    }
    static synchronized void error(Context c,String error){
        prefs(c).edit().putString("error",error).apply();breakInterval(c);
    }
    static Map<String,Double> decode(String value){
        Map<String,Double> map=new HashMap<>();
        try{JSONObject json=new JSONObject(value);Iterator<String> keys=json.keys();
            while(keys.hasNext()){String k=keys.next();double v=json.optDouble(k,0);if(Double.isFinite(v)&&v>=0)map.put(k,v);}
        }catch(JSONException ignored){}
        return map;
    }
    static String encode(Map<String,Double> map){return new JSONObject(map).toString();}
    static synchronized void record(Context c,long generation,Map<String,Double> now){
        SharedPreferences p=prefs(c);
        if(generation!=generation(c))return;
        long elapsed=SystemClock.elapsedRealtime(),wall=System.currentTimeMillis();
        long prev=p.getLong("sampleElapsed",0), prevWall=p.getLong("sampleWall",0);
        Map<String,Double> before=decode(p.getString("baseline","{}"));
        Map<String,Double> sum=decode(p.getString("sum","{}"));
        Intent i=c.registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        int level=i==null?-1:MonitorOptions.batteryPercent(i.getIntExtra(BatteryManager.EXTRA_LEVEL,-1),i.getIntExtra(BatteryManager.EXTRA_SCALE,-1));
        boolean plugged=i!=null&&i.getIntExtra(BatteryManager.EXTRA_PLUGGED,0)!=0;
        int previousLevel=p.getInt("level",-1);
        long dt=elapsed-prev;
        long duration=p.getLong("duration",0),discharge=p.getLong("dischargeDuration",0),charging=p.getLong("chargingDuration",0);int lost=p.getInt("lost",0);
        boolean valid=prev>0&&dt>0&&Math.abs((wall-prevWall)-dt)<120000&&!before.isEmpty()&&!BatteryUsage.restarted(before,now);
        if(valid){
            BatteryUsage.accumulate(sum,before,now);duration+=dt;
            if(!plugged&&!p.getBoolean("plugged",false)){
                discharge+=dt;if(level>=0&&previousLevel>=0)lost+=Math.max(0,previousLevel-level);
            }else if(plugged&&p.getBoolean("plugged",false))charging+=dt;
        }
        SharedPreferences.Editor e=p.edit().putString("baseline",encode(now)).putString("sum",encode(sum))
            .putLong("sampleElapsed",elapsed).putLong("sampleWall",wall).putLong("duration",duration)
            .putLong("dischargeDuration",discharge).putLong("chargingDuration",charging)
            .putLong("updated",wall).putLong("started",p.getLong("started",wall)).putInt("lost",lost)
            .putString("capacity",Double.toString(now.getOrDefault(BatteryUsage.CAPACITY,0d)))
            .putInt("level",level).putBoolean("plugged",plugged).remove("error");
        if(i!=null)e.putInt("temp",i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,Integer.MIN_VALUE))
            .putInt("voltage",i.getIntExtra(BatteryManager.EXTRA_VOLTAGE,-1));
        BatteryManager bm=c.getSystemService(BatteryManager.class);
        if(bm!=null)e.putInt("current",bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW))
            .putInt("charge",bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER));
        e.apply();
    }
    static synchronized SharedPreferences snapshot(Context c){return prefs(c);}
}
