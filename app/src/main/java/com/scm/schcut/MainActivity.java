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
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.graphics.Insets;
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
    private String updateStatus="Проверьте наличие новой версии";
    private Updater.Release release;
    private File downloaded;
    private LinearLayout root, header, body;
    private WaveBackground waves;
    private TextView updateText, statusText;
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
        WindowCompat.setDecorFitsSystemWindows(getWindow(),false);
        if(b!=null) page=b.getInt("page",0);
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
    @Override protected void onPause() { resumed=false; if(waves!=null) waves.setRunning(false); super.onPause(); }
    @Override protected void onStop() {
        if(!externalPermission && !promptInFlight && !permissionDialog) {
            shizukuAsked=false; installAsked=false;
        }
        super.onStop();
    }
    @Override public void onBackPressed() {
        if(page>=2){page=page==3?2:1;render();}else super.onBackPressed();
    }
    @Override protected void onSaveInstanceState(Bundle out) { out.putInt("page",page); super.onSaveInstanceState(out); }
    @Override protected void onDestroy() {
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
        header.addView(text(title,31,fg(),true));gap(header,5);header.addView(text(subtitle,15,muted(),false));gap(header,22);
    }
    private void render(){
        if(isFinishing()||isDestroyed()) return;
        if(root!=null) root.setBackground(null);
        root=vertical();if(waves==null) waves=new WaveBackground(dark,getResources().getDisplayMetrics().density);
        root.setBackground(waves);waves.setRunning(resumed);
        getWindow().setStatusBarColor(Color.TRANSPARENT);getWindow().setNavigationBarColor(Color.TRANSPARENT);
        if(Build.VERSION.SDK_INT>=29){getWindow().setStatusBarContrastEnforced(false);getWindow().setNavigationBarContrastEnforced(false);}
        WindowCompat.getInsetsController(getWindow(),root).setAppearanceLightStatusBars(!dark);
        WindowCompat.getInsetsController(getWindow(),root).setAppearanceLightNavigationBars(!dark);
        root.setClipToPadding(true);
        root.setClipChildren(true);
        ViewCompat.setOnApplyWindowInsetsListener(root,(v,insets)->{
            Insets safe=insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            v.setPadding(safe.left,safe.top,safe.right,safe.bottom);
            return insets;
        });
        // Keep the title outside elastic content and inside the system safe area.
        header=vertical();
        header.setPadding(dp(20),dp(23),dp(20),0);
        root.addView(header,new LinearLayout.LayoutParams(-1,-2));
        ScrollView scroll=new ElasticScrollView(this);
        scroll.setClipToPadding(true);scroll.setClipChildren(true);
        body=vertical();body.setPadding(dp(20),0,dp(20),dp(20));scroll.addView(body);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        updateText=null;progress=null;statusText=null;
        if(page==0) home();else if(page==1) {settings(); settingsFooter();}else if(page==2) about();else updatesPage();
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
        WindowInsetsCompat initial=ViewCompat.getRootWindowInsets(root);
        if(initial!=null){Insets safe=initial.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());root.setPadding(safe.left,safe.top,safe.right,safe.bottom);}
        ViewCompat.requestApplyInsets(root);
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
    private void updatesPage(){
        heading(body,"Обновления","GitHub • SCM");
        LinearLayout up=card(body);
        up.addView(text("Обновления",19,fg(),true));gap(up,7);
        up.addView(text("Установлена версия "+BuildConfig.VERSION_NAME,14,muted(),false));gap(up,12);
        updateText=text(updateStatus,14,fg(),false);up.addView(updateText);gap(up,10);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);progress.setProgressTintList(ColorStateList.valueOf(accent()));
        if(!dark)progress.setProgressBackgroundTintList(ColorStateList.valueOf(color("#B8AEC5")));
        progress.setIndeterminate(percent<0);if(percent>=0)progress.setProgress(percent);
        progress.setVisibility(updateBusy||downloaded!=null?View.VISIBLE:View.GONE);
        up.addView(progress,new LinearLayout.LayoutParams(-1,dp(9)));
        if(release!=null&&!release.notes.isEmpty()){
            gap(up,10);TextView notes=text(release.notes,13,muted(),false);notes.setMaxLines(6);up.addView(notes);
        }
        if(!updateBusy){
            if(downloaded!=null&&downloaded.isFile()) addButton(up,"Установить обновление",true,this::install);
            else if(release!=null) addButton(up,"Скачать "+release.name,true,this::download);
            addButton(up,"Проверить обновления",false,this::check);
        }
        addButton(body,"Назад",false,()->{page=2;render();});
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
        String diagnostic=RateController.lastDiagnostic(this);
        if(!diagnostic.isEmpty()){gap(c,12);TextView info=text(diagnostic,12,muted(),false);info.setTextIsSelectable(true);c.addView(info);}
        addButton(c,"Обновления",true,()->{page=3;render();});
        addButton(c,"GitHub",false,()->startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/"+Updater.REPO))));
        addButton(c,"Назад",false,()->{page=1;render();});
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
        if(updateBusy)return;updateBusy=true;release=null;downloaded=null;percent=-1;updateStatus="Проверка GitHub…";render();
        updates.execute(()->{
            try{Updater.Release r=Updater.check();runOnUiThread(()->{
                if(isDestroyed())return;release=r;updateBusy=false;
                updateStatus=r==null?"Новых доступных релизов нет":"Доступно обновление "+r.name;render();
            });}catch(Exception e){updateError(e);}
        });
    }
    private void download(){
        if(updateBusy||release==null)return;Updater.Release selected=release;updateBusy=true;percent=0;updateStatus="Начало загрузки…";render();
        updates.execute(()->{
            try{
                File f=Updater.download(getApplicationContext(),selected,(p,s)->runOnUiThread(()->{
                    if(isDestroyed())return;percent=p;updateStatus=s+(p>=0?"  •  "+p+"%":"");
                    if(updateText!=null)updateText.setText(updateStatus);
                    if(progress!=null){progress.setIndeterminate(p<0);if(p>=0)progress.setProgress(p);}
                }));
                runOnUiThread(()->{if(isDestroyed())return;downloaded=f;percent=100;updateBusy=false;updateStatus="APK загружен и проверен • 100%";render();});
            }catch(Exception e){updateError(e);}
        });
    }
    private void updateError(Exception e){
        runOnUiThread(()->{if(isDestroyed())return;updateBusy=false;percent=-1;updateStatus="Ошибка: "+(e.getMessage()==null?"не удалось выполнить операцию":e.getMessage());render();});
    }
    private void install(){
        if(downloaded==null||release==null)return;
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
