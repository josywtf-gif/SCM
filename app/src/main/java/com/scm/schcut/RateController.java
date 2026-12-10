package com.scm.schcut;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.Display;
import android.service.quicksettings.TileService;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import rikka.shizuku.Shizuku;

final class RateController {
    interface Callback { void done(String message); }
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final AtomicBoolean BUSY = new AtomicBoolean();
    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("rate", Context.MODE_PRIVATE); }
    static boolean active(Context c) { return prefs(c).getBoolean("saved", false); }
    static boolean confirmed(Context c) {
        return active(c)&&prefs(c).getBoolean("confirmed",false)&&at60(c);
    }
    static String tileSubtitle(Context c) {
        if(busy())return "Переключение";
        if(!active(c))return "Авто / исходная";
        if(confirmed(c))return "60 Гц • восстановить";
        return "Не подтверждено • сброс";
    }
    static boolean busy() { return BUSY.get(); }
    static boolean ready() {
        try { return Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED; }
        catch (Exception e) { return false; }
    }
    static String lastDiagnostic(Context c) { return c.getSharedPreferences("rate_diagnostics",Context.MODE_PRIVATE).getString("last",""); }
    private static void diagnostic(Context c,String s) { c.getSharedPreferences("rate_diagnostics",Context.MODE_PRIVATE).edit().putString("last",s).apply(); }
    private static Display display(Context c) { return c.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY); }
    private static float measured(Context c) { Display d=display(c);return d==null?0:d.getMode().getRefreshRate(); }
    private static boolean at60(Context c){
        Display d=display(c);
        return d!=null&&Math.abs(d.getMode().getRefreshRate()-60f)<.7f&&Math.abs(d.getRefreshRate()-60f)<.7f;
    }
    private static float mode60(Context c) {
        Display d = c.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        if (d == null) return 0;
        Display.Mode current = d.getMode();
        for (Display.Mode m : d.getSupportedModes()) {
            if (m.getPhysicalWidth() == current.getPhysicalWidth() && m.getPhysicalHeight() == current.getPhysicalHeight()
                && Math.abs(m.getRefreshRate() - 60f) < 0.6f) return m.getRefreshRate();
        }
        return 0;
    }
    private static void write(IRateService s, int user, int key, String value) throws Exception {
        s.writeRate(user, key, value);
        String actual = s.readRate(user, key);
        if (!value.equals(actual) && !("null".equals(value) || "null".equals(actual))
            && Float.compare(Float.parseFloat(value), Float.parseFloat(actual)) == 0) return;
        if (!value.equals(actual)) throw new IllegalStateException("Прошивка отклонила настройку");
    }
    private static void restore(IRateService s, int user, SharedPreferences p) throws Exception {
        Exception failure = null;
        if(!p.edit().putBoolean("confirmed",false).commit()) throw new IllegalStateException("Не удалось сохранить состояние");
        if(p.getBoolean("xiaomiThreeKeys",false)){
            // Restore exactly the settings touched by the Xiaomi three-key profile.
            try { write(s,user,1,p.getString("peak","null")); } catch(Exception e){failure=e;}
            try { write(s,user,4,p.getString("secureUser","null")); } catch(Exception e){failure=e;}
            try { write(s,user,3,p.getString("miui","null")); } catch(Exception e){failure=e;}
            if(failure!=null)throw failure;
            if(!p.edit().clear().commit())throw new IllegalStateException("Не удалось сохранить состояние");
            return;
        }
        if(p.contains("preferred")) { try { s.setPreferredMode(p.getString("preferred","null")); } catch(Exception e){failure=e;} }
        try { if(p.contains("peak")) write(s, user, 1, p.getString("peak", "null")); } catch (Exception e) { failure = e; }
        try { if(p.contains("min")) write(s, user, 0, p.getString("min", "null")); } catch (Exception e) { failure = e; }
        if(p.contains("vendor")) { try { write(s,user,2,p.getString("vendor","null")); } catch(Exception e){failure=e;} }
        if(p.contains("miui")) { try { write(s,user,3,p.getString("miui","null")); } catch(Exception e){failure=e;} }
        if(p.contains("secureUser")) { try { write(s,user,4,p.getString("secureUser","null")); } catch(Exception e){failure=e;} }
        if (failure != null) throw failure;
        if (!p.edit().clear().commit()) throw new IllegalStateException("Не удалось сохранить состояние");
    }
    static boolean tilePresent(Context c) { return c.getSharedPreferences("tiles", Context.MODE_PRIVATE).getBoolean("refresh", false); }
    static void recordTile(Context c, boolean present) {
        c.getSharedPreferences("tiles", Context.MODE_PRIVATE).edit().putBoolean("refresh", present).apply();
    }
    static void toggle(Context context, Callback callback) { execute(context, 0, callback); }
    static void syncTile(Context context, Callback callback) { execute(context, 1, callback); }
    static void setTile(Context context, boolean enabled, Callback callback) { execute(context, enabled ? 2 : 3, callback); }
    static void capture(Context context, Callback callback) { execute(context,4,callback); }
    private static String snapshot(Context c,IRateService s,int user)throws Exception{
        Display d=display(c);
        StringBuilder out=new StringBuilder("SCM ").append(BuildConfig.VERSION_NAME).append(" • ")
            .append(android.os.Build.MANUFACTURER).append(' ').append(android.os.Build.MODEL)
            .append(" • SDK ").append(android.os.Build.VERSION.SDK_INT).append("\nBuild: ").append(android.os.Build.DISPLAY)
            .append("\nShizuku UID: ").append(Shizuku.getUid()).append("\nSCM saved: ").append(active(c));
        if(d!=null){
            out.append("\nPhysical: ").append(d.getMode().getRefreshRate()).append(" Hz; logical: ").append(d.getRefreshRate()).append(" Hz\nModes:");
            for(Display.Mode m:d.getSupportedModes())out.append(' ').append(m.getPhysicalWidth()).append('x').append(m.getPhysicalHeight()).append('@').append(m.getRefreshRate());
        }
        out.append('\n').append(s.rateSnapshot(user));
        return out.toString();
    }
    private static void execute(Context context, int operation, Callback callback) {
        Context c = context.getApplicationContext();
        if (!ready()) { callback.done("Подключите Shizuku в SCM"); return; }
        if (!BUSY.compareAndSet(false, true)) { callback.done("Действие уже выполняется"); return; }
        WORK.execute(() -> {
            String message;
            AtomicReference<IRateService> service = new AtomicReference<>();
            CountDownLatch connected = new CountDownLatch(1);
            Shizuku.UserServiceArgs args = new Shizuku.UserServiceArgs(new ComponentName(c, RateService.class))
                .processNameSuffix("rate").daemon(false).version(6);
            ServiceConnection connection = new ServiceConnection() {
                @Override public void onServiceConnected(ComponentName n, IBinder binder) {
                    service.set(IRateService.Stub.asInterface(binder)); connected.countDown();
                }
                @Override public void onServiceDisconnected(ComponentName n) { service.set(null); connected.countDown(); }
            };
            try {
                Shizuku.bindUserService(args, connection);
                if (!connected.await(10, TimeUnit.SECONDS) || service.get() == null) throw new IllegalStateException("Нет связи с Shizuku");
                IRateService s = service.get();
                int user = android.os.Process.myUserHandle().hashCode();
                SharedPreferences p = prefs(c);
                if (operation == 4) {
                    message = snapshot(c,s,user);
                } else if (operation != 0) {
                    boolean present = s.hasTile(user);
                    if (operation == 1) {
                        recordTile(c, present);
                        if (!present && active(c)) restore(s, user, p);
                        message = "";
                    } else {
                        boolean desired = operation == 2;
                        if (!desired && active(c)) restore(s, user, p);
                        if (present != desired) {
                            s.setTile(user, desired);
                            for (int attempt = 0; attempt < 12; attempt++) {
                                Thread.sleep(200);
                                present = s.hasTile(user);
                                if (present == desired) break;
                            }
                        }
                        recordTile(c, present);
                        if (present != desired) throw new IllegalStateException("Прошивка не подтвердила изменение шторки");
                        message = desired ? "Ярлык добавлен" : "Ярлык удалён";
                    }
                } else if (active(c)) {
                    restore(s, user, p);
                    message = "Исходный режим восстановлен";
                } else {
                    float target=mode60(c);
                    if (target==0) throw new IllegalStateException("Режим 60 Гц не обнаружен");
                    String targetValue=Float.toString(target);
                    String route="Android";
                    String miui="null",secureUser="null",peak="null",preferred="не запрошен";
                    float before=measured(c);
                    try {
                        if(isXiaomi()){
                            miui=s.readRate(user,3);
                            secureUser=s.readRate(user,4);
                            peak=s.readRate(user,1);
                        }
                        boolean threeKeys=isXiaomi()&&isNumericHz(c,peak)&&isNumericHz(c,secureUser)&&isNumericHz(c,miui);
                        if(threeKeys){
                            route="HyperOS: peak + secure.user + secure.miui";
                            applyXiaomiThreeKeys(s,user,p,peak,secureUser,miui);
                        }else{
                        if(isXiaomi()){
                            // Older HyperOS variants expose a selector (0/1) or literal Hz.
                            if(valid(miui)&&!"null".equals(miui)&&(Float.parseFloat(miui)==0||isNumericHz(c,miui))){
                                route="HyperOS secure";
                                if(!p.edit().putString("miui",miui).putBoolean("saved",true).putBoolean("confirmed",false).commit())
                                    throw new IllegalStateException("Не удалось сохранить исходный режим");
                                if(valid(secureUser)&&!"null".equals(secureUser)){
                                    float v=Float.parseFloat(secureUser);
                                    String value=(v==0||v==1)?"1":isNumericHz(c,secureUser)?"60":null;
                                    if(value!=null){
                                        if(!p.edit().putString("secureUser",secureUser).commit())throw new IllegalStateException("Не удалось сохранить исходный режим");
                                        write(s,user,4,value);
                                    }
                                }
                                write(s,user,3,"60");
                            }
                        }
                        route+=" + диапазон Android";
                        applyStandard(c,s,user,p,targetValue);
                        if(isXiaomi()&&!await60(c)&&android.os.Build.VERSION.SDK_INT>=31){
                            route+=" + DisplayManager";
                            Display d=display(c);Display.Mode mode=d.getMode();
                            preferred=s.preferredMode();
                            if(!p.edit().putString("preferred",preferred).commit())throw new IllegalStateException("Не удалось сохранить исходный режим");
                            s.setPreferredMode(mode.getPhysicalWidth()+" "+mode.getPhysicalHeight()+" "+targetValue);
                        }
                        }
                        if(!await60(c))throw new IllegalStateException("Прошивка не применила 60 Гц");
                        if(threeKeys&&!threeKeysAt60(s,user))throw new IllegalStateException("HyperOS изменил записанные значения");
                        if(!p.edit().putBoolean("confirmed",true).commit())throw new IllegalStateException("Не удалось сохранить подтверждение");
                    } catch(Exception e) {
                        String detail="Диагностика 60 Гц: "+android.os.Build.MANUFACTURER+" "+android.os.Build.MODEL
                            +" • SDK "+android.os.Build.VERSION.SDK_INT+"\n"+route+"\n"
                            +"До записи: peak="+peak+"; secure.user="+secureUser+"; secure.miui="+miui+"\n"
                            +"После записи: "+readThreeKeys(s,user)+"\n"
                            +"Preferred: "+preferred+"\n"
                            +"До: "+before+" Гц; после: "+measured(c)+" Гц\n"
                            +e.getMessage();
                        diagnostic(c,detail);
                        if(active(c)){
                            try{restore(s,user,p);}catch(Exception ignored){throw new IllegalStateException("Не удалось восстановить исходный режим. Нажмите плитку повторно");}
                        }
                        throw e;
                    }
                    diagnostic(c,"Диагностика 60 Гц: "+android.os.Build.MANUFACTURER+" "+android.os.Build.MODEL
                        +"\n"+route+"\nДо: "+before+" Гц; после: "+measured(c)+" Гц\n"
                        +"После записи: "+readThreeKeys(s,user));
                    message = "Режим 60 Гц подтверждён";
                }
            } catch (Exception e) { message = e.getMessage() == null ? "Ошибка переключения" : e.getMessage(); }
            finally {
                try { Shizuku.unbindUserService(args, connection, true); } catch (Exception ignored) {}
                BUSY.set(false);
            }
            String result = message;
            MAIN.post(() -> {
                if (operation == 0 || operation == 2) TileService.requestListeningState(c, new ComponentName(c, RefreshTile.class));
                callback.done(result);
            });
        });
    }
    private static boolean isXiaomi(){
        String m=android.os.Build.MANUFACTURER.toLowerCase(java.util.Locale.ROOT);
        String b=android.os.Build.BRAND.toLowerCase(java.util.Locale.ROOT);
        return m.equals("xiaomi")||b.equals("xiaomi")||b.equals("redmi")||b.equals("poco");
    }
    private static void applyXiaomiThreeKeys(IRateService s,int user,SharedPreferences p,String peak,String secureUser,String miui)throws Exception{
        // All originals are read before any write, even if an observer updates another key.
        if(!p.edit().putString("peak",peak).putString("secureUser",secureUser).putString("miui",miui)
            .putBoolean("xiaomiThreeKeys",true).putBoolean("saved",true).putBoolean("confirmed",false).commit())
            throw new IllegalStateException("Не удалось сохранить исходный режим");
        // Apply the observed integer values without min_refresh_rate or preferred mode.
        s.writeRate(user,1,"60");
        s.writeRate(user,4,"60");
        s.writeRate(user,3,"60");
        if(!threeKeysAt60(s,user))throw new IllegalStateException("HyperOS отклонил параметры 60 Гц");
    }
    private static boolean threeKeysAt60(IRateService s,int user)throws Exception{
        return numeric60(s.readRate(user,1))&&numeric60(s.readRate(user,4))&&numeric60(s.readRate(user,3));
    }
    private static boolean numeric60(String value){
        return valid(value)&&!"null".equals(value)&&Float.parseFloat(value)==60f;
    }
    private static String readThreeKeys(IRateService s,int user){
        try{return "peak="+s.readRate(user,1)+"; secure.user="+s.readRate(user,4)+"; secure.miui="+s.readRate(user,3);}
        catch(Exception e){return "Не удалось прочитать: "+e.getMessage();}
    }
    private static void applyStandard(Context c,IRateService s,int user,SharedPreferences p,String target) throws Exception{
        String min=s.readRate(user,0),peak=s.readRate(user,1);
        if(!valid(min)||!valid(peak))throw new IllegalStateException("Не удалось прочитать исходный режим");
        if(!p.edit().putString("min",min).putString("peak",peak).putBoolean("saved",true).putBoolean("confirmed",false).commit())
            throw new IllegalStateException("Не удалось сохранить исходный режим");
        write(s,user,0,target);write(s,user,1,target);
        if(!isXiaomi()&&!await60(c)){
            String vendor=s.readRate(user,2);
            if(isNumericHz(c,vendor)){
                if(!p.edit().putString("vendor",vendor).commit())throw new IllegalStateException("Не удалось сохранить исходный режим");
                write(s,user,2,"60");
            }
        }
    }
    private static boolean await60(Context c) throws InterruptedException {
        int confirmed=0;
        for(int i=0;i<15;i++){
            Thread.sleep(180);
            if(at60(c)){if(++confirmed>=6)return true;}else confirmed=0;
        }
        return false;
    }
    // Only use an existing vendor key if its value is an actual supported Hz, never an enum.
    private static boolean isNumericHz(Context c,String v){
        if(!valid(v)||"null".equals(v))return false;
        float hz=Float.parseFloat(v);Display d=display(c);
        if(hz<30||d==null)return false;
        for(Display.Mode m:d.getSupportedModes())if(Math.abs(m.getRefreshRate()-hz)<.7f)return true;
        return false;
    }
    private static boolean valid(String value) {
        return "null".equals(value) || (value != null && value.matches("[0-9]+(\\.[0-9]+)?")
            && Float.parseFloat(value) <= 1000);
    }
}
