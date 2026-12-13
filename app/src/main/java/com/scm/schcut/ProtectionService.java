package com.scm.schcut;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.os.*;
import android.widget.Toast;

public final class ProtectionService extends Service {
    static final String STATE_CHANGED="com.scm.schcut.PROTECTION_STATE_CHANGED";
    private static final String STOP="com.scm.schcut.PROTECTION_STOP", STATUS_CHANNEL="scm_protection_status_high";
    static final String ALERT_CHANNEL="scm_protection_alert";
    private static final int STATUS=820,HOT_NOTICE=821,LOW_NOTICE=822;
    private final OngoingNotifications.Keeper notices=new OngoingNotifications.Keeper(this);
    private static boolean active,starting;
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static Runnable watchdog;
    private static ProtectionService instance;
    private boolean registered,hot,low;
    private SharedPreferences options;
    private int temp=Integer.MIN_VALUE,percent=-1;
    private final BroadcastReceiver battery=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){if(Intent.ACTION_BATTERY_CHANGED.equals(i.getAction()))read(i);}
    };
    private final SharedPreferences.OnSharedPreferenceChangeListener changed=(prefs,key)->{
        if(ProtectionOptions.KEY.equals(key)&&active)evaluate();
    };
    static boolean active(){return active;}
    static boolean starting(){return starting;}
    private static void notifyState(Context c){c.sendBroadcast(new Intent(STATE_CHANGED).setPackage(c.getPackageName()));}
    private static void clearWatchdog(){if(watchdog!=null){MAIN.removeCallbacks(watchdog);watchdog=null;}}
    private static void channels(Context c){
        NotificationManager nm=c.getSystemService(NotificationManager.class);
        // Never recreate existing channels on battery events: preserve user settings and DND bypass.
        OngoingNotifications.statusChannel(c,STATUS_CHANNEL,"Защита • состояние");
        if(nm.getNotificationChannel(ALERT_CHANNEL)==null){
            NotificationChannel alert=new NotificationChannel(ALERT_CHANNEL,"Защита • предупреждения",NotificationManager.IMPORTANCE_HIGH);
            alert.enableVibration(true);
            alert.setSound(android.provider.Settings.System.DEFAULT_NOTIFICATION_URI,
                new android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION).build());
            if(nm.isNotificationPolicyAccessGranted())alert.setBypassDnd(true);
            nm.createNotificationChannel(alert);
        }
    }
    static boolean dndBypass(Context c){
        NotificationChannel channel=c.getSystemService(NotificationManager.class).getNotificationChannel(ALERT_CHANNEL);
        return channel!=null&&channel.canBypassDnd();
    }
    static boolean policyAccess(Context c){
        return c.getSystemService(NotificationManager.class).isNotificationPolicyAccessGranted();
    }
    // Called only during explicit user setup, never change the global interruption filter or policy.
    static boolean configureDnd(Context c){
        channels(c);
        if(dndBypass(c))return true;
        NotificationManager nm=c.getSystemService(NotificationManager.class);
        if(!nm.isNotificationPolicyAccessGranted())return false;
        NotificationChannel alert=nm.getNotificationChannel(ALERT_CHANNEL);
        if(alert==null)return false;
        try{
            alert.setBypassDnd(true);
            nm.createNotificationChannel(alert);
        }catch(RuntimeException ignored){}
        return dndBypass(c);
    }
    static boolean alertsAvailable(Context c){
        channels(c);
        NotificationManager nm=c.getSystemService(NotificationManager.class);
        return nm.areNotificationsEnabled()&&nm.getNotificationChannel(ALERT_CHANNEL).getImportance()!=NotificationManager.IMPORTANCE_NONE;
    }
    static void start(Context context){
        if(active||starting)return;
        Context c=context.getApplicationContext();
        if(!alertsAvailable(c))throw new IllegalStateException("Уведомления отключены");
        starting=true;clearWatchdog();
        try{
            c.startForegroundService(new Intent(c,ProtectionService.class));
            watchdog=()->{if(starting){stop(c);Toast.makeText(c,"Не удалось включить защиту",Toast.LENGTH_SHORT).show();}};
            MAIN.postDelayed(watchdog,8000);notifyState(c);
        }catch(RuntimeException e){starting=false;clearWatchdog();notifyState(c);throw e;}
    }
    static void stop(Context c){
        starting=false;active=false;clearWatchdog();
        if(instance!=null)instance.release();
        c.stopService(new Intent(c,ProtectionService.class));
        notifyState(c);
    }
    @Override public void onCreate(){super.onCreate();instance=this;}
    @Override public IBinder onBind(Intent intent){return null;}
    private PendingIntent open(){
        return PendingIntent.getActivity(this,820,new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
    }
    @Override public int onStartCommand(Intent intent,int flags,int id){
        if(intent!=null&&STOP.equals(intent.getAction())){stop(this);return START_NOT_STICKY;}
        if(active)return START_NOT_STICKY;
        try{
            channels(this);
            PendingIntent off=PendingIntent.getService(this,823,new Intent(this,ProtectionService.class).setAction(STOP),PendingIntent.FLAG_IMMUTABLE);
            Notification n=notices.keep(STATUS,OngoingNotifications.status(this,STATUS_CHANNEL).setSmallIcon(R.drawable.ic_protection)
                .setContentTitle("Защита устройства включена").setContentText("Контроль температуры и заряда батареи")
                .setContentIntent(open())
                .addAction(new Notification.Action.Builder(R.drawable.ic_protection,"Выключить",off).build()));
            if(Build.VERSION.SDK_INT>=34)startForeground(STATUS,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            else startForeground(STATUS,n);
            if(!starting||!alertsAvailable(this)){stop(this);return START_NOT_STICKY;}
            active=true;starting=false;clearWatchdog();
            options=ProtectionOptions.prefs(this);options.registerOnSharedPreferenceChangeListener(changed);
            IntentFilter filter=new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
            Intent initial;
            if(Build.VERSION.SDK_INT>=33)initial=registerReceiver(battery,filter,Context.RECEIVER_NOT_EXPORTED);
            else initial=registerReceiver(battery,filter);
            registered=true;
            if(initial!=null)read(initial);
            notifyState(this);
        }catch(RuntimeException e){stop(this);Toast.makeText(this,"Не удалось включить защиту",Toast.LENGTH_SHORT).show();}
        return START_NOT_STICKY;
    }
    private void read(Intent i){
        if(!active)return;
        temp=i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,Integer.MIN_VALUE);
        percent=MonitorOptions.batteryPercent(i.getIntExtra(BatteryManager.EXTRA_LEVEL,-1),i.getIntExtra(BatteryManager.EXTRA_SCALE,-1));
        evaluate();
    }
    private void evaluate(){
        if(!active)return;
        if(!alertsAvailable(this)){stop(this);return;}
        int mask=ProtectionOptions.selected(this);
        boolean nextHot=(mask&ProtectionOptions.HOT)!=0&&ProtectionOptions.hot(hot,temp);
        boolean nextLow=(mask&ProtectionOptions.LOW)!=0&&ProtectionOptions.low(low,percent);
        NotificationManager nm=getSystemService(NotificationManager.class);
        if(nextHot&&!hot)alert(HOT_NOTICE,"Перегрев батареи",
            String.format(java.util.Locale.ROOT,"Температура %.1f °C. Прекратите тяжёлую нагрузку и дайте телефону остыть.",temp/10.0));
        else if(!nextHot&&hot){notices.forget(HOT_NOTICE);nm.cancel(HOT_NOTICE);}
        if(nextLow&&!low)alert(LOW_NOTICE,"Батарея разряжена","Осталось "+percent+"%. Подключите зарядное устройство.");
        else if(!nextLow&&low){notices.forget(LOW_NOTICE);nm.cancel(LOW_NOTICE);}
        hot=nextHot;low=nextLow;
    }
    private void alert(int id,String title,String message){
        getSystemService(NotificationManager.class).notify(id,notices.keep(id,new Notification.Builder(this,ALERT_CHANNEL)
            .setSmallIcon(R.drawable.ic_protection).setContentTitle(title).setContentText(message)
            .setStyle(new Notification.BigTextStyle().bigText(message)).setContentIntent(open())
            .setCategory(Notification.CATEGORY_STATUS).setPriority(Notification.PRIORITY_HIGH)
            .setOngoing(true).setAutoCancel(false).setOnlyAlertOnce(true)));
    }
    private void release(){
        notices.close();
        if(options!=null){options.unregisterOnSharedPreferenceChangeListener(changed);options=null;}
        if(registered){unregisterReceiver(battery);registered=false;}
        hot=low=false;
        NotificationManager nm=getSystemService(NotificationManager.class);
        nm.cancel(HOT_NOTICE);nm.cancel(LOW_NOTICE);
        stopForeground(STOP_FOREGROUND_REMOVE);
    }
    @Override public void onDestroy(){
        if(instance==this){active=starting=false;clearWatchdog();instance=null;release();notifyState(this);}
        super.onDestroy();
    }
}
