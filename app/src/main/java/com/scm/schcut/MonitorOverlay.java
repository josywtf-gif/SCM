package com.scm.schcut;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.provider.Settings;
import android.service.quicksettings.TileService;
import android.view.*;
import android.widget.TextView;
import android.widget.Toast;

public final class MonitorOverlay extends Service {
    private static volatile boolean active,starting;
    private static final Handler CONTROL=new Handler(Looper.getMainLooper());
    private static MonitorOverlay instance;
    private static int requestToken;
    private static Runnable watchdog;
    private int serviceToken;
    private static final int NOTICE=810;
    private static final String STOP="com.scm.schcut.MONITOR_STOP",CHANNEL="scm_monitor";
    private final Handler main=new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private Context windowContext;
    private TextView view;
    private WindowManager.LayoutParams params;
    private boolean running,screenOn,registered;
    private int generation;
    static boolean active(){return active;}
    static boolean starting(){return starting;}
    static void start(Context c){
        if(active||starting)return;
        starting=true;
        final Context app=c.getApplicationContext();
        final int token=++requestToken;
        clearWatchdog();
        try{
            app.startForegroundService(new Intent(app,MonitorOverlay.class).putExtra("request_token",token));
            watchdog=()->{
                if(starting&&requestToken==token){
                    stop(app);
                    Toast.makeText(app,"Не удалось запустить мониторинг",Toast.LENGTH_SHORT).show();
                }
            };
            CONTROL.postDelayed(watchdog,8000);
            notifyTile(app);
        }catch(RuntimeException e){starting=false;clearWatchdog();notifyTile(app);throw e;}
    }
    private static void clearWatchdog(){
        if(watchdog!=null){CONTROL.removeCallbacks(watchdog);watchdog=null;}
    }
    static void stop(Context c){
        ++requestToken;
        clearWatchdog();
        starting=false;active=false;
        // Remove the window and invalidate pending samples synchronously on the main thread.
        if(instance!=null)instance.releaseWindow();
        try{c.stopService(new Intent(c,MonitorOverlay.class));}
        finally{notifyTile(c);}
    }
    private static void notifyTile(Context c){
        MonitorTile.refreshBound();
        try{TileService.requestListeningState(c,new ComponentName(c,MonitorTile.class));}catch(RuntimeException ignored){}
    }
    private final BroadcastReceiver screen=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){
            if(Intent.ACTION_SCREEN_OFF.equals(i.getAction()))pauseSampling();
            else if(Intent.ACTION_SCREEN_ON.equals(i.getAction())&&running)resumeSampling();
        }
    };
    @Override public void onCreate(){super.onCreate();instance=this;}
    @Override public IBinder onBind(Intent i){return null;}
    @Override public int onStartCommand(Intent i,int flags,int id){
        if(i!=null&&STOP.equals(i.getAction())){stop(this);return START_NOT_STICKY;}
        int token=i==null?-1:i.getIntExtra("request_token",-1);
        if(running&&serviceToken==token)return START_NOT_STICKY;
        if(running)releaseWindow();
        serviceToken=token;
        try{
            NotificationManager nm=getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel(CHANNEL,"Мониторинг SCM",NotificationManager.IMPORTANCE_LOW));
            PendingIntent stop=PendingIntent.getService(this,82,new Intent(this,MonitorOverlay.class).setAction(STOP),PendingIntent.FLAG_IMMUTABLE);
            Notification notification=new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.ic_monitor)
                .setContentTitle("Мониторинг SCM").setContentText("Показатели поверх приложений")
                .setOngoing(true).addAction(new Notification.Action.Builder(R.drawable.ic_monitor,"Выключить",stop).build()).build();
            if(Build.VERSION.SDK_INT>=34)startForeground(NOTICE,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            else startForeground(NOTICE,notification);
            if(token!=requestToken||!starting){stopSelf(id);return START_NOT_STICKY;}
            if(!Settings.canDrawOverlays(this)||!RateController.ready())throw new IllegalStateException("Нет разрешения на мониторинг");
            windowContext=this;
            if(Build.VERSION.SDK_INT>=30){
                Display display=getSystemService(android.hardware.display.DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
                if(display==null)throw new IllegalStateException("Нет дисплея");
                windowContext=createDisplayContext(display).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,null);
            }
            wm=windowContext.getSystemService(WindowManager.class);
            view=new TextView(windowContext);view.setTextColor(Color.WHITE);view.setTextSize(12);
            view.setTypeface(Typeface.MONOSPACE,Typeface.BOLD);view.setIncludeFontPadding(false);
            view.setPadding(dp(7),dp(5),dp(7),dp(5));view.setLineSpacing(dp(2),1);
            view.setText("CPU  — °C\nАКБ  — °C\nCPU  — %");
            GradientDrawable bg=new GradientDrawable();bg.setColor(0xE8171420);bg.setCornerRadius(dp(8));view.setBackground(bg);
            view.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            params=new WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT,WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
            params.gravity=Gravity.TOP|Gravity.LEFT;params.x=dp(5);params.y=dp(5);
            params.alpha=.75f;
            params.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER;
            if(Build.VERSION.SDK_INT>=30){params.setFitInsetsTypes(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());params.setFitInsetsIgnoringVisibility(true);}
            wm.addView(view,params);
            running=true;active=true;starting=false;clearWatchdog();notifyTile(this);
            IntentFilter filter=new IntentFilter();filter.addAction(Intent.ACTION_SCREEN_OFF);filter.addAction(Intent.ACTION_SCREEN_ON);
            if(Build.VERSION.SDK_INT>=33)registerReceiver(screen,filter,Context.RECEIVER_NOT_EXPORTED);else registerReceiver(screen,filter);
            registered=true;
            if(getSystemService(PowerManager.class).isInteractive())resumeSampling();else pauseSampling();
        }catch(Exception e){
            if(serviceToken==requestToken){starting=false;active=false;clearWatchdog();}
            releaseWindow();notifyTile(this);
            Toast.makeText(this,"Мониторинг: "+e.getMessage(),Toast.LENGTH_LONG).show();stopSelf();
        }
        return START_NOT_STICKY;
    }
    private int dp(float d){return Math.round(d*(windowContext==null?getResources():windowContext.getResources()).getDisplayMetrics().density);}
    private void pauseSampling(){
        screenOn=false;generation++;main.removeCallbacksAndMessages(null);MonitorAccess.retain(false);
        if(view!=null)view.setVisibility(View.INVISIBLE);
    }
    private void resumeSampling(){
        if(screenOn)return;
        screenOn=true;generation++;MonitorAccess.retain(true);
        if(view!=null)view.setVisibility(View.VISIBLE);tick();
    }
    private void tick(){
        if(!running||!screenOn)return;
        if(!Settings.canDrawOverlays(this)){stopSelf();return;}
        int ticket=generation;
        MonitorAccess.sample(this,result->{
            if(!running||!screenOn||ticket!=generation||view==null)return;
            String[] v=result.split("\\|",-1);
            String cpu=v.length==2?v[0]:"—",load=v.length==2?v[1]:"—";
            Intent battery=registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            int t=battery==null?Integer.MIN_VALUE:battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,Integer.MIN_VALUE);
            String bat=t==Integer.MIN_VALUE?"—":String.format(java.util.Locale.ROOT,"%.1f",t/10.0);
            view.setText("CPU  "+cpu+" °C\nАКБ  "+bat+" °C\nCPU  "+load+" %");
            main.postDelayed(this::tick,2000);
        });
    }
    @Override public void onConfigurationChanged(Configuration c){
        super.onConfigurationChanged(c);
        if(view!=null&&wm!=null&&params!=null){
            params.x=dp(5);params.y=dp(5);
            try{wm.updateViewLayout(view,params);}catch(RuntimeException ignored){}
        }
    }
    private void releaseWindow(){
        running=false;pauseSampling();
        if(registered){unregisterReceiver(screen);registered=false;}
        if(view!=null&&wm!=null){try{wm.removeViewImmediate(view);}catch(RuntimeException ignored){}view=null;}
    }
    @Override public void onDestroy(){
        releaseWindow();
        if(instance==this)instance=null;
        if(serviceToken==requestToken){active=false;starting=false;clearWatchdog();}
        stopForeground(STOP_FOREGROUND_REMOVE);notifyTile(this);super.onDestroy();
    }
}
