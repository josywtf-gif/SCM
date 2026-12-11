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
    // Keep the user's choice separate from the restoration snapshot, which is cleared on reset.
    static int selectedHz(Context c) {
        return c.getSharedPreferences("rate_options", Context.MODE_PRIVATE).getInt("hz", 60)==30?30:60;
    }
    static boolean selectHz(Context c,int hz) {
        if(hz!=30&&hz!=60)throw new IllegalArgumentException("Invalid refresh rate");
        boolean saved=c.getSharedPreferences("rate_options", Context.MODE_PRIVATE).edit().putInt("hz",hz).commit();
        if(saved)TileService.requestListeningState(c,new ComponentName(c,RefreshTile.class));
        return saved;
    }
    // Existing saved snapshots from previous versions always represent 60 Hz.
    static int activeHz(Context c) { return prefs(c).getInt("targetHz",60)==30?30:60; }
    static boolean active(Context c) { return prefs(c).getBoolean("saved", false); }
    static boolean confirmed(Context c) {
        return active(c)&&prefs(c).getBoolean("confirmed",false)&&atRate(c,activeHz(c));
    }
    static String tileSubtitle(Context c) {
        if(busy())return "Переключение";
        if(!active(c))return "Авто • "+selectedHz(c)+" Гц";
        if(confirmed(c))return activeHz(c)+" Гц • восстановить";
        return "Не подтверждено • сброс";
    }
    static boolean busy() { return BUSY.get(); }
    static boolean ready() {
        try { return Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED; }
        catch (Exception e) { return false; }
    }
    private static Display display(Context c) { return c.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY); }
    private static boolean atRate(Context c,int hz){
        Display d=display(c);
        return d!=null&&Math.abs(d.getMode().getRefreshRate()-hz)<.7f&&Math.abs(d.getRefreshRate()-hz)<.7f;
    }
    private static float modeRate(Context c,int hz) {
        Display d = c.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        if (d == null) return 0;
        Display.Mode current = d.getMode();
        for (Display.Mode m : d.getSupportedModes()) {
            if (m.getPhysicalWidth() == current.getPhysicalWidth() && m.getPhysicalHeight() == current.getPhysicalHeight()
                && Math.abs(m.getRefreshRate() - hz) < 0.6f) return m.getRefreshRate();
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
    private static void execute(Context context, int operation, Callback callback) {
        Context c = context.getApplicationContext();
        if (!ready()) { callback.done("Подключите Shizuku в SCM"); return; }
        if (!BUSY.compareAndSet(false, true)) { callback.done("Действие уже выполняется"); return; }
        WORK.execute(() -> {
            String message;
            AtomicReference<IRateService> service = new AtomicReference<>();
            CountDownLatch connected = new CountDownLatch(1);
            Shizuku.UserServiceArgs args = new Shizuku.UserServiceArgs(new ComponentName(c, RateService.class))
                .processNameSuffix("rate").daemon(false).version(7);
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
                if (operation != 0) {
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
                    int hz=selectedHz(c);
                    float target=modeRate(c,hz);
                    if (target==0) throw new IllegalStateException("Режим "+hz+" Гц не обнаружен");
                    String targetValue=Float.toString(target);
                    String integerValue=Integer.toString(hz);
                    String miui="null",secureUser="null",peak="null",preferred="не запрошен";
                    try {
                        if(isXiaomi()){
                            miui=s.readRate(user,3);
                            secureUser=s.readRate(user,4);
                            peak=s.readRate(user,1);
                        }
                        boolean threeKeys=isXiaomi()&&isNumericHz(c,peak)&&isNumericHz(c,secureUser)&&isNumericHz(c,miui);
                        if(threeKeys){
                            applyXiaomiThreeKeys(s,user,p,peak,secureUser,miui,hz);
                        }else{
                        if(isXiaomi()){
                            // Older HyperOS variants expose a selector (0/1) or literal Hz.
                            if(valid(miui)&&!"null".equals(miui)&&(Float.parseFloat(miui)==0||isNumericHz(c,miui))){
                                if(!p.edit().putString("miui",miui).putInt("targetHz",hz).putBoolean("saved",true).putBoolean("confirmed",false).commit())
                                    throw new IllegalStateException("Не удалось сохранить исходный режим");
                                if(valid(secureUser)&&!"null".equals(secureUser)){
                                    float v=Float.parseFloat(secureUser);
                                    String value=(v==0||v==1)?"1":isNumericHz(c,secureUser)?integerValue:null;
                                    if(value!=null){
                                        if(!p.edit().putString("secureUser",secureUser).commit())throw new IllegalStateException("Не удалось сохранить исходный режим");
                                        write(s,user,4,value);
                                    }
                                }
                                write(s,user,3,integerValue);
                            }
                        }
                        applyStandard(c,s,user,p,targetValue,hz);
                        if(isXiaomi()&&!awaitRate(c,hz)&&android.os.Build.VERSION.SDK_INT>=31){
                            Display d=display(c);Display.Mode mode=d.getMode();
                            preferred=s.preferredMode();
                            if(!p.edit().putString("preferred",preferred).commit())throw new IllegalStateException("Не удалось сохранить исходный режим");
                            s.setPreferredMode(mode.getPhysicalWidth()+" "+mode.getPhysicalHeight()+" "+targetValue);
                        }
                        }
                        if(!awaitRate(c,hz))throw new IllegalStateException("Прошивка не применила "+hz+" Гц");
                        if(threeKeys&&!threeKeysAtRate(s,user,hz))throw new IllegalStateException("HyperOS изменил записанные значения");
                        if(!p.edit().putInt("targetHz",hz).putBoolean("confirmed",true).commit())throw new IllegalStateException("Не удалось сохранить подтверждение");
                    } catch(Exception e) {
                        if(active(c)){
                            try{restore(s,user,p);}catch(Exception ignored){throw new IllegalStateException("Не удалось восстановить исходный режим. Нажмите плитку повторно");}
                        }
                        throw e;
                    }
                    message = "Режим "+hz+" Гц подтверждён";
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
    private static void applyXiaomiThreeKeys(IRateService s,int user,SharedPreferences p,String peak,String secureUser,String miui,int hz)throws Exception{
        // All originals are read before any write, even if an observer updates another key.
        if(!p.edit().putString("peak",peak).putString("secureUser",secureUser).putString("miui",miui)
            .putBoolean("xiaomiThreeKeys",true).putInt("targetHz",hz).putBoolean("saved",true).putBoolean("confirmed",false).commit())
            throw new IllegalStateException("Не удалось сохранить исходный режим");
        // Apply the observed integer values without min_refresh_rate or preferred mode.
        s.writeRate(user,1,Integer.toString(hz));
        s.writeRate(user,4,Integer.toString(hz));
        s.writeRate(user,3,Integer.toString(hz));
        if(!threeKeysAtRate(s,user,hz))throw new IllegalStateException("HyperOS отклонил параметры "+hz+" Гц");
    }
    private static boolean threeKeysAtRate(IRateService s,int user,int hz)throws Exception{
        return numericRate(s.readRate(user,1),hz)&&numericRate(s.readRate(user,4),hz)&&numericRate(s.readRate(user,3),hz);
    }
    private static boolean numericRate(String value,int hz){
        return valid(value)&&!"null".equals(value)&&Float.parseFloat(value)==hz;
    }
    private static void applyStandard(Context c,IRateService s,int user,SharedPreferences p,String target,int hz) throws Exception{
        String min=s.readRate(user,0),peak=s.readRate(user,1);
        if(!valid(min)||!valid(peak))throw new IllegalStateException("Не удалось прочитать исходный режим");
        if(!p.edit().putString("min",min).putString("peak",peak).putInt("targetHz",hz).putBoolean("saved",true).putBoolean("confirmed",false).commit())
            throw new IllegalStateException("Не удалось сохранить исходный режим");
        write(s,user,0,target);write(s,user,1,target);
        if(!isXiaomi()&&!awaitRate(c,hz)){
            String vendor=s.readRate(user,2);
            if(isNumericHz(c,vendor)){
                if(!p.edit().putString("vendor",vendor).commit())throw new IllegalStateException("Не удалось сохранить исходный режим");
                write(s,user,2,Integer.toString(hz));
            }
        }
    }
    private static boolean awaitRate(Context c,int hz) throws InterruptedException {
        int confirmed=0;
        for(int i=0;i<15;i++){
            Thread.sleep(180);
            if(atRate(c,hz)){if(++confirmed>=6)return true;}else confirmed=0;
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
