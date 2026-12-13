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
    private static final long INTERVAL=300000;
    private static BatteryMonitorService instance;
    private static boolean starting;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private boolean running,busy,stopping,refreshPending,registered;
    private volatile boolean powered;
    private long lastAttempt=-1;
    private final BroadcastReceiver powerReceiver=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){
            if(Intent.ACTION_POWER_CONNECTED.equals(i.getAction()))changePower(true);
            else if(Intent.ACTION_POWER_DISCONNECTED.equals(i.getAction()))changePower(false);
            else if(running&&!powered&&!stopping){
                boolean screen=Intent.ACTION_SCREEN_ON.equals(i.getAction())||Intent.ACTION_SCREEN_OFF.equals(i.getAction());
                if(BatteryTelemetry.capture(BatteryMonitorService.this,screen))state(BatteryMonitorService.this);
            }
        }
    };
    static boolean paused(){return instance!=null&&instance.running&&instance.powered;}
    private boolean readPower(){
        Intent i=registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        return i!=null&&i.getIntExtra(BatteryManager.EXTRA_PLUGGED,0)!=0;
    }
    private void changePower(boolean connected){
        if(!running||powered==connected)return;
        powered=connected;main.removeCallbacks(tick);refreshPending=false;
        if(connected){
            BatteryHistory.pauseForPower(this,true);BatteryTelemetry.detach(this);state(this);
            if(stopping)completeStop();
        }else{
            BatteryHistory.reset(this);BatteryHistory.beginDischarge(this);BatteryTelemetry.capture(this,true);state(this);
            if(stopping){completeStop();return;}
            if(busy)refreshPending=true;else sample();
        }
    }
    static boolean active(){return starting||instance!=null&&instance.running;}
    static void start(Context c){
        if(active())return;
        starting=true;
        try{c.startForegroundService(new Intent(c,BatteryMonitorService.class));}
        catch(RuntimeException e){starting=false;throw e;}
    }
    static void stop(Context c){
        if(instance!=null&&instance.running){instance.finish();return;}
        starting=false;c.stopService(new Intent(c,BatteryMonitorService.class));BatteryHistory.breakInterval(c);state(c);
    }
    // Opening the tab refreshes lightweight data, but never restarts the expensive
    // five-minute BatteryStats interval just because the user changes pages.
    static void onStatisticsVisible(){
        BatteryMonitorService service=instance;
        if(service==null||!service.running||service.stopping)return;
        if(service.readPower()!=service.powered){service.changePower(!service.powered);return;}
        if(service.powered)return;
        long now=SystemClock.elapsedRealtime();
        if(!service.busy&&(service.lastAttempt<0||now-service.lastAttempt>=INTERVAL)){
            service.sample();
        }else if(BatteryTelemetry.capture(service,false))state(service);
    }
    static void reset(Context c){
        boolean wasPaused=BatteryHistory.awaitingUnplug(c);
        BatteryHistory.reset(c);
        if(instance!=null&&instance.running){
            if(instance.powered)BatteryHistory.pauseForPower(c);
            else{BatteryHistory.beginDischarge(c);BatteryTelemetry.capture(c,true);instance.refreshPending=true;instance.sample();}
        }else if(wasPaused)BatteryHistory.pauseForPower(c);
        state(c);
    }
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
            starting=false;running=true;BatteryHistory.breakInterval(this);
            IntentFilter powerFilter=new IntentFilter(Intent.ACTION_POWER_CONNECTED);
            powerFilter.addAction(Intent.ACTION_POWER_DISCONNECTED);
            powerFilter.addAction(Intent.ACTION_SCREEN_ON);powerFilter.addAction(Intent.ACTION_SCREEN_OFF);
            powerFilter.addAction(Intent.ACTION_BATTERY_CHANGED);
            if(Build.VERSION.SDK_INT>=33)registerReceiver(powerReceiver,powerFilter,Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(powerReceiver,powerFilter);
            registered=true;
            powered=readPower();
            if(powered)BatteryHistory.pauseForPower(this);
            else{
                if(BatteryHistory.awaitingUnplug(this)||BatteryTelemetry.clockChanged(this))BatteryHistory.reset(this);
                BatteryHistory.beginDischarge(this);BatteryTelemetry.detach(this);BatteryTelemetry.capture(this,true);
            }
            state(this);
            if(!powered)sample();
        }catch(RuntimeException e){starting=false;running=false;BatteryHistory.error(this,"Не удалось запустить сбор");state(this);stopSelf();}
        return START_NOT_STICKY;
    }
    private final Runnable tick=this::sample;
    private void sample(){
        if(!running||busy)return;
        if(readPower()!=powered){changePower(!powered);return;}
        if(powered)return;
        BatteryTelemetry.capture(this,true);
        main.removeCallbacks(tick);busy=true;refreshPending=false;lastAttempt=SystemClock.elapsedRealtime();
        long generation=BatteryHistory.generation(this);
        worker.execute(()->{
            java.util.Map<String,Double> result=null;String error=null;
            try{if(!powered)result=BatteryUsage.parse(readUsage());}
            catch(Exception e){error=e.getMessage()==null?"Нет данных BatteryStats":e.getMessage();}
            final java.util.Map<String,Double> data=result;final String failure=error;
            main.post(()->{
                busy=false;if(!running)return;
                if(readPower()!=powered){changePower(!powered);return;}
                if(powered){if(stopping)completeStop();return;}
                if(generation==BatteryHistory.generation(this)){
                    if(data!=null)BatteryHistory.record(this,generation,data);
                    else BatteryHistory.error(this,failure);
                }
                state(this);
                if(refreshPending){sample();return;}
                if(stopping)completeStop();
                else main.postDelayed(tick,INTERVAL);
            });
        });
    }
    private void finish(){
        if(!running){starting=false;stopSelf();return;}
        if(stopping)return;
        stopping=true;main.removeCallbacks(tick);state(this);
        if(powered)completeStop();else if(!busy)sample();
    }
    private void completeStop(){
        running=false;main.removeCallbacks(tick);BatteryTelemetry.detach(this);BatteryHistory.breakInterval(this);
        stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();state(this);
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
            if(powered)throw new IllegalStateException("Сбор на зарядке приостановлен");
            return reader.get().readUsage();
        }finally{if(bound)try{Shizuku.unbindUserService(args,connection,true);}catch(Exception ignored){}}
    }
    @Override public void onDestroy(){
        running=false;starting=false;if(registered){unregisterReceiver(powerReceiver);registered=false;}main.removeCallbacksAndMessages(null);worker.shutdownNow();
        if(instance==this){instance=null;BatteryTelemetry.detach(this);BatteryHistory.breakInterval(this);state(this);}
        super.onDestroy();
    }
}
