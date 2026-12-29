package com.scm.schcut;

import android.app.*;
import android.content.*;
import android.net.*;
import android.os.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import rikka.shizuku.Shizuku;

// Event-driven: no periodic timer, polling, location access or wake lock.
public final class AutomationService extends Service {
    static final String STATE_CHANGED="com.scm.schcut.AUTOMATION_CHANGED";
    private static final String CHANNEL="scm_automation";
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private ConnectivityManager networks;
    private boolean registered,busy,recheck,retry;
    private volatile boolean running;
    private int connectedRule,disconnectedRule;
    private final AutomationTransition transition=new AutomationTransition();
    private final Runnable evaluate=this::evaluate;
    private final ConnectivityManager.NetworkCallback callback=new ConnectivityManager.NetworkCallback(){
        @Override public void onAvailable(Network n){schedule();}
        @Override public void onLost(Network n){schedule();}
    };
    private final Shizuku.OnBinderReceivedListener binderReceived=()->main.post(()->{
        if(running&&retry){transition.reset();schedule();}
    });
    private final Shizuku.OnRequestPermissionResultListener permission=(request,result)->main.post(()->{
        if(running&&retry&&RateController.ready()){transition.reset();schedule();}
    });

    static void sync(Context context){
        Context c=context.getApplicationContext();
        Intent intent=new Intent(c,AutomationService.class);
        if(!AutomationRules.active(c)){c.stopService(intent);return;}
        try{c.startForegroundService(intent);}
        catch(RuntimeException e){
            for(int i=0;i<2;i++)if(AutomationRules.get(c,i)>0)
                AutomationRules.status(c,i,"Не удалось запустить фоновую службу");
        }
    }
    @Override public void onCreate(){
        super.onCreate();
        networks=getSystemService(ConnectivityManager.class);
        Shizuku.addBinderReceivedListenerSticky(binderReceived);
        Shizuku.addRequestPermissionResultListener(permission);
    }
    @Override public int onStartCommand(Intent intent,int flags,int id){
        if(!AutomationRules.active(this)){stopSelf();return START_NOT_STICKY;}
        startForeground(835,notice());
        int c=AutomationRules.get(this,AutomationRules.WIFI_CONNECTED);
        int d=AutomationRules.get(this,AutomationRules.WIFI_DISCONNECTED);
        boolean changed=c!=connectedRule||d!=disconnectedRule;
        connectedRule=c;disconnectedRule=d;
        if(!running){
            running=true;
            try{
                NetworkRequest request=new NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build();
                networks.registerNetworkCallback(request,callback,main);registered=true;
            }catch(RuntimeException e){
                for(int i=0;i<2;i++)if(AutomationRules.get(this,i)>0)status(i,"Не удалось отслеживать Wi-Fi");
                stopSelf();return START_NOT_STICKY;
            }
            schedule();
        }else if(changed||(retry&&RateController.ready())){
            if(retry&&RateController.ready())transition.reset();
            schedule();
        }
        return START_STICKY;
    }
    private Notification notice(){
        NotificationManager nm=getSystemService(NotificationManager.class);
        NotificationChannel channel=new NotificationChannel(CHANNEL,"Автоматизации",NotificationManager.IMPORTANCE_LOW);
        channel.setShowBadge(false);nm.createNotificationChannel(channel);
        PendingIntent open=PendingIntent.getActivity(this,835,new Intent(this,MainActivity.class)
            .putExtra("open_automations",true),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.ic_monitor)
            .setContentTitle("Автоматизации SCM").setContentText("Отслеживание Wi-Fi")
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).build();
    }
    private void schedule(){
        if(!running)return;
        main.removeCallbacks(evaluate);main.postDelayed(evaluate,2000);
    }
    private boolean wifiConnected(){
        for(Network n:networks.getAllNetworks()){
            NetworkCapabilities c=networks.getNetworkCapabilities(n);
            if(c!=null&&c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                &&c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN))return true;
        }
        return false;
    }
    private void evaluate(){
        if(!running)return;
        if(busy){recheck=true;return;}
        int trigger=wifiConnected()?AutomationRules.WIFI_CONNECTED:AutomationRules.WIFI_DISCONNECTED;
        int action=AutomationRules.get(this,trigger);
        if(!transition.observe(trigger,action))return;
        retry=false;
        if(!RateController.ready()){retry=true;status(trigger,"Подключите Shizuku");return;}
        try{getPackageManager().getPackageInfo("com.happproxy",0);}
        catch(android.content.pm.PackageManager.NameNotFoundException e){status(trigger,"Happ не установлен");return;}
        busy=true;status(trigger,"Выполняется…");
        worker.execute(()->{
            String result;
            try{result=send(trigger,action);}
            catch(Exception e){result="Ошибка: "+(e.getMessage()==null?"Happ / Shizuku":e.getMessage());}
            final String message=result;
            main.post(()->{
                busy=false;if(!running)return;
                if(AutomationRules.get(this,trigger)==action)status(trigger,message);
                if(!RateController.ready()){retry=true;}
                if(recheck){recheck=false;schedule();}
            });
        });
    }
    private String send(int trigger,int action)throws Exception{
        AtomicReference<IAutomationShell> shell=new AtomicReference<>();
        CountDownLatch latch=new CountDownLatch(1);
        Shizuku.UserServiceArgs args=new Shizuku.UserServiceArgs(new ComponentName(this,AutomationShell.class))
            .processNameSuffix("automation").daemon(false).version(1);
        ServiceConnection connection=new ServiceConnection(){
            @Override public void onServiceConnected(ComponentName n,IBinder b){shell.set(IAutomationShell.Stub.asInterface(b));latch.countDown();}
            @Override public void onServiceDisconnected(ComponentName n){shell.set(null);latch.countDown();}
        };
        try{
            Shizuku.bindUserService(args,connection);
            if(!latch.await(8,TimeUnit.SECONDS)||shell.get()==null)throw new IllegalStateException("Нет связи с Shizuku");
            int current=wifiConnected()?AutomationRules.WIFI_CONNECTED:AutomationRules.WIFI_DISCONNECTED;
            if(!running||current!=trigger||AutomationRules.get(this,trigger)!=action)return "Условие изменилось";
            return shell.get().setHapp(android.os.Process.myUserHandle().hashCode(),action==AutomationRules.CONNECT);
        }finally{try{Shizuku.unbindUserService(args,connection,true);}catch(Exception ignored){}}
    }
    private void status(int trigger,String value){
        AutomationRules.status(this,trigger,value);
        sendBroadcast(new Intent(STATE_CHANGED).setPackage(getPackageName()));
    }
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public void onDestroy(){
        running=false;main.removeCallbacksAndMessages(null);
        if(registered)try{networks.unregisterNetworkCallback(callback);}catch(RuntimeException ignored){}
        Shizuku.removeBinderReceivedListener(binderReceived);
        Shizuku.removeRequestPermissionResultListener(permission);
        worker.shutdownNow();stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }
    public static final class Boot extends BroadcastReceiver{
        @Override public void onReceive(Context c,Intent i){
            if(Intent.ACTION_BOOT_COMPLETED.equals(i.getAction()))sync(c);
        }
    }
}
