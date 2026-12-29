package com.scm.schcut;

import android.content.Context;
import android.content.SharedPreferences;

final class AutomationRules {
    static final int NONE=0, CONNECT=1, DISCONNECT=2;
    static final int WIFI_CONNECTED=0, WIFI_DISCONNECTED=1;
    private static String key(int trigger){return trigger==WIFI_CONNECTED?"wifi_connected":"wifi_disconnected";}
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("automation_rules",Context.MODE_PRIVATE);}
    static int get(Context c,int trigger){
        int value=prefs(c).getInt(key(trigger),NONE);
        return Math.abs(value)<=DISCONNECT?value:NONE;
    }
    static void set(Context c,int trigger,int value){
        if(trigger<0||trigger>1||value<-DISCONNECT||value>DISCONNECT)throw new IllegalArgumentException();
        prefs(c).edit().putInt(key(trigger),value).remove(key(trigger)+"_status").apply();
    }
    static boolean active(Context c){return get(c,WIFI_CONNECTED)>0||get(c,WIFI_DISCONNECTED)>0;}
    static String triggerName(int trigger){return trigger==WIFI_CONNECTED?"Wi-Fi подключён":"Wi-Fi отключён";}
    static String actionName(int action){return Math.abs(action)==CONNECT?"Включить Happ VPN":"Отключить Happ VPN";}
    static String status(Context c,int trigger){return prefs(c).getString(key(trigger)+"_status","");}
    static void status(Context c,int trigger,String value){prefs(c).edit().putString(key(trigger)+"_status",value).apply();}
}
