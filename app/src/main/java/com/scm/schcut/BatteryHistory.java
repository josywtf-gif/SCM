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
        BatteryTelemetry.reset(c);
    }
    private static int batteryLevel(Context c){
        Intent i=c.registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        return i==null?-1:MonitorOptions.batteryPercent(i.getIntExtra(BatteryManager.EXTRA_LEVEL,-1),i.getIntExtra(BatteryManager.EXTRA_SCALE,-1));
    }
    // A session measures the observed unplugged interval, independent of BatteryStats availability.
    static synchronized void beginDischarge(Context c){
        int level=batteryLevel(c);
        SharedPreferences.Editor e=prefs(c).edit().remove("cycleStartLevel").remove("cycleStartElapsed").remove("cycleStartWall");
        if(level>=0&&level<=100)e.putInt("cycleStartLevel",level)
            .putLong("cycleStartElapsed",SystemClock.elapsedRealtime()).putLong("cycleStartWall",System.currentTimeMillis());
        e.apply();
    }
    // Shared final snapshot for both charging and an explicit stop. Never
    // extend a completed discharge through charging or a disabled interval.
    private static void savePrevious(Context c,SharedPreferences p,SharedPreferences.Editor e){
        int start=p.getInt("cycleStartLevel",-1),end=batteryLevel(c);
        BatteryTelemetry.freeze(c,end);
        long startElapsed=p.getLong("cycleStartElapsed",-1),startWall=p.getLong("cycleStartWall",-1);
        long endWall=System.currentTimeMillis(),endElapsed=SystemClock.elapsedRealtime();
        long duration=BatteryUsage.sessionDuration(start,end,startElapsed,endElapsed,startWall,endWall);
        if(duration>0)e.putInt("previousStart",start).putInt("previousEnd",end).putLong("previousDuration",duration)
            .putLong("previousStartWall",startWall).putLong("previousEndWall",endWall);
    }
    private static void endInterval(Context c,SharedPreferences.Editor e){
        e.putLong("generation",generation(c)+1)
            .remove("baseline").remove("sampleElapsed").remove("sampleWall").apply();
        BatteryTelemetry.detach(c);
    }
    static synchronized void pauseForPower(Context c,boolean observedConnection){
        SharedPreferences p=prefs(c);
        SharedPreferences.Editor e=p.edit();
        if(observedConnection&&!awaitingUnplug(c)&&!p.getBoolean("stopped",false))savePrevious(c,p,e);
        endInterval(c,e.putBoolean("awaitUnplug",true).remove("error"));
    }
    static synchronized void pauseForPower(Context c){pauseForPower(c,false);}
    static synchronized void freezeForStop(Context c){
        SharedPreferences p=prefs(c);
        if(p.getBoolean("stopped",false))return;
        SharedPreferences.Editor e=p.edit();
        if(!awaitingUnplug(c))savePrevious(c,p,e);
        endInterval(c,e.putBoolean("stopped",true));
    }
    static synchronized boolean awaitingUnplug(Context c){return prefs(c).getBoolean("awaitUnplug",false);}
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
        if(i==null||plugged||awaitingUnplug(c)||p.getBoolean("stopped",false))return;
        if(!p.contains("cycleStartLevel")&&level>=0&&level<=100)beginDischarge(c);
        int previousLevel=p.getInt("level",-1);
        long dt=elapsed-prev;
        long duration=p.getLong("duration",0),discharge=p.getLong("dischargeDuration",0),charging=p.getLong("chargingDuration",0);int lost=p.getInt("lost",0);
        boolean valid=prev>0&&dt>0&&Math.abs((wall-prevWall)-dt)<120000&&!before.isEmpty()&&!BatteryUsage.restarted(before,now);
        if(valid){
            BatteryUsage.accumulate(sum,before,now);duration+=dt;
            if(!plugged&&!p.getBoolean("plugged",false)){
                discharge+=dt;if(level>=0&&previousLevel>=0)lost+=previousLevel-level;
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
        if(bm!=null){
            int charge=bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER);
            int oldCharge=p.getInt("charge",Integer.MIN_VALUE);
            long chargeDelta=p.getLong("chargeDelta",0),chargeDuration=p.getLong("chargeDuration",0);
            if(valid&&charge>0&&oldCharge>0&&!p.getBoolean("plugged",false)){
                chargeDelta+=(long)oldCharge-charge;chargeDuration+=dt;
            }
            e.putLong("chargeDelta",chargeDelta).putLong("chargeDuration",chargeDuration)
                .putInt("current",bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)).putInt("charge",charge);
        }
        e.apply();
    }
    static synchronized SharedPreferences snapshot(Context c){return prefs(c);}
}
