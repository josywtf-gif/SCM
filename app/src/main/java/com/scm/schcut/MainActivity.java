package com.scm.schcut;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.LayerDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.Display;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.*;
import androidx.core.content.FileProvider;
import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import rikka.shizuku.Shizuku;

public final class MainActivity extends Activity {
    private static final int SHIZUKU_REQUEST=301;
    private static final String APP_PREFS="scm";
    private SharedPreferences prefs;
    private boolean dark, updateBusy, promptInFlight, shizukuAsked, installAsked, permissionDialog, externalPermission, resumed, tileChanging;
    private int page, percent=-1;
    private enum UpdatePhase { IDLE, CHECKING, AVAILABLE, DOWNLOADING, READY }
    private UpdatePhase updatePhase=UpdatePhase.IDLE;
    private Updater.Release release;
    private File downloaded;
    private LinearLayout root, header, body;
    private WaveBackground waves;
    private TextView updateText, liveRateText;
    private boolean watchingRate;
    private RateTest rateTest;
    private TextView headingSubtitle;
    private final DisplayManager.DisplayListener liveRateListener=new DisplayManager.DisplayListener(){
        @Override public void onDisplayAdded(int id){}
        @Override public void onDisplayRemoved(int id){}
        @Override public void onDisplayChanged(int id){if(id==Display.DEFAULT_DISPLAY)refreshLiveRate();}
    };
    private FrameLayout updateCapsule;
    private ProgressBar progress;
    private final ExecutorService updates=Executors.newSingleThreadExecutor();
    private final Shizuku.OnRequestPermissionResultListener permissionListener=(request,result)->{
        if(request!=SHIZUKU_REQUEST) return;
        promptInFlight=false;
        if(!isFinishing() && !isDestroyed()) {
            render();
            if(result!=PackageManager.PERMISSION_GRANTED) toast("Доступ Shizuku не предоставлен");
            if(RateController.ready()) syncTile();
            maybePromptPermissions();
        }
    };
    private final Shizuku.OnBinderReceivedListener binderReceived=()->{
        if(isFinishing()||isDestroyed()) return;
        render();
        if(resumed) { if(!RateController.ready()) shizukuAsked=false; maybePromptPermissions(); syncTile(); }
    };
    private final Shizuku.OnBinderDeadListener binderDead=()->{
        promptInFlight=false;
        if(!isFinishing()&&!isDestroyed()) render();
    };
    @Override public void onCreate(Bundle b) {
        prefs=getSharedPreferences(APP_PREFS,MODE_PRIVATE);
        dark=prefs.getBoolean("dark",false);
        if(dark) setTheme(R.style.AppThemeDark);
        super.onCreate(b);
        configureWindow();
        if(b!=null) page=Math.min(2,b.getInt("page",0));
        render();
        Shizuku.addRequestPermissionResultListener(permissionListener);
        Shizuku.addBinderDeadListener(binderDead);
        Shizuku.addBinderReceivedListenerSticky(binderReceived);
    }
    @Override protected void onResume() {
        super.onResume();
        resumed=true;
        if(waves!=null) waves.setRunning(true);
        externalPermission=false;
        if(root!=null) render();
        root.post(()->{ if(resumed) { maybePromptPermissions(); syncTile(); } });
    }
    @Override protected void onPause() { resumed=false; cancelRateTest(); stopLiveRate(); if(waves!=null) waves.setRunning(false); super.onPause(); }
    @Override protected void onStop() {
        if(!externalPermission && !promptInFlight && !permissionDialog) {
            shizukuAsked=false; installAsked=false;
        }
        super.onStop();
    }
    @Override public void onBackPressed() {
        if(page==2){page=1;render();}else super.onBackPressed();
    }
    @Override protected void onSaveInstanceState(Bundle out) { out.putInt("page",page); super.onSaveInstanceState(out); }
    @Override protected void onDestroy() {
        cancelRateTest();
        stopLiveRate();
        Shizuku.removeRequestPermissionResultListener(permissionListener);
        Shizuku.removeBinderReceivedListener(binderReceived);
        Shizuku.removeBinderDeadListener(binderDead);
        updates.shutdown();
        super.onDestroy();
    }
    private int dp(float d){return (int)(d*getResources().getDisplayMetrics().density+.5f);}
    private int color(String s){return Color.parseColor(s);}
    private int bg(){return color(dark?"#17141D":"#FAF8FC");}
    private int surface(){return color(dark?"#773B3048":"#80FFFFFF");}
    private int fg(){return color(dark?"#F8F1FA":"#241D2C");}
    private int muted(){return color(dark?"#C4B9CA":"#51485D");}
    private int accent(){return color(dark?"#F5AAD0":"#73305D");}
    private int selectedText(){return color(dark?"#FFFFFF":"#311E40");}
    private GradientDrawable rounded(int fill,float radius){
        GradientDrawable d=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{fill,fill});
        d.setCornerRadius(dp(radius));
        if(Color.alpha(fill)>0&&Color.alpha(fill)<255)d.setStroke(dp(1),color(dark?"#38E7C7FF":"#72FFFFFF"));return d;
    }
    private GradientDrawable gradient(String a,String b,int radius){
        GradientDrawable d=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{color(a),color(b)});
        d.setCornerRadius(dp(radius));
        if(radius>0)d.setStroke(dp(1),color(dark?"#35E9CDFF":"#88FFFFFF"));return d;
    }
    private GradientDrawable glass(boolean selected,int radius){
        if(selected)return gradient(dark?"#A9C45A9B":"#D9E5A8D0",dark?"#A77B54C0":"#D9C2A9EB",radius);
        return gradient(dark?"#745E4C6B":"#A6FFFFFF",dark?"#55372E43":"#78E6DDF1",radius);
    }
    private LinearLayout vertical(){LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.VERTICAL);return v;}
    private LinearLayout horizontal(){LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.HORIZONTAL);v.setGravity(Gravity.CENTER_VERTICAL);return v;}
    private TextView text(String value,int sp,int c,boolean bold){
        TextView t=new TextView(this);t.setText(value);t.setTextSize(sp);t.setTextColor(c);
        t.setFontFeatureSettings("kern");
        if(bold)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        return t;
    }
    private void pad(View v,int p){v.setPadding(dp(p),dp(p),dp(p),dp(p));}
    private void gap(LinearLayout parent,int h){View v=new View(this);parent.addView(v,new LinearLayout.LayoutParams(1,dp(h)));}
    private LinearLayout card(LinearLayout parent){
        LinearLayout c=vertical();c.setBackground(glass(false,27));pad(c,19);
        parent.addView(c,new LinearLayout.LayoutParams(-1,-2));gap(parent,14);return c;
    }
    private TextView button(String title,boolean primary,Runnable action){
        TextView b=text(title,15,primary?selectedText():fg(),true);
        b.setGravity(Gravity.CENTER);b.setMinHeight(dp(50));pad(b,12);
        b.setBackground(glass(primary,25));
        b.setClickable(true);b.setFocusable(true);b.setOnClickListener(v->action.run());return b;
    }
    private void addButton(LinearLayout parent,String title,boolean primary,Runnable action){
        gap(parent,12);parent.addView(button(title,primary,action),new LinearLayout.LayoutParams(-1,-2));
    }
    private void heading(LinearLayout parent,String title,String subtitle){
        header.addView(text(title,31,fg(),true));gap(header,5);
        headingSubtitle=text(subtitle,15,muted(),false);header.addView(headingSubtitle);gap(header,22);
    }
    private void configureWindow(){
        if(Build.VERSION.SDK_INT>=30){
            getWindow().setDecorFitsSystemWindows(false);
        }else{
            int flags=View.SYSTEM_UI_FLAG_LAYOUT_STABLE|View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
            if(!dark)flags|=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            getWindow().getDecorView().setSystemUiVisibility(flags);
        }
    }
    private void applySafeInsets(View v,WindowInsets insets){
        if(Build.VERSION.SDK_INT>=30){
            android.graphics.Insets safe=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(safe.left,safe.top,safe.right,safe.bottom);
        }else{
            v.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),
                insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());
        }
    }
    private void render(){
        if(isFinishing()||isDestroyed()) return;
        if(page!=2)cancelRateTest();
        if(root!=null) root.setBackground(null);
        root=vertical();if(waves==null) waves=new WaveBackground(dark,getResources().getDisplayMetrics().density);
        root.setBackground(waves);waves.setRunning(resumed);
        getWindow().setStatusBarColor(Color.TRANSPARENT);getWindow().setNavigationBarColor(Color.TRANSPARENT);
        if(Build.VERSION.SDK_INT>=29){getWindow().setStatusBarContrastEnforced(false);getWindow().setNavigationBarContrastEnforced(false);}

        root.setClipToPadding(true);
        root.setClipChildren(true);
        root.setOnApplyWindowInsetsListener((v,insets)->{
            applySafeInsets(v,insets);
            return insets;
        });
        // A fixed translucent title overlays the scroll viewport instead of clipping it.
        // System bar insets remain on root, independently of the elastic scroll.
        header=vertical();
        header.setPadding(dp(20),dp(23),dp(20),0);
        header.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            dark?new int[]{0xB3181420,0x96181420,0x00181420}:new int[]{0xCCFAF8FC,0xAAFAF8FC,0x00FAF8FC}));
        final LinearLayout overlayHeader=header;
        final ScrollView scroll=new ElasticScrollView(this);
        scroll.setClipToPadding(false);scroll.setClipChildren(true);
        body=vertical();body.setPadding(dp(20),0,dp(20),dp(20));scroll.addView(body);
        FrameLayout stage=new FrameLayout(this){
            @Override protected void onMeasure(int widthSpec,int heightSpec){
                // Reserve the title's actual measured height before laying out scrolling content,
                // including larger accessibility font sizes; allow drawing into this padding.
                overlayHeader.measure(View.MeasureSpec.makeMeasureSpec(View.MeasureSpec.getSize(widthSpec),View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
                int top=overlayHeader.getMeasuredHeight();
                if(scroll.getPaddingTop()!=top)scroll.setPadding(0,top,0,0);
                super.onMeasure(widthSpec,heightSpec);
            }
        };
        stage.setClipChildren(true);
        stage.addView(scroll,new FrameLayout.LayoutParams(-1,-1));
        stage.addView(overlayHeader,new FrameLayout.LayoutParams(-1,-2,Gravity.TOP));
        root.addView(stage,new LinearLayout.LayoutParams(-1,0,1));
        stopLiveRate();liveRateText=null;
        updateText=null;updateCapsule=null;progress=null;
        if(page==0) home();else if(page==1) {settings(); settingsFooter();}else about();
        LinearLayout nav=horizontal();
        String[] names={"⌂  Главная","⚙  Настройки"};
        for(int i=0;i<2;i++){
            final int next=i;TextView b=text(names[i],14,(page==0?0:1)==i?selectedText():muted(),true);b.setGravity(Gravity.CENTER);
            b.setBackground(glass((page==0?0:1)==i,25));
            b.setMinHeight(dp(49));b.setFocusable(true);b.setOnClickListener(v->{page=next;render();});
            if(i>0) nav.addView(new View(this),new LinearLayout.LayoutParams(dp(12),1));
            nav.addView(b,new LinearLayout.LayoutParams(0,-2,1));
        }
        LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(-1,-2);np.setMargins(dp(20),0,dp(20),dp(12));root.addView(nav,np);
        setContentView(root);
        final LinearLayout attachedRoot=root;
        attachedRoot.post(()->{
            if(isDestroyed()||isFinishing()||root!=attachedRoot||!attachedRoot.isAttachedToWindow())return;
            WindowInsets initial=attachedRoot.getRootWindowInsets();
            if(initial!=null)applySafeInsets(attachedRoot,initial);
            if(Build.VERSION.SDK_INT>=30){
                WindowInsetsController controller=attachedRoot.getWindowInsetsController();
                if(controller!=null){
                    int mask=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    controller.setSystemBarsAppearance(dark?0:mask,mask);
                }
            }
            attachedRoot.requestApplyInsets();
        });
    }
    private void home(){
        heading(body,"SCM","Быстрые ярлыки");
        boolean active=RateController.tilePresent(this);
        LinearLayout c=card(body);
        c.setBackground(gradient(dark?"#8D62405B":"#B6FCE2ED",dark?"#77503F70":"#A6ECE4FF",27));
        LinearLayout row=horizontal();
        ImageView icon=new ImageView(this);icon.setImageResource(R.drawable.ic_rate);
        icon.setBackground(gradient(dark?"#C9C96C9D":"#E99F477F",dark?"#C99C77C9":"#E97750AF",19));pad(icon,12);
        row.addView(icon,new LinearLayout.LayoutParams(dp(54),dp(54)));
        LinearLayout labels=vertical();labels.setPadding(dp(13),0,dp(8),0);
        labels.addView(text("Частота экрана",19,fg(),true));gap(labels,5);
        labels.addView(text(tileChanging?"Подождите…":active?"В шторке • 60 Гц / Авто":"60 Гц / Авто",14,muted(),false));
        row.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
        Switch sw=new Switch(this);sw.setChecked(active);sw.setEnabled(!tileChanging);
        sw.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
        sw.setTrackTintList(ColorStateList.valueOf(active?color(dark?"#B45B95":"#874077"):color(dark?"#A49AAA":"#746B80")));
        sw.setContentDescription("Ярлык частоты экрана в шторке");
        sw.setOnClickListener(v->{
            boolean desired=sw.isChecked();
            sw.setChecked(RateController.tilePresent(this));
            if(!RateController.ready()){requestShizuku();return;}
            tileChanging=true;render();
            RateController.setTile(this,desired,msg->{tileChanging=false;if(!isDestroyed()){toast(msg);render();}});
        });
        row.addView(sw);c.addView(row);
    }
    private void syncTile(){
        if(!RateController.ready()||RateController.busy()||isDestroyed())return;
        RateController.syncTile(this,msg->{if(!isDestroyed()){if(!msg.isEmpty())toast(msg);if(page==0)render();}});
    }
    private void settings(){
        heading(body,"Настройки","Внешний вид и приложение");
        LinearLayout theme=card(body);theme.addView(text("Тема",19,fg(),true));gap(theme,12);
        LinearLayout options=horizontal();
        TextView light=button("☀  Светлая",!dark,()->changeTheme(false));
        TextView night=button("☾  Тёмная",dark,()->changeTheme(true));
        options.addView(light,new LinearLayout.LayoutParams(0,-2,1));
        View spacer=new View(this);options.addView(spacer,new LinearLayout.LayoutParams(dp(8),1));
        options.addView(night,new LinearLayout.LayoutParams(0,-2,1));theme.addView(options);
    }
    private void settingsFooter(){
        LinearLayout foot=vertical();
        foot.addView(button("О программе   •   "+BuildConfig.VERSION_NAME+"   ›",false,()->{page=2;render();}),new LinearLayout.LayoutParams(-1,-2));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(dp(20),dp(6),dp(20),dp(12));root.addView(foot,lp);
    }
    private void addUpdateCapsule(LinearLayout parent){
        gap(parent,12);
        updateCapsule=new FrameLayout(this);
        updateCapsule.setBackground(glass(true,25));
        updateCapsule.setClipToOutline(true);
        updateCapsule.setClickable(true);updateCapsule.setFocusable(true);
        // Full-width progress is drawn inside the same fixed-size capsule.
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        GradientDrawable fill=gradient(dark?"#D6BD519B":"#DBBE78B4",dark?"#D68F6BD1":"#D9A48BDB",25);
        ClipDrawable clip=new ClipDrawable(fill,Gravity.LEFT,ClipDrawable.HORIZONTAL);
        LayerDrawable layers=new LayerDrawable(new android.graphics.drawable.Drawable[]{
            new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT),clip});
        layers.setId(0,android.R.id.background);layers.setId(1,android.R.id.progress);
        progress.setProgressDrawable(layers);
        progress.setIndeterminateTintList(ColorStateList.valueOf(accent()));
        progress.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        progress.setVisibility(View.INVISIBLE);
        updateCapsule.addView(progress,new FrameLayout.LayoutParams(-1,-1));
        updateText=text("Обновления",15,selectedText(),true);
        updateText.setGravity(Gravity.CENTER);
        updateText.setSingleLine(true);
        updateText.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        updateCapsule.addView(updateText,new FrameLayout.LayoutParams(-1,-1));
        updateCapsule.setOnClickListener(v->{
            switch(updatePhase){
                case IDLE:check();break;
                case AVAILABLE:download();break;
                case READY:install();break;
                default:break;
            }
        });
        parent.addView(updateCapsule,new LinearLayout.LayoutParams(-1,dp(50)));
        refreshUpdateCapsule();
    }
    private void refreshUpdateCapsule(){
        if(updateCapsule==null||updateText==null||progress==null)return;
        String label;
        switch(updatePhase){
            case CHECKING:label="Проверка";break;
            case AVAILABLE:label=release==null?"Скачать":"Скачать "+release.name.replaceFirst("^v(?=[0-9])","");break;
            case DOWNLOADING:label=percent>=100?"Проверка APK":percent<0?"Загрузка…":"Загрузка  "+percent+"%";break;
            case READY:label="Установить";break;
            default:label="Обновления";break;
        }
        boolean loading=updatePhase==UpdatePhase.DOWNLOADING;
        progress.setVisibility(loading?View.VISIBLE:View.INVISIBLE);
        if(loading){
            progress.setIndeterminate(percent<0);
            if(percent>=0)progress.setProgress(Math.min(100,percent));
        }else{progress.setIndeterminate(false);progress.setProgress(0);}
        updateText.setText(label);
        updateCapsule.setContentDescription(label);
        updateCapsule.setEnabled(updatePhase!=UpdatePhase.CHECKING&&!loading);
    }
    private void about(){
        heading(body,"О программе","Информация о SCM");
        LinearLayout c=card(body);c.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView image=new ImageView(this);image.setImageResource(R.drawable.ic_scm);
        c.addView(image,new LinearLayout.LayoutParams(dp(108),dp(108)));
        gap(c,10);c.addView(text("SCM",32,fg(),true));gap(c,7);
        TextView version=text("Версия "+BuildConfig.VERSION_NAME,15,accent(),true);pad(version,12);version.setBackground(glass(false,20));c.addView(version);
        gap(c,20);c.addView(text("Создатель: josywtf",17,fg(),true));gap(c,8);
        c.addView(text("Ярлыки быстрых настроек Android",14,muted(),false));
        gap(c,12);liveRateText=text("",14,fg(),true);liveRateText.setMinHeight(dp(24));c.addView(liveRateText);
        startLiveRate();
        String diagnostic=RateController.lastDiagnostic(this);
        if(!diagnostic.isEmpty()){gap(c,12);TextView info=text(diagnostic,12,muted(),false);info.setTextIsSelectable(true);c.addView(info);}
        addUpdateCapsule(c);
        addButton(c,"Диагностика герцовки",false,this::showRateDiagnostic);
        addButton(c,"GitHub",false,()->startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/"+Updater.REPO))));
        addButton(c,"Назад",false,()->{page=1;render();});
    }
    private void startLiveRate(){
        refreshLiveRate();
        if(resumed&&!watchingRate){
            getSystemService(DisplayManager.class).registerDisplayListener(liveRateListener,new Handler(Looper.getMainLooper()));
            watchingRate=true;
        }
    }
    private void stopLiveRate(){
        if(watchingRate){
            watchingRate=false;
            getSystemService(DisplayManager.class).unregisterDisplayListener(liveRateListener);
        }
    }
    private void refreshLiveRate(){
        if(liveRateText==null||page!=2)return;
        Display d=getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        if(d==null){liveRateText.setText("Текущая частота: недоступна");return;}
        liveRateText.setText(String.format(java.util.Locale.ROOT,"Сейчас: %.0f Гц • режим %.0f Гц",d.getRefreshRate(),d.getMode().getRefreshRate()));
    }
    private void showRateDiagnostic(){
        if(rateTest!=null&&rateTest.isRunning()){toast("Тест уже выполняется");return;}
        SharedPreferences reports=getSharedPreferences("rate_compare",MODE_PRIVATE);
        String auto=reports.getString("auto",""),fixed=reports.getString("fixed","");
        String current=reports.getString("current","");
        String summary="Для проверки SCM оставьте действие плитки включённым, закройте шторку и выберите «Текущий режим». Снимки авто и 60 Гц нужны только для сравнения ручных системных настроек.";
        new AlertDialog.Builder(this).setTitle("Диагностика герцовки")
            .setItems(new String[]{"Текущий режим","Снимок авто"+(auto.isEmpty()?"":" ✓"),"Снимок 60 Гц"+(fixed.isEmpty()?"":" ✓"),"Тест 30 секунд","Копировать результат теста","Копировать диагностику"},(d,which)->{
                if(which==0)captureRate("current");
                else if(which==1)captureRate("auto");
                else if(which==2)captureRate("fixed");
                else if(which==3)offerRateTest();
                else if(which==4)copyRateTest();
                else{
                    String report="CURRENT:\n"+current+"\n\nLAST SCM:\n"+RateController.lastDiagnostic(this)+"\n\nAUTO:\n"+auto+"\n\n60 HZ:\n"+fixed;
                    getSystemService(android.content.ClipboardManager.class).setPrimaryClip(android.content.ClipData.newPlainText("SCM refresh diagnostic",report));
                    toast("Диагностика скопирована");
                }
            }).setNegativeButton("Закрыть",null).setNeutralButton("Инструкция",(d,w)->new AlertDialog.Builder(this).setMessage(summary).setPositiveButton("OK",null).show()).show();
    }
    private void offerRateTest(){
        if(RateController.busy()){toast("Дождитесь переключения герцовки");return;}
        if(!RateController.active(this)){toast("Сначала включите 60 Гц плиткой SCM");return;}
        new AlertDialog.Builder(this).setTitle("Тест 30 секунд")
            .setMessage("Оставайтесь на экране «О программе».\n\n0–8 с — не трогайте экран.\n8–16 с — касайтесь свободной области.\n16–24 с — прокручивайте карточку вверх и вниз.\n24–30 с — снова не трогайте экран.\n\nПодсказка и таймер будут видны в заголовке. Тест только считывает частоту, ничего не меняя.")
            .setPositiveButton("Начать",(d,w)->startRateTest()).setNegativeButton("Отмена",null).show();
    }
    private void startRateTest(){
        if(!resumed||page!=2||RateController.busy()||!RateController.active(this))return;
        if(rateTest!=null&&rateTest.isRunning())return;
        rateTest=new RateTest(this,new RateTest.Callback(){
            @Override public void progress(String label){
                if(page==2&&headingSubtitle!=null)headingSubtitle.setText(label);
            }
            @Override public void finished(String report,boolean complete){
                getSharedPreferences("rate_compare",MODE_PRIVATE).edit().putString("test30",report).apply();
                if(page==2&&headingSubtitle!=null)headingSubtitle.setText("Информация о SCM");
                if(complete&&resumed&&!isFinishing()&&!isDestroyed()&&page==2){
                    new AlertDialog.Builder(MainActivity.this).setTitle("Тест завершён")
                        .setMessage("Результат сохранён. Скопируйте его для анализа.")
                        .setPositiveButton("Копировать",(d,w)->copyRateTest()).setNegativeButton("Закрыть",null).show();
                }
            }
        });
        rateTest.start();
    }
    private void cancelRateTest(){if(rateTest!=null)rateTest.cancel();}
    private void copyRateTest(){
        String report=getSharedPreferences("rate_compare",MODE_PRIVATE).getString("test30","");
        if(report.isEmpty()){toast("Сначала выполните тест");return;}
        getSystemService(android.content.ClipboardManager.class).setPrimaryClip(android.content.ClipData.newPlainText("SCM rate test",report));
        toast("Результат теста скопирован");
    }
    @Override public boolean dispatchTouchEvent(android.view.MotionEvent event){
        if(rateTest!=null)rateTest.touch(event);
        return super.dispatchTouchEvent(event);
    }
    private void captureRate(String slot){
        if(!RateController.ready()){requestShizuku();return;}
        if(RateController.busy()){toast("Дождитесь завершения переключения");return;}
        if(!"current".equals(slot)&&RateController.active(this)){toast("Сначала выключите действие плитки SCM");return;}
        toast("Считывание параметров дисплея");
        RateController.capture(this,result->{
            if(isDestroyed()||isFinishing())return;
            if(!result.startsWith("SCM ")){toast(result);return;}
            getSharedPreferences("rate_compare",MODE_PRIVATE).edit().putString(slot,result).apply();
            refreshLiveRate();
            toast("Снимок сохранён");
            if("current".equals(slot))new AlertDialog.Builder(this).setTitle("Текущий режим").setMessage(result).setPositiveButton("Копировать",(d,w)->{
                String report="CURRENT:\n"+result+"\n\nLAST SCM:\n"+RateController.lastDiagnostic(this);
                getSystemService(android.content.ClipboardManager.class).setPrimaryClip(android.content.ClipData.newPlainText("SCM refresh diagnostic",report));toast("Диагностика скопирована");
            }).setNegativeButton("Закрыть",null).show();
        });
    }
    private void changeTheme(boolean value){
        if(updateBusy){toast("Сначала завершите загрузку");return;}
        if(dark==value)return;
        prefs.edit().putBoolean("dark",value).apply();recreate();
    }
    private void maybePromptPermissions(){
        if(!resumed||isFinishing()||isDestroyed()||permissionDialog||promptInFlight)return;
        if(!RateController.ready()&&!shizukuAsked){requestShizuku();return;}
        offerInstallPermission();
    }
    private void requestShizuku(){
        if(permissionDialog||promptInFlight)return;
        shizukuAsked=true;
        try{
            if(RateController.ready()){syncTile();offerInstallPermission();return;}
            if(Shizuku.pingBinder()&&!Shizuku.shouldShowRequestPermissionRationale()){
                promptInFlight=true;Shizuku.requestPermission(SHIZUKU_REQUEST);return;
            }
        }catch(Exception e){promptInFlight=false;}
        permissionDialog=true;
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Подключите Shizuku")
            .setMessage("Для управления ярлыками запустите Shizuku и предоставьте SCM доступ. Если доступ ранее отклонён, разрешите SCM в списке приложений Shizuku.")
            .setPositiveButton("Открыть Shizuku",(d,w)->openShizuku())
            .setNegativeButton("Позже",null).create();
        dialog.setOnDismissListener(d->{permissionDialog=false;if(!externalPermission)maybePromptPermissions();});
        dialog.show();
    }
    private void openShizuku(){
        Intent i=getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
        if(i==null)i=new Intent(Intent.ACTION_VIEW,Uri.parse("https://shizuku.rikka.app/download/"));
        try{externalPermission=true;startActivity(i);}catch(Exception e){externalPermission=false;toast("Установите Shizuku вручную");}
    }
    private void offerInstallPermission(){
        if(!resumed||permissionDialog||promptInFlight||externalPermission||installAsked||getPackageManager().canRequestPackageInstalls()||isFinishing()||isDestroyed())return;
        installAsked=true;permissionDialog=true;
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Обновления SCM").setMessage("Разрешите установку из SCM, чтобы обновлять приложение напрямую из GitHub.")
            .setPositiveButton("Разрешить",(d,w)->openInstallSettings()).setNegativeButton("Позже",null).create();
        dialog.setOnDismissListener(d->permissionDialog=false);dialog.show();
    }
    private void openInstallSettings(){
        try{externalPermission=true;startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName())));}
        catch(Exception e){externalPermission=false;toast("Откройте разрешение установки неизвестных приложений в настройках Android");}
    }
    private void check(){
        if(updateBusy||updatePhase!=UpdatePhase.IDLE)return;
        updateBusy=true;release=null;downloaded=null;percent=-1;
        updatePhase=UpdatePhase.CHECKING;refreshUpdateCapsule();
        updates.execute(()->{
            try{Updater.Release r=Updater.check();runOnUiThread(()->{
                if(isDestroyed()||isFinishing())return;
                release=r;updateBusy=false;
                updatePhase=r==null?UpdatePhase.IDLE:UpdatePhase.AVAILABLE;
                refreshUpdateCapsule();
                toast(r==null?"Обновлений нет":"Доступно обновление "+r.name);
            });}catch(Exception e){updateError(e,false);}
        });
    }
    private void download(){
        if(updateBusy||release==null||updatePhase!=UpdatePhase.AVAILABLE)return;
        Updater.Release selected=release;updateBusy=true;percent=0;
        updatePhase=UpdatePhase.DOWNLOADING;refreshUpdateCapsule();
        updates.execute(()->{
            try{
                File f=Updater.download(getApplicationContext(),selected,(p,s)->runOnUiThread(()->{
                    if(isDestroyed()||isFinishing())return;
                    percent=p;refreshUpdateCapsule();
                }));
                runOnUiThread(()->{
                    if(isDestroyed()||isFinishing())return;
                    downloaded=f;percent=100;updateBusy=false;
                    updatePhase=UpdatePhase.READY;refreshUpdateCapsule();
                });
            }catch(Exception e){updateError(e,true);}
        });
    }
    private void updateError(Exception e,boolean wasDownload){
        runOnUiThread(()->{
            if(isDestroyed()||isFinishing())return;
            updateBusy=false;percent=-1;downloaded=null;
            updatePhase=wasDownload&&release!=null?UpdatePhase.AVAILABLE:UpdatePhase.IDLE;
            refreshUpdateCapsule();
            toast("Ошибка: "+(e.getMessage()==null?"не удалось выполнить операцию":e.getMessage()));
        });
    }
    private void install(){
        if(downloaded==null||release==null||updatePhase!=UpdatePhase.READY)return;
        if(!downloaded.isFile()){downloaded=null;updatePhase=UpdatePhase.AVAILABLE;refreshUpdateCapsule();toast("Файл удалён. Скачайте обновление повторно");return;}
        if(!getPackageManager().canRequestPackageInstalls()){openInstallSettings();return;}
        try{
            Updater.verify(this,downloaded,release.code);
            Uri uri=FileProvider.getUriForFile(this,getPackageName()+".updates",downloaded);
            Intent i=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(i);
        }catch(Exception e){toast("Не удалось установить: "+e.getMessage());}
    }
    private void toast(String msg){Toast.makeText(this,msg,Toast.LENGTH_SHORT).show();}
}
