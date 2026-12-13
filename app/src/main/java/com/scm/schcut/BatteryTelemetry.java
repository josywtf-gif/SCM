package com.scm.schcut;

import android.content.*;
import android.os.*;
import org.json.*;

// Lightweight device measurements, independent of Shizuku and BatteryStats.
// No wake locks, alarms, or additional polling threads.
final class BatteryTelemetry {
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("battery_telemetry",Context.MODE_PRIVATE);}
    static void reset(Context c){prefs(c).edit().clear().apply();}
    static void detach(Context c){prefs(c).edit().remove("lastTime").remove("lastLevel").remove("lastCharge").remove("lastPower").apply();}
    static boolean clockChanged(Context c){
        SharedPreferences p=prefs(c);
        long old=p.getLong("bootOffset",Long.MIN_VALUE);
        return old!=Long.MIN_VALUE&&Math.abs((System.currentTimeMillis()-SystemClock.elapsedRealtime())-old)>120000;
    }
    static void freeze(Context c,int level){
        SharedPreferences p=prefs(c);
        long now=SystemClock.elapsedRealtime(),last=p.getLong("lastTime",-1);
        int oldLevel=p.getInt("lastLevel",-1);
        if(last<0||now<last||oldLevel<0||level<0||level>100)return;
        String key=p.getBoolean("lastOn",false)?"on":"off";
        long on=p.getLong("onTime",0)+("on".equals(key)?now-last:0);
        long off=p.getLong("offTime",0)+("off".equals(key)?now-last:0);
        SharedPreferences.Editor e=p.edit().putLong(key+"Time",p.getLong(key+"Time",0)+now-last)
            .putInt(key+"Loss",p.getInt(key+"Loss",0)+oldLevel-level)
            .putInt("level",level).putLong("time",now).putLong("updatedWall",System.currentTimeMillis());
        JSONArray graph=points(p);
        graph=appendPoint(graph,now,level,on,off);
        e.putString("points",graph.toString()).apply();
    }
    static JSONArray points(SharedPreferences p){
        try{return new JSONArray(p.getString("points","[]"));}catch(JSONException e){return new JSONArray();}
    }
    // Cumulative observed screen times allow exact interval classification even
    // after downsampling; a mixed or unobserved interval is never guessed.
    private static JSONArray point(long time,int level,long on,long off){
        return new JSONArray().put(time).put(level).put(on).put(off);
    }
    private static JSONArray appendPoint(JSONArray graph,long time,int level,long on,long off){
        JSONArray tail=graph.optJSONArray(graph.length()-1);
        if(tail!=null&&tail.optLong(0)>time)graph=new JSONArray();
        graph.put(point(time,level,on,off));
        if(graph.length()<=288)return graph;
        JSONArray reduced=new JSONArray();
        for(int n=0;n<graph.length()-1;n+=2){
            JSONArray entry=graph.optJSONArray(n);if(entry!=null)reduced.put(entry);
        }
        reduced.put(graph.optJSONArray(graph.length()-1));
        return reduced;
    }
    static JSONArray graphPoints(SharedPreferences p){
        JSONArray graph=points(p);
        long time=p.getLong("time",-1);
        int level=p.getInt("level",-1);
        JSONArray tail=graph.optJSONArray(graph.length()-1);
        if(time>=0&&level>=0&&level<=100&&(tail==null||time>tail.optLong(0))){
            graph=appendPoint(graph,time,level,p.getLong("onTime",0),p.getLong("offTime",0));
        }
        return graph;
    }
    static boolean capture(Context c,boolean force){
        Intent i=c.registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if(i==null||i.getIntExtra(BatteryManager.EXTRA_PLUGGED,0)!=0)return false;
        SharedPreferences p=prefs(c);
        long now=SystemClock.elapsedRealtime(),last=p.getLong("lastTime",-1);
        int level=MonitorOptions.batteryPercent(i.getIntExtra(BatteryManager.EXTRA_LEVEL,-1),i.getIntExtra(BatteryManager.EXTRA_SCALE,-1));
        if(level<0||level>100)return false;
        PowerManager pm=c.getSystemService(PowerManager.class);
        boolean on=pm!=null&&pm.isInteractive(),oldOn=p.getBoolean("lastOn",on);
        int oldLevel=p.getInt("lastLevel",-1);
        if(!force&&last>=0&&now-last<60000&&oldLevel==level&&on==oldOn)return false;
        BatteryManager bm=c.getSystemService(BatteryManager.class);
        int charge=bm==null?Integer.MIN_VALUE:bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER);
        int current=bm==null?Integer.MIN_VALUE:bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
        int voltage=i.getIntExtra(BatteryManager.EXTRA_VOLTAGE,-1),temp=i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,Integer.MIN_VALUE);
        double power=BatteryUsage.dischargeWatts(current,voltage);
        SharedPreferences.Editor e=p.edit();
        long dt=now-last;
        long onTotal=p.getLong("onTime",0),offTotal=p.getLong("offTime",0);
        if(last>=0&&dt>0&&oldLevel>=0){
            if(oldOn)onTotal+=dt;else offTotal+=dt;
            String key=oldOn?"on":"off";
            e.putLong(key+"Time",p.getLong(key+"Time",0)+dt);
            e.putInt(key+"Loss",p.getInt(key+"Loss",0)+oldLevel-level);
            int oldCharge=p.getInt("lastCharge",Integer.MIN_VALUE);
            if(oldCharge>0&&charge>0){
                e.putLong(key+"Charge",p.getLong(key+"Charge",0)+(long)oldCharge-charge);
                e.putLong(key+"ChargeTime",p.getLong(key+"ChargeTime",0)+dt);
            }
            // Do not extrapolate instantaneous watts across long suspended intervals.
            float oldPower=p.getFloat("lastPower",Float.NaN);
            if(dt<=600000&&Float.isFinite(oldPower)&&Double.isFinite(power)&&on==oldOn){
                e.putFloat("wattMillis",p.getFloat("wattMillis",0)+(float)((oldPower+power)*.5*dt));
                e.putLong("powerTime",p.getLong("powerTime",0)+dt);
            }
        }
        if(temp>=-400&&temp<=1000){
            e.putInt("tempMin",Math.min(temp,p.getInt("tempMin",temp)));
            e.putInt("tempMax",Math.max(temp,p.getInt("tempMax",temp)));
            e.putLong("tempSum",p.getLong("tempSum",0)+temp).putLong("tempCount",p.getLong("tempCount",0)+1);
            e.putInt("temp",temp);
        }
        if(Double.isFinite(power))e.putFloat("peakPower",Math.max((float)power,p.getFloat("peakPower",0)));
        JSONArray graph=points(p);
        JSONArray tail=graph.optJSONArray(graph.length()-1);
        if(tail==null||tail.length()<4||tail.optInt(1,-1)!=level||on!=oldOn||last<0||now-tail.optLong(0,now)>=300000){
            graph=appendPoint(graph,now,level,onTotal,offTotal);
            e.putString("points",graph.toString());
        }
        if(!p.contains("startLevel"))e.putInt("startLevel",level).putLong("startTime",now);
        e.putLong("bootOffset",System.currentTimeMillis()-now).putLong("updatedWall",System.currentTimeMillis()).putInt("charge",charge)
            .putInt("level",level).putLong("time",now).putLong("lastTime",now).putInt("lastLevel",level)
            .putInt("lastCharge",charge).putBoolean("lastOn",on).putFloat("lastPower",(float)power)
            .putInt("current",current).putInt("voltage",voltage).apply();
        return true;
    }
}
