package com.scm.schcut;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Display;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** Foreground-only, read-only 30-second display mode test. All callbacks run on main. */
final class RateTest implements DisplayManager.DisplayListener {
    interface Callback {
        void progress(String text);
        void finished(String report, boolean complete);
    }
    private static final long DURATION=30000, INTERVAL=100;
    private static final String[] PHASE={"Простой","Касания","Прокрутка","Простой после"};
    private final Context context;
    private final DisplayManager manager;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Callback callback;
    private final int slop;
    private final StringBuilder transitions=new StringBuilder();
    private final java.util.List<Map<String,Integer>> samples=new java.util.ArrayList<>();
    private final int[] taps=new int[4], swipes=new int[4];
    private long started;
    private boolean running, touch, moved;
    private float downX,downY;
    private String previous="";
    private int changes, lastSecond=-1;
    private final Runnable tick=new Runnable(){
        @Override public void run(){
            if(!running)return;
            long elapsed=elapsed();
            if(elapsed>=DURATION){finish(true);return;}
            String mode=observe(elapsed);
            Map<String,Integer> counts=samples.get(phase(elapsed));
            counts.put(mode,counts.getOrDefault(mode,0)+1);
            int second=(int)(elapsed/1000);
            if(second!=lastSecond){
                lastSecond=second;
                callback.progress((30-second)+" с • "+PHASE[phase(elapsed)]);
            }
            handler.postDelayed(this,INTERVAL);
        }
    };
    RateTest(Context c,Callback cb){
        context=c.getApplicationContext();
        manager=context.getSystemService(DisplayManager.class);
        callback=cb;slop=ViewConfiguration.get(c).getScaledTouchSlop();
        for(int i=0;i<4;i++)samples.add(new TreeMap<>());
    }
    boolean isRunning(){return running;}
    private long elapsed(){return SystemClock.elapsedRealtime()-started;}
    private int phase(long ms){return ms<8000?0:ms<16000?1:ms<24000?2:3;}
    void start(){
        if(running)return;
        started=SystemClock.elapsedRealtime();running=true;
        manager.registerDisplayListener(this,handler);
        tick.run();
    }
    private String observe(long ms){
        Display d=manager.getDisplay(Display.DEFAULT_DISPLAY);
        String mode=d==null?"недоступно":String.format(Locale.ROOT,"%.0f/%.0f",d.getMode().getRefreshRate(),d.getRefreshRate());
        if(!mode.equals(previous)){
            if(changes<180)transitions.append(String.format(Locale.ROOT,"%.2f с • %s • %s%n",ms/1000.0,PHASE[phase(ms)],mode));
            changes++;previous=mode;
        }
        return mode;
    }
    @Override public void onDisplayAdded(int id){}
    @Override public void onDisplayRemoved(int id){if(running&&id==Display.DEFAULT_DISPLAY)observe(elapsed());}
    @Override public void onDisplayChanged(int id){if(running&&id==Display.DEFAULT_DISPLAY)observe(elapsed());}
    void touch(MotionEvent e){
        if(!running)return;
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                touch=true;moved=false;downX=e.getX();downY=e.getY();break;
            case MotionEvent.ACTION_MOVE:
                if(touch&&(Math.abs(e.getX()-downX)>slop||Math.abs(e.getY()-downY)>slop))moved=true;
                break;
            case MotionEvent.ACTION_UP:
                if(touch){
                    int i=phase(elapsed());
                    if(moved)swipes[i]++;else taps[i]++;
                }
                touch=false;break;
            case MotionEvent.ACTION_CANCEL:touch=false;break;
        }
    }
    void cancel(){if(running)finish(false);}
    private void finish(boolean complete){
        if(!running)return;
        long ms=Math.min(DURATION,elapsed());
        observe(ms);running=false;
        handler.removeCallbacks(tick);manager.unregisterDisplayListener(this);
        StringBuilder report=new StringBuilder("SCM ").append(BuildConfig.VERSION_NAME)
            .append(" • ").append(android.os.Build.MANUFACTURER).append(' ').append(android.os.Build.MODEL)
            .append(" • SDK ").append(android.os.Build.VERSION.SDK_INT)
            .append("\nRATE TEST • ").append(complete?"COMPLETE":"INTERRUPTED")
            .append(String.format(Locale.ROOT," • %.1f с%n",ms/1000.0))
            .append("Режим дисплея / логическая частота (Гц). Выборки ~100 мс + события DisplayManager.\n")
            .append("SCM saved: ").append(RateController.active(context))
            .append("; confirmed: ").append(RateController.confirmed(context)).append('\n');
        for(int i=0;i<4;i++){
            report.append('\n').append(PHASE[i]).append(": касания=").append(taps[i])
                .append(", жесты=").append(swipes[i]).append('\n');
            Map<String,Integer> counts=samples.get(i);
            int total=0;for(int n:counts.values())total+=n;
            for(Map.Entry<String,Integer> item:counts.entrySet())
                report.append(item.getKey()).append(" Гц: ").append(item.getValue()).append('/').append(total).append(" выборок\n");
        }
        report.append("\nПереходы (включая начальное состояние): ").append(changes).append('\n').append(transitions);
        if(changes>180)report.append("Остальные переходы не записаны.\n");
        report.append("\nLAST SCM:\n").append(RateController.lastDiagnostic(context));
        callback.finished(report.toString(),complete);
    }
}
