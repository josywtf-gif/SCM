package com.scm.schcut;

import android.content.Context;
import android.content.SharedPreferences;

final class MonitorOptions {
    static final int CPU_TEMP=1, BAT_TEMP=2, CPU_LOAD=4, GPU_LOAD=8, RAM=16, POWER=32, HZ=64, THERMAL=128, BAT_LEVEL=256;
    static final int DEFAULT=CPU_TEMP|BAT_TEMP|CPU_LOAD, ALL=511, REMOTE=CPU_TEMP|CPU_LOAD|GPU_LOAD;
    static final String KEY="metrics", SIZE_KEY="overlay_size_percent";
    static final int MIN_SIZE=75, MAX_SIZE=150, DEFAULT_SIZE=100, SIZE_STEP=5;
    static final String[] LABELS={"Температура процессора","Температура батареи","Загрузка процессора","Загрузка GPU","Использование ОЗУ","Мощность батареи","Частота экрана","Тепловой статус","Заряд батареи"};
    static int batteryPercent(int level,int scale){
        return scale>0&&level>=0&&level<=scale?(int)Math.round(100.0*level/scale):-1;
    }
    static int normalize(int mask){int valid=mask&ALL;return valid==0?DEFAULT:valid;}
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("monitor_options",Context.MODE_PRIVATE);}
    static int selected(Context c){return normalize(prefs(c).getInt(KEY,DEFAULT));}
    static boolean has(int mask,int bit){return (mask&bit)!=0;}
    static int normalizeSize(int size){
        int bounded=Math.max(MIN_SIZE,Math.min(MAX_SIZE,size));
        return MIN_SIZE+Math.round((bounded-MIN_SIZE)/(float)SIZE_STEP)*SIZE_STEP;
    }
    static int size(Context c){return normalizeSize(prefs(c).getInt(SIZE_KEY,DEFAULT_SIZE));}
    static void save(Context c,int mask,int size){
        prefs(c).edit().putInt(KEY,normalize(mask)).putInt(SIZE_KEY,normalizeSize(size)).apply();
    }
}
