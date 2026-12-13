package com.scm.schcut;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.os.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import rikka.shizuku.Shizuku;

public final class BatteryMonitorService extends Service {
    static final String STATE_CHANGED="com.scm.schcut.BATTERY_MONITOR_CHANGED";
    private static final String CHANNEL="scm_battery_statistics";
    private static final String STOP="com.scm.schcut.BATTERY_MONITOR_STOP";
    private static final int NOTICE=830;
    private static final long INTERVAL=120000;
    private static BatteryMonitorService instance;
    private static boolean starting;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private boolean running,busy,stopping,refreshPending;
    static boolean active(){return starting||instance!=null&&instance.running;}
    static void start(Context c){
        if(active())return;
        if(!RateController.ready())throw new IllegalStateException("Подключите Shizuku");
        starting=true;
        try{c.startForegroundService(new Intent(c,BatteryMonitorService.class));}
        catch(RuntimeException e){starting=false;throw e;}
    }
    static void stop(Context c){
        if(instance!=null&&instance.running){instance.finish();return;}
        starting=false;c.stopService(new Intent(c,BatteryMonitorService.class));BatteryHistory.breakInterval(c);state(c);
    }
    static void refresh(){if(instance!=null&&instance.running&&!instance.stopping)instance.sample();}
    static void reset(Context c){BatteryHistory.reset(c);if(instance!=null&&instance.running){instance.refreshPending=true;instance.sample();}state(c);}
    private static void state(Context c){c.sendBroadcast(new Intent(STATE_CHANGED).setPackage(c.getPackageName()));}
    @Override public void onCreate(){super.onCreate();instance=this;}
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public int onStartCommand(Intent intent,int flags,int id){
        if(intent!=null&&STOP.equals(intent.getAction())){finish();return START_NOT_STICKY;}
        if(running)return START_NOT_STICKY;
        try{
            NotificationManager nm=getSystemService(NotificationManager.class);
            if(nm.getNotificationChannel(CHANNEL)==null)nm.createNotificationChannel(new NotificationChannel(CHANNEL,"Статистика батареи",NotificationManager.IMPORTANCE_LOW));
            PendingIntent open=PendingIntent.getActivity(this,830,new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            PendingIntent off=PendingIntent.getService(this,831,new Intent(this,BatteryMonitorService.class).setAction(STOP),PendingIntent.FLAG_IMMUTABLE);
            Notification n=new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.ic_battery_stats)
                .setContentTitle("Статистика батареи").setContentText("Сбор данных об энергопотреблении")
                .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
                .addAction(new Notification.Action.Builder(R.drawable.ic_battery_stats,"Выключить",off).build()).build();
            if(Build.VERSION.SDK_INT>=34)startForeground(NOTICE,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            else startForeground(NOTICE,n);
            if(!starting){stopSelf();return START_NOT_STICKY;}
            starting=false;running=true;BatteryHistory.breakInterval(this);state(this);sample();
        }catch(RuntimeException e){starting=false;running=false;BatteryHistory.error(this,"Не удалось запустить сбор");state(this);stopSelf();}
        return START_NOT_STICKY;
    }
    private final Runnable tick=this::sample;
    private void sample(){
        if(!running||busy)return;
        main.removeCallbacks(tick);busy=true;refreshPending=false;
        long generation=BatteryHistory.generation(this);
        worker.execute(()->{
            java.util.Map<String,Double> result=null;String error=null;
            try{result=BatteryUsage.parse(readUsage());}
            catch(Exception e){error=e.getMessage()==null?"Нет данных BatteryStats":e.getMessage();}
            final java.util.Map<String,Double> data=result;final String failure=error;
            main.post(()->{
                busy=false;if(!running)return;
                if(generation==BatteryHistory.generation(this)){
                    if(data!=null)BatteryHistory.record(this,generation,data);
                    else BatteryHistory.error(this,failure);
                }
                state(this);
                if(refreshPending){sample();return;}
                if(stopping){running=false;BatteryHistory.breakInterval(this);stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();state(this);}
                else main.postDelayed(tick,INTERVAL);
            });
        });
    }
    private void finish(){
        if(!running){starting=false;stopSelf();return;}
        if(stopping)return;
        stopping=true;main.removeCallbacks(tick);state(this);
        if(!busy)sample();
    }
    private String readUsage() throws Exception{
        if(!RateController.ready())throw new IllegalStateException("Нет связи с Shizuku");
        Shizuku.UserServiceArgs args=new Shizuku.UserServiceArgs(new ComponentName(this,BatteryReader.class))
            .processNameSuffix("battery").daemon(false).version(1);
        AtomicReference<IBatteryReader> reader=new AtomicReference<>();
        CountDownLatch connected=new CountDownLatch(1);
        ServiceConnection connection=new ServiceConnection(){
            @Override public void onServiceConnected(ComponentName n,IBinder b){reader.set(IBatteryReader.Stub.asInterface(b));connected.countDown();}
            @Override public void onServiceDisconnected(ComponentName n){reader.set(null);connected.countDown();}
        };
        boolean bound=false;
        try{
            Shizuku.bindUserService(args,connection);bound=true;
            if(!connected.await(10,TimeUnit.SECONDS)||reader.get()==null)throw new IllegalStateException("Нет связи с Shizuku");
            return reader.get().readUsage();
        }finally{if(bound)try{Shizuku.unbindUserService(args,connection,true);}catch(Exception ignored){}}
    }
    @Override public void onDestroy(){
        running=false;starting=false;main.removeCallbacksAndMessages(null);worker.shutdownNow();
        if(instance==this){instance=null;BatteryHistory.breakInterval(this);state(this);}
        super.onDestroy();
    }
}
