package com.scm.schcut;

import android.content.*;
import android.os.*;
import java.util.concurrent.*;
import rikka.shizuku.Shizuku;

/** Independent privileged connection, retained only while the overlay is sampling. */
final class MonitorAccess {
    interface Callback {void done(String result);}
    private static final ExecutorService WORK=Executors.newSingleThreadExecutor();
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static volatile boolean keep;
    private static Session session;
    private static final class Session implements ServiceConnection {
        final Shizuku.UserServiceArgs args;
        final CountDownLatch latch=new CountDownLatch(1);
        volatile IMonitorReader reader;
        Session(Context c){
            args=new Shizuku.UserServiceArgs(new ComponentName(c,MonitorReader.class))
                .processNameSuffix("monitor").daemon(false).version(2);
        }
        @Override public void onServiceConnected(ComponentName n,IBinder b){reader=IMonitorReader.Stub.asInterface(b);latch.countDown();}
        @Override public void onServiceDisconnected(ComponentName n){reader=null;latch.countDown();}
    }
    static void retain(boolean value){
        keep=value;
        if(!value)WORK.execute(()->{if(!keep)close();});
    }
    private static void close(){
        Session old=session;session=null;
        if(old!=null)try{Shizuku.unbindUserService(old.args,old,true);}catch(Exception ignored){}
    }
    private static IMonitorReader connect(Context c)throws Exception{
        if(!RateController.ready())throw new IllegalStateException("Подключите Shizuku");
        if(session!=null&&session.reader!=null&&session.reader.asBinder().isBinderAlive())return session.reader;
        close();session=new Session(c);Shizuku.bindUserService(session.args,session);
        if(!session.latch.await(8,TimeUnit.SECONDS)||session.reader==null)throw new IllegalStateException("Нет связи с Shizuku");
        return session.reader;
    }
    static boolean present(Context c){return c.getSharedPreferences("tiles",0).getBoolean("monitor",false);}
    static void record(Context c,boolean value){c.getSharedPreferences("tiles",0).edit().putBoolean("monitor",value).apply();}
    static void placement(Context c,Boolean desired,Callback callback){
        Context app=c.getApplicationContext();
        WORK.execute(()->{
            String result="";
            try{
                IMonitorReader r=connect(app);int user=android.os.Process.myUserHandle().hashCode();
                boolean actual=r.hasTile(user);
                if(desired!=null&&actual!=desired){
                    r.setTile(user,desired);
                    for(int i=0;i<12;i++){Thread.sleep(150);actual=r.hasTile(user);if(actual==desired)break;}
                }
                record(app,actual);
                if(desired!=null&&actual!=desired)throw new IllegalStateException("Шторка не подтвердила изменение");
                if(!actual)MAIN.post(()->MonitorOverlay.stop(app));
                if(desired!=null)result=desired?"Ярлык добавлен":"Ярлык удалён";
            }catch(Exception e){result=e.getMessage()==null?"Ошибка Shizuku":e.getMessage();close();}
            finally{if(!keep)close();}
            String msg=result;MAIN.post(()->callback.done(msg));
        });
    }
    static void sample(Context c,int mask,Callback cb){
        Context app=c.getApplicationContext();
        WORK.execute(()->{
            String value="—|—|—";
            try{if(keep)value=connect(app).sample(mask);}catch(Exception e){close();}
            finally{if(!keep)close();}
            String v=value;MAIN.post(()->cb.done(v));
        });
    }
}
