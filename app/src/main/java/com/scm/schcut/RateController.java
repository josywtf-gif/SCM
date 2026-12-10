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
    static boolean busy() { return BUSY.get(); }
    static boolean ready() {
        try { return Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED; }
        catch (Exception e) { return false; }
    }
    private static boolean supports60(Context c) {
        Display d = c.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        if (d == null) return false;
        Display.Mode current = d.getMode();
        for (Display.Mode m : d.getSupportedModes()) {
            if (m.getPhysicalWidth() == current.getPhysicalWidth() && m.getPhysicalHeight() == current.getPhysicalHeight()
                && Math.abs(m.getRefreshRate() - 60f) < 0.6f) return true;
        }
        return false;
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
        try { write(s, user, 1, p.getString("peak", "null")); } catch (Exception e) { failure = e; }
        try { write(s, user, 0, p.getString("min", "null")); } catch (Exception e) { failure = e; }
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
                .processNameSuffix("rate").daemon(false).version(2);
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
                    if (!supports60(c)) throw new IllegalStateException("Режим 60 Гц не обнаружен");
                    String min = s.readRate(user, 0);
                    String peak = s.readRate(user, 1);
                    if (!valid(min) || !valid(peak)) throw new IllegalStateException("Не удалось прочитать исходный режим");
                    if (!p.edit().putString("min", min).putString("peak", peak).putBoolean("saved", true).commit())
                        throw new IllegalStateException("Не удалось сохранить исходный режим");
                    try {
                        write(s, user, 0, "60.0");
                        write(s, user, 1, "60.0");
                    } catch (Exception e) {
                        try { restore(s, user, p); } catch (Exception ignored) {
                            throw new IllegalStateException("Нужно повторно нажать для восстановления");
                        }
                        throw e;
                    }
                    message = "Запрошено 60 Гц";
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
    private static boolean valid(String value) {
        return "null".equals(value) || (value != null && value.matches("[0-9]+(\\.[0-9]+)?")
            && Float.parseFloat(value) <= 1000);
    }
}
