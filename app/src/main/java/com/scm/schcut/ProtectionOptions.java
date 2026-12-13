package com.scm.schcut;

import android.content.Context;
import android.content.SharedPreferences;

final class ProtectionOptions {
    static final int HOT=1, LOW=2, ALL=HOT|LOW;
    static final String KEY="conditions";
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("device_protection",Context.MODE_PRIVATE);}
    static int normalize(int mask){int valid=mask&ALL;return valid==0?ALL:valid;}
    static int selected(Context c){return normalize(prefs(c).getInt(KEY,ALL));}
    static void save(Context c,int mask){prefs(c).edit().putInt(KEY,normalize(mask)).apply();}
    static boolean hot(boolean latched,int tenths){
        if(tenths==Integer.MIN_VALUE)return latched;
        return latched?tenths>380:tenths>400;
    }
    static boolean low(boolean latched,int percent){
        if(percent<0||percent>100)return latched;
        return latched?percent<22:percent<20;
    }
}
