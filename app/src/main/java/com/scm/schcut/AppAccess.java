package com.scm.schcut;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import rikka.shizuku.Shizuku;

final class AppAccess {
    static final int STOP=0, DISABLE=1, ENABLE=2, FREEZE=3, UNFREEZE=4;
    private static final ExecutorService WORK=Executors.newSingleThreadExecutor();
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    interface Loaded { void done(List<Entry> apps,String error); }
    interface Changed { void done(String error); }
    static final class Entry {
        final ApplicationInfo info;
        final String pkg,label;
        final boolean enabled,system,stopped,frozen;
        Entry(ApplicationInfo info,PackageManager pm){
            this.info=info;pkg=info.packageName;
            CharSequence l=info.loadLabel(pm);label=l==null?pkg:l.toString();
            enabled=info.enabled;
            frozen=(info.flags&ApplicationInfo.FLAG_SUSPENDED)!=0;
            system=(info.flags&(ApplicationInfo.FLAG_SYSTEM|ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0;
            stopped=(info.flags&ApplicationInfo.FLAG_STOPPED)!=0;
        }
        boolean inactive(){return !enabled||frozen;}
        String stateLabel(){return !enabled?(frozen?"Отключено и заморожено":"Отключено"):frozen?"Заморожено":stopped?"Остановлено":"Включено";}
        Drawable icon(PackageManager pm){try{return info.loadIcon(pm);}catch(RuntimeException e){return pm.getDefaultActivityIcon();}}
    }
    static boolean protectedPackage(String pkg){
        return "android".equals(pkg)||"com.scm.schcut".equals(pkg)||"moe.shizuku.privileged.api".equals(pkg);
    }
    static void load(Context context,boolean showSystem,Loaded callback){
        Context c=context.getApplicationContext();
        WORK.execute(()->{
            List<Entry> result=new ArrayList<>();String error=null;
            try{
                PackageManager pm=c.getPackageManager();
                for(ApplicationInfo info:pm.getInstalledApplications(PackageManager.MATCH_DISABLED_COMPONENTS|PackageManager.MATCH_DISABLED_UNTIL_USED_COMPONENTS)){
                    if((info.flags&ApplicationInfo.FLAG_INSTALLED)==0)continue;
                    Entry e=new Entry(info,pm);if(showSystem||!e.system)result.add(e);
                }
                Collator collator=Collator.getInstance();
                result.sort((a,b)->{
                    if(a.inactive()!=b.inactive())return a.inactive()?1:-1;
                    int order=collator.compare(a.label,b.label);
                    return order!=0?order:a.pkg.compareTo(b.pkg);
                });
            }catch(Exception e){result=Collections.emptyList();error="Не удалось прочитать список приложений";}
            List<Entry> list=result;String failure=error;
            MAIN.post(()->callback.done(list,failure));
        });
    }
    static void change(Context context,String pkg,int action,Changed callback){
        Context c=context.getApplicationContext();
        WORK.execute(()->{
            String error=null;
            Shizuku.UserServiceArgs args=new Shizuku.UserServiceArgs(new ComponentName(c,AppService.class))
                .processNameSuffix("apps").daemon(false).version(2);
            AtomicReference<IAppService> service=new AtomicReference<>();
            CountDownLatch connected=new CountDownLatch(1);
            ServiceConnection connection=new ServiceConnection(){
                @Override public void onServiceConnected(ComponentName n,IBinder binder){service.set(IAppService.Stub.asInterface(binder));connected.countDown();}
                @Override public void onServiceDisconnected(ComponentName n){service.set(null);connected.countDown();}
            };
            boolean bound=false;
            try{
                if(!RateController.ready())throw new IllegalStateException("Подключите Shizuku в SCM");
                if(action!=ENABLE&&action!=UNFREEZE&&protectedPackage(pkg))throw new IllegalArgumentException("Пакет защищён");
                Shizuku.bindUserService(args,connection);bound=true;
                if(!connected.await(10,TimeUnit.SECONDS)||service.get()==null)throw new IllegalStateException("Нет связи с Shizuku");
                service.get().change(android.os.Process.myUserHandle().hashCode(),pkg,action);
                if(action!=STOP){
                    boolean confirmed=false;
                    for(int i=0;i<6;i++){
                        ApplicationInfo state=c.getPackageManager().getApplicationInfo(pkg,
                            PackageManager.MATCH_DISABLED_COMPONENTS|PackageManager.MATCH_DISABLED_UNTIL_USED_COMPONENTS);
                        boolean frozen=(state.flags&ApplicationInfo.FLAG_SUSPENDED)!=0;
                        if(action==DISABLE&&!state.enabled||action==ENABLE&&state.enabled||
                            action==FREEZE&&frozen||action==UNFREEZE&&!frozen){confirmed=true;break;}
                        if(i<5)Thread.sleep(150);
                    }
                    if(!confirmed)throw new IllegalStateException("Android не подтвердил изменение состояния пакета");
                }
            }catch(Exception e){error="Не удалось выполнить действие: "+(e.getMessage()==null?"ошибка Shizuku":e.getMessage());}
            finally{if(bound)try{Shizuku.unbindUserService(args,connection,true);}catch(Exception ignored){}}
            String failure=error;MAIN.post(()->callback.done(failure));
        });
    }
}
