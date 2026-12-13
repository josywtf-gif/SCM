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
    private static final String CHANNEL="scm_battery_statistics_high";
    private static final String STOP="com.scm.schcut.BATTERY_MONITOR_STOP";
    private static final int NOTICE=830;
    private final OngoingNotifications.Keeper notices=new OngoingNotifications.Keeper(this);
    private static final long INTERVAL=300000;
    private static BatteryMonitorService instance;
    private static boolean starting;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private boolean running,busy,refreshPending,registered;
    private volatile boolean powered;
    private long lastAttempt=-1;
    private BatteryWeekHistory weekly;
    private final BroadcastReceiver powerReceiver=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){
            if(!running)return;
            String action=i.getAction();
            Boolean power=Intent.ACTION_POWER_CONNECTED.equals(action)?Boolean.TRUE:
                Intent.ACTION_POWER_DISCONNECTED.equals(action)?Boolean.FALSE:null;
            Boolean screenOn=Intent.ACTION_SCREEN_ON.equals(action)?Boolean.TRUE:
                Intent.ACTION_SCREEN_OFF.equals(action)?Boolean.FALSE:null;
            boolean weekChanged=weekly!=null&&weekly.capture(Intent.ACTION_BATTERY_CHANGED.equals(action)?i:null,power,screenOn,false);
            if(power!=null){changePower(power);if(weekChanged)state(BatteryMonitorService.this);}
            else {
                boolean cycleChanged=!powered&&BatteryTelemetry.capture(BatteryMonitorService.this,screenOn!=null);
                if(cycleChanged||weekChanged)state(BatteryMonitorService.this);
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
        if(weekly!=null)weekly.capture(null,connected,null,false);
        powered=connected;main.removeCallbacks(tick);refreshPending=false;
        if(connected){
            BatteryHistory.pauseForPower(this,true);state(this);
        }else{
            BatteryHistory.reset(this);BatteryHistory.beginDischarge(this);BatteryTelemetry.capture(this,true);state(this);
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
        if(service==null||!service.running)return;
        if(service.readPower()!=service.powered){service.changePower(!service.powered);return;}
        boolean weekChanged=service.weekly!=null&&service.weekly.capture(null,null,null,false);
        if(service.powered){if(weekChanged)state(service);return;}
        long now=SystemClock.elapsedRealtime();
        if(!service.busy&&(service.lastAttempt<0||now-service.lastAttempt>=INTERVAL)){
            service.sample();
        }else if(BatteryTelemetry.capture(service,false)||weekChanged)state(service);
    }
    private static void state(Context c){c.sendBroadcast(new Intent(STATE_CHANGED).setPackage(c.getPackageName()));}
    @Override public void onCreate(){super.onCreate();instance=this;}
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public int onStartCommand(Intent intent,int flags,int id){
        if(intent!=null&&STOP.equals(intent.getAction())){finish();return START_NOT_STICKY;}
        if(running)return START_NOT_STICKY;
        try{
            OngoingNotifications.statusChannel(this,CHANNEL,"Статистика батареи");
            PendingIntent open=PendingIntent.getActivity(this,830,new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            PendingIntent off=PendingIntent.getService(this,831,new Intent(this,BatteryMonitorService.class).setAction(STOP),PendingIntent.FLAG_IMMUTABLE);
            Notification n=notices.keep(NOTICE,OngoingNotifications.status(this,CHANNEL).setSmallIcon(R.drawable.ic_battery_stats)
                .setContentTitle("Статистика батареи").setContentText("Сбор данных об энергопотреблении")
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(R.drawable.ic_battery_stats,"Выключить",off).build()));
            if(Build.VERSION.SDK_INT>=34)startForeground(NOTICE,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            else startForeground(NOTICE,n);
            if(!starting){stopSelf();return START_NOT_STICKY;}
            // A successful explicit enable always starts a clean cycle.
            BatteryHistory.reset(this);
            starting=false;running=true;lastAttempt=-1;refreshPending=false;
            IntentFilter powerFilter=new IntentFilter(Intent.ACTION_POWER_CONNECTED);
            powerFilter.addAction(Intent.ACTION_POWER_DISCONNECTED);
            powerFilter.addAction(Intent.ACTION_SCREEN_ON);powerFilter.addAction(Intent.ACTION_SCREEN_OFF);
            powerFilter.addAction(Intent.ACTION_BATTERY_CHANGED);
            if(!registered){
                if(Build.VERSION.SDK_INT>=33)registerReceiver(powerReceiver,powerFilter,Context.RECEIVER_NOT_EXPORTED);
                else registerReceiver(powerReceiver,powerFilter);
                registered=true;
            }
            powered=readPower();
            weekly=new BatteryWeekHistory(this);weekly.capture(null,powered,null,true);
            if(powered)BatteryHistory.pauseForPower(this);
            else{
                BatteryHistory.beginDischarge(this);BatteryTelemetry.capture(this,true);
            }
            state(this);
            if(!powered){if(busy)refreshPending=true;else sample();}
        }catch(RuntimeException e){notices.close();starting=false;running=false;BatteryHistory.error(this,"Не удалось запустить сбор");state(this);stopSelf();}
        return START_NOT_STICKY;
    }
    private final Runnable tick=this::sample;
    private void sample(){
        if(!running||busy)return;
        if(readPower()!=powered){changePower(!powered);return;}
        if(powered)return;
        if(weekly!=null)weekly.capture(null,false,null,false);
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
                if(powered)return;
                if(generation==BatteryHistory.generation(this)){
                    if(data!=null)BatteryHistory.record(this,generation,data);
                    else BatteryHistory.error(this,failure);
                }
                state(this);
                if(refreshPending){sample();return;}
                main.postDelayed(tick,INTERVAL);
            });
        });
    }
    private void finish(){
        if(!running){starting=false;notices.close();stopSelf();return;}
        main.removeCallbacks(tick);refreshPending=false;
        // Finalize at the moment of disabling, rather than waiting for a slow
        // BatteryStats read. Its late callback cannot change the frozen report.
        if(!powered&&readPower()){
            powered=true;BatteryHistory.pauseForPower(this,true);
        }
        if(weekly!=null){weekly.capture(null,null,null,true);weekly=null;}
        BatteryHistory.freezeForStop(this);
        running=false;starting=false;notices.close();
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
        notices.close();
        if(running){
            if(weekly!=null){weekly.capture(null,null,null,true);weekly=null;}
            if(!powered&&readPower()){powered=true;BatteryHistory.pauseForPower(this,true);}
            BatteryHistory.freezeForStop(this);
        }
        running=false;starting=false;if(registered){unregisterReceiver(powerReceiver);registered=false;}main.removeCallbacksAndMessages(null);worker.shutdownNow();
        if(instance==this){instance=null;BatteryTelemetry.detach(this);BatteryHistory.breakInterval(this);state(this);}
        super.onDestroy();
    }
}
