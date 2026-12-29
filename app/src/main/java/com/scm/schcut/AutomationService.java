package com.scm.schcut;
import android.app.*;
import android.content.*;
import android.net.*;
import android.os.*;
import android.media.AudioManager;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import rikka.shizuku.Shizuku;

public final class AutomationService extends Service {
    static final String STATE_CHANGED="com.scm.schcut.AUTOMATION_CHANGED";
    private static final String CHANNEL="scm_automation_high",RESULTS="scm_automation_results";
    private final OngoingNotifications.Keeper notices=new OngoingNotifications.Keeper(this);
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private ConnectivityManager networks;
    private volatile boolean running;
    private boolean registered,receiverRegistered;
    private final Map<String,String> seen=new HashMap<>();
    private final Set<String> pending=new HashSet<>();
    private final Map<String,Long> lastRun=new HashMap<>();
    private volatile Boolean wifi,power,screen,low;
    private final Runnable evaluate=()->evaluate(true);
    private final ConnectivityManager.NetworkCallback callback=new ConnectivityManager.NetworkCallback(){
        @Override public void onAvailable(Network n){schedule();}
        @Override public void onLost(Network n){schedule();}
    };
    private final BroadcastReceiver receiver=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){if(running){if(wifi==null)schedule();else evaluate(false);}}
    };
    private final Shizuku.OnBinderReceivedListener binder=()->main.post(this::retryPending);
    private final Shizuku.OnRequestPermissionResultListener permission=(r,v)->main.post(this::retryPending);
    static void sync(Context context){
        Context c=context.getApplicationContext();Intent i=new Intent(c,AutomationService.class);
        if(!AutomationRules.active(c)){c.stopService(i);return;}
        try{c.startForegroundService(i);}catch(RuntimeException e){
            for(AutomationRules.Rule r:AutomationRules.load(c))if(r.enabled)AutomationRules.status(c,r.id,"Фоновая служба недоступна");
        }
    }
    @Override public void onCreate(){
        super.onCreate();networks=getSystemService(ConnectivityManager.class);
        Shizuku.addBinderReceivedListenerSticky(binder);Shizuku.addRequestPermissionResultListener(permission);
    }
    @Override public int onStartCommand(Intent intent,int flags,int id){
        if(!AutomationRules.active(this)){stopSelf();return START_NOT_STICKY;}
        startForeground(835,notice());
        if(!running){
            running=true;
            try{
                networks.registerNetworkCallback(new NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build(),callback,main);registered=true;
                IntentFilter f=new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
                f.addAction(Intent.ACTION_POWER_CONNECTED);f.addAction(Intent.ACTION_POWER_DISCONNECTED);
                f.addAction(Intent.ACTION_SCREEN_ON);f.addAction(Intent.ACTION_SCREEN_OFF);
                if(Build.VERSION.SDK_INT>=33)registerReceiver(receiver,f,Context.RECEIVER_NOT_EXPORTED);else registerReceiver(receiver,f);
                receiverRegistered=true;
            }catch(RuntimeException e){for(AutomationRules.Rule r:AutomationRules.load(this))if(r.enabled)status(r.id,"Не удалось запустить мониторинг");stopSelf();return START_NOT_STICKY;}
        }
        schedule();return START_STICKY;
    }
    private Notification notice(){
        OngoingNotifications.statusChannel(this,CHANNEL,"Автоматизации");
        PendingIntent open=PendingIntent.getActivity(this,835,new Intent(this,MainActivity.class).putExtra("open_automations",true),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        return notices.keep(835,OngoingNotifications.status(this,CHANNEL).setSmallIcon(R.drawable.ic_monitor)
            .setContentTitle("Автоматизации SCM").setContentText("Правила активны").setContentIntent(open));
    }
    private void schedule(){if(running){main.removeCallbacks(evaluate);main.postDelayed(evaluate,1500);}}
    private boolean wifiConnected(){
        for(Network n:networks.getAllNetworks()){NetworkCapabilities c=networks.getNetworkCapabilities(n);
            if(c!=null&&c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)&&c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN))return true;}
        return false;
    }
    private boolean condition(int c){switch(c){case 1:return Boolean.TRUE.equals(wifi);case 2:return Boolean.FALSE.equals(wifi);case 3:return Boolean.TRUE.equals(power);case 4:return Boolean.FALSE.equals(power);case 5:return Boolean.TRUE.equals(screen);case 6:return Boolean.FALSE.equals(screen);default:return true;}}
    private boolean state(int trigger){switch(trigger){case 0:return Boolean.TRUE.equals(wifi);case 1:return Boolean.FALSE.equals(wifi);case 2:return Boolean.TRUE.equals(power);case 3:return Boolean.FALSE.equals(power);case 4:return Boolean.TRUE.equals(screen);case 5:return Boolean.FALSE.equals(screen);case 6:return Boolean.TRUE.equals(low);case 7:return Boolean.FALSE.equals(low);default:return false;}}
    private void evaluate(boolean confirmWifi){
        if(!running)return;
        // A battery broadcast must not prematurely confirm a pending network transition.
        boolean[] before=new boolean[8];for(int i=0;i<8;i++)before[i]=state(i);
        boolean initial=wifi==null;
        if(confirmWifi)wifi=wifiConnected();
        Intent battery=registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if(battery!=null){power=battery.getIntExtra(BatteryManager.EXTRA_PLUGGED,0)!=0;
            int level=battery.getIntExtra(BatteryManager.EXTRA_LEVEL,-1),scale=battery.getIntExtra(BatteryManager.EXTRA_SCALE,100);
            if(level>=0&&scale>0)low=level*100L<20L*scale;}
        screen=getSystemService(PowerManager.class).isInteractive();
        Set<String> active=new HashSet<>();
        for(AutomationRules.Rule rule:AutomationRules.load(this)){
            if(!rule.enabled)continue;active.add(rule.id);
            String signature=rule.signature();boolean fresh=!signature.equals(seen.put(rule.id,signature));
            if(AutomationTransition.shouldRun(initial,fresh,rule.trigger,before[rule.trigger],state(rule.trigger),condition(rule.condition)))run(rule);
            if(!state(rule.trigger))pending.remove(rule.id);
        }
        seen.keySet().retainAll(active);pending.retainAll(active);lastRun.keySet().retainAll(active);
    }
    private void retryPending(){
        if(!running||!RateController.ready())return;
        for(String id:new ArrayList<>(pending)){
            pending.remove(id);AutomationRules.Rule rule=AutomationRules.find(this,id);
            if(rule!=null&&rule.enabled&&state(rule.trigger)&&condition(rule.condition))run(rule);
        }
    }
    private static boolean privileged(int type){return type<=3||type==5||type==6||type==7;}
    private void run(AutomationRules.Rule rule){
        // Check all required permissions before executing any part of a macro.
        for(AutomationRules.Step s:rule.steps)if(privileged(s.type)&&!RateController.ready()){
            pending.add(rule.id);status(rule.id,"Подключите Shizuku");return;}
        long now=SystemClock.elapsedRealtime();
        Long last=lastRun.get(rule.id);if(last!=null&&now-last<3000){status(rule.id,"Повтор пропущен");return;}
        lastRun.put(rule.id,now);status(rule.id,"Выполняется…");
        worker.execute(()->{
            String result="Выполнено";
            try{
                for(AutomationRules.Step step:rule.steps){
                    AutomationRules.Rule current=AutomationRules.find(this,rule.id);
                    if(!running||current==null||!current.enabled||!current.signature().equals(rule.signature()))return;
                    if(rule.trigger<2&&wifiConnected()!=(rule.trigger==0))return;
                    execute(step,rule);
                    if(privileged(step.type))result="Команды отправлены";
                }
            }catch(Exception e){result="Ошибка: "+(e.getMessage()==null?"Действие недоступно":e.getMessage());}
            String finalResult=result;
            main.post(()->{if(running&&AutomationRules.find(this,rule.id)!=null)status(rule.id,finalResult);});
        });
    }
    private void execute(AutomationRules.Step step,AutomationRules.Rule rule)throws Exception{
        if(privileged(step.type)){
            if(step.type<=1){
                if(step.value.isEmpty())getPackageManager().getPackageInfo("com.happproxy",0);
                else {
                    String[] parts=step.value.split("\\|",3);
                    if(parts.length!=3)throw new IllegalArgumentException("Настройте VPN-клиент");
                    ComponentName component=ComponentName.unflattenFromString(parts[0]);
                    if(component==null)throw new IllegalArgumentException("Некорректная Activity");
                    android.content.pm.ActivityInfo info=getPackageManager().getActivityInfo(component,0);
                    if(!info.exported||!info.enabled)throw new IllegalArgumentException("Activity недоступна");
                }
            }
            send(step,rule);return;
        }
        AudioManager audio=getSystemService(AudioManager.class);
        switch(step.type){
            case 4:int p=Integer.parseInt(step.value);audio.setStreamVolume(AudioManager.STREAM_MUSIC,Math.round(audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)*p/100f),0);break;
            case 8:
                NotificationManager nm=getSystemService(NotificationManager.class);
                if(!nm.areNotificationsEnabled())throw new IllegalStateException("Уведомления SCM отключены");
                nm.createNotificationChannel(new NotificationChannel(RESULTS,"Действия автоматизаций",NotificationManager.IMPORTANCE_DEFAULT));
                nm.notify(10000+(int)(SystemClock.elapsedRealtime()%1000000),new Notification.Builder(this,RESULTS)
                    .setSmallIcon(R.drawable.ic_monitor).setContentTitle("SCM").setContentText(step.value).setAutoCancel(true).build());break;
            case 9:case 10:
                audio.setRingerMode(step.type==9?AudioManager.RINGER_MODE_SILENT:AudioManager.RINGER_MODE_NORMAL);break;
            default:throw new IllegalArgumentException("Действие недоступно");
        }
    }
    private void send(AutomationRules.Step step,AutomationRules.Rule rule)throws Exception{
        AtomicReference<IAutomationShell> shell=new AtomicReference<>();CountDownLatch latch=new CountDownLatch(1);
        Shizuku.UserServiceArgs args=new Shizuku.UserServiceArgs(new ComponentName(this,AutomationShell.class)).processNameSuffix("automation").daemon(false).version(2);
        ServiceConnection connection=new ServiceConnection(){
            @Override public void onServiceConnected(ComponentName n,IBinder b){shell.set(IAutomationShell.Stub.asInterface(b));latch.countDown();}
            @Override public void onServiceDisconnected(ComponentName n){shell.set(null);latch.countDown();}
        };
        try{
            Shizuku.bindUserService(args,connection);
            if(!latch.await(8,TimeUnit.SECONDS)||shell.get()==null)throw new IllegalStateException("Нет связи с Shizuku");
            if(!running)throw new IllegalStateException("Автоматизации остановлены");
            if(rule.trigger<2&&wifiConnected()!=(rule.trigger==0))throw new IllegalStateException("Wi-Fi изменился");
            AutomationRules.Rule current=AutomationRules.find(this,rule.id);
            if(current==null||!current.enabled||!current.signature().equals(rule.signature()))throw new IllegalStateException("Правило изменилось");
            shell.get().runAction(android.os.Process.myUserHandle().hashCode(),step.type,step.value);
        }finally{try{Shizuku.unbindUserService(args,connection,true);}catch(Exception ignored){}}
    }
    private void status(String id,String value){AutomationRules.status(this,id,value);sendBroadcast(new Intent(STATE_CHANGED).setPackage(getPackageName()));}
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public void onDestroy(){
        running=false;main.removeCallbacksAndMessages(null);
        if(registered)try{networks.unregisterNetworkCallback(callback);}catch(RuntimeException ignored){}
        if(receiverRegistered)unregisterReceiver(receiver);
        Shizuku.removeBinderReceivedListener(binder);Shizuku.removeRequestPermissionResultListener(permission);
        worker.shutdownNow();notices.close();stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy();
    }
    public static final class Boot extends BroadcastReceiver{
        @Override public void onReceive(Context c,Intent i){if(Intent.ACTION_BOOT_COMPLETED.equals(i.getAction()))sync(c);}
    }
}
