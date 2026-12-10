package com.scm.schcut;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.StatusBarManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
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
    private boolean dark, updateBusy, promptInFlight;
    private int page, percent=-1;
    private String updateStatus="Проверьте наличие новой версии";
    private Updater.Release release;
    private File downloaded;
    private LinearLayout root, body;
    private TextView updateText, statusText;
    private ProgressBar progress;
    private final ExecutorService updates=Executors.newSingleThreadExecutor();
    private final Shizuku.OnRequestPermissionResultListener permissionListener=(request,result)->{
        if(request!=SHIZUKU_REQUEST) return;
        promptInFlight=false;
        if(!isFinishing() && !isDestroyed()) {
            render();
            if(result!=PackageManager.PERMISSION_GRANTED) toast("Доступ Shizuku не предоставлен");
            offerInstallPermission();
        }
    };
    private final Shizuku.OnBinderReceivedListener binderReceived=()->{
        if(isFinishing()||isDestroyed()) return;
        render();
        maybeInitialShizuku();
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
        if(b!=null) page=b.getInt("page",0);
        render();
        Shizuku.addRequestPermissionResultListener(permissionListener);
        Shizuku.addBinderDeadListener(binderDead);
        Shizuku.addBinderReceivedListenerSticky(binderReceived);
        if(!prefs.getBoolean("welcome_seen",false)) {
            prefs.edit().putBoolean("welcome_seen",true).apply();
            root.post(()-> {
                if(isFinishing()||isDestroyed()) return;
                new AlertDialog.Builder(this).setTitle("Добро пожаловать в SCM")
                    .setMessage("Для переключения частоты экрана нужен запущенный Shizuku. Для обновлений из GitHub понадобится разрешение установки APK из SCM. Остальные разрешения не требуются.")
                    .setPositiveButton("Подключить",(d,w)->{
                        prefs.edit().putBoolean("initial_shizuku",true).apply();
                        requestShizuku();
                    })
                    .setNegativeButton("Позже",(d,w)->offerInstallPermission()).show();
            });
        }
    }
    @Override protected void onResume() {
        super.onResume();
        if(root!=null) render();
        maybeInitialShizuku();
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
    private int surface(){return color(dark?"#27232F":"#FFFFFF");}
    private int fg(){return color(dark?"#F8F1FA":"#26212D");}
    private int muted(){return color(dark?"#C4B9CA":"#756E80");}
    private int accent(){return color(dark?"#F5AAD0":"#A83D79");}
    private GradientDrawable rounded(int fill,float radius){
        GradientDrawable d=new GradientDrawable();d.setColor(fill);d.setCornerRadius(dp(radius));return d;
    }
    private GradientDrawable gradient(String a,String b,int radius){
        GradientDrawable d=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{color(a),color(b)});
        d.setCornerRadius(dp(radius));return d;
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
        LinearLayout c=vertical();c.setBackground(rounded(surface(),27));pad(c,19);
        if(!dark)c.setElevation(dp(2));
        parent.addView(c,new LinearLayout.LayoutParams(-1,-2));gap(parent,14);return c;
    }
    private TextView button(String title,boolean primary,Runnable action){
        TextView b=text(title,15,primary?color("#FFFFFF"):accent(),true);
        b.setGravity(Gravity.CENTER);b.setMinHeight(dp(50));pad(b,12);
        b.setBackground(primary?gradient("#AE508A","#8466C6",22):rounded(color(dark?"#413249":"#F9EAF4"),22));
        b.setClickable(true);b.setFocusable(true);b.setOnClickListener(v->action.run());return b;
    }
    private void addButton(LinearLayout parent,String title,boolean primary,Runnable action){
        gap(parent,12);parent.addView(button(title,primary,action),new LinearLayout.LayoutParams(-1,-2));
    }
    private void heading(LinearLayout parent,String title,String subtitle){
        parent.addView(text(title,31,fg(),true));gap(parent,5);parent.addView(text(subtitle,15,muted(),false));gap(parent,22);
    }
    private void render(){
        if(isFinishing()||isDestroyed()) return;
        root=vertical();root.setBackgroundColor(bg());
        getWindow().setStatusBarColor(bg());getWindow().setNavigationBarColor(bg());
        getWindow().getDecorView().setSystemUiVisibility(dark?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        root.setOnApplyWindowInsetsListener((v,insets)->{
            if(Build.VERSION.SDK_INT>=30){
                android.graphics.Insets p=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                v.setPadding(p.left,p.top,p.right,p.bottom);
            } else v.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());
            return insets;
        });
        // Use an explicit inset-aware layout, including on Android 15+.
        getWindow().getDecorView().setSystemUiVisibility((dark?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR)
            |View.SYSTEM_UI_FLAG_LAYOUT_STABLE|View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setClipToPadding(false);
        body=vertical();body.setPadding(dp(20),dp(23),dp(20),dp(20));scroll.addView(body);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        updateText=null;progress=null;statusText=null;
        if(page==0) home();else if(page==1) settings();else about();
        LinearLayout nav=horizontal();nav.setBackground(rounded(surface(),28));pad(nav,6);
        String[] names={"⌂  Главная","⚙  Настройки"};
        for(int i=0;i<2;i++){
            final int next=i;TextView b=text(names[i],14,page==i?accent():muted(),true);b.setGravity(Gravity.CENTER);
            b.setBackground(rounded(page==i?color(dark?"#453047":"#F9E5F0"):surface(),24));
            b.setMinHeight(dp(49));b.setFocusable(true);b.setOnClickListener(v->{page=next;render();});
            nav.addView(b,new LinearLayout.LayoutParams(0,-2,1));
        }
        LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(-1,-2);np.setMargins(dp(20),0,dp(20),dp(12));root.addView(nav,np);
        setContentView(root);root.requestApplyInsets();
    }
    private void home(){
        heading(body,"SCM","Быстрые настройки");
        boolean active=RateController.active(this);
        LinearLayout c=card(body);
        c.setBackground(gradient(dark?"#513248":"#FCE2ED",dark?"#34304D":"#ECE4FF",27));
        LinearLayout row=horizontal();
        ImageView icon=new ImageView(this);icon.setImageResource(R.drawable.ic_rate);
        icon.setBackground(gradient("#C96C9D","#9C77C9",19));pad(icon,12);
        row.addView(icon,new LinearLayout.LayoutParams(dp(54),dp(54)));
        LinearLayout labels=vertical();labels.setPadding(dp(13),0,dp(8),0);
        labels.addView(text("Частота экрана",19,fg(),true));gap(labels,5);
        labels.addView(text(active?"60 Гц • восстановить":"Авто / исходная",14,muted(),false));
        row.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
        Switch sw=new Switch(this);sw.setChecked(active);sw.setEnabled(!RateController.busy());
        sw.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
        sw.setTrackTintList(ColorStateList.valueOf(active?color("#B45B95"):color("#A49AAA")));
        sw.setContentDescription("Переключить частоту экрана");
        sw.setOnClickListener(v->{
            if(!RateController.ready()){sw.setChecked(RateController.active(this));requestShizuku();return;}
            RateController.toggle(this,msg->{if(!isDestroyed()){toast(msg);render();}});render();
        });
        row.addView(sw);c.addView(row);gap(c,15);
        c.addView(text("Включено — запрос 60 Гц. Выключено — восстановление прежней частоты.",14,muted(),false));
        addButton(c,"Добавить в шторку",true,this::addTile);
        LinearLayout sh=card(body);
        sh.addView(text("Shizuku",18,fg(),true));gap(sh,5);
        sh.addView(text(RateController.ready()?"Подключён • доступ предоставлен":"Требуется подключение для системных действий",14,muted(),false));
        if(!RateController.ready())addButton(sh,"Подключить Shizuku",false,this::requestShizuku);
        LinearLayout note=card(body);
        note.addView(text("Ваши ярлыки",18,fg(),true));gap(note,6);
        note.addView(text("Новые действия появятся здесь в следующих версиях SCM.",14,muted(),false));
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
        LinearLayout up=card(body);
        up.addView(text("Обновления GitHub",19,fg(),true));gap(up,7);
        up.addView(text("Установлена версия "+BuildConfig.VERSION_NAME,14,muted(),false));gap(up,12);
        updateText=text(updateStatus,14,fg(),false);up.addView(updateText);gap(up,10);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);progress.setProgressTintList(ColorStateList.valueOf(accent()));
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
        LinearLayout access=card(body);access.addView(text("Разрешения",19,fg(),true));gap(access,7);
        access.addView(text(RateController.ready()?"Shizuku: предоставлено":"Shizuku: не подключён",14,muted(),false));
        addButton(access,"Подключение Shizuku",false,this::requestShizuku);
        access.addView(text(getPackageManager().canRequestPackageInstalls()?"Установка APK: разрешена":"Установка APK: не разрешена",14,muted(),false));
        addButton(access,"Установка обновлений",false,this::openInstallSettings);
        LinearLayout about=card(body);about.addView(text("О программе",19,fg(),true));
        addButton(about,"SCM • "+BuildConfig.VERSION_NAME+"   ›",false,()->{page=2;render();});
    }
    private void about(){
        heading(body,"О программе","Информация о SCM");
        LinearLayout c=card(body);c.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView image=new ImageView(this);image.setImageResource(R.drawable.ic_scm);
        c.addView(image,new LinearLayout.LayoutParams(dp(108),dp(108)));
        gap(c,10);c.addView(text("SCM",32,fg(),true));gap(c,7);
        TextView version=text("Версия "+BuildConfig.VERSION_NAME,15,accent(),true);pad(version,12);version.setBackground(rounded(color(dark?"#413249":"#F9EAF4"),20));c.addView(version);
        gap(c,20);c.addView(text("Создатель: josywtf",17,fg(),true));gap(c,8);
        c.addView(text("Ярлыки быстрых настроек Android",14,muted(),false));
        addButton(c,"GitHub",true,()->startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/"+Updater.REPO))));
        addButton(c,"Назад",false,()->{page=1;render();});
    }
    private void changeTheme(boolean value){
        if(updateBusy){toast("Сначала завершите загрузку");return;}
        if(dark==value)return;
        prefs.edit().putBoolean("dark",value).apply();recreate();
    }
    private void addTile(){
        if(Build.VERSION.SDK_INT>=33){
            try{
                getSystemService(StatusBarManager.class).requestAddTileService(new ComponentName(this,RefreshTile.class),
                    "Частота экрана",Icon.createWithResource(this,R.drawable.ic_rate),getMainExecutor(),result->{
                        if(result==StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED||result==StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED)
                            toast("Ярлык доступен в шторке");
                        else toast("Добавьте ярлык через редактирование шторки");
                    });
            }catch(Exception e){toast("Откройте редактирование шторки и добавьте «Частота экрана»");}
        }else new AlertDialog.Builder(this).setTitle("Добавление ярлыка").setMessage("Разверните шторку, нажмите кнопку редактирования и перетащите плитку «Частота экрана» в активные.").setPositiveButton("Понятно",null).show();
    }
    private void maybeInitialShizuku(){
        if(prefs!=null&&prefs.getBoolean("initial_shizuku",false)&&Shizuku.pingBinder()&&!promptInFlight)requestShizuku();
    }
    private void requestShizuku(){
        try{
            if(RateController.ready()){
                prefs.edit().putBoolean("initial_shizuku",false).apply();toast("Shizuku подключён");render();offerInstallPermission();return;
            }
            if(Shizuku.pingBinder()){
                prefs.edit().putBoolean("initial_shizuku",false).apply();
                if(promptInFlight)return;
                if(Shizuku.shouldShowRequestPermissionRationale()){
                    toast("Разрешите SCM в списке приложений Shizuku");openShizuku();return;
                }
                promptInFlight=true;Shizuku.requestPermission(SHIZUKU_REQUEST);return;
            }
        }catch(Exception e){promptInFlight=false;}
        new AlertDialog.Builder(this).setTitle("Запустите Shizuku")
            .setMessage("Установите и запустите Shizuku через беспроводную отладку или root. Вернитесь в SCM для выдачи доступа.")
            .setPositiveButton("Открыть Shizuku",(d,w)->openShizuku())
            .setNegativeButton("Позже",(d,w)->offerInstallPermission()).show();
    }
    private void openShizuku(){
        Intent i=getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
        if(i==null)i=new Intent(Intent.ACTION_VIEW,Uri.parse("https://shizuku.rikka.app/download/"));
        try{startActivity(i);}catch(Exception e){toast("Установите Shizuku вручную");}
    }
    private void offerInstallPermission(){
        if(getPackageManager().canRequestPackageInstalls()||prefs.getBoolean("install_explained",false)||isFinishing()||isDestroyed())return;
        prefs.edit().putBoolean("install_explained",true).apply();
        new AlertDialog.Builder(this).setTitle("Обновления SCM").setMessage("Разрешите установку из SCM, чтобы обновлять приложение напрямую из GitHub.")
            .setPositiveButton("Разрешить",(d,w)->openInstallSettings()).setNegativeButton("Позже",null).show();
    }
    private void openInstallSettings(){
        try{startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName())));}
        catch(Exception e){toast("Откройте разрешение установки неизвестных приложений в настройках Android");}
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
